package com.adamglassner.larksong.data

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

enum class ClockStyle { DAWNHAWK, DAWN, DUSK, STOCK, MODERN, COLORS, RETRO, RADIO, TERMINAL, CLASSIC }
enum class ThemeMode { DARK, LIGHT, SYSTEM }

/** Days use java.time.DayOfWeek numbering: 1 = Monday … 7 = Sunday. */
data class Alarm(
    val id: Int,
    val hour: Int = 7,
    val minute: Int = 0,
    val days: Set<Int> = emptySet(),
    val label: String = "",
    val enabled: Boolean = true,
    val soundUri: String? = null,
    val soundName: String = "Default alarm",
    val vibrate: Boolean = true,
    val gradual: Boolean = true,
    val rampSeconds: Int = 60,
    val snoozeMinutes: Int = 10,
    /** The ring at this time (epoch ms) was dismissed ahead of time; the alarm next rings after it. */
    val skipUntil: Long = 0L,
    /** Brain Booster to solve before Dismiss works: a BoosterKind name ("OFF" for none). */
    val booster: String = "OFF",
    /** 0 = easy, 1 = normal, 2 = hard. */
    val boosterLevel: Int = 1,
    /** How many boosters in a row. */
    val boosterRounds: Int = 1,
    /** Most snoozes allowed per ring: -1 = no limit, 0 = no snoozing. */
    val snoozeLimit: Int = -1,
    /** A few minutes after Dismiss, ask "Still up?" and ring again if there's no answer. */
    val stillUp: Boolean = false,
    /** Counts toward the wake streak. */
    val streak: Boolean = false,
    /** Locks the alarm (no turning off, editing, deleting or dismissing early) this many hours before it rings; 0 = never. */
    val lockHours: Int = 0,
    // Bookkeeping for the current ring.
    val snoozesUsed: Int = 0,
    val ringStartedAt: Long = 0L,
)

/** One morning in the wake streak: [day] is an epoch day, [won] is true when you got up on time. */
data class WakeDay(val day: Long, val won: Boolean)

data class StreakStats(val current: Int, val best: Int, val wins: Int, val misses: Int, /** The last 14 days, oldest first: true = up on time, false = missed, null = no tracked alarm. */ val recent: List<Boolean?>)

/** Streak milestones, in days. */
val STREAK_MILESTONES = listOf(3, 7, 14, 30, 60, 100, 365)

data class City(val name: String, val region: String, val lat: Double, val lon: Double)

/** A live radio station from the Radio Browser directory. */
data class Station(
    val uuid: String,
    val name: String,
    val url: String,
    val country: String = "",
    val countryCode: String = "",
    val tags: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val favicon: String = "",
)

const val PRESET_COUNT = 6

data class Bedtime(
    val enabled: Boolean = false,
    val bedHour: Int = 23,
    val bedMinute: Int = 0,
    val wakeHour: Int = 6,
    val wakeMinute: Int = 30,
    val remindMinutes: Int = 30,
    val days: Set<Int> = setOf(7, 1, 2, 3, 4),
    val linkAlarm: Boolean = false,
    val linkedAlarmId: Int = 0,
)

data class Settings(
    val style: ClockStyle = ClockStyle.DAWNHAWK,
    val mode: ThemeMode = ThemeMode.SYSTEM,
    val use24h: Boolean = false,
    val showSeconds: Boolean = true,
    val celsius: Boolean = false,
    val useGps: Boolean = true,
    val cities: List<City> = emptyList(),
    val worldZones: List<String> = listOf("Europe/London", "Asia/Tokyo"),
    val timerSoundUri: String? = null,
    val timerSoundName: String = "Default alarm",
    val bedtime: Bedtime = Bedtime(),
    val radioStation: Station? = null,
    val radioPresets: List<Station?> = List(PRESET_COUNT) { null },
    val radioCountry: String = "",
    /** The SEEK button's style: a SeekMode name. */
    val radioSeek: String = "ANYWHERE",
    val sleepSound: String = "RAIN",
    val sleepMinutes: Int = 30,
    val sleepVolume: Float = 0.6f,
)

data class TimerState(
    val totalMs: Long = 5 * 60_000L,
    val remainingMs: Long = 5 * 60_000L,
    val endAt: Long = 0L, // 0 = not running
)

