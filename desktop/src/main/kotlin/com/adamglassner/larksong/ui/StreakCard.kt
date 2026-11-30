package com.adamglassner.larksong.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adamglassner.larksong.data.STREAK_MILESTONES
import com.adamglassner.larksong.data.StreakStats

// Shared by the Android and desktop apps (kept identical in both).

/** The wake streak: current run, best, totals, the last two weeks and the next milestone. */
@Composable
fun StreakContent(s: StreakStats) {
    val p = LocalDb.current.p
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(22.dp)).background(p.accentSoft), contentAlignment = Alignment.Center) {
                Icon(DbIcons.Flame, null, tint = p.accent, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                DText(
                    when (s.current) {
                        0 -> "Wake streak"
                        1 -> "1-day wake streak"
                        else -> "${s.current}-day wake streak"
                    },
                    16.sp, p.text, FontWeight.Bold,
                )
                DText(
                    if (s.wins + s.misses == 0) "Dismiss a streak alarm within 15 min of the first ring to start one"
                    else "Best ${s.best} · ${s.wins} on time · ${s.misses} missed",
                    13.sp, p.muted,
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            s.recent.forEach { d ->
                Box(
                    Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(
                        when (d) {
                            true -> p.accent
                            false -> p.link.copy(alpha = 0.45f)
                            null -> p.surface2
                        },
                    ),
                )
            }
        }
        val next = STREAK_MILESTONES.firstOrNull { it > s.current }
        val reached = STREAK_MILESTONES.lastOrNull { it <= s.current }
        DText(
            when {
                reached != null && reached == s.current -> "Milestone reached: $reached days in a row!"
                next != null -> "${next - s.current} more to reach $next days · last 14 days shown above"
                else -> "Over a year without a miss. Amazing."
            },
            12.sp, p.muted,
        )
    }
}
