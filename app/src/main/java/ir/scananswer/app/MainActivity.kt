package ir.scananswer.app

import android.app.Activity
import android.content.Context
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Lightbulb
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import java.io.File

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

private enum class Screen { Login, Home, Camera, Crop, Preview, Admin }

private val BouncySpring = spring<Float>(
    dampingRatio = 0.38f,
    stiffness = 240f
)
private val BouncySlideSpring = spring<IntOffset>(
    dampingRatio = 0.38f,
    stiffness = 240f
)

/**
 * Backend backed by the persistent [AppStore].
 * Admin (6160069306) has unlimited quota. The OCR text is sent to the enabled
 * AI models in order; there is no demo/mock answer anymore.
 */
private class BackendServer(private val store: AppStore) {

    suspend fun login(nationalCode: String): Session {
        if (nationalCode == ADMIN_NATIONAL_CODE) {
            return Session(
                nationalCode = nationalCode,
                quotaTotal = -1,
                quotaRemaining = -1,
                isAdmin = true
            )
        }
        val user = store.findUser(nationalCode)
            ?: throw IllegalArgumentException("این کد ملی در سیستم ثبت نشده است.")
        return Session(
            nationalCode = nationalCode,
            quotaTotal = user.quotaTotal,
            quotaRemaining = user.remaining
        )
    }