data class StopwatchState(
    val baseMs: Long = 0L,
    val startedAt: Long = 0L, // 0 = not running
    val laps: List<Long> = emptyList(), // lap split durations, newest first
) {
    fun elapsed(now: Long): Long = baseMs + if (startedAt > 0) now - startedAt else 0
}

object Store {
    private lateinit var prefs: SharedPreferences

    private val _alarms = MutableStateFlow<List<Alarm>>(emptyList())
    val alarms: StateFlow<List<Alarm>> = _alarms.asStateFlow()

    private val _settings = MutableStateFlow(Settings())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private val _timer = MutableStateFlow(TimerState())
    val timer: StateFlow<TimerState> = _timer.asStateFlow()

    private val _stopwatch = MutableStateFlow(StopwatchState())
    val stopwatch: StateFlow<StopwatchState> = _stopwatch.asStateFlow()

    private val _wakeLog = MutableStateFlow<List<WakeDay>>(emptyList())
    /** Wake streak history, oldest first. */
    val wakeLog: StateFlow<List<WakeDay>> = _wakeLog.asStateFlow()

    @Volatile private var loaded = false

    @Synchronized
    fun init(dir: File) {
        if (loaded) return
        prefs = SharedPreferences(File(dir, "dawnhawk.json"))
        _alarms.value = runCatching { parseAlarms(prefs.getString("alarms", null)) }.getOrDefault(emptyList())
        _settings.value = runCatching { parseSettings(prefs.getString("settings", null)) }.getOrDefault(Settings())
        _timer.value = runCatching { parseTimer(prefs.getString("timer", null)) }.getOrDefault(TimerState())
        _stopwatch.value = runCatching { parseStopwatch(prefs.getString("stopwatch", null)) }.getOrDefault(StopwatchState())
        _wakeLog.value = runCatching { parseWakeLog(prefs.getString("wakeLog", null)) }.getOrDefault(emptyList())
        loaded = true
    }

    fun alarm(id: Int): Alarm? = _alarms.value.firstOrNull { it.id == id }

    fun nextAlarmId(): Int = (_alarms.value.maxOfOrNull { it.id } ?: 0) + 1

    fun upsertAlarm(alarm: Alarm) {
        val list = _alarms.value.toMutableList()
        val i = list.indexOfFirst { it.id == alarm.id }
        if (i >= 0) list[i] = alarm else list.add(alarm)
        list.sortWith(compareBy({ it.hour }, { it.minute }))
        _alarms.value = list
        prefs.edit().putString("alarms", alarmsJson(list)).apply()
    }

    fun deleteAlarm(id: Int) {
        val list = _alarms.value.filter { it.id != id }
        _alarms.value = list
        prefs.edit().putString("alarms", alarmsJson(list)).apply()
    }

    /**
     * Records a morning for the wake streak. The first result for a day stands, unless [overwrite]
     * (a missed "Still up?" check turns a win into a miss).
     */
    @Synchronized
    fun recordWake(day: Long, won: Boolean, overwrite: Boolean = false) {
        val list = _wakeLog.value.toMutableList()
        val i = list.indexOfFirst { it.day == day }
        if (i >= 0) {
            if (!overwrite || list[i].won == won) return
            list[i] = WakeDay(day, won)
        } else {
            list.add(WakeDay(day, won))
        }
        list.sortBy { it.day }
        val kept = list.takeLast(800)
        _wakeLog.value = kept
        prefs.edit().putString("wakeLog", JSONArray().apply {
            kept.forEach { put(JSONObject().apply { put("d", it.day); put("w", it.won) }) }
        }.toString()).apply()
    }

    fun clearWakeLog() {
        _wakeLog.value = emptyList()
        prefs.edit().putString("wakeLog", "[]").apply()
    }

    private fun parseWakeLog(s: String?): List<WakeDay> {
        if (s.isNullOrEmpty()) return emptyList()
        val a = JSONArray(s)
        return (0 until a.length()).map { val o = a.getJSONObject(it); WakeDay(o.getLong("d"), o.getBoolean("w")) }.sortedBy { it.day }
    }

    fun updateSettings(f: (Settings) -> Settings) {
        val s = f(_settings.value)
        _settings.value = s
        prefs.edit().putString("settings", settingsJson(s)).apply()
    }

    fun setTimer(t: TimerState) {
        _timer.value = t
        prefs.edit().putString("timer", JSONObject().apply {
            put("total", t.totalMs); put("remaining", t.remainingMs); put("endAt", t.endAt)
        }.toString()).apply()
    }

