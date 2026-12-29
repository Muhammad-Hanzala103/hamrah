// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.Goal
import app.hamrah.prayer.data.GoalKind
import app.hamrah.prayer.data.Group
import app.hamrah.prayer.data.Khatm
import app.hamrah.prayer.data.KhatmPart
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Projects
import app.hamrah.prayer.sync.CloudAnswer
import app.hamrah.prayer.sync.PartChange
import app.hamrah.prayer.sync.SupabaseCloud
import java.time.LocalDate
import kotlinx.coroutines.launch

// What a group does together: one reading of the Quran, or one number that everybody adds to.

private typealias ProjectChange = (done: () -> Unit, change: suspend SupabaseCloud.() -> Projects) -> Unit

/** The frame of both pages: nothing here works without an account and a group. */
@Composable
private fun TogetherPage(owner: Person, intro: Int, art: Int, onOpen: (Page, String?) -> Unit, content: @Composable (Circle, Projects, Asking, ProjectChange) -> Unit) {
    val container = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val sync by container.sync.state.collectAsStateWithLifecycle()
    val projects by container.projects.state.collectAsStateWithLifecycle()
    val circle = rememberCircle()
    val asking = remember { Asking() }
    fun change(done: () -> Unit, change: suspend SupabaseCloud.() -> Projects) {
        if (asking.busy) return
        asking.busy = true
        scope.launch {
            val answer = container.sync.together(change)
            asking.message = if (answer == CloudAnswer.REFUSED) R.string.tg_refused else answerText(answer)
            if (answer == CloudAnswer.DONE) done()
            asking.busy = false
        }
    }
    PageColumn {
        PageCard(art) { Text(stringResource(intro)) }
        when {
            sync.account == null && !container.active.isPreview -> SyncCard(owner)
            circle.me?.isApproved == false -> ChildWaits()
            circle.groups.isEmpty() -> InfoCard(R.string.groups_title, R.drawable.art_partner) {
                Text(stringResource(R.string.tg_needs_group))
                Button(onClick = { onOpen(Page.GROUPS, null) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.groups_title)) }
            }
            else -> {
                asking.message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                content(circle, projects, asking, ::change)
            }
        }
    }
}

private fun Circle.groupOf(id: String): Group? = groups.firstOrNull { it.id == id }

