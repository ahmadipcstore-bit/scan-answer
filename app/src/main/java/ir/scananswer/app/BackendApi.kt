package ir.scananswer.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

const val ADMIN_NATIONAL_CODE = "6160069306"
const val BACKEND_BASE_URL = "https://scan-answer-api.alikhan6076.workers.dev"

data class Session(
    val nationalCode: String,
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
    private const val WORKER_HOST = "scan-answer-api.alikhan6076.workers.dev"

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

    private val workerDns = object : Dns {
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
        .readTimeout(100, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .callTimeout(112, TimeUnit.SECONDS)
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
        systemPrompt: String
    ): AiModelConfig {
        val body = JSONObject()
            .put("label", label)
            .put("baseUrl", baseUrl)
            .put("model", model)
            .put("systemPrompt", systemPrompt)
            .put("enabled", true)
        if (apiKey.isNotBlank()) body.put("apiKey", apiKey)
        val data = request("POST", "/api/admin/models", token = token, body = body)
        return parseModel(data.getJSONObject("model"))
    }

    suspend fun adminUpdateModel(
        token: String,
        id: String,
        label: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        systemPrompt: String,
        enabled: Boolean
    ): AiModelConfig {
        val body = JSONObject()
            .put("label", label)
            .put("baseUrl", baseUrl)
            .put("model", model)
            .put("systemPrompt", systemPrompt)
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
    ): JSONObject = withContext(Dispatchers.IO) {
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

        try {
            client.newCall(builder.build()).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val data = try {
                    JSONObject(raw)
                } catch (_: Exception) {
                    null
                }
                if (!response.isSuccessful || data == null || !data.optBoolean("ok", false)) {
                    val serverMessage = data?.optString("error")?.takeIf { it.isNotBlank() }
                    val message = when {
                        serverMessage != null -> serverMessage
                        response.code == 522 || response.code == 524 || response.code == 504 ->
                            "سرویس پاسخ‌گویی در حال حاضر پاسخ نداد. لطفاً چند لحظه بعد دوباره تلاش کنید."
                        else -> "ارتباط با سرور ناموفق بود. لطفاً دوباره تلاش کنید."
                    }
                    throw ApiException(message, response.code)
                }
                data
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ApiException("زمان اتصال به سرور به پایان رسید. لطفاً دوباره تلاش کنید.", 0)
        } catch (e: Exception) {
            throw ApiException(
                "اتصال به سرور برقرار نشد. اینترنت خود را بررسی کنید و دوباره تلاش کنید.",
                0
            )
        }
    }

    // ---- JSON helpers ----------------------------------------------------

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun parseSession(o: JSONObject): Session = Session(
        nationalCode = o.optString("nationalCode"),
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