    fun setStopwatch(s: StopwatchState) {
        _stopwatch.value = s
        prefs.edit().putString("stopwatch", JSONObject().apply {
            put("base", s.baseMs); put("startedAt", s.startedAt)
            put("laps", JSONArray().apply { s.laps.forEach { put(it) } })
        }.toString()).apply()
    }

    // ---------- backup & restore ----------
    // A .json file shared with DawnHawk Classic, so alarms can move between devices.

    /** Everything worth keeping: alarms, bedtime and world clocks. */
    fun exportBackup(appName: String): String = JSONObject().apply {
        put("format", "dawnhawk-backup")
        put("version", 1)
        put("app", appName)
        put("alarms", JSONArray(alarmsJson(_alarms.value)))
        put("bedtime", JSONObject(settingsJson(_settings.value)).getJSONObject("bedtime"))
        put("worldZones", JSONArray().apply { _settings.value.worldZones.forEach { put(it) } })
    }.toString(2)

    /** Counts the alarms in a backup, or returns -1 if the text isn't a DawnHawk backup. */
    fun backupAlarmCount(text: String): Int = runCatching {
        JSONObject(text).getJSONArray("alarms").length()
    }.getOrDefault(-1)

    /**
     * Restores a backup. [replace] swaps out the current alarms (and bedtime and world clocks);
     * otherwise the backup's alarms are added. Returns how many alarms were added.
     */
    fun importBackup(text: String, replace: Boolean): Int {
        val o = JSONObject(text)
        val incoming = parseAlarms(o.getJSONArray("alarms").toString())
        val keep = if (replace) emptyList() else _alarms.value
        var nextId = (keep.maxOfOrNull { it.id } ?: 0) + 1
        val added = incoming.map { a ->
            a.copy(
                id = nextId++,
                hour = a.hour.coerceIn(0, 23),
                minute = a.minute.coerceIn(0, 59),
                snoozeMinutes = a.snoozeMinutes.coerceIn(1, 60),
            )
        }
        val list = (keep + added).sortedWith(compareBy({ it.hour }, { it.minute }))
        _alarms.value = list
        prefs.edit().putString("alarms", alarmsJson(list)).apply()
        if (replace) {
            val b = o.optJSONObject("bedtime")
            val zones = o.optJSONArray("worldZones")
            updateSettings { s ->
                var n = s
                if (b != null) {
                    n = n.copy(
                        bedtime = Bedtime(
                            enabled = b.optBoolean("enabled", false),
                            bedHour = b.optInt("bedHour", 23).coerceIn(0, 23), bedMinute = b.optInt("bedMinute", 0).coerceIn(0, 59),
                            wakeHour = b.optInt("wakeHour", 6).coerceIn(0, 23), wakeMinute = b.optInt("wakeMinute", 30).coerceIn(0, 59),
                            remindMinutes = b.optInt("remind", 30),
                            days = b.optJSONArray("days")?.let { parseDays(it) } ?: Bedtime().days,
                            linkAlarm = false,
                            linkedAlarmId = 0,
                        ),
                    )
                }
                if (zones != null && zones.length() > 0) {
                    n = n.copy(worldZones = (0 until zones.length()).map { zones.getString(it) })
                }
                n
            }
        }
        return added.size
    }

    // ---------- JSON ----------

    private fun daysJson(days: Set<Int>) = JSONArray().apply { days.sorted().forEach { put(it) } }
    private fun parseDays(a: JSONArray?): Set<Int> {
        if (a == null) return emptySet()
        return (0 until a.length()).map { a.getInt(it) }.toSet()
    }

    private fun alarmsJson(list: List<Alarm>): String = JSONArray().apply {
        list.forEach { a ->
            put(JSONObject().apply {
                put("id", a.id); put("hour", a.hour); put("minute", a.minute)
                put("days", daysJson(a.days)); put("label", a.label); put("enabled", a.enabled)
                put("soundUri", a.soundUri ?: ""); put("soundName", a.soundName)
                put("vibrate", a.vibrate); put("gradual", a.gradual)
                put("ramp", a.rampSeconds); put("snooze", a.snoozeMinutes)
                if (a.skipUntil > System.currentTimeMillis()) put("skipUntil", a.skipUntil)
                put("booster", a.booster); put("boosterLevel", a.boosterLevel); put("boosterRounds", a.boosterRounds)
                put("snoozeLimit", a.snoozeLimit); put("stillUp", a.stillUp); put("streak", a.streak); put("lockHours", a.lockHours)
                if (a.snoozesUsed > 0) put("snoozesUsed", a.snoozesUsed)
                if (a.ringStartedAt > 0) put("ringStartedAt", a.ringStartedAt)
            })
        }
    }.toString()

