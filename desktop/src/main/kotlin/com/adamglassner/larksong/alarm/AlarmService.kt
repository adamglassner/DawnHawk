package com.adamglassner.larksong.alarm

import com.adamglassner.larksong.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Plays a ringing alarm or timer and exposes its state to the ring window. */
object AlarmService {

    data class Ringing(
        val kind: String,
        val id: Int,
        val title: String,
        val soundName: String,
        val volume: Float,
        val canSnooze: Boolean,
        val snoozeMinutes: Int,
        val gradual: Boolean,
        val startedAt: Long = System.currentTimeMillis(),
        /** A BoosterKind name: what has to be done before Dismiss works. */
        val booster: String = "OFF",
        val boosterLevel: Int = 1,
        val boosterRounds: Int = 1,
        val snoozesLeft: Int = Int.MAX_VALUE,
    ) {
        val needsBooster get() = BoosterKind.of(booster) != BoosterKind.OFF
        val isCheck get() = kind == Scheduler.KIND_CHECK
    }

    data class Preview(
        val soundPath: String?, val soundName: String, val gradual: Boolean, val rampSeconds: Int, val label: String,
        val booster: String = "OFF", val boosterLevel: Int = 1, val boosterRounds: Int = 1,
    )

    private const val AUTO_STOP_MS = 10 * 60_000L
    /** Solving a Brain Booster gets longer before the alarm gives up. */
    private const val AUTO_STOP_BOOSTER_MS = 30 * 60_000L
    /** While you work on a booster the alarm goes quiet, then comes back if you stop. */
    private const val QUIET_MS = 20_000L
    @Volatile private var quietUntil = 0L

    /** Called on every click or key while solving a booster. */
    fun quiet() { quietUntil = System.currentTimeMillis() + QUIET_MS }

    /** True while the ring window shows a Brain Booster (it grows to fit). */
    val solving = MutableStateFlow(false)

    private val _ringing = MutableStateFlow<Ringing?>(null)
    val ringing: StateFlow<Ringing?> = _ringing.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var player: LoopPlayer? = null
    private var job: Job? = null
    @Volatile private var volume = 1f
    @Volatile private var usingRadio = false
    private var radioVolumeBefore = -1f

    @Synchronized
    fun ring(kind: String, id: Int, preview: Preview? = null) {
        stopPlayback()
        com.adamglassner.larksong.radio.Radio.stop() // the alarm takes over from the radio
        if (preview == null) com.adamglassner.larksong.sleep.SleepSounds.stop()
        val settings = Store.settings.value
        val alarm = Store.alarm(id)
        val title: String
        val sound: String?
        val soundName: String
        val gradual: Boolean
        val rampSec: Int
        val canSnooze: Boolean
        var booster = "OFF"
        var level = 1
        var rounds = 1
        when {
            kind == Scheduler.KIND_TIMER -> {
                title = "Time's up"; sound = settings.timerSoundUri; soundName = settings.timerSoundName
                gradual = false; rampSec = 0; canSnooze = false
            }
            preview != null -> {
                title = preview.label.ifBlank { "Alarm preview" }; sound = preview.soundPath; soundName = preview.soundName
                gradual = preview.gradual; rampSec = preview.rampSeconds; canSnooze = false
                booster = preview.booster; level = preview.boosterLevel; rounds = preview.boosterRounds
            }
            kind == Scheduler.KIND_CHECK -> {
                // "Still up?": a softer ring that only needs a click.
                title = "Still up?"; sound = alarm?.soundUri; soundName = alarm?.soundName ?: "Default alarm"
                gradual = false; rampSec = 0; canSnooze = false
            }
            else -> {
                title = alarm?.label?.ifBlank { null } ?: "Alarm"; sound = alarm?.soundUri; soundName = alarm?.soundName ?: "Default alarm"
                gradual = alarm?.gradual ?: false; rampSec = alarm?.rampSeconds ?: 60
                canSnooze = alarm != null && WakeRules.canSnooze(alarm)
                if (alarm != null) {
                    booster = alarm.booster; level = alarm.boosterLevel; rounds = alarm.boosterRounds
                    // A fresh ring (not a snooze) starts the clock for the wake streak.
                    if (kind == Scheduler.KIND_ALARM) Store.upsertAlarm(alarm.copy(snoozesUsed = 0, ringStartedAt = System.currentTimeMillis()))
                }
            }
        }
        val baseVolume = if (kind == Scheduler.KIND_CHECK) 0.35f else 1f
        volume = if (gradual) 0.03f else baseVolume
        quietUntil = 0L
        solving.value = false
        val fresh = Store.alarm(id)
        val ring = Ringing(
            kind, id, title, soundName, if (gradual) 0f else 1f, canSnooze, alarm?.snoozeMinutes ?: 10, gradual,
            booster = booster, boosterLevel = level, boosterRounds = rounds,
            snoozesLeft = fresh?.let { WakeRules.snoozesLeft(it) } ?: Int.MAX_VALUE,
        )
        _ringing.value = ring
        val stopAfter = when {
            ring.isCheck -> WakeRules.STILL_UP_ANSWER_MS
            ring.needsBooster -> AUTO_STOP_BOOSTER_MS
            else -> AUTO_STOP_MS
        }

        val radioUrl = RadioAlarm.url(sound)
        job = scope.launch {
            fun startTone(path: String?) {
                val p = LoopPlayer(Audio.load(path)) { heard() }
                synchronized(this@AlarmService) {
                    if (!isActive) return
                    player = p
                    p.start()
                }
            }
            if (radioUrl != null) {
                // Wake to the radio, through the radio player at the alarm's volume.
                val radio = com.adamglassner.larksong.radio.Radio
                radioVolumeBefore = radio.state.value.volume
                radio.setVolume(volume)
                radio.play(com.adamglassner.larksong.data.Station(uuid = "", name = soundName.removePrefix("Radio: "), url = radioUrl))
                usingRadio = true
            } else {
                startTone(sound)
            }
            val start = System.currentTimeMillis()
            val rampMs = rampSec.coerceAtLeast(5) * 1000L
            while (true) {
                val elapsed = System.currentTimeMillis() - start
                if (gradual) {
                    val frac = (elapsed.toFloat() / rampMs).coerceIn(0f, 1f)
                    volume = maxOf(0.03f, frac)
                    _ringing.value = _ringing.value?.copy(volume = frac)
                }
                if (usingRadio) {
                    val r = com.adamglassner.larksong.radio.Radio.state.value
                    val failed = r.error != null || (!r.playing && elapsed > RadioAlarm.START_TIMEOUT_MS)
                    if (failed) {
                        // The station didn't start (no internet, station down): ring normally instead.
                        stopRadio()
                        startTone(null)
                    } else {
                        com.adamglassner.larksong.radio.Radio.setVolume(heard())
                    }
                }
                if (elapsed > stopAfter) { timedOut(ring); break }
                delay(200)
            }
        }
    }

