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

private val WaitTeal = Color(0xFF0AA6A6)
private val WaitInk = Color(0xFF102A43)
private val WaitMuted = Color(0xFF627D98)
private val WaitWarn = Color(0xFFD97706)

data class BusyInfo(
    val message: String,
    val startedAt: Long = android.os.SystemClock.elapsedRealtime(),
    val showTimer: Boolean = true
)

data class TimeoutPrompt(
    val message: String = LOW_INTERNET_MESSAGE,
    val retry: () -> Unit
)

/** Seconds elapsed since [startedAt], capped at the 30-second server timeout. */
@Composable
fun rememberElapsedSeconds(startedAt: Long, running: Boolean = true): Int {
    var seconds by remember(startedAt, running) { mutableStateOf(0) }
    LaunchedEffect(startedAt, running) {
        if (!running) return@LaunchedEffect
        while (true) {
            val elapsed = ((android.os.SystemClock.elapsedRealtime() - startedAt) / 1000L)
                .toInt()
                .coerceIn(0, SERVER_TIMEOUT_SECONDS)
            seconds = elapsed
            if (elapsed >= SERVER_TIMEOUT_SECONDS) break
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
    textPrefix: String = "در حال ارسال به سرور…"
) {
    val seconds = rememberElapsedSeconds(startedAt)
    Column(modifier = modifier) {
        LinearProgressIndicator(
            progress = { (seconds.toFloat() / SERVER_TIMEOUT_SECONDS).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(99.dp)),
            color = WaitTeal,
            trackColor = Color(0xFFE3EEF2)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "$textPrefix $seconds ثانیه از $SERVER_TIMEOUT_SECONDS ثانیه",
            color = WaitMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/** Blocking overlay shown while a request is being sent to the backend. */
@Composable
fun ServerBusyOverlay(info: BusyInfo?) {
    if (info == null) return
    val seconds = rememberElapsedSeconds(info.startedAt, info.showTimer)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White.copy(alpha = 0.78f))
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
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 26.dp, vertical = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                CircularProgressIndicator(color = WaitTeal)
                Text(
                    info.message,
                    color = WaitInk,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 24.sp
                )
                if (info.showTimer) {
                    LinearProgressIndicator(
                        progress = { (seconds.toFloat() / SERVER_TIMEOUT_SECONDS).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(99.dp)),
                        color = WaitTeal,
                        trackColor = Color(0xFFE3EEF2)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "زمان: $seconds از $SERVER_TIMEOUT_SECONDS ثانیه",
                            color = WaitMuted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "حداکثر $SERVER_TIMEOUT_SECONDS ثانیه",
                            color = WaitMuted,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

/** Warning shown when a server request exceeds the 30-second limit. */
@Composable
fun TimeoutWarningDialog(
    prompt: TimeoutPrompt,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = WaitWarn,
                modifier = Modifier.size(38.dp)
            )
        },
        title = {
            Text(
                "کیفیت اینترنت پایین است",
                fontWeight = FontWeight.ExtraBold,
                color = WaitInk,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Text(
                prompt.message,
                color = WaitMuted,
                textAlign = TextAlign.Center,
                lineHeight = 24.sp
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    prompt.retry()
                }
            ) {
                Text("تلاش دوباره", fontWeight = FontWeight.ExtraBold, color = WaitTeal)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف", color = WaitMuted)
            }
        }
    )
}
