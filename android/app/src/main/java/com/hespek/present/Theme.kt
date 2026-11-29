package com.hespek.present

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.material3.lightColorScheme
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

/** Bold & playful palette. Text/fill pairs checked for ≥4.5:1 contrast (big text ≥3:1). */
object P {
    val Bg = Color(0xFFFFF7E8)          // warm cream
    val Surface = Color(0xFFFFFFFF)     // cards
    val SurfaceHi = Color(0xFFFFEFD3)   // tinted card / selected
    val Line = Color(0xFFF0E2C8)        // card edge + 3D shadow
    val Text = Color(0xFF2B2118)        // ink
    val Muted = Color(0xFF7A6A5C)
    val OnPrimary = Color.White

    val Leaf = Color(0xFF15803D)        // primary green (buttons, links)
    val LeafDeep = Color(0xFF22A55B)    // bright green fills
    val Sun = Color(0xFFC2410C)         // orange text (warnings, streak)
    val Orange = Color(0xFFFF7A2F)      // orange fills (with ink text)
    val Yellow = Color(0xFFFFC93C)      // yellow fills (with ink text)
    val Purple = Color(0xFF7C3AED)      // purple fills (white text)
    val Sky = Color(0xFF0E7FC7)         // blue fills (white text)
    val Soil = Color(0xFF7A5236)

    // Soft tints for whole-screen backgrounds on the pause screen.
    val TintSky = Color(0xFFE3F2FD)
    val TintYellow = Color(0xFFFFF4CC)
    val TintLavender = Color(0xFFEDE7FF)
}

fun Color.darker(f: Float = 0.75f) = Color(red * f, green * f, blue * f, alpha)

/** Nunito: rounded, friendly, very legible (SIL Open Font License). */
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
    Typography(
        displayLarge = t.displayLarge.n(), displayMedium = t.displayMedium.n(), displaySmall = t.displaySmall.n(),
        headlineLarge = t.headlineLarge.n(), headlineMedium = t.headlineMedium.n(), headlineSmall = t.headlineSmall.n(),
        titleLarge = t.titleLarge.n(), titleMedium = t.titleMedium.n(), titleSmall = t.titleSmall.n(),
        bodyLarge = t.bodyLarge.n().copy(fontWeight = FontWeight.SemiBold), bodyMedium = t.bodyMedium.n(), bodySmall = t.bodySmall.n(),
        labelLarge = t.labelLarge.n(), labelMedium = t.labelMedium.n(), labelSmall = t.labelSmall.n(),
    )
}

@Composable
fun PresentTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        typography = AppTypography,
        colorScheme = lightColorScheme(
            primary = P.Leaf,
            onPrimary = P.OnPrimary,
            secondary = P.Purple,
            onSecondary = P.OnPrimary,
            background = P.Bg,
            onBackground = P.Text,
            surface = P.Surface,
            onSurface = P.Text,
            surfaceVariant = P.SurfaceHi,
            onSurfaceVariant = P.Muted,
        ),
        content = content,
    )
}

/** Big rounded button with a solid "3D" ledge that presses down when tapped. */
@Composable
fun ChunkyButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = P.Leaf,
    contentColor: Color = P.OnPrimary,
    height: Dp = 56.dp,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val ledge = 5.dp
    val shape = RoundedCornerShape(18.dp)
    val fill = if (enabled) color else Color(0xFFE7DCCB)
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
                .clickable(interactionSource = source, indication = null, enabled = enabled, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text, color = if (enabled) contentColor else P.Muted, fontSize = 17.sp,
                fontWeight = FontWeight.Black, textAlign = TextAlign.Center, letterSpacing = 0.3.sp,
            )
        }
    }
}

/** Secondary chunky button: white with an ink outline. */
@Composable
fun ChunkyOutline(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, height: Dp = 52.dp) {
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
                .clickable(interactionSource = source, indication = null, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, color = P.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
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

/** Coloured tile with a big emoji, for actions and stats. */
@Composable
fun Tile(
    emoji: String,
    title: String,
    sub: String,
    color: Color,
    modifier: Modifier = Modifier,
    textColor: Color = P.OnPrimary,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(22.dp)
    Box(modifier) {
        Box(Modifier.matchParentSize().padding(top = 4.dp).clip(shape).background(color.darker()))
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
                .clip(shape)
                .background(color)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(14.dp),
        ) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center,
            ) { Text(emoji, fontSize = 24.sp) }
            Spacer(Modifier.height(8.dp))
            Text(title, color = textColor, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            Text(sub, color = textColor.copy(alpha = 0.9f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** Small rounded label like "🔥 6". */
@Composable
fun Chip(text: String, color: Color, textColor: Color = P.Text) {
    Text(
        text,
        color = textColor, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color).padding(horizontal = 12.dp, vertical = 6.dp),
    )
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

@Composable
fun Section(text: String) = Text(
    text, color = P.Text, fontSize = 21.sp, fontWeight = FontWeight.Black,
    modifier = Modifier.padding(bottom = 10.dp),
)

/** "Why this works" footnote that names the research behind a feature. */
@Composable
fun Science(text: String) {
    Row(Modifier.padding(top = 8.dp)) {
        Text("🔬", fontSize = 13.sp)
        Spacer(Modifier.width(6.dp))
        Text(text, color = P.Muted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}
