package ir.scananswer.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val AdminTeal = Color(0xFF0AA6A6)
private val AdminInk = Color(0xFF102A43)
private val AdminMuted = Color(0xFF627D98)
private val AdminBg = Color(0xFFF4FAFA)
private val AdminRed = Color(0xFFC62828)

@Composable
fun AdminPanelScreen(
    store: AppStore,
    onBack: () -> Unit
) {
    var users by remember { mutableStateOf(store.usersSnapshot()) }
    var models by remember { mutableStateOf(store.aiModelsSnapshot()) }

    var showAddUser by remember { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<AppUser?>(null) }
    var deletingUser by remember { mutableStateOf<AppUser?>(null) }

    var showAddModel by remember { mutableStateOf(false) }
    var editingModel by remember { mutableStateOf<AiModelConfig?>(null) }
    var deletingModel by remember { mutableStateOf<AiModelConfig?>(null) }

    fun refresh() {
        users = store.usersSnapshot()
        models = store.aiModelsSnapshot()
    }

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
            Column {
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
                Text("حساب ادمین", fontWeight = FontWeight.ExtraBold, color = AdminInk, fontSize = 16.sp)
                Spacer(Modifier.height(4.dp))
                Text("کد ملی: $ADMIN_NATIONAL_CODE", color = AdminMuted)
                Text("سهمیه: بی‌نهایت", color = AdminTeal, fontWeight = FontWeight.Bold)
            }
        }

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
            TextButton(onClick = { showAddUser = true }) {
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
                            TextButton(onClick = { editingUser = user }) {
                                Text("ویرایش", fontSize = 13.sp)
                            }
                            TextButton(onClick = { deletingUser = user }) {
                                Text("حذف", color = AdminRed, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(26.dp))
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
            TextButton(onClick = { showAddModel = true }) {
                Text("+ افزودن", fontWeight = FontWeight.Bold)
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
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = {
                                store.setAiModelEnabled(model.id, !model.enabled)
                                refresh()
                            }) {
                                Text(
                                    if (isEnabled) "غیرفعال کردن" else "فعال کردن",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            TextButton(
                                onClick = {
                                    store.moveAiModel(model.id, up = true)
                                    refresh()
                                },
                                enabled = index > 0
                            ) {
                                Text("بالا", fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = {
                                    store.moveAiModel(model.id, up = false)
                                    refresh()
                                },
                                enabled = index < models.lastIndex
                            ) {
                                Text("پایین", fontSize = 12.sp)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = { editingModel = model }) {
                                Text("ویرایش", fontSize = 13.sp)
                            }
                            TextButton(onClick = { deletingModel = model }) {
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

    if (showAddUser) {
        UserEditDialog(
            initial = null,
            onDismiss = { showAddUser = false },
            onSave = { code, name, total, remaining ->
                val error = store.addUser(code, name, total, remaining)
                if (error == null) refresh()
                error
            }
        )
    }
    editingUser?.let { target ->
        UserEditDialog(
            initial = target,
            onDismiss = { editingUser = null },
            onSave = { code, name, total, remaining ->
                val error = store.updateUser(target.code, code, name, total, remaining)
                if (error == null) refresh()
                error
            }
        )
    }
    deletingUser?.let { target ->
        ConfirmDeleteDialog(
            title = "حذف کاربر",
            message = "کاربر ${if (target.name.isBlank()) target.code else target.name} (${target.code}) حذف شود؟",
            onDismiss = { deletingUser = null },
            onConfirm = {
                store.deleteUser(target.code)
                deletingUser = null
                refresh()
            }
        )
    }
    if (showAddModel) {
        ModelEditDialog(
            initial = null,
            onDismiss = { showAddModel = false },
            onSave = { label, baseUrl, apiKey, model, prompt ->
                val error = store.addAiModel(
                    AiModelConfig(
                        id = "",
                        label = label,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model,
                        systemPrompt = prompt,
                        enabled = true
                    )
                )
                if (error == null) refresh()
                error
            }
        )
    }
    editingModel?.let { target ->
        ModelEditDialog(
            initial = target,
            onDismiss = { editingModel = null },
            onSave = { label, baseUrl, apiKey, model, prompt ->
                val error = store.updateAiModel(
                    target.id,
                    AiModelConfig(
                        id = target.id,
                        label = label,
                        baseUrl = baseUrl,
                        apiKey = apiKey,
                        model = model,
                        systemPrompt = prompt,
                        enabled = target.enabled
                    )
                )
                if (error == null) refresh()
                error
            }
        )
    }
    deletingModel?.let { target ->
        ConfirmDeleteDialog(
            title = "حذف مدل",
            message = "مدل «${target.label}» حذف شود؟",
            onDismiss = { deletingModel = null },
            onConfirm = {
                store.deleteAiModel(target.id)
                deletingModel = null
                refresh()
            }
        )
    }
}

@Composable
private fun UserEditDialog(
    initial: AppUser?,
    onDismiss: () -> Unit,
    onSave: (code: String, name: String, total: Int, remaining: Int) -> String?
) {
    var code by remember { mutableStateOf(initial?.code ?: "") }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var totalText by remember { mutableStateOf((initial?.quotaTotal ?: 10).toString()) }
    var remainingText by remember { mutableStateOf((initial?.remaining ?: 10).toString()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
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
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val total = totalText.toIntOrNull()
                val remaining = remainingText.toIntOrNull()
                when {
                    code.length != 10 -> error = "کد ملی باید ۱۰ رقم باشد."
                    total == null || total < 0 -> error = "سهمیه کل نامعتبر است."
                    remaining == null || remaining < 0 -> error = "سهمیه باقی‌مانده نامعتبر است."
                    remaining > total -> error = "سهمیه باقی‌مانده بیشتر از سهمیه کل است."
                    else -> {
                        val result = onSave(code, name, total, remaining)
                        if (result != null) error = result else onDismiss()
                    }
                }
            }) {
                Text("ذخیره", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
private fun ModelEditDialog(
    initial: AiModelConfig?,
    onDismiss: () -> Unit,
    onSave: (label: String, baseUrl: String, apiKey: String, model: String, prompt: String) -> String?
) {
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var baseUrl by remember { mutableStateOf(initial?.baseUrl ?: "") }
    var apiKey by remember { mutableStateOf(initial?.apiKey ?: "") }
    var model by remember { mutableStateOf(initial?.model ?: "") }
    var prompt by remember { mutableStateOf(initial?.systemPrompt ?: "") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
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
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; error = null },
                    label = { Text("آدرس Base URL (مثلاً https://api.openai.com/v1)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; error = null },
                    label = { Text("کلید API") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; error = null },
                    label = { Text("شناسه مدل (مثلاً gpt-4o-mini)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it; error = null },
                    label = { Text("پرامپت سیستم (اختیاری)") },
                    minLines = 2,
                    maxLines = 4,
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
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val url = baseUrl.trim()
                when {
                    label.isBlank() -> error = "نام نمایشی را وارد کنید."
                    url.isBlank() || (!url.startsWith("http://") && !url.startsWith("https://")) ->
                        error = "آدرس API باید با http:// یا https:// شروع شود."
                    model.isBlank() -> error = "شناسه مدل را وارد کنید."
                    else -> {
                        val result = onSave(label.trim(), url, apiKey.trim(), model.trim(), prompt.trim())
                        if (result != null) error = result else onDismiss()
                    }
                }
            }) {
                Text("ذخیره", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}

@Composable
private fun ConfirmDeleteDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.ExtraBold, color = AdminInk) },
        text = { Text(message, color = AdminInk) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("حذف", color = AdminRed, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف") }
        }
    )
}
