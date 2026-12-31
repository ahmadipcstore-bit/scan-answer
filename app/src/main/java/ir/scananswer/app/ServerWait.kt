package ir.scananswer.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

data class BusyInfo(
    val message: String,
    val startedAt: Long = android.os.SystemClock.elapsedRealtime(),
    val showTimer: Boolean = true,
    val timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    val uploading: Boolean = false,
    val uploadTotalBytes: Long = 0L,
    val uploadSentBytes: Long = 0L
)

/** Human-readable exact byte size with Persian digits. */
fun formatByteSize(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> "${toPersianDigits(safe.toString())} بایت"
        safe < 1024L * 1024L -> {
            val kb = safe / 1024.0
            val text = if (kb >= 100.0) {
                String.format(Locale.US, "%.0f", kb)
            } else {
                String.format(Locale.US, "%.1f", kb)
            }
            toPersianDigits(text).replace('.', '٫') + " کیلوبایت"
        }
        else -> {
            val mb = safe / (1024.0 * 1024.0)
            val text = String.format(Locale.US, "%.2f", mb)
            toPersianDigits(text).replace('.', '٫') + " مگابایت"
        }
    }
}

data class TimeoutPrompt(
    val message: String = LOW_INTERNET_MESSAGE,
    val retry: () -> Unit
)

/**
 * Seconds elapsed since [startedAt]. The timer stays visible and keeps
 * counting even beyond [timeoutSeconds], because a local model has no
 * server-side time limit; the configured limit only drives the progress bar.
 */
@Composable
fun rememberElapsedSeconds(
    startedAt: Long,
    running: Boolean = true,
    timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS
): Int {
    val limit = sanitizeTimeoutSeconds(timeoutSeconds)
    var seconds by remember(startedAt, running, limit) { mutableStateOf(0) }
    LaunchedEffect(startedAt, running, limit) {
        if (!running) return@LaunchedEffect
        while (true) {
            val elapsed = ((android.os.SystemClock.elapsedRealtime() - startedAt) / 1000L)
                .toInt()
                .coerceAtLeast(0)
            seconds = elapsed
            delay(250)
        }
    }
    return seconds
}

/** Small inline timer + progress line used inside cards and dialogs. */
@Composable
fun ServerWaitTimerLine(
    startedAt: Long,
    modifier: Modifier = Modifier,
    textPrefix: String = "در حال ارسال به سرور…",
    timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS
) {
    val theme = LocalAppTheme.current
    val limit = sanitizeTimeoutSeconds(timeoutSeconds)
    val seconds = rememberElapsedSeconds(startedAt, timeoutSeconds = limit)
    Column(modifier = modifier) {
        LinearProgressIndicator(
            progress = { (seconds.toFloat() / limit).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(99.dp)),
            color = theme.primary,
            trackColor = theme.cardAlt
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (seconds > limit) "$textPrefix $seconds ثانیه"
            else "$textPrefix $seconds ثانیه از $limit ثانیه",
            color = theme.muted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Blocking overlay shown while a request is being sent to the backend. */
@Composable
fun ServerBusyOverlay(info: BusyInfo?) {
    if (info == null) return
    val theme = LocalAppTheme.current
    val limit = sanitizeTimeoutSeconds(info.timeoutSeconds)
    val seconds = rememberElapsedSeconds(info.startedAt, info.showTimer, limit)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(theme.overlayScrim)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { /* consume touches while busy */ },
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            shape = RoundedCornerShape(theme.cardCorner),
            colors = CardDefaults.cardColors(containerColor = theme.overlayCard),
            border = if (theme.cardBorderWidth > 0.dp) {
                androidx.compose.foundation.BorderStroke(theme.cardBorderWidth, theme.cardBorder)
            } else null,
            elevation = CardDefaults.cardElevation(defaultElevation = if (theme.isDark) 0.dp else 8.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CircularProgressIndicator(color = theme.primary)
                Text(
                    info.message,
                    color = theme.ink,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 24.sp
                )
                if (info.uploading) {
                    val total = info.uploadTotalBytes.coerceAtLeast(0L)
                    val sent = info.uploadSentBytes.coerceIn(0L, total)
                    val fraction = if (total > 0L) sent.toFloat() / total.toFloat() else 0f
                    val percent = (fraction * 100f).roundToInt().coerceIn(0, 100)
                    LinearProgressIndicator(
                        progress = { fraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = theme.primary,
                        trackColor = theme.cardAlt
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "حجم تصویر: ${formatByteSize(total)}",
                                color = theme.ink,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "درصد آپلود: ${toPersianDigits(percent.toString())}٪",
                                color = theme.primary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Text(
                            "آپلود شده: ${formatByteSize(sent)} از ${formatByteSize(total)}",
                            color = theme.muted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                } else if (info.showTimer) {
                    LinearProgressIndicator(
                        progress = { (seconds.toFloat() / limit).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = theme.primary,
                        trackColor = theme.cardAlt
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            if (seconds > limit) "زمان: $seconds ثانیه"
                            else "زمان: $seconds از $limit ثانیه",
                            color = theme.muted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (seconds > limit) "در حال انتظار برای پاسخ…"
                            else "حداکثر $limit ثانیه",
                            color = theme.muted,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

/** Warning shown when a server request exceeds the configured wait limit. */
@Composable
fun TimeoutWarningDialog(
    prompt: TimeoutPrompt,
    onDismiss: () -> Unit
) {
    val theme = LocalAppTheme.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = theme.overlayCard,
        icon = {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = theme.warning,
                modifier = Modifier.size(38.dp)
            )
        },
        title = {
            Text(
                if (prompt.message == LOW_INTERNET_MESSAGE) LOW_INTERNET_MESSAGE
                else "کیفیت اینترنت پایین است",
                fontWeight = FontWeight.ExtraBold,
                color = theme.ink,
                textAlign = TextAlign.Center
            )
        },
        text = if (prompt.message == LOW_INTERNET_MESSAGE) {
            null
        } else {
            {
                Text(
                    prompt.message,
                    color = theme.muted,
                    textAlign = TextAlign.Center,
                    lineHeight = 24.sp
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    prompt.retry()
                }
            ) {
                Text("تلاش دوباره", fontWeight = FontWeight.ExtraBold, color = theme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف", color = theme.muted)
            }
        }
    )
}
