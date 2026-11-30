package com.adamglassner.larksong.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adamglassner.larksong.alarm.BoosterKind
import com.adamglassner.larksong.alarm.Puzzles
import kotlin.math.sqrt

/** Every Brain Booster works on Android; Lights on needs a light sensor (most phones have one). */
fun boosterChoices(ctx: Context): List<BoosterKind> {
    val sm = ctx.getSystemService(SensorManager::class.java)
    return BoosterKind.entries.filter { k ->
        when (k) {
            BoosterKind.SHAKE -> sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
            BoosterKind.LIGHT -> sm?.getDefaultSensor(Sensor.TYPE_LIGHT) != null
            else -> true
        }
    }
}

@Composable
fun SensorBooster(kind: BoosterKind, level: Int, onActivity: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val sm = remember { ctx.getSystemService(SensorManager::class.java) }
    val type = if (kind == BoosterKind.SHAKE) Sensor.TYPE_ACCELEROMETER else Sensor.TYPE_LIGHT
    val sensor = remember { sm?.getDefaultSensor(type) }
    if (sm == null || sensor == null) {
        // No sensor for it on this phone: quick math instead.
        MathBooster(level, onActivity, onDone)
        return
    }
    val activity by rememberUpdatedState(onActivity)
    val done by rememberUpdatedState(onDone)
    val p = LocalDb.current.p
    if (kind == BoosterKind.SHAKE) {
        val need = Puzzles.shakesNeeded(level)
        var shakes by remember { mutableIntStateOf(0) }
        var lastShake by remember { mutableLongStateOf(0L) }
        DisposableEffect(Unit) {
            val l = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / SensorManager.GRAVITY_EARTH
                    val now = System.currentTimeMillis()
                    if (g > 1.9f && now - lastShake > 180) {
                        lastShake = now
                        shakes++
                        activity()
                        if (shakes == need) done()
                    }
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }
            sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_GAME)
            onDispose { sm.unregisterListener(l) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DText("Give your phone a good shake (hold on tight!)", 14.sp, p.muted)
            DText("${(need - shakes).coerceAtLeast(0)}", 64.sp, p.accent, FontWeight.Bold)
            ProgressLine(shakes.toFloat() / need, "$shakes of $need")
        }
    } else {
        val need = Puzzles.luxNeeded(level)
        var lux by remember { mutableFloatStateOf(0f) }
        var brightSince by remember { mutableLongStateOf(0L) }
        var held by remember { mutableFloatStateOf(0f) }
        DisposableEffect(Unit) {
            val l = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    lux = e.values[0]
                    val now = System.currentTimeMillis()
                    if (lux >= need) {
                        if (brightSince == 0L) { brightSince = now; activity() }
                        held = ((now - brightSince).toFloat() / Puzzles.LIGHT_HOLD_MS).coerceAtMost(1f)
                        if (now - brightSince >= Puzzles.LIGHT_HOLD_MS && brightSince > 0) { brightSince = -1; done() }
                    } else if (brightSince >= 0) {
                        brightSince = 0L; held = 0f
                    }
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }
            sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
            onDispose { sm.unregisterListener(l) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DText("Turn on a light or open the curtains, then keep the top of your phone facing it", 14.sp, p.muted)
            DText(if (lux >= need) "Bright enough, hold it there…" else "Too dark", 18.sp, if (lux >= need) p.accent else p.text, FontWeight.Bold)
            ProgressLine(lux / need, "${lux.toInt()} / ${need.toInt()} lux")
            ProgressLine(held, "Hold")
        }
    }
}
