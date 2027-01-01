package com.faragram.app

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.sin
import kotlin.random.Random

/** Local settings incl. Premium features unlocked locally on own platform. */
object Prefs {
    fun bool(c: Context, k: String, d: Boolean) =
        c.getSharedPreferences("faragram", Context.MODE_PRIVATE).getBoolean(k, d)
    fun setBool(c: Context, k: String, v: Boolean) {
        c.getSharedPreferences("faragram", Context.MODE_PRIVATE).edit().putBoolean(k, v).apply(); UiState.version++
    }
    fun int(c: Context, k: String, d: Int) =
        c.getSharedPreferences("faragram", Context.MODE_PRIVATE).getInt(k, d)
    fun setInt(c: Context, k: String, v: Int) {
        c.getSharedPreferences("faragram", Context.MODE_PRIVATE).edit().putInt(k, v).apply(); UiState.version++
    }
    fun str(c: Context, k: String, d: String) =
        c.getSharedPreferences("faragram", Context.MODE_PRIVATE).getString(k, d) ?: d
    fun setStr(c: Context, k: String, v: String) {
        c.getSharedPreferences("faragram", Context.MODE_PRIVATE).edit().putString(k, v).apply(); UiState.version++
    }

    /** Seasonal snow: Dec 20 - Jan 7 by default, user toggle overrides. */
    fun snowEnabled(c: Context): Boolean {
        if (!bool(c, "animations", true)) return false
        val mode = str(c, "snow_mode", "seasonal")
        if (mode == "on") return true
        if (mode == "off") return false
        val cal = Calendar.getInstance()
        val m = cal.get(Calendar.MONTH); val d = cal.get(Calendar.DAY_OF_MONTH)
        return (m == Calendar.DECEMBER && d >= 20) || (m == Calendar.JANUARY && d <= 7)
    }
    fun reduceMotion(c: Context) = !bool(c, "animations", true)
}

private data class Flake(var x: Float, var y: Float, val r: Float, val speed: Float, val phase: Float)

/** Lightweight Christmas snow: capped particles, ~30fps, no blur, weak-phone safe. */
@Composable
fun SnowOverlay(modifier: Modifier = Modifier) {
    val flakes = remember {
        val rnd = Random(42)
        List(70) { Flake(rnd.nextFloat(), rnd.nextFloat(), 2f + rnd.nextFloat() * 4f,
            0.02f + rnd.nextFloat() * 0.05f, rnd.nextFloat() * 6.28f) }
    }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var last = System.currentTimeMillis()
        while (true) {
            delay(33) // ~30fps cap for low-end devices
            val nowMs = System.currentTimeMillis()
            val dt = ((nowMs - last) / 1000f).coerceIn(0f, 0.1f); last = nowMs
            flakes.forEach { f ->
                f.y += f.speed * dt * 4f
                f.x += sin((nowMs / 900f) + f.phase) * 0.0006f
                if (f.y > 1.02f) { f.y = -0.02f }
                if (f.x < -0.02f) f.x = 1.02f else if (f.x > 1.02f) f.x = -0.02f
            }
            tick = nowMs
        }
    }
    Canvas(modifier.fillMaxSize()) {
        tick // redraw trigger
        flakes.forEach { f ->
            drawCircle(Color.White.copy(alpha = 0.85f), f.r, Offset(f.x * size.width, f.y * size.height))
        }
    }
}
