package ir.scananswer.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Teal = Color(0xFF0AA6A6)
private val Blue = Color(0xFF1287C9)
private val Ink = Color(0xFF102A43)
private val Muted = Color(0xFF627D98)
private val PageBackground = Brush.verticalGradient(
    listOf(Color(0xFFF4FAFA), Color(0xFFEAF5F7), Color(0xFFFFFFFF))
)
private val PrimaryGradient = Brush.horizontalGradient(listOf(Teal, Blue))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ScanAnswerApp()
                }
            }
        }
    }
}

private enum class Screen { Login, Home, History, Camera, Crop, Preview, Admin }

private data class PreviousQa(val question: String, val answer: String)

private val BouncySpring = spring<Float>(
    dampingRatio = 0.38f,
    stiffness = 240f
)
private val BouncySlideSpring = spring<IntOffset>(
    dampingRatio = 0.38f,
    stiffness = 240f
)

private fun sessionToJson(session: Session): String = JSONObject()
    .put("nationalCode", session.nationalCode)
    .put("name", session.name)
    .put("quotaTotal", session.quotaTotal)
    .put("quotaRemaining", session.quotaRemaining)
    .put("isAdmin", session.isAdmin)
    .put("inputMode", session.inputMode)
    .put("theme", session.theme)
    .put("timeoutSeconds", session.timeoutSeconds)
    .toString()

