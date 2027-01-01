package com.faragram.app

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Original Telegram-style motion: springs, slide/fade/scale. Honors animations-off, weak-phone cheap (transform/alpha only). */
object Anim {
    fun enabled(c: Context) = Prefs.bool(c, "animations", true)
    val spring = spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
    val springInt = spring<IntOffset>(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
}

@Composable fun rememberAnimEnabled(): Boolean {
    val ctx = LocalContext.current
    return remember { Anim.enabled(ctx) }
}

/** Screen/tab/chat transition: slide + fade + slight scale, direction-aware. */
@Composable fun <T> AnimatedScreen(target: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    if (!rememberAnimEnabled()) { Box(modifier) { content(target) }; return }
    AnimatedContent(targetState = target, modifier = modifier, transitionSpec = {
        (slideInHorizontally(Anim.springInt) { it / 4 } + fadeIn(tween(220)) + scaleIn(Anim.spring, 0.97f)) togetherWith
            (slideOutHorizontally(Anim.springInt) { -it / 5 } + fadeOut(tween(160)) + scaleOut(Anim.spring, 0.98f))
    }, label = "screen") { content(it) }
}

/** Press ripple + spring scale for rows, tabs, FABs, buttons. */
fun Modifier.pressScale(onClick: () -> Unit): Modifier = composed {
    val enabled = rememberAnimEnabled()
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (enabled && pressed) 0.96f else 1f, Anim.spring, label = "press")
    this.graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = interaction, indication = ripple(), onClick = onClick)
}

/** Message fly-in: own messages from bottom-right, peer from bottom-left, spring settle. */
fun Modifier.messageEnter(mine: Boolean, key: Int): Modifier = composed {
    val enabled = rememberAnimEnabled()
    val progress = remember(key) { Animatable(if (enabled) 0f else 1f) }
    LaunchedEffect(key) { if (enabled) progress.animateTo(1f, Anim.spring) }
    val p = progress.value
    this.graphicsLayer {
        alpha = p.coerceIn(0f, 1f)
        translationX = (1f - p) * if (mine) 90f else -90f
        translationY = (1f - p) * 46f
        scaleX = 0.92f + 0.08f * p; scaleY = 0.92f + 0.08f * p
    }
}

/** FAB pop-in with spring overshoot. */
@Composable fun FabEnter(visible: Boolean, content: @Composable () -> Unit) {
    if (!rememberAnimEnabled()) { if (visible) content(); return }
    AnimatedVisibility(visible, enter = scaleIn(spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), 0.4f) + fadeIn(),
        exit = scaleOut(tween(140), 0.4f) + fadeOut(tween(140))) { content() }
}

/** Three bouncing typing dots. */
@Composable fun TypingDots(color: Color = SecondaryText) {
    val enabled = rememberAnimEnabled()
    var phase by remember { mutableIntStateOf(0) }
    LaunchedEffect(enabled) {
        if (enabled) while (true) { delay(180); phase = (phase + 1) % 3 }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
        repeat(3) { i ->
            val lift by animateFloatAsState(if (enabled && phase == i) -5f else 0f, Anim.spring, label = "dot")
            Box(Modifier.size(7.dp).graphicsLayer { translationY = lift }.clip(CircleShape)
                .background(color.copy(alpha = if (phase == i) 1f else 0.45f)))
        }
    }
}