    suspend fun submitQuestion(nationalCode: String, ocrText: String): Pair<String, Int> {
        val isAdmin = nationalCode == ADMIN_NATIONAL_CODE
        if (!isAdmin) {
            val user = store.findUser(nationalCode)
                ?: throw IllegalArgumentException("کاربر پیدا نشد. دوباره وارد شوید.")
            if (user.remaining <= 0) {
                throw IllegalStateException("سهمیه شما تمام شده است.")
            }
        }

        val enabledModels = store.enabledAiModels()
        if (enabledModels.isEmpty()) {
            throw IllegalStateException(
                "هنوز هیچ مدل هوش مصنوعی فعالی تعیین نشده است. لطفاً از مدیر سیستم بخواهید مدل را فعال کند."
            )
        }
        var lastError: Exception? = null
        var result: String? = null
        // Try enabled models in admin-defined order; fall back on quota
        // exhaustion (e.g. HTTP 429/402) or any other error.
        for (model in enabledModels) {
            try {
                result = askAiModel(model, ocrText)
                break
            } catch (e: Exception) {
                lastError = e
            }
        }
        val answer: String = result ?: throw IllegalStateException(
            "هیچ‌کدام از مدل‌های هوش مصنوعی فعال پاسخ ندادند. " +
                "آخرین خطا: ${lastError?.message ?: "نامشخص"}"
        )

        val remaining = if (isAdmin) -1 else store.consumeQuestion(nationalCode)
        return answer to remaining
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
    val store = remember { AppStore(context) }
    val backend = remember { BackendServer(store) }
    var binaOcr by remember { mutableStateOf<BinaOcr?>(null) }

    var busyText by remember { mutableStateOf<String?>(null) }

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

    fun persistSession(value: Session?) {
        val editor = prefs.edit()
        if (value == null) {
            editor.remove("session_code")
        } else {
            editor.putString("session_code", value.nationalCode)
        }
        editor.apply()
    }

    suspend fun runLocalOcr(uri: Uri): BinaOcr.OcrResult {
        if (!BinaOcr.modelsReady(context)) {
            BinaOcr.ensureModels(context) { percent ->
                busyText = "در حال آماده‌سازی مدل OCR روی گوشی… ٪$percent"
            }
            busyText = null
        }
        val ocr = binaOcr ?: withContext(Dispatchers.IO) { BinaOcr(context) }
            .also { binaOcr = it }
        return ocr.read(uri)
    }

    val initialSession = remember {
        val savedCode = prefs.getString("session_code", null)
        if (savedCode.isNullOrBlank()) null else store.sessionFor(savedCode)
    }
    var screen by remember {
        mutableStateOf(if (initialSession == null) Screen.Login else Screen.Home)
    }
    var session by remember { mutableStateOf(initialSession) }
    var previewUri by remember { mutableStateOf<Uri?>(null) }
    var answer by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var capturedUri by remember { mutableStateOf<Uri?>(null) }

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
            screen == Screen.Admin
    ) {
        when (screen) {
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
                onLogin = { nationalCode ->
                    if (nationalCode.length != 10) {
                        errorText = "کد ملی باید ۱۰ رقم باشد."
                    } else {
                        scope.launch {
                            busyText = "در حال بررسی کد ملی و سهمیه…"
                            errorText = null
                            try {
                                val newSession = backend.login(nationalCode)
                                session = newSession
                                persistSession(newSession)
                                screen = Screen.Home
                            } catch (e: Exception) {
                                errorText = e.message ?: "خطایی رخ داد."
                            } finally {
                                busyText = null
                            }
                        }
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
                        onAdmin = { screen = Screen.Admin },
                        onLogout = {
                            session = null
                            persistSession(null)
                            previewUri = null
                            answer = null
                            errorText = null
                            screen = Screen.Login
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
                if (uri == null) {
                    screen = Screen.Camera
                } else {
                    CropScreen(
                        uri = uri,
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
                                    scope.launch {
                                        sending = true
                                        busyText = "در حال ارسال سند و دریافت پاسخ…"
                                        errorText = null
                                        try {
                                            val (serverAnswer, remaining) =
                                                backend.submitQuestion(current.nationalCode, ocrText)
                                            answer = serverAnswer
                                            val updated = current.copy(quotaRemaining = remaining)
                                            session = updated
                                            persistSession(updated)
                                        } catch (e: Exception) {
                                            errorText = e.message ?: "ارسال ناموفق بود."
                                        } finally {
                                            sending = false
                                            busyText = null
                                        }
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
                        store = store,
                        onBack = {
                            errorText = null
                            screen = Screen.Home
                        }
                    )
                }
            }
        }

        if (busyText != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(color = Teal)
                        Text(busyText ?: "", color = Ink, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginScreen(
    errorText: String?,
    onLogin: (String) -> Unit
) {
    var nationalCode by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(86.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xFFE0F5F5)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.DocumentScanner,
                contentDescription = null,
                tint = Teal,
                modifier = Modifier.size(46.dp)
            )
        }
        Spacer(Modifier.height(22.dp))
        Text("اسکن و پاسخ", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
        Spacer(Modifier.height(42.dp))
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
        GradientButton(text = "بررسی و ورود") { onLogin(nationalCode) }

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
    onAdmin: () -> Unit,
    onLogout: () -> Unit
) {
    val hasQuota = session.isAdmin || session.quotaRemaining > 0
    val progress = when {
        session.isAdmin -> 1f
        session.quotaTotal <= 0 -> 0f
        else -> session.quotaRemaining.toFloat() / session.quotaTotal.toFloat()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                if (session.isAdmin) "حساب ادمین" else "سهمیه شما",
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Ink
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
                                "کاربران، سهمیه و مدل هوش مصنوعی",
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
    onOcr: suspend (Uri) -> BinaOcr.OcrResult,
    onRescan: () -> Unit,
    onCancel: () -> Unit,
    onSend: (String) -> Unit,
    onNextQuestion: () -> Unit
) {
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
    var ocrText by remember(uri) { mutableStateOf<String?>(null) }
    var editableText by remember(uri) { mutableStateOf("") }
    var ocrDone by remember(uri) { mutableStateOf(false) }
    var ocrError by remember(uri) { mutableStateOf<String?>(null) }
    var entered by remember(uri) { mutableStateOf(false) }

    LaunchedEffect(uri) {
        entered = true
        try {
            val result = onOcr(uri)
            ocrText = result.text
            editableText = result.text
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
                            text = "ارسال سؤال",
                            enabled = !sending && ocrDone && editableText.isNotBlank(),
                            icon = { Icon(Icons.Filled.Send, null, tint = Color.White) }
                        ) {
                            onSend(editableText)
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
                            shape = RoundedCornerShape(28.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
                        ) {
                            Column(modifier = Modifier.padding(22.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xFFE0F5F5)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.Lightbulb,
                                            contentDescription = null,
                                            tint = Teal
                                        )
                                    }
                                    Spacer(Modifier.size(12.dp))
                                    Text(
                                        "پاسخ",
                                        fontSize = 26.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = Ink
                                    )
                                }
                                Spacer(Modifier.height(14.dp))
                                Text(
                                    answer.orEmpty(),
                                    fontSize = 20.sp,
                                    lineHeight = 34.sp,
                                    color = Ink
                                )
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

        // 2) Extracted text above the image preview.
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
                                onValueChange = { editableText = it },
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
