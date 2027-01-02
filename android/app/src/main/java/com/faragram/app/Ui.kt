package com.faragram.app

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import kotlin.math.sin

/** Reactive settings version: any Prefs write bumps it, readers recompose live. */
object UiState { var version by mutableIntStateOf(0) }

val LocalIsDark = compositionLocalOf<Boolean?> { null }
val LocalHaze = compositionLocalOf<HazeState?> { null }

@Composable fun isDark(): Boolean {
    UiState.version // recompose on theme change
    val ctx = LocalContext.current
    val mode = Prefs.str(ctx, "theme", "system")
    return LocalIsDark.current ?: when (mode) {
        "dark" -> true; "light" -> false; else -> isSystemInDarkTheme()
    }
}

/** Mark scrolling content as the blur source for glass chrome above it. */
@Composable fun Modifier.glassSource(): Modifier {
    val state = LocalHaze.current
    return if (state == null) this else this.hazeSource(state)
}

/**
 * True glass: real backdrop blur (Haze) + tint + specular top edge + hairline border.
 * Falls back to translucent tint when no blur source / animations off (weak phones).
 */
@Composable fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = RoundedCornerShape(999.dp),
    tintAlpha: Float = 0.62f,
    content: @Composable BoxScope.() -> Unit
) {
    val dark = isDark()
    val state = LocalHaze.current
    val ctx = LocalContext.current
    val blurOn = Prefs.bool(ctx, "glass_blur", true)
    val base = if (dark) Color(0xFF1D2733) else Color.White
    var m = modifier.shadow(if (dark) 14.dp else 12.dp, shape, clip = false).clip(shape)
    m = if (state != null && blurOn) m.hazeEffect(state) {
        backgroundColor = base
        blurRadius = 28.dp
        noiseFactor = 0.04f
        tints = listOf(HazeTint(base.copy(alpha = tintAlpha)))
    } else m.background(base.copy(alpha = 0.92f))
    Box(m.border(1.dp, Brush.verticalGradient(listOf(
        Color.White.copy(alpha = if (dark) 0.28f else 0.85f),
        Color.White.copy(alpha = if (dark) 0.06f else 0.25f),
        Color.Black.copy(alpha = if (dark) 0.25f else 0.05f))), shape)) {
        // specular highlight along the top edge, like Telegram liquid glass
        Box(Modifier.fillMaxWidth().height(22.dp).align(Alignment.TopCenter)
            .background(Brush.verticalGradient(listOf(
                Color.White.copy(alpha = if (dark) 0.10f else 0.35f), Color.Transparent))))
        content()
    }
}

data class NavItem(val icon: ImageVector, val label: String, val badge: Int = 0)

/**
 * Telegram liquid-glass bottom bar: floating pill, real blur, spring indicator that
 * slides + stretches between tabs, icon bounce, label expand/fade.
 */
