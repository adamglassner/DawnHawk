package com.adamglassner.larksong.ui

import androidx.compose.runtime.Composable
import com.adamglassner.larksong.alarm.BoosterKind

/** Computers have no motion or light sensors, so Shake it and Lights on are phone-only. */
fun boosterChoices(): List<BoosterKind> = BoosterKind.entries.filter { !it.sensor }

/** An alarm restored from a phone backup may ask for a sensor booster: quick math stands in for it. */
@Composable
fun SensorBooster(@Suppress("UNUSED_PARAMETER") kind: BoosterKind, level: Int, onActivity: () -> Unit, onDone: () -> Unit) {
    MathBooster(level, onActivity, onDone)
}