private fun sessionFromJson(raw: String?): Session? {
    if (raw.isNullOrBlank()) return null
    return try {
        val o = JSONObject(raw)
        val code = o.optString("nationalCode")
        if (code.isBlank()) null else Session(
            nationalCode = code,
            name = o.optString("name"),
            quotaTotal = o.optInt("quotaTotal", 0),
            quotaRemaining = o.optInt("quotaRemaining", 0),
            isAdmin = o.optBoolean("isAdmin", false),
            inputMode = sanitizeInputMode(o.optString("inputMode", "ocr")),
            theme = sanitizeThemeId(o.optString("theme", "classic")),
            timeoutSeconds = sanitizeTimeoutSeconds(
                o.optInt("timeoutSeconds", DEFAULT_TIMEOUT_SECONDS)
            )
        )
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun ScanAnswerApp() {
    val context = LocalContext.current
    val activity = context as Activity
    val scope = rememberCoroutineScope()
    val prefs = remember {
        context.applicationContext.getSharedPreferences("scan_answer_prefs", Context.MODE_PRIVATE)
    }
    remember {
        // Remove local data saved by older app versions, including AI API keys.
        // The new version keeps users, quotas and model credentials only on the server.
        prefs.edit()
            .remove("users_json")
            .remove("ai_models_json")
            .remove("active_ai_model_id")
            .remove("session_code")
            .apply()
        true
    }
    var ketabOcr by remember { mutableStateOf<KetabOcr?>(null) }

    var busyInfo by remember { mutableStateOf<BusyInfo?>(null) }
    var timeoutPrompt by remember { mutableStateOf<TimeoutPrompt?>(null) }

    var updateState by remember { mutableStateOf<UpdateState>(UpdateState.Checking) }
    var updateRetry by remember { mutableStateOf(0) }
    var installOnResume by remember { mutableStateOf(false) }
    var canInstallNow by remember { mutableStateOf(UpdateManager.canInstallPackages(context)) }
    var cachedThemeId by remember {
        mutableStateOf(sanitizeThemeId(prefs.getString("theme_cache", "classic")))
    }
    var resumeTick by remember { mutableStateOf(0) }
    val updateLifecycleOwner = LocalLifecycleOwner.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun launchUpdateInstaller(file: File) {
        try {
            UpdateManager.launchInstaller(context, file)
        } catch (e: Exception) {
            updateState = UpdateState.Error(e.message ?: "باز کردن نصب‌کننده ناموفق بود.")
        }
    }

    LaunchedEffect(updateRetry) {
        updateState = UpdateState.Checking
        installOnResume = false
        try {
            val info = UpdateManager.checkForUpdate()
            if (info == null) {
                updateState = UpdateState.UpToDate
            } else {
                updateState = UpdateState.Downloading(info, 0)
                val file = UpdateManager.downloadAndVerify(context, info) { pct ->
                    mainHandler.post {
                        updateState = UpdateState.Downloading(info, pct)
                    }
                }
                updateState = UpdateState.ReadyToInstall(info, file)
                canInstallNow = UpdateManager.canInstallPackages(context)
                if (canInstallNow) {
                    launchUpdateInstaller(file)
                } else {
                    installOnResume = true
                    UpdateManager.openInstallPermissionSettings(context)
                }
            }
        } catch (e: Exception) {
            updateState = UpdateState.Error(e.message ?: "خطا در بررسی به‌روزرسانی")
        }
    }

    DisposableEffect(updateLifecycleOwner, updateState) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick += 1
                val canInstall = UpdateManager.canInstallPackages(context)
                canInstallNow = canInstall
                val state = updateState
                if (state is UpdateState.ReadyToInstall && installOnResume && canInstall) {
                    installOnResume = false
                    launchUpdateInstaller(state.file)
                }
            }
        }
        updateLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { updateLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (updateState !is UpdateState.UpToDate) {
        ThemedAppRoot(themeId = cachedThemeId) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
            ) {
                UpdateScreen(
                    state = updateState,
                    canInstall = canInstallNow,
                    onRetry = { updateRetry++ },
                    onInstall = {
                        val state = updateState
                        if (state is UpdateState.ReadyToInstall) {
                            installOnResume = false
                            launchUpdateInstaller(state.file)
                        }
                    },
                    onPermission = {
                        val state = updateState
                        if (state is UpdateState.ReadyToInstall) {
                            installOnResume = true
                        }
                        UpdateManager.openInstallPermissionSettings(context)
                    }
                )
            }
        }
        return
    }

    val savedSession = remember { sessionFromJson(prefs.getString("session_json", null)) }
    val savedToken = remember { prefs.getString("session_token", null) }
    val hasSavedAuth = !savedToken.isNullOrBlank() && savedSession != null

    var authToken by remember { mutableStateOf(if (hasSavedAuth) savedToken else null) }
    var session by remember { mutableStateOf(if (hasSavedAuth) savedSession else null) }
    var screen by remember { mutableStateOf(if (hasSavedAuth) Screen.Home else Screen.Login) }
    var previewUri by remember { mutableStateOf<Uri?>(null) }
    var answer by remember { mutableStateOf<String?>(null) }
    var currentQuestion by remember { mutableStateOf("") }
    var previousQa by remember { mutableStateOf<PreviousQa?>(null) }
    var showPreviousAnswer by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var capturedUri by remember { mutableStateOf<Uri?>(null) }

    fun saveAuth(token: String?, value: Session?) {
        val editor = prefs.edit()
        if (token.isNullOrBlank() || value == null) {
            editor.remove("session_token").remove("session_json")
        } else {
            editor.putString("session_token", token)
            editor.putString("session_json", sessionToJson(value))
        }
        editor.apply()
    }

    fun setAuth(token: String?, value: Session?) {
        authToken = token
        session = value
        saveAuth(token, value)
    }

    fun endSession(message: String?) {
        setAuth(null, null)
        previewUri = null
        answer = null
        currentQuestion = ""
        previousQa = null
        showPreviousAnswer = false
        capturedUri = null
        sending = false
        errorText = message
        screen = Screen.Login
    }

    suspend fun refreshFromServer(token: String) {
        try {
            val fresh = BackendApi.me(token)
            if (authToken == token) {
                setAuth(token, fresh)
            }
        } catch (e: ApiException) {
            if (e.statusCode == 401 && authToken == token) {
                endSession("نشست شما منقضی شده است. لطفاً دوباره وارد شوید.")
            }
        } catch (_: Exception) {
            // Keep the cached session when the device is temporarily offline.
        }
    }

    // Keep the locally cached theme in sync (used on the login/update screens).
    LaunchedEffect(session?.theme) {
        val fresh = session?.theme ?: return@LaunchedEffect
        if (fresh != cachedThemeId) {
            cachedThemeId = fresh
            prefs.edit().putString("theme_cache", fresh).apply()
        }
    }

    // Validate the session on app resume and periodically while logged in so
    // admin-side changes (theme, input mode, timeout, quota) apply live.
    LaunchedEffect(authToken, resumeTick) {
        val token = authToken ?: return@LaunchedEffect
        refreshFromServer(token)
    }
    LaunchedEffect(authToken) {
        val token = authToken ?: return@LaunchedEffect
        while (true) {
            delay(7000)
            if (authToken != token) break
            refreshFromServer(token)
        }
    }

    suspend fun runLocalOcr(uri: Uri): KetabOcr.OcrResult {
        if (!KetabOcr.modelsReady(context)) {
            KetabOcr.ensureModels(context) { percent ->
                busyInfo = BusyInfo(
                    message = "در حال آماده‌سازی خواندن متن روی گوشی… ٪$percent",
                    showTimer = false
                )
            }
            busyInfo = null
        }
        val ocr = ketabOcr ?: withContext(Dispatchers.IO) { KetabOcr(context) }
            .also { ketabOcr = it }
        return ocr.read(uri)
    }

    fun attemptLogin(nationalCode: String, pin: String?) {
        scope.launch {
            busyInfo = BusyInfo("در حال بررسی کد ملی و سهمیه…")
            timeoutPrompt = null
            errorText = null
            try {
                val (token, newSession) = BackendApi.login(nationalCode, pin)
                setAuth(token, newSession)
                screen = Screen.Home
            } catch (e: ApiException) {
                if (e.statusCode == 408) {
                    errorText = LOW_INTERNET_MESSAGE
                    timeoutPrompt = TimeoutPrompt(retry = { attemptLogin(nationalCode, pin) })
                } else {
                    errorText = e.message ?: "خطایی رخ داد."
                }
            } catch (e: Exception) {
                errorText = e.message ?: "خطایی رخ داد."
            } finally {
                busyInfo = null
            }
        }
    }

    fun attemptAsk(token: String, text: String, imageUri: Uri? = null) {
        scope.launch {
            val waitSeconds = sanitizeTimeoutSeconds(
                session?.timeoutSeconds ?: DEFAULT_TIMEOUT_SECONDS
            )
            sending = true
            timeoutPrompt = null
            errorText = null
            val hasText = text.isNotBlank()
            busyInfo = BusyInfo(
                message = if (imageUri != null) {
                    "در حال آماده‌سازی تصویر برای ارسال…"
                } else {
                    "در حال ارسال سؤال و دریافت پاسخ از سرور…"
                },
                showTimer = imageUri == null,
                timeoutSeconds = waitSeconds
            )
            try {
                val result = if (imageUri != null) {
                    val base64 = withContext(Dispatchers.IO) {
                        encodeImageBase64ForUpload(context, imageUri)
                    }
                    val imageBytes = base64ByteSize(base64)
                    busyInfo = BusyInfo(
                        message = "در حال آپلود تصویر سؤال…",
                        showTimer = false,
                        uploading = true,
                        uploadTotalBytes = imageBytes,
                        uploadSentBytes = 0L,
                        timeoutSeconds = waitSeconds
                    )
                    val onProgress: (Long, Long) -> Unit = { sentBody, totalBody ->
                        val mapped = when {
                            totalBody <= 0L -> 0L
                            sentBody >= totalBody -> imageBytes
                            else -> (imageBytes * sentBody / totalBody).coerceIn(0L, imageBytes)
                        }
                        mainHandler.post {
                            if (authToken == token && sending) {
                                busyInfo = BusyInfo(
                                    message = "در حال آپلود تصویر سؤال…",
                                    showTimer = false,
                                    uploading = true,
                                    uploadTotalBytes = imageBytes,
                                    uploadSentBytes = mapped,
                                    timeoutSeconds = waitSeconds
                                )
                            }
                        }
                    }
                    val onComplete: () -> Unit = {
                        mainHandler.post {
                            if (authToken == token && sending) {
                                // Upload is finished; only now start the response wait timer.
                                busyInfo = BusyInfo(
                                    message = "در حال دریافت پاسخ از سرور…",
                                    showTimer = true,
                                    timeoutSeconds = waitSeconds
                                )
                            }
                        }
                    }
                    if (hasText) {
                        BackendApi.askBoth(
                            token,
                            text,
                            base64,
                            timeoutSeconds = waitSeconds,
                            onUploadProgress = onProgress,
                            onUploadComplete = onComplete
                        )
                    } else {
                        BackendApi.askImage(
                            token,
                            base64,
                            timeoutSeconds = waitSeconds,
                            onUploadProgress = onProgress,
                            onUploadComplete = onComplete
                        )
                    }
                } else {
                    BackendApi.ask(token, text, timeoutSeconds = waitSeconds)
                }
                if (authToken == token) {
                    answer = result.answer
                    currentQuestion = text.trim().ifBlank {
                        if (imageUri != null) "سؤال تصویری (بدون متن)" else "سؤال بدون متن"
                    }
                    session?.let { existing ->
                        val updated = existing.copy(quotaRemaining = result.quotaRemaining)
                        session = updated
                        saveAuth(token, updated)
                    }
                }
            } catch (e: ApiException) {
                when {
                    e.statusCode == 401 -> {
                        if (authToken == token) {
                            endSession("نشست شما منقضی شده است. لطفاً دوباره وارد شوید.")
                        }
                    }
                    e.statusCode == 408 || e.statusCode == 504 -> {
                        errorText = LOW_INTERNET_MESSAGE
                        timeoutPrompt = TimeoutPrompt(
                            retry = {
                                authToken?.let { latestToken ->
                                    attemptAsk(latestToken, text, imageUri)
                                }
                            }
                        )
                    }
                    e.statusCode == 403 && session?.isAdmin != true -> {
                        if (authToken == token) {
                            session?.let { existing ->
                                val updated = existing.copy(quotaRemaining = 0)
                                session = updated
                                saveAuth(token, updated)
                            }
                        }
                        errorText = e.message ?: "سهمیه شما تمام شده است."
                    }
                    else -> errorText = e.message ?: "ارسال ناموفق بود."
                }
            } catch (e: Exception) {
                errorText = e.message ?: "ارسال ناموفق بود."
            } finally {
                sending = false
                busyInfo = null
            }
        }
    }

    fun openCamera() {
        val current = session
        if (current == null) {
            screen = Screen.Login
            return
        }
        if (!current.isAdmin && current.quotaRemaining <= 0) {
            errorText = "سهمیه شما تمام شده است."
            screen = Screen.Home
            return
        }
        errorText = null
        answer = null
        screen = Screen.Camera
    }

    // Keep the Android back button inside the app flow instead of closing it.
    BackHandler(
        enabled = screen == Screen.Camera ||
            screen == Screen.Crop ||
            screen == Screen.Preview ||
            screen == Screen.Admin ||
            screen == Screen.History
    ) {
        when (screen) {
            Screen.History -> {
                errorText = null
                screen = Screen.Home
            }
            Screen.Camera -> {
                errorText = null
                screen = Screen.Home
            }
            Screen.Crop -> {
                errorText = null
                screen = Screen.Camera
            }
            Screen.Preview -> {
                previewUri = null
                answer = null
                errorText = null
                screen = Screen.Home
            }
            Screen.Admin -> {
                errorText = null
                screen = Screen.Home
            }
            else -> Unit
        }
    }

    ThemedAppRoot(themeId = session?.theme ?: cachedThemeId) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
    ) {
        when (screen) {
            Screen.Login -> LoginScreen(
                errorText = errorText,
                onLogin = { nationalCode, pin ->
                    when {
                        nationalCode.length != 10 ->
                            errorText = "کد ملی باید ۱۰ رقم باشد."
                        nationalCode == ADMIN_NATIONAL_CODE && pin.isNullOrBlank() ->
                            errorText = "رمز مدیر را وارد کنید."
                        else -> attemptLogin(nationalCode, pin)
                    }
                }
            )

            Screen.Home -> {
                val current = session
                if (current == null) {
                    screen = Screen.Login
                } else {
                    HomeScreen(
                        session = current,
                        errorText = errorText,
                        hasPreviousAnswer = previousQa != null,
                        onViewPrevious = { showPreviousAnswer = true },
                        onScan = { openCamera() },
                        onHistory = { screen = Screen.History },
                        onAdmin = { screen = Screen.Admin },
                        onLogout = {
                            val oldToken = authToken
                            endSession(null)
                            if (oldToken != null) {
                                scope.launch {
                                    try {
                                        BackendApi.logout(oldToken)
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                        }
                    )
                }
            }

            Screen.History -> {
                val token = authToken
                if (token.isNullOrBlank()) {
                    screen = Screen.Login
                } else {
                    HistoryScreen(
                        token = token,
                        onBack = {
                            errorText = null
                            screen = Screen.Home
                        },
                        onAuthExpired = {
                            endSession("نشست شما منقضی شده است. لطفاً دوباره وارد شوید.")
                        }
                    )
                }
            }

            Screen.Camera -> CameraScreen(
                hasPreviousAnswer = previousQa != null,
                onViewPrevious = { showPreviousAnswer = true },
                onCaptured = { uri ->
                    capturedUri = uri
                    screen = Screen.Crop
                },
                onCancel = { screen = Screen.Home }
            )

            Screen.Crop -> {
                val uri = capturedUri
                val current = session
                if (uri == null) {
                    screen = Screen.Camera
                } else if (current == null) {
                    screen = Screen.Login
                } else {
                    CropScreen(
                        uri = uri,
                        useTextBoundsFallback = current.inputMode != "vision",
                        onCropped = { croppedUri ->
                            previewUri = croppedUri
                            answer = null
                            currentQuestion = ""
                            errorText = null
                            screen = Screen.Preview
                        },
                        onRetake = {
                            answer = null
                            screen = Screen.Camera
                        },
                        onCancel = { screen = Screen.Home }
                    )
                }
            }

            Screen.Preview -> {
                val uri = previewUri
                if (uri == null) {
                    screen = Screen.Home
                } else {
                    val current = session
                    if (current == null) {
                        screen = Screen.Login
                    } else {
                        PreviewScreen(
                            uri = uri,
                            errorText = errorText,
                            answer = answer,
                            sending = sending,
                            quotaRemaining = current.quotaRemaining,
                            isAdmin = current.isAdmin,
                            inputMode = current.inputMode,
                            hasPreviousAnswer = previousQa != null,
                            onViewPrevious = { showPreviousAnswer = true },
                            onOcr = { runLocalOcr(it) },
                            onRescan = {
                                if (!sending) {
                                    answer = null
                                    currentQuestion = ""
                                    openCamera()
                                }
                            },
                            onCancel = {
                                if (!sending) {
                                    previewUri = null
                                    answer = null
                                    currentQuestion = ""
                                    errorText = null
                                    screen = Screen.Home
                                }
                            },
                            onSend = { ocrText ->
                                if (!sending) {
                                    val token = authToken
                                    if (token == null) {
                                        endSession("نشست شما منقضی شده است. لطفاً دوباره وارد شوید.")
                                    } else {
                                        val sendImage = session?.inputMode == "both"
                                        attemptAsk(token, ocrText, imageUri = if (sendImage) uri else null)
                                    }
                                }
                            },
                            onSendImage = {
                                if (!sending && session?.inputMode == "vision") {
                                    val token = authToken
                                    if (token == null) {
                                        endSession("نشست شما منقضی شده است. لطفاً دوباره وارد شوید.")
                                    } else {
                                        attemptAsk(token, text = "", imageUri = uri)
                                    }
                                }
                            },
                            onNextQuestion = {
                                if (!sending) {
                                    if (current.isAdmin || current.quotaRemaining > 0) {
                                        val finishedAnswer = answer
                                        if (!finishedAnswer.isNullOrBlank()) {
                                            previousQa = PreviousQa(
                                                question = currentQuestion.ifBlank { "سؤال بدون متن" },
                                                answer = finishedAnswer
                                            )
                                        }
                                        answer = null
                                        currentQuestion = ""
                                        openCamera()
                                    } else {
                                        errorText = "سهمیه شما تمام شده است."
                                        screen = Screen.Home
                                    }
                                }
                            }
                        )
                    }
                }
            }

            Screen.Admin -> {
                val current = session
                if (current == null || !current.isAdmin) {
                    screen = Screen.Home
                } else {
                    AdminPanelScreen(
                        token = authToken.orEmpty(),
                        onAuthExpired = {
                            endSession("نشست شما منقضی شده است. لطفاً دوباره وارد شوید.")
                        },
                        onBack = {
                            errorText = null
                            screen = Screen.Home
                        },
                        onSettingsChanged = { themeId, mode, waitSeconds ->
                            session?.let { existing ->
                                val updated = existing.copy(
                                    theme = sanitizeThemeId(themeId),
                                    inputMode = sanitizeInputMode(mode),
                                    timeoutSeconds = sanitizeTimeoutSeconds(waitSeconds)
                                )
                                session = updated
                                saveAuth(authToken, updated)
                            }
                        },
                        onOcr = { uri -> runLocalOcr(uri) }
                    )
                }
            }
        }

        previousQa?.let { previous ->
            if (showPreviousAnswer) {
                PreviousAnswerDialog(
                    previous = previous,
                    onDismiss = { showPreviousAnswer = false }
                )
            }
        }

        ServerBusyOverlay(info = busyInfo)
        timeoutPrompt?.let { prompt ->
            TimeoutWarningDialog(
                prompt = prompt,
                onDismiss = { timeoutPrompt = null }
            )
        }
    }
    }
}

@Composable
private fun LoginScreen(
    errorText: String?,
    onLogin: (nationalCode: String, pin: String?) -> Unit
) {
    val theme = LocalAppTheme.current
    var nationalCode by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    val isAdminCode = nationalCode == ADMIN_NATIONAL_CODE
    val style = theme.style
    val form: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                "ورود",
                fontSize = if (style == AppDesign.Royal) 26.sp else if (style == AppDesign.Minimal) 30.sp else 24.sp,
                fontWeight = FontWeight.ExtraBold,
                color = if (style == AppDesign.Royal) theme.accent else theme.ink,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            Text(
                "کد ملی",
                color = theme.muted,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            ThemedTextField(
                theme = theme,
                value = nationalCode,
                onValueChange = { value ->
                    nationalCode = value.filter { it.isDigit() }.take(10)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("کد ملی ۱۰ رقمی", color = theme.muted) },
                leadingIcon = {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = theme.muted)
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )

            if (isAdminCode) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "رمز مدیر",
                    color = theme.muted,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                ThemedTextField(
                    theme = theme,
                    value = pin,
                    onValueChange = { value ->
                        pin = value.filter { it.isDigit() }.take(16)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("رمز مدیر را وارد کنید", color = theme.muted) },
                    leadingIcon = {
                        Icon(Icons.Filled.Lock, contentDescription = null, tint = theme.muted)
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                )
            }

            if (errorText != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    errorText,
                    color = theme.danger,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(22.dp))
            ThemedPrimaryButton(
                theme = theme,
                text = "بررسی و ورود",
                modifier = Modifier.fillMaxWidth()
            ) {
                onLogin(nationalCode, if (isAdminCode) pin else null)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = if (style == AppDesign.Minimal) 22.dp else 26.dp,
                vertical = if (style == AppDesign.Minimal) 34.dp else 32.dp
            ),
        horizontalAlignment = if (style == AppDesign.Minimal) Alignment.Start else Alignment.CenterHorizontally
    ) {
        when (style) {
            AppDesign.Classic -> {
                Image(
                    painter = painterResource(R.drawable.logo),
                    contentDescription = null,
                    modifier = Modifier.size(theme.logoSize)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.app_name),
                    fontSize = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = theme.ink
                )
                Spacer(Modifier.height(28.dp))
                ThemedCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(22.dp)) { form() }
                }
            }

            AppDesign.Midnight -> {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(66.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(Brush.linearGradient(theme.buttonGradient)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(R.drawable.logo),
                            contentDescription = null,
                            modifier = Modifier.size(54.dp)
                        )
                    }
                    Column {
                        Text(
                            stringResource(R.string.app_name),
                            fontSize = 31.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = theme.ink
                        )
                        Text(
                            "ورود سریع و امن",
                            color = theme.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.height(26.dp))
                ThemedCard(
                    theme = theme,
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = theme.card.copy(alpha = 0.92f)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) { form() }
                }
            }

            AppDesign.Minimal -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo),
                        contentDescription = null,
                        modifier = Modifier.size(46.dp)
                    )
                    Text(
                        stringResource(R.string.app_name),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = theme.ink
                    )
                }
                Spacer(Modifier.height(30.dp))
                Text(
                    "ساده، سریع، دقیق.",
                    fontSize = 34.sp,
                    lineHeight = 44.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = theme.ink
                )
                Spacer(Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(theme.cardBorder)
                )
                Spacer(Modifier.height(22.dp))
                form()
            }

            AppDesign.Royal -> {
                Spacer(Modifier.height(8.dp))
                Text("✦", color = theme.primary, fontSize = 20.sp)
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .size(theme.logoSize + 20.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, theme.primary.copy(alpha = 0.75f), CircleShape)
                        .padding(8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.logo),
                        contentDescription = null,
                        modifier = Modifier.size(theme.logoSize)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.app_name),
                    fontSize = 38.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = theme.accent
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.width(54.dp).height(1.dp).background(theme.primary.copy(alpha = 0.7f)))
                    Text("✦", color = theme.primary, fontSize = 13.sp)
                    Box(Modifier.width(54.dp).height(1.dp).background(theme.primary.copy(alpha = 0.7f)))
                }
                Spacer(Modifier.height(20.dp))
                ThemedCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp)) { form() }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            "نسخه ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            color = theme.muted,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun HomeScreen(
    session: Session,
    errorText: String?,
    hasPreviousAnswer: Boolean,
    onViewPrevious: () -> Unit,
    onScan: () -> Unit,
    onHistory: () -> Unit,
    onAdmin: () -> Unit,
    onLogout: () -> Unit
) {
    val theme = LocalAppTheme.current
    val hasQuota = session.isAdmin || session.quotaRemaining > 0
    val progress = when {
        session.isAdmin -> 1f
        session.quotaTotal <= 0 -> 0f
        else -> session.quotaRemaining.toFloat() / session.quotaTotal.toFloat()
    }
    val hasCustomName = !session.isAdmin && session.name.isNotBlank()
    val homeTitle = when {
        session.isAdmin -> "حساب مدیر"
        hasCustomName -> "خوش آمدید، ${session.name}"
        else -> "سهمیه شما"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = if (theme.style == AppDesign.Classic) 24.dp else 20.dp,
                vertical = if (theme.style == AppDesign.Minimal) 26.dp else 24.dp
            )
    ) {
        when (theme.style) {
            AppDesign.Classic -> ClassicHome(
                theme, session, homeTitle, hasCustomName, hasQuota, progress, errorText,
                onScan, onHistory, onAdmin, onLogout
            )
            AppDesign.Midnight -> MidnightHome(
                theme, session, homeTitle, hasCustomName, hasQuota, progress, errorText,
                onScan, onHistory, onAdmin, onLogout
            )
            AppDesign.Minimal -> MinimalHome(
                theme, session, homeTitle, hasCustomName, hasQuota, progress, errorText,
                onScan, onHistory, onAdmin, onLogout
            )
            AppDesign.Royal -> RoyalHome(
                theme, session, homeTitle, hasCustomName, hasQuota, progress, errorText,
                onScan, onHistory, onAdmin, onLogout
            )
        }
        if (hasPreviousAnswer) {
            Spacer(Modifier.height(14.dp))
            ThemedOutlinedButton(
                theme = theme,
                text = "مشاهده جواب قبلی",
                modifier = Modifier.fillMaxWidth(),
                icon = {
                    Icon(
                        Icons.Filled.History,
                        contentDescription = null,
                        tint = theme.ink
                    )
                }
            ) { onViewPrevious() }
        }
    }
}

