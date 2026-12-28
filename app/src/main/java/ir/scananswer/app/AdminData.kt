package ir.scananswer.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

const val ADMIN_NATIONAL_CODE = "6160069306"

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
    val enabled: Boolean = true
)

/**
 * Persistent storage for users/quotas and AI model settings.
 * Everything is saved in SharedPreferences as JSON so admin changes survive
 * app restarts.
 */
class AppStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("scan_answer_prefs", Context.MODE_PRIVATE)

    private val users = mutableListOf<AppUser>()
    private val aiModels = mutableListOf<AiModelConfig>()

    init {
        loadUsers()
        loadAiModels()
    }

    // ---- users -----------------------------------------------------------

    private fun loadUsers() {
        users.clear()
        val raw = prefs.getString(KEY_USERS, null)
        if (raw != null) {
            try {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    val code = o.optString("code")
                    if (code.isBlank()) continue
                    val total = o.optInt("quotaTotal", 0).coerceAtLeast(0)
                    val used = o.optInt("used", 0).coerceIn(0, total)
                    users.add(AppUser(code, o.optString("name"), total, used))
                }
            } catch (e: Exception) {
                users.clear()
            }
        }
        // One-time cleanup of the old built-in demo accounts. There are no
        // seeded users anymore: the admin creates every real user.
        if (!prefs.getBoolean(KEY_SEED_CLEANED, false)) {
            val removed = users.removeAll { it.code in LEGACY_TEST_CODES }
            prefs.edit().putBoolean(KEY_SEED_CLEANED, true).apply()
            if (removed || raw == null) persistUsers()
        }
    }

    private fun persistUsers() {
        val array = JSONArray()
        for (u in users) {
            array.put(
                JSONObject()
                    .put("code", u.code)
                    .put("name", u.name)
                    .put("quotaTotal", u.quotaTotal)
                    .put("used", u.used)
            )
        }
        prefs.edit().putString(KEY_USERS, array.toString()).apply()
    }

    fun findUser(code: String): AppUser? = users.firstOrNull { it.code == code }

    fun usersSnapshot(): List<AppUser> = users.toList()

    fun sessionFor(code: String): Session? {
        if (code == ADMIN_NATIONAL_CODE) {
            return Session(
                nationalCode = code,
                quotaTotal = -1,
                quotaRemaining = -1,
                isAdmin = true
            )
        }
        val user = findUser(code) ?: return null
        return Session(
            nationalCode = user.code,
            quotaTotal = user.quotaTotal,
            quotaRemaining = user.remaining,
            isAdmin = false
        )
    }

    fun addUser(code: String, name: String, quotaTotal: Int, remaining: Int): String? {
        if (code == ADMIN_NATIONAL_CODE) return "این کد مخصوص ادمین است."
        if (users.any { it.code == code }) return "کاربری با این کد ملی از قبل وجود دارد."
        val total = quotaTotal.coerceAtLeast(0)
        val used = (total - remaining.coerceIn(0, total)).coerceIn(0, total)
        users.add(AppUser(code, name.trim(), total, used))
        persistUsers()
        return null
    }

    fun updateUser(
        originalCode: String,
        newCode: String,
        name: String,
        quotaTotal: Int,
        remaining: Int
    ): String? {
        if (newCode == ADMIN_NATIONAL_CODE) return "این کد مخصوص ادمین است."
        val index = users.indexOfFirst { it.code == originalCode }
        if (index < 0) return "کاربر پیدا نشد."
        if (newCode != originalCode && users.any { it.code == newCode }) {
            return "کاربری با این کد ملی از قبل وجود دارد."
        }
        val total = quotaTotal.coerceAtLeast(0)
        val used = (total - remaining.coerceIn(0, total)).coerceIn(0, total)
        users[index] = AppUser(newCode, name.trim(), total, used)
        persistUsers()
        return null
    }

    fun deleteUser(code: String): Boolean {
        val removed = users.removeAll { it.code == code }
        if (removed) persistUsers()
        return removed
    }

    /** Consumes one question from a normal user, persists, and returns remaining. */
    fun consumeQuestion(code: String): Int {
        if (code == ADMIN_NATIONAL_CODE) return -1
        val index = users.indexOfFirst { it.code == code }
        if (index < 0) throw IllegalArgumentException("کاربر پیدا نشد. دوباره وارد شوید.")
        val user = users[index]
        if (user.remaining <= 0) throw IllegalStateException("سهمیه شما تمام شده است.")
        val updated = user.copy(used = (user.used + 1).coerceAtMost(user.quotaTotal))
        users[index] = updated
        persistUsers()
        return updated.remaining
    }

    // ---- AI models -------------------------------------------------------

    private fun loadAiModels() {
        aiModels.clear()
        // Legacy single-active setting, used only to migrate old installs.
        val legacyActiveId = prefs.getString(KEY_LEGACY_ACTIVE_AI, null)
        val raw = prefs.getString(KEY_AI_MODELS, null) ?: return
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val id = o.optString("id")
                if (id.isBlank()) continue
                val enabled = if (o.has("enabled")) {
                    o.optBoolean("enabled", true)
                } else {
                    // Old schema had no per-model enabled flag.
                    id == legacyActiveId
                }
                aiModels.add(
                    AiModelConfig(
                        id = id,
                        label = o.optString("label"),
                        baseUrl = o.optString("baseUrl"),
                        apiKey = o.optString("apiKey"),
                        model = o.optString("model"),
                        systemPrompt = o.optString("systemPrompt"),
                        enabled = enabled
                    )
                )
            }
        } catch (e: Exception) {
            aiModels.clear()
        }
    }

    private fun persistAiModels() {
        val array = JSONArray()
        for (m in aiModels) {
            array.put(
                JSONObject()
                    .put("id", m.id)
                    .put("label", m.label)
                    .put("baseUrl", m.baseUrl)
                    .put("apiKey", m.apiKey)
                    .put("model", m.model)
                    .put("systemPrompt", m.systemPrompt)
                    .put("enabled", m.enabled)
            )
        }
        prefs.edit()
            .putString(KEY_AI_MODELS, array.toString())
            .remove(KEY_LEGACY_ACTIVE_AI)
            .apply()
    }

    /** All models in fallback order (first enabled model has highest priority). */
    fun aiModelsSnapshot(): List<AiModelConfig> = aiModels.toList()

    /** Enabled models in the order they should be tried. */
    fun enabledAiModels(): List<AiModelConfig> = aiModels.filter { it.enabled }

    fun addAiModel(config: AiModelConfig): String? {
        if (config.label.isBlank()) return "نام مدل را وارد کنید."
        if (config.baseUrl.isBlank()) return "آدرس API را وارد کنید."
        if (config.model.isBlank()) return "شناسه مدل را وارد کنید."
        val created = config.copy(id = UUID.randomUUID().toString())
        aiModels.add(created)
        persistAiModels()
        return null
    }

    fun updateAiModel(originalId: String, updated: AiModelConfig): String? {
        if (updated.label.isBlank()) return "نام مدل را وارد کنید."
        if (updated.baseUrl.isBlank()) return "آدرس API را وارد کنید."
        if (updated.model.isBlank()) return "شناسه مدل را وارد کنید."
        val index = aiModels.indexOfFirst { it.id == originalId }
        if (index < 0) return "مدل پیدا نشد."
        aiModels[index] = updated.copy(id = originalId)
        persistAiModels()
        return null
    }

    fun deleteAiModel(id: String) {
        aiModels.removeAll { it.id == id }
        persistAiModels()
    }

    fun setAiModelEnabled(id: String, enabled: Boolean) {
        val index = aiModels.indexOfFirst { it.id == id }
        if (index < 0) return
        aiModels[index] = aiModels[index].copy(enabled = enabled)
        persistAiModels()
    }

    /** Moves a model up/down in the fallback priority list. */
    fun moveAiModel(id: String, up: Boolean) {
        val index = aiModels.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = if (up) index - 1 else index + 1
        if (target !in aiModels.indices) return
        val item = aiModels.removeAt(index)
        aiModels.add(target, item)
        persistAiModels()
    }

    companion object {
        private const val KEY_USERS = "users_json"
        private const val KEY_AI_MODELS = "ai_models_json"
        private const val KEY_LEGACY_ACTIVE_AI = "active_ai_model_id"
        private const val KEY_SEED_CLEANED = "seed_users_cleaned_v1"
        private val LEGACY_TEST_CODES = setOf("0012345678", "1234567890", "9876543210")
    }
}

