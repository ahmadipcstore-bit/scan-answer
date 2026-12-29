package ir.scananswer.app

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max

enum class AppDesign { Classic, Midnight, Minimal, Royal }

data class AppThemeSpec(
    val id: String,
    val style: AppDesign,
    val displayName: String,
    val description: String,
    val backgroundTop: Color,
    val backgroundMid: Color,
    val backgroundBottom: Color,
    val card: Color,
    val cardAlt: Color,
    val cardBorder: Color,
    val cardBorderWidth: Dp,
    val cardCorner: Dp,
    val cardElevation: Dp,
    val ink: Color,
    val muted: Color,
    val primary: Color,
    val secondary: Color,
    val accent: Color,
    val onPrimary: Color,
    val buttonGradient: List<Color>,
    val buttonCorner: Dp,
    val buttonHeight: Dp,
    val buttonTextColor: Color,
    val fieldBackground: Color,
    val fieldBorder: Color,
    val fieldCorner: Dp,
    val answerCard: Color,
    val answerHeaderTop: Color,
    val answerHeaderBottom: Color,
    val answerInk: Color,
    val answerBorder: Color,
    val danger: Color,
    val warning: Color,
    val success: Color,
    val cropBackground: Color,
    val cropText: Color,
    val cropMuted: Color,
    val overlayCard: Color,
    val overlayScrim: Color,
    val logoSize: Dp,
    val isDark: Boolean
)

val ClassicTheme = AppThemeSpec(
    id = "classic",
    style = AppDesign.Classic,
    displayName = "کلاسیک",
    description = "فیروزه‌ای و تمیز؛ همان ظاهر آشنای پاسخ‌یار",
    backgroundTop = Color(0xFFF4FAFA),
    backgroundMid = Color(0xFFEAF5F7),
    backgroundBottom = Color(0xFFFFFFFF),
    card = Color.White,
    cardAlt = Color(0xFFEAF6F6),
    cardBorder = Color.Transparent,
    cardBorderWidth = 0.dp,
    cardCorner = 28.dp,
    cardElevation = 5.dp,
    ink = Color(0xFF102A43),
    muted = Color(0xFF627D98),
    primary = Color(0xFF0AA6A6),
    secondary = Color(0xFF1287C9),
    accent = Color(0xFFF2B705),
    onPrimary = Color.White,
    buttonGradient = listOf(Color(0xFF0AA6A6), Color(0xFF0E9BB8), Color(0xFF1287C9)),
    buttonCorner = 18.dp,
    buttonHeight = 60.dp,
    buttonTextColor = Color.White,
    fieldBackground = Color(0xFFF7FBFB),
    fieldBorder = Color(0xFFC9DDE3),
    fieldCorner = 16.dp,
    answerCard = Color(0xFFF1FBF4),
    answerHeaderTop = Color(0xFF16A34A),
    answerHeaderBottom = Color(0xFF0D9488),
    answerInk = Color(0xFF0B3B24),
    answerBorder = Color(0xFF22C55E),
    danger = Color(0xFFC62828),
    warning = Color(0xFFD97706),
    success = Color(0xFF16A34A),
    cropBackground = Color(0xFF0B1C2C),
    cropText = Color.White,
    cropMuted = Color(0xFFB0C4DE),
    overlayCard = Color.White,
    overlayScrim = Color.White.copy(alpha = 0.78f),
    logoSize = 132.dp,
    isDark = false
)

val MidnightTheme = AppThemeSpec(
    id = "midnight",
    style = AppDesign.Midnight,
    displayName = "شب نئون",
    description = "تیره، شیشه‌ای و مدرن با درخشش نئونی",
    backgroundTop = Color(0xFF060A18),
    backgroundMid = Color(0xFF0C1530),
    backgroundBottom = Color(0xFF141B3C),
    card = Color(0xFF121C36),
    cardAlt = Color(0xFF182445),
    cardBorder = Color(0xFF2C4478),
    cardBorderWidth = 1.dp,
    cardCorner = 20.dp,
    cardElevation = 0.dp,
    ink = Color(0xFFEAF2FF),
    muted = Color(0xFF93A6CC),
    primary = Color(0xFF22D3EE),
    secondary = Color(0xFF8B5CF6),
    accent = Color(0xFFF472B6),
    onPrimary = Color(0xFF03131A),
    buttonGradient = listOf(Color(0xFF22D3EE), Color(0xFF818CF8), Color(0xFFA855F7)),
    buttonCorner = 14.dp,
    buttonHeight = 58.dp,
    buttonTextColor = Color(0xFF061226),
    fieldBackground = Color(0xFF0D1730),
    fieldBorder = Color(0xFF30487A),
    fieldCorner = 12.dp,
    answerCard = Color(0xFF0C2B26),
    answerHeaderTop = Color(0xFF10B981),
    answerHeaderBottom = Color(0xFF059669),
    answerInk = Color(0xFFE9FFF5),
    answerBorder = Color(0xFF34D399),
    danger = Color(0xFFF87171),
    warning = Color(0xFFFBBF24),
    success = Color(0xFF34D399),
    cropBackground = Color(0xFF050916),
    cropText = Color(0xFFEAF2FF),
    cropMuted = Color(0xFF9FB3D9),
    overlayCard = Color(0xFF121C36),
    overlayScrim = Color(0xFF040816).copy(alpha = 0.80f),
    logoSize = 112.dp,
    isDark = true
)