@Composable
private fun ClassicHome(
    theme: AppThemeSpec,
    session: Session,
    homeTitle: String,
    hasCustomName: Boolean,
    hasQuota: Boolean,
    progress: Float,
    errorText: String?,
    onScan: () -> Unit,
    onHistory: () -> Unit,
    onAdmin: () -> Unit,
    onLogout: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            homeTitle,
            fontSize = if (hasCustomName) 25.sp else 30.sp,
            fontWeight = FontWeight.ExtraBold,
            color = theme.ink,
            maxLines = 2,
            lineHeight = 34.sp,
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp)
        )
        TextButton(onClick = onLogout) { Text("خروج", color = theme.primary) }
    }
    Spacer(Modifier.height(22.dp))

    ThemedCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(24.dp)) {
            Text("سهمیه باقی‌مانده", color = theme.muted, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (session.isAdmin) "بی‌نهایت" else session.quotaRemaining.toString(),
                    fontSize = if (session.isAdmin) 44.sp else 64.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = theme.primary
                )
                Spacer(Modifier.size(12.dp))
                Text(
                    if (session.isAdmin) "دسترسی نامحدود" else "از ${session.quotaTotal} سؤال",
                    color = theme.muted,
                    fontSize = 18.sp,
                    modifier = Modifier.padding(bottom = 14.dp)
                )
            }
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = theme.primary,
                trackColor = theme.cardAlt
            )
        }
    }

    if (session.isAdmin) {
        Spacer(Modifier.height(16.dp))
        ThemedCard(
            theme = theme,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onAdmin() }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Person, contentDescription = null, tint = theme.primary)
                    Spacer(Modifier.size(12.dp))
                    Column {
                        Text(
                            "پنل مدیریت",
                            fontWeight = FontWeight.ExtraBold,
                            color = theme.ink,
                            fontSize = 18.sp
                        )
                        Text(
                            "کاربران، سهمیه و تنظیمات سامانه",
                            color = theme.muted,
                            fontSize = 13.sp
                        )
                    }
                }
                Text("ورود", color = theme.primary, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (errorText != null) {
        Spacer(Modifier.height(16.dp))
        Text(errorText, color = theme.danger, fontWeight = FontWeight.SemiBold)
    }

    Spacer(Modifier.height(28.dp))
    ThemedCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 34.dp, horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(148.dp)
                    .alpha(if (hasQuota) 1f else 0.35f)
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(theme.buttonGradient))
                    .clickable(enabled = hasQuota) { onScan() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.CameraAlt,
                    contentDescription = "اسکن سند",
                    tint = theme.buttonTextColor,
                    modifier = Modifier.size(62.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                if (hasQuota) "اسکن سند" else "سهمیه شما تمام شده است",
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                color = theme.ink,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(8.dp))
            Text(
                if (hasQuota) {
                    "اول از سؤال عکس بگیرید، بعد کادر برش را فقط دور سؤال و گزینه‌ها بکشید."
                } else {
                    "برای ادامه استفاده، سهمیه جدید لازم است."
                },
                color = theme.muted,
                textAlign = TextAlign.Center
            )
        }
    }

    Spacer(Modifier.height(16.dp))
    ThemedOutlinedButton(
        theme = theme,
        text = "تاریخچهٔ سؤال‌ها",
        modifier = Modifier.fillMaxWidth()
    ) { onHistory() }
}

