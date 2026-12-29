// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.debug

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Account
import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.Goal
import app.hamrah.prayer.data.GoalKind
import app.hamrah.prayer.data.Group
import app.hamrah.prayer.data.GroupMember
import app.hamrah.prayer.data.HealthDay
import app.hamrah.prayer.data.Khatm
import app.hamrah.prayer.data.KhatmPart
import app.hamrah.prayer.data.Member
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerEntry
import app.hamrah.prayer.data.PrayerStats
import app.hamrah.prayer.data.PrayerStatus
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.Projects
import app.hamrah.prayer.data.Relation
import app.hamrah.prayer.data.SettingsStore
import app.hamrah.prayer.sync.FamilyView
import app.hamrah.prayer.sync.Grant
import app.hamrah.prayer.sync.Parts
import app.hamrah.prayer.sync.Projection
import app.hamrah.prayer.sync.Received
import app.hamrah.prayer.sync.ShareCategory
import app.hamrah.prayer.sync.ShareField
import app.hamrah.prayer.sync.ShareMode
import app.hamrah.prayer.sync.ShareSource
import app.hamrah.prayer.ui.InfoCard
import app.hamrah.prayer.ui.restartApp
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Tries out the app with an invented family, in files that no real account uses. A preview has no
 * connection to a server and reads nothing but these files.
 */
object PreviewTools {
    const val AVAILABLE = true
    private const val OWNER = "preview-owner"

    private class Sample(val id: String, val name: String, val avatar: Int, val relation: Relation?, val born: LocalDate, val isChild: Boolean = false)

    private val family = listOf(
        Sample("preview-1", "Maryam (sample)", 4, Relation.SPOUSE, LocalDate.of(1994, 3, 14)),
        Sample("preview-2", "Ibrahim (sample)", 2, Relation.PARENT, LocalDate.of(1962, 9, 2)),
        Sample("preview-3", "Zaynab (sample)", 5, Relation.CHILD, LocalDate.of(2016, 11, 20), isChild = true),
        Sample("preview-4", "Yusuf (sample)", 3, Relation.FRIEND, LocalDate.of(1993, 6, 30)),
        // Has just joined, so that the question who they are can be seen.
        Sample("preview-5", "Bilal (sample)", 1, null, LocalDate.of(1990, 1, 8)),
    )

    private val circle = Circle(
        Account(OWNER, "Preview", key = "preview"),
        listOf(
            Group("preview-family", "Family (sample)", listOf(GroupMember(OWNER, true)) + family.take(3).map { GroupMember(it.id) }),
            Group("preview-friends", "Friends (sample)", listOf(GroupMember("preview-4", true), GroupMember(OWNER), GroupMember("preview-5"))),
        ),
        family.map { Member(it.id, it.name, it.avatar, isChild = it.isChild) },
    )

    private val together = Projects(
        listOf(
            Khatm("preview-khatm", "preview-family", "Khatm (sample)", LocalDate.of(2027, 3, 1), OWNER, (1..30).map { part ->
                KhatmPart(part, listOf(OWNER, "preview-1", "preview-2", null)[part % 4], done = part % 4 != 3 && part % 3 == 0)
            }),
        ),
        listOf(Goal("preview-goal", "preview-friends", GoalKind.DUROOD, "", 10_000, null, "preview-4", total = 6_430, mine = 1_200)),
    )

    fun family(context: Context, container: AppContainer): FamilyView? = if (container.active.isPreview) PreviewFamily(container) else null

    fun start(container: AppContainer) {
        container.scope.launch {
            container.people.set(circle)
            container.projects.set(together)
            val settings = container.settings
            if (settings.settings.first().owner == null) {
                settings.updateProfile { it.copy(nickname = "Preview", gender = Gender.FEMALE, avatar = 4) }
                settings.setPlace(SettingsStore.MAKKAH)
                settings.setStarted()
                for (sample in family) sample.relation?.let { settings.setRelation(Person(sample.id), it) }
            }
            if (container.prayers.observeAll(Person.ME.id).first().isEmpty()) {
                sampleOf(Person.ME, 0, container).forEach { container.prayers.putBack(it.ownerId, it.date, it.prayer, it) }
            }
        }
    }