val MinimalTheme = AppThemeSpec(
    id = "minimal",
    style = AppDesign.Minimal,
    displayName = "مینیمال",
    description = "روشن، ساده و مینیمال با تایپوگرافی درشت",
    backgroundTop = Color(0xFFFAF8F3),
    backgroundMid = Color(0xFFF4F1EA),
    backgroundBottom = Color(0xFFFBFAF6),
    card = Color(0xFFFFFFFF),
    cardAlt = Color(0xFFF4F1EA),
    cardBorder = Color(0xFFDDD8CC),
    cardBorderWidth = 1.dp,
    cardCorner = 10.dp,
    cardElevation = 0.dp,
    ink = Color(0xFF1B1B1B),
    muted = Color(0xFF6D6A63),
    primary = Color(0xFF1F2937),
    secondary = Color(0xFF4B5563),
    accent = Color(0xFFB45309),
    onPrimary = Color.White,
    buttonGradient = listOf(Color(0xFF1F2937), Color(0xFF172030), Color(0xFF111827)),
    buttonCorner = 8.dp,
    buttonHeight = 56.dp,
    buttonTextColor = Color.White,
    fieldBackground = Color.White,
    fieldBorder = Color(0xFFC9C4B8),
    fieldCorner = 6.dp,
    answerCard = Color(0xFFF0FDF4),
    answerHeaderTop = Color(0xFF15803D),
    answerHeaderBottom = Color(0xFF166534),
    answerInk = Color(0xFF052E16),
    answerBorder = Color(0xFF4ADE80),
    danger = Color(0xFFB91C1C),
    warning = Color(0xFFB45309),
    success = Color(0xFF15803D),
    cropBackground = Color(0xFF141414),
    cropText = Color(0xFFFAF8F3),
    cropMuted = Color(0xFFB8B4AA),
    overlayCard = Color.White,
    overlayScrim = Color(0xFFFAF8F3).copy(alpha = 0.86f),
    logoSize = 96.dp,
    isDark = false
)

val RoyalTheme = AppThemeSpec(
    id = "royal",
    style = AppDesign.Royal,
    displayName = "سلطنتی",
    description = "زمرد و طلا با نقش‌های ایرانی و قاب‌بندی فاخر",
    backgroundTop = Color(0xFF06251D),
    backgroundMid = Color(0xFF0A382B),
    backgroundBottom = Color(0xFF062019),
    card = Color(0xFF0E4535),
    cardAlt = Color(0xFF125340),
    cardBorder = Color(0xFFC9A227),
    cardBorderWidth = 1.5.dp,
    cardCorner = 22.dp,
    cardElevation = 3.dp,
    ink = Color(0xFFFFF7E3),
    muted = Color(0xFFC4D5B9),
    primary = Color(0xFFD4AF37),
    secondary = Color(0xFF0F6B4F),
    accent = Color(0xFFF5D77A),
    onPrimary = Color(0xFF1B1405),
    buttonGradient = listOf(Color(0xFFF5D77A), Color(0xFFD4AF37), Color(0xFFB08A24)),
    buttonCorner = 14.dp,
    buttonHeight = 60.dp,
    buttonTextColor = Color(0xFF1B1405),
    fieldBackground = Color(0xFF0A2F24),
    fieldBorder = Color(0xFF7C6A2E),
    fieldCorner = 14.dp,
    answerCard = Color(0xFFEAF8EE),
    answerHeaderTop = Color(0xFF1A8F62),
    answerHeaderBottom = Color(0xFF0F6B47),
    answerInk = Color(0xFF0A2A1D),
    answerBorder = Color(0xFFC9A227),
    danger = Color(0xFFFF8A80),
    warning = Color(0xFFF5D77A),
    success = Color(0xFF4ADE80),
    cropBackground = Color(0xFF041914),
    cropText = Color(0xFFFFF7E3),
    cropMuted = Color(0xFFC4D5B9),
    overlayCard = Color(0xFF0E4535),
    overlayScrim = Color(0xFF041914).copy(alpha = 0.82f),
    logoSize = 128.dp,
    isDark = true
)

