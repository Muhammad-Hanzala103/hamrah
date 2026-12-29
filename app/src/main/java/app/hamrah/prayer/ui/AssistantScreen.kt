// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.assistant.AssistantOptions
import app.hamrah.prayer.assistant.ChatLine
import app.hamrah.prayer.assistant.ChatProblem
import app.hamrah.prayer.assistant.Found
import app.hamrah.prayer.assistant.FoundKind
import app.hamrah.prayer.assistant.RafiqKnows
import app.hamrah.prayer.assistant.QueryMode
import app.hamrah.prayer.assistant.Route
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.TextLanguage
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The conversation with Rafiq. A typed text either searches the app or is a question; both answer
 * here. The list takes whatever height is left, the line for typing stays directly above the
 * keyboard, or above the gesture line without one.
 */
@Composable
fun AssistantScreen(owner: Person, state: TrackerState, settings: Settings, first: String?) {
    val container = LocalContext.current.container
    val talk = container.talk
    val resources = LocalResources.current
    val open = LocalOpen.current
    val language = textLanguage()
    val scope = rememberCoroutineScope()
    val lines by talk.lines.collectAsStateWithLifecycle()
    val asked by talk.open.collectAsStateWithLifecycle()
    var text by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var mode by rememberSaveable { mutableStateOf(QueryMode.RAFIQ) }
    val list = rememberLazyListState()
    val answers = remember(owner, state, settings, resources, language) {
        RafiqAnswers(container, owner, state, settings, resources, language) { open(it, null) }
    }

    fun send(said: String) {
        // While another question is open the text stays in the line, ready to be sent.
        text = if (talk.submit(mode, said, answers)) TextFieldValue() else TextFieldValue(said, TextRange(said.length))
    }

    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!started && first != null) send(first)
        started = true
    }

    // The newest line is number 0, at the lower edge. So it stays there when the keyboard comes.
    var follows by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.distinctUntilChanged().collect { moving ->
            if (!moving) follows = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < 80
        }
    }
    LaunchedEffect(lines.lastOrNull()?.id, asked) {
        // Somebody reading further up is left there; the button below leads back.
        if (follows || lines.lastOrNull()?.mine == true) list.animateScrollToItem(0)
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            LazyColumn(
                Modifier.fillMaxSize(), state = list, reverseLayout = true, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Top),
            ) {
                if (asked != null) item(key = "open") { Waiting(talk::cancel) }
                items(lines.asReversed(), key = { it.id }) { line ->
                    // An older answer may lead to a page that is hidden by now.
                    val links = line.links.filter { link -> Page.entries.firstOrNull { it.name == link.substringBefore("|") }?.let { mayOpen(it, settings.profile) } == true }
                    Bubble(line.copy(links = links), language, asked == null, open, { talk.delete(line) }) { talk.retry(line, answers) }
                }
                item(key = "head") { Head(lines.isEmpty(), { send(it) }) { talk.clear() } }
            }
            if (!follows && lines.isNotEmpty()) {
                FilledTonalButton({ scope.launch { list.animateScrollToItem(0) } }, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)) {
                    Text(stringResource(R.string.rafiq_to_latest))
                }
            }
        }
        // PageFrame has already made room for the keyboard; what is left of the gesture line is added here, once.
        Column(Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp + LocalBarSpace.current), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Segments(QueryMode.entries, mode, { stringResource(if (it == QueryMode.APP) R.string.search_app else R.string.ask_hani) }) { mode = it }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = if (it.text.length <= 800) it else it.copy(it.text.take(800)) }, Modifier.weight(1f).heightIn(max = 150.dp),
                    shape = RoundedCornerShape(26.dp), maxLines = 4,
                    placeholder = { Text(stringResource(if (mode == QueryMode.APP) R.string.search_app else R.string.assistant_hint), maxLines = 1) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { send(text.text) }),
                )
                VoiceButton { said -> if (settings.comfort.voiceCommands) send(said) else text = TextFieldValue(said, TextRange(said.length)) }
                RoundIconButton(Glyphs.Send, stringResource(R.string.assistant_send), { send(text.text) }, enabled = text.text.isNotBlank() && asked == null)
            }
        }
    }
}

