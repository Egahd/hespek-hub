package com.hespek.present

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Typography
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.delay
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Bold & playful palette, in light and dark. Colours are getters, so flipping [dark]
 * recolours every screen. Text/fill pairs checked for ≥4.5:1 contrast (big bold text ≥3:1).
 */
object P {
    var dark by mutableStateOf(false)

    private fun pick(light: Long, night: Long) = Color(if (dark) night else light)

    // Living garden (see android/design.md). Day = warm paper under a sky; night = the night garden.
    val Bg get() = pick(0xFFF6EFE1, 0xFF151A31)          // linen / night sky
    val Surface get() = pick(0xFFFFF6E4, 0xFF262B47)     // paper panels, seed packets
    val SurfaceHi get() = pick(0xFFF1E4C8, 0xFF30365A)   // pressed / selected paper
    val Line get() = pick(0xFFE4D2B0, 0xFF3B4170)        // paper edge + ledge
    val Text get() = pick(0xFF2E2216, 0xFFF4EBDD)
    val Muted get() = pick(0xFF7A6652, 0xFFB8A68F)
    val Wood = Color(0xFFB07A45)                         // wooden signs
    val WoodDark = Color(0xFF7C5230)
    /** The sun: the one sharp accent (main action, rewards). Ink text on it. */
    val Gold = Color(0xFFF2B33D)
    val OnPrimary = Color.White
    /** Dark text for yellow/orange fills, in both themes. */
    val Ink = Color(0xFF2B2118)

    /** Button and selected-chip fill (white text on it in both themes). */
    val Primary = Color(0xFF15803D)
    /** Green for links and highlights (readable on the background in each theme). */
    val Leaf get() = pick(0xFF3F7A3A, 0xFF8FD07A)
    val LeafDeep = Color(0xFF22A55B)                     // bright green fills, bars
    val Sun get() = pick(0xFFC2410C, 0xFFFF9A5C)         // orange text (warnings, streak)
    val Orange = Color(0xFFFF7A2F)                       // fills, with Ink text
    val Yellow = Color(0xFFFFC93C)                       // fills, with Ink text
    val Purple = Color(0xFF7C3AED)                       // fills, white text
    val Sky = Color(0xFF0E7FC7)                          // fills, white text
    val Soil = Color(0xFF7A5236)

    // Soft tints for whole-screen backgrounds and highlight cards.
    val TintSky get() = pick(0xFFE3F2FD, 0xFF13283A)
    val TintYellow get() = pick(0xFFFFF4CC, 0xFF33290F)
    val TintLavender get() = pick(0xFFEDE7FF, 0xFF251E3D)
}

