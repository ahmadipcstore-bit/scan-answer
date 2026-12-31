package ir.scananswer.app

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Dns
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val DEFAULT_TIMEOUT_SECONDS = 30
const val MIN_TIMEOUT_SECONDS = 10
const val MAX_TIMEOUT_SECONDS = 120
const val SERVER_TIMEOUT_SECONDS = DEFAULT_TIMEOUT_SECONDS
private const val UPLOAD_TIMEOUT_MS = 180_000L
const val LOW_INTERNET_MESSAGE = "کیفیت اینترنت شما مناسب نیست"
const val DEFAULT_IMAGE_MAX_KB = 150
const val MIN_IMAGE_MAX_KB = 20
const val MAX_IMAGE_MAX_KB = 2048
const val DEFAULT_IMAGE_COMPRESS_PERCENT = 80
const val MIN_IMAGE_COMPRESS_PERCENT = 0
const val MAX_IMAGE_COMPRESS_PERCENT = 95
const val MODEL_KIND_ONLINE = "online"
const val MODEL_KIND_LOCAL = "local"

const val ADMIN_NATIONAL_CODE = "6160069306"
const val BACKEND_BASE_URL = "https://scan-answer-api.alikhan6076.workers.dev"

fun sanitizeThemeId(value: String?): String = when (value?.trim()?.lowercase()) {
    "midnight" -> "midnight"
    "minimal" -> "minimal"
    "royal" -> "royal"
    else -> "classic"
}

fun sanitizeTimeoutSeconds(value: Int): Int =
    value.coerceIn(MIN_TIMEOUT_SECONDS, MAX_TIMEOUT_SECONDS)

fun sanitizeImageMaxKb(value: Int): Int =
    value.coerceIn(MIN_IMAGE_MAX_KB, MAX_IMAGE_MAX_KB)

fun sanitizeImageCompressPercent(value: Int): Int =
    value.coerceIn(MIN_IMAGE_COMPRESS_PERCENT, MAX_IMAGE_COMPRESS_PERCENT)

fun sanitizeModelKind(value: String?): String = when (value?.trim()?.lowercase()) {
    MODEL_KIND_LOCAL -> MODEL_KIND_LOCAL
    else -> MODEL_KIND_ONLINE
}

fun sanitizeInputMode(value: String?): String = when (value?.trim()?.lowercase()) {
    "vision" -> "vision"
    "both" -> "both"
    else -> "ocr"
}

data class Session(
    val nationalCode: String,
    val name: String = "",
    val quotaTotal: Int,
    val quotaRemaining: Int,
    val isAdmin: Boolean = false,
    val inputMode: String = "ocr",
    val theme: String = "classic",
    val timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    val imageMaxKb: Int = DEFAULT_IMAGE_MAX_KB,
    val imageCompressPercent: Int = DEFAULT_IMAGE_COMPRESS_PERCENT
)

data class AdminSettings(
    val systemPrompt: String,
    val inputMode: String = "ocr",
    val theme: String = "classic",
    val timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    val imageMaxKb: Int = DEFAULT_IMAGE_MAX_KB,
    val imageCompressPercent: Int = DEFAULT_IMAGE_COMPRESS_PERCENT
)

data class AppUser(
    val code: String,
    val name: String,
    val quotaTotal: Int,
    val used: Int,
    val questionCount: Int = 0,
    val lastUsedAt: Long = 0
) {
    val remaining: Int get() = (quotaTotal - used).coerceAtLeast(0)
}

data class AiModelConfig(
    val id: String,
    val label: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val kind: String = MODEL_KIND_ONLINE,
    val systemPrompt: String,
    val enabled: Boolean = true,
    val hasApiKey: Boolean = false,
    val lastStatus: String = "",
    val lastError: String = "",
    val lastLatencyMs: Int = 0,
    val lastTestedAt: Long = 0,
    val lastUsedAt: Long = 0,
    val cooldownUntil: Long = 0,
    val useCount: Int = 0,
    val failCount: Int = 0
)

data class AskResult(
    val answer: String,
    val quotaRemaining: Int,
    val cached: Boolean = false
)

