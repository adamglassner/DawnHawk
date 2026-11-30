package com.adamglassner.larksong.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adamglassner.larksong.alarm.BoosterKind
import com.adamglassner.larksong.alarm.Puzzles
import kotlinx.coroutines.delay
import kotlin.random.Random

// Brain Boosters: shared by the Android and desktop apps (kept identical in both).
// Sensor boosters (Shake it, Lights on) live in SensorBoosters.kt for each platform.

/**
 * Runs [rounds] boosters of [kind] in a row and calls [onSolved] at the end.
 * [onActivity] fires on every tap so the alarm can go quiet while you work.
 */
@Composable
fun BoosterPanel(
    kind: BoosterKind,
    level: Int,
    rounds: Int,
    onActivity: () -> Unit,
    onSolved: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val p = LocalDb.current.p
    var round by remember { mutableIntStateOf(1) }
    val total = rounds.coerceIn(1, 5)
    LaunchedEffect(Unit) { onActivity() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                DText("BRAIN BOOSTER" + if (total > 1) " · $round OF $total" else "", 12.sp, p.accent, FontWeight.Bold, letterSpacing = 1.2.sp)
                DText(kind.label, 20.sp, p.text, FontWeight.Bold)
            }
            if (onBack != null) LinkButton("Back", color = p.muted, onClick = onBack)
        }
        val next: () -> Unit = {
            onActivity()
            if (round < total) round++ else onSolved()
        }
        key(round) {
            when (kind) {
                BoosterKind.MATH, BoosterKind.OFF -> MathBooster(level, onActivity, next)
                BoosterKind.WORD -> WordBooster(level, onActivity, next)
                BoosterKind.MEMORY -> MemoryBooster(level, onActivity, next)
                BoosterKind.CODE -> CodeBooster(level, onActivity, next)
                BoosterKind.TAPS -> DotsBooster(level, onActivity, next)
                BoosterKind.SHAKE, BoosterKind.LIGHT -> SensorBooster(kind, level, onActivity, next)
            }
        }
    }
}

@Composable
private fun Hint(text: String, warn: Boolean = false) {
    val p = LocalDb.current.p
    DText(text, 14.sp, if (warn) p.link else p.muted, if (warn) FontWeight.Bold else FontWeight.Normal)
}

@Composable
private fun Tile(
    text: String,
    modifier: Modifier = Modifier,
    lit: Boolean = false,
    dim: Boolean = false,
    big: Boolean = false,
    onClick: () -> Unit,
) {
    val p = LocalDb.current.p
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.heightIn(min = if (big) 56.dp else 48.dp).clip(shape)
            .background(if (lit) p.accent else if (dim) p.surface else p.surface2)
            .border(BorderStroke(1.dp, if (lit) p.accent else p.border), shape)
            .clickable(enabled = !dim, onClick = onClick)
            .semantics { contentDescription = text.ifBlank { "tile" } },
        contentAlignment = Alignment.Center,
    ) {
        DText(text, if (big) 22.sp else 18.sp, if (lit) p.onAccent else if (dim) p.muted else p.text, FontWeight.Bold, align = TextAlign.Center)
    }
}

// ---------- Quick math ----------

@Composable
fun MathBooster(level: Int, onActivity: () -> Unit, onDone: () -> Unit) {
    val p = LocalDb.current.p
    var problem by remember { mutableStateOf(Puzzles.math(level)) }
    var entry by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint(if (wrong) "Not quite. Here's a new one." else "Work it out, then press ✓", wrong)
        Row(verticalAlignment = Alignment.CenterVertically) {
            DText(problem.text + " =", 30.sp, p.text, FontWeight.Bold, modifier = Modifier.weight(1f))
            DText(entry.ifEmpty { "?" }, 30.sp, if (entry.isEmpty()) p.muted else p.accent, FontWeight.Bold)
        }
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "✓")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { k ->
                    Tile(k, Modifier.weight(1f), lit = k == "✓", big = true) {
                        onActivity()
                        if (k == "⌫") {
                            entry = entry.dropLast(1)
                        } else if (k == "✓") {
                            if (entry.toIntOrNull() == problem.answer) {
                                onDone()
                            } else if (entry.isNotEmpty()) {
                                wrong = true; entry = ""; problem = Puzzles.math(level)
                            }
                        } else if (entry.length < 5) {
                            entry += k
                        }
                    }
                }
            }
        }
    }
}

// ---------- Word untangle ----------