val AllThemes = listOf(ClassicTheme, MidnightTheme, MinimalTheme, RoyalTheme)

fun themeForId(id: String?): AppThemeSpec = when (id?.trim()?.lowercase()) {
    "midnight" -> MidnightTheme
    "minimal" -> MinimalTheme
    "royal" -> RoyalTheme
    else -> ClassicTheme
}

val LocalAppTheme = staticCompositionLocalOf { ClassicTheme }

fun appColorScheme(t: AppThemeSpec): ColorScheme {
    return if (t.isDark) {
        darkColorScheme(
            primary = t.primary,
            onPrimary = t.onPrimary,
            secondary = t.secondary,
            background = t.backgroundMid,
            surface = t.card,
            onSurface = t.ink,
            surfaceVariant = t.cardAlt,
            onSurfaceVariant = t.muted,
            outline = t.cardBorder,
            error = t.danger
        )
    } else {
        lightColorScheme(
            primary = t.primary,
            onPrimary = t.onPrimary,
            secondary = t.secondary,
            background = t.backgroundMid,
            surface = t.card,
            onSurface = t.ink,
            surfaceVariant = t.cardAlt,
            onSurfaceVariant = t.muted,
            outline = t.fieldBorder,
            error = t.danger
        )
    }
}

fun toPersianDigits(value: String): String {
    val sb = StringBuilder(value.length)
    for (ch in value) {
        sb.append(
            when (ch) {
                '0' -> '۰'; '1' -> '۱'; '2' -> '۲'; '3' -> '۳'; '4' -> '۴'
                '5' -> '۵'; '6' -> '۶'; '7' -> '۷'; '8' -> '۸'; '9' -> '۹'
                else -> ch
            }
        )
    }
    return sb.toString()
}

@Composable
fun ThemedBackground(
    theme: AppThemeSpec,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(theme.backgroundTop, theme.backgroundMid, theme.backgroundBottom)
                )
            )
    ) {
        ThemeBackdrop(theme)
        content()
    }
}

@Composable
private fun ThemeBackdrop(theme: AppThemeSpec) {
    when (theme.style) {
        AppDesign.Midnight -> Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.primary.copy(alpha = 0.30f), Color.Transparent),
                    center = Offset(w * 0.85f, h * 0.10f),
                    radius = max(w, h) * 0.55f
                ),
                center = Offset(w * 0.85f, h * 0.10f),
                radius = max(w, h) * 0.55f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.secondary.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(w * 0.10f, h * 0.55f),
                    radius = max(w, h) * 0.50f
                ),
                center = Offset(w * 0.10f, h * 0.55f),
                radius = max(w, h) * 0.50f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.accent.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(w * 0.80f, h * 0.92f),
                    radius = max(w, h) * 0.40f
                ),
                center = Offset(w * 0.80f, h * 0.92f),
                radius = max(w, h) * 0.40f
            )
            val step = 44.dp.toPx()
            val lineColor = Color.White.copy(alpha = 0.035f)
            var x = 0f
            while (x <= w) {
                drawLine(lineColor, Offset(x, 0f), Offset(x, h), strokeWidth = 1f)
                x += step
            }
            var y = 0f
            while (y <= h) {
                drawLine(lineColor, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                y += step
            }
        }

        AppDesign.Royal -> Canvas(modifier = Modifier.fillMaxSize()) {
            drawRoyalPattern(theme)
        }

        AppDesign.Classic -> Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.primary.copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(w * 0.90f, h * 0.05f),
                    radius = max(w, h) * 0.42f
                ),
                center = Offset(w * 0.90f, h * 0.05f),
                radius = max(w, h) * 0.42f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(theme.secondary.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(w * 0.05f, h * 0.85f),
                    radius = max(w, h) * 0.45f
                ),
                center = Offset(w * 0.05f, h * 0.85f),
                radius = max(w, h) * 0.45f
            )
        }

        AppDesign.Minimal -> Unit
    }
}