data class HistoryItem(
    val id: String,
    val code: String = "",
    val name: String = "",
    val question: String,
    val answer: String,
    val cached: Boolean = false,
    val modelLabel: String = "",
    val createdAt: Long = 0
)

data class ModelTestResult(
    val success: Boolean,
    val latencyMs: Int,
    val answer: String,
    val status: String,
    val error: String,
    val retryAfterMs: Long = 0
)

data class ConcurrencyAskResult(
    val answer: String,
    val latencyMs: Long,
    val modelLabel: String
)

class ApiException(message: String, val statusCode: Int = 0) : Exception(message)

/** Request body that reports real upload progress while writing bytes to the socket. */
private class UploadProgressRequestBody(
    private val bytes: ByteArray,
    private val mediaType: MediaType,
    private val onProgress: ((sent: Long, total: Long) -> Unit)?,
    private val onComplete: (() -> Unit)?
) : RequestBody() {
    override fun contentType(): MediaType = mediaType
    override fun contentLength(): Long = bytes.size.toLong()

    override fun writeTo(sink: BufferedSink) {
        val total = bytes.size.toLong()
        fun report(sent: Long) {
            onProgress?.let { callback -> runCatching { callback(sent, total) } }
        }
        report(0L)
        var sent = 0L
        var lastReported = 0L
        val chunk = 8 * 1024
        val reportStep = maxOf(chunk.toLong(), total / 100L)
        while (sent < total) {
            val count = minOf(chunk.toLong(), total - sent).toInt()
            sink.write(bytes, sent.toInt(), count)
            sent += count
            if (sent - lastReported >= reportStep || sent >= total) {
                report(sent)
                lastReported = sent
            }
        }
        // Flush before signalling completion so the wait timer starts only
        // after all bytes have actually been handed to the network socket.
        sink.flush()
        report(total)
        onComplete?.let { callback -> runCatching { callback() } }
    }
}

/**
 * Client for the Cloudflare Worker backend. All user data, quotas and AI model
 * credentials live on the server; the device only keeps the short session token.
 */
object BackendApi {
    internal const val WORKER_HOST = "scan-answer-api.alikhan6076.workers.dev"

    // On some Iranian networks the DNS answers for workers.dev are unreachable
    // even though Cloudflare's anycast edge accepts the same TLS/SNI host on
    // these addresses. OkHttp tries these first, then falls back to system DNS.
    private val preferredWorkerIps = listOf(
        "162.159.136.42",
        "162.159.134.42",
        "162.159.138.42",
        "162.159.132.42",
        "162.159.128.42",
        "162.159.129.42",
        "162.159.130.42",
        "162.159.131.42",
        "162.159.133.42",
        "162.159.135.42",
        "162.159.137.42",
        "162.159.139.42"
    )

