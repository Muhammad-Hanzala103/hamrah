// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.hamrah.prayer.container
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** How much of something lies on the phone. [bytes] counts what has arrived, [own] only what belongs to it alone. */
data class Shelf(val done: Int, val all: Int, val bytes: Long, val own: Long = bytes, /** All has arrived and is being put in order. */ val sorting: Boolean = false) {
    /** Never true for a part: every single file is there. */
    val isComplete get() = done == all
}

/** Something large that is kept on the phone when the owner wants it: a surah, a collection of hadiths. */
interface Parcel {
    /** Survives an update of the app: it is the name under which the system keeps the plan. */
    val key: String

    /** The bytes that travel. */
    val size: Long

    /** The room it needs until it is ready. */
    val room: Long get() = size

    fun shelf(): Shelf

    /** Goes on where it stopped, or throws a [FetchException]. */
    suspend fun fetch(onProgress: (Shelf) -> Unit)

    fun remove()
}

enum class Stage { NONE, WAITING, RUNNING, PAUSED, FAILED, DONE }

data class Kept(val stage: Stage, val shelf: Shelf, val problem: FetchProblem? = null) {
    companion object {
        /** [planned] tells that the system still has the work on its list. */
        fun of(shelf: Shelf, planned: Boolean, running: Boolean, problem: FetchProblem?) = Kept(
            when {
                shelf.isComplete -> Stage.DONE
                planned && running -> Stage.RUNNING
                planned -> Stage.WAITING
                problem != null -> Stage.FAILED
                shelf.own > 0 -> Stage.PAUSED
                else -> Stage.NONE
            },
            shelf, problem,
        )
    }
}

/**
 * Keeps [Parcel]s for the time without a connection. The system holds the plan, so a download goes on
 * after the app was closed or the connection was gone; what has arrived is never fetched twice.
 */
class Downloads(private val context: Context, private val scope: CoroutineScope, private val parcelOf: (String) -> Parcel?) {
    private data class Live(val shelf: Shelf? = null, val problem: FetchProblem? = null, val turn: Int = 0)

    private val live = MutableStateFlow<Map<String, Live>>(emptyMap())
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val oneAtATime = Mutex()
    private val work get() = WorkManager.getInstance(context)

    private fun lock(key: String) = locks.getOrPut(key) { Mutex() }
    private fun set(key: String, change: (Live) -> Live) = live.update { it + (key to change(it[key] ?: Live())) }

    fun watch(parcel: Parcel): Flow<Kept> = combine(
        work.getWorkInfosForUniqueWorkFlow(parcel.key).map { infos -> infos.any { !it.state.isFinished } }.distinctUntilChanged(),
        live.map { it[parcel.key] ?: Live() }.distinctUntilChanged(),
    ) { planned, now -> Kept.of(now.shelf ?: parcel.shelf(), planned, now.shelf != null, now.problem) }
        .distinctUntilChanged().flowOn(Dispatchers.IO)

    /** Begins, goes on or tries again: all three are the same. */
    fun start(parcel: Parcel) {
        set(parcel.key) { it.copy(problem = null) }
        work.enqueueUniqueWork(
            parcel.key, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ParcelWorker>().setInputData(workDataOf(KEY to parcel.key))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.LINEAR, Duration.ofSeconds(15)).build(),
        )
    }

    /** What has arrived stays. */
    fun pause(parcel: Parcel) {
        work.cancelUniqueWork(parcel.key)
    }

    /** Ends a download, or removes what was kept. */
    fun remove(parcel: Parcel) {
        work.cancelUniqueWork(parcel.key)
        // The one that is still writing lets go first.
        scope.launch(Dispatchers.IO) { change(parcel.key) { parcel.remove() } }
    }

    /** Does something with the files of [key] while nobody else writes them, and lets the screens look again. */
    suspend fun <T> change(key: String, block: suspend () -> T): T = withContext(Dispatchers.IO) {
        lock(key).withLock { block() }.also { set(key) { Live(turn = it.turn + 1) } }
    }

    /** Null when all is there, otherwise what went wrong. */
    internal suspend fun run(key: String): FetchProblem? {
        val parcel = parcelOf(key) ?: return null
        return oneAtATime.withLock {
            lock(key).withLock {
                var problem: FetchProblem? = null
                try {
                    withContext(Dispatchers.IO) {
                        // Better told before the first byte than after a hundred files.
                        if (parcel.room - parcel.shelf().bytes + SPARE > context.filesDir.usableSpace) throw FetchException(FetchProblem.FULL)
                        var shown = 0L
                        parcel.fetch { shelf ->
                            // Often enough to be seen moving, seldom enough not to redraw all the time.
                            val now = System.nanoTime()
                            if (now - shown > 150_000_000L || shelf.sorting) {
                                shown = now
                                set(key) { it.copy(shelf = shelf, problem = null) }
                            }
                        }
                    }
                } catch (failed: FetchException) {
                    problem = failed.problem
                } finally {
                    set(key) { Live(problem = problem, turn = it.turn + 1) }
                }
                problem
            }
        }
    }

    internal companion object {
        const val KEY = "key"
        private const val SPARE = 50L * 1024 * 1024
    }
}

class ParcelWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (applicationContext.container.downloads.run(inputData.getString(Downloads.KEY).orEmpty())) {
        null -> Result.success()
        FetchProblem.OFFLINE, FetchProblem.SERVER -> if (runAttemptCount < 8) Result.retry() else Result.failure()
        FetchProblem.DAMAGED, FetchProblem.FULL -> Result.failure()
    }
}