/** Works out light/dark from the user's choice (or the system) and colours the window to match. */
object AppTheme {
    fun isDark(c: Context): Boolean = when (Prefs.themeMode(c)) {
        "dark" -> true
        "light" -> false
        else -> (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun apply(a: Activity) {
        P.dark = isDark(a)
        val bg = P.Bg.toArgb()
        a.window.setBackgroundDrawable(ColorDrawable(bg))
        @Suppress("DEPRECATION")
        run {
            a.window.statusBarColor = bg
            a.window.navigationBarColor = bg
        }
        WindowCompat.getInsetsController(a.window, a.window.decorView).apply {
            isAppearanceLightStatusBars = !P.dark
            isAppearanceLightNavigationBars = !P.dark
        }
    }
}

fun Color.darker(f: Float = 0.75f) = Color(red * f, green * f, blue * f, alpha)

/** Nunito: rounded, friendly, very legible (SIL Open Font License). */
/** Fredoka: rounded, hand-lettered feel for titles, numbers and buttons (SIL OFL). */
val Fredoka = FontFamily(
    Font(R.font.fredoka_semibold, FontWeight.SemiBold),
    Font(R.font.fredoka_semibold, FontWeight.Medium),
    Font(R.font.fredoka_bold, FontWeight.Bold),
    Font(R.font.fredoka_bold, FontWeight.ExtraBold),
    Font(R.font.fredoka_bold, FontWeight.Black),
)

val Nunito = FontFamily(
    Font(R.font.nunito_regular, FontWeight.Normal),
    Font(R.font.nunito_semibold, FontWeight.Medium),
    Font(R.font.nunito_semibold, FontWeight.SemiBold),
    Font(R.font.nunito_bold, FontWeight.Bold),
    Font(R.font.nunito_extrabold, FontWeight.ExtraBold),
    Font(R.font.nunito_black, FontWeight.Black),
)

private val AppTypography = Typography().let { t ->
    fun TextStyle.n() = copy(fontFamily = Nunito)
    fun TextStyle.d() = copy(fontFamily = Fredoka)
    Typography(
        displayLarge = t.displayLarge.d(), displayMedium = t.displayMedium.d(), displaySmall = t.displaySmall.d(),
        headlineLarge = t.headlineLarge.d(), headlineMedium = t.headlineMedium.d(), headlineSmall = t.headlineSmall.d(),
        titleLarge = t.titleLarge.d(), titleMedium = t.titleMedium.n(), titleSmall = t.titleSmall.n(),
        bodyLarge = t.bodyLarge.n().copy(fontWeight = FontWeight.SemiBold), bodyMedium = t.bodyMedium.n(), bodySmall = t.bodySmall.n(),
        labelLarge = t.labelLarge.n(), labelMedium = t.labelMedium.n(), labelSmall = t.labelSmall.n(),
    )
}

@Composable
fun PresentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        typography = AppTypography,
        colorScheme = (if (P.dark) darkColorScheme(
            primary = P.Primary,
            onPrimary = P.OnPrimary,
            secondary = P.Purple,
            onSecondary = P.OnPrimary,
            background = P.Bg,
            onBackground = P.Text,
            surface = P.Surface,
            onSurface = P.Text,
            surfaceVariant = P.SurfaceHi,
            onSurfaceVariant = P.Muted,
        ) else lightColorScheme(
            primary = P.Primary,
            onPrimary = P.OnPrimary,
            secondary = P.Purple,
            onSecondary = P.OnPrimary,
            background = P.Bg,
            onBackground = P.Text,
            surface = P.Surface,
            onSurface = P.Text,
            surfaceVariant = P.SurfaceHi,
            onSurfaceVariant = P.Muted,
        )),
        content = content,
    )
}

/** Big rounded button with a solid "3D" ledge that presses down when tapped. */
@Composable
fun ChunkyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = P.Gold,
    contentColor: Color = P.Ink,
    height: Dp = 56.dp,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val ledge = 5.dp
    val shape = RoundedCornerShape(18.dp)
    val fill = if (enabled) color else P.Line
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Box(modifier.fillMaxWidth().heightIn(min = height + ledge)) {
        Box(
            Modifier.matchParentSize().padding(top = ledge).clip(shape).background(fill.darker()),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = height)
                .offset(y = if (pressed) ledge else 0.dp)
                .clip(shape)
                .background(fill)
                .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = {
                    Feedback.tick(ctx)
                    onClick()
                })
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = if (enabled) contentColor else P.Muted, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text, color = if (enabled) contentColor else P.Muted, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold, fontFamily = Fredoka, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Secondary chunky button: white with an ink outline. */
@Composable
fun ChunkyOutline(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, height: Dp = 52.dp, icon: ImageVector? = null) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val ledge = 4.dp
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.fillMaxWidth().heightIn(min = height + ledge)) {
        Box(Modifier.matchParentSize().padding(top = ledge).clip(shape).background(P.Line))
        Box(
            Modifier
                .fillMaxWidth()
                .heightIn(min = height)
                .offset(y = if (pressed) ledge else 0.dp)
                .clip(shape)
                .background(P.Surface)
                .border(2.dp, P.Line, shape)
                .clickable(interactionSource = source, indication = null, onClick = {
                    Feedback.tick(ctx)
                    onClick()
                })
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(icon, contentDescription = null, tint = P.Text, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(text, color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFamily = Fredoka, textAlign = TextAlign.Center)
            }
        }
    }
}

/** White card with a thick edge and a little ledge underneath. */
@Composable
fun Card(color: Color = P.Surface, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.matchParentSize().padding(top = 4.dp).clip(shape).background(P.Line))
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(shape)
                .background(color)
                .border(2.dp, P.Line, shape)
                .padding(16.dp),
            content = content,
        )
    }
}