@Composable
private fun EndsLine(group: Group?, ends: LocalDate?) {
    val until = ends?.let { stringResource(R.string.tg_until, LocalContext.current.formatDate(it)) }
    Text(
        listOfNotNull(group?.name, until).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** For which group, how it is called and until when; [extra] is what only one of the pages asks for. */
@Composable
private fun StartDialog(
    title: Int, circle: Circle, busy: Boolean, ready: Boolean, onClose: () -> Unit, extra: @Composable () -> Unit = {}, onStart: (Group, String, LocalDate?) -> Unit,
) {
    var group by remember { mutableStateOf(circle.groups.first()) }
    var name by rememberSaveable { mutableStateOf("") }
    var ends by remember { mutableStateOf<LocalDate?>(null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (circle.groups.size > 1) OneLine(circle.groups.indexOf(group), count = circle.groups.size) { index ->
                    val item = circle.groups[index]
                    FilterChip(item == group, { group = item }, { Text(item.name) })
                }
                extra()
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.tg_name)) }, singleLine = true)
                DateButton(R.string.tg_ends, ends) { ends = it }
            }
        },
        confirmButton = { Button(enabled = ready && !busy, onClick = { onStart(group, name.trim(), ends) }) { Text(stringResource(R.string.tg_start)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The thirty paras of a khatm, shared out among a group. */
@Composable
fun KhatmPage(owner: Person, onOpen: (Page, String?) -> Unit) = TogetherPage(owner, R.string.kh_intro, R.drawable.art_quran, onOpen) { circle, projects, asking, change ->
    var starting by remember { mutableStateOf(false) }
    projects.khatms.forEach { khatm -> KhatmCard(khatm, circle, asking, change, onOpen) }
    GoldButton(stringResource(R.string.kh_start), { starting = true }, Modifier.fillMaxWidth(), enabled = !asking.busy)
    Text(stringResource(R.string.kh_note), style = MaterialTheme.typography.bodySmall)
    if (starting) StartDialog(R.string.kh_start, circle, asking.busy, true, { starting = false }) { group, name, ends ->
        change({ starting = false }) { startKhatm(group.id, name, ends) }
    }
}

@Composable
private fun KhatmCard(khatm: Khatm, circle: Circle, asking: Asking, change: ProjectChange, onOpen: (Page, String?) -> Unit) {
    val me = circle.me?.id
    val group = circle.groupOf(khatm.group)
    var chosen by rememberSaveable(khatm.id) { mutableStateOf<Int?>(null) }
    var ending by remember { mutableStateOf(false) }
    HamrahCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ProgressRing(khatm.done / 30f, 72.dp) { Text(ltr("${khatm.done}/30"), style = MaterialTheme.typography.titleSmall) }
            Column(Modifier.weight(1f)) {
                Text(khatm.title.ifEmpty { stringResource(R.string.kh_title) }, style = MaterialTheme.typography.titleLarge)
                EndsLine(group, khatm.ends)
                Text(
                    if (khatm.isComplete) stringResource(R.string.kh_complete) else stringResource(R.string.kh_free, khatm.free),
                    color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall,
                )
            }
        }
        khatm.parts.chunked(PARAS_IN_ROW).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { part -> ParaDisc(part, part.person == me && me != null, part.part == chosen, nameOf(part.person, circle), Modifier.weight(1f)) { chosen = part.part.takeIf { it != chosen } } }
                repeat(PARAS_IN_ROW - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        khatm.parts.firstOrNull { it.part == chosen }?.let { part ->
            ParaActions(khatm, part, me, nameOf(part.person, circle), asking, change, onOpen)
        } ?: khatm.openOf(me).let { open ->
            if (open.isNotEmpty()) Text(stringResource(R.string.kh_yours, ltr(open.joinToString(", "))), style = MaterialTheme.typography.titleSmall)
            else if (!khatm.isComplete) Text(stringResource(R.string.kh_tap), style = MaterialTheme.typography.bodySmall)
        }
        if (khatm.by == me || group?.isAdmin(me) == true) TextButton(onClick = { ending = true }) { Text(stringResource(R.string.kh_end)) }
    }
    if (ending) YesNo(R.string.kh_end, R.string.kh_end_note, { ending = false }) { change({}) { endKhatm(khatm.id) } }
}

private const val PARAS_IN_ROW = 6

@Composable
private fun nameOf(id: String?, circle: Circle): String = when (id) {
    null -> stringResource(R.string.kh_open)
    circle.me?.id -> stringResource(R.string.person_me)
    else -> circle.people.firstOrNull { it.id == id }?.name ?: stringResource(R.string.person_gone)
}

@Composable
private fun ParaDisc(part: KhatmPart, isMine: Boolean, chosen: Boolean, name: String, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val spoken = stringResource(R.string.quran_para, part.part) + ", " + name + if (part.done) ", " + stringResource(R.string.kh_read) else ""
    val fill = when {
        part.done -> scheme.primary
        part.person != null -> scheme.primaryContainer
        else -> Color.Transparent
    }
    Box(
        modifier.heightIn(min = 44.dp).clip(CircleShape).background(fill)
            .border(if (chosen || isMine) 2.4.dp else 1.2.dp, if (chosen || isMine) scheme.secondary else scheme.outlineVariant, CircleShape)
            .clickable(onClick = onClick).semantics { contentDescription = spoken },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "${part.part}", style = MaterialTheme.typography.titleSmall,
            color = if (part.done) scheme.onPrimary else if (part.person != null) scheme.onPrimaryContainer else scheme.onSurface,
        )
    }
}

@Composable
private fun ParaActions(khatm: Khatm, part: KhatmPart, me: String?, name: String, asking: Asking, change: ProjectChange, onOpen: (Page, String?) -> Unit) {
    fun set(wanted: PartChange) = change({}) { setPart(khatm.id, part.part, wanted) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.quran_para, part.part) + " · " + name + if (part.done) " · " + stringResource(R.string.kh_read) else "", style = MaterialTheme.typography.titleMedium)
        val isMine = me != null && part.person == me
        if (part.person == null) Button(enabled = !asking.busy, onClick = { set(PartChange.TAKE) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.kh_take)) }
        if (isMine && !part.done) Button(enabled = !asking.busy, onClick = { set(PartChange.DONE) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.kh_done)) }
        if (part.person == null || isMine) OutlinedButton(onClick = { onOpen(Page.QURAN, "para:${part.part}") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.kh_open_para)) }
        if (isMine) Row {
            if (part.done) TextButton(enabled = !asking.busy, onClick = { set(PartChange.NOT_DONE) }) { Text(stringResource(R.string.kh_not_done)) }
            else TextButton(enabled = !asking.busy, onClick = { set(PartChange.GIVE_BACK) }) { Text(stringResource(R.string.kh_give_back)) }
        }
    }
}