private fun Dp.lerpDp(other: Dp, fraction: Float): Dp = this + (other - this) * fraction

/** Smoothly interpolates every colour/shape value between two themes. */
private fun lerpTheme(a: AppThemeSpec, b: AppThemeSpec, f: Float): AppThemeSpec {
    val t = f.coerceIn(0f, 1f)
    return AppThemeSpec(
        id = b.id,
        style = if (t >= 0.5f) b.style else a.style,
        displayName = b.displayName,
        description = b.description,
        backgroundTop = lerp(a.backgroundTop, b.backgroundTop, t),
        backgroundMid = lerp(a.backgroundMid, b.backgroundMid, t),
        backgroundBottom = lerp(a.backgroundBottom, b.backgroundBottom, t),
        card = lerp(a.card, b.card, t),
        cardAlt = lerp(a.cardAlt, b.cardAlt, t),
        cardBorder = lerp(a.cardBorder, b.cardBorder, t),
        cardBorderWidth = a.cardBorderWidth.lerpDp(b.cardBorderWidth, t),
        cardCorner = a.cardCorner.lerpDp(b.cardCorner, t),
        cardElevation = a.cardElevation.lerpDp(b.cardElevation, t),
        ink = lerp(a.ink, b.ink, t),
        muted = lerp(a.muted, b.muted, t),
        primary = lerp(a.primary, b.primary, t),
        secondary = lerp(a.secondary, b.secondary, t),
        accent = lerp(a.accent, b.accent, t),
        onPrimary = lerp(a.onPrimary, b.onPrimary, t),
        buttonGradient = List(3) { i ->
            lerp(a.buttonGradient.getOrElse(i) { a.buttonGradient.last() }, b.buttonGradient.getOrElse(i) { b.buttonGradient.last() }, t)
        },
        buttonCorner = a.buttonCorner.lerpDp(b.buttonCorner, t),
        buttonHeight = a.buttonHeight.lerpDp(b.buttonHeight, t),
        buttonTextColor = lerp(a.buttonTextColor, b.buttonTextColor, t),
        fieldBackground = lerp(a.fieldBackground, b.fieldBackground, t),
        fieldBorder = lerp(a.fieldBorder, b.fieldBorder, t),
        fieldCorner = a.fieldCorner.lerpDp(b.fieldCorner, t),
        answerCard = lerp(a.answerCard, b.answerCard, t),
        answerHeaderTop = lerp(a.answerHeaderTop, b.answerHeaderTop, t),
        answerHeaderBottom = lerp(a.answerHeaderBottom, b.answerHeaderBottom, t),
        answerInk = lerp(a.answerInk, b.answerInk, t),
        answerBorder = lerp(a.answerBorder, b.answerBorder, t),
        danger = lerp(a.danger, b.danger, t),
        warning = lerp(a.warning, b.warning, t),
        success = lerp(a.success, b.success, t),
        cropBackground = lerp(a.cropBackground, b.cropBackground, t),
        cropText = lerp(a.cropText, b.cropText, t),
        cropMuted = lerp(a.cropMuted, b.cropMuted, t),
        overlayCard = lerp(a.overlayCard, b.overlayCard, t),
        overlayScrim = lerp(a.overlayScrim, b.overlayScrim, t),
        logoSize = a.logoSize.lerpDp(b.logoSize, t),
        isDark = b.isDark
    )
}

@Composable
fun animatedThemeFor(target: AppThemeSpec): AppThemeSpec {
    var previous by remember { mutableStateOf(target) }
    var current by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target.id) {
        if (current.id != target.id) {
            previous = current
            current = target
            progress.snapTo(0f)
            progress.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
        }
    }
    val f = progress.value
    return if (f >= 1f) current else lerpTheme(previous, current, f)
}

/**
 * Root theme wrapper: animates all colours between themes, cross-fades the
 * decorative backdrops and applies a subtle springy scale pulse when the
 * admin switches the active theme. UI state inside [content] is preserved.
 */
