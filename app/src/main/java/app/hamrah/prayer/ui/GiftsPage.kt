// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.sync.birthdays
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.ANSWER_SIGNS
import app.hamrah.prayer.data.Birthdays
import app.hamrah.prayer.data.CountUnit
import app.hamrah.prayer.data.Countdown
import app.hamrah.prayer.data.Gift
import app.hamrah.prayer.data.GiftDay
import app.hamrah.prayer.data.GiftEffect
import app.hamrah.prayer.data.GiftFile
import app.hamrah.prayer.data.GiftWrap
import app.hamrah.prayer.data.ModuleRepository
import app.hamrah.prayer.data.Occasion
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.answerTo
import app.hamrah.prayer.data.canChange
import app.hamrah.prayer.data.giftDays
import app.hamrah.prayer.data.isAnnounced
import app.hamrah.prayer.data.isAnswer
import app.hamrah.prayer.data.isDraft
import app.hamrah.prayer.data.isOpened
import app.hamrah.prayer.data.nextFriday
import app.hamrah.prayer.data.occasionOrNull
import app.hamrah.prayer.data.opening
import app.hamrah.prayer.data.wrapping
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch

@Composable
fun GiftsScreen(owner: Person, today: LocalDate, now: Instant, streak: Int, hijriOffset: Int) {
    val container = LocalContext.current.container
    val repository = container.modules
    val all by repository.gifts.collectAsStateWithLifecycle(emptyList())
    val files by repository.giftFiles.collectAsStateWithLifecycle(emptyList())
    val choices by container.giftReminders.choices.collectAsStateWithLifecycle()
    val people = rememberCircle().persons()
    val family by container.family.parts.collectAsStateWithLifecycle(emptyMap())
    val birthdays = family.birthdays(now)
    // A new gift is asked for whom only when there is more than one person.
    var forWhom by remember { mutableStateOf<Pair<LocalDate, Occasion?>?>(null) }
    val zone = container.schedule.zone
    var unit by rememberSaveable { mutableStateOf(CountUnit.DAYS) }
    var fromMe by rememberSaveable { mutableStateOf(false) }
    // The one that was just begun stands open.
    var begun by rememberSaveable { mutableStateOf("") }

    val answers = remember(all) { all.filter { it.isAnswer }.associateBy { it.replyTo } }
    val forMe = remember(all, now) {
        all.filter { it.toId == owner.id && !it.isAnswer && it.isAnnounced(now) }.sortedWith(compareBy({ it.unlockAt <= now }, { if (it.unlockAt <= now) -it.unlockAt.toEpochMilli() else it.unlockAt.toEpochMilli() }))
    }
    val mine = remember(all, now) {
        all.filter { it.fromId == owner.id && !it.isAnswer }.sortedWith(compareBy({ !it.canChange(now) }, { if (it.canChange(now)) it.unlockAt.toEpochMilli() else -it.unlockAt.toEpochMilli() }))
    }
    val days = remember(today, hijriOffset, birthdays) { giftDays(birthdays, today, hijriOffset) }

    fun begin(date: LocalDate, occasion: Occasion?, person: Person? = people.singleOrNull()) {
        if (person == null) {
            forWhom = date to occasion
            return
        }
        val at = date.atStartOfDay(zone).plusMinutes(choices.opensAt.toLong()).toInstant()
        val gift = Gift(
            ModuleRepository.newId(), owner.id, person.id, "", "", "", at, container.clock.instant(),
            occasion = occasion?.name.orEmpty(), wrap = choices.wrap.name, effect = choices.effect.name,
        )
        begun = gift.id
        fromMe = true
        container.scope.launch { repository.save(gift) }
    }

    ScreenList {
        item { GiftOverview(forMe, mine, now, today, unit) }
        item {
            if (people.isEmpty()) HamrahCard { Text(stringResource(R.string.gifts_nobody)) }
            else GoldButton(people.singleOrNull()?.let { stringResource(R.string.new_gift, it.localName()) } ?: stringResource(R.string.gift_new), { begin(today.plusDays(1), null) }, Modifier.fillMaxWidth())
        }
        item {
            Segments(listOf(false, true), fromMe, {
                stringResource(if (it) R.string.gifts_from_me else R.string.gifts_for_me, if (it) mine.size else forMe.size)
            }) { fromMe = it }
        }
        if (fromMe) {
            if (mine.isEmpty()) item { Text(stringResource(R.string.gifts_none_from_me), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(mine, key = { it.id }) { gift ->
                val own = files.filter { it.giftId == gift.id }
                if (gift.canChange(now)) GiftEditor(gift, own, days, today, gift.id == begun)
                else GivenGift(gift, own, answers[gift.id]) {
                    container.scope.launch { begun = repository.again(gift, own, today.plusDays(1).atStartOfDay(zone).plusMinutes(choices.opensAt.toLong()).toInstant()).id }
                }
            }
        } else {
            if (forMe.isEmpty()) item { Text(stringResource(R.string.gifts_none_for_me), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(forMe, key = { it.id }) { gift -> GiftForMe(gift, files.filter { it.giftId == gift.id }, answers[gift.id], now, today, unit, streak) }
        }
        item { SectionTitle(stringResource(R.string.gift_days_title)) }
        if (birthdays.isNotEmpty()) item { BirthdayCards(birthdays, today, unit) { unit = it } }
        item { GoodDays(days, today, mine) { begin(it.date, it.occasion, it.person ?: people.singleOrNull()) } }
        item { GiftSettings() }
    }
    forWhom?.let { (date, occasion) ->
        AlertDialog(
            onDismissRequest = { forWhom = null },
            title = { Text(stringResource(R.string.gift_for_whom)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    people.forEach { person ->
                        OutlinedButton(onClick = {
                            forWhom = null
                            begin(date, occasion, person)
                        }, Modifier.fillMaxWidth()) { Text(person.localName()) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { forWhom = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** What comes next, and how many there have been. */
@Composable
private fun GiftOverview(forMe: List<Gift>, mine: List<Gift>, now: Instant, today: LocalDate, unit: CountUnit) = HamrahCard {
    val zone = LocalContext.current.container.schedule.zone
    val next = (forMe + mine.filter { !it.isDraft }).filter { it.unlockAt > now }.minByOrNull { it.unlockAt }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        GiftBoxArt(next?.wrapping ?: GiftWrap.GREEN, 92.dp)
        Column(Modifier.weight(1f)) {
            if (next == null) {
                Text(stringResource(R.string.gifts_intro_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.gifts_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val opens = next.unlockAt.atZone(zone).toLocalDate()
                Text(stringResource(if (next in mine) R.string.gift_next_from_me else R.string.gift_next_for_me), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (opens <= today) stringResource(R.string.gift_today_at, LocalContext.current.formatTime(next.unlockAt)) else countdownText(Countdown.of(today, opens, unit)),
                    style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Number(forMe.count { it.isOpened }, R.string.gifts_received)
        Number(mine.count { !it.canChange(now) }, R.string.gifts_given)
        Number(mine.count { it.canChange(now) && !it.isDraft }, R.string.gifts_waiting)
        Number(mine.count { it.isDraft }, R.string.gifts_drafts)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Number(count: Int, @StringRes label: Int) =
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$count", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.secondary)
        Text(stringResource(label), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

@Composable
private fun BirthdayCards(birthdays: Map<Person, LocalDate>, today: LocalDate, unit: CountUnit, onUnit: (CountUnit) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Segments(CountUnit.entries, unit, {
        stringResource(
            when (it) {
                CountUnit.DAYS -> R.string.unit_days
                CountUnit.MONTHS -> R.string.unit_months
                CountUnit.YEARS -> R.string.unit_years
            },
        )
    }, onUnit)
    birthdays.entries.sortedBy { Birthdays.next(it.value, today) }.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        row.forEach { (person, born) ->
            val days = ChronoUnit.DAYS.between(today, Birthdays.next(born, today)).toInt()
            HamrahCard(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(person.localName(), style = MaterialTheme.typography.titleMedium)
                    ProgressRing(1f - days / 366f, 112.dp) {
                        if (days == 0) Art(R.drawable.art_gift, 70.dp) else Text("$days", style = MaterialTheme.typography.headlineLarge)
                    }
                    Text(
                        if (days == 0) stringResource(R.string.birthday_today) else pluralStringResource(R.plurals.days_to_birthday, days),
                        style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (days > 0 && unit != CountUnit.DAYS) {
                        Text(
                            countdownText(Countdown.of(today, Birthdays.next(born, today), unit)), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }
        }
    } }
}

@Composable
private fun dayName(day: GiftDay) =
    if (day.day == null) stringResource(R.string.gift_birthday_of, day.person?.localName().orEmpty()) else stringResource(specialDayLabel(day.day))

/** Days ahead that a gift fits to, and whether one is ready for them. */
@Composable
private fun GoodDays(days: List<GiftDay>, today: LocalDate, mine: List<Gift>, onBegin: (GiftDay) -> Unit) = InfoCard(R.string.gift_good_days, R.drawable.art_calendar) {
    val context = LocalContext.current
    val zone = context.container.schedule.zone
    days.forEachIndexed { index, day ->
        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(dayName(day), style = MaterialTheme.typography.titleSmall)
                val left = ChronoUnit.DAYS.between(today, day.date).toInt()
                Text(
                    context.formatDate(day.date) + if (left > 0) " · " + pluralStringResource(R.plurals.count_days, left, left) else "",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (mine.any { it.unlockAt.atZone(zone).toLocalDate() == day.date }) {
                Text(stringResource(R.string.gift_prepared), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            } else {
                TextButton({ onBegin(day) }) { Text(stringResource(R.string.gift_prepare)) }
            }
        }
    }
    Text(stringResource(R.string.gift_days_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@StringRes
internal fun occasionLabel(occasion: Occasion) = when (occasion) {
    Occasion.BIRTHDAY -> R.string.occasion_birthday
    Occasion.EID -> R.string.occasion_eid
    Occasion.RAMADAN -> R.string.occasion_ramadan
    Occasion.JUMUAH -> R.string.occasion_jumuah
    Occasion.SUCCESS -> R.string.occasion_success
    Occasion.THANKS -> R.string.occasion_thanks
    Occasion.COURAGE -> R.string.occasion_courage
    Occasion.GET_WELL -> R.string.occasion_get_well
    Occasion.JUST_SO -> R.string.occasion_just_so
}

private fun linesFor(occasion: Occasion?) = when (occasion) {
    Occasion.BIRTHDAY -> listOf(R.string.line_birthday_1, R.string.line_birthday_2)
    Occasion.EID -> listOf(R.string.line_eid_1, R.string.line_eid_2)
    Occasion.RAMADAN -> listOf(R.string.line_ramadan_1, R.string.line_ramadan_2)
    Occasion.JUMUAH -> listOf(R.string.line_jumuah_1, R.string.line_jumuah_2)
    Occasion.SUCCESS -> listOf(R.string.line_success_1, R.string.line_success_2)
    Occasion.THANKS -> listOf(R.string.line_thanks_1, R.string.line_thanks_2)
    Occasion.COURAGE -> listOf(R.string.line_courage_1, R.string.line_courage_2)
    Occasion.GET_WELL -> listOf(R.string.line_well_1, R.string.line_well_2)
    Occasion.JUST_SO, null -> listOf(R.string.line_just_1, R.string.line_just_2)
}

@StringRes
private fun wrapLabel(wrap: GiftWrap) = when (wrap) {
    GiftWrap.GREEN -> R.string.wrap_green
    GiftWrap.BLUE -> R.string.wrap_blue
    GiftWrap.ROSE -> R.string.wrap_rose
    GiftWrap.PLUM -> R.string.wrap_plum
    GiftWrap.NIGHT -> R.string.wrap_night
    GiftWrap.SAND -> R.string.wrap_sand
}

@StringRes
private fun effectLabel(effect: GiftEffect) = when (effect) {
    GiftEffect.STARS -> R.string.effect_stars
    GiftEffect.CONFETTI -> R.string.effect_confetti
    GiftEffect.LIGHT -> R.string.effect_light
}

@Composable
private fun WrapChoice(chosen: GiftWrap, onPick: (GiftWrap) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    GiftWrap.entries.forEach { wrap ->
        val name = stringResource(wrapLabel(wrap))
        val shape = MaterialTheme.shapes.small
        GiftBoxArt(
            wrap, 40.dp,
            Modifier.border(2.dp, if (wrap == chosen) MaterialTheme.colorScheme.secondary else Color.Transparent, shape)
                .selectable(wrap == chosen, role = Role.RadioButton) { onPick(wrap) }.semantics { contentDescription = name }.padding(2.dp),
        )
    }
}

@Composable
private fun EffectChoice(chosen: GiftEffect, onPick: (GiftEffect) -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    GiftEffect.entries.forEach { FilterChip(it == chosen, { onPick(it) }, { Text(stringResource(effectLabel(it))) }) }
}

@Composable
private fun Part(@StringRes title: Int) = Text(stringResource(title), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

/** One line of a list: the box, its name and its state; a tap opens the rest. */
@Composable
private fun GiftRow(gift: Gift, title: String, state: String, onClick: () -> Unit) = HamrahCard(onClick = onClick, padding = 12.dp) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GiftBoxArt(gift.wrapping, 56.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            val mine = gift.fromId == Person.ME.id
            Text(
                listOfNotNull(
                    stringResource(if (mine) R.string.gift_to else R.string.gift_from, Person(if (mine) gift.toId else gift.fromId).localName()),
                    gift.occasionOrNull?.let { stringResource(occasionLabel(it)) }, context.formatDate(gift.unlockAt.atZone(context.container.schedule.zone).toLocalDate()),
                ).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
            )
            Text(state, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun GiftEditor(gift: Gift, files: List<GiftFile>, days: List<GiftDay>, today: LocalDate, isNew: Boolean) {
    val context = LocalContext.current
    val container = context.container
    val repository = container.modules
    val zone = container.schedule.zone
    var title by rememberSaveable(gift.id) { mutableStateOf(gift.title) }
    var message by rememberSaveable(gift.id) { mutableStateOf(gift.message) }
    var link by rememberSaveable(gift.id) { mutableStateOf(gift.link) }
    var hint by rememberSaveable(gift.id) { mutableStateOf(gift.hint) }
    var failed by remember { mutableStateOf(false) }
    var ideas by rememberSaveable(gift.id) { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Int?>(null) }
    var preview by remember { mutableStateOf(false) }
    var open by rememberSaveable(gift.id) { mutableStateOf(isNew) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        container.scope.launch { failed = uris.map { repository.attach(gift.id, it) }.any { !it } }
    }
    // Whatever is tapped is kept at once, the words that were typed meanwhile with it.
    fun written(of: Gift = gift) = of.copy(title = title.trim(), message = message, link = link.trim(), hint = hint.trim())
    fun save(changed: Gift) { container.scope.launch { repository.save(changed) } }

    val state = stringResource(if (gift.isDraft) R.string.gift_state_draft else if (gift.pendingSync) R.string.gift_state_pending else R.string.gift_state_ready)
    if (!open) {
        GiftRow(gift, gift.title.ifBlank { stringResource(R.string.gift_untitled) }, state) { open = true }
        return
    }
    val opensAt = gift.unlockAt.atZone(zone)
    fun openOn(date: LocalDate, minute: Int = opensAt.hour * 60 + opensAt.minute, occasion: Occasion? = gift.occasionOrNull) =
        save(written(gift.copy(unlockAt = date.atTime(minute / 60, minute % 60).atZone(zone).toInstant(), occasion = occasion?.name.orEmpty())))

    InfoCard(R.string.gift_from_you) {
        Text(state, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.labelMedium)
        Part(R.string.gift_part_occasion)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Occasion.entries.forEach { occasion ->
                val chosen = gift.occasionOrNull == occasion
                FilterChip(chosen, { save(written(gift.copy(occasion = if (chosen) "" else occasion.name))) }, { Text(stringResource(occasionLabel(occasion))) })
            }
        }
        Part(R.string.gift_part_letter)
        OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.gift_name)) }, singleLine = true)
        OutlinedTextField(message, { message = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.gift_message)) }, minLines = 3)
        TextButton({ ideas = !ideas }) { Text(stringResource(R.string.gift_lines)) }
        if (ideas) linesFor(gift.occasionOrNull).forEach { line ->
            val words = stringResource(line)
            OutlinedButton({ message = listOf(message.trimEnd(), words).filter { it.isNotBlank() }.joinToString("\n") }, Modifier.fillMaxWidth()) { Text(words) }
        }

        Part(R.string.gift_part_inside)
        Text(stringResource(R.string.gift_ideas), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(link, { link = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.gift_link)) }, singleLine = true)
        GiftFiles(files) { container.scope.launch { repository.remove(it) } }
        if (failed) Text(stringResource(R.string.file_failed), color = MaterialTheme.colorScheme.error)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.add_files)) }
            GiftVoiceNote(gift.id)
        }

        Part(R.string.gift_part_when)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val day = opensAt.toLocalDate()
            FilterChip(day == today.plusDays(1), { openOn(today.plusDays(1)) }, { Text(stringResource(R.string.tomorrow_short)) })
            val friday = nextFriday(today)
            FilterChip(day == friday, { openOn(friday, occasion = gift.occasionOrNull ?: Occasion.JUMUAH) }, { Text(stringResource(R.string.occasion_jumuah)) })
            days.forEach { FilterChip(day == it.date, { openOn(it.date, occasion = it.occasion) }, { Text(if (it.day == null) stringResource(R.string.occasion_birthday) else stringResource(specialDayLabel(it.day))) }) }
        }
        DateButton(R.string.gift_opens, opensAt.toLocalDate()) { openOn(it) }
        MinuteButton(R.string.gift_time, opensAt.hour * 60 + opensAt.minute) { openOn(opensAt.toLocalDate(), it) }

        Part(R.string.gift_part_look)
        WrapChoice(gift.wrapping) { save(written(gift.copy(wrap = it.name))) }
        EffectChoice(gift.opening) { save(written(gift.copy(effect = it.name))) }

        Part(R.string.gift_part_before)
        OutlinedTextField(hint, { hint = it.take(120) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.gift_hint)) }, enabled = !gift.secret, singleLine = true)
        SwitchRow(R.string.gift_secret, gift.secret, R.string.gift_secret_note) { save(written(gift.copy(secret = it))) }

        if (title.isBlank()) Text(stringResource(R.string.gift_draft), style = MaterialTheme.typography.bodySmall)
        val changed = title.trim() != gift.title || message != gift.message || link.trim() != gift.link || hint.trim() != gift.hint
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { if (changed) save(written()); open = title.isBlank() && changed }) { Text(stringResource(R.string.save)) }
            OutlinedButton({ preview = true }) { Text(stringResource(R.string.gift_preview)) }
            OutlinedButton({ asking = R.string.gift_now_ask }, enabled = title.isNotBlank()) { Text(stringResource(R.string.gift_now)) }
            TextButton({ asking = R.string.gift_delete_ask }) { Text(stringResource(R.string.delete_entry)) }
        }
    }
    asking?.let { question ->
        Ask(question, { asking = null }) {
            if (question == R.string.gift_now_ask) save(written(gift.copy(unlockAt = container.clock.instant()))) else save(gift.copy(deleted = true))
        }
    }
    if (preview) Dialog({ preview = false }) {
        // A card lets the page behind it shine through; a window over the page must not.
        val shape = MaterialTheme.shapes.medium
        HamrahCard(Modifier.background(MaterialTheme.colorScheme.background, shape).verticalScroll(rememberScrollState()).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)) {
            Text(stringResource(R.string.gift_preview_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            WrappedGift(gift, preview = true) { GiftContents(written(), files) }
            TextButton({ preview = false }) { Text(stringResource(R.string.done)) }
        }
    }
}

@Composable
private fun Ask(@StringRes question: Int, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    text = { Text(stringResource(question)) },
    confirmButton = {
        Button({
            onClose()
            onYes()
        }) { Text(stringResource(if (question == R.string.gift_now_ask) R.string.gift_now else R.string.delete_entry)) }
    },
    dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
)

@Composable
private fun GiftContents(gift: Gift, files: List<GiftFile>) {
    val context = LocalContext.current
    val container = context.container
    val language = textLanguage()
    gift.occasionOrNull?.let { Text(stringResource(occasionLabel(it)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary) }
    if (gift.title.isNotBlank()) Text(gift.title, style = MaterialTheme.typography.headlineSmall)
    if (gift.message.isNotBlank()) {
        HeardText(gift.message, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge)
        ListenButton("gift-${gift.id}") { listOf(container.spokenAnswer(gift.message, language)) }
    }
    val link = Uri.parse(gift.link.trim())
    if (link.scheme == "https" || link.scheme == "http") {
        TextButton(onClick = { context.tryStart(Intent(Intent.ACTION_VIEW, link)) }) { Text(gift.link.trim()) }
    }
    GiftFiles(files, null)
}

@Composable
private fun GiftForMe(gift: Gift, files: List<GiftFile>, answer: Gift?, now: Instant, today: LocalDate, unit: CountUnit, streak: Int) {
    val context = LocalContext.current
    val zone = context.container.schedule.zone
    if (gift.isOpened) {
        // What was opened before is a memory in one line, until it is wanted again.
        var open by rememberSaveable(gift.id) { mutableStateOf(!context.unwrapped().getBoolean(gift.id, false)) }
        if (!open) {
            GiftRow(gift, gift.title, stringResource(if (answer != null) R.string.gift_state_you_answered else R.string.gift_state_opened)) { open = true }
            return
        }
        InfoCard(R.string.gift_for_you) {
            Text(stringResource(R.string.gift_from, Person(gift.fromId).localName()), style = MaterialTheme.typography.titleSmall)
            WrappedGift(gift) {
                GiftContents(gift, files)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (answer != null) Answer(R.string.gift_your_answer, answer) else AnswerForm(gift)
                TextButton({ open = false }) { Text(stringResource(R.string.gift_fold)) }
            }
        }
    } else if (gift.unlockAt <= now) {
        InfoCard(R.string.gift_for_you, R.drawable.art_gift) { Text(stringResource(R.string.gift_needs_internet)) }
    } else {
        InfoCard(R.string.gift_locked, R.drawable.art_lock) {
            Text(stringResource(R.string.gift_from, Person(gift.fromId).localName()), style = MaterialTheme.typography.titleSmall)
            val opens = gift.unlockAt.atZone(zone).toLocalDate()
            GiftBoxArt(gift.wrapping, 96.dp)
            Text(context.formatDate(opens) + " · " + context.formatTime(gift.unlockAt), style = MaterialTheme.typography.titleMedium)
            CountdownLines(today, opens, unit)
            if (gift.hint.isNotBlank()) Text(stringResource(R.string.gift_hint_is, gift.hint), style = MaterialTheme.typography.bodyLarge)
            StreakTowards(streak)
            Text(stringResource(R.string.gift_locked_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Answer(@StringRes label: Int, answer: Gift) {
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(answer.title, style = MaterialTheme.typography.headlineMedium)
        if (answer.message.isNotBlank()) Text(answer.message, Modifier.weight(1f))
    }
}

/** A sign and a few words back; it is sent once and stays. */
@Composable
private fun AnswerForm(gift: Gift) {
    val container = LocalContext.current.container
    var sign by rememberSaveable(gift.id) { mutableStateOf(ANSWER_SIGNS.first()) }
    var words by rememberSaveable(gift.id) { mutableStateOf("") }
    Text(stringResource(R.string.gift_answer), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ANSWER_SIGNS.forEach { FilterChip(it == sign, { sign = it }, { Text(it, style = MaterialTheme.typography.titleLarge) }) }
    }
    OutlinedTextField(words, { words = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.gift_answer_words)) })
    Button({
        container.scope.launch { container.modules.save(answerTo(gift, ModuleRepository.newId(), sign, words, container.clock.instant())) }
    }) { Text(stringResource(R.string.gift_answer_send)) }
}

/** After its moment the sender sees what was given; the receiver may have opened it already, so nothing changes any more. */
@Composable
private fun GivenGift(gift: Gift, files: List<GiftFile>, answer: Gift?, onAgain: () -> Unit) {
    val container = LocalContext.current.container
    var open by rememberSaveable(gift.id) { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    if (!open) {
        GiftRow(gift, gift.title, if (answer != null) stringResource(R.string.gift_state_answered, answer.title) else stringResource(if (gift.pendingSync) R.string.gift_state_pending else R.string.gift_state_given)) { open = true }
        return
    }
    InfoCard(R.string.gift_from_you) {
        GiftContents(gift, files)
        if (answer != null) Answer(R.string.gift_their_answer, answer)
        Text(stringResource(R.string.gift_given), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onAgain) { Text(stringResource(R.string.gift_use_again)) }
            TextButton({ open = false }) { Text(stringResource(R.string.gift_fold)) }
            TextButton({ asking = true }) { Text(stringResource(R.string.delete_entry)) }
        }
    }
    if (asking) Ask(R.string.gift_delete_ask, { asking = false }) { container.scope.launch { container.modules.save(gift.copy(deleted = true)) } }
}

@Composable
private fun GiftSettings() {
    val container = LocalContext.current.container
    val reminders = container.giftReminders
    val choices by reminders.choices.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    fun change(to: app.hamrah.prayer.data.GiftChoices) { container.scope.launch { reminders.change(to) } }
    HamrahCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.gift_settings), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            TextButton({ open = !open }) { Text(stringResource(if (open) R.string.gift_fold else R.string.gift_unfold)) }
        }
        if (!open) return@HamrahCard
        SwitchRow(R.string.gift_tell, choices.tellOpening, R.string.gift_tell_note) { change(choices.copy(tellOpening = it)) }
        Text(stringResource(R.string.gift_prepare_before), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 3, 7, 14).forEach { days ->
                FilterChip(choices.prepareDays == days, { change(choices.copy(prepareDays = days)) }, {
                    Text(if (days == 0) stringResource(R.string.gift_never) else pluralStringResource(R.plurals.count_days, days, days))
                })
            }
        }
        Text(stringResource(R.string.gift_new_ones), style = MaterialTheme.typography.titleSmall)
        MinuteButton(R.string.gift_time, choices.opensAt) { change(choices.copy(opensAt = it)) }
        WrapChoice(choices.wrap) { change(choices.copy(wrap = it)) }
        EffectChoice(choices.effect) { change(choices.copy(effect = it)) }
    }
}
