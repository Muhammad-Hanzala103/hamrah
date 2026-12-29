// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import app.hamrah.prayer.data.Relation
import app.hamrah.prayer.sync.of
import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.sync.Received
import app.hamrah.prayer.sync.ShareCategory
import app.hamrah.prayer.sync.ShareField
import app.hamrah.prayer.sync.SignInResult
import app.hamrah.prayer.sync.SyncOutcome
import app.hamrah.prayer.sync.prayersOf
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch

/** The connection to the server: what is still waiting, what went wrong, and when it last worked. */
@Composable
fun SyncCard(owner: Person) {
    val context = LocalContext.current
    val container = context.container
    val sync = container.sync
    val state by sync.state.collectAsStateWithLifecycle()

    PageCard(R.drawable.art_shield) {
        Text(stringResource(R.string.sync_what_is_shared), style = MaterialTheme.typography.bodySmall)
        val waiting by produceState(0, state.finishedAt) { value = sync.waiting() }
        val account = state.account
        when {
            !state.configured -> Text(stringResource(R.string.sync_not_configured))
            account == null -> {
                Text(stringResource(R.string.sign_in_why), style = MaterialTheme.typography.bodySmall)
                SignInButtons()
            }
            else -> {
                Text(ltr(account))
                val outcome = state.outcome
                when {
                    state.running -> Text(stringResource(R.string.sync_running))
                    outcome != null -> Text(
                        stringResource(outcomeLabel(outcome)),
                        color = if (outcome == SyncOutcome.DONE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                Text(
                    state.lastSuccess?.let { stringResource(R.string.sync_last, context.formatDate(it.atZone(container.schedule.zone).toLocalDate()) + " " + context.formatTime(it)) }
                        ?: stringResource(R.string.sync_never),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (waiting > 0) Text(stringResource(R.string.sync_waiting, waiting), style = MaterialTheme.typography.bodySmall)
                when (outcome) {
                    SyncOutcome.SIGNED_OUT -> SignInButtons()
                    SyncOutcome.NEEDS_CODE -> CodeCard()
                    SyncOutcome.WAITS_FOR_GUARDIAN -> ChildWaits()
                    else -> Button(onClick = { container.scope.launch { sync.run() } }, enabled = !state.running) { Text(stringResource(R.string.sync_now)) }
                }
            }
        }
    }
}

/**
 * The farz prayers of somebody else on one day. A missing entry is always shown the same way: the app
 * neither knows nor hints whether it was forgotten, not yet due, or a day without prayer.
 */
@Composable
private fun PersonPrayersCard(person: Person, received: Received, today: LocalDate, now: Instant) {
    val context = LocalContext.current
    val part = received.part
    val byDay = ShareField.PRAYER_STATE in part.fields || ShareField.PRAYER_HOURS in part.fields
    if (!byDay || !received.isVisible(now)) {
        ReceivedCard(received, now)
        return
    }
    val last = minOf(part.to, today)
    var date by remember(last) { mutableStateOf(last) }
    val entries = remember(part, date) { part.prayersOf(person.id).filter { it.date == date } }

    HamrahCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Glyphs.Back, stringResource(R.string.previous_day), { date = date.minusDays(1) }, enabled = date > part.from)
                Text(
                    context.formatDate(date), Modifier.weight(1f), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleMedium,
                )
                RoundIconButton(Glyphs.Forward, stringResource(R.string.next_day), { date = date.plusDays(1) }, enabled = date < last)
            }
            Prayer.farz.forEach { prayer ->
                val entry = entries.firstOrNull { it.prayer == prayer }
                InfoRow(
                    context.prayerLabel(prayer, date),
                    when (entry?.status) {
                        PrayerStatus.ADA -> entry.prayedAt?.let {
                            stringResource(R.string.prayed_at, context.formatTime(it))
                        } ?: stringResource(R.string.on_time)
                        PrayerStatus.QAZA_DONE -> stringResource(R.string.qaza_done)
                        PrayerStatus.QAZA_DUE -> stringResource(R.string.qaza_due)
                        null -> stringResource(R.string.no_entry)
                    },
                )
            }
            SharedPartView(part, exceptDays = true)
        }
    }
}