@Composable
fun ThemedAppRoot(themeId: String, content: @Composable () -> Unit) {
    val target = themeForId(themeId)
    val animated = animatedThemeFor(target)
    val pulse = remember { Animatable(1f) }
    var lastStyle by remember { mutableStateOf(target.style) }
    LaunchedEffect(target.style) {
        if (lastStyle != target.style) {
            pulse.snapTo(0.93f)
            pulse.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 180f))
        }
        lastStyle = target.style
    }
    MaterialTheme(colorScheme = appColorScheme(animated)) {
        CompositionLocalProvider(LocalAppTheme provides animated) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(animated.backgroundTop, animated.backgroundMid, animated.backgroundBottom)
                        )
                    )
            ) {
                Crossfade(
                    targetState = animated.style,
                    animationSpec = tween(520),
                    label = "theme_backdrop"
                ) { style ->
                    ThemeBackdropForStyle(style, animated)
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = pulse.value
                            scaleY = pulse.value
                            alpha = (0.82f + 0.18f * ((pulse.value - 0.93f) / 0.07f).coerceIn(0f, 1f))
                        }
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun ThemeBackdropForStyle(style: AppDesign, theme: AppThemeSpec) {
    ThemeBackdrop(theme.copy(style = style))
}

private fun DrawScope.drawRoyalPattern(theme: AppThemeSpec) {
    val w = size.width
    val h = size.height
    val gold = theme.primary
    val step = 52.dp.toPx()
    val lineColor = gold.copy(alpha = 0.07f)
    // Diamond lattice reminiscent of Persian tiles.
    var x = -h
    while (x < w + h) {
        drawLine(lineColor, Offset(x, 0f), Offset(x + h, h), strokeWidth = 1.2f)
        drawLine(lineColor, Offset(x + h, 0f), Offset(x, h), strokeWidth = 1.2f)
        x += step
    }
    // Center medallion glow behind the header.
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(gold.copy(alpha = 0.12f), Color.Transparent),
            center = Offset(w * 0.5f, h * 0.16f),
            radius = max(w, h) * 0.36f
        ),
        center = Offset(w * 0.5f, h * 0.16f),
        radius = max(w, h) * 0.36f
    )
    // Thin gold frame lines at the very top and bottom.
    drawLine(gold.copy(alpha = 0.45f), Offset(0f, 6.dp.toPx()), Offset(w, 6.dp.toPx()), strokeWidth = 1.5f)
    drawLine(gold.copy(alpha = 0.25f), Offset(0f, 11.dp.toPx()), Offset(w, 11.dp.toPx()), strokeWidth = 1f)
    drawLine(gold.copy(alpha = 0.25f), Offset(0f, h - 11.dp.toPx()), Offset(w, h - 11.dp.toPx()), strokeWidth = 1f)
    drawLine(gold.copy(alpha = 0.45f), Offset(0f, h - 6.dp.toPx()), Offset(w, h - 6.dp.toPx()), strokeWidth = 1.5f)
}

@Composable
fun ThemedCard(
    theme: AppThemeSpec,
    modifier: Modifier = Modifier,
    containerColor: Color = theme.card,
    borderColor: Color = theme.cardBorder,
    corner: Dp = theme.cardCorner,
    elevation: Dp = theme.cardElevation,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(corner)
    Card(
        modifier = modifier,
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = theme.ink
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = elevation),
        border = if (theme.cardBorderWidth > 0.dp && borderColor.alpha > 0f) {
            BorderStroke(theme.cardBorderWidth, borderColor)
        } else null
    ) {
        content()
    }
}

@Composable
fun ThemedPrimaryButton(
    theme: AppThemeSpec,
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = theme.buttonHeight,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(theme.buttonCorner)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .alpha(if (enabled) 1f else 0.45f)
            .then(
                if (theme.style == AppDesign.Midnight) {
                    Modifier.shadow(16.dp, shape, clip = false)
                } else Modifier
            )
            .clip(shape)
            .background(Brush.horizontalGradient(theme.buttonGradient))
            .then(
                if (theme.style == AppDesign.Royal) {
                    Modifier.border(1.dp, Color(0x66FFFFFF), shape)
                } else Modifier
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (icon != null) icon()
            Text(
                text,
                color = theme.buttonTextColor,
                fontSize = if (theme.style == AppDesign.Minimal) 17.sp else 19.sp,
                fontWeight = if (theme.style == AppDesign.Minimal) FontWeight.SemiBold else FontWeight.Bold
            )
        }
    }
}

@Composable
fun ThemedOutlinedButton(
    theme: AppThemeSpec,
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(theme.buttonCorner)
    val borderColor = when (theme.style) {
        AppDesign.Midnight -> theme.primary.copy(alpha = 0.65f)
        AppDesign.Minimal -> theme.ink.copy(alpha = 0.35f)
        AppDesign.Royal -> theme.primary.copy(alpha = 0.85f)
        AppDesign.Classic -> Color(0xFF9BB7C4)
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = shape,
        border = BorderStroke(1.2.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (theme.style == AppDesign.Classic) theme.card else Color.Transparent,
            contentColor = if (theme.style == AppDesign.Royal) theme.accent else theme.ink
        )
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.size(8.dp))
        }
        Text(
            text,
            fontWeight = FontWeight.Bold,
            color = if (theme.style == AppDesign.Royal) theme.accent else theme.ink
        )
    }
}

