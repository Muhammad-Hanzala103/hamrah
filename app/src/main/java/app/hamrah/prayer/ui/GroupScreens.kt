// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.Group
import app.hamrah.prayer.data.Member
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Relation
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.sync.CloudAnswer
import app.hamrah.prayer.sync.Grant
import app.hamrah.prayer.sync.ShareCategory
import app.hamrah.prayer.sync.SupabaseCloud
import kotlinx.coroutines.launch

internal fun answerText(answer: CloudAnswer): Int? = when (answer) {
    CloudAnswer.DONE -> null
    CloudAnswer.OFFLINE -> R.string.sync_offline
    CloudAnswer.REFUSED -> R.string.group_refused
}

/** What was asked of the server and has not been answered, and what came of the last question. */
internal class Asking {
    var busy by mutableStateOf(false)
    var message by mutableStateOf<Int?>(null)
}

/** Family and friends: the own groups, who is in them, and the ways in. */
@Composable
fun GroupsPage(owner: Person, settings: Settings, onOpen: (Page, String?) -> Unit) {
    val container = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val sync by container.sync.state.collectAsStateWithLifecycle()
    val circle = rememberCircle()
    val asking = remember { Asking() }
    fun ask(done: () -> Unit = {}, change: suspend SupabaseCloud.() -> Circle) {
        if (asking.busy) return
        asking.busy = true
        scope.launch {
            val answer = container.sync.change(change)
            asking.message = answerText(answer)
            if (answer == CloudAnswer.DONE) done()
            asking.busy = false
        }
    }
    PageColumn {
        if (sync.account == null && !container.active.isPreview) {
            PageCard(R.drawable.art_partner) { Text(stringResource(R.string.groups_intro)) }
            SyncCard(owner)
            return@PageColumn
        }
        if (circle.me?.isApproved == false) {
            ChildWaits()
            return@PageColumn
        }
        asking.message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
        // Everybody new is asked about once. Until then they see a name and nothing else.
        circle.people.filter { it.id !in settings.relations }.forEach { Newcomer(it) }
        if (circle.groups.isEmpty()) PageCard(R.drawable.art_partner) { Text(stringResource(R.string.groups_none)) }
        circle.groups.forEach { group -> GroupCard(group, circle, settings, asking, ::ask, onOpen) }
        JoinCard(circle, asking, ::ask)
        if (circle.me?.isChild != true) ChildrenCard(circle, asking, ::ask)
        HamrahCard(onClick = { onOpen(Page.SHARING, null) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Art(R.drawable.art_lock, 44.dp)
                Text(stringResource(R.string.sharing_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(Glyphs.Forward, null)
            }
        }
        Text(stringResource(R.string.groups_note), style = MaterialTheme.typography.bodySmall)
    }
}

private typealias Ask = (done: () -> Unit, change: suspend SupabaseCloud.() -> Circle) -> Unit

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupCard(group: Group, circle: Circle, settings: Settings, asking: Asking, ask: Ask, onOpen: (Page, String?) -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val scope = rememberCoroutineScope()
    val me = circle.me?.id
    val isAdmin = group.isAdmin(me)
    var code by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<Member?>(null) }
    InfoCard(R.string.group, R.drawable.art_partner) {
        Text(group.name, style = MaterialTheme.typography.headlineSmall)
        group.members.forEach { entry ->
            val member = circle.people.firstOrNull { it.id == entry.id }
            val name = if (entry.id == me) stringResource(R.string.person_me) else member?.name ?: return@forEach
            Row(
                Modifier.fillMaxWidth().then(if (member != null) Modifier.pressable(MaterialTheme.shapes.small) { onOpen(Page.PERSON, member.id) } else Modifier),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Art(if (member == null) figureOf(settings.profile) else figureOf(member.avatar), 44.dp)
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium)
                    val notes = listOfNotNull(
                        settings.relations[entry.id]?.let { stringResource(relationLabel(it)) },
                        stringResource(R.string.group_admin).takeIf { entry.isAdmin },
                        stringResource(R.string.group_child).takeIf { member?.isChild == true },
                    )
                    if (notes.isNotEmpty()) Text(notes.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (member != null && isAdmin) TextButton(onClick = { managing = member }) { Text(stringResource(R.string.change)) }
                else if (member != null) Icon(Glyphs.Forward, null)
            }
        }
        if (isAdmin) {
            val shown = code
            if (shown == null) {
                Button(enabled = !asking.busy, onClick = {
                    asking.busy = true
                    scope.launch {
                        val (answer, found) = container.sync.fetch { invite(group.id) }
                        code = found
                        asking.message = answerText(answer)
                        asking.busy = false
                    }
                }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.group_invite)) }
            } else {
                val text = stringResource(R.string.group_invite_text, group.name, shown)
                Text(ltr(shown), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.secondary)
                Text(stringResource(R.string.group_invite_note), style = MaterialTheme.typography.bodySmall)
                Button(onClick = { context.shareText(text) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.group_invite_send)) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (isAdmin) TextButton(onClick = { renaming = true }) { Text(stringResource(R.string.group_rename)) }
            TextButton(onClick = { leaving = true }) { Text(stringResource(R.string.group_leave)) }
        }
    }
    if (renaming) NameDialog(R.string.group_rename, group.name, { renaming = false }) { name -> ask({ renaming = false }) { renameGroup(group.id, name) } }
    if (leaving) YesNo(R.string.group_leave, R.string.group_leave_note, { leaving = false }) { ask({}) { leave(group.id) } }
    managing?.let { member ->
        val admin = group.isAdmin(member.id)
        AlertDialog(
            onDismissRequest = { managing = null },
            title = { Text(member.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!member.isChild) OutlinedButton(onClick = { ask({ managing = null }) { setAdmin(group.id, member.id, !admin) } }, Modifier.fillMaxWidth()) {
                        Text(stringResource(if (admin) R.string.group_admin_take else R.string.group_admin_give))
                    }
                    OutlinedButton(onClick = { ask({ managing = null }) { removeMember(group.id, member.id) } }, Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.group_remove))
                    }
                    Text(stringResource(R.string.group_remove_note), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { managing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun JoinCard(circle: Circle, asking: Asking, ask: Ask) {
    var code by rememberSaveable { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    InfoCard(R.string.group_join, R.drawable.art_key) {
        Text(stringResource(R.string.group_join_note), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(
            code, { code = it.take(16) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.group_code)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        Button(enabled = code.count(Char::isLetterOrDigit) >= 8 && !asking.busy, onClick = { ask({ code = "" }) { join(code) } }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.group_join))
        }
        if (circle.me?.isChild != true) OutlinedButton(enabled = !asking.busy, onClick = { creating = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.group_create))
        }
    }
    if (creating) NameDialog(R.string.group_create, "", { creating = false }) { name -> ask({ creating = false }) { createGroup(name) } }
}

/** For grown-ups: the accounts of children they answer for. */
@Composable
private fun ChildrenCard(circle: Circle, asking: Asking, ask: Ask) {
    var code by rememberSaveable { mutableStateOf("") }
    var releasing by remember { mutableStateOf<Member?>(null) }
    InfoCard(R.string.children_title, R.drawable.art_cradle) {
        Text(stringResource(R.string.children_note), style = MaterialTheme.typography.bodySmall)
        circle.me?.children.orEmpty().forEach { child ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Art(figureOf(child.avatar), 40.dp)
                Text(child.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { releasing = child }) { Text(stringResource(R.string.children_release)) }
            }
        }
        OutlinedTextField(
            code, { code = it.take(16) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.children_code)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false),
        )
        OutlinedButton(enabled = code.count(Char::isLetterOrDigit) >= 8 && !asking.busy, onClick = { ask({ code = "" }) { approveChild(code) } }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.children_approve))
        }
    }
    releasing?.let { child -> YesNo(R.string.children_release, R.string.children_release_note, { releasing = null }) { ask({}) { releaseChild(child.id) } } }
}

