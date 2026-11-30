package com.adamglassner.larksong.alarm

import com.adamglassner.larksong.data.Alarm
import kotlin.random.Random

// Shared by the Android and desktop apps (kept identical in both).

/** Brain Boosters: something to do before Dismiss works, so you're properly awake. */
enum class BoosterKind(val label: String, val blurb: String, val sensor: Boolean = false) {
    OFF("Off", "Dismiss straight away"),
    MATH("Quick math", "Work out a sum on the keypad"),
    WORD("Word untangle", "Put the scrambled letters back in order"),
    MEMORY("Light-up recall", "Watch tiles light up, then tap them in the same order"),
    CODE("Copy the code", "Type a random code exactly as shown"),
    TAPS("Catch the dots", "Tap the dots before they move"),
    SHAKE("Shake it", "Shake your phone until the bar fills", sensor = true),
    LIGHT("Lights on", "Turn on a light or open the curtains until it's bright enough", sensor = true),
    ;

    companion object {
        fun of(name: String?): BoosterKind = entries.firstOrNull { it.name == name } ?: OFF
    }
}

val BOOSTER_LEVELS = listOf("Easy", "Normal", "Hard")

object WakeRules {
    /** You're up on time if the alarm is dismissed within this long of when it first rang. */
    const val ON_TIME_MS = 15 * 60_000L

    /** How long after Dismiss the "Still up?" check comes. */
    const val STILL_UP_DELAY_MS = 5 * 60_000L

    /** How long the "Still up?" check waits for an answer before the alarm rings again. */
    const val STILL_UP_ANSWER_MS = 60_000L

    /** Locked: inside the lock window before the next ring, the alarm can't be weakened. */
    fun isLocked(a: Alarm, nextRing: Long, now: Long = System.currentTimeMillis()): Boolean =
        a.enabled && a.lockHours > 0 && a.skipUntil <= now && nextRing - now in 0..a.lockHours * 3_600_000L

    fun snoozesLeft(a: Alarm): Int = if (a.snoozeLimit < 0) Int.MAX_VALUE else (a.snoozeLimit - a.snoozesUsed).coerceAtLeast(0)

    fun canSnooze(a: Alarm): Boolean = snoozesLeft(a) > 0

    fun snoozeText(limit: Int): String = when {
        limit < 0 -> "No limit"
        limit == 0 -> "No snoozing"
        limit == 1 -> "1 snooze"
        else -> "$limit snoozes"
    }

    fun lockText(hours: Int): String = if (hours <= 0) "Off" else "$hours hr before"

    /** One line about the alarm's wake-up extras, for alarm lists ("" when there are none). */
    fun extrasText(a: Alarm): String = listOfNotNull(
        BoosterKind.of(a.booster).takeIf { it != BoosterKind.OFF }?.label,
        if (a.snoozeLimit == 0) "No snooze" else null,
        if (a.stillUp) "Still up? check" else null,
        if (a.streak) "Streak" else null,
        if (a.lockHours > 0) "Locks ${a.lockHours} hr ahead" else null,
    ).joinToString(" · ")

    fun epochDay(ms: Long): Long =
        java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay()
}

// ---------- booster puzzles (no UI) ----------

data class MathProblem(val text: String, val answer: Int)

object Puzzles {
    fun math(level: Int, r: Random = Random.Default): MathProblem = when (level) {
        0 -> { val a = r.nextInt(12, 60); val b = r.nextInt(3, 10); MathProblem("$a + $b", a + b) }
        1 -> {
            val a = r.nextInt(20, 90); val b = r.nextInt(11, 50); val c = r.nextInt(3, 20)
            MathProblem("$a + $b − $c", a + b - c)
        }
        else -> {
            val a = r.nextInt(12, 30); val b = r.nextInt(3, 10); val c = r.nextInt(11, 90)
            MathProblem("$a × $b + $c", a * b + c)
        }
    }

    private val WORDS = listOf(
        listOf("lamp", "frog", "milk", "jump", "coin", "duck", "rain", "bird", "cake", "wolf", "lime", "nest", "kite", "sock", "moon", "tree", "fish", "door", "hawk", "corn"),
        listOf("garden", "pencil", "rocket", "window", "castle", "basket", "orange", "breeze", "jacket", "kitten", "pillow", "candle", "button", "forest", "planet", "monkey", "bottle", "travel", "sunday", "muffin"),
        listOf("blanket", "morning", "chicken", "pancake", "sunrise", "volcano", "library", "giraffe", "lantern", "harvest", "dolphin", "rainbow", "kitchen", "compass", "popcorn", "teacher", "balloon", "journey", "thunder", "weekend"),
    )

    /** A word and its scrambled letters (never the word itself). */
    fun word(level: Int, r: Random = Random.Default): Pair<String, String> {
        val w = WORDS[level.coerceIn(0, 2)].random(r)
        var s: String
        do { s = w.toList().shuffled(r).joinToString("") } while (s == w)
        return w to s.uppercase()
    }

    /** Any listed word with the same letters counts, so true anagrams aren't marked wrong. */
    fun wordMatches(answer: String, word: String): Boolean {
        val a = answer.trim().lowercase()
        if (a == word) return true
        val all = WORDS.flatten()
        return a in all && a.toList().sorted() == word.toList().sorted()
    }

    fun memoryLength(level: Int) = listOf(4, 5, 7)[level.coerceIn(0, 2)]

    fun memorySequence(level: Int, r: Random = Random.Default): List<Int> {
        val out = mutableListOf<Int>()
        repeat(memoryLength(level)) {
            var t: Int
            do { t = r.nextInt(9) } while (out.lastOrNull() == t)
            out += t
        }
        return out
    }

    private const val CODE_CHARS = "ACDEFHJKMNPRTUVWXY34679"

    fun code(level: Int, r: Random = Random.Default): String =
        (1..listOf(6, 8, 10)[level.coerceIn(0, 2)]).map { CODE_CHARS[r.nextInt(CODE_CHARS.length)] }.joinToString("")

    /** Groups a code in fours so it's easier to read. */
    fun codeGroups(c: String) = c.chunked(4).joinToString(" ")

    fun codeMatches(answer: String, code: String) = answer.filter { !it.isWhitespace() && it != '-' }.equals(code, ignoreCase = true)

    fun dotsNeeded(level: Int) = listOf(8, 12, 16)[level.coerceIn(0, 2)]

    /** How long each dot waits before jumping somewhere else. */
    fun dotMs(level: Int) = listOf(2600L, 1800L, 1200L)[level.coerceIn(0, 2)]

    fun shakesNeeded(level: Int) = listOf(20, 35, 55)[level.coerceIn(0, 2)]

    /** Brightness (lux) to reach and hold for [LIGHT_HOLD_MS]. */
    fun luxNeeded(level: Int) = listOf(60f, 150f, 400f)[level.coerceIn(0, 2)]

    const val LIGHT_HOLD_MS = 4000L
}