@Composable
fun ThemedTextField(
    theme: AppThemeSpec,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    placeholder: (@Composable () -> Unit)? = null,
    label: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    textStyle: TextStyle? = null
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        maxLines = maxLines,
        placeholder = placeholder,
        label = label,
        leadingIcon = leadingIcon,
        visualTransformation = visualTransformation,
        keyboardOptions = keyboardOptions,
        textStyle = textStyle ?: TextStyle(color = theme.ink, fontSize = 16.sp),
        shape = RoundedCornerShape(theme.fieldCorner),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = theme.ink,
            unfocusedTextColor = theme.ink,
            disabledTextColor = theme.muted,
            focusedContainerColor = theme.fieldBackground,
            unfocusedContainerColor = theme.fieldBackground,
            disabledContainerColor = theme.fieldBackground,
            cursorColor = theme.primary,
            focusedBorderColor = theme.primary,
            unfocusedBorderColor = theme.fieldBorder,
            disabledBorderColor = theme.fieldBorder,
            focusedLabelColor = theme.primary,
            unfocusedLabelColor = theme.muted,
            disabledLabelColor = theme.muted,
            focusedPlaceholderColor = theme.muted,
            unfocusedPlaceholderColor = theme.muted,
            disabledPlaceholderColor = theme.muted,
            focusedLeadingIconColor = theme.primary,
            unfocusedLeadingIconColor = theme.muted
        )
    )
}

@Composable
fun ThemedBadge(
    theme: AppThemeSpec,
    text: String,
    modifier: Modifier = Modifier,
    filled: Boolean = false
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(if (theme.style == AppDesign.Minimal) 6.dp else 99.dp))
            .background(
                if (filled) theme.primary else when (theme.style) {
                    AppDesign.Midnight -> theme.cardAlt
                    AppDesign.Minimal -> Color.Transparent
                    AppDesign.Royal -> theme.cardAlt
                    AppDesign.Classic -> theme.cardAlt
                }
            )
            .then(
                if (theme.style == AppDesign.Minimal && !filled) {
                    Modifier.border(1.dp, theme.cardBorder, RoundedCornerShape(6.dp))
                } else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            text,
            color = if (filled) theme.onPrimary else when (theme.style) {
                AppDesign.Royal -> theme.accent
                AppDesign.Minimal -> theme.ink
                else -> theme.ink
            },
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp
        )
    }
}

/** Small visual thumbnail used in the admin theme picker. */
@Composable
fun ThemePreviewCard(theme: AppThemeSpec, selected: Boolean, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(theme.backgroundTop, theme.backgroundMid, theme.backgroundBottom)))
            .then(
                if (selected) Modifier.border(2.5.dp, theme.primary, shape)
                else Modifier.border(1.dp, theme.cardBorder.copy(alpha = 0.7f), shape)
            )
            .padding(10.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(if (theme.style == AppDesign.Minimal) 16.dp else 20.dp)
                        .clip(if (theme.style == AppDesign.Royal) CircleShape else RoundedCornerShape(6.dp))
                        .background(Brush.linearGradient(theme.buttonGradient))
                )
                Text(
                    theme.displayName,
                    color = theme.ink,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .clip(RoundedCornerShape(if (theme.style == AppDesign.Minimal) 4.dp else 10.dp))
                    .background(theme.card)
                    .then(
                        if (theme.cardBorderWidth > 0.dp) {
                            Modifier.border(
                                theme.cardBorderWidth,
                                theme.cardBorder,
                                RoundedCornerShape(if (theme.style == AppDesign.Minimal) 4.dp else 10.dp)
                            )
                        } else Modifier
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(14.dp)
                    .clip(RoundedCornerShape(if (theme.style == AppDesign.Minimal) 3.dp else 7.dp))
                    .background(Brush.horizontalGradient(theme.buttonGradient))
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(if (theme.style == AppDesign.Minimal) 3.dp else 7.dp))
                    .background(theme.answerCard)
                    .border(
                        1.dp,
                        theme.answerBorder,
                        RoundedCornerShape(if (theme.style == AppDesign.Minimal) 3.dp else 7.dp)
                    )
            )
        }
    }
}
