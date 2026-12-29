// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.assistant

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What is done with a typed text. */
enum class QueryMode { APP, RAFIQ }

/** Who answers. [notice] gives the text for an answer that did not come. */
interface Answers {
    suspend fun inApp(text: String): ChatLine
    suspend fun byRafiq(text: String, before: List<ChatLine>): ChatLine
    fun notice(stop: Stop): String
}

enum class Stop { CANCELLED, TIMEOUT, FAILED }

/**
 * The conversation and the one question that is open, shared by the search page and the chat. It
 * belongs to the app, not to a page, so turning the phone neither loses nor repeats a question.
 */
class Talk(
    private val history: History,
    private val scope: CoroutineScope,
    private val limit: Duration = 70.seconds,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var lastId = 0L
    private var job: Job? = null

    private val mutableLines = MutableStateFlow(numbered(history.recall()))
    val lines: StateFlow<List<ChatLine>> = mutableLines.asStateFlow()

    /** The question being answered. */
    private val mutableOpen = MutableStateFlow<String?>(null)
    val open: StateFlow<String?> = mutableOpen.asStateFlow()

    private fun nextId() = maxOf(clock(), lastId + 1).also { lastId = it }

    private fun numbered(old: List<ChatLine>) = old.map { it.copy(id = nextId()) }

    /** False when nothing was typed or another question is still open; the text then stays where it is. */
    fun submit(mode: QueryMode, text: String, answers: Answers): Boolean {
        val question = text.trim()
        if (question.isEmpty() || mutableOpen.value != null) return false
        val before = lines.value
        add(ChatLine(true, question))
        mutableOpen.value = question
        job = scope.launch {
            var stop: Stop? = Stop.CANCELLED
            try {
                val answer = withTimeoutOrNull(limit) { if (mode == QueryMode.APP) answers.inApp(question) else answers.byRafiq(question, before) }
                stop = if (answer == null) Stop.TIMEOUT else null
                if (answer != null) add(answer)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Whatever went wrong, the question must not hang open.
                stop = Stop.FAILED
            } finally {
                stop?.let { add(ChatLine(false, answers.notice(it), retry = question)) }
                mutableOpen.value = null
            }
        }
        return true
    }

    fun cancel() {
        job?.cancel()
    }

    /** Asks once more; the line that offered it goes away together with its question. */
    fun retry(line: ChatLine, answers: Answers): Boolean {
        val question = line.retry ?: return false
        if (mutableOpen.value != null) return false
        val at = lines.value.indexOfFirst { it.id == line.id }
        change { all -> all.filterIndexed { index, _ -> index != at && !(index == at - 1 && all[index].mine) } }
        return submit(QueryMode.RAFIQ, question, answers)
    }

    /** One line, or a question with everything that answered it. */
    fun delete(line: ChatLine) = change { all ->
        val at = all.indexOfFirst { it.id == line.id }
        if (at < 0) return@change all
        val until = if (!line.mine) at + 1 else (at + 1..all.size).first { it == all.size || all[it].mine }
        all.take(at) + all.drop(until)
    }

    fun clear() {
        cancel()
        mutableLines.value = emptyList()
        history.forget()
    }

    private fun add(line: ChatLine) = change { it + line.copy(id = nextId()) }

    private fun change(edit: (List<ChatLine>) -> List<ChatLine>) {
        mutableLines.update(edit)
        if (lines.value.isEmpty()) history.forget() else history.remember(lines.value)
    }

    companion object {
        /** Earlier questions that went online, with their answers. Nothing the phone answered itself is among them. */
        fun context(before: List<ChatLine>, pairs: Int = 3): List<ChatLine> =
            before.zipWithNext().filter { (question, answer) -> question.mine && answer.online && !Questions.isPrivate(question.text) }
                .takeLast(pairs).flatMap { it.toList() }
    }
}