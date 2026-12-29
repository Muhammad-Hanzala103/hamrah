// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import android.os.SystemClock
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextOverflow
import app.hamrah.prayer.data.arabicIn
import app.hamrah.prayer.ui.theme.UrduFont
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.State
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.R
import app.hamrah.prayer.audio.SpeakerProblem
import app.hamrah.prayer.audio.Spoken
import app.hamrah.prayer.audio.Voice
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Point
import app.hamrah.prayer.data.TextLanguage
import app.hamrah.prayer.data.TextSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Listening, speaking and the choice of language, the same on every page.

internal val TextLanguage.voice
    get() = when (this) {
        TextLanguage.ENGLISH -> Voice.ENGLISH
        TextLanguage.URDU, TextLanguage.ROMAN -> Voice.URDU
        TextLanguage.ARABIC -> Voice.ARABIC
    }

/** Roman Urdu is Urdu to the ear, so its Urdu text is read. */
internal fun spoken(texts: List<String>, language: TextLanguage): Spoken =
    if (language == TextLanguage.ROMAN) Spoken(texts[TextLanguage.URDU.ordinal], Voice.URDU, texts[language.ordinal])
    else Spoken(texts[language.ordinal], language.voice)

/** An answer of Rafiq. Its language is that of the text, which can be older than the language of the app now. */
internal suspend fun AppContainer.spokenAnswer(text: String, language: TextLanguage): Spoken = withContext(Dispatchers.IO) {
    when {
        text.any { it in '\u0600'..'\u06FF' } -> Spoken(text, if (language == TextLanguage.ARABIC) Voice.ARABIC else Voice.URDU)
        language == TextLanguage.ROMAN || romanUrdu.isRoman(text) -> Spoken(romanUrdu.toUrdu(text), Voice.URDU, text)
        else -> Spoken(text, Voice.ENGLISH)
    }
}

/** The words of a search in their plain form; every text shown inside the results marks them. */
internal val LocalSought = staticCompositionLocalOf { emptyList<String>() }

private val WORDS = Regex("\\S+")

/** Where the words sought stand in [text], in any of the scripts. */
internal fun placesOf(text: String, sought: List<String>): List<IntRange> = if (sought.isEmpty()) emptyList() else
    WORDS.findAll(text).filter { word -> TextSearch.normal(word.value).let { plain -> sought.any { it in plain } } }.map { it.range }.toList()

/** Where in [text] the voice is right now. It is read by the drawing only: a word more must not lay out a whole page anew. */
@Composable
internal fun spotIn(text: String): State<Pair<Int, Int>?> {
    val speaker = LocalContext.current.container.speaker
    return remember(text) {
        speaker.spot.map { spot -> spot?.takeIf { it.shown == text }?.let { it.start to it.end } }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(null)
}

/**
 * A text that may be read aloud: the word that is said is marked, and the page moves along with it.
 * In a [saying] every word has its vowel signs.
 */
@Composable
internal fun HeardText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    textAlign: TextAlign? = null,
    style: TextStyle = LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    saying: Boolean = false,
) {
    val spot = spotIn(text)
    val shown = foundIn(text)
    val hanging = style.fontFamily == UrduFont
    val spaced = remember(shown, hanging, saying) { if (saying) spacedSaying(shown) else if (hanging) spacedQuotes(shown) else shown }
    val layout = remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        spaced, modifier.following(spot, layout), color = color, textAlign = textAlign, style = style,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis, onTextLayout = { layout.value = it },
    )
}

/** While somebody looks around on the page, the voice does not pull it back. It is followed again a little later. */
internal object Hands : NestedScrollConnection {
    private var last = -PATIENCE
    val areScrolling get() = SystemClock.uptimeMillis() - last < PATIENCE

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) last = SystemClock.uptimeMillis()
        return Offset.Zero
    }

    private const val PATIENCE = 8_000L
}

/** Marks the words at [spot] of the text that [layout] belongs to, and keeps them on the screen, line by line. */
@Composable
internal fun Modifier.following(spot: State<Pair<Int, Int>?>, layout: State<TextLayoutResult?>): Modifier {
    val view = remember { BringIntoViewRequester() }
    val color = MaterialTheme.colorScheme.secondary
    LaunchedEffect(spot, layout) {
        snapshotFlow { spot.value?.let { (start) -> layout.value?.takeIf { start < it.layoutInput.text.length }?.getLineForOffset(start) } }.collect { line ->
            val lines = layout.value ?: return@collect
            if (Hands.areScrolling) return@collect
            if (line == null || line >= lines.lineCount) return@collect
            // Some room around it: the bar at the bottom covers a part of the page.
            val high = lines.getLineBottom(line) - lines.getLineTop(line)
            view.bringIntoView(Rect(0f, lines.getLineTop(line) - high, lines.size.width.toFloat(), lines.getLineBottom(line) + 3 * high))
        }
    }
    // Two sheets: Android shapes hanging letters anew whenever their sheet is drawn, which takes longer than a frame
    // for a long text. So the letters lie on one of their own, and only the mark is drawn again with every word.
    return bringIntoViewRequester(view).graphicsLayer().drawBehind {
        val (from, to) = spot.value ?: return@drawBehind
        val lines = layout.value ?: return@drawBehind
        if (from < to && to <= lines.layoutInput.text.length) markWords(lines, from, to, color)
    }.graphicsLayer()
}