/** What one person of the own groups chose to show, and a kind word in return. */
@Composable
fun PersonScreen(person: Person, today: LocalDate, now: Instant, settings: Settings, onOpen: (Page, String?) -> Unit) {
    val container = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val circle = rememberCircle()
    val member = circle.find(person)
    val parts by remember(person) { container.family.of(person) }.collectAsStateWithLifecycle(emptyMap())
    val sync by container.sync.state.collectAsStateWithLifecycle()
    var message by remember { mutableStateOf<Int?>(null) }
    PageColumn {
        if (member == null) {
            PageCard(R.drawable.art_partner) { Text(stringResource(R.string.person_left)) }
            return@PageColumn
        }
        val relation = settings.relations[person.id]
        if (relation == null) Newcomer(member) else HamrahCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Art(figureOf(member.avatar), 72.dp)
                Column(Modifier.weight(1f)) {
                    Text(member.name, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        (listOf(stringResource(relationLabel(relation))) + circle.groups.filter { group -> group.members.any { it.id == member.id } }.map { it.name }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Relation.entries.forEach { item ->
                    FilterChip(item == relation, { container.scope.launch { container.settings.setRelation(person, item) } }, { Text(stringResource(relationLabel(item))) })
                }
            }
        }
        parts[ShareCategory.PRAYERS]?.let { PersonPrayersCard(person, it, today, now) }
        (ShareCategory.entries - ShareCategory.PRAYERS - ShareCategory.TRIPS - ShareCategory.RECITATIONS).forEach { category -> parts[category]?.let { ReceivedCard(it, now) } }
        HamrahCard {
            // The same words whether nothing was entered, nothing is shared or nothing is meant to be known.
            Text(
                if (parts.isNotEmpty()) stringResource(R.string.share_only_shown, member.name)
                else absence(sync.outcome, sync.finishedAt != null || container.active.isPreview, person),
            )
            if (sync.account != null) TextButton(onClick = { container.scope.launch { container.sync.run() } }, enabled = !sync.running) {
                Text(stringResource(if (sync.running) R.string.sync_running else R.string.share_refresh))
            }
        }
        val ongoing = parts[ShareCategory.CYCLE]?.takeIf { it.isVisible(now) }?.part?.values?.get(ShareField.CYCLE_STATUS) == "1"
        if (!ongoing) InfoCard(R.string.nudge_title, R.drawable.art_bell) {
            val sent = Instant.ofEpochMilli(settings.nudgesSent[person.id] ?: 0)
            val recently = Duration.between(sent, now) < Duration.ofHours(1)
            Text(stringResource(R.string.nudge_note, member.name))
            GoldButton(stringResource(if (recently) R.string.nudge_sent else R.string.nudge_send), {
                scope.launch { message = answerText(container.sync.nudge(person)) }
            }, enabled = !recently && sync.account != null)
            message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        }
        HamrahCard(onClick = { onOpen(Page.SHARING, person.id) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Art(R.drawable.art_lock, 44.dp)
                Text(stringResource(R.string.share_with, member.name), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Glyphs.Forward, null)
            }
        }
    }
}

/** Why nothing is here. A refusal of the server looks like "nothing is shared", so nothing more can be told. */
@Composable
private fun absence(outcome: SyncOutcome?, synced: Boolean, person: Person) = when {
    outcome == SyncOutcome.OFFLINE -> stringResource(R.string.health_offline)
    outcome == SyncOutcome.REFUSED || outcome == SyncOutcome.FAILED -> stringResource(R.string.health_sync_error)
    !synced -> stringResource(R.string.health_not_synced)
    else -> stringResource(R.string.share_nothing, person.localName())
}