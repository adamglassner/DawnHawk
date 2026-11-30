package com.adamglassner.larksong.alarm

import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.adamglassner.larksong.ui.BoosterPanel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adamglassner.larksong.data.ClockStyle
import com.adamglassner.larksong.data.Store
import com.adamglassner.larksong.ui.BigButton
import com.adamglassner.larksong.ui.BigReadout
import com.adamglassner.larksong.ui.DText
import com.adamglassner.larksong.ui.DawnHawkTheme
import com.adamglassner.larksong.ui.DbIcons
import com.adamglassner.larksong.ui.LedWindow
import com.adamglassner.larksong.ui.LocalDb
import com.adamglassner.larksong.ui.ampm
import com.adamglassner.larksong.ui.clockDigits
import com.adamglassner.larksong.ui.rememberNow
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class RingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Back does nothing: choose Snooze or Stop.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {}
        })

        setContent {
            val settings by Store.settings.collectAsState()
            val ringing by AlarmService.ringing.collectAsState()
            LaunchedEffect(ringing) { if (ringing == null) finish() }
            DawnHawkTheme(settings.style, settings.mode) {
                val r = ringing
                if (r != null) RingScreen(
                    r,
                    settings.use24h,
                    onSnooze = { AlarmService.snooze(this@RingActivity) },
                    onStop = { AlarmService.stop(this@RingActivity) },
                )
            }
        }
    }
}

@Composable
private fun RingScreen(r: AlarmService.Ringing, use24: Boolean, onSnooze: () -> Unit, onStop: () -> Unit) {
    val db = LocalDb.current
    val p = db.p
    val now by rememberNow(1000L)
    val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault())
    val isTimer = r.kind == Scheduler.KIND_TIMER
    var solving by remember(r.kind, r.id) { mutableStateOf(false) }
    if (solving) {
        Box(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.systemBars)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    DText(clockDigits(t.hour, t.minute, use24), 28.sp, p.text, FontWeight.Bold, family = db.f.display)
                    if (!use24) DText(" " + ampm(t.hour), 14.sp, p.muted, FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                    Spacer(Modifier.weight(1f))
                    DText(r.title, 15.sp, p.muted, FontWeight.Bold)
                }
                Spacer(Modifier.height(18.dp))
                BoosterPanel(
                    com.adamglassner.larksong.alarm.BoosterKind.of(r.booster), r.boosterLevel, r.boosterRounds,
                    onActivity = { AlarmService.quiet() },
                    onSolved = onStop,
                    onBack = { solving = false },
                )
                Spacer(Modifier.height(16.dp))
                DText("The alarm stays quiet while you work on it, and comes back if you stop.", 13.sp, p.muted)
            }
        }
        return
    }
    Box(Modifier.fillMaxSize().background(p.bg).windowInsetsPadding(WindowInsets.systemBars)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(40.dp))
            Box(
                Modifier.size(88.dp).clip(RoundedCornerShape(44.dp)).background(p.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (isTimer) DbIcons.Timer else DbIcons.Alarm, null, tint = p.accent, modifier = Modifier.size(44.dp))
            }
            Spacer(Modifier.height(24.dp))
            DText(r.title, 20.sp, p.muted, FontWeight.Bold, family = db.f.display)
            Spacer(Modifier.height(8.dp))
            if (db.style == ClockStyle.RADIO) {
                LedWindow { BigReadout(clockDigits(t.hour, t.minute, use24), 70.sp) }
            } else {
                Row(verticalAlignment = Alignment.Bottom) {
                    BigReadout(clockDigits(t.hour, t.minute, use24), 92.sp)
                    if (!use24) DText(" " + ampm(t.hour), 22.sp, p.muted, FontWeight.Bold, modifier = Modifier.padding(bottom = 18.dp))
                }
            }
            DText(t.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), 18.sp, p.muted)

            if (r.gradual) {
                Spacer(Modifier.height(36.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    DText("Volume rising", 13.sp, p.muted)
                    DText("${(r.volume * 100).toInt()}%", 13.sp, p.muted)
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(p.surface2)) {
                    Box(Modifier.fillMaxWidth(r.volume.coerceIn(0.02f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(p.accent))
                }
            }
            Spacer(Modifier.height(10.dp))
            DText(if (r.isCheck) "Tap I'm up within a minute, or your alarm rings again" else r.soundName, 13.sp, p.muted)

            Spacer(Modifier.weight(1f))
            if (r.canSnooze) {
                val left = if (r.snoozesLeft in 1..20) " · ${r.snoozesLeft} left" else ""
                BigButton("Snooze ${r.snoozeMinutes} min$left", Modifier.fillMaxWidth(), primary = false, onClick = onSnooze)
                Spacer(Modifier.height(14.dp))
            } else if (r.kind == Scheduler.KIND_ALARM || r.kind == Scheduler.KIND_SNOOZE) {
                DText("No snoozes left", 14.sp, p.muted)
                Spacer(Modifier.height(14.dp))
            }
            when {
                r.isCheck -> BigButton("I'm up", Modifier.fillMaxWidth(), onClick = onStop)
                r.needsBooster -> BigButton("Dismiss · Brain Booster", Modifier.fillMaxWidth()) { AlarmService.quiet(); solving = true }
                else -> BigButton(if (isTimer) "Stop" else "Dismiss", Modifier.fillMaxWidth(), onClick = onStop)
            }
        }
    }
}
