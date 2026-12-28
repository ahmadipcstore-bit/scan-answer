package ir.scananswer.app

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private val AdminTeal = Color(0xFF0AA6A6)
private val AdminInk = Color(0xFF102A43)
private val AdminMuted = Color(0xFF627D98)
private val AdminBg = Color(0xFFF4FAFA)
private val AdminRed = Color(0xFFC62828)

@Composable
fun AdminPanelScreen(
    token: String,
    onAuthExpired: () -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<AppUser>>(emptyList()) }
    var models by remember { mutableStateOf<List<AiModelConfig>>(emptyList()) }
    var systemPrompt by remember { mutableStateOf("") }
    var systemPromptDraft by remember { mutableStateOf("") }
    var loadedOnce by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadingStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var busyAction by remember { mutableStateOf(false) }
    var busyActionStartedAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    var screenError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var timeoutPrompt by remember { mutableStateOf<TimeoutPrompt?>(null) }

    var showAddUser by remember { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<AppUser?>(null) }
    var deletingUser by remember { mutableStateOf<AppUser?>(null) }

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

    LaunchedEffect(reloadKey) {
        loading = true
        loadingStartedAt = SystemClock.elapsedRealtime()
        try {
            val loadedUsers = BackendApi.adminListUsers(token)
            val loadedPrompt = BackendApi.adminGetSystemPrompt(token)
            val loadedModels = BackendApi.adminListModels(token)
            users = loadedUsers
            systemPrompt = loadedPrompt
            systemPromptDraft = loadedPrompt
            models = loadedModels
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

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(AdminBg)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp)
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

            if (users.isEmpty()) {
                Text("هنوز کاربری ثبت نشده است.", color = AdminMuted)
                Spacer(Modifier.height(8.dp))
            } else {
                for (user in users) {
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
                            }
                            Column(horizontalAlignment = Alignment.End) {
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

            Spacer(Modifier.height(26.dp))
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
            Spacer(Modifier.height(4.dp))
            Text(
                "کلید API فقط روی سرور نگهداری می‌شود و در برنامه ذخیره یا نمایش داده نمی‌شود.",
                color = AdminMuted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))

            if (models.isEmpty()) {
                Text(
                    "هنوز مدلی اضافه نشده است؛ برای پاسخ‌دهی باید حداقل یک مدل فعال باشد.",
                    color = AdminMuted,
                    fontSize = 14.sp
                )
                Spacer(Modifier.height(8.dp))
            } else {
                for ((index, model) in models.withIndex()) {
                    val isEnabled = model.enabled
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${index + 1}. ${model.label}",
                                    fontWeight = FontWeight.Bold,
                                    color = AdminInk,
                                    fontSize = 16.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    if (isEnabled) "فعال" else "غیرفعال",
                                    color = if (isEnabled) AdminTeal else AdminMuted,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                            }
                            Spacer(Modifier.height(4.dp))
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
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = {
                                        runAction {
                                            BackendApi.adminSetModelEnabled(token, model.id, !model.enabled)
                                        }
                                    },
                                    enabled = !busyAction
                                ) {
                                    Text(
                                        if (isEnabled) "غیرفعال کردن" else "فعال کردن",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        runAction {
                                            BackendApi.adminMoveModel(token, model.id, up = true)
                                        }
                                    },
                                    enabled = !busyAction && index > 0
                                ) {
                                    Text("بالا", fontSize = 12.sp)
                                }
                                TextButton(
                                    onClick = {
                                        runAction {
                                            BackendApi.adminMoveModel(token, model.id, up = false)
                                        }
                                    },
                                    enabled = !busyAction && index < models.lastIndex
                                ) {
                                    Text("پایین", fontSize = 12.sp)
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { editingModel = model },
                                    enabled = !busyAction
                                ) {
                                    Text("ویرایش", fontSize = 13.sp)
                                }
                                TextButton(
                                    onClick = { deletingModel = model },
                                    enabled = !busyAction
                                ) {
                                    Text("حذف", color = AdminRed, fontSize = 13.sp)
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
            }
        }

        Spacer(Modifier.height(30.dp))
        OutlinedButton(
            onClick = onBack,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text("بازگشت به صفحه سهمیه", color = AdminInk, fontWeight = FontWeight.Bold)
        }
            Spacer(Modifier.height(18.dp))
        }

        ServerBusyOverlay(
            info = if (busyAction) {
                BusyInfo("در حال ارسال درخواست به سرور…", busyActionStartedAt)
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
            onSave = { label, baseUrl, model, apiKeys ->
                perform {
                    BackendApi.adminBulkAddModels(token, label, baseUrl, model, apiKeys)
                }
            }
        )
    }
    if (showAddModel) {
        ModelEditDialog(
            initial = null,
            onDismiss = { showAddModel = false },
            onSave = { label, baseUrl, apiKey, model ->
                perform {
                    BackendApi.adminAddModel(token, label, baseUrl, apiKey, model)
                }
            }
        )
    }
    editingModel?.let { target ->
        ModelEditDialog(
            initial = target,
            onDismiss = { editingModel = null },
            onSave = { label, baseUrl, apiKey, model ->
                perform {
                    BackendApi.adminUpdateModel(
                        token,
                        id = target.id,
                        label = label,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model,
                        enabled = target.enabled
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
}

@Composable
private fun BulkModelDialog(
    onDismiss: () -> Unit,
    onSave: suspend (
        label: String,
        baseUrl: String,
        model: String,
        apiKeys: List<String>
    ) -> String?
) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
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
                                val result = onSave(label.trim(), url, model.trim(), keys)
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
        model: String
    ) -> String?
) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(initial?.model ?: "") }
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
                                    model.trim()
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