@Composable
fun WordBooster(level: Int, onActivity: () -> Unit, onDone: () -> Unit) {
    val p = LocalDb.current.p
    var puzzle by remember { mutableStateOf(Puzzles.word(level)) }
    val picked = remember { mutableStateListOf<Int>() }
    var wrong by remember { mutableStateOf(false) }
    val letters = puzzle.second
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Hint(if (wrong) "That's not it. Try this word." else "Tap the letters in order to spell the word", wrong)
        // The answer so far.
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(p.surface).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            DText(
                picked.joinToString("") { letters[it].toString() }.ifEmpty { " " },
                26.sp, p.accent, FontWeight.Bold, letterSpacing = 4.sp, modifier = Modifier.weight(1f),
            )
            if (picked.isNotEmpty()) LinkButton("Clear", color = p.muted) { onActivity(); picked.clear() }
        }
        letters.indices.chunked(if (letters.length > 6) 4 else letters.length.coerceAtMost(6)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { i ->
                    Tile(letters[i].toString(), Modifier.weight(1f), dim = i in picked, big = true) {
                        onActivity()
                        picked += i
                        if (picked.size == letters.length) {
                            val guess = picked.joinToString("") { letters[it].toString() }
                            if (Puzzles.wordMatches(guess, puzzle.first)) onDone()
                            else { wrong = true; picked.clear(); puzzle = Puzzles.word(level) }
                        }
                    }
                }
                if (letters.length > 6) repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// ---------- Light-up recall ----------

@Composable
fun MemoryBooster(level: Int, onActivity: () -> Unit, onDone: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val seq = remember(attempt) { Puzzles.memorySequence(level) }
    var showing by remember(attempt) { mutableStateOf(true) }
    var lit by remember(attempt) { mutableIntStateOf(-1) }
    var pos by remember(attempt) { mutableIntStateOf(0) }
    var flash by remember { mutableIntStateOf(-1) }
    LaunchedEffect(attempt) {
        delay(700)
        for (t in seq) { lit = t; delay(620); lit = -1; delay(260) }
        showing = false
    }
    LaunchedEffect(flash) { if (flash >= 0) { delay(180); flash = -1 } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint(
            when {
                showing && attempt > 0 -> "Wrong tile. Watch again…"
                showing -> "Watch ${seq.size} tiles light up…"
                else -> "Now tap them in the same order (${pos} of ${seq.size})"
            },
            showing && attempt > 0,
        )
        (0 until 9).chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { t ->
                    Tile("", Modifier.weight(1f).aspectRatio(1.6f), lit = lit == t || flash == t) {
                        if (showing) return@Tile
                        onActivity()
                        flash = t
                        if (seq[pos] == t) {
                            pos++
                            if (pos == seq.size) onDone()
                        } else {
                            attempt++
                        }
                    }
                }
            }
        }
    }
}

// ---------- Copy the code ----------

@Composable
fun CodeBooster(level: Int, onActivity: () -> Unit, onDone: () -> Unit) {
    val p = LocalDb.current.p
    var code by remember { mutableStateOf(Puzzles.code(level)) }
    var text by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    fun check() {
        onActivity()
        if (Puzzles.codeMatches(text, code)) onDone()
        else { wrong = true; text = ""; code = Puzzles.code(level) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Hint(if (wrong) "Doesn't match. Here's a fresh code." else "Type this code exactly (spaces don't matter)", wrong)
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.surface).padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
            DText(Puzzles.codeGroups(code), 30.sp, p.text, FontWeight.Bold, family = FontFamily.Monospace, letterSpacing = 3.sp)
        }
        OutlinedTextField(
            value = text,
            onValueChange = { onActivity(); text = it.uppercase().take(code.length + 4) },
            singleLine = true,
            label = { DText("Code", 13.sp, p.muted) },
            modifier = Modifier.fillMaxWidth(),
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 22.sp, color = p.text, letterSpacing = 3.sp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { check() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = p.text, unfocusedTextColor = p.text,
                focusedBorderColor = p.accent, unfocusedBorderColor = p.border, cursorColor = p.accent,
            ),
        )
        BigButton("Check", Modifier.fillMaxWidth()) { check() }
    }
}

// ---------- Catch the dots ----------

@Composable
fun DotsBooster(level: Int, onActivity: () -> Unit, onDone: () -> Unit) {
    val p = LocalDb.current.p
    val need = Puzzles.dotsNeeded(level)
    var caught by remember { mutableIntStateOf(0) }
    var dot by remember { mutableIntStateOf(0) } // bumps every time the dot moves
    var missed by remember { mutableStateOf(false) }
    val spot = remember(dot) { Random.nextFloat() to Random.nextFloat() }
    LaunchedEffect(dot) {
        delay(Puzzles.dotMs(level))
        // Too slow: the dot jumps and you lose a couple.
        caught = (caught - 2).coerceAtLeast(0)
        missed = true
        dot++
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Hint(if (missed) "Too slow, that one got away (−2)" else "Tap each dot before it jumps", missed)
        ProgressLine(caught.toFloat() / need, "$caught of $need")
        BoxWithConstraints(Modifier.fillMaxWidth().height(230.dp).clip(RoundedCornerShape(14.dp)).background(p.surface)) {
            val d = 56.dp
            val x = (maxWidth - d) * spot.first
            val y = (maxHeight - d) * spot.second
            Box(
                Modifier.offset(x, y).size(d).clip(CircleShape).background(p.accent)
                    .clickable {
                        onActivity()
                        missed = false
                        caught++
                        if (caught >= need) onDone() else dot++
                    }
                    .semantics { contentDescription = "Dot" },
            )
        }
    }
}

@Composable
fun ProgressLine(fraction: Float, label: String) {
    val p = LocalDb.current.p
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(p.surface2)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).height(10.dp).clip(RoundedCornerShape(5.dp)).background(p.accent))
        }
        Spacer(Modifier.width(10.dp))
        DText(label, 13.sp, p.muted)
    }
}