@Composable
private fun MidnightHome(
    theme: AppThemeSpec,
    session: Session,
    homeTitle: String,
    hasCustomName: Boolean,
    hasQuota: Boolean,
    progress: Float,
    errorText: String?,
    onScan: () -> Unit,
    onHistory: () -> Unit,
    onAdmin: () -> Unit,
    onLogout: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(15.dp))
                .border(1.5.dp, theme.primary, RoundedCornerShape(15.dp))
                .background(theme.cardAlt),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(R.drawable.logo),
                contentDescription = null,
                modifier = Modifier.size(38.dp)
            )
        }
        Text(
            homeTitle,
            fontSize = if (hasCustomName) 23.sp else 27.sp,
            fontWeight = FontWeight.ExtraBold,
            color = theme.ink,
            maxLines = 2,
            lineHeight = 31.sp,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onLogout) { Text("خروج", color = theme.primary) }
    }
    Spacer(Modifier.height(18.dp))

    ThemedCard(
        theme = theme,
        modifier = Modifier.fillMaxWidth(),
        containerColor = theme.card.copy(alpha = 0.86f)
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("سهمیه باقی‌مانده", color = theme.muted, fontWeight = FontWeight.SemiBold)
                Text(
                    if (session.isAdmin) "نامحدود" else "از ${session.quotaTotal}",
                    color = theme.primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (session.isAdmin) "∞" else session.quotaRemaining.toString(),
                fontSize = 58.sp,
                fontWeight = FontWeight.ExtraBold,
                color = theme.primary
            )
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = theme.primary,
                trackColor = theme.cardAlt
            )
        }
    }

    if (session.isAdmin) {
        Spacer(Modifier.height(12.dp))
        ThemedCard(
            theme = theme,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onAdmin() }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Settings, contentDescription = null, tint = theme.primary)
                    Spacer(Modifier.size(10.dp))
                    Column {
                        Text("پنل مدیریت", fontWeight = FontWeight.ExtraBold, color = theme.ink, fontSize = 17.sp)
                        Text("کاربران، سهمیه و تنظیمات سامانه", color = theme.muted, fontSize = 12.sp)
                    }
                }
                Text("ورود", color = theme.primary, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (errorText != null) {
        Spacer(Modifier.height(14.dp))
        Text(errorText, color = theme.danger, fontWeight = FontWeight.SemiBold)
    }

    Spacer(Modifier.height(18.dp))
    ThemedCard(
        theme = theme,
        modifier = Modifier.fillMaxWidth(),
        containerColor = theme.card.copy(alpha = 0.86f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 28.dp, horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(124.dp)
                    .alpha(if (hasQuota) 1f else 0.35f)
                    .shadow(
                        22.dp,
                        RoundedCornerShape(34.dp),
                        ambientColor = theme.primary,
                        spotColor = theme.primary
                    )
                    .clip(RoundedCornerShape(34.dp))
                    .background(Brush.linearGradient(theme.buttonGradient))
                    .clickable(enabled = hasQuota) { onScan() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.CameraAlt,
                    contentDescription = "اسکن سند",
                    tint = theme.buttonTextColor,
                    modifier = Modifier.size(54.dp)
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                if (hasQuota) "اسکن سند" else "سهمیه شما تمام شده است",
                fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold,
                color = theme.ink,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (hasQuota) {
                    "عکس سؤال را بگیرید و کادر برش را دور سؤال و گزینه‌ها تنظیم کنید."
                } else {
                    "برای ادامه استفاده، سهمیه جدید لازم است."
                },
                color = theme.muted,
                textAlign = TextAlign.Center,
                fontSize = 14.sp
            )
        }
    }

    Spacer(Modifier.height(14.dp))
    ThemedOutlinedButton(
        theme = theme,
        text = "تاریخچهٔ سؤال‌ها",
        modifier = Modifier.fillMaxWidth()
    ) { onHistory() }
}

