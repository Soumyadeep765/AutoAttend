package app.autoattend.ui.theme

import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.autoattend.domain.model.ThemeMode

private val Navy = Color(0xFF07111F)
private val NavyElevated = Color(0xFF101A2C)
private val NavyCard = Color(0xFF17263C)
private val Electric = Color(0xFF3D7EFF)
private val ElectricBright = Color(0xFF9CC0FF)
private val Ice = Color(0xFFE8EEF8)
private val Mist = Color(0xFFC5D4E8)
private val Danger = Color(0xFFFF6B7A)

private val DarkColors = darkColorScheme(
    primary = Electric,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF1A3E86),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = ElectricBright,
    onSecondary = Navy,
    background = Navy,
    onBackground = Ice,
    surface = NavyElevated,
    onSurface = Ice,
    surfaceVariant = NavyCard,
    onSurfaceVariant = Mist,
    error = Danger,
    onError = Color.White,
    outline = Color(0xFF31445F),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF1E5EFF),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7FF),
    onPrimaryContainer = Color(0xFF0B1B4A),
    secondary = Color(0xFF2457D6),
    onSecondary = Color.White,
    background = Color(0xFFF3F6FB),
    onBackground = Color(0xFF0E1726),
    surface = Color.White,
    onSurface = Color(0xFF0E1726),
    surfaceVariant = Color(0xFFE7EEF8),
    onSurfaceVariant = Color(0xFF3E4C63),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    outline = Color(0xFFD5DEEC),
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
private fun appTypography(): Typography {
    val base = Typography()
    return base.copy(
        headlineLarge = base.headlineLarge.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        headlineMedium = base.headlineMedium.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        titleLarge = base.titleLarge.merge(TextStyle(fontWeight = FontWeight.SemiBold)),
        labelLarge = base.labelLarge.merge(TextStyle(fontWeight = FontWeight.Medium)),
    )
}

@Composable
fun AutoAttendTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = appTypography(),
        shapes = AppShapes,
        content = content,
    )
}

@Composable
fun rememberMotionEnabled(): Boolean {
    val context = LocalContext.current
    return remember {
        if (Build.VERSION.SDK_INT >= 17) {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        } else {
            true
        }
    }
}

@Composable
fun pulseAlpha(enabled: Boolean): Float {
    val motion = rememberMotionEnabled()
    if (!enabled || !motion) return 1f
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha = transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulseAlpha",
    )
    return alpha.value
}