    private fun parseAlarms(s: String?): List<Alarm> {
        if (s.isNullOrEmpty()) return emptyList()
        val a = JSONArray(s)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Alarm(
                id = o.getInt("id"),
                hour = o.optInt("hour", 7),
                minute = o.optInt("minute", 0),
                days = parseDays(o.optJSONArray("days")),
                label = o.optString("label", ""),
                enabled = o.optBoolean("enabled", true),
                soundUri = o.optString("soundUri", "").ifEmpty { null },
                soundName = o.optString("soundName", "Default alarm"),
                vibrate = o.optBoolean("vibrate", true),
                gradual = o.optBoolean("gradual", true),
                rampSeconds = o.optInt("ramp", 60),
                snoozeMinutes = o.optInt("snooze", 10),
                skipUntil = o.optLong("skipUntil", 0L),
                booster = o.optString("booster", "OFF"),
                boosterLevel = o.optInt("boosterLevel", 1).coerceIn(0, 2),
                boosterRounds = o.optInt("boosterRounds", 1).coerceIn(1, 5),
                snoozeLimit = o.optInt("snoozeLimit", -1),
                stillUp = o.optBoolean("stillUp", false),
                streak = o.optBoolean("streak", false),
                lockHours = o.optInt("lockHours", 0).coerceIn(0, 24),
                snoozesUsed = o.optInt("snoozesUsed", 0),
                ringStartedAt = o.optLong("ringStartedAt", 0L),
            )
        }
    }

    private fun settingsJson(s: Settings): String = JSONObject().apply {
        put("style", s.style.name); put("mode", s.mode.name)
        put("use24h", s.use24h); put("showSeconds", s.showSeconds); put("celsius", s.celsius)
        put("useGps", s.useGps)
        put("cities", JSONArray().apply {
            s.cities.forEach { c ->
                put(JSONObject().apply { put("name", c.name); put("region", c.region); put("lat", c.lat); put("lon", c.lon) })
            }
        })
        put("zones", JSONArray().apply { s.worldZones.forEach { put(it) } })
        put("timerSoundUri", s.timerSoundUri ?: ""); put("timerSoundName", s.timerSoundName)
        val b = s.bedtime
        put("bedtime", JSONObject().apply {
            put("enabled", b.enabled); put("bedHour", b.bedHour); put("bedMinute", b.bedMinute)
            put("wakeHour", b.wakeHour); put("wakeMinute", b.wakeMinute); put("remind", b.remindMinutes)
            put("days", daysJson(b.days)); put("link", b.linkAlarm); put("linkedId", b.linkedAlarmId)
        })
        s.radioStation?.let { put("radioStation", stationJson(it)) }
        put("radioPresets", JSONArray().apply { s.radioPresets.forEach { st -> put(st?.let { stationJson(it) } ?: JSONObject.NULL) } })
        put("radioCountry", s.radioCountry)
        put("radioSeek", s.radioSeek)
        put("sleepSound", s.sleepSound)
        put("sleepMinutes", s.sleepMinutes)
        put("sleepVolume", s.sleepVolume.toDouble())
    }.toString()

    fun stationJson(st: Station): JSONObject = JSONObject().apply {
        put("uuid", st.uuid); put("name", st.name); put("url", st.url); put("country", st.country)
        put("countryCode", st.countryCode); put("tags", st.tags); put("codec", st.codec)
        put("bitrate", st.bitrate); put("favicon", st.favicon)
    }

    fun parseStation(o: JSONObject?): Station? {
        if (o == null || !o.has("url")) return null
        return Station(
            o.optString("uuid"), o.optString("name"), o.optString("url"), o.optString("country"),
            o.optString("countryCode"), o.optString("tags"), o.optString("codec"), o.optInt("bitrate"), o.optString("favicon"),
        )
    }

    private fun parseSettings(s: String?): Settings {
        if (s.isNullOrEmpty()) return Settings()
        val o = JSONObject(s)
        val citiesA = o.optJSONArray("cities") ?: JSONArray()
        val zonesA = o.optJSONArray("zones")
        val b = o.optJSONObject("bedtime") ?: JSONObject()
        return Settings(
            style = runCatching { ClockStyle.valueOf(o.optString("style")) }.getOrDefault(ClockStyle.DAWNHAWK),
            mode = runCatching { ThemeMode.valueOf(o.optString("mode")) }.getOrDefault(ThemeMode.SYSTEM),
            use24h = o.optBoolean("use24h", false),
            showSeconds = o.optBoolean("showSeconds", true),
            celsius = o.optBoolean("celsius", false),
            useGps = o.optBoolean("useGps", true),
            cities = (0 until citiesA.length()).map { i ->
                val c = citiesA.getJSONObject(i)
                City(c.optString("name"), c.optString("region"), c.optDouble("lat"), c.optDouble("lon"))
            },
            worldZones = if (zonesA == null) Settings().worldZones else (0 until zonesA.length()).map { zonesA.getString(it) },
            timerSoundUri = o.optString("timerSoundUri", "").ifEmpty { null },
            timerSoundName = o.optString("timerSoundName", "Default alarm"),
            bedtime = Bedtime(
                enabled = b.optBoolean("enabled", false),
                bedHour = b.optInt("bedHour", 23), bedMinute = b.optInt("bedMinute", 0),
                wakeHour = b.optInt("wakeHour", 6), wakeMinute = b.optInt("wakeMinute", 30),
                remindMinutes = b.optInt("remind", 30),
                days = b.optJSONArray("days")?.let { parseDays(it) } ?: Bedtime().days,
                linkAlarm = b.optBoolean("link", false),
                linkedAlarmId = b.optInt("linkedId", 0),
            ),
            radioStation = parseStation(o.optJSONObject("radioStation")),
            radioPresets = o.optJSONArray("radioPresets").let { a ->
                List(PRESET_COUNT) { i -> if (a != null && i < a.length()) parseStation(a.optJSONObject(i)) else null }
            },
            radioCountry = o.optString("radioCountry", ""),
            radioSeek = o.optString("radioSeek", "ANYWHERE"),
            sleepSound = o.optString("sleepSound", "RAIN"),
            sleepMinutes = o.optInt("sleepMinutes", 30),
            sleepVolume = o.optDouble("sleepVolume", 0.6).toFloat(),
        )
    }

    private fun parseTimer(s: String?): TimerState {
        if (s.isNullOrEmpty()) return TimerState()
        val o = JSONObject(s)
        return TimerState(o.optLong("total", 300_000L), o.optLong("remaining", 300_000L), o.optLong("endAt", 0L))
    }

    private fun parseStopwatch(s: String?): StopwatchState {
        if (s.isNullOrEmpty()) return StopwatchState()
        val o = JSONObject(s)
        val laps = o.optJSONArray("laps") ?: JSONArray()
        return StopwatchState(o.optLong("base", 0L), o.optLong("startedAt", 0L), (0 until laps.length()).map { laps.getLong(it) })
    }
}