@Composable
private fun MinimalHome(
    theme: AppThemeSpec,
    session: Session,
    homeTitle: String,
    hasCustomName: Boolean,
    hasQuota: Boolean,
    progress: Float,
    errorText: String?,
    onScan: () -> Unit,
    onHistory: () -> Unit,
    onAdmin: () -> Unit,
    onLogout: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            homeTitle,
            fontSize = if (hasCustomName) 24.sp else 32.sp,
            fontWeight = FontWeight.ExtraBold,
            color = theme.ink,
            lineHeight = 36.sp,
            maxLines = 2,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onLogout) { Text("خروج", color = theme.ink) }
    }
    Spacer(Modifier.height(18.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(theme.cardBorder))
    Spacer(Modifier.height(18.dp))

    Text("سهمیه باقی‌مانده", color = theme.muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            if (session.isAdmin) "∞" else session.quotaRemaining.toString(),
            fontSize = 76.sp,
            lineHeight = 82.sp,
            fontWeight = FontWeight.ExtraBold,
            color = theme.ink
        )
        Spacer(Modifier.size(10.dp))
        Text(
            if (session.isAdmin) "دسترسی نامحدود" else "از ${session.quotaTotal} سؤال",
            color = theme.muted,
            fontSize = 16.sp,
            modifier = Modifier.padding(bottom = 12.dp)
        )
    }
    Spacer(Modifier.height(12.dp))
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp),
        color = theme.ink,
        trackColor = theme.cardBorder
    )

    if (session.isAdmin) {
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onAdmin() }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("پنل مدیریت", fontWeight = FontWeight.ExtraBold, color = theme.ink, fontSize = 17.sp)
                Text("کاربران، سهمیه و تنظیمات سامانه", color = theme.muted, fontSize = 12.sp)
            }
            Text("ورود ←", color = theme.ink, fontWeight = FontWeight.Bold)
        }
    }

    if (errorText != null) {
        Spacer(Modifier.height(14.dp))
        Text(errorText, color = theme.danger, fontWeight = FontWeight.SemiBold)
    }

    Spacer(Modifier.height(18.dp))
    ThemedCard(
        theme = theme,
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (hasQuota) 1f else 0.4f)
            .clickable(enabled = hasQuota) { onScan() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(theme.ink),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.CameraAlt,
                    contentDescription = "اسکن سند",
                    tint = theme.backgroundBottom,
                    modifier = Modifier.size(28.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    if (hasQuota) "اسکن سند" else "سهمیه شما تمام شده است",
                    fontSize = 21.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = theme.ink
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    if (hasQuota) "عکس بگیرید، کادر برش را تنظیم کنید و پاسخ را ببینید."
                    else "برای ادامه استفاده، سهمیه جدید لازم است.",
                    color = theme.muted,
                    fontSize = 13.sp,
                    lineHeight = 20.sp
                )
            }
            Text("←", color = theme.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
    }

    Spacer(Modifier.height(12.dp))
    ThemedOutlinedButton(
        theme = theme,
        text = "تاریخچهٔ سؤال‌ها",
        modifier = Modifier.fillMaxWidth()
    ) { onHistory() }
}

