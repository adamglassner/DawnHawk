package com.adamglassner.larksong.alarm

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.adamglassner.larksong.DawnHawkApp
import com.adamglassner.larksong.R
import com.adamglassner.larksong.data.Store
import com.adamglassner.larksong.ui.formatTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalTime

class AlarmService : Service() {

    data class Ringing(
        val kind: String,
        val id: Int,
        val title: String,
        val soundName: String,
        val volume: Float,
        val canSnooze: Boolean,
        val snoozeMinutes: Int,
        val gradual: Boolean,
        /** A BoosterKind name: what has to be done before Dismiss works. */
        val booster: String = "OFF",
        val boosterLevel: Int = 1,
        val boosterRounds: Int = 1,
        val snoozesLeft: Int = Int.MAX_VALUE,
    ) {
        val needsBooster get() = BoosterKind.of(booster) != BoosterKind.OFF
        val isCheck get() = kind == Scheduler.KIND_CHECK
    }

    companion object {
        const val ACTION_RING = "com.adamglassner.larksong.action.RING"
        const val ACTION_STOP = "com.adamglassner.larksong.action.STOP"
        const val ACTION_SNOOZE = "com.adamglassner.larksong.action.SNOOZE"

        const val EXTRA_SOUND = "previewSound"
        const val EXTRA_SOUND_NAME = "previewSoundName"
        const val EXTRA_GRADUAL = "previewGradual"
        const val EXTRA_RAMP = "previewRamp"
        const val EXTRA_VIBRATE = "previewVibrate"
        const val EXTRA_LABEL = "previewLabel"
        const val EXTRA_BOOSTER = "previewBooster"
        const val EXTRA_LEVEL = "previewLevel"
        const val EXTRA_ROUNDS = "previewRounds"

        private const val NOTIF_ID = 77
        private const val AUTO_STOP_MS = 10 * 60_000L
        /** Solving a Brain Booster gets longer before the alarm gives up. */
        private const val AUTO_STOP_BOOSTER_MS = 30 * 60_000L
        /** While you work on a booster the alarm goes quiet, then comes back if you stop. */
        private const val QUIET_MS = 20_000L
        @Volatile private var quietUntil = 0L

        /** Called on every tap or key while solving a booster. */
        fun quiet() { quietUntil = System.currentTimeMillis() + QUIET_MS }

        private val _ringing = MutableStateFlow<Ringing?>(null)
        val ringing: StateFlow<Ringing?> = _ringing.asStateFlow()

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, AlarmService::class.java).setAction(ACTION_STOP))
        }

        fun snooze(ctx: Context) {
            ctx.startService(Intent(ctx, AlarmService::class.java).setAction(ACTION_SNOOZE))
        }
    }

    private var player: MediaPlayer? = null
    private var radioPlayer: androidx.media3.exoplayer.ExoPlayer? = null
    private var currentVolume = 1f
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var rampStart = 0L
    private var rampMs = 0L
    private var focus: android.media.AudioFocusRequest? = null

    private fun takeFocus() {
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs).setOnAudioFocusChangeListener { }.build()
        runCatching { getSystemService(android.media.AudioManager::class.java).requestAudioFocus(req) }
        focus = req
    }

    private fun dropFocus() {
        focus?.let { f -> runCatching { getSystemService(android.media.AudioManager::class.java).abandonAudioFocusRequest(f) } }
        focus = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Store.init(this)
        when (intent?.action) {
            ACTION_RING -> ring(intent)
            ACTION_SNOOZE -> {
                val r = _ringing.value
                if (r != null && r.canSnooze) Store.alarm(r.id)?.let { a ->
                    if (WakeRules.canSnooze(a)) {
                        Store.upsertAlarm(a.copy(snoozesUsed = a.snoozesUsed + 1))
                        Scheduler.snooze(this, a)
                    }
                }
                finish()
            }
            ACTION_STOP -> { _ringing.value?.let { dismissed(it) }; finish() }
            else -> if (_ringing.value == null) finish()
        }
        return START_NOT_STICKY
    }

    private fun ring(intent: Intent) {
        stopPlayback()
        if (intent.getStringExtra(Scheduler.EXTRA_KIND) != Scheduler.KIND_PREVIEW) com.adamglassner.larksong.sleep.SleepSounds.stop()
        val kind = intent.getStringExtra(Scheduler.EXTRA_KIND) ?: Scheduler.KIND_ALARM
        val id = intent.getIntExtra(Scheduler.EXTRA_ID, 0)
        val settings = Store.settings.value
        val alarm = Store.alarm(id)

        val title: String
        val soundUri: String?
        val soundName: String
        val gradual: Boolean
        val rampSec: Int
        val vibrate: Boolean
        val canSnooze: Boolean
        var booster = "OFF"
        var level = 1
        var rounds = 1
        when (kind) {
            Scheduler.KIND_TIMER -> {
                title = "Time's up"
                soundUri = settings.timerSoundUri; soundName = settings.timerSoundName
                gradual = false; rampSec = 0; vibrate = true; canSnooze = false
            }
            Scheduler.KIND_PREVIEW -> {
                title = intent.getStringExtra(EXTRA_LABEL)?.ifBlank { null } ?: "Alarm preview"
                soundUri = intent.getStringExtra(EXTRA_SOUND)
                soundName = intent.getStringExtra(EXTRA_SOUND_NAME) ?: "Default alarm"
                gradual = intent.getBooleanExtra(EXTRA_GRADUAL, false)
                rampSec = intent.getIntExtra(EXTRA_RAMP, 30)
                vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, true)
                canSnooze = false
                booster = intent.getStringExtra(EXTRA_BOOSTER) ?: "OFF"
                level = intent.getIntExtra(EXTRA_LEVEL, 1); rounds = intent.getIntExtra(EXTRA_ROUNDS, 1)
            }
            Scheduler.KIND_CHECK -> {
                // "Still up?": a softer ring that only needs a tap.
                title = "Still up?"
                soundUri = alarm?.soundUri; soundName = alarm?.soundName ?: "Default alarm"
                gradual = false; rampSec = 0; vibrate = true; canSnooze = false
            }
            else -> {
                title = alarm?.label?.ifBlank { null } ?: "Alarm"
                soundUri = alarm?.soundUri; soundName = alarm?.soundName ?: "Default alarm"
                gradual = alarm?.gradual ?: false; rampSec = alarm?.rampSeconds ?: 60
                vibrate = alarm?.vibrate ?: true; canSnooze = alarm != null && WakeRules.canSnooze(alarm)
                if (alarm != null) {
                    booster = alarm.booster; level = alarm.boosterLevel; rounds = alarm.boosterRounds
                    // A fresh ring (not a snooze) starts the clock for the wake streak.
                    if (kind == Scheduler.KIND_ALARM) {
                        Store.upsertAlarm(alarm.copy(snoozesUsed = 0, ringStartedAt = System.currentTimeMillis()))
                    }
                }
            }
        }
        val fresh = Store.alarm(id)
        val r = Ringing(
            kind, id, title, soundName, if (gradual) 0f else 1f, canSnooze, alarm?.snoozeMinutes ?: 10, gradual,
            booster, level, rounds, fresh?.let { WakeRules.snoozesLeft(it) } ?: Int.MAX_VALUE,
        )
        quietUntil = 0L
        _ringing.value = r

        val n = buildNotification(r)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIF_ID, n, type)

        val pm = getSystemService(PowerManager::class.java)
        val stopAfter = when {
            r.isCheck -> WakeRules.STILL_UP_ANSWER_MS
            r.needsBooster -> AUTO_STOP_BOOSTER_MS
            else -> AUTO_STOP_MS
        }
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dawnhawk:ring").apply { acquire(stopAfter + 5_000) }

        takeFocus()
        currentVolume = if (r.isCheck) 0.35f else if (gradual) 0.02f else 1f
        val radioUrl = RadioAlarm.url(soundUri)
        if (radioUrl != null) {
            com.adamglassner.larksong.radio.Radio.stop() // the alarm's own player takes over
            startRadio(radioUrl)
        } else {
            startPlayer(soundUri, currentVolume)
        }
        if (vibrate) startVibration()
        if (gradual) {
            rampStart = System.currentTimeMillis()
            rampMs = rampSec.coerceAtLeast(5) * 1000L
            handler.post(rampTick)
        }
        handler.post(quietTick)
        handler.postDelayed(autoStop, stopAfter)

        try {
            startActivity(Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // Background start blocked: the full-screen notification takes over.
        }
    }

    private val rampTick = object : Runnable {
        override fun run() {
            val frac = ((System.currentTimeMillis() - rampStart).toFloat() / rampMs).coerceIn(0f, 1f)
            val vol = (frac * frac).coerceAtLeast(0.02f)
            currentVolume = vol
            applyVolume()
            _ringing.value = _ringing.value?.copy(volume = frac)
            if (frac < 1f) handler.postDelayed(this, 200)
        }
    }

    private fun applyVolume() {
        val vol = if (System.currentTimeMillis() < quietUntil) minOf(currentVolume, 0.12f) else currentVolume
        runCatching { player?.setVolume(vol, vol) }
        runCatching { radioPlayer?.volume = vol }
    }

    private var lastQuiet = false
    private val quietTick = object : Runnable {
        override fun run() {
            val q = System.currentTimeMillis() < quietUntil
            if (q != lastQuiet) { lastQuiet = q; applyVolume() }
            handler.postDelayed(this, 250)
        }
    }

    /** Nobody answered: a missed morning for the streak, and a missed "Still up?" rings the alarm again. */
    private val autoStop = Runnable {
        val r = _ringing.value
        val a = r?.let { Store.alarm(it.id) }
        if (r != null && a != null) {
            when (r.kind) {
                Scheduler.KIND_ALARM, Scheduler.KIND_SNOOZE -> {
                    if (a.streak) Store.recordWake(WakeRules.epochDay(a.ringStartedAt.takeIf { it > 0 } ?: System.currentTimeMillis()), false)
                    Store.upsertAlarm(a.copy(snoozesUsed = 0))
                }
                Scheduler.KIND_CHECK -> {
                    if (a.streak) Store.recordWake(WakeRules.epochDay(a.ringStartedAt.takeIf { it > 0 } ?: System.currentTimeMillis()), false, overwrite = true)
                    stopPlayback()
                    ring(Intent(this, AlarmService::class.java).putExtra(Scheduler.EXTRA_KIND, Scheduler.KIND_SNOOZE).putExtra(Scheduler.EXTRA_ID, a.id))
                    return@Runnable
                }
            }
        }
        finish()
    }

    /** Dismissed by you: scores the wake streak and books the "Still up?" check. */
    private fun dismissed(r: Ringing) {
        if (r.kind != Scheduler.KIND_ALARM && r.kind != Scheduler.KIND_SNOOZE) return
        val a = Store.alarm(r.id) ?: return
        val now = System.currentTimeMillis()
        if (a.streak) {
            val start = a.ringStartedAt.takeIf { it > 0 } ?: now
            Store.recordWake(WakeRules.epochDay(start), now - start <= WakeRules.ON_TIME_MS)
        }
        Store.upsertAlarm(a.copy(snoozesUsed = 0))
        if (a.stillUp) Scheduler.scheduleCheck(this, a.id, now + WakeRules.STILL_UP_DELAY_MS)
    }

    /**
     * Wake to the radio: plays the station on the alarm volume. If it can't start within
     * [RadioAlarm.START_TIMEOUT_MS] (no internet, station down) or stops later, the alarm
     * falls back to the regular alarm sound so it still wakes you.
     */
    private fun startRadio(url: String) {
        val attrs = androidx.media3.common.AudioAttributes.Builder()
            .setUsage(androidx.media3.common.C.USAGE_ALARM)
            .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        try {
            val p = androidx.media3.exoplayer.ExoPlayer.Builder(this).build()
            p.setAudioAttributes(attrs, false)
            p.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlayerError(error: androidx.media3.common.PlaybackException) = fallbackToTone()
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == androidx.media3.common.Player.STATE_ENDED) fallbackToTone()
                }
            })
            p.setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
            p.volume = currentVolume
            p.prepare()
            p.play()
            radioPlayer = p
            handler.postDelayed(radioWatchdog, RadioAlarm.START_TIMEOUT_MS)
        } catch (_: Exception) {
            fallbackToTone()
        }
    }

    private val radioWatchdog = Runnable { if (radioPlayer?.isPlaying != true) fallbackToTone() }

    private fun fallbackToTone() {
        handler.removeCallbacks(radioWatchdog)
        radioPlayer?.let { runCatching { it.release() } }
        radioPlayer = null
        if (_ringing.value != null && player == null) startPlayer(null, currentVolume)
    }

    private fun startPlayer(uriString: String?, startVolume: Float) {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val candidates = listOfNotNull(
            uriString?.let { Uri.parse(it) },
            // DawnHawk's own alarm sound: the default, and the fallback if a chosen sound is gone.
            Uri.parse("android.resource://$packageName/${R.raw.dawnhawk_alarm}"),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        )
        for (uri in candidates) {
            try {
                val mp = MediaPlayer()
                mp.setAudioAttributes(attrs)
                mp.setDataSource(this, uri)
                mp.isLooping = true
                mp.prepare()
                mp.setVolume(startVolume, startVolume)
                mp.start()
                player = mp
                return
            } catch (_: Exception) {
                // try the next sound
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            getSystemService(Vibrator::class.java)
        }
        vibrator = v
        runCatching { v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 700), 0)) }
    }

    private fun buildNotification(r: Ringing): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val full = PendingIntent.getActivity(this, 10, Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flags)
        val stop = PendingIntent.getService(this, 11, Intent(this, AlarmService::class.java).setAction(ACTION_STOP), flags)
        val snooze = PendingIntent.getService(this, 12, Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE), flags)
        val now = LocalTime.now()
        val b = NotificationCompat.Builder(this, DawnHawkApp.CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(r.title)
            .setContentText(formatTime(now.hour, now.minute, Store.settings.value.use24h))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
        if (r.canSnooze) b.addAction(0, "Snooze ${r.snoozeMinutes} min", snooze)
        when {
            // A Brain Booster has to be solved on the alarm screen, so there's no shortcut here.
            r.needsBooster && r.kind != Scheduler.KIND_PREVIEW -> b.setContentText("Open DawnHawk and finish your Brain Booster to dismiss")
            r.isCheck -> b.addAction(0, "I'm up", stop)
            else -> b.addAction(0, if (r.kind == Scheduler.KIND_TIMER) "Stop" else "Dismiss", stop)
        }
        return b.build()
    }

    private fun stopPlayback() {
        handler.removeCallbacks(rampTick)
        handler.removeCallbacks(quietTick)
        handler.removeCallbacks(autoStop)
        handler.removeCallbacks(radioWatchdog)
        runCatching { radioPlayer?.release() }
        radioPlayer = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        dropFocus()
    }

    private fun finish() {
        stopPlayback()
        _ringing.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopPlayback()
        _ringing.value = null
        super.onDestroy()
    }
}