    /** Six weeks with a few gaps, always the same pattern. */
    private fun sampleOf(person: Person, shift: Int, container: AppContainer): List<PrayerEntry> {
        val schedule = container.schedule
        val now = container.clock.instant()
        val today = schedule.prayerDate(now, SettingsStore.MAKKAH)
        return (0L..42L).flatMap { back ->
            val date = today.minusDays(back)
            val times = schedule.times(date, SettingsStore.MAKKAH)
            Prayer.farz.mapNotNull { prayer ->
                val window = schedule.window(prayer, times)
                val turn = back * 5 + prayer.ordinal + shift * 3
                val at = window.start + Duration.ofMinutes(10 + turn % 20)
                val status = if (turn % 23 == 0L) PrayerStatus.QAZA_DUE else PrayerStatus.ADA
                if (at > now || turn % 31 == 0L) return@mapNotNull null
                PrayerEntry(PrayerEntry.idOf(person.id, date, prayer), person.id, date, prayer, status, at.takeIf { status == PrayerStatus.ADA }, now)
            }
        }
    }

    /** The invented people, through the same projection that the synchronisation uses. */
    private class PreviewFamily(private val container: AppContainer) : FamilyView {
        override val parts = container.settings.settings.map { current ->
            val now = container.clock.instant()
            val today = now.atZone(container.schedule.zone).toLocalDate()
            family.mapIndexedNotNull { index, sample ->
                val relation = sample.relation ?: return@mapIndexedNotNull null
                val person = Person(sample.id)
                val prayers = sampleOf(person, index + 1, container)
                val source = ShareSource(
                    current.copy(profile = Profile(nickname = sample.name, birthDate = sample.born)), prayers,
                    health = listOf(HealthDay("${person.id}_$today", person.id, today, 4 + index, 400 + 20 * index, 25, updatedAt = now, mood = 4)),
                    streak = PrayerStats.of(prayers, today).streakDays, bestStreak = PrayerStats.longest(prayers), schedule = container.schedule,
                )
                val grants = Grant.proposal(relation).ifEmpty { EVERYDAY } + BIRTHDAY + if (relation == Relation.SPOUSE) HEALTH else emptyMap()
                val parts: Parts = grants.mapValues { (category, grant) -> Received(Projection.of(category, grant, source, today), now) }
                person.id to parts
            }.toMap()
        }
    }

    private val EVERYDAY = mapOf(ShareCategory.PRAYERS to Grant(ShareMode.CUSTOM, setOf(ShareField.PRAYER_STATE, ShareField.PRAYER_HOURS), version = 1))
    private val BIRTHDAY = mapOf(ShareCategory.PROFILE to Grant(ShareMode.CUSTOM, setOf(ShareField.BIRTH_DATE), version = 1))
    private val HEALTH = mapOf(
        ShareCategory.HEALTH to Grant(ShareMode.CUSTOM, setOf(ShareField.WATER, ShareField.SLEEP, ShareField.WALK, ShareField.MOOD), days = 7, version = 1),
    )

    /** Always visible, so nobody takes invented records for real ones. */
    @Composable
    fun Banner() {
        val context = LocalContext.current
        val container = context.container
        if (!container.active.isPreview) return
        Row(
            Modifier.fillMaxWidth().background(Color(0xFFB3261E)).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.preview_banner), Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = {
                container.active.endPreview()
                restartApp(context)
            }) { Text(stringResource(R.string.preview_end), color = Color.White) }
        }
    }

    @Composable
    fun PreviewCard() {
        val context = LocalContext.current
        val container = context.container
        val scope = rememberCoroutineScope()
        if (container.active.isPreview) return
        InfoCard(R.string.preview_title, R.drawable.art_person) {
            Text(stringResource(R.string.preview_note), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = {
                scope.launch {
                    container.active.startPreview()
                    restartApp(context)
                }
            }) { Text(stringResource(R.string.preview_open)) }
        }
    }
}