/** A soft colour behind the words and a line under them, so that it does not hang on the colour alone. */
private fun DrawScope.markWords(lines: TextLayoutResult, from: Int, to: Int, color: Color) {
    drawPath(lines.getPathForRange(from, to), color.copy(alpha = 0.28f))
    val stroke = 1.5.dp.toPx()
    for (line in lines.getLineForOffset(from)..lines.getLineForOffset(to - 1)) {
        val first = maxOf(from, lines.getLineStart(line))
        val last = minOf(to, lines.getLineEnd(line, visibleEnd = true))
        if (first >= last) continue
        val box = lines.getPathForRange(first, last).getBounds()
        drawLine(color, Offset(box.left, box.bottom - stroke), Offset(box.right, box.bottom - stroke), stroke)
    }
}

/** Fully vowelled words need more room between them in the Urdu font, or their signs touch. */
private val WORD_ROOM = SpanStyle(letterSpacing = 0.3.em)

internal fun spacedQuotes(text: AnnotatedString): AnnotatedString {
    val quotes = arabicIn(text.text)
    return if (quotes.isEmpty()) text else spaced(text) { at -> quotes.any { at in it } }
}

internal fun spacedSaying(text: AnnotatedString): AnnotatedString = spaced(text) { true }

private fun spaced(text: AnnotatedString, where: (Int) -> Boolean) = buildAnnotatedString {
    append(text)
    text.text.forEachIndexed { at, char -> if (char == ' ' && where(at)) addStyle(WORD_ROOM, at, at + 1) }
}

/** [text] with the words marked that the search was for. */
@Composable
internal fun foundIn(text: String): AnnotatedString {
    val color = MaterialTheme.colorScheme.secondary
    val sought = LocalSought.current
    return remember(text, color, sought) {
        if (sought.isEmpty()) AnnotatedString(text) else buildAnnotatedString {
            append(text)
            placesOf(text, sought).forEach { addStyle(SpanStyle(color = color, fontWeight = FontWeight.Bold), it.first, it.last + 1) }
        }
    }
}

/**
 * Verses of the Quran are not given to the Arabic voice of the phone, which breaks the rules of
 * recitation; only their meaning is read.
 */
internal fun Point.spoken(language: TextLanguage): List<Spoken> = listOfNotNull(
    arabic?.takeIf { !it.startsWith("@") && source?.startsWith("Quran") != true }?.let { Spoken(it, Voice.ARABIC) },
    spoken(texts, language),
)

/** Reads [parts] aloud, or stops. [key] tells one text from another. */
@Composable
fun ListenButton(key: String, modifier: Modifier = Modifier, parts: suspend () -> List<Spoken>) {
    val speaker = LocalContext.current.container.speaker
    val speaking by speaker.speaking.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val active = speaking == key
    IconButton(onClick = { if (active) speaker.stop() else scope.launch { speaker.toggle(key, parts()) } }, modifier) {
        Icon(
            if (active) Glyphs.Stop else Glyphs.Listen, stringResource(if (active) R.string.stop_listening else R.string.listen),
            Modifier.size(24.dp), tint = MaterialTheme.colorScheme.secondary,
        )
    }
}

/** Says why nothing is heard, once per attempt. */
@Composable
fun SpeakerProblems() {
    val context = LocalContext.current
    val problem by context.container.speaker.problem.collectAsStateWithLifecycle()
    LaunchedEffect(problem) {
        when (problem) {
            SpeakerProblem.NO_ENGINE -> context.toast(R.string.speech_no_engine)
            SpeakerProblem.NO_VOICE -> context.toast(R.string.speech_no_voice)
            null -> Unit
        }
    }
}

/** Speaking instead of typing, with the voice typing of the phone in its own window. Asks once before any sound can leave the phone. */
@Composable
fun VoiceButton(modifier: Modifier = Modifier, arabic: Boolean = false, onText: (String) -> Unit) {
    val context = LocalContext.current
    val language = textLanguage()
    val store = context.container.settings
    val scope = rememberCoroutineScope()
    var asking by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(onText)
        }
    }
    fun listen() {
        val tag = when {
            arabic || language == TextLanguage.ARABIC -> "ar-SA"
            language == TextLanguage.ENGLISH -> "en-US"
            else -> "ur-PK"
        }
        try {
            launcher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, tag),
            )
        } catch (_: ActivityNotFoundException) {
            context.toast(R.string.voice_missing)
        }
    }
    RoundIconButton(Glyphs.Mic, stringResource(R.string.speak), {
        scope.launch { if (store.settings.first().voiceAgreed) listen() else asking = true }
    }, modifier)
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.voice_ask)) },
        text = { Text(stringResource(R.string.voice_ask_note)) },
        confirmButton = {
            Button(onClick = {
                asking = false
                scope.launch { store.setVoiceAgreed() }
                listen()
            }) { Text(stringResource(R.string.continue_button)) }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
/** The four languages; the same page comes back in the chosen one. */
@Composable
fun LanguageButton(modifier: Modifier = Modifier) {
    val activity = LocalActivity.current ?: return
    var open by remember { mutableStateOf(false) }
    val current = textLanguage()
    Box(modifier) {
        RoundIconButton(Glyphs.Globe, stringResource(R.string.language), { open = true })
        DropdownMenu(open, { open = false }) {
            listOf(
                Language.ENGLISH to TextLanguage.ENGLISH, Language.URDU to TextLanguage.URDU,
                Language.ROMAN to TextLanguage.ROMAN, Language.ARABIC to TextLanguage.ARABIC,
            ).forEach { (language, texts) ->
                DropdownMenuItem(
                    {
                        Text(
                            stringResource(languageLabel(language)),
                            color = if (texts == current) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    {
                        open = false
                        if (texts != current) Language.change(activity, language)
                    },
                )
            }
        }
    }
}

internal fun Context.toast(@StringRes text: Int) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()