    internal val workerDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (hostname == WORKER_HOST) {
                val preferred = preferredWorkerIps.mapNotNull { ip ->
                    runCatching { InetAddress.getByName(ip) }.getOrNull()
                }
                val system = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrElse { emptyList() }
                return (preferred + system).distinctBy { it.hostAddress }
            }
            return Dns.SYSTEM.lookup(hostname)
        }
    }

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private val baseClient = OkHttpClient.Builder()
        .dns(workerDns)
        .connectTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val clientCache = ConcurrentHashMap<Int, OkHttpClient>()

    // Ask requests may be answered by a local model with no server-side time
    // limit. Keep the same visible timer in the UI, but do not abort the HTTP
    // call on the client while the server is still waiting for the model.
    private val longWaitClient: OkHttpClient by lazy {
        baseClient.newBuilder()
            .writeTimeout(180, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun clientFor(timeoutSeconds: Int): OkHttpClient {
        val seconds = sanitizeTimeoutSeconds(timeoutSeconds)
        return clientCache.getOrPut(seconds) {
            // The overall request timeout is enforced per call in request().
            // Upload requests get a separate upload budget so the response
            // wait timer starts only after the image has been uploaded.
            baseClient.newBuilder()
                .readTimeout(seconds + 6L, TimeUnit.SECONDS)
                .build()
        }
    }

    // Admin concurrency test: truly parallel requests with no response
    // timeout, so slow model answers are awaited to the end.
    private val unlimitedClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 128
            maxRequestsPerHost = 128
        }
        baseClient.newBuilder()
            .dispatcher(dispatcher)
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }

    suspend fun login(nationalCode: String, pin: String?): Pair<String, Session> {
        val body = JSONObject().put("nationalCode", nationalCode)
        if (!pin.isNullOrBlank()) body.put("pin", pin)
        val data = request("POST", "/api/login", body = body)
        val token = data.optString("token")
        if (token.isBlank()) throw ApiException("پاسخ نامعتبر از سرور دریافت شد.")
        return token to parseSession(data.getJSONObject("session"))
    }

    suspend fun logout(token: String) {
        request("POST", "/api/logout", token = token)
    }

    suspend fun me(token: String): Session {
        val data = request("GET", "/api/me", token = token)
        return parseSession(data.getJSONObject("session"))
    }

    suspend fun ask(
        token: String,
        text: String,
        timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS
    ): AskResult {
        val data = request(
            "POST",
            "/api/ask",
            token = token,
            body = JSONObject().put("text", text),
            timeoutSeconds = timeoutSeconds,
            ignoreResponseTimeout = true
        )
        return parseAskResult(data)
    }

    suspend fun askImage(
        token: String,
        imageBase64: String,
        imageMime: String = "image/jpeg",
        timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
        onUploadProgress: ((sentBodyBytes: Long, totalBodyBytes: Long) -> Unit)? = null,
        onUploadComplete: (() -> Unit)? = null
    ): AskResult {
        val data = request(
            "POST",
            "/api/ask",
            token = token,
            body = JSONObject()
                .put("imageBase64", imageBase64)
                .put("imageMime", imageMime),
            timeoutSeconds = timeoutSeconds,
            ignoreResponseTimeout = true,
            onUploadProgress = onUploadProgress,
            onUploadComplete = onUploadComplete
        )
        return parseAskResult(data)
    }

    suspend fun askBoth(
        token: String,
        text: String,
        imageBase64: String,
        imageMime: String = "image/jpeg",
        timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
        onUploadProgress: ((sentBodyBytes: Long, totalBodyBytes: Long) -> Unit)? = null,
        onUploadComplete: (() -> Unit)? = null
    ): AskResult {
        val data = request(
            "POST",
            "/api/ask",
            token = token,
            body = JSONObject()
                .put("text", text)
                .put("imageBase64", imageBase64)
                .put("imageMime", imageMime),
            timeoutSeconds = timeoutSeconds,
            ignoreResponseTimeout = true,
            onUploadProgress = onUploadProgress,
            onUploadComplete = onUploadComplete
        )
        return parseAskResult(data)
    }

    private fun parseAskResult(data: JSONObject): AskResult = AskResult(
        answer = data.optString("answer"),
        quotaRemaining = data.optInt("quotaRemaining", 0),
        cached = data.optBoolean("cached", false)
    )

    suspend fun history(token: String, query: String = "", limit: Int = 60): List<HistoryItem> {
        val path = "/api/history?limit=$limit" +
            if (query.isNotBlank()) "&q=${encode(query.trim())}" else ""
        val data = request("GET", path, token = token)
        return parseArray(data.optJSONArray("questions")) { parseQuestion(it) }
    }

    // ---- admin -----------------------------------------------------------

    suspend fun adminListUsers(token: String): List<AppUser> {
        val data = request("GET", "/api/admin/users", token = token)
        return parseArray(data.optJSONArray("users")) { parseUser(it) }
    }

    suspend fun adminAddUser(
        token: String,
        code: String,
        name: String,
        quotaTotal: Int,
        remaining: Int
    ): AppUser {
        val data = request(
            "POST",
            "/api/admin/users",
            token = token,
            body = JSONObject()
                .put("code", code)
                .put("name", name)
                .put("quotaTotal", quotaTotal)
                .put("remaining", remaining)
        )
        return parseUser(data.getJSONObject("user"))
    }

    suspend fun adminUpdateUser(
        token: String,
        originalCode: String,
        code: String,
        name: String,
        quotaTotal: Int,
        remaining: Int
    ): AppUser {
        val data = request(
            "PUT",
            "/api/admin/users/${encode(originalCode)}",
            token = token,
            body = JSONObject()
                .put("code", code)
                .put("name", name)
                .put("quotaTotal", quotaTotal)
                .put("remaining", remaining)
        )
        return parseUser(data.getJSONObject("user"))
    }

    suspend fun adminDeleteUser(token: String, code: String) {
        request("DELETE", "/api/admin/users/${encode(code)}", token = token)
    }

    suspend fun adminGetSettings(token: String): AdminSettings {
        val data = request("GET", "/api/admin/settings", token = token)
        return AdminSettings(
            systemPrompt = data.optString("systemPrompt"),
            inputMode = sanitizeInputMode(data.optString("inputMode", "ocr")),
            theme = sanitizeThemeId(data.optString("theme", "classic")),
            timeoutSeconds = sanitizeTimeoutSeconds(data.optInt("timeoutSeconds", DEFAULT_TIMEOUT_SECONDS)),
            imageMaxKb = sanitizeImageMaxKb(data.optInt("imageMaxKb", DEFAULT_IMAGE_MAX_KB)),
            imageCompressPercent = sanitizeImageCompressPercent(
                data.optInt("imageCompressPercent", DEFAULT_IMAGE_COMPRESS_PERCENT)
            )
        )
    }

    suspend fun adminSetSystemPrompt(token: String, systemPrompt: String) {
        request(
            "PUT",
            "/api/admin/settings",
            token = token,
            body = JSONObject().put("systemPrompt", systemPrompt)
        )
    }

    suspend fun adminSetInputMode(token: String, inputMode: String) {
        request(
            "PUT",
            "/api/admin/settings",
            token = token,
            body = JSONObject().put("inputMode", inputMode)
        )
    }

    suspend fun adminSetTheme(token: String, theme: String) {
        request(
            "PUT",
            "/api/admin/settings",
            token = token,
            body = JSONObject().put("theme", sanitizeThemeId(theme))
        )
    }

    suspend fun adminSetTimeoutSeconds(token: String, timeoutSeconds: Int) {
        request(
            "PUT",
            "/api/admin/settings",
            token = token,
            body = JSONObject().put(
                "timeoutSeconds",
                sanitizeTimeoutSeconds(timeoutSeconds)
            )
        )
    }

    suspend fun adminSetImageSettings(token: String, maxKb: Int, compressPercent: Int) {
        request(
            "PUT",
            "/api/admin/settings",
            token = token,
            body = JSONObject()
                .put("imageMaxKb", sanitizeImageMaxKb(maxKb))
                .put("imageCompressPercent", sanitizeImageCompressPercent(compressPercent))
        )
    }

    suspend fun adminListModels(token: String): List<AiModelConfig> {
        val data = request("GET", "/api/admin/models", token = token)
        return parseArray(data.optJSONArray("models")) { parseModel(it) }
    }

    suspend fun adminAddModel(
        token: String,
        label: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        kind: String = MODEL_KIND_ONLINE
    ): AiModelConfig {
        val body = JSONObject()
            .put("label", label)
            .put("baseUrl", baseUrl)
            .put("model", model)
            .put("kind", sanitizeModelKind(kind))
            .put("enabled", true)
        if (apiKey.isNotBlank()) body.put("apiKey", apiKey)
        val data = request("POST", "/api/admin/models", token = token, body = body)
        return parseModel(data.getJSONObject("model"))
    }

    suspend fun adminBulkAddModels(
        token: String,
        label: String,
        baseUrl: String,
        model: String,
        apiKeys: List<String>,
        kind: String = MODEL_KIND_ONLINE
    ): Int {
        val body = JSONObject()
            .put("label", label)
            .put("baseUrl", baseUrl)
            .put("model", model)
            .put("kind", sanitizeModelKind(kind))
            .put("apiKeys", JSONArray(apiKeys))
        val data = request("POST", "/api/admin/models/bulk", token = token, body = body)
        return data.optInt("created", 0)
    }

    suspend fun adminUpdateModel(
        token: String,
        id: String,
        label: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        enabled: Boolean,
        kind: String = MODEL_KIND_ONLINE
    ): AiModelConfig {
        val body = JSONObject()
            .put("label", label)
            .put("baseUrl", baseUrl)
            .put("model", model)
            .put("kind", sanitizeModelKind(kind))
            .put("enabled", enabled)
        // A blank API key leaves the stored server-side key unchanged.
        if (apiKey.isNotBlank()) body.put("apiKey", apiKey)
        val data = request("PUT", "/api/admin/models/${encode(id)}", token = token, body = body)
        return parseModel(data.getJSONObject("model"))
    }

    suspend fun adminSetModelEnabled(token: String, id: String, enabled: Boolean) {
        request(
            "PUT",
            "/api/admin/models/${encode(id)}",
            token = token,
            body = JSONObject().put("enabled", enabled)
        )
    }

    suspend fun adminMoveModel(token: String, id: String, up: Boolean) {
        request(
            "POST",
            "/api/admin/models/${encode(id)}/move",
            token = token,
            body = JSONObject().put("up", up)
        )
    }

    suspend fun adminMoveModelTo(token: String, id: String, position: String) {
        request(
            "POST",
            "/api/admin/models/${encode(id)}/move",
            token = token,
            body = JSONObject().put("position", position)
        )
    }

    suspend fun adminDeleteModel(token: String, id: String) {
        request("DELETE", "/api/admin/models/${encode(id)}", token = token)
    }

    suspend fun adminTestModel(token: String, id: String, mode: String): ModelTestResult {
        // Local models may cold-start with no server-side time limit, so the
        // admin test request must not be cut off by the normal client timeout.
        val data = requestNoTimeout(
            "POST",
            "/api/admin/models/${encode(id)}/test",
            token = token,
            body = JSONObject().put("mode", mode)
        )
        val r = data.optJSONObject("result") ?: JSONObject()
        return ModelTestResult(
            success = r.optBoolean("success", false),
            latencyMs = r.optInt("latencyMs", 0),
            answer = r.optString("answer"),
            status = r.optString("status"),
            error = r.optString("error"),
            retryAfterMs = r.optLong("retryAfterMs", 0)
        )
    }

    suspend fun adminBulkModelAction(
        token: String,
        ids: List<String>,
        action: String,
        baseUrl: String? = null,
        model: String? = null
    ) {
        val body = JSONObject()
            .put("ids", JSONArray(ids))
            .put("action", action)
        if (baseUrl != null) body.put("baseUrl", baseUrl)
        if (model != null) body.put("model", model)
        request("POST", "/api/admin/models/bulk-action", token = token, body = body)
    }

    suspend fun adminCopyModel(
        token: String,
        id: String,
        apiKey: String,
        label: String
    ): AiModelConfig {
        val data = request(
            "POST",
            "/api/admin/models/${encode(id)}/copy",
            token = token,
            body = JSONObject().put("apiKey", apiKey).put("label", label)
        )
        return parseModel(data.getJSONObject("model"))
    }

    suspend fun adminListQuestions(
        token: String,
        code: String = "",
        query: String = "",
        limit: Int = 100
    ): List<HistoryItem> {
        val sb = StringBuilder("/api/admin/questions?limit=$limit")
        if (code.isNotBlank()) sb.append("&code=${encode(code)}")
        if (query.isNotBlank()) sb.append("&q=${encode(query.trim())}")
        val data = request("GET", sb.toString(), token = token)
        return parseArray(data.optJSONArray("questions")) { parseQuestion(it) }
    }

    suspend fun adminChangePin(token: String, newPin: String) {
        request(
            "PUT",
            "/api/admin/settings/pin",
            token = token,
            body = JSONObject().put("newPin", newPin)
        )
    }

    suspend fun adminConcurrencyAsk(
        token: String,
        text: String = "",
        imageBase64: String = "",
        imageMime: String = "image/jpeg"
    ): ConcurrencyAskResult {
        val body = JSONObject()
        if (text.isNotBlank()) body.put("text", text)
        if (imageBase64.isNotBlank()) {
            body.put("imageBase64", imageBase64)
            body.put("imageMime", imageMime)
        }
        val data = requestNoTimeout(
            "POST",
            "/api/admin/concurrency/ask",
            token = token,
            body = body
        )
        return ConcurrencyAskResult(
            answer = data.optString("answer"),
            latencyMs = data.optLong("latencyMs", 0L),
            modelLabel = data.optString("modelLabel")
        )
    }

    // ---- transport -------------------------------------------------------

    private suspend fun request(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
        timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
        ignoreResponseTimeout: Boolean = false,
        onUploadProgress: ((sent: Long, total: Long) -> Unit)? = null,
        onUploadComplete: (() -> Unit)? = null
    ): JSONObject {
        val builder = Request.Builder()
            .url(BACKEND_BASE_URL + path)
            .header("Accept", "application/json")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        val hasUpload = onUploadProgress != null || onUploadComplete != null
        val bodyBytes = if (body != null) body.toString().toByteArray(Charsets.UTF_8) else null
        val requestBody: RequestBody? = when {
            bodyBytes != null && hasUpload ->
                UploadProgressRequestBody(bodyBytes, jsonType, onUploadProgress, onUploadComplete)
            body != null -> body.toString().toRequestBody(jsonType)
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody(jsonType)
            else -> null
        }
        builder.method(method, requestBody)
        val request = builder.build()

        // Every backend call is bounded by the admin-configured wait time.
        // Upload requests get a separate upload allowance so slow uploads do
        // not consume the response wait timer; the response wait itself still
        // starts only after the upload completes.
        val safeTimeout = sanitizeTimeoutSeconds(timeoutSeconds)
        val callTimeoutMs = if (hasUpload) {
            UPLOAD_TIMEOUT_MS + (safeTimeout + 6L) * 1000L
        } else {
            (safeTimeout + 2L) * 1000L
        }
        val execute: suspend () -> JSONObject = {
            suspendCancellableCoroutine<JSONObject> { continuation ->
                val client = if (ignoreResponseTimeout) longWaitClient else clientFor(safeTimeout)
                val call = client.newCall(request)
                continuation.invokeOnCancellation { runCatching { call.cancel() } }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!continuation.isActive) return
                        val message = when {
                            e is SocketTimeoutException ->
                                "زمان اتصال به سرور به پایان رسید. لطفاً دوباره تلاش کنید."
                            call.isCanceled() -> LOW_INTERNET_MESSAGE
                            else ->
                                "اتصال به سرور برقرار نشد. اینترنت خود را بررسی کنید و دوباره تلاش کنید."
                        }
                        continuation.resumeWithException(ApiException(message, if (call.isCanceled()) 408 else 0))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (!continuation.isActive) {
                            response.close()
                            return
                        }
                        try {
                            val parsed = parseResponseOrThrow(response)
                            if (continuation.isActive) continuation.resume(parsed)
                        } catch (e: ApiException) {
                            if (continuation.isActive) continuation.resumeWithException(e)
                        } catch (e: Exception) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(ApiException("پاسخ نامعتبر از سرور دریافت شد.", 0))
                            }
                        }
                    }
                })
            }
        }
        if (ignoreResponseTimeout) return execute()
        val result = withTimeoutOrNull(callTimeoutMs) { execute() }
        return result ?: throw ApiException(LOW_INTERNET_MESSAGE, 408)
    }

    private fun parseResponseOrThrow(response: Response): JSONObject {
        return response.use { res ->
            val raw = res.body?.string().orEmpty()
            val data = try {
                JSONObject(raw)
            } catch (_: Exception) {
                null
            }
            if (!res.isSuccessful || data == null || !data.optBoolean("ok", false)) {
                val serverMessage = data?.optString("error")?.takeIf { it.isNotBlank() }
                val message = when {
                    serverMessage != null -> serverMessage
                    res.code == 522 || res.code == 524 || res.code == 504 ->
                        "سرویس پاسخ‌گویی در حال حاضر پاسخ نداد. لطفاً چند لحظه بعد دوباره تلاش کنید."
                    else -> "ارتباط با سرور ناموفق بود. لطفاً دوباره تلاش کنید."
                }
                throw ApiException(message, res.code)
            }
            data
        }
    }

    private suspend fun requestNoTimeout(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null
    ): JSONObject = suspendCancellableCoroutine { continuation ->
        val builder = Request.Builder()
            .url(BACKEND_BASE_URL + path)
            .header("Accept", "application/json")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        val requestBody: RequestBody? = when {
            body != null -> body.toString().toRequestBody(jsonType)
            method == "POST" || method == "PUT" -> ByteArray(0).toRequestBody(jsonType)
            else -> null
        }
        builder.method(method, requestBody)
        val call = unlimitedClient.newCall(builder.build())
        continuation.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isActive) return
                val message = when {
                    e is SocketTimeoutException ->
                        "زمان اتصال به سرور به پایان رسید. لطفاً دوباره تلاش کنید."
                    call.isCanceled() -> LOW_INTERNET_MESSAGE
                    else ->
                        "اتصال به سرور برقرار نشد. اینترنت خود را بررسی کنید و دوباره تلاش کنید."
                }
                continuation.resumeWithException(ApiException(message, if (call.isCanceled()) 408 else 0))
            }

            override fun onResponse(call: Call, response: Response) {
                if (!continuation.isActive) {
                    response.close()
                    return
                }
                try {
                    val parsed = parseResponseOrThrow(response)
                    if (continuation.isActive) continuation.resume(parsed)
                } catch (e: ApiException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                } catch (e: Exception) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(ApiException("پاسخ نامعتبر از سرور دریافت شد.", 0))
                    }
                }
            }
        })
    }

    // ---- JSON helpers ----------------------------------------------------

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun parseSession(o: JSONObject): Session = Session(
        nationalCode = o.optString("nationalCode"),
        name = o.optString("name"),
        quotaTotal = o.optInt("quotaTotal", 0),
        quotaRemaining = o.optInt("quotaRemaining", 0),
        isAdmin = o.optBoolean("isAdmin", false),
        inputMode = sanitizeInputMode(o.optString("inputMode", "ocr")),
        theme = sanitizeThemeId(o.optString("theme", "classic")),
        timeoutSeconds = sanitizeTimeoutSeconds(o.optInt("timeoutSeconds", DEFAULT_TIMEOUT_SECONDS)),
        imageMaxKb = sanitizeImageMaxKb(o.optInt("imageMaxKb", DEFAULT_IMAGE_MAX_KB)),
        imageCompressPercent = sanitizeImageCompressPercent(
            o.optInt("imageCompressPercent", DEFAULT_IMAGE_COMPRESS_PERCENT)
        )
    )

    private fun parseUser(o: JSONObject): AppUser {
        val total = o.optInt("quotaTotal", 0).coerceAtLeast(0)
        val remaining = o.optInt("quotaRemaining", 0).coerceIn(0, total)
        return AppUser(
            code = o.optString("code"),
            name = o.optString("name"),
            quotaTotal = total,
            used = total - remaining,
            questionCount = o.optInt("questionCount", 0),
            lastUsedAt = o.optLong("lastUsedAt", 0)
        )
    }

    private fun parseModel(o: JSONObject): AiModelConfig = AiModelConfig(
        id = o.optString("id"),
        label = o.optString("label"),
        baseUrl = o.optString("baseUrl"),
        apiKey = "",
        model = o.optString("model"),
        kind = sanitizeModelKind(o.optString("kind", MODEL_KIND_ONLINE)),
        systemPrompt = o.optString("systemPrompt"),
        enabled = o.optBoolean("enabled", true),
        hasApiKey = o.optBoolean("hasApiKey", false),
        lastStatus = o.optString("lastStatus"),
        lastError = o.optString("lastError"),
        lastLatencyMs = o.optInt("lastLatencyMs", 0),
        lastTestedAt = o.optLong("lastTestedAt", 0),
        lastUsedAt = o.optLong("lastUsedAt", 0),
        cooldownUntil = o.optLong("cooldownUntil", 0),
        useCount = o.optInt("useCount", 0),
        failCount = o.optInt("failCount", 0)
    )

    private fun parseQuestion(o: JSONObject): HistoryItem = HistoryItem(
        id = o.optString("id"),
        code = o.optString("code"),
        name = o.optString("name"),
        question = o.optString("question"),
        answer = o.optString("answer"),
        cached = o.optBoolean("cached", false),
        modelLabel = o.optString("modelLabel"),
        createdAt = o.optLong("createdAt", 0)
    )

    private fun <T> parseArray(array: JSONArray?, mapper: (JSONObject) -> T): List<T> {
        if (array == null) return emptyList()
        val result = ArrayList<T>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            result.add(mapper(item))
        }
        return result
    }
}