@Composable fun GlassBottomNav(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit,
                            modifier: Modifier = Modifier) {
    val dark = isDark()
    val ctx = LocalContext.current
    val anim = Anim.enabled(ctx)
    GlassSurface(modifier.fillMaxWidth().height(64.dp), RoundedCornerShape(999.dp), tintAlpha = 0.55f) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(5.dp)) {
            val slot = maxWidth / items.size
            val density = LocalDensity.current
            // indicator springs to the selected slot, stretching while it travels
            val targetX = slot * selected
            val indX by animateDpAsState(targetX,
                if (anim) spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)
                else snap(), label = "navX")
            val travel = kotlin.math.abs((targetX - indX).value)
            val stretch = (travel * 0.35f).coerceAtMost(26f)
            Box(Modifier.offset(x = indX - with(density) { (stretch / 2).dp })
                .width(slot + stretch.dp).fillMaxHeight()
                .clip(RoundedCornerShape(999.dp))
                .background(Brush.verticalGradient(listOf(
                    if (dark) Color(0xFF2B5278).copy(alpha = 0.85f) else Color(0xFFDCEFFB).copy(alpha = 0.95f),
                    if (dark) Color(0xFF22364A).copy(alpha = 0.85f) else Color(0xFFC9E6F8).copy(alpha = 0.9f))))
                .border(1.dp, Color.White.copy(alpha = if (dark) 0.18f else 0.7f), RoundedCornerShape(999.dp)))
            Row(Modifier.fillMaxSize()) {
                for ((i, item) in items.withIndex()) {
                    val sel = i == selected
                    val bounce = remember { Animatable(1f) }
                    LaunchedEffect(sel) {
                        if (sel && anim) {
                            bounce.snapTo(0.78f)
                            bounce.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMedium))
                        }
                    }
                    val iconColor by animateColorAsState(
                        if (sel) AccentText else SecondaryText, tween(220), label = "navColor")
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(999.dp))
                        .pressScale { onSelect(i) }, contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box {
                                Icon(item.icon, item.label, tint = iconColor,
                                    modifier = Modifier.size(24.dp).graphicsLayer {
                                        scaleX = bounce.value; scaleY = bounce.value
                                        translationY = (1f - bounce.value) * -14f
                                    })
                                if (item.badge > 0) Box(Modifier.align(Alignment.TopEnd)
                                    .offset(x = 9.dp, y = (-5).dp).size(17.dp).clip(CircleShape)
                                    .background(UnreadGreen), contentAlignment = Alignment.Center) {
                                    Text(if (item.badge > 99) "99" else item.badge.toString(),
                                        color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            AnimatedVisibility(sel,
                                enter = expandHorizontally(spring(dampingRatio = 0.8f,
                                    stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(200)),
                                exit = shrinkHorizontally(tween(160)) + fadeOut(tween(120))) {
                                Text("  " + item.label, color = AccentText, fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Wallpaper presets, Telegram-style: gradient + faint pattern, user selectable. */
fun wallpaperColors(name: String, dark: Boolean): List<Color> = when (name) {
    "blue" -> if (dark) listOf(Color(0xFF0B1D2E), Color(0xFF12314D), Color(0xFF1D2733))
              else listOf(Color(0xFFBFE3F5), Color(0xFF8FC7E8), Color(0xFF6FA8D8))
    "violet" -> if (dark) listOf(Color(0xFF1B1030), Color(0xFF2A1A4D), Color(0xFF1D2733))
                else listOf(Color(0xFFF3C6E3), Color(0xFFC9A7EB), Color(0xFF8E7CE8))
    "sunset" -> if (dark) listOf(Color(0xFF2E1608), Color(0xFF4D2410), Color(0xFF1D2733))
                else listOf(Color(0xFFFBE3C2), Color(0xFFF6B98A), Color(0xFFE88CA0))
    "plain" -> if (dark) listOf(Color(0xFF0E1621), Color(0xFF0E1621))
               else listOf(Color(0xFFF2F4F5), Color(0xFFF2F4F5))
    else -> if (dark) listOf(Color(0xFF0E1621), Color(0xFF17212B), Color(0xFF1D2733))
            else listOf(Color(0xFFB7D8A8), Color(0xFF90BB8A), Color(0xFF7FB069))
}

@Composable fun ChatWallpaper() {
    UiState.version
    val ctx = LocalContext.current
    val dark = isDark()
    val name = Prefs.str(ctx, "wallpaper", "green")
    val pattern = Prefs.str(ctx, "wallpaper_pattern", "dots")
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(wallpaperColors(name, dark)))) {
        if (pattern != "none") Canvas(Modifier.fillMaxSize()) {
            val alpha = if (dark) 0.05f else 0.13f
            if (pattern == "waves") {
                var y = 30f
                while (y < size.height + 60f) {
                    var x = 0f
                    while (x < size.width) {
                        drawCircle(Color.White.copy(alpha = alpha * 0.7f), 2.6f,
                            Offset(x, y + sin(x / 90f) * 16f))
                        x += 26f
                    }
                    y += 64f
                }
            } else {
                val step = 72f; var y = 24f; var row = 0
                while (y < size.height) {
                    var x = if (row % 2 == 0) 28f else 64f
                    while (x < size.width) {
                        drawCircle(Color.White.copy(alpha = alpha), 7f, Offset(x, y))
                        drawCircle(Color.White.copy(alpha = alpha * 0.75f), 3f, Offset(x + 18f, y + 14f))
                        x += step
                    }
                    y += step; row++
                }
            }
        }
    }
}

/** Live bubble preview used by Chat Settings. */
@Composable fun BubblePreview(radius: Dp, textSize: Int) {
    val dark = isDark()
    val tail = (radius.value * 0.35f).dp
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))) {
        Box(Modifier.fillMaxWidth()) {
            ChatWallpaper()
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.align(Alignment.Start)
                    .shadow(1.dp, RoundedCornerShape(radius, radius, radius, tail))
                    .clip(RoundedCornerShape(radius, radius, radius, tail))
                    .background(if (dark) BubbleInDark else Color.White)
                    .padding(horizontal = 11.dp, vertical = 7.dp)) {
                    Text("Hi! How does this look?", fontSize = textSize.sp,
                        color = if (dark) Color(0xFFE9EEF4) else Color(0xFF1A1D21))
                }
                Box(Modifier.align(Alignment.End)
                    .shadow(1.dp, RoundedCornerShape(radius, radius, tail, radius))
                    .clip(RoundedCornerShape(radius, radius, tail, radius))
                    .background(if (dark) BubbleMeDark else BubbleMe)
                    .padding(horizontal = 11.dp, vertical = 7.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("Perfect, just like Telegram", fontSize = textSize.sp,
                            color = if (dark) Color(0xFFE9EEF4) else Color(0xFF1A1D21))
                        Text("  21:32 ✓✓", fontSize = 11.sp, color = TickBlue, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