/**
 * A glossy rounded-square icon badge: gradient fill, soft top highlight, white icon.
 * Used everywhere an emoji used to be, so every icon shares one style.
 */
@Composable
fun IconBadge(
    icon: ImageVector,
    color: Color,
    size: Dp = 44.dp,
    tint: Color = Color.White,
    shape: Shape = RoundedCornerShape(size * 0.32f),
) {
    // Flat and soft: a pale wash of the colour with the icon in it (design.md: no glossy badges).
    Box(
        Modifier.size(size).clip(shape).background(color.copy(alpha = if (P.dark) 0.28f else 0.2f)),
        contentAlignment = Alignment.Center,
    ) {
        val ink = if (tint == Color.White) (if (P.dark) color.lighter(0.35f) else color.darker(0.78f)) else tint
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(size * 0.56f))
    }
}

fun Color.lighter(f: Float = 0.25f) = Color(red + (1 - red) * f, green + (1 - green) * f, blue + (1 - blue) * f, alpha)

/** A seed packet: paper with a coloured band at the top, an icon and a name. Used for actions. */
@Composable
fun Tile(
    icon: ImageVector,
    title: String,
    sub: String,
    color: Color,
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") textColor: Color = P.Text,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(12.dp)
    val band = if (color == P.SurfaceHi) P.Wood else color
    Box(modifier) {
        Box(Modifier.matchParentSize().padding(top = 4.dp).clip(shape).background(P.Line))
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(shape)
                .background(P.Surface)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            Box(Modifier.fillMaxWidth().height(10.dp).background(band))
            Column(Modifier.padding(14.dp)) {
                IconBadge(icon, band, 40.dp)
                Spacer(Modifier.height(10.dp))
                Text(title, color = P.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
                Text(sub, color = P.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Small rounded label, optionally with a leading icon, like [fire 6]. */
@Composable
fun Chip(
    text: String,
    color: Color,
    textColor: Color = if (color == P.Yellow || color == P.Orange) P.Ink else P.Text,
    icon: ImageVector? = null,
    iconTint: Color = textColor,
) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(color).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, color = textColor, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
    }
}

/** Card heading with a small icon badge. */
@Composable
fun IconTitle(icon: ImageVector, color: Color, title: String, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, color, 34.dp)
        Spacer(Modifier.width(10.dp))
        Text(title, color = P.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
    }
}

/** Thick rounded progress bar that fills smoothly, with a glossy highlight. */
@Composable
fun FatBar(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier,
    track: Color = P.SurfaceHi,
    animate: Boolean = true,
) {
    val target = progress.coerceIn(0f, 1f)
    val shown = if (animate) {
        animateFloatAsState(target, tween(900, easing = FastOutSlowInEasing), label = "bar").value
    } else target
    Box(modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(50)).background(track)) {
        if (shown > 0f) {
            Box(
                Modifier.fillMaxWidth(shown).height(18.dp).clip(RoundedCornerShape(50)).background(color)
            ) {
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 4.dp).height(4.dp)
                        .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.35f))
                )
            }
        }
    }
}

/** Fades and slides content up when it first appears; [index] staggers a list. */
@Composable
fun Modifier.enter(index: Int): Modifier {
    val v = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(index * 55L)
        v.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
    }
    return this.graphicsLayer {
        alpha = v.value
        translationY = (1f - v.value) * 36f
    }
}

/** A number that counts up to its value. */
@Composable
fun CountUp(value: Int): String {
    val v by animateIntAsState(value, tween(700, easing = FastOutSlowInEasing), label = "count")
    return "$v"
}

/** Section heading with an icon badge. */
@Composable
fun SectionIcon(icon: ImageVector, color: Color, text: String) {
    Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        IconBadge(icon, color, 32.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, color = P.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka)
    }
}

@Composable
fun Section(text: String) = Text(
    text, color = P.Text, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = Fredoka,
    modifier = Modifier.padding(bottom = 10.dp),
)

/** "Why this works" footnote that names the research behind a feature. */
@Composable
fun Science(text: String) {
    Row(Modifier.padding(top = 8.dp)) {
        Icon(Icons.Rounded.Science, contentDescription = null, tint = P.Muted, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = P.Muted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}