private const val DEFAULT_SYSTEM_PROMPT =
    "تو یک دستیار آموزشی فارسی‌زبان هستی. متن سؤال استخراج‌شده از سند را بخوان و " +
        "پاسخ کوتاه، دقیق و کامل بده."

/**
 * Sends the OCR text to an OpenAI-compatible /chat/completions endpoint and
 * returns the assistant's reply.
 */
suspend fun askAiModel(config: AiModelConfig, ocrText: String): String =
    withContext(Dispatchers.IO) {
        val base = config.baseUrl.trim().trimEnd('/')
        if (base.isBlank()) throw IllegalStateException("آدرس API مدل تنظیم نشده است.")
        val endpoint = if (base.endsWith("/chat/completions")) {
            base
        } else {
            "$base/chat/completions"
        }
        val prompt = config.systemPrompt.ifBlank { DEFAULT_SYSTEM_PROMPT }
        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "system")
                    .put("content", prompt)
            )
            .put(
                JSONObject()
                    .put("role", "user")
                    .put(
                        "content",
                        "متن سؤال استخراج‌شده از سند:\n${ocrText.trim()}"
                    )
            )
        val body = JSONObject()
            .put("model", config.model.trim())
            .put("messages", messages)
            .put("temperature", 0.2)

        val connection = URL(endpoint).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 25_000
            connection.readTimeout = 90_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", "application/json")
            if (config.apiKey.isNotBlank()) {
                connection.setRequestProperty("Authorization", "Bearer ${config.apiKey.trim()}")
            }
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(payload) }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                val detail = responseText.replace(Regex("\\s+"), " ").trim().take(200)
                throw IllegalStateException("خطای API مدل (HTTP $status)${if (detail.isNotBlank()) ": $detail" else ""}")
            }
            val json = JSONObject(responseText)
            val content = json.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
            if (content.isNullOrBlank()) {
                throw IllegalStateException("پاسخ خالی از مدل هوش مصنوعی دریافت شد.")
            }
            content
        } finally {
            connection.disconnect()
        }
    }