@Composable
private fun RoyalHome(
    theme: AppThemeSpec,
    session: Session,
    homeTitle: String,
    hasCustomName: Boolean,
    hasQuota: Boolean,
    progress: Float,
    errorText: String?,
    onScan: () -> Unit,
    onHistory: () -> Unit,
    onAdmin: () -> Unit,
    onLogout: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            homeTitle,
            fontSize = if (hasCustomName) 23.sp else 27.sp,
            fontWeight = FontWeight.ExtraBold,
            color = theme.accent,
            maxLines = 2,
            lineHeight = 31.sp,
            textAlign = TextAlign.Start,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onLogout) { Text("خروج", color = theme.primary, fontWeight = FontWeight.Bold) }
    }
    Spacer(Modifier.height(10.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(theme.primary.copy(alpha = 0.5f)))
        Text("  ✦  ", color = theme.primary, fontSize = 12.sp)
        Box(Modifier.weight(1f).height(1.dp).background(theme.primary.copy(alpha = 0.5f)))
    }
    Spacer(Modifier.height(18.dp))

    ThemedCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("سهمیه باقی‌مانده", color = theme.muted, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                if (session.isAdmin) "بی‌نهایت" else session.quotaRemaining.toString(),
                fontSize = if (session.isAdmin) 42.sp else 60.sp,
                fontWeight = FontWeight.ExtraBold,
                color = theme.accent
            )
            Text(
                if (session.isAdmin) "دسترسی نامحدود" else "از ${session.quotaTotal} سؤال",
                color = theme.muted,
                fontSize = 16.sp
            )
            Spacer(Modifier.height(14.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(99.dp)),
                color = theme.primary,
                trackColor = theme.cardAlt
            )
        }
    }

    if (session.isAdmin) {
        Spacer(Modifier.height(14.dp))
        ThemedCard(
            theme = theme,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onAdmin() }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("✦", color = theme.primary, fontSize = 16.sp)
                    Spacer(Modifier.size(10.dp))
                    Column {
                        Text("پنل مدیریت", fontWeight = FontWeight.ExtraBold, color = theme.accent, fontSize = 17.sp)
                        Text("کاربران، سهمیه و تنظیمات سامانه", color = theme.muted, fontSize = 12.sp)
                    }
                }
                Text("ورود", color = theme.primary, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (errorText != null) {
        Spacer(Modifier.height(14.dp))
        Text(errorText, color = theme.danger, fontWeight = FontWeight.SemiBold)
    }

    Spacer(Modifier.height(20.dp))
    ThemedCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 30.dp, horizontal = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(154.dp)
                    .border(1.5.dp, theme.primary.copy(alpha = 0.8f), CircleShape)
                    .padding(8.dp)
                    .alpha(if (hasQuota) 1f else 0.35f)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(theme.buttonGradient))
                    .clickable(enabled = hasQuota) { onScan() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.CameraAlt,
                    contentDescription = "اسکن سند",
                    tint = theme.buttonTextColor,
                    modifier = Modifier.size(60.dp)
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                if (hasQuota) "اسکن سند" else "سهمیه شما تمام شده است",
                fontSize = 27.sp,
                fontWeight = FontWeight.ExtraBold,
                color = theme.accent,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                if (hasQuota) {
                    "اول از سؤال عکس بگیرید، بعد کادر برش را فقط دور سؤال و گزینه‌ها بکشید."
                } else {
                    "برای ادامه استفاده، سهمیه جدید لازم است."
                },
                color = theme.muted,
                textAlign = TextAlign.Center
            )
        }
    }

    Spacer(Modifier.height(14.dp))
    ThemedOutlinedButton(
        theme = theme,
        text = "تاریخچهٔ سؤال‌ها",
        modifier = Modifier.fillMaxWidth()
    ) { onHistory() }
}

