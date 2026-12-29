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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Teal,
                    secondary = Blue,
                    background = Color(0xFFF4FAFA),
                    surface = Color.White,
                    onSurface = Ink
                )
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        ScanAnswerApp()
                    }
                }
            }
        }
    }
}

private enum class Screen { Login, Home, History, Camera, Crop, Preview, Admin }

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
            inputMode = o.optString("inputMode", "ocr").takeIf { it == "vision" } ?: "ocr"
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
    var binaOcr by remember { mutableStateOf<BinaOcr?>(null) }

    var busyInfo by remember { mutableStateOf<BusyInfo?>(null) }
    var timeoutPrompt by remember { mutableStateOf<TimeoutPrompt?>(null) }

    var updateState by remember { mutableStateOf<UpdateState>(UpdateState.Checking) }
    var updateRetry by remember { mutableStateOf(0) }
    var installOnResume by remember { mutableStateOf(false) }
    var canInstallNow by remember { mutableStateOf(UpdateManager.canInstallPackages(context)) }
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PageBackground)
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
        capturedUri = null
        sending = false
        errorText = message
        screen = Screen.Login
    }

    suspend fun runLocalOcr(uri: Uri): BinaOcr.OcrResult {
        if (!BinaOcr.modelsReady(context)) {
            BinaOcr.ensureModels(context) { percent ->
                busyInfo = BusyInfo(
                    message = "در حال آماده‌سازی خواندن متن روی گوشی… ٪$percent",
                    showTimer = false
                )
            }
            busyInfo = null
        }
        val ocr = binaOcr ?: withContext(Dispatchers.IO) { BinaOcr(context) }
            .also { binaOcr = it }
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
            sending = true
            busyInfo = BusyInfo(
                if (imageUri != null) "در حال ارسال تصویر سؤال و دریافت پاسخ از سرور…"
                else "در حال ارسال سؤال و دریافت پاسخ از سرور…"
            )
            timeoutPrompt = null
            errorText = null
            try {
                val result = if (imageUri != null) {
                    val base64 = withContext(Dispatchers.IO) {
                        encodeImageBase64ForUpload(context, imageUri)
                    }
                    BackendApi.askImage(token, base64)
                } else {
                    BackendApi.ask(token, text)
                }
                if (authToken == token) {
                    answer = result.answer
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
                    e.statusCode == 408 -> {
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

    // Refresh quota / validate the saved session whenever the user reaches Home.
    LaunchedEffect(screen) {
        if (screen != Screen.Home) return@LaunchedEffect
        val token = authToken ?: return@LaunchedEffect
        try {
            val fresh = BackendApi.me(token)
            if (authToken == token) setAuth(token, fresh)
        } catch (e: ApiException) {
            if (e.statusCode == 401 && authToken == token) {
                endSession("نشست شما منقضی شده است. لطفاً دوباره وارد شوید.")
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(PageBackground)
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
                            onOcr = { runLocalOcr(it) },
                            onRescan = {
                                if (!sending) {
                                    answer = null
                                    openCamera()
                                }
                            },
                            onCancel = {
                                if (!sending) {
                                    previewUri = null
                                    answer = null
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
                                        attemptAsk(token, ocrText)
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
                                        answer = null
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
                        }
                    )
                }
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

@Composable
private fun LoginScreen(
    errorText: String?,
    onLogin: (nationalCode: String, pin: String?) -> Unit
) {
    var nationalCode by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    val isAdminCode = nationalCode == ADMIN_NATIONAL_CODE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(R.drawable.logo),
            contentDescription = null,
            modifier = Modifier.size(132.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.app_name),
            fontSize = 36.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Ink
        )
        Spacer(Modifier.height(34.dp))
        Text(
            "ورود",
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            color = Ink,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(18.dp))
        Text(
            "کد ملی",
            color = Muted,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = nationalCode,
            onValueChange = { value ->
                nationalCode = value.filter { it.isDigit() }.take(10)
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("کد ملی ۱۰ رقمی") },
            leadingIcon = {
                Icon(Icons.Filled.Person, contentDescription = null, tint = Muted)
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(16.dp)
        )

        if (isAdminCode) {
            Spacer(Modifier.height(18.dp))
            Text(
                "رمز مدیر",
                color = Muted,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = pin,
                onValueChange = { value ->
                    pin = value.filter { it.isDigit() }.take(16)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("رمز مدیر را وارد کنید") },
                leadingIcon = {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = Muted)
                },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                shape = RoundedCornerShape(16.dp)
            )
        }

        if (errorText != null) {
            Spacer(Modifier.height(12.dp))
            Text(
                errorText,
                color = Color(0xFFC62828),
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(Modifier.height(22.dp))
        GradientButton(text = "بررسی و ورود") {
            onLogin(nationalCode, if (isAdminCode) pin else null)
        }

        Spacer(Modifier.height(28.dp))
        Text(
            "نسخه ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            color = Muted,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun HomeScreen(
    session: Session,
    errorText: String?,
    onScan: () -> Unit,
    onHistory: () -> Unit,
    onAdmin: () -> Unit,
    onLogout: () -> Unit
) {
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
            .padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                homeTitle,
                fontSize = if (hasCustomName) 25.sp else 30.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Ink,
                maxLines = 2,
                lineHeight = 34.sp,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            )
            TextButton(onClick = onLogout) { Text("خروج") }
        }
        Spacer(Modifier.height(22.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 5.dp)
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text("سهمیه باقی‌مانده", color = Muted, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        if (session.isAdmin) "بی‌نهایت" else session.quotaRemaining.toString(),
                        fontSize = if (session.isAdmin) 44.sp else 64.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Teal
                    )
                    Spacer(Modifier.size(12.dp))
                    Text(
                        if (session.isAdmin) "دسترسی نامحدود" else "از ${session.quotaTotal} سؤال",
                        color = Muted,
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
                    color = Teal,
                    trackColor = Color(0xFFE3EEF2)
                )
            }
        }

        if (session.isAdmin) {
            Spacer(Modifier.height(16.dp))
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAdmin() },
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Person,
                            contentDescription = null,
                            tint = Teal
                        )
                        Spacer(Modifier.size(12.dp))
                        Column {
                            Text(
                                "پنل مدیریت",
                                fontWeight = FontWeight.ExtraBold,
                                color = Ink,
                                fontSize = 18.sp
                            )
                            Text(
                                "کاربران، سهمیه و مدل‌های پاسخ‌گویی",
                                color = Muted,
                                fontSize = 13.sp
                            )
                        }
                    }
                    Text("ورود", color = Teal, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (errorText != null) {
            Spacer(Modifier.height(16.dp))
            Text(errorText, color = Color(0xFFC62828), fontWeight = FontWeight.SemiBold)
        }

        Spacer(Modifier.height(28.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 5.dp)
        ) {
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
                        .background(PrimaryGradient)
                        .clickable(enabled = hasQuota) { onScan() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = "اسکن سند",
                        tint = Color.White,
                        modifier = Modifier.size(62.dp)
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    if (hasQuota) "اسکن سند" else "سهمیه شما تمام شده است",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Ink,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (hasQuota) {
                        "اول از سؤال عکس بگیرید، بعد کادر برش را فقط دور سؤال و گزینه‌ها بکشید."
                    } else {
                        "برای ادامه استفاده، سهمیه جدید لازم است."
                    },
                    color = Muted,
                    textAlign = TextAlign.Center
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = onHistory,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("تاریخچهٔ سؤال‌ها", color = Ink, fontWeight = FontWeight.Bold)
        }
    }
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
    onOcr: suspend (Uri) -> BinaOcr.OcrResult,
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

    val hasAnswer = answer != null
    val bouncyEnter = fadeIn(tween(200)) +
        scaleIn(initialScale = 0.82f, animationSpec = BouncySpring) +
        slideInVertically(animationSpec = BouncySlideSpring) { it / 4 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 24.dp)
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
                        GradientButton(
                            text = if (sending) "در حال ارسال…" else "ارسال سؤال",
                            enabled = !sending && (
                                if (isVision) visionAutoStarted
                                else ocrDone && editableText.isNotBlank()
                                ),
                            icon = { Icon(Icons.Filled.Send, null, tint = Color.White) }
                        ) {
                            if (isVision) onSendImage() else onSend(editableText)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = onRescan,
                                enabled = !sending,
                                modifier = Modifier.weight(1f).height(54.dp),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text("اسکن مجدد")
                            }
                            OutlinedButton(
                                onClick = onCancel,
                                enabled = !sending,
                                modifier = Modifier.weight(1f).height(54.dp),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = null)
                                Spacer(Modifier.size(8.dp))
                                Text("انصراف")
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(30.dp),
                            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFDF7)),
                            border = BorderStroke(
                                2.5.dp,
                                Brush.horizontalGradient(
                                    listOf(Color(0xFFFF7A00), Color(0xFFF2B705))
                                )
                            ),
                            elevation = CardDefaults.cardElevation(defaultElevation = 12.dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(Color(0xFFFF7A00), Color(0xFFF2B705))
                                            )
                                        )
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
                                        .clip(RoundedCornerShape(20.dp))
                                        .background(Color(0xFFFFF3D6))
                                        .padding(horizontal = 18.dp, vertical = 18.dp)
                                ) {
                                    SelectionContainer {
                                        Text(
                                            answer.orEmpty(),
                                            fontSize = 22.sp,
                                            lineHeight = 40.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF2A1608)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            copyPlainText(previewContext, "پاسخ", answer.orEmpty())
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Text("کپی پاسخ", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            sharePlainText(previewContext, "اشتراک‌گذاری پاسخ", answer.orEmpty())
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Text("اشتراک‌گذاری", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(99.dp))
                                .background(Color(0xFFEAF6F6))
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            Text(
                                if (isAdmin) "سهمیه باقی‌مانده: بی‌نهایت"
                                else "سهمیه باقی‌مانده: $quotaRemaining",
                                color = Ink,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Spacer(Modifier.height(18.dp))
                        GradientButton(
                            text = if (isAdmin || quotaRemaining > 0) "ارسال سؤال بعدی"
                            else "سهمیه تمام شد",
                            enabled = isAdmin || quotaRemaining > 0,
                            icon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    tint = Color.White
                                )
                            }
                        ) { onNextQuestion() }

                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = onCancel) { Text("بازگشت به صفحه سهمیه") }
                    }
                }
            }
        }

        if (errorText != null) {
            Spacer(Modifier.height(14.dp))
            Text(
                errorText,
                color = Color(0xFFC62828),
                fontWeight = FontWeight.SemiBold
            )
        }

        // 2) Extracted text above the image preview (OCR mode only).
        if (!isVision) {
            Spacer(Modifier.height(18.dp))
            AnimatedVisibility(visible = entered, enter = bouncyEnter) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 5.dp)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            "متن استخراج شده از تصویر",
                            fontWeight = FontWeight.ExtraBold,
                            color = Ink,
                            fontSize = 18.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "اگر متن استخراج شده با متن سوال یکسان نیست، متن رو ویرایش کنید",
                            color = Color(0xFFC62828),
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
                                    color = Teal,
                                    modifier = Modifier.size(22.dp)
                                )
                                Text("در حال خواندن متن روی گوشی…", color = Muted)
                            }
                            else -> {
                                if (ocrError != null) {
                                    Text(
                                        ocrError ?: "",
                                        color = Color(0xFFC62828),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                                OutlinedTextField(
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
                                            color = Muted
                                        )
                                    },
                                    textStyle = TextStyle(
                                        color = Ink,
                                        fontSize = 17.sp,
                                        lineHeight = 30.sp
                                    ),
                                    shape = RoundedCornerShape(16.dp),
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
                                        Text("بازگردانی به متن اصلی OCR", fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 5.dp)
            ) {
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
                                .clip(RoundedCornerShape(16.dp)),
                            contentScale = ContentScale.FillWidth
                        )
                    } else {
                        CircularProgressIndicator(color = Teal)
                    }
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
            .background(PageBackground)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("بازگشت", fontWeight = FontWeight.Bold) }
            Text(
                "تاریخچهٔ سؤال‌ها",
                fontSize = 23.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Ink,
                modifier = Modifier.padding(start = 6.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("جستجو در سؤال‌ها و پاسخ‌ها") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp)
            )
            TextButton(
                onClick = { reload += 1 },
                enabled = !loading
            ) {
                Text("جستجو", fontWeight = FontWeight.Bold)
            }
        }
        if (loading) {
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(color = Teal, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                Text("در حال دریافت تاریخچه…", color = Muted)
            }
        }
        if (error != null) {
            Spacer(Modifier.height(12.dp))
            Text(error ?: "", color = Color(0xFFC62828), fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { reload += 1 }) { Text("تلاش دوباره") }
        }
        if (!loading && error == null && items.isEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text("هنوز سؤالی ثبت نشده است.", color = Muted)
        }
        Spacer(Modifier.height(10.dp))
        for (item in items) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        formatTimestamp(item.createdAt),
                        color = Muted,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("سؤال", color = Teal, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(item.question, color = Ink, fontSize = 15.sp, lineHeight = 24.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("پاسخ", color = Teal, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        item.answer,
                        color = Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 30.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = {
                            copyPlainText(context, "پاسخ", item.answer)
                        }) { Text("کپی پاسخ", fontSize = 13.sp) }
                        TextButton(onClick = {
                            sharePlainText(
                                context,
                                "اشتراک‌گذاری",
                                "سؤال:\n${item.question}\n\nپاسخ:\n${item.answer}"
                            )
                        }) { Text("اشتراک‌گذاری", fontSize = 13.sp) }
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
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xFFE0F5F5)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = null,
                tint = Teal,
                modifier = Modifier.size(48.dp)
            )
        }
        Spacer(Modifier.height(22.dp))
        Text(
            "به‌روزرسانی برنامه",
            fontSize = 28.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(10.dp))

        when (state) {
            UpdateState.Checking -> {
                Text(
                    "در حال بررسی به‌روزرسانی…",
                    color = Muted,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                CircularProgressIndicator(color = Teal)
            }

            is UpdateState.Downloading -> {
                Text(
                    "نسخهٔ جدید ${state.info.versionName} در دسترس است",
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                    textAlign = TextAlign.Center
                )
                if (state.info.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.info.notes,
                        color = Muted,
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
                    color = Teal,
                    trackColor = Color(0xFFE3EEF2)
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    if (state.progress > 0) "در حال دانلود به‌روزرسانی… ٪${state.progress}"
                    else "در حال دانلود به‌روزرسانی…",
                    color = Muted
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    "برای ادامهٔ استفاده، نصب نسخهٔ جدید الزامی است.",
                    color = Color(0xFFC62828),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    fontSize = 14.sp
                )
            }

            is UpdateState.ReadyToInstall -> {
                Text(
                    "نسخهٔ جدید ${state.info.versionName} دانلود شد",
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                    textAlign = TextAlign.Center
                )
                if (state.info.notes.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        state.info.notes,
                        color = Muted,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp
                    )
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "برای ادامه باید نسخهٔ جدید نصب شود. اگر پنجرهٔ نصب باز نشد، دکمهٔ زیر را بزنید.",
                    color = Muted,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                if (canInstall) {
                    GradientButton(
                        text = "نصب به‌روزرسانی",
                        icon = { Icon(Icons.Filled.CheckCircle, null, tint = Color.White) }
                    ) { onInstall() }
                } else {
                    GradientButton(
                        text = "اجازهٔ نصب به‌روزرسانی",
                        icon = { Icon(Icons.Filled.CheckCircle, null, tint = Color.White) }
                    ) { onPermission() }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "در صفحهٔ بعد گزینهٔ «مجاز کردن از این منبع» را روشن کنید.",
                        color = Muted,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            is UpdateState.Error -> {
                Text(
                    state.message,
                    color = Color(0xFFC62828),
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(22.dp))
                GradientButton(
                    text = "تلاش مجدد",
                    icon = { Icon(Icons.Filled.Refresh, null, tint = Color.White) }
                ) { onRetry() }
            }

            else -> Unit
        }

        Spacer(Modifier.height(28.dp))
        Text(
            "نسخهٔ فعلی: ${BuildConfig.VERSION_NAME}",
            color = Muted,
            fontSize = 13.sp
        )
    }
}

@Composable
private fun GradientButton(
    text: String,
    enabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(60.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(18.dp))
            .background(PrimaryGradient)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (icon != null) icon()
            Text(text, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        }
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
