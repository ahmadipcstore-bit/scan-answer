package ir.scananswer.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

private val AdminTeal = Color(0xFF0AA6A6)
private val AdminInk = Color(0xFF102A43)
private val AdminMuted = Color(0xFF627D98)
private val AdminBg = Color(0xFFF4FAFA)
private val AdminRed = Color(0xFFC62828)
private val AdminGreen = Color(0xFF1B7F3B)

private data class ConcurrencyItem(
    val id: String,
    val uri: Uri,
    val text: String = "",
    val ocrDone: Boolean = false,
    val ocrError: String? = null,
    val status: String = "ready",
    val startedAt: Long = 0L,
    val elapsedMs: Long = 0L,
    val answer: String = "",
    val error: String = "",
    val modelLabel: String = ""
)

private fun formatKilobytes(bytes: Long): String {
    val kb = bytes / 1024.0
    val text = if (kb >= 100.0) {
        toPersianDigits(String.format(Locale.US, "%.0f", kb))
    } else {
        toPersianDigits(String.format(Locale.US, "%.1f", kb))
    }
    return "$text کیلوبایت"
}

private fun formatConcurrencyElapsed(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    if (safe < 1000L) {
        return toPersianDigits(safe.toString()) + " میلی‌ثانیه"
    }
    val seconds = safe / 1000.0
    if (seconds < 60.0) {
        return toPersianDigits(String.format(Locale.US, "%.1f", seconds)) + " ثانیه"
    }
    val minutes = (safe / 60000L).toInt()
    val remainingSeconds = ((safe % 60000L) / 1000L).toInt()
    return toPersianDigits(minutes.toString()) + " دقیقه و " +
        toPersianDigits(remainingSeconds.toString()) + " ثانیه"
}