/** A tiny stand-in for Android's SharedPreferences, kept in one JSON file. */
class SharedPreferences(private val file: File) {
    private val values: JSONObject = runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject())

    @Synchronized
    fun getString(key: String, default: String?): String? = if (values.has(key)) values.optString(key) else default

    fun edit() = Editor()

    inner class Editor {
        private val pending = mutableMapOf<String, String>()
        fun putString(key: String, value: String): Editor { pending[key] = value; return this }
        fun apply() = write(pending)
    }

    @Synchronized
    private fun write(changes: Map<String, String>) {
        changes.forEach { (k, v) -> values.put(k, v) }
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(values.toString(2))
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}

/** Current and best streaks, totals and the last two weeks of the wake log. */
fun streakStats(log: List<WakeDay>, today: Long = java.time.LocalDate.now().toEpochDay()): StreakStats {
    var best = 0
    var run = 0
    log.forEach { d -> run = if (d.won) run + 1 else 0; if (run > best) best = run }
    // A missed day breaks the streak; days with no tracked alarm (weekends off, say) don't.
    var current = 0
    for (d in log.asReversed()) { if (d.won) current++ else break }
    val byDay = log.associateBy { it.day }
    val recent = (13 downTo 0).map { byDay[today - it]?.won }
    return StreakStats(current, best, log.count { it.won }, log.count { !it.won }, recent)
}