internal fun goalLabel(kind: GoalKind) = when (kind) {
    GoalKind.DUROOD -> R.string.gl_durood
    GoalKind.ISTIGHFAR -> R.string.gl_istighfar
    GoalKind.TASBIH -> R.string.gl_tasbih
    GoalKind.KALIMA -> R.string.gl_kalima
    GoalKind.QURAN_PAGES -> R.string.gl_pages
    GoalKind.NAFL -> R.string.gl_nafl
    GoalKind.FASTS -> R.string.gl_fasts
    GoalKind.OTHER -> R.string.gl_other
}

/** A number that a group reaches together. Nobody sees who has added how much. */
@Composable
fun GoalsPage(owner: Person, onOpen: (Page, String?) -> Unit) = TogetherPage(owner, R.string.gl_intro, R.drawable.art_tasbih, onOpen) { circle, projects, asking, change ->
    var starting by remember { mutableStateOf(false) }
    projects.goals.forEach { goal -> GoalCard(goal, circle, asking, change) }
    GoldButton(stringResource(R.string.gl_start), { starting = true }, Modifier.fillMaxWidth(), enabled = !asking.busy)
    Text(stringResource(R.string.gl_note), style = MaterialTheme.typography.bodySmall)
    if (starting) {
        var kind by rememberSaveable { mutableStateOf(GoalKind.DUROOD) }
        var target by rememberSaveable { mutableStateOf("${GoalKind.DUROOD.suggestion}") }
        StartDialog(R.string.gl_start, circle, asking.busy, (target.toLongOrNull() ?: 0) > 0, { starting = false }, {
            Choices(GoalKind.entries, kind, ::goalLabel) {
                kind = it
                target = "${it.suggestion}"
            }
            NumberField(R.string.gl_target, target, digits = 9) { target = it }
        }) { group, name, ends -> change({ starting = false }) { startGoal(group.id, kind, name, target.toLongOrNull() ?: 1, ends) } }
    }
}

@Composable
private fun GoalCard(goal: Goal, circle: Circle, asking: Asking, change: ProjectChange) {
    val me = circle.me?.id
    val group = circle.groupOf(goal.group)
    // Counted here first and sent with one tap; without a connection it waits.
    var counted by rememberSaveable(goal.id) { mutableStateOf(0L) }
    var ending by remember { mutableStateOf(false) }
    HamrahCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ProgressRing(goal.progress, 72.dp) { Text(ltr("${(goal.progress * 100).toInt()}%"), style = MaterialTheme.typography.titleSmall) }
            Column(Modifier.weight(1f)) {
                Text(goal.title.ifEmpty { stringResource(goalLabel(goal.kind)) }, style = MaterialTheme.typography.titleLarge)
                if (goal.title.isNotEmpty() && goal.kind != GoalKind.OTHER) Text(stringResource(goalLabel(goal.kind)), style = MaterialTheme.typography.bodyMedium)
                EndsLine(group, goal.ends)
                Text(ltr("%,d / %,d".format(goal.total, goal.target)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary)
                Text(stringResource(R.string.gl_mine, ltr("%,d".format(goal.mine))), style = MaterialTheme.typography.bodySmall)
                if (goal.isReached) Text(stringResource(R.string.gl_reached), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            goal.kind.steps.forEach { step -> OutlinedButton(onClick = { counted = (counted + step).coerceAtMost(MOST_AT_ONCE) }, Modifier.weight(1f)) { Text(ltr("+$step")) } }
        }
        if (counted > 0) {
            GoldButton(stringResource(R.string.gl_add, ltr("%,d".format(counted))), {
                val sent = counted
                change({ counted -= sent }) { addToGoal(goal.id, sent) }
            }, Modifier.fillMaxWidth(), enabled = !asking.busy)
            TextButton(onClick = { counted = 0 }) { Text(stringResource(R.string.gl_clear)) }
        }
        if (goal.by == me || group?.isAdmin(me) == true) TextButton(onClick = { ending = true }) { Text(stringResource(R.string.gl_end)) }
    }
    if (ending) YesNo(R.string.gl_end, R.string.gl_end_note, { ending = false }) { change({}) { endGoal(goal.id) } }
}

/** The server takes no more than this in one go. */
private const val MOST_AT_ONCE = 1_000_000L