@Composable
private fun Waiting(onCancel: () -> Unit) = HamrahCard(Modifier.fillMaxWidth(0.94f).semantics { liveRegion = LiveRegionMode.Polite }, padding = 12.dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(22.dp))
        Text(stringResource(R.string.assistant_thinking), Modifier.weight(1f))
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

/** Rafiq's greeting, the examples and everything there is to choose. */
@Composable
private fun Head(isNew: Boolean, onAsk: (String) -> Unit, onForget: () -> Unit) {
    val options by LocalContext.current.container.assistant.options.collectAsStateWithLifecycle()
    var showOptions by rememberSaveable { mutableStateOf(false) }
    var sure by remember { mutableStateOf(false) }
    HamrahCard(Modifier.animateContentSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Art(R.drawable.rafiq, 58.dp)
            Text(stringResource(R.string.assistant_hello), Modifier.weight(1f))
        }
        if (isNew) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                stringArrayResource(R.array.assistant_examples).forEach { example -> SuggestionChip({ onAsk(example) }, { Text(example) }) }
            }
        }
        Row {
            TextButton(onClick = { showOptions = !showOptions }) { Text(stringResource(if (showOptions) R.string.hide else R.string.assistant_options)) }
            if (!isNew) {
                TextButton(onClick = { if (sure) onForget() else sure = true }) {
                    Text(stringResource(if (sure) R.string.rafiq_forget_sure else R.string.assistant_forget), color = if (sure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (!showOptions) {
            Text(
                stringResource(if (options.approved.isEmpty()) R.string.rafiq_only_app else R.string.rafiq_online_note),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary,
            )
        }
        if (showOptions) OptionsPart(options)
    }
}

@Composable
private fun Bubble(
    line: ChatLine, language: TextLanguage, isIdle: Boolean, onOpen: (Page, String?) -> Unit, onDelete: () -> Unit, onRetry: () -> Unit,
) = Box(Modifier.fillMaxWidth(), contentAlignment = if (line.mine) Alignment.CenterEnd else Alignment.CenterStart) {
    val app = LocalContext.current.container
    var chosen by remember { mutableStateOf(false) }
    HamrahCard(Modifier.fillMaxWidth(if (line.mine) 0.8f else 0.94f), onClick = { chosen = !chosen }, padding = 14.dp) {
        HeardText(line.text, color = if (line.mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, style = LocalTextStyle.current.of(line.text))
        if (!line.mine) {
            FoundParts(line.found, onOpen)
            Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    line.links.forEach { link ->
                        val page = Page.entries.firstOrNull { it.name == link.substringBefore("|") } ?: return@forEach
                        AssistChip({ onOpen(page, link.substringAfter("|", "").ifEmpty { null }) }, { Text(stringResource(page.title)) })
                    }
                    if (line.retry != null) TextButton(onClick = onRetry, enabled = isIdle) { Text(stringResource(R.string.rafiq_retry)) }
                }
                ListenButton("chat-${line.id}") { listOf(app.spokenAnswer(line.text, language)) }
            }
            if (line.online) {
                Text(
                    stringResource(R.string.assistant_online_mark), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (chosen) TextButton(onClick = onDelete) { Text(stringResource(R.string.rafiq_delete_line)) }
    }
}

/** Results in their groups; the first few of each, and the others on request. */
@Composable
private fun FoundParts(found: List<Found>, onOpen: (Page, String?) -> Unit) {
    FoundKind.entries.forEach { kind ->
        val hits = found.filter { it.kind == kind }
        if (hits.isEmpty()) return@forEach
        var all by remember(hits.size) { mutableStateOf(false) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(kindLabel(kind)), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            (if (all) hits else hits.take(SHOWN)).forEach { FoundRow(it, onOpen) }
            if (!all && hits.size > SHOWN) TextButton(onClick = { all = true }) { Text(stringResource(R.string.show_all, hits.size)) }
        }
    }
}

private const val SHOWN = 3

private fun kindLabel(kind: FoundKind) = when (kind) {
    FoundKind.PLACE -> R.string.found_places
    FoundKind.RECORD -> R.string.found_records
    FoundKind.TOPIC -> R.string.search_topics
    FoundKind.QURAN -> R.string.quran_title
    FoundKind.HADITH -> R.string.hadith_title
}

@Composable
private fun OptionsPart(options: AssistantOptions) {
    val container = LocalContext.current.container
    val store = container.assistant
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SwitchRow(R.string.rafiq_history, options.history, R.string.rafiq_history_note) { on -> store.update { it.copy(history = on) } }
        SwitchRow(R.string.rafiq_bubble, options.bubble, R.string.rafiq_bubble_note) { on -> store.update { it.copy(bubble = on) } }
        if (options.bubble) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("HOME" to R.string.tab_home, "PRAYERS" to R.string.today_title, "EXPLORE" to R.string.explore_title, "ME" to R.string.tab_me).forEach { (name, label) ->
                val on = name in options.bubbleOn
                FilterChip(on, { store.update { it.copy(bubbleOn = if (on) it.bubbleOn - name else it.bubbleOn + name) } }, { Text(stringResource(label)) })
            }
        }
        Text(stringResource(R.string.assistant_online), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.assistant_privacy), style = MaterialTheme.typography.bodySmall)
        val problem by produceState<ChatProblem?>(null) { value = container.rafiq.refresh() }
        val routes by container.rafiq.routes.collectAsStateWithLifecycle()
        val open = LocalOpen.current
        when {
            problem == ChatProblem.NOT_SET_UP -> Text(stringResource(R.string.rafiq_not_set_up), color = MaterialTheme.colorScheme.secondary)
            problem == ChatProblem.SIGN_IN -> {
                Text(stringResource(R.string.rafiq_sign_in), color = MaterialTheme.colorScheme.secondary)
                TextButton(onClick = { open(Page.ACCOUNT, null) }) { Text(stringResource(Page.ACCOUNT.title)) }
            }
            problem != null -> Text(stringResource(if (problem == ChatProblem.OFFLINE) R.string.assistant_offline else R.string.assistant_busy), color = MaterialTheme.colorScheme.secondary)
            routes == null -> Text(stringResource(R.string.assistant_thinking))
            routes.orEmpty().isEmpty() -> Text(stringResource(R.string.rafiq_no_route), color = MaterialTheme.colorScheme.secondary)
        }
        routes?.takeIf { it.isNotEmpty() }?.let { OnlinePart(it, options.approved) { approved -> store.update { all -> all.copy(approved = approved) } } }
        if (options.approved.isNotEmpty()) {
            SwitchRow(R.string.assistant_remember, options.remember, R.string.assistant_remember_note) { on -> store.update { it.copy(remember = on) } }
            Text(stringResource(R.string.rafiq_knows), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.rafiq_knows_note), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RafiqKnows.entries.forEach { fact ->
                    val on = fact in options.knows
                    FilterChip(on, { store.update { it.copy(knows = if (on) it.knows - fact else it.knows + fact) } }, {
                        Text(stringResource(when (fact) {
                            RafiqKnows.PROFILE -> R.string.rafiq_knows_profile
                            RafiqKnows.PRAYERS -> R.string.rafiq_knows_prayers
                            RafiqKnows.FASTS -> R.string.rafiq_knows_fasts
                        }))
                    })
                }
            }
        }
    }
}

/**
 * One switch for all services: when the first cannot answer, the next one does. They are named here once,
 * because the switch is the consent to them; an answer does not say which of them wrote it.
 */
@Composable
private fun OnlinePart(routes: List<Route>, approved: Set<String>, onChange: (Set<String>) -> Unit) {
    val names = routes.map { it.provider }.distinct().joinToString(", ")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.online_answers), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(if (routes.any { it.mayTrain }) R.string.online_may_train else R.string.online_not_kept, ltr(names)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // A service that was added later needs a new consent: the switch is off until then.
        Switch(routes.all { it.id in approved }, { on -> onChange(if (on) routes.map { it.id }.toSet() else emptySet()) })
    }
}