    /** The volume you actually hear: low while you work on a booster. */
    private fun heard(): Float = if (System.currentTimeMillis() < quietUntil) minOf(volume, 0.12f) else volume

    fun snooze() {
        val r = _ringing.value
        if (r != null && r.canSnooze) Store.alarm(r.id)?.let { a ->
            if (WakeRules.canSnooze(a)) {
                Store.upsertAlarm(a.copy(snoozesUsed = a.snoozesUsed + 1))
                Scheduler.snooze(a)
            }
        }
        stop()
    }

    /** Dismiss (after any Brain Booster): scores the wake streak and books the "Still up?" check. */
    fun dismiss() {
        val r = _ringing.value
        if (r != null && (r.kind == Scheduler.KIND_ALARM || r.kind == Scheduler.KIND_SNOOZE)) {
            Store.alarm(r.id)?.let { a ->
                val now = System.currentTimeMillis()
                if (a.streak) {
                    val start = a.ringStartedAt.takeIf { it > 0 } ?: now
                    Store.recordWake(WakeRules.epochDay(start), now - start <= WakeRules.ON_TIME_MS)
                }
                Store.upsertAlarm(a.copy(snoozesUsed = 0))
                if (a.stillUp) Scheduler.scheduleCheck(a.id, now + WakeRules.STILL_UP_DELAY_MS)
            }
        }
        stop()
    }

    /** Nobody answered: a missed morning for the streak, and a missed "Still up?" rings the alarm again. */
    private fun timedOut(r: Ringing) {
        val a = Store.alarm(r.id)
        if (a != null) {
            val day = WakeRules.epochDay(a.ringStartedAt.takeIf { it > 0 } ?: System.currentTimeMillis())
            when (r.kind) {
                Scheduler.KIND_ALARM, Scheduler.KIND_SNOOZE -> {
                    if (a.streak) Store.recordWake(day, false)
                    Store.upsertAlarm(a.copy(snoozesUsed = 0))
                }
                Scheduler.KIND_CHECK -> {
                    if (a.streak) Store.recordWake(day, false, overwrite = true)
                    scope.launch { ring(Scheduler.KIND_SNOOZE, a.id) }
                    return
                }
            }
        }
        stop()
    }

    @Synchronized
    fun stop() {
        stopPlayback()
        solving.value = false
        _ringing.value = null
    }

    @Synchronized
    private fun stopPlayback() {
        job?.cancel()
        job = null
        player?.stop()
        player = null
        stopRadio()
    }

    private fun stopRadio() {
        if (!usingRadio) return
        usingRadio = false
        com.adamglassner.larksong.radio.Radio.stop()
        if (radioVolumeBefore >= 0f) com.adamglassner.larksong.radio.Radio.setVolume(radioVolumeBefore)
        radioVolumeBefore = -1f
    }
}
