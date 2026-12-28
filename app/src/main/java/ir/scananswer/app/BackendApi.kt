package ir.scananswer.app

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

const val SERVER_TIMEOUT_SECONDS = 30
const val SERVER_TIMEOUT_MS = SERVER_TIMEOUT_SECONDS * 1000L
const val LOW_INTERNET_MESSAGE =
    "کیفیت اینترنت شما پایین است. لطفاً اتصال خود را بررسی کرده و دوباره تلاش کنید."

const val ADMIN_NATIONAL_CODE = "6160069306"
const val BACKEND_BASE_URL = "https://scan-answer-api.alikhan6076.workers.dev"

data class Session(
    val nationalCode: String,
    val name: String = "",
    val quotaTotal: Int,
    val quotaRemaining: Int,
    val isAdmin: Boolean = false
)

data class AppUser(
    val code: String,
    val name: String,
    val quotaTotal: Int,
    val used: Int
) {
    val remaining: Int get() = (quotaTotal - used).coerceAtLeast(0)
}

data class AiModelConfig(
    val id: String,
    val label: String,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val systemPrompt: String,
    val enabled: Boolean = true,
    val hasApiKey: Boolean = false
)

data class AskResult(
    val answer: String,
    val quotaRemaining: Int
)

class ApiException(message: String, val statusCode: Int = 0) : Exception(message)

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

    private val client = OkHttpClient.Builder()
        .dns(workerDns)
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(29, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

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

    suspend fun ask(token: String, text: String): AskResult {
        val data = request(
            "POST",
            "/api/ask",
            token = token,
            body = JSONObject().put("text", text)
        )
        return AskResult(
            answer = data.optString("answer"),
            quotaRemaining = data.optInt("quotaRemaining", 0)
        )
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

    suspend fun adminGetSystemPrompt(token: String): String {
        val data = request("GET", "/api/admin/settings", token = token)
        return data.optString("systemPrompt")
    }

    suspend fun adminSetSystemPrompt(token: String, systemPrompt: String) {
        request(
            "PUT",
            "/api/admin/settings",
            token = token,
            body = JSONObject().put("systemPrompt", systemPrompt)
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
        model: String
    ): AiModelConfig {
        val body = JSONObject()
            .put("label", label)
            .put("baseUrl", baseUrl)
            .put("model", model)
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
        apiKeys: List<String>
    ): Int {
        val body = JSONObject()
            .put("label", label)
            .put("baseUrl", baseUrl)
            .put("model", model)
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
        enabled: Boolean
    ): AiModelConfig {
        val body = JSONObject()
            .put("label", label)
            .put("baseUrl", baseUrl)
            .put("model", model)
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

    suspend fun adminDeleteModel(token: String, id: String) {
        request("DELETE", "/api/admin/models/${encode(id)}", token = token)
    }

    // ---- transport -------------------------------------------------------

    private suspend fun request(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null
    ): JSONObject {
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
        val request = builder.build()

        // Every backend call is bounded by 30 seconds. Cancelling the OkHttp call
        // on timeout (via coroutine cancellation) also stops the socket wait.
        val result = withTimeoutOrNull(SERVER_TIMEOUT_MS) {
            suspendCancellableCoroutine<JSONObject> { continuation ->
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
                            val parsed = response.use { res ->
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
        return result ?: throw ApiException(LOW_INTERNET_MESSAGE, 408)
    }

    // ---- JSON helpers ----------------------------------------------------

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun parseSession(o: JSONObject): Session = Session(
        nationalCode = o.optString("nationalCode"),
        name = o.optString("name"),
        quotaTotal = o.optInt("quotaTotal", 0),
        quotaRemaining = o.optInt("quotaRemaining", 0),
        isAdmin = o.optBoolean("isAdmin", false)
    )

    private fun parseUser(o: JSONObject): AppUser {
        val total = o.optInt("quotaTotal", 0).coerceAtLeast(0)
        val remaining = o.optInt("quotaRemaining", 0).coerceIn(0, total)
        return AppUser(
            code = o.optString("code"),
            name = o.optString("name"),
            quotaTotal = total,
            used = total - remaining
        )
    }

    private fun parseModel(o: JSONObject): AiModelConfig = AiModelConfig(
        id = o.optString("id"),
        label = o.optString("label"),
        baseUrl = o.optString("baseUrl"),
        apiKey = "",
        model = o.optString("model"),
        systemPrompt = o.optString("systemPrompt"),
        enabled = o.optBoolean("enabled", true),
        hasApiKey = o.optBoolean("hasApiKey", false)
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
