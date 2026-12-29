// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Reward
import app.hamrah.prayer.data.daysLeft
import app.hamrah.prayer.data.isReached
import kotlinx.coroutines.launch

/** A goal in days and, if wanted, a small treat for reaching it. */
@Composable
internal fun RewardCard(reward: Reward, streak: Int, fullToday: Boolean) {
    val container = LocalContext.current.container
    var treat by remember { mutableStateOf(reward.treat) }
    val left = reward.daysLeft(streak)
    InfoCard(R.string.reward_title, R.drawable.art_medal) {
        Segments(Reward.GOALS, reward.goalDays, { stringResource(R.string.days_value, it) }) { days ->
            container.scope.launch { container.settings.updateReward { it.copy(goalDays = days) } }
        }
        LinearProgressIndicator({ (reward.goalDays - left).toFloat() / reward.goalDays.coerceAtLeast(1) }, Modifier.fillMaxWidth())
        val reached = reward.isReached(streak) && fullToday
        Text(
            when {
                reached && reward.treat.isNotBlank() -> stringResource(R.string.reward_reached_treat, reward.treat)
                reached -> stringResource(R.string.reward_reached)
                else -> stringResource(R.string.reward_left, left)
            },
            color = if (reached) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.titleMedium,
        )
        InfoRow(R.string.reward_milestone, stringResource(R.string.days_value, Reward.nextMilestone(streak)))
        OutlinedTextField(
            treat, { text ->
                treat = text.take(60)
                container.scope.launch { container.settings.updateReward { it.copy(treat = treat.trim()) } }
            },
            Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.reward_treat)) }, singleLine = true,
        )
        Text(stringResource(R.string.reward_note), style = MaterialTheme.typography.bodySmall)
    }
}