@Composable
private fun PreviewScreen(
    uri: Uri,
    errorText: String?,
    answer: String?,
    sending: Boolean,
    quotaRemaining: Int,
    isAdmin: Boolean,
    inputMode: String,
    hasPreviousAnswer: Boolean,
    onViewPrevious: () -> Unit,
    onOcr: suspend (Uri) -> KetabOcr.OcrResult,
    onRescan: () -> Unit,
    onCancel: () -> Unit,
    onSend: (String) -> Unit,
    onSendImage: () -> Unit,
    onNextQuestion: () -> Unit
) {
    val isVision = inputMode == "vision"
    var displayRotation by remember(uri) { mutableStateOf(0f) }
    val rawBitmap = rememberBitmap(uri)
    val bitmap = remember(rawBitmap, displayRotation) {
        rawBitmap?.let { image ->
            val corrected = autocontrastBitmap(image.asAndroidBitmap())
            val rotated = if (displayRotation == 0f) corrected
            else rotateBitmap(corrected, displayRotation)
            rotated.asImageBitmap()
        }
    }
    val previewContext = LocalContext.current
    val previewPrefs = remember {
        previewContext.applicationContext.getSharedPreferences("scan_answer_prefs", Context.MODE_PRIVATE)
    }
    val draftKey = remember(uri) { "ocr_draft_" + uri.hashCode() }
    var ocrText by remember(uri) { mutableStateOf<String?>(null) }
    var editableText by remember(uri) { mutableStateOf("") }
    var ocrDone by remember(uri) { mutableStateOf(false) }
    var ocrError by remember(uri) { mutableStateOf<String?>(null) }
    var visionAutoStarted by remember(uri, isVision) { mutableStateOf(false) }
    var entered by remember(uri) { mutableStateOf(false) }

    LaunchedEffect(uri, isVision) {
        entered = true
        if (isVision) {
            if (!visionAutoStarted) {
                visionAutoStarted = true
                onSendImage()
            }
            return@LaunchedEffect
        }
        try {
            val result = onOcr(uri)
            ocrText = result.text
            val savedDraft = previewPrefs.getString(draftKey, null)
            editableText = if (!savedDraft.isNullOrEmpty()) savedDraft else result.text
            displayRotation = result.rotationDegrees
        } catch (e: Exception) {
            ocrError = "خواندن متن روی گوشی ناموفق بود: ${e.message ?: "خطای نامشخص"}"
        } finally {
            ocrDone = true
        }
    }

    val theme = LocalAppTheme.current
    val hasAnswer = answer != null
    val bouncyEnter = fadeIn(tween(200)) +
        scaleIn(initialScale = 0.82f, animationSpec = BouncySpring) +
        slideInVertically(animationSpec = BouncySlideSpring) { it / 4 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (theme.style == AppDesign.Minimal) 18.dp else 24.dp, vertical = 22.dp)
    ) {
        // 1) Newest item at the top: actions before sending, answer + next button after.
        AnimatedVisibility(visible = entered, enter = bouncyEnter) {
            AnimatedContent(
                targetState = hasAnswer,
                transitionSpec = {
                    (
                        fadeIn(tween(180)) +
                            scaleIn(initialScale = 0.78f, animationSpec = BouncySpring) +
                            slideInVertically(animationSpec = BouncySlideSpring) { -it / 3 }
                        ).togetherWith(
                        fadeOut(tween(120)) +
                            scaleOut(targetScale = 0.86f, animationSpec = BouncySpring) +
                            slideOutVertically(animationSpec = BouncySlideSpring) { -it / 3 }
                    ).using(SizeTransform(clip = false))
                },
                label = "actions_to_answer"
            ) { showingAnswer ->
                if (!showingAnswer) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        ThemedPrimaryButton(
                            theme = theme,
                            text = if (sending) "در حال ارسال…" else "ارسال سؤال",
                            enabled = !sending && (
                                if (isVision) visionAutoStarted
                                else ocrDone && editableText.isNotBlank()
                                ),
                            icon = { Icon(Icons.Filled.Send, null, tint = theme.buttonTextColor) }
                        ) {
                            if (isVision) onSendImage() else onSend(editableText)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ThemedOutlinedButton(
                                theme = theme,
                                text = "اسکن مجدد",
                                modifier = Modifier.weight(1f),
                                enabled = !sending,
                                icon = { Icon(Icons.Filled.Refresh, contentDescription = null, tint = theme.ink) }
                            ) { onRescan() }
                            ThemedOutlinedButton(
                                theme = theme,
                                text = "انصراف",
                                modifier = Modifier.weight(1f),
                                enabled = !sending,
                                icon = { Icon(Icons.Filled.Close, contentDescription = null, tint = theme.ink) }
                            ) { onCancel() }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AnswerCard(theme, answer.orEmpty(), previewContext)

                        Spacer(Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(if (theme.style == AppDesign.Minimal) 6.dp else 99.dp))
                                .background(theme.cardAlt)
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            Text(
                                if (isAdmin) "سهمیه باقی‌مانده: بی‌نهایت"
                                else "سهمیه باقی‌مانده: $quotaRemaining",
                                color = theme.ink,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(Modifier.height(18.dp))
                        ThemedPrimaryButton(
                            theme = theme,
                            text = if (isAdmin || quotaRemaining > 0) "ارسال سؤال بعدی"
                            else "سهمیه تمام شد",
                            enabled = isAdmin || quotaRemaining > 0,
                            icon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = theme.buttonTextColor
                                )
                            }
                        ) { onNextQuestion() }

                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = onCancel) {
                            Text("بازگشت به صفحه سهمیه", color = theme.primary, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (hasPreviousAnswer) {
            Spacer(Modifier.height(12.dp))
            ThemedOutlinedButton(
                theme = theme,
                text = "مشاهده جواب قبلی",
                modifier = Modifier.fillMaxWidth(),
                enabled = !sending,
                icon = {
                    Icon(
                        Icons.Filled.History,
                        contentDescription = null,
                        tint = theme.ink
                    )
                }
            ) { onViewPrevious() }
        }

        if (errorText != null) {
            Spacer(Modifier.height(14.dp))
            Text(
                errorText,
                color = theme.danger,
                fontWeight = FontWeight.SemiBold
            )
        }

        // 2) Extracted text above the image preview (OCR and combined modes).
        if (!isVision) {
            Spacer(Modifier.height(18.dp))
            AnimatedVisibility(visible = entered, enter = bouncyEnter) {
                ThemedCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            "متن استخراج شده از تصویر",
                            fontWeight = FontWeight.ExtraBold,
                            color = theme.ink,
                            fontSize = 18.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "اگر متن استخراج شده با متن سوال یکسان نیست، متن رو ویرایش کنید",
                            color = theme.danger,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            lineHeight = 20.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        when {
                            !ocrDone -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = theme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text("در حال خواندن متن روی گوشی…", color = theme.muted)
                            }
                            else -> {
                                if (ocrError != null) {
                                    Text(
                                        ocrError ?: "",
                                        color = theme.danger,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                                ThemedTextField(
                                    theme = theme,
                                    value = editableText,
                                    onValueChange = {
                                        editableText = it
                                        previewPrefs.edit().putString(draftKey, it).apply()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    enabled = !sending,
                                    placeholder = {
                                        Text(
                                            "متنی پیدا نشد؛ می‌توانید متن سوال را تایپ کنید.",
                                            color = theme.muted
                                        )
                                    },
                                    textStyle = TextStyle(
                                        color = theme.ink,
                                        fontSize = 17.sp,
                                        lineHeight = 30.sp
                                    ),
                                    minLines = 4,
                                    maxLines = 12
                                )
                                if (ocrText != null && editableText != ocrText) {
                                    TextButton(
                                        onClick = {
                                            editableText = ocrText.orEmpty()
                                            previewPrefs.edit().putString(draftKey, editableText).apply()
                                        },
                                        enabled = !sending
                                    ) {
                                        Text(
                                            "بازگردانی به متن اصلی OCR",
                                            color = theme.primary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3) Image preview at the very bottom.
        Spacer(Modifier.height(18.dp))
        AnimatedVisibility(visible = entered, enter = bouncyEnter) {
            ThemedCard(theme = theme, modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 300.dp, max = 560.dp)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = "سند اسکن‌شده",
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(if (theme.style == AppDesign.Minimal) 6.dp else 16.dp)),
                            contentScale = ContentScale.FillWidth
                        )
                    } else {
                        CircularProgressIndicator(color = theme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviousAnswerDialog(
    previous: PreviousQa,
    onDismiss: () -> Unit
) {
    val theme = LocalAppTheme.current
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.card,
        shape = RoundedCornerShape(theme.cardCorner),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.History,
                    contentDescription = null,
                    tint = theme.primary
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    "جواب قبلی",
                    color = theme.ink,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 20.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "سؤال قبلی",
                    color = theme.primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    previous.question,
                    color = theme.ink,
                    fontSize = 14.sp,
                    lineHeight = 24.sp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "پاسخ قبلی",
                    color = theme.success,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(4.dp))
                SelectionContainer {
                    Text(
                        previous.answer,
                        color = theme.ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 32.sp
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        copyPlainText(context, "پاسخ قبلی", previous.answer)
                    }) {
                        Text("کپی پاسخ", color = theme.primary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                    TextButton(onClick = {
                        sharePlainText(
                            context,
                            "جواب قبلی",
                            "سؤال:\n${previous.question}\n\nپاسخ:\n${previous.answer}"
                        )
                    }) {
                        Text("اشتراک‌گذاری", color = theme.primary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("بستن", color = theme.primary, fontWeight = FontWeight.Bold)
            }
        }
    )
}

@Composable
private fun AnswerCard(
    theme: AppThemeSpec,
    answer: String,
    context: android.content.Context
) {
    val headerGradient = Brush.horizontalGradient(
        listOf(theme.answerHeaderTop, theme.answerHeaderBottom)
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(theme.cardCorner),
        colors = CardDefaults.cardColors(containerColor = theme.card),
        border = BorderStroke(2.5.dp, headerGradient),
        elevation = CardDefaults.cardElevation(defaultElevation = if (theme.isDark) 0.dp else 10.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(headerGradient)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.24f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }
                Spacer(Modifier.size(12.dp))
                Column {
                    Text(
                        "پاسخ",
                        fontSize = 29.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White
                    )
                    Text(
                        "پاسخ سؤال شما آماده است",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.92f)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp)
                    .clip(RoundedCornerShape(theme.fieldCorner))
                    .background(theme.answerCard)
                    .padding(horizontal = 18.dp, vertical = 18.dp)
            ) {
                SelectionContainer {
                    Text(
                        answer,
                        fontSize = 22.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = theme.answerInk
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ThemedOutlinedButton(
                    theme = theme,
                    text = "کپی پاسخ",
                    modifier = Modifier.weight(1f)
                ) {
                    copyPlainText(context, "پاسخ", answer)
                }
                ThemedOutlinedButton(
                    theme = theme,
                    text = "اشتراک‌گذاری",
                    modifier = Modifier.weight(1f)
                ) {
                    sharePlainText(context, "اشتراک‌گذاری پاسخ", answer)
                }
            }
        }
    }
}

@Composable
private fun HistoryScreen(
    token: String,
    onBack: () -> Unit,
    onAuthExpired: () -> Unit
) {
    val theme = LocalAppTheme.current
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(reload) {
        loading = true
        error = null
        try {
            items = BackendApi.history(token, query.trim())
        } catch (e: ApiException) {
            if (e.statusCode == 401) onAuthExpired()
            else error = e.message ?: "دریافت تاریخچه ناموفق بود."
        } catch (e: Exception) {
            error = e.message ?: "دریافت تاریخچه ناموفق بود."
        } finally {
            loading = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (theme.style == AppDesign.Minimal) 18.dp else 22.dp, vertical = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) {
                Text("بازگشت", color = theme.primary, fontWeight = FontWeight.Bold)
            }
            Text(
                "تاریخچهٔ سؤال‌ها",
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold,
                color = theme.ink,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ThemedTextField(
                theme = theme,
                value = query,
                onValueChange = { query = it },
                label = { Text("جستجو در سؤال‌ها و پاسخ‌ها", color = theme.muted) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { reload += 1 },
                enabled = !loading
            ) {
                Text("جستجو", color = theme.primary, fontWeight = FontWeight.Bold)
            }
        }
        if (loading) {
            Spacer(Modifier.height(18.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    color = theme.primary,
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp
                )
                Text("در حال دریافت تاریخچه…", color = theme.muted)
            }
        }
        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(error ?: "", color = theme.danger, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { reload += 1 }) {
                Text("تلاش دوباره", color = theme.primary)
            }
        }
        if (!loading && error == null && items.isEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text("هنوز سؤالی ثبت نشده است.", color = theme.muted)
        }
        Spacer(Modifier.height(10.dp))
        for (item in items) {
            ThemedCard(
                theme = theme,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        formatTimestamp(item.createdAt),
                        color = theme.muted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("سؤال", color = theme.primary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(item.question, color = theme.ink, fontSize = 15.sp, lineHeight = 24.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("پاسخ", color = theme.success, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        item.answer,
                        color = theme.ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 30.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            copyPlainText(context, "پاسخ", item.answer)
                        }) { Text("کپی پاسخ", color = theme.primary, fontSize = 13.sp) }
                        TextButton(onClick = {
                            sharePlainText(
                                context,
                                "اشتراک‌گذاری",
                                "سؤال:\n${item.question}\n\nپاسخ:\n${item.answer}"
                            )
                        }) { Text("اشتراک‌گذاری", color = theme.primary, fontSize = 13.sp) }
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

internal fun sharePlainText(context: Context, title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, title))
}

internal fun copyPlainText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

internal fun formatTimestamp(ms: Long): String {
    if (ms <= 0) return "بدون تاریخ"
    return SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("fa", "IR")).format(Date(ms))
}

@Composable
private fun UpdateScreen(
    state: UpdateState,
    canInstall: Boolean,
    onRetry: () -> Unit,
    onInstall: () -> Unit,
    onPermission: () -> Unit
) {
    val theme = LocalAppTheme.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(RoundedCornerShape(theme.cardCorner))
                .background(theme.cardAlt)
                .then(
                    if (theme.cardBorderWidth > 0.dp) {
                        Modifier.border(theme.cardBorderWidth, theme.cardBorder, RoundedCornerShape(theme.cardCorner))
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = null,
                tint = theme.primary,
                modifier = Modifier.size(48.dp)
            )
        }
        Spacer(Modifier.height(22.dp))
        Text(
            "به‌روزرسانی برنامه",
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            color = theme.ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))

        when (state) {
            UpdateState.Checking -> {
                Text(
                    "در حال بررسی به‌روزرسانی…",
                    color = theme.muted,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                CircularProgressIndicator(color = theme.primary)
            }

            is UpdateState.Downloading -> {
                Text(
                    "نسخهٔ جدید ${state.info.versionName} در دسترس است",
                    fontWeight = FontWeight.Bold,
                    color = theme.ink,
                    textAlign = TextAlign.Center
                )
                if (state.info.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.info.notes,
                        color = theme.muted,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp
                    )
                }
                Spacer(Modifier.height(22.dp))
                LinearProgressIndicator(
                    progress = { state.progress.coerceIn(0, 100) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(99.dp)),
                    color = theme.primary,
                    trackColor = theme.cardAlt
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    if (state.progress > 0) "در حال دانلود به‌روزرسانی… ٪${state.progress}"
                    else "در حال دانلود به‌روزرسانی…",
                    color = theme.muted
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "برای ادامهٔ استفاده، نصب نسخهٔ جدید الزامی است.",
                    color = theme.danger,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp
                )
            }

            is UpdateState.ReadyToInstall -> {
                Text(
                    "نسخهٔ جدید ${state.info.versionName} دانلود شد",
                    fontWeight = FontWeight.Bold,
                    color = theme.ink,
                    textAlign = TextAlign.Center
                )
                if (state.info.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.info.notes,
                        color = theme.muted,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "برای ادامه باید نسخهٔ جدید نصب شود. اگر پنجرهٔ نصب باز نشد، دکمهٔ زیر را بزنید.",
                    color = theme.muted,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                if (canInstall) {
                    ThemedPrimaryButton(
                        theme = theme,
                        text = "نصب به‌روزرسانی",
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.CheckCircle, null, tint = theme.buttonTextColor) }
                    ) { onInstall() }
                } else {
                    ThemedPrimaryButton(
                        theme = theme,
                        text = "اجازهٔ نصب به‌روزرسانی",
                        modifier = Modifier.fillMaxWidth(),
                        icon = { Icon(Icons.Filled.CheckCircle, null, tint = theme.buttonTextColor) }
                    ) { onPermission() }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "در صفحهٔ بعد گزینهٔ «مجاز کردن از این منبع» را روشن کنید.",
                        color = theme.muted,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            is UpdateState.Error -> {
                Text(
                    state.message,
                    color = theme.danger,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                ThemedPrimaryButton(
                    theme = theme,
                    text = "تلاش مجدد",
                    modifier = Modifier.fillMaxWidth(),
                    icon = { Icon(Icons.Filled.Refresh, null, tint = theme.buttonTextColor) }
                ) { onRetry() }
            }

            else -> Unit
        }

        Spacer(Modifier.height(28.dp))
        Text(
            "نسخهٔ فعلی: ${BuildConfig.VERSION_NAME}",
            color = theme.muted,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun rememberBitmap(uri: Uri): ImageBitmap? {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            decodeSampledBitmap(context, uri, maxDimension = 1800)
        }
    }
    return bitmap?.asImageBitmap()
}

private fun decodeSampledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? =
    decodeOrientedBitmap(context, uri, maxDimension)