/** On the phone of a child: nothing was sent yet, and here is what the grown-up needs. */
@Composable
internal fun ChildWaits() {
    val container = LocalContext.current.container
    var code by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    fun load() = scope.launch {
        val (answer, found) = container.sync.fetch { childCode() }
        code = found
        message = answerText(answer)
    }
    LaunchedEffect(Unit) { load() }
    PageCard(R.drawable.art_cradle) {
        Text(stringResource(R.string.child_waits), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.child_waits_note))
        code?.let { Text(ltr(it), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.secondary) }
        message?.let {
            Text(stringResource(it), color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { load() }) { Text(stringResource(R.string.try_again)) }
        }
        OutlinedButton(onClick = { container.scope.launch { container.sync.run() } }) { Text(stringResource(R.string.child_done)) }
    }
}

/** Somebody new: who they are to the owner, and what the app proposes to show them. Nothing goes out without the second tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Newcomer(member: Member) {
    val container = LocalContext.current.container
    var relation by rememberSaveable(member.id) { mutableStateOf<Relation?>(null) }
    fun done(proposal: Map<ShareCategory, Grant>) {
        val chosen = relation ?: return
        container.scope.launch {
            for ((category, grant) in proposal) container.settings.setGrant(member.person, category) { grant.copy(version = it.version) }
            container.settings.setRelation(member.person, chosen)
            container.sync.request()
        }
    }
    PageCard(figureOf(member.avatar)) {
        Text(stringResource(R.string.newcomer_title, member.name), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.newcomer_note, member.name), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Relation.entries.forEach { item -> FilterChip(item == relation, { relation = item }, { Text(stringResource(relationLabel(item))) }) }
        }
        val chosen = relation ?: return@PageCard
        val proposal = remember(chosen) { Grant.proposal(chosen) }
        if (proposal.isEmpty()) {
            Button(onClick = { done(proposal) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.newcomer_nothing)) }
            return@PageCard
        }
        Text(stringResource(R.string.newcomer_proposal, member.name), style = MaterialTheme.typography.titleSmall)
        proposal.forEach { (category, grant) ->
            Text(
                "• " + stringResource(categoryLabel(category)) + ": " + grant.allowed.sorted().map { stringResource(fieldLabel(it)) }.joinToString(", "),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        GoldButton(stringResource(R.string.newcomer_yes), { done(proposal) }, Modifier.fillMaxWidth())
        TextButton(onClick = { done(emptyMap()) }) { Text(stringResource(R.string.newcomer_nothing)) }
        Text(stringResource(R.string.newcomer_later), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun NameDialog(title: Int, before: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(before) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(title)) },
        text = { OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.group_name)) }, singleLine = true) },
        confirmButton = { Button(enabled = name.isNotBlank(), onClick = { onDone(name.trim()) }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun YesNo(title: Int, note: Int, onClose: () -> Unit, onYes: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text(stringResource(title)) },
    text = { Text(stringResource(note)) },
    confirmButton = {
        Button(onClick = {
            onClose()
            onYes()
        }) { Text(stringResource(title)) }
    },
    dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
)