@Composable
fun AdminPanelScreen(
    token: String,
    onAuthExpired: () -> Unit,
    onBack: () -> Unit,
    onSettingsChanged: (
        themeId: String,
        inputMode: String,
        timeoutSeconds: Int,
        imageMaxKb: Int,
        imageCompressPercent: Int
    ) -> Unit,
    onOcr: suspend (Uri) -> KetabOcr.OcrResult
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var users by remember { mutableStateOf<List<AppUser>>(emptyList()) }
    var models by remember { mutableStateOf<List<AiModelConfig>>(emptyList()) }
    var systemPrompt by remember { mutableStateOf("") }
    var systemPromptDraft by remember { mutableStateOf("") }
    var inputMode by remember { mutableStateOf("ocr") }
    var themeId by remember { mutableStateOf("classic") }
    var timeoutSeconds by remember { mutableStateOf(DEFAULT_TIMEOUT_SECONDS) }
    var imageMaxKb by remember { mutableStateOf(DEFAULT_IMAGE_MAX_KB) }
    var imageCompressPercent by remember { mutableStateOf(DEFAULT_IMAGE_COMPRESS_PERCENT) }
    var imageMaxKbInput by remember { mutableStateOf(DEFAULT_IMAGE_MAX_KB.toString()) }
    var imageCompressPercentInput by remember { mutableStateOf(DEFAULT_IMAGE_COMPRESS_PERCENT.toString()) }
    var imageSettingsMessage by remember { mutableStateOf<String?>(null) }
    var compressionTestUri by remember { mutableStateOf<Uri?>(null) }
    var compressionCameraOpen by remember { mutableStateOf(false) }
    var compressionCropUri by remember { mutableStateOf<Uri?>(null) }
    var compressionRunKey by remember { mutableStateOf(0) }
    var compressionBusy by remember { mutableStateOf(false) }
    var compressionResult by remember { mutableStateOf<ImageCompressionResult?>(null) }
    var compressionError by remember { mutableStateOf<String?>(null) }
    var compressionSavedMessage by remember { mutableStateOf<String?>(null) }
    var activeTab by remember { mutableStateOf(0) }
    var loadedOnce by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var busyAction by remember { mutableStateOf(false) }
    var busyActionStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var busyMessage by remember { mutableStateOf("در حال ارسال درخواست به سرور…") }
    var screenError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var timeoutPrompt by remember { mutableStateOf<TimeoutPrompt?>(null) }

    var selectedModelIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showingBulkEdit by remember { mutableStateOf(false) }
    var bulkDeleteConfirm by remember { mutableStateOf(false) }
    var copyingModel by remember { mutableStateOf<AiModelConfig?>(null) }
    var showChangePin by remember { mutableStateOf(false) }
    var testSummary by remember { mutableStateOf<String?>(null) }
    var promptTestResults by remember { mutableStateOf<List<Pair<String, ModelTestResult>>?>(null) }
    var viewingHistory by remember { mutableStateOf<AppUser?>(null) }
    var userQuery by remember { mutableStateOf("") }
    var questionQuery by remember { mutableStateOf("") }
    var adminQuestions by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }
    var questionsReloadKey by remember { mutableStateOf(0) }
    var questionsLoading by remember { mutableStateOf(false) }

    var showAddUser by remember { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<AppUser?>(null) }
    var deletingUser by remember { mutableStateOf<AppUser?>(null) }

    var concurrencyItems by remember { mutableStateOf<List<ConcurrencyItem>>(emptyList()) }
    var concurrencyRunning by remember { mutableStateOf(false) }
    var concurrencyTick by remember { mutableStateOf(0L) }
    var concurrencyCameraOpen by remember { mutableStateOf(false) }
    var concurrencyCropQueue by remember { mutableStateOf<List<Uri>>(emptyList()) }
    val concurrencyGalleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            concurrencyCropQueue = concurrencyCropQueue + uris
        }
    }
    val compressionGalleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            compressionResult = null
            compressionError = null
            compressionSavedMessage = null
            compressionTestUri = null
            compressionCropUri = uri
        }
    }
    val compressionSaveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/jpeg")
    ) { uri ->
        val result = compressionResult
        if (uri != null && result != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            output.write(result.bytes)
                        } ?: throw IllegalStateException("مقصد ذخیره باز نشد.")
                    }
                    compressionSavedMessage = "فایل فشرده با موفقیت ذخیره شد."
                } catch (e: Exception) {
                    compressionSavedMessage = "ذخیره فشرده نشد: ${e.message ?: "خطای نامشخص"}"
                }
            }
        }
    }

    var showAddModel by remember { mutableStateOf(false) }
    var showBulkAddModel by remember { mutableStateOf(false) }
    var editingModel by remember { mutableStateOf<AiModelConfig?>(null) }
    var deletingModel by remember { mutableStateOf<AiModelConfig?>(null) }

    suspend fun perform(block: suspend () -> Unit): String? {
        return try {
            block()
            reloadKey += 1
            null
        } catch (e: ApiException) {
            if (e.statusCode == 401) onAuthExpired()
            e.message ?: "عملیات ناموفق بود."
        } catch (e: Exception) {
            e.message ?: "عملیات ناموفق بود."
        }
    }

    fun runAction(block: suspend () -> Unit) {
        if (busyAction) return
        scope.launch {
            busyAction = true
            busyMessage = "در حال ارسال درخواست به سرور…"
            busyActionStartedAt = SystemClock.elapsedRealtime()
            timeoutPrompt = null
            screenError = null
            val error = perform(block)
            busyAction = false
            if (error != null) {
                screenError = error
                if (error == LOW_INTERNET_MESSAGE) {
                    timeoutPrompt = TimeoutPrompt(retry = { runAction(block) })
                }
            }
        }
    }

    fun changeInputMode(mode: String) {
        if (busyAction || inputMode == mode) return
        val previous = inputMode
        runAction {
            inputMode = mode
            try {
                BackendApi.adminSetInputMode(token, mode)
                onSettingsChanged(themeId, mode, timeoutSeconds, imageMaxKb, imageCompressPercent)
            } catch (e: Exception) {
                inputMode = previous
                throw e
            }
        }
    }

    fun changeTheme(newTheme: String) {
        val target = sanitizeThemeId(newTheme)
        if (busyAction || themeId == target) return
        val previous = themeId
        themeId = target
        runAction {
            try {
                BackendApi.adminSetTheme(token, target)
                onSettingsChanged(target, inputMode, timeoutSeconds, imageMaxKb, imageCompressPercent)
            } catch (e: Exception) {
                themeId = previous
                throw e
            }
        }
    }

    fun changeTimeout(newSeconds: Int) {
        val target = sanitizeTimeoutSeconds(newSeconds)
        if (busyAction || timeoutSeconds == target) return
        val previous = timeoutSeconds
        timeoutSeconds = target
        runAction {
            try {
                BackendApi.adminSetTimeoutSeconds(token, target)
                onSettingsChanged(themeId, inputMode, target, imageMaxKb, imageCompressPercent)
            } catch (e: Exception) {
                timeoutSeconds = previous
                throw e
            }
        }
    }

    fun saveImageSettings() {
        val kb = imageMaxKbInput.trim().toIntOrNull()
        val percent = imageCompressPercentInput.trim().toIntOrNull()
        if (kb == null || kb < MIN_IMAGE_MAX_KB || kb > MAX_IMAGE_MAX_KB) {
            imageSettingsMessage = "حداکثر حجم تصویر باید بین ${MIN_IMAGE_MAX_KB} تا ${MAX_IMAGE_MAX_KB} کیلوبایت باشد."
            return
        }
        if (percent == null || percent < MIN_IMAGE_COMPRESS_PERCENT || percent > MAX_IMAGE_COMPRESS_PERCENT) {
            imageSettingsMessage = "درصد کاهش حجم باید بین ${MIN_IMAGE_COMPRESS_PERCENT} تا ${MAX_IMAGE_COMPRESS_PERCENT} باشد."
            return
        }
        if (busyAction) return
        imageSettingsMessage = null
        runAction {
            BackendApi.adminSetImageSettings(token, kb, percent)
            imageMaxKb = kb
            imageCompressPercent = percent
            onSettingsChanged(themeId, inputMode, timeoutSeconds, kb, percent)
            imageSettingsMessage = "تنظیمات فشرده‌سازی تصویر ذخیره شد."
        }
    }

    fun runTestModels(targets: List<AiModelConfig>, mode: String) {
        if (busyAction || targets.isEmpty()) return
        scope.launch {
            busyAction = true
            busyActionStartedAt = SystemClock.elapsedRealtime()
            busyMessage = if (mode == "prompt") "در حال تست پرامپت مدل‌ها…" else "در حال تست مدل‌ها…"
            timeoutPrompt = null
            screenError = null
            testSummary = null
            val results = ArrayList<Pair<String, ModelTestResult>>()
            for ((index, target) in targets.withIndex()) {
                busyMessage = "تست ${target.label} (${index + 1} از ${targets.size})…"
                try {
                    val result = BackendApi.adminTestModel(token, target.id, mode)
                    results.add(target.label to result)
                    if (mode == "basic") {
                        val okCount = results.count { it.second.success }
                        testSummary = "نتیجهٔ تست: ${okCount} موفق از ${results.size} — آخرین: ${target.label} " +
                            if (result.success) "✅ (${result.latencyMs} میلی‌ثانیه)" else "❌ ${result.error.take(120)}"
                    }
                } catch (e: ApiException) {
                    if (e.statusCode == 401) {
                        onAuthExpired()
                        busyAction = false
                        return@launch
                    }
                    results.add(target.label to ModelTestResult(false, 0, "", "error", e.message ?: "خطای ارتباط با سرور"))
                    if (e.statusCode == 408) {
                        screenError = LOW_INTERNET_MESSAGE
                        break
                    }
                } catch (e: Exception) {
                    results.add(target.label to ModelTestResult(false, 0, "", "error", e.message ?: "خطای نامشخص"))
                }
            }
            busyAction = false
            if (mode == "prompt") {
                promptTestResults = results.toList()
            } else {
                val okCount = results.count { it.second.success }
                var summary = "تست مدل‌ها تمام شد: $okCount موفق از ${results.size}"
                val firstFail = results.firstOrNull { !it.second.success }
                if (firstFail != null) summary += " — خطای «${firstFail.first}»: ${firstFail.second.error.take(160)}"
                testSummary = summary
            }
            reloadKey += 1
        }
    }

    fun updateConcurrencyItem(id: String, transform: (ConcurrencyItem) -> ConcurrencyItem) {
        concurrencyItems = concurrencyItems.map { item ->
            if (item.id == id) transform(item) else item
        }
    }

    fun addCroppedConcurrencyImage(croppedUri: Uri) {
        val modeAtAdd = inputMode
        scope.launch {
            var text = ""
            var ocrDone = false
            var ocrError: String? = null
            if (modeAtAdd != "vision") {
                try {
                    val result = onOcr(croppedUri)
                    text = result.text
                    ocrDone = true
                } catch (e: Exception) {
                    ocrError = "خواندن متن ناموفق بود: ${e.message ?: "خطای نامشخص"}"
                    ocrDone = true
                }
            }
            concurrencyItems = concurrencyItems + ConcurrencyItem(
                id = UUID.randomUUID().toString(),
                uri = croppedUri,
                text = text,
                ocrDone = ocrDone,
                ocrError = ocrError
            )
            concurrencyCropQueue = concurrencyCropQueue.drop(1)
        }
    }

    fun sendConcurrencyTests() {
        if (concurrencyRunning || concurrencyItems.isEmpty()) return
        val snapshot = concurrencyItems
        val sendMode = inputMode
        val startedAll = SystemClock.elapsedRealtime()
        concurrencyRunning = true
        concurrencyTick = startedAll
        concurrencyItems = snapshot.map {
            it.copy(
                status = "running",
                startedAt = startedAll,
                elapsedMs = 0L,
                answer = "",
                error = "",
                modelLabel = ""
            )
        }
        scope.launch {
            try {
                coroutineScope {
                    snapshot.forEach { item ->
                        launch {
                            try {
                                if (sendMode == "vision") {
                                    val base64 = withContext(Dispatchers.IO) {
                                        encodeImageBase64ForUpload(
                                            context,
                                            item.uri,
                                            imageMaxKb,
                                            imageCompressPercent
                                        )
                                    }
                                    val result = BackendApi.adminConcurrencyAsk(
                                        token = token,
                                        imageBase64 = base64,
                                        imageMime = "image/jpeg"
                                    )
                                    val elapsed = SystemClock.elapsedRealtime() - startedAll
                                    updateConcurrencyItem(item.id) {
                                        it.copy(
                                            status = "success",
                                            elapsedMs = elapsed,
                                            answer = result.answer,
                                            modelLabel = result.modelLabel
                                        )
                                    }
                                } else {
                                    var effectiveText = item.text
                                    if (!item.ocrDone) {
                                        val ocr = onOcr(item.uri)
                                        effectiveText = ocr.text
                                        updateConcurrencyItem(item.id) {
                                            it.copy(
                                                text = ocr.text,
                                                ocrDone = true,
                                                ocrError = null
                                            )
                                        }
                                    }
                                    if (effectiveText.isBlank()) {
                                        throw IllegalStateException("متن سؤال خالی است.")
                                    }
                                    val imageBase64 = if (sendMode == "both") {
                                        withContext(Dispatchers.IO) {
                                            encodeImageBase64ForUpload(
                                                context,
                                                item.uri,
                                                imageMaxKb,
                                                imageCompressPercent
                                            )
                                        }
                                    } else ""
                                    val result = BackendApi.adminConcurrencyAsk(
                                        token = token,
                                        text = effectiveText,
                                        imageBase64 = imageBase64,
                                        imageMime = "image/jpeg"
                                    )
                                    val elapsed = SystemClock.elapsedRealtime() - startedAll
                                    updateConcurrencyItem(item.id) {
                                        it.copy(
                                            status = "success",
                                            elapsedMs = elapsed,
                                            answer = result.answer,
                                            modelLabel = result.modelLabel
                                        )
                                    }
                                }
                            } catch (e: ApiException) {
                                if (e.statusCode == 401) onAuthExpired()
                                val elapsed = SystemClock.elapsedRealtime() - startedAll
                                updateConcurrencyItem(item.id) {
                                    it.copy(
                                        status = "error",
                                        elapsedMs = elapsed,
                                        error = e.message ?: "ارسال ناموفق بود."
                                    )
                                }
                            } catch (e: Exception) {
                                val elapsed = SystemClock.elapsedRealtime() - startedAll
                                updateConcurrencyItem(item.id) {
                                    it.copy(
                                        status = "error",
                                        elapsedMs = elapsed,
                                        error = e.message ?: "ارسال ناموفق بود."
                                    )
                                }
                            }
                        }
                    }
                }
            } finally {
                concurrencyRunning = false
                concurrencyTick = SystemClock.elapsedRealtime()
            }
        }
    }

    LaunchedEffect(concurrencyRunning) {
        while (concurrencyRunning) {
            concurrencyTick = SystemClock.elapsedRealtime()
            delay(100)
        }
        concurrencyTick = SystemClock.elapsedRealtime()
    }

    BackHandler(enabled = concurrencyCameraOpen || concurrencyCropQueue.isNotEmpty()) {
        if (concurrencyCameraOpen) {
            concurrencyCameraOpen = false
        } else {
            concurrencyCropQueue = emptyList()
        }
    }
    BackHandler(enabled = compressionCameraOpen || compressionCropUri != null) {
        if (compressionCameraOpen) {
            compressionCameraOpen = false
        } else {
            compressionCropUri = null
        }
    }

    LaunchedEffect(questionsReloadKey) {
        questionsLoading = true
        try {
            adminQuestions = BackendApi.adminListQuestions(token, query = questionQuery, limit = 50)
        } catch (e: ApiException) {
            if (e.statusCode == 401) onAuthExpired()
            else if (e.statusCode != 408) screenError = e.message ?: "دریافت سؤال‌ها ناموفق بود."
        } catch (e: Exception) {
            screenError = e.message ?: "دریافت سؤال‌ها ناموفق بود."
        } finally {
            questionsLoading = false
        }
    }

    LaunchedEffect(compressionRunKey) {
        if (compressionRunKey == 0) return@LaunchedEffect
        val uri = compressionTestUri ?: return@LaunchedEffect
        val kb = imageMaxKbInput.trim().toIntOrNull()
        val percent = imageCompressPercentInput.trim().toIntOrNull()
        if (kb == null || kb < MIN_IMAGE_MAX_KB || kb > MAX_IMAGE_MAX_KB) {
            compressionError = "حداکثر حجم تصویر باید بین ${MIN_IMAGE_MAX_KB} تا ${MAX_IMAGE_MAX_KB} کیلوبایت باشد."
            compressionResult = null
            return@LaunchedEffect
        }
        if (percent == null || percent < MIN_IMAGE_COMPRESS_PERCENT || percent > MAX_IMAGE_COMPRESS_PERCENT) {
            compressionError = "درصد کاهش حجم باید بین ${MIN_IMAGE_COMPRESS_PERCENT} تا ${MAX_IMAGE_COMPRESS_PERCENT} باشد."
            compressionResult = null
            return@LaunchedEffect
        }
        compressionBusy = true
        compressionResult = null
        compressionError = null
        compressionSavedMessage = null
        try {
            compressionResult = withContext(Dispatchers.IO) {
                compressImageForUpload(context, uri, kb, percent)
            }
        } catch (e: Exception) {
            compressionError = e.message ?: "فشرده‌سازی تصویر ناموفق بود."
        } finally {
            compressionBusy = false
        }
    }

    LaunchedEffect(reloadKey) {
        loading = true
        loadingStartedAt = SystemClock.elapsedRealtime()
        try {
            val loadedUsers = BackendApi.adminListUsers(token)
            val loadedSettings = BackendApi.adminGetSettings(token)
            val loadedModels = BackendApi.adminListModels(token)
            users = loadedUsers
            systemPrompt = loadedSettings.systemPrompt
            systemPromptDraft = loadedSettings.systemPrompt
            inputMode = loadedSettings.inputMode
            themeId = loadedSettings.theme
            timeoutSeconds = loadedSettings.timeoutSeconds
            imageMaxKb = loadedSettings.imageMaxKb
            imageCompressPercent = loadedSettings.imageCompressPercent
            imageMaxKbInput = loadedSettings.imageMaxKb.toString()
            imageCompressPercentInput = loadedSettings.imageCompressPercent.toString()
            // Active models are always shown first; within each group the
            // server order (priority) is preserved.
            models = loadedModels.sortedByDescending { it.enabled }
            selectedModelIds = selectedModelIds.filter { id -> loadedModels.any { it.id == id } }.toSet()
            loadedOnce = true
            screenError = null
        } catch (e: ApiException) {
            if (e.statusCode == 401) {
                onAuthExpired()
            } else if (e.statusCode == 408) {
                screenError = LOW_INTERNET_MESSAGE
                timeoutPrompt = TimeoutPrompt(retry = { reloadKey += 1 })
            } else {
                screenError = e.message ?: "دریافت اطلاعات ناموفق بود."
            }
        } catch (e: Exception) {
            screenError = e.message ?: "دریافت اطلاعات ناموفق بود."
        } finally {
            loading = false
        }
    }

    if (compressionCameraOpen) {
        CameraScreen(
            onCaptured = { uri ->
                compressionCameraOpen = false
                compressionCropUri = uri
            },
            onCancel = { compressionCameraOpen = false }
        )
        return
    }
    compressionCropUri?.let { uri ->
        CropScreen(
            uri = uri,
            useTextBoundsFallback = false,
            onCropped = { cropped ->
                compressionCropUri = null
                compressionResult = null
                compressionError = null
                compressionSavedMessage = null
                compressionTestUri = cropped
                compressionRunKey += 1
            },
            onRetake = {
                compressionCropUri = null
                compressionCameraOpen = true
            },
            onCancel = { compressionCropUri = null }
        )
        return
    }
    if (concurrencyCameraOpen) {
        CameraScreen(
            onCaptured = { uri ->
                concurrencyCameraOpen = false
                concurrencyCropQueue = listOf(uri) + concurrencyCropQueue
            },
            onCancel = { concurrencyCameraOpen = false }
        )
        return
    }
    if (concurrencyCropQueue.isNotEmpty()) {
        CropScreen(
            uri = concurrencyCropQueue.first(),
            useTextBoundsFallback = inputMode != "vision",
            onCropped = { cropped -> addCroppedConcurrencyImage(cropped) },
            onRetake = {
                concurrencyCropQueue = concurrencyCropQueue.drop(1)
                concurrencyCameraOpen = true
            },
            onCancel = { concurrencyCropQueue = emptyList() }
        )
        return
    }

    Box(modifier = Modifier.fillMaxSize().background(AdminBg)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "بازگشت",
                    tint = AdminInk
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "پنل مدیریت",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AdminInk
                )
                Text(
                    "نسخه ${BuildConfig.VERSION_NAME}",
                    fontSize = 12.sp,
                    color = AdminMuted
                )
            }
            if (loading || busyAction) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    color = AdminTeal,
                    strokeWidth = 2.dp
                )
            }
        }

        if (screenError != null) {
            Spacer(Modifier.height(12.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF5F5)),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(
                        screenError ?: "",
                        color = AdminRed,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                    TextButton(
                        onClick = {
                            screenError = null
                            reloadKey += 1
                        },
                        enabled = !loading
                    ) {
                        Text("تلاش دوباره", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

            if (!loadedOnce) {
            Spacer(Modifier.height(18.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = AdminTeal,
                                strokeWidth = 2.dp
                            )
                        }
                        Text(
                            if (loading) "در حال دریافت اطلاعات از سرور…" else "اطلاعات از سرور دریافت نشد.",
                            color = AdminMuted,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (loading) {
                        Spacer(Modifier.height(12.dp))
                        ServerWaitTimerLine(startedAt = loadingStartedAt)
                    }
                }
            }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AdminTabChip("کاربران", activeTab == 0) { activeTab = 0 }
                    AdminTabChip("مدل‌ها", activeTab == 1) { activeTab = 1 }
                    AdminTabChip("سؤال‌ها", activeTab == 2) { activeTab = 2 }
                    AdminTabChip("تست همزمانی", activeTab == 3) { activeTab = 3 }
                    AdminTabChip("تنظیمات", activeTab == 4) { activeTab = 4 }
                }
                Spacer(Modifier.height(4.dp))
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        0 -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 16.dp)
                        ) {
                            Spacer(Modifier.height(4.dp))
            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("کاربران و سهمیه‌ها", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = AdminInk)
                    Text("افزودن، ویرایش و حذف کد ملی و سهمیه", color = AdminMuted, fontSize = 13.sp)
                }
                TextButton(
                    onClick = { showAddUser = true },
                    enabled = !busyAction
                ) {
                    Text("+ افزودن", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = userQuery,
                onValueChange = { userQuery = it },
                label = { Text("جستجوی کاربر (نام یا کد ملی)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        val sb = StringBuilder("code,name,quotaTotal,remaining,questions,lastUsed\n")
                        for (u in users) {
                            sb.append(csvCell(u.code)).append(',')
                                .append(csvCell(u.name)).append(',')
                                .append(u.quotaTotal).append(',')
                                .append(u.remaining).append(',')
                                .append(u.questionCount).append(',')
                                .append(csvCell(if (u.lastUsedAt > 0) formatTimestamp(u.lastUsedAt) else ""))
                                .append('\n')
                        }
                        sharePlainText(context, "گزارش کاربران", sb.toString())
                    },
                    enabled = users.isNotEmpty() && !busyAction
                ) {
                    Text("خروجی CSV کاربران", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }

            val filteredUsers = users.filter { u ->
                val q = userQuery.trim()
                q.isEmpty() || u.code.contains(q) || u.name.contains(q, ignoreCase = true)
            }
            if (users.isEmpty()) {
                Text("هنوز کاربری ثبت نشده است.", color = AdminMuted)
                Spacer(Modifier.height(8.dp))
            } else if (filteredUsers.isEmpty()) {
                Text("کاربری با این جستجو پیدا نشد.", color = AdminMuted)
                Spacer(Modifier.height(8.dp))
            } else {
                for (user in filteredUsers) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (user.name.isBlank()) "بدون نام" else user.name,
                                    fontWeight = FontWeight.Bold,
                                    color = AdminInk
                                )
                                Text(user.code, color = AdminMuted, fontSize = 14.sp)
                                Text(
                                    "سهمیه: ${user.remaining} از ${user.quotaTotal}",
                                    color = AdminTeal,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    "سؤال‌ها: ${user.questionCount} • آخرین استفاده: " +
                                        if (user.lastUsedAt > 0) formatTimestamp(user.lastUsedAt) else "بدون سؤال",
                                    color = AdminMuted,
                                    fontSize = 12.sp
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                TextButton(
                                    onClick = { viewingHistory = user },
                                    enabled = !busyAction
                                ) {
                                    Text("سابقه", fontSize = 13.sp)
                                }
                                TextButton(
                                    onClick = { editingUser = user },
                                    enabled = !busyAction
                                ) {
                                    Text("ویرایش", fontSize = 13.sp)
                                }
                                TextButton(
                                    onClick = { deletingUser = user },
                                    enabled = !busyAction
                                ) {
                                    Text("حذف", color = AdminRed, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }

                        }

                        1 -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 16.dp)
                        ) {
                            Spacer(Modifier.height(4.dp))
            Spacer(Modifier.height(22.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("مدل‌های هوش مصنوعی", fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = AdminInk)
                    Text(
                        "چند مدل می‌توانند هم‌زمان فعال باشند؛ به ترتیب لیست امتحان می‌شوند و در صورت خطا یا پایان سهمیه، مدل بعدی پاسخ می‌دهد.",
                        color = AdminMuted,
                        fontSize = 12.sp
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { showBulkAddModel = true },
                    enabled = !busyAction
                ) {
                    Text("افزودن گروهی کلیدها", fontWeight = FontWeight.Bold)
                }
                TextButton(
                    onClick = { showAddModel = true },
                    enabled = !busyAction
                ) {
                    Text("+ افزودن", fontWeight = FontWeight.Bold)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = { runTestModels(models, "basic") },
                    enabled = !busyAction && models.isNotEmpty()
                ) {
                    Text("تست همهٔ مدل‌ها", fontWeight = FontWeight.Bold)
                }
                TextButton(
                    onClick = { runTestModels(models, "prompt") },
                    enabled = !busyAction && models.isNotEmpty()
                ) {
                    Text("تست پرامپت", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "کلید API فقط روی سرور نگهداری می‌شود و در برنامه ذخیره یا نمایش داده نمی‌شود. مدل آنلاین در صورت خطا یا محدودیت موقتاً کنار گذاشته می‌شود، اما مدل محلی هرگز کول‌داون نمی‌گیرد و بدون محدودیت زمان انتظار پاسخ می‌دهد. نوع هر مدل را از دکمهٔ ویرایش تغییر دهید.",
                color = AdminMuted,
                fontSize = 12.sp
            )
            if (testSummary != null) {
                Spacer(Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF6F6)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Text(
                        testSummary ?: "",
                        color = AdminInk,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
            if (selectedModelIds.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E6)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            "${selectedModelIds.size} مدل انتخاب شده است",
                            fontWeight = FontWeight.ExtraBold,
                            color = AdminInk,
                            fontSize = 14.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    val ids = selectedModelIds.toList()
                                    runAction {
                                        BackendApi.adminBulkModelAction(token, ids, "enable")
                                        selectedModelIds = emptySet()
                                    }
                                },
                                enabled = !busyAction
                            ) { Text("فعال کردن", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            TextButton(
                                onClick = {
                                    val ids = selectedModelIds.toList()
                                    runAction {
                                        BackendApi.adminBulkModelAction(token, ids, "disable")
                                        selectedModelIds = emptySet()
                                    }
                                },
                                enabled = !busyAction
                            ) { Text("غیرفعال کردن", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            TextButton(
                                onClick = { showingBulkEdit = true },
                                enabled = !busyAction
                            ) { Text("ویرایش گروهی", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            TextButton(
                                onClick = { bulkDeleteConfirm = true },
                                enabled = !busyAction
                            ) { Text("حذف", color = AdminRed, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            TextButton(
                                onClick = { selectedModelIds = emptySet() },
                                enabled = !busyAction
                            ) { Text("لغو انتخاب", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color(0xFFDCE8EE)),
                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        "راهنمای وضعیت مدل‌ها",
                        color = AdminInk,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(AdminGreen)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "فعال (سبز): در نوبت پاسخ‌دهی است و به ترتیب اولویت امتحان می‌شود.",
                            color = AdminInk,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(99.dp))
                                .background(AdminMuted)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "غیرفعال (خاکستری): در پاسخ‌دهی استفاده نمی‌شود و پایین لیست نمایش داده می‌شود.",
                            color = AdminMuted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color(0xFFE0F2F1))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text("محلی", color = AdminTeal, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "بدون کول‌داون و بدون محدودیت زمان انتظار پاسخ می‌دهد.",
                            color = AdminMuted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color(0xFFE8EEF5))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text("آنلاین", color = AdminMuted, fontWeight = FontWeight.ExtraBold, fontSize = 11.sp)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "با محدودیت زمان و کول‌داون موقت در صورت خطا.",
                            color = AdminMuted,
                            fontSize = 12.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            if (models.isEmpty()) {
                Text(
                    "هنوز مدلی اضافه نشده است؛ برای پاسخ‌دهی باید حداقل یک مدل فعال باشد.",
                    color = AdminMuted,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(8.dp))
            } else {
                val nowMs = System.currentTimeMillis()
                val enabledCount = models.count { it.enabled }
                val disabledCount = models.size - enabledCount
                for ((index, model) in models.withIndex()) {
                    val isEnabled = model.enabled
                    val isLocal = model.kind == MODEL_KIND_LOCAL
                    val selected = model.id in selectedModelIds
                    val cooling = !isLocal && model.cooldownUntil > nowMs
                    val groupModels = models.filter { it.enabled == isEnabled }
                    val groupIndex = groupModels.indexOfFirst { it.id == model.id }.coerceAtLeast(0)
                    val groupTotal = if (isEnabled) enabledCount else disabledCount
                    val isFirstInGroup = index == 0 || models[index - 1].enabled != isEnabled
                    val badgeBg = if (isEnabled) Color(0xFFE3F5EA) else Color(0xFFEDF1F4)
                    val badgeColor = if (isEnabled) AdminGreen else AdminMuted
                    val cardBorder = if (isEnabled) Color(0xFF8FCBAA) else Color(0xFFD5DEE4)
                    val cardBg = when {
                        selected -> Color(0xFFFFFBF0)
                        isEnabled -> Color(0xFFF7FCF9)
                        else -> Color(0xFFF8FAFB)
                    }
                    val statusLabel = when {
                        cooling -> "محدود تا ${remainingLabel(model.cooldownUntil)}"
                        model.lastStatus == "ok" -> "سالم"
                        model.lastStatus == "rate_limit" -> "محدودیت نرخ"
                        model.lastStatus == "auth" -> "کلید نامعتبر"
                        model.lastStatus == "timeout" -> "تایم‌اوت"
                        model.lastStatus == "network" -> "خطای اتصال"
                        model.lastStatus == "error" -> "خطا"
                        else -> "تست نشده"
                    }
                    val statusColor = when {
                        cooling -> Color(0xFFB26A00)
                        model.lastStatus == "ok" -> AdminGreen
                        model.lastStatus.isBlank() -> AdminMuted
                        else -> AdminRed
                    }
                    val canMoveEarlier = groupIndex > 0
                    val canMoveLater = groupIndex < groupTotal - 1
                    val moveBorderActive = Color(0xFFB8CED9)
                    val moveBorderDisabled = Color(0xFFE0E8EC)

                    if (isFirstInGroup) {
                        Spacer(Modifier.height(if (index == 0) 4.dp else 12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(if (isEnabled) AdminGreen else AdminMuted)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (isEnabled) "مدل‌های فعال" else "مدل‌های غیرفعال",
                                color = if (isEnabled) AdminGreen else AdminMuted,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "(${toPersianDigits(groupTotal.toString())} مدل)",
                                color = AdminMuted,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = cardBg),
                        border = BorderStroke(if (isEnabled) 1.5.dp else 1.dp, cardBorder),
                        elevation = CardDefaults.cardElevation(
                            defaultElevation = if (isEnabled) 2.dp else 0.dp
                        )
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = {
                                        selectedModelIds = if (selected) selectedModelIds - model.id
                                        else selectedModelIds + model.id
                                    },
                                    enabled = !busyAction
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${toPersianDigits((groupIndex + 1).toString())}. ${model.label}",
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AdminInk,
                                        fontSize = 16.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "اولویت ${toPersianDigits((index + 1).toString())} در فهرست",
                                        color = AdminMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(badgeBg)
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(7.dp)
                                                .clip(RoundedCornerShape(99.dp))
                                                .background(badgeColor)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            if (isEnabled) "فعال" else "غیرفعال",
                                            color = badgeColor,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 12.sp
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(if (isLocal) Color(0xFFE0F2F1) else Color(0xFFE8EEF5))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        if (isLocal) "محلی" else "آنلاین",
                                        color = if (isLocal) AdminTeal else AdminMuted,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 11.sp
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (isLocal) "بدون کول‌داون و بدون محدودیت زمان انتظار"
                                    else "با کول‌داون و محدودیت زمان انتظار",
                                    color = if (isLocal) AdminTeal else AdminMuted,
                                    fontSize = 11.sp
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text("مدل: ${model.model}", color = AdminMuted, fontSize = 13.sp)
                            Text(
                                model.baseUrl,
                                color = AdminMuted,
                                fontSize = 12.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (model.hasApiKey) "کلید API: ذخیره‌شده روی سرور" else "کلید API: تنظیم نشده",
                                color = AdminMuted,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "وضعیت: $statusLabel" + if (model.lastLatencyMs > 0) " • ${model.lastLatencyMs} میلی‌ثانیه" else "",
                                color = statusColor,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            if (model.useCount > 0 || model.failCount > 0) {
                                Text(
                                    "موفق: ${model.useCount} • ناموفق: ${model.failCount}",
                                    color = AdminMuted,
                                    fontSize = 11.sp
                                )
                            }
                            if (model.lastError.isNotBlank()) {
                                Text(
                                    "آخرین خطا: ${model.lastError}",
                                    color = AdminRed,
                                    fontSize = 11.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Button(
                                    onClick = {
                                        runAction {
                                            BackendApi.adminSetModelEnabled(token, model.id, !model.enabled)
                                        }
                                    },
                                    enabled = !busyAction,
                                    modifier = Modifier.weight(1.2f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 9.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isEnabled) Color(0xFFFDECEC) else AdminGreen,
                                        contentColor = if (isEnabled) AdminRed else Color.White,
                                        disabledContainerColor = Color(0xFFE5ECEF),
                                        disabledContentColor = AdminMuted
                                    )
                                ) {
                                    Text(
                                        if (isEnabled) "غیرفعال کردن" else "فعال کردن",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1
                                    )
                                }
                                OutlinedButton(
                                    onClick = { runTestModels(listOf(model), "basic") },
                                    enabled = !busyAction,
                                    modifier = Modifier.weight(0.8f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 9.dp),
                                    border = BorderStroke(1.dp, moveBorderActive)
                                ) {
                                    Text("تست", color = AdminInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { copyingModel = model },
                                    enabled = !busyAction,
                                    modifier = Modifier.weight(0.9f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 9.dp),
                                    border = BorderStroke(1.dp, moveBorderActive)
                                ) {
                                    Text("کپی کلید", color = AdminInk, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        runAction {
                                            BackendApi.adminMoveModelTo(token, model.id, "first")
                                        }
                                    },
                                    enabled = !busyAction && canMoveEarlier,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 7.dp),
                                    border = BorderStroke(1.dp, if (canMoveEarlier) moveBorderActive else moveBorderDisabled)
                                ) {
                                    Text(
                                        "اول",
                                        color = if (canMoveEarlier) AdminInk else AdminMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        runAction {
                                            BackendApi.adminMoveModel(token, model.id, up = true)
                                        }
                                    },
                                    enabled = !busyAction && canMoveEarlier,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 7.dp),
                                    border = BorderStroke(1.dp, if (canMoveEarlier) moveBorderActive else moveBorderDisabled)
                                ) {
                                    Text(
                                        "بالا",
                                        color = if (canMoveEarlier) AdminInk else AdminMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        runAction {
                                            BackendApi.adminMoveModel(token, model.id, up = false)
                                        }
                                    },
                                    enabled = !busyAction && canMoveLater,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 7.dp),
                                    border = BorderStroke(1.dp, if (canMoveLater) moveBorderActive else moveBorderDisabled)
                                ) {
                                    Text(
                                        "پایین",
                                        color = if (canMoveLater) AdminInk else AdminMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        runAction {
                                            BackendApi.adminMoveModelTo(token, model.id, "last")
                                        }
                                    },
                                    enabled = !busyAction && canMoveLater,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 7.dp),
                                    border = BorderStroke(1.dp, if (canMoveLater) moveBorderActive else moveBorderDisabled)
                                ) {
                                    Text(
                                        "آخر",
                                        color = if (canMoveLater) AdminInk else AdminMuted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedButton(
                                    onClick = { editingModel = model },
                                    enabled = !busyAction,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                    border = BorderStroke(1.dp, moveBorderActive)
                                ) {
                                    Text("ویرایش", color = AdminInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = { deletingModel = model },
                                    enabled = !busyAction,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                    border = BorderStroke(1.dp, Color(0xFFE9B8B8))
                                ) {
                                    Text("حذف", color = AdminRed, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                if (models.none { it.enabled }) {
                    Text(
                        "هیچ مدلی فعال نیست؛ تا فعال‌سازی یک مدل، ارسال سؤال ممکن نیست.",
                        color = AdminMuted,
                        fontSize = 13.sp
                    )
                }
            }                        }

                        2 -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 16.dp)
                        ) {
                            Spacer(Modifier.height(4.dp))
            Spacer(Modifier.height(22.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "سؤال‌های کاربران",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AdminInk
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "جستجو در متن سؤال، پاسخ، نام یا کد ملی؛ آخرین ۵۰ مورد نمایش داده می‌شود.",
                        color = AdminMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = questionQuery,
                            onValueChange = { questionQuery = it },
                            label = { Text("جستجو در سؤال‌ها") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        TextButton(
                            onClick = { questionsReloadKey += 1 },
                            enabled = !questionsLoading && !busyAction
                        ) {
                            Text("جستجو", fontWeight = FontWeight.Bold)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = {
                                val sb = StringBuilder("code,name,createdAt,question,answer,cached,model\n")
                                for (q in adminQuestions) {
                                    sb.append(csvCell(q.code)).append(',')
                                        .append(csvCell(q.name)).append(',')
                                        .append(csvCell(formatTimestamp(q.createdAt))).append(',')
                                        .append(csvCell(q.question)).append(',')
                                        .append(csvCell(q.answer)).append(',')
                                        .append(if (q.cached) "بله" else "خیر").append(',')
                                        .append(csvCell(q.modelLabel)).append('\n')
                                }
                                sharePlainText(context, "گزارش سؤال‌ها", sb.toString())
                            },
                            enabled = adminQuestions.isNotEmpty() && !busyAction
                        ) {
                            Text("خروجی CSV سؤال‌ها", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (questionsLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(color = AdminTeal, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("در حال دریافت سؤال‌ها…", color = AdminMuted, fontSize = 13.sp)
                        }
                    } else if (adminQuestions.isEmpty()) {
                        Text("سؤالی ثبت نشده است.", color = AdminMuted, fontSize = 13.sp)
                    } else {
                        for (q in adminQuestions) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "${if (q.name.isBlank()) "بدون نام" else q.name} (${q.code}) • ${formatTimestamp(q.createdAt)}",
                                color = AdminMuted,
                                fontSize = 11.sp
                            )
                            Text(
                                "سؤال: ${q.question}",
                                color = AdminInk,
                                fontSize = 13.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "پاسخ: ${q.answer}",
                                color = AdminTeal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

                        }

                        3 -> ConcurrencyTestTab(
                            items = concurrencyItems,
                            running = concurrencyRunning,
                            inputMode = inputMode,
                            enabledModelCount = models.count { it.enabled },
                            tick = concurrencyTick,
                            onAddCamera = { concurrencyCameraOpen = true },
                            onAddGallery = { concurrencyGalleryLauncher.launch("image/*") },
                            onRemove = { id ->
                                concurrencyItems = concurrencyItems.filterNot { it.id == id }
                            },
                            onClear = { concurrencyItems = emptyList() },
                            onTextChange = { id, value ->
                                updateConcurrencyItem(id) { it.copy(text = value) }
                            },
                            onSendAll = { sendConcurrencyTests() }
                        )

                        else -> Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(bottom = 16.dp)
                        ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text("حساب مدیر", fontWeight = FontWeight.ExtraBold, color = AdminInk, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text("کد ملی: $ADMIN_NATIONAL_CODE", color = AdminMuted)
                Text("سهمیه: بی‌نهایت", color = AdminTeal, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "اطلاعات کاربران، سهمیه‌ها و تنظیمات مدل‌ها روی سرور نگهداری می‌شود.",
                    color = AdminMuted,
                    fontSize = 12.sp
                )
                TextButton(
                    onClick = { showChangePin = true },
                    enabled = !busyAction
                ) {
                    Text("تغییر رمز مدیر", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }


                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White),
                                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        "تم ظاهری برنامه",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AdminInk
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "یک تم برای همهٔ کاربران انتخاب می‌شود؛ تغییر تم بدون تأیید کاربر و با انیمیشن روی دستگاه‌های باز اعمال می‌شود.",
                                        color = AdminMuted,
                                        fontSize = 12.sp
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    for (row in AllThemes.chunked(2)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            for (t in row) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    ThemePreviewCard(
                                                        theme = t,
                                                        selected = themeId == t.id,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .clickable(enabled = !busyAction) {
                                                                changeTheme(t.id)
                                                            }
                                                    )
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        t.description,
                                                        color = AdminMuted,
                                                        fontSize = 11.sp,
                                                        lineHeight = 16.sp
                                                    )
                                                }
                                            }
                                            if (row.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                        Spacer(Modifier.height(10.dp))
                                    }
                                    val currentTheme = AllThemes.firstOrNull { it.id == themeId } ?: ClassicTheme
                                    Text(
                                        "تم فعلی: ${currentTheme.displayName}",
                                        color = AdminTeal,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp
                                    )
                                }
                            }

                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = Color.White),
                                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text(
                                        "زمان انتظار پاسخ",
                                        fontSize = 17.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = AdminInk
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "حداکثر زمان انتظار برای دریافت پاسخ (بین ۱۰ تا ۱۲۰ ثانیه). این مقدار برای همهٔ کاربران اعمال می‌شود و تایمر انتظار با آن هماهنگ است.",
                                        color = AdminMuted,
                                        fontSize = 12.sp
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedButton(
                                            onClick = { changeTimeout(timeoutSeconds - 5) },
                                            enabled = !busyAction && timeoutSeconds > MIN_TIMEOUT_SECONDS,
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text("− ۵", fontWeight = FontWeight.Bold)
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                "$timeoutSeconds",
                                                fontSize = 34.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = AdminTeal
                                            )
                                            Text("ثانیه", color = AdminMuted, fontSize = 12.sp)
                                        }
                                        OutlinedButton(
                                            onClick = { changeTimeout(timeoutSeconds + 5) },
                                            enabled = !busyAction && timeoutSeconds < MAX_TIMEOUT_SECONDS,
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Text("+ ۵", fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        for (preset in listOf(20, 30, 45, 60, 90)) {
                                            val selected = timeoutSeconds == preset
                                            TextButton(
                                                onClick = { changeTimeout(preset) },
                                                enabled = !busyAction && !selected,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    "$preset",
                                                    color = if (selected) AdminTeal else AdminInk,
                                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Normal,
                                                    fontSize = 13.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }


            Spacer(Modifier.height(16.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "فشرده‌سازی تصویر ارسالی",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AdminInk
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "این تنظیمات فقط روی نسخهٔ فشردهٔ تصویر ارسالی اعمال می‌شود؛ تصویر اصلی برش برای OCR دست‌نخورده می‌ماند. حجم هدف برابر است با کمترینِ «حجم اصلی × (۱۰۰ − درصد)» و «حداکثر کیلوبایت».",
                        color = AdminMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = imageMaxKbInput,
                            onValueChange = { value ->
                                imageMaxKbInput = value.filter { it.isDigit() }.take(4)
                                imageSettingsMessage = null
                            },
                            label = { Text("حداکثر حجم (کیلوبایت)") },
                            singleLine = true,
                            enabled = !busyAction,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = imageCompressPercentInput,
                            onValueChange = { value ->
                                imageCompressPercentInput = value.filter { it.isDigit() }.take(3)
                                imageSettingsMessage = null
                            },
                            label = { Text("درصد کاهش حجم") },
                            singleLine = true,
                            enabled = !busyAction,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "محدودهٔ مجاز: حجم ${MIN_IMAGE_MAX_KB} تا ${MAX_IMAGE_MAX_KB} کیلوبایت، درصد ${MIN_IMAGE_COMPRESS_PERCENT} تا ${MAX_IMAGE_COMPRESS_PERCENT}. مقدار فعلی ذخیره‌شده: ${toPersianDigits(imageMaxKb.toString())} کیلوبایت و ${toPersianDigits(imageCompressPercent.toString())}٪",
                        color = AdminMuted,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = {
                                if (!busyAction) {
                                    imageMaxKbInput = MIN_IMAGE_MAX_KB.toString()
                                    imageCompressPercentInput = MAX_IMAGE_COMPRESS_PERCENT.toString()
                                    imageSettingsMessage = null
                                }
                            },
                            enabled = !busyAction
                        ) {
                            Text(
                                "بیشترین فشرده‌سازی (${MIN_IMAGE_MAX_KB}KB / ${MAX_IMAGE_COMPRESS_PERCENT}٪)",
                                fontSize = 11.sp,
                                color = AdminTeal,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Button(
                            onClick = { saveImageSettings() },
                            enabled = !busyAction,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AdminTeal,
                                contentColor = Color.White
                            )
                        ) {
                            Text("ذخیرهٔ تنظیمات تصویر", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (imageSettingsMessage != null) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            imageSettingsMessage ?: "",
                            color = if (imageSettingsMessage?.contains("ذخیره") == true) AdminGreen else AdminRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "آزمایش فشرده‌سازی",
                        color = AdminInk,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "با مقادیر وارد شده در کادرهای بالا عکس بگیرید یا از گالری انتخاب کنید، نتیجه را ببینید و فایل فشرده را ذخیره کنید.",
                        color = AdminMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                compressionResult = null
                                compressionError = null
                                compressionSavedMessage = null
                                compressionTestUri = null
                                compressionCameraOpen = true
                            },
                            enabled = !busyAction,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 9.dp)
                        ) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = null, tint = AdminInk, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("دوربین", color = AdminInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                compressionResult = null
                                compressionError = null
                                compressionSavedMessage = null
                                compressionTestUri = null
                                compressionGalleryLauncher.launch("image/*")
                            },
                            enabled = !busyAction,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 9.dp)
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, tint = AdminInk, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("گالری", color = AdminInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { if (compressionTestUri != null) compressionRunKey += 1 },
                            enabled = !compressionBusy && compressionTestUri != null,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 9.dp)
                        ) {
                            Text("اجرای مجدد", color = if (compressionTestUri != null) AdminInk else AdminMuted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (compressionBusy) {
                        Spacer(Modifier.height(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = AdminTeal, strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("در حال فشرده‌سازی تصویر…", color = AdminMuted, fontSize = 12.sp)
                        }
                    }
                    if (compressionError != null) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            compressionError ?: "",
                            color = AdminRed,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }
                    compressionResult?.let { result ->
                        val previewBitmap = remember(result.bytes) {
                            runCatching { BitmapFactory.decodeByteArray(result.bytes, 0, result.bytes.size) }.getOrNull()
                        }
                        Spacer(Modifier.height(10.dp))
                        if (previewBitmap != null) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFF4F8FA)),
                                elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                            ) {
                                Image(
                                    bitmap = previewBitmap.asImageBitmap(),
                                    contentDescription = "پیش‌نمایش تصویر فشرده",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .padding(8.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF6F6)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "حجم اصلی: ${formatKilobytes(result.originalBytes)}",
                                    color = AdminInk,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    "حجم هدف: ${formatKilobytes(result.targetBytes)}",
                                    color = AdminInk,
                                    fontSize = 13.sp
                                )
                                Text(
                                    "خروجی فشرده: ${formatKilobytes(result.compressedBytes)} (${toPersianDigits(String.format(Locale.US, "%.1f", result.reductionPercent))}٪ کاهش)",
                                    color = AdminGreen,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    "ابعاد: ${toPersianDigits(result.width.toString())} × ${toPersianDigits(result.height.toString())} • کیفیت JPEG: ${toPersianDigits(result.quality.toString())}",
                                    color = AdminMuted,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                compressionSaveLauncher.launch(
                                    "scan-answer-${imageMaxKbInput.trim().ifBlank { imageMaxKb.toString() }}kb-" +
                                        "${imageCompressPercentInput.trim().ifBlank { imageCompressPercent.toString() }}pct.jpg"
                                )
                            },
                            enabled = !compressionBusy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AdminTeal,
                                contentColor = Color.White
                            )
                        ) {
                            Text("ذخیره / دانلود فایل فشرده", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (compressionSavedMessage != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            compressionSavedMessage ?: "",
                            color = if (compressionSavedMessage?.contains("موفقیت") == true) AdminGreen else AdminRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "حالت ارسال سؤال",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AdminInk
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "این تنظیم برای همهٔ کاربران اعمال می‌شود. فقط یکی از سه حالت فعال است.",
                        color = AdminMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    InputModeOption(
                        title = "۱) اول OCR، بعد ارسال متن",
                        description = "بعد از برش، متن سؤال روی گوشی خوانده و بلافاصله برای مدل ارسال می‌شود؛ متن استخراج‌شده نمایش داده نمی‌شود.",
                        selected = inputMode == "ocr",
                        enabled = !busyAction,
                        onClick = { changeInputMode("ocr") }
                    )
                    Spacer(Modifier.height(8.dp))
                    InputModeOption(
                        title = "۲) ارسال مستقیم تصویر",
                        description = "بعد از برش، تصویر سؤال بدون OCR برای مدل هوش مصنوعی ارسال می‌شود. مدل انتخابی باید از ورودی تصویری پشتیبانی کند؛ در صورت خطا مدل بعدی امتحان می‌شود.",
                        selected = inputMode == "vision",
                        enabled = !busyAction,
                        onClick = { changeInputMode("vision") }
                    )
                    Spacer(Modifier.height(8.dp))
                    InputModeOption(
                        title = "۳) ترکیبی: تصویر + متن OCR",
                        description = "بعد از برش، متن سؤال روی گوشی خوانده می‌شود و هم تصویر سؤال و هم متن OCR با هم برای مدل ارسال می‌شوند؛ متن استخراج‌شده نمایش داده نمی‌شود. مدل باید از ورودی تصویری پشتیبانی کند؛ در صورت خطا مدل بعدی امتحان می‌شود.",
                        selected = inputMode == "both",
                        enabled = !busyAction,
                        onClick = { changeInputMode("both") }
                    )
                }
            }


            Spacer(Modifier.height(22.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        "پرامپت مشترک همهٔ مدل‌ها",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AdminInk
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "این پرامپت یک بار تنظیم می‌شود و برای همهٔ مدل‌های فعال استفاده می‌شود؛ نیازی به وارد کردن جداگانه برای هر مدل نیست.",
                        color = AdminMuted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = systemPromptDraft,
                        onValueChange = { systemPromptDraft = it },
                        label = { Text("متن پرامپت سیستم") },
                        minLines = 3,
                        maxLines = 8,
                        enabled = !busyAction,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = {
                                runAction {
                                    BackendApi.adminSetSystemPrompt(token, systemPromptDraft.trim())
                                    systemPrompt = systemPromptDraft.trim()
                                }
                            },
                            enabled = !busyAction && systemPromptDraft.trim() != systemPrompt
                        ) {
                            Text("ذخیرهٔ پرامپت", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }


                            Spacer(Modifier.height(18.dp))
                            OutlinedButton(
                                onClick = onBack,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text("بازگشت به صفحه سهمیه", color = AdminInk, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        ServerBusyOverlay(
            info = if (busyAction) {
                BusyInfo(busyMessage, busyActionStartedAt)
            } else {
                null
            }
        )
        timeoutPrompt?.let { prompt ->
            TimeoutWarningDialog(
                prompt = prompt,
                onDismiss = { timeoutPrompt = null }
            )
        }
    }

    if (showAddUser) {
        UserEditDialog(
            initial = null,
            onDismiss = { showAddUser = false },
            onSave = { code, name, total, remaining ->
                perform {
                    BackendApi.adminAddUser(token, code, name, total, remaining)
                }
            }
        )
    }
    editingUser?.let { target ->
        UserEditDialog(
            initial = target,
            onDismiss = { editingUser = null },
            onSave = { code, name, total, remaining ->
                perform {
                    BackendApi.adminUpdateUser(
                        token,
                        originalCode = target.code,
                        code = code,
                        name = name,
                        quotaTotal = total,
                        remaining = remaining
                    )
                }
            }
        )
    }
    deletingUser?.let { target ->
        ConfirmDeleteDialog(
            title = "حذف کاربر",
            message = "کاربر ${if (target.name.isBlank()) target.code else target.name} (${target.code}) حذف شود؟",
            onDismiss = { deletingUser = null },
            onConfirm = {
                perform {
                    BackendApi.adminDeleteUser(token, target.code)
                }
            }
        )
    }
    if (showBulkAddModel) {
        BulkModelDialog(
            onDismiss = { showBulkAddModel = false },
            onSave = { label, baseUrl, model, apiKeys, kind ->
                perform {
                    BackendApi.adminBulkAddModels(token, label, baseUrl, model, apiKeys, kind)
                }
            }
        )
    }
    if (showAddModel) {
        ModelEditDialog(
            initial = null,
            onDismiss = { showAddModel = false },
            onSave = { label, baseUrl, apiKey, model, kind ->
                perform {
                    BackendApi.adminAddModel(token, label, baseUrl, apiKey, model, kind)
                }
            }
        )
    }
    editingModel?.let { target ->
        ModelEditDialog(
            initial = target,
            onDismiss = { editingModel = null },
            onSave = { label, baseUrl, apiKey, model, kind ->
                perform {
                    BackendApi.adminUpdateModel(
                        token,
                        id = target.id,
                        label = label,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model,
                        enabled = target.enabled,
                        kind = kind
                    )
                }
            }
        )
    }
    deletingModel?.let { target ->
        ConfirmDeleteDialog(
            title = "حذف مدل",
            message = "مدل «${target.label}» حذف شود؟",
            onDismiss = { deletingModel = null },
            onConfirm = {
                perform {
                    BackendApi.adminDeleteModel(token, target.id)
                }
            }
        )
    }
    if (bulkDeleteConfirm) {
        val ids = selectedModelIds.toList()
        ConfirmDeleteDialog(
            title = "حذف گروهی مدل‌ها",
            message = "${ids.size} مدل انتخاب‌شده حذف شوند؟",
            onDismiss = { bulkDeleteConfirm = false },
            onConfirm = {
                val err = perform {
                    BackendApi.adminBulkModelAction(token, ids, "delete")
                }
                if (err == null) selectedModelIds = emptySet()
                err
            }
        )
    }
    if (showingBulkEdit) {
        val ids = selectedModelIds.toList()
        BulkEditModelsDialog(
            count = ids.size,
            onDismiss = { showingBulkEdit = false },
            onSave = { baseUrl, model ->
                val err = perform {
                    BackendApi.adminBulkModelAction(
                        token,
                        ids,
                        "update",
                        baseUrl = baseUrl.takeIf { it.isNotBlank() },
                        model = model.takeIf { it.isNotBlank() }
                    )
                }
                if (err == null) {
                    selectedModelIds = emptySet()
                    testSummary = "اطلاعات ${ids.size} مدل ویرایش شد."
                }
                err
            }
        )
    }
    copyingModel?.let { target ->
        CopyModelDialog(
            target = target,
            onDismiss = { copyingModel = null },
            onSave = { apiKey, label ->
                perform {
                    BackendApi.adminCopyModel(token, target.id, apiKey, label)
                }
            }
        )
    }
    if (showChangePin) {
        ChangePinDialog(
            onDismiss = { showChangePin = false },
            onSave = { newPin ->
                perform {
                    BackendApi.adminChangePin(token, newPin)
                }
            }
        )
    }
    viewingHistory?.let { target ->
        UserHistoryDialog(
            token = token,
            user = target,
            onDismiss = { viewingHistory = null },
            onAuthExpired = onAuthExpired
        )
    }
    promptTestResults?.let { results ->
        PromptTestResultsDialog(
            results = results,
            onDismiss = { promptTestResults = null }
        )
    }
}

@Composable
private fun ConcurrencyTestTab(
    items: List<ConcurrencyItem>,
    running: Boolean,
    inputMode: String,
    enabledModelCount: Int,
    tick: Long,
    onAddCamera: () -> Unit,
    onAddGallery: () -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    onTextChange: (String, String) -> Unit,
    onSendAll: () -> Unit
) {
    val needsOcr = inputMode != "vision"
    val modeLabel = when (inputMode) {
        "vision" -> "حالت فعلی: ارسال مستقیم تصویر (بدون OCR)"
        "both" -> "حالت فعلی: ترکیبی (تصویر + متن OCR)"
        else -> "حالت فعلی: OCR روی گوشی و ارسال متن"
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 18.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "تست همزمانی",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AdminInk
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "چند عکس با دوربین یا گالری اضافه کنید؛ برش خودکار مثل مسیر معمولی انجام می‌شود. با «ارسال همزمان» همهٔ عکس‌ها یا متن‌های OCR هم‌زمان به مدل‌های فعال ارسال می‌شوند؛ بدون محدودیت زمانی و زمان پاسخ و جواب هر مورد کنار آن نمایش داده می‌شود.",
                    color = AdminMuted,
                    fontSize = 12.sp,
                    lineHeight = 19.sp
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFEAF6F6))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Column {
                        Text(
                            modeLabel,
                            color = AdminTeal,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            "مدل‌های فعال: ${toPersianDigits(enabledModelCount.toString())}" +
                                if (enabledModelCount == 0) " — ابتدا از تب مدل‌ها یک مدل را فعال کنید." else "",
                            color = if (enabledModelCount == 0) AdminRed else AdminMuted,
                            fontWeight = if (enabledModelCount == 0) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 12.sp
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onAddCamera,
                        enabled = !running,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            Icons.Filled.CameraAlt,
                            contentDescription = null,
                            tint = AdminInk,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "دوربین",
                            color = AdminInk,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onAddGallery,
                        enabled = !running,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            Icons.Filled.PhotoLibrary,
                            contentDescription = null,
                            tint = AdminInk,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "گالری (چند عکس)",
                            color = AdminInk,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (items.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "هنوز عکسی اضافه نشده است.",
                        color = AdminInk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "برای شروع، از دکمه‌های «دوربین» یا «گالری (چند عکس)» استفاده کنید. هر عکس مثل مسیر اصلی برنامه برش خودکار می‌شود و در حالت OCR و ترکیبی متن آن قابل ویرایش است.",
                        color = AdminMuted,
                        fontSize = 12.sp,
                        lineHeight = 19.sp
                    )
                }
            }
        } else {
            val successCount = items.count { it.status == "success" }
            val errorCount = items.count { it.status == "error" }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "${toPersianDigits(items.size.toString())} عکس",
                    color = AdminInk,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
                Text(
                    "موفق: ${toPersianDigits(successCount.toString())} • خطا: ${toPersianDigits(errorCount.toString())}",
                    color = AdminMuted,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onSendAll,
                enabled = !running && items.isNotEmpty() && enabledModelCount > 0,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AdminTeal,
                    contentColor = Color.White,
                    disabledContainerColor = AdminTeal.copy(alpha = 0.35f),
                    disabledContentColor = Color.White
                )
            ) {
                if (running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                        strokeWidth = 2.dp
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "در حال ارسال همزمان…",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                } else {
                    Text(
                        "ارسال همزمان",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                }
            }
            if (running) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "در حال دریافت پاسخ‌ها؛ بدون محدودیت زمانی…",
                    color = AdminMuted,
                    fontSize = 12.sp
                )
            } else if (items.any { it.status == "success" || it.status == "error" }) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "برای اجرای مجدد روی «ارسال همزمان» بزنید.",
                    color = AdminMuted,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(6.dp))
            items.forEachIndexed { index, item ->
                ConcurrencyItemCard(
                    index = index,
                    item = item,
                    running = running,
                    inputMode = inputMode,
                    tick = tick,
                    onRemove = { onRemove(item.id) },
                    onTextChange = { value -> onTextChange(item.id, value) }
                )
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onClear,
                enabled = !running
            ) {
                Text(
                    "پاک کردن همه",
                    color = AdminRed,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun ConcurrencyItemCard(
    index: Int,
    item: ConcurrencyItem,
    running: Boolean,
    inputMode: String,
    tick: Long,
    onRemove: () -> Unit,
    onTextChange: (String) -> Unit
) {
    val context = LocalContext.current
    val thumb by produceState<Bitmap?>(initialValue = null, item.uri) {
        value = withContext(Dispatchers.IO) {
            decodeOrientedBitmap(context, item.uri, maxDimension = 360)
        }
    }
    val elapsed = if (item.status == "running") {
        (tick - item.startedAt).coerceAtLeast(0L)
    } else {
        item.elapsedMs
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AdminBg),
                    contentAlignment = Alignment.Center
                ) {
                    val bitmap = thumb
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "عکس ${index + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = AdminTeal,
                            strokeWidth = 2.dp
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "عکس ${toPersianDigits((index + 1).toString())}",
                        color = AdminInk,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 15.sp
                    )
                    Spacer(Modifier.height(3.dp))
                    when (item.status) {
                        "running" -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                color = AdminTeal,
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "در حال ارسال… ${formatConcurrencyElapsed(elapsed)}",
                                color = AdminTeal,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        "success" -> Text(
                            "زمان پاسخ: ${formatConcurrencyElapsed(item.elapsedMs)}" +
                                if (item.modelLabel.isNotBlank()) " • ${item.modelLabel}" else "",
                            color = AdminGreen,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        "error" -> Text(
                            "ناموفق پس از ${formatConcurrencyElapsed(item.elapsedMs)}",
                            color = AdminRed,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        else -> Text(
                            "آماده برای ارسال",
                            color = AdminMuted,
                            fontSize = 12.sp
                        )
                    }
                }
                if (!running) {
                    IconButton(
                        onClick = onRemove,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "حذف عکس",
                            tint = AdminRed,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            if (inputMode != "vision") {
                Spacer(Modifier.height(10.dp))
                if (!item.ocrError.isNullOrBlank()) {
                    Text(
                        item.ocrError ?: "",
                        color = AdminRed,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(4.dp))
                }
                OutlinedTextField(
                    value = item.text,
                    onValueChange = onTextChange,
                    enabled = !running,
                    label = { Text("متن OCR (قابل ویرایش)") },
                    minLines = 2,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
            if (item.status == "success") {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFEAF7EF))
                        .padding(12.dp)
                ) {
                    Text(
                        "پاسخ دریافتی",
                        color = AdminGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    SelectionContainer {
                        Text(
                            item.answer,
                            color = AdminInk,
                            fontSize = 14.sp,
                            lineHeight = 24.sp
                        )
                    }
                }
            } else if (item.status == "error") {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFFFFF5F5))
                        .padding(12.dp)
                ) {
                    Text(
                        "خطا",
                        color = AdminRed,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        item.error.ifBlank { "ارسال ناموفق بود." },
                        color = AdminRed,
                        fontSize = 13.sp,
                        lineHeight = 21.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelKindSelector(
    kind: String,
    enabled: Boolean,
    onChange: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFF4F8FA))
            .padding(10.dp)
    ) {
        Text(
            "نوع مدل",
            color = AdminInk,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 13.sp
        )
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled) { onChange(MODEL_KIND_LOCAL) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = kind == MODEL_KIND_LOCAL,
                onClick = { if (enabled) onChange(MODEL_KIND_LOCAL) },
                enabled = enabled
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("محلی (Local)", color = AdminInk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    "از طریق تونل امن؛ بدون کول‌داون، بدون انتظار مجدد و بدون محدودیت زمان پاسخ.",
                    color = AdminMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled) { onChange(MODEL_KIND_ONLINE) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = kind != MODEL_KIND_LOCAL,
                onClick = { if (enabled) onChange(MODEL_KIND_ONLINE) },
                enabled = enabled
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("آنلاین (Online)", color = AdminInk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    "سرویس ابری معمول؛ در صورت خطا یا محدودیت نرخ موقتاً کول‌داون می‌گیرد.",
                    color = AdminMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun InputModeOption(
    title: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) Color(0xFFEAF6F6) else Color(0xFFF7FAFC)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 2.dp)
            ) {
                Text(
                    title,
                    fontWeight = FontWeight.Bold,
                    color = AdminInk,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    description,
                    color = AdminMuted,
                    fontSize = 12.sp,
                    lineHeight = 18.sp
                )
            }
        }
    }
}

private fun remainingLabel(until: Long): String {
    val sec = ((until - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(1)
    return if (sec >= 60) "${(sec + 59) / 60} دقیقه" else "$sec ثانیه"
}

private fun csvCell(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

@Composable
private fun BulkEditModelsDialog(
    count: Int,
    onDismiss: () -> Unit,
    onSave: suspend (baseUrl: String, model: String) -> String?
) {
    val scope = rememberCoroutineScope()
    var baseUrl by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var savingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                "ویرایش گروهی $count مدل",
                fontWeight = FontWeight.ExtraBold,
                color = AdminInk,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "فیلدهایی را که می‌خواهید برای همهٔ مدل‌های انتخاب‌شده تغییر کنند پر کنید؛ فیلد خالی بدون تغییر می‌ماند.",
                    color = AdminMuted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; error = null },
                    label = { Text("آدرس Base URL جدید (اختیاری)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; error = null },
                    label = { Text("شناسهٔ مدل جدید (اختیاری)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error ?: "", color = AdminRed, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                if (saving) ServerWaitTimerLine(startedAt = savingStartedAt)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    val url = baseUrl.trim()
                    val m = model.trim()
                    when {
                        url.isBlank() && m.isBlank() -> error = "حداقل یکی از فیلدها را وارد کنید."
                        url.isNotBlank() && !url.startsWith("http://") && !url.startsWith("https://") ->
                            error = "آدرس API باید با http:// یا https:// شروع شود."
                        else -> {
                            scope.launch {
                                saving = true
                                savingStartedAt = SystemClock.elapsedRealtime()
                                val result = onSave(url, m)
                                saving = false
                                if (result != null) error = result else onDismiss()
                            }
                        }
                    }
                }
            ) {
                if (saving) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = AdminTeal, strokeWidth = 2.dp)
                else Text("ذخیره", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("انصراف") }
        }
    )
}

@Composable
private fun CopyModelDialog(
    target: AiModelConfig,
    onDismiss: () -> Unit,
    onSave: suspend (apiKey: String, label: String) -> String?
) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var savingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                "کپی مدل با کلید جدید",
                fontWeight = FontWeight.ExtraBold,
                color = AdminInk,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "یک کپی از «${target.label}» با همان آدرس و مدل ساخته می‌شود اما با کلید API جدید.",
                    color = AdminMuted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it; error = null },
                    label = { Text("نام نمایشی (اختیاری)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; error = null },
                    label = { Text("کلید API جدید") },
                    singleLine = true,
                    enabled = !saving,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) Text(error ?: "", color = AdminRed, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (saving) ServerWaitTimerLine(startedAt = savingStartedAt)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    if (apiKey.trim().isBlank()) error = "کلید API جدید را وارد کنید."
                    else {
                        scope.launch {
                            saving = true
                            savingStartedAt = SystemClock.elapsedRealtime()
                            val result = onSave(apiKey.trim(), label.trim())
                            saving = false
                            if (result != null) error = result else onDismiss()
                        }
                    }
                }
            ) {
                if (saving) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = AdminTeal, strokeWidth = 2.dp)
                else Text("ذخیره", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("انصراف") }
        }
    )
}

@Composable
private fun ChangePinDialog(
    onDismiss: () -> Unit,
    onSave: suspend (newPin: String) -> String?
) {
    val scope = rememberCoroutineScope()
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var savingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text("تغییر رمز مدیر", fontWeight = FontWeight.ExtraBold, color = AdminInk, fontSize = 18.sp)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "رمز جدید ۴ تا ۱۶ رقم باشد و از دفعهٔ بعد برای ورود مدیر استفاده می‌شود.",
                    color = AdminMuted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = newPin,
                    onValueChange = { newPin = it.filter { ch -> ch.isDigit() }.take(16); error = null },
                    label = { Text("رمز جدید") },
                    singleLine = true,
                    enabled = !saving,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirmPin,
                    onValueChange = { confirmPin = it.filter { ch -> ch.isDigit() }.take(16); error = null },
                    label = { Text("تکرار رمز جدید") },
                    singleLine = true,
                    enabled = !saving,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) Text(error ?: "", color = AdminRed, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                if (saving) ServerWaitTimerLine(startedAt = savingStartedAt)
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    when {
                        newPin.length < 4 -> error = "رمز جدید باید حداقل ۴ رقم باشد."
                        newPin != confirmPin -> error = "تکرار رمز با رمز جدید یکسان نیست."
                        else -> {
                            scope.launch {
                                saving = true
                                savingStartedAt = SystemClock.elapsedRealtime()
                                val result = onSave(newPin)
                                saving = false
                                if (result != null) error = result else onDismiss()
                            }
                        }
                    }
                }
            ) {
                if (saving) CircularProgressIndicator(modifier = Modifier.size(18.dp), color = AdminTeal, strokeWidth = 2.dp)
                else Text("ذخیره", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("انصراف") }
        }
    )
}

@Composable
private fun UserHistoryDialog(
    token: String,
    user: AppUser,
    onDismiss: () -> Unit,
    onAuthExpired: () -> Unit
) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(user.code) {
        loading = true
        try {
            items = BackendApi.adminListQuestions(token, code = user.code, limit = 100)
        } catch (e: ApiException) {
            if (e.statusCode == 401) {
                onAuthExpired()
                onDismiss()
            } else error = e.message ?: "دریافت سابقه ناموفق بود."
        } catch (e: Exception) {
            error = e.message ?: "دریافت سابقه ناموفق بود."
        } finally {
            loading = false
        }
    }

    val filtered = items.filter { item ->
        val q = query.trim()
        q.isEmpty() || item.question.contains(q, ignoreCase = true) || item.answer.contains(q, ignoreCase = true)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                "سابقهٔ سؤال‌های ${if (user.name.isBlank()) user.code else user.name}",
                fontWeight = FontWeight.ExtraBold,
                color = AdminInk,
                fontSize = 17.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("جستجو در این سابقه") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (loading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = AdminTeal, strokeWidth = 2.dp)
                        Text("در حال دریافت سابقه…", color = AdminMuted, fontSize = 13.sp)
                    }
                }
                if (error != null) Text(error ?: "", color = AdminRed, fontSize = 13.sp)
                if (!loading && error == null && filtered.isEmpty()) {
                    Text("سؤالی ثبت نشده است.", color = AdminMuted, fontSize = 13.sp)
                }
                for (item in filtered) {
                    Text(formatTimestamp(item.createdAt), color = AdminMuted, fontSize = 11.sp)
                    Text("سؤال: ${item.question}", color = AdminInk, fontSize = 13.sp)
                    Text("پاسخ: ${item.answer}", color = AdminTeal, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Row {
                        TextButton(onClick = { copyPlainText(context, "پاسخ", item.answer) }) {
                            Text("کپی", fontSize = 12.sp)
                        }
                        TextButton(onClick = {
                            sharePlainText(context, "سؤال و پاسخ", "سؤال:\n${item.question}\n\nپاسخ:\n${item.answer}")
                        }) {
                            Text("اشتراک", fontSize = 12.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("بستن", fontWeight = FontWeight.Bold) }
        }
    )
}

@Composable
private fun PromptTestResultsDialog(
    results: List<Pair<String, ModelTestResult>>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("نتیجهٔ تست پرامپت", fontWeight = FontWeight.ExtraBold, color = AdminInk, fontSize = 18.sp)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (results.isEmpty()) Text("نتیجه‌ای دریافت نشد.", color = AdminMuted)
                for ((label, result) in results) {
                    Text(
                        label + if (result.success) " ✅ (${result.latencyMs} میلی‌ثانیه)" else " ❌ (${result.latencyMs} میلی‌ثانیه)",
                        fontWeight = FontWeight.Bold,
                        color = if (result.success) Color(0xFF1B7F3B) else AdminRed,
                        fontSize = 14.sp
                    )
                    Text(
                        if (result.success) "پاسخ: ${result.answer}" else "خطا: ${result.error}",
                        color = AdminInk,
                        fontSize = 13.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("بستن", fontWeight = FontWeight.Bold) }
        }
    )
}

@Composable
private fun BulkModelDialog(
    onDismiss: () -> Unit,
    onSave: suspend (
        label: String,
        baseUrl: String,
        model: String,
        apiKeys: List<String>,
        kind: String
    ) -> String?
) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(MODEL_KIND_ONLINE) }
    var keysText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var savingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                "افزودن گروهی مدل‌ها",
                fontWeight = FontWeight.ExtraBold,
                color = AdminInk,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "برای یک سرویس با آدرس و مدل ثابت، کلیدهای API را در یک فرم وارد کنید؛ برای هر کلید یک مدل جداگانه ساخته می‌شود تا در صورت خطا یا محدودیت نرخ، کلید بعدی امتحان شود.",
                    color = AdminMuted,
                    fontSize = 12.sp
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it; error = null },
                    label = { Text("نام نمایشی (اختیاری؛ مثلاً DeepSeek)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; error = null },
                    label = { Text("آدرس Base URL (مثلاً https://api.example.com/v1)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; error = null },
                    label = { Text("شناسه مدل (مثلاً deepseek-v4.1-flash:free)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                ModelKindSelector(
                    kind = kind,
                    enabled = !saving,
                    onChange = { kind = it }
                )
                OutlinedTextField(
                    value = keysText,
                    onValueChange = { keysText = it; error = null },
                    label = { Text("کلیدهای API — هر خط یک کلید") },
                    minLines = 4,
                    maxLines = 10,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(
                        error ?: "",
                        color = AdminRed,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
                if (saving) {
                    ServerWaitTimerLine(startedAt = savingStartedAt)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    val url = baseUrl.trim()
                    val keys = keysText.lines()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                    when {
                        url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://")) ->
                            error = "آدرس API باید با http:// یا https:// شروع شود."
                        model.isBlank() -> error = "شناسه مدل را وارد کنید."
                        keys.isEmpty() -> error = "حداقل یک کلید API وارد کنید."
                        keys.size > 50 -> error = "حداکثر ۵۰ کلید در هر بار مجاز است."
                        else -> {
                            scope.launch {
                                saving = true
                                savingStartedAt = SystemClock.elapsedRealtime()
                                val result = onSave(label.trim(), url, model.trim(), keys, kind)
                                saving = false
                                if (result != null) error = result else onDismiss()
                            }
                        }
                    }
                }
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AdminTeal,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("ذخیره", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("انصراف") }
        }
    )
}

@Composable
private fun UserEditDialog(
    initial: AppUser?,
    onDismiss: () -> Unit,
    onSave: suspend (code: String, name: String, total: Int, remaining: Int) -> String?
) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(initial?.code ?: "") }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var totalText by remember { mutableStateOf((initial?.quotaTotal ?: 10).toString()) }
    var remainingText by remember { mutableStateOf((initial?.remaining ?: 10).toString()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var savingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                if (initial == null) "افزودن کاربر" else "ویرایش کاربر",
                fontWeight = FontWeight.ExtraBold,
                color = AdminInk
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { value ->
                        code = value.filter { it.isDigit() }.take(10)
                        error = null
                    },
                    label = { Text("کد ملی (۱۰ رقم)") },
                    singleLine = true,
                    enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { value ->
                        name = value
                        error = null
                    },
                    label = { Text("نام کاربر (اختیاری)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = totalText,
                    onValueChange = { value ->
                        totalText = value.filter { it.isDigit() }.take(6)
                        if (initial == null) remainingText = totalText
                        error = null
                    },
                    label = { Text("سهمیه کل") },
                    singleLine = true,
                    enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = remainingText,
                    onValueChange = { value ->
                        remainingText = value.filter { it.isDigit() }.take(6)
                        error = null
                    },
                    label = { Text("سهمیه باقی‌مانده") },
                    singleLine = true,
                    enabled = !saving,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(
                        error ?: "",
                        color = AdminRed,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
                if (saving) {
                    ServerWaitTimerLine(startedAt = savingStartedAt)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    val total = totalText.toIntOrNull()
                    val remaining = remainingText.toIntOrNull()
                    when {
                        code.length != 10 -> error = "کد ملی باید ۱۰ رقم باشد."
                        total == null || total < 0 -> error = "سهمیه کل نامعتبر است."
                        remaining == null || remaining < 0 -> error = "سهمیه باقی‌مانده نامعتبر است."
                        remaining > total -> error = "سهمیه باقی‌مانده بیشتر از سهمیه کل است."
                        else -> {
                            scope.launch {
                                saving = true
                                savingStartedAt = SystemClock.elapsedRealtime()
                                val result = onSave(code, name.trim(), total, remaining)
                                saving = false
                                if (result != null) error = result else onDismiss()
                            }
                        }
                    }
                }
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AdminTeal,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("ذخیره", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("انصراف") }
        }
    )
}

@Composable
private fun ModelEditDialog(
    initial: AiModelConfig?,
    onDismiss: () -> Unit,
    onSave: suspend (
        label: String,
        baseUrl: String,
        apiKey: String,
        model: String,
        kind: String
    ) -> String?
) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(initial?.model ?: "") }
    var kind by remember { mutableStateOf(sanitizeModelKind(initial?.kind)) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var savingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = {
            Text(
                if (initial == null) "افزودن مدل هوش مصنوعی" else "ویرایش مدل هوش مصنوعی",
                fontWeight = FontWeight.ExtraBold,
                color = AdminInk,
                fontSize = 18.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it; error = null },
                    label = { Text("نام نمایشی (مثلاً GPT-4o mini)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; error = null },
                    label = { Text("آدرس Base URL (مثلاً https://api.openai.com/v1)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; error = null },
                    label = {
                        Text(
                            when {
                                initial == null -> "کلید API (اختیاری)"
                                initial.hasApiKey -> "کلید API جدید (برای حفظ کلید فعلی خالی بگذارید)"
                                else -> "کلید API (اختیاری)"
                            }
                        )
                    },
                    singleLine = true,
                    enabled = !saving,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; error = null },
                    label = { Text("شناسه مدل (مثلاً gpt-4o-mini)") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                ModelKindSelector(
                    kind = kind,
                    enabled = !saving,
                    onChange = { kind = it }
                )
                if (error != null) {
                    Text(
                        error ?: "",
                        color = AdminRed,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
                if (saving) {
                    ServerWaitTimerLine(startedAt = savingStartedAt)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    val url = baseUrl.trim()
                    when {
                        label.isBlank() -> error = "نام نمایشی را وارد کنید."
                        url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://")) ->
                            error = "آدرس API باید با http:// یا https:// شروع شود."
                        model.isBlank() -> error = "شناسه مدل را وارد کنید."
                        else -> {
                            scope.launch {
                                saving = true
                                savingStartedAt = SystemClock.elapsedRealtime()
                                val result = onSave(
                                    label.trim(),
                                    url,
                                    apiKey.trim(),
                                    model.trim(),
                                    kind
                                )
                                saving = false
                                if (result != null) error = result else onDismiss()
                            }
                        }
                    }
                }
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AdminTeal,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("ذخیره", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("انصراف") }
        }
    )
}

@Composable
private fun ConfirmDeleteDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: suspend () -> String?
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var savingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(title, fontWeight = FontWeight.ExtraBold, color = AdminInk) },
        text = {
            Column {
                Text(message, color = AdminInk)
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        error ?: "",
                        color = AdminRed,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
                if (saving) {
                    Spacer(Modifier.height(10.dp))
                    ServerWaitTimerLine(startedAt = savingStartedAt)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = {
                    scope.launch {
                        saving = true
                        savingStartedAt = SystemClock.elapsedRealtime()
                        val result = onConfirm()
                        saving = false
                        if (result != null) error = result else onDismiss()
                    }
                }
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = AdminRed,
                        strokeWidth = 2.dp
                    )
                } else {
                    Text("حذف", color = AdminRed, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("انصراف") }
        }
    )
}

@Composable
private fun AdminTabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) AdminTeal else Color.White
    val fg = if (selected) Color.White else AdminInk
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp)
    ) {
        Text(label, color = fg, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
    }
}
