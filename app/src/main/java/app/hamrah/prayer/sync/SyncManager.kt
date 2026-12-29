// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.withTransaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.hamrah.prayer.container
import app.hamrah.prayer.data.ActiveAccount
import app.hamrah.prayer.data.Birthdays
import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.CircleStore
import app.hamrah.prayer.data.HamrahDatabase
import app.hamrah.prayer.data.ModuleRepository
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.ProjectStore
import app.hamrah.prayer.data.Projects
import app.hamrah.prayer.data.Recitation
import app.hamrah.prayer.data.SettingsStore
import app.hamrah.prayer.data.isDraft
import app.hamrah.prayer.secure.AccountKeyStore
import app.hamrah.prayer.secure.AccountKeys
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException

enum class SyncOutcome { DONE, FILES_PENDING, OFFLINE, REFUSED, FAILED, SIGNED_OUT, NEEDS_CODE, WAITS_FOR_GUARDIAN }

/** After [SWITCHED] the app has to start anew to show the profile of the other account. [RESTORED]: records of before came back.
 * [NO_DRIVE]: signed in, but the key could not be put into the Drive of the owner. */
enum class SignInResult { DONE, RESTORED, NO_DRIVE, FAILED, OFFLINE, NO_BROWSER, SWITCHED }

/** What came of something that was asked of the server at once. */
enum class CloudAnswer { DONE, OFFLINE, REFUSED }

data class SyncState(
    val configured: Boolean,
    /** The address of the account; null while nobody is signed in. */
    val account: String?,
    val running: Boolean = false,
    val outcome: SyncOutcome? = null,
    val finishedAt: Instant? = null,
    /** When everything of this account was last exchanged, also before a restart. */
    val lastSuccess: Instant? = null,
    /** The recovery code has not been written down yet, as far as the app was told. */
    val codeUnsaved: Boolean = false,
    /** The key waits in the Drive of the owner, so that signing in is enough on the next phone. */
    val inDrive: Boolean = false,
)

/** Signs in, keeps the keys of the account and decides when to sync. */
class SyncManager(
    private val context: Context,
    private val database: HamrahDatabase,
    private val settings: SettingsStore,
    modules: ModuleRepository,
    private val active: ActiveAccount,
    private val supabaseOf: (suffix: String) -> SupabaseClient,
    private val keys: AccountKeyStore,
    private val people: CircleStore,
    private val projects: ProjectStore,
    private val clock: Clock,
    private val cards: CardExchange,
    private val choices: Choices,
    private val drive: KeyPlace,
    private val onSwitch: suspend (suffix: String) -> Unit,
    private val onSignOut: suspend () -> Unit,
    /** False in a preview with invented people, which then has no connection at all. */
    private val enabled: Boolean,
    private val onSynced: suspend () -> Unit,
) {
    private val supabase = supabaseOf(active.suffix)
    val cloud = SupabaseCloud(supabase)
    private val files = SupabaseFiles(context, supabase, modules)
    private val notes = context.getSharedPreferences("sync_notes${active.suffix}", Context.MODE_PRIVATE)
    private val cursors = object : SyncCursors {
        override fun get(path: String) = notes.getLong(path, 0)
        override fun set(path: String, value: Long) = notes.edit().putLong(path, value).apply()
    }

    private val running = Mutex()
    private val changed = AtomicBoolean(false)

    /** How often a key came back from the Drive since the start. */
    @Volatile
    private var broughtKey = 0
    private val mutableState = MutableStateFlow(
        SyncState(
            configured = enabled && supabase.isConfigured, account = address(),
            lastSuccess = notes.getLong(LAST_SUCCESS, 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
            codeUnsaved = notes.getBoolean(CODE_UNSAVED, false), inDrive = notes.getBoolean(IN_DRIVE, false),
        ),
    )
    val state: StateFlow<SyncState> = mutableState.asStateFlow()

    private fun address() = supabase.session?.let { it.email.ifEmpty { it.userId.take(8) } }.takeIf { enabled }

    private fun engine(keys: AccountKeys) = SyncEngine(
        database.backupDao(), { block -> database.withTransaction { block() } }, cloud, files, cursors, keys, cards, choices,
        kept = { settings.settings.first().let { Kept(health = it.keepHealth, fasts = it.keepHealth || !it.isWoman) } },
    )

    // Signing in

    /** Opens the page of Google in the browser of the phone. It comes back through [finishSignIn]. */
    fun openSignIn(): SignInResult? = try {
        context.startActivity(Intent(Intent.ACTION_VIEW, supabase.signInPage()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (_: ActivityNotFoundException) {
        SignInResult.NO_BROWSER
    }

    /** [answer] is the address the browser came back with. */
    suspend fun finishSignIn(answer: Uri): SignInResult {
        val code = answer.getQueryParameter("code") ?: return SignInResult.FAILED
        val result = finish { supabase.finishSignIn(code) }
        return if (result == SignInResult.DONE && recoveryCode != null && !state.value.inDrive) SignInResult.NO_DRIVE else result
    }

    suspend fun sendCode(email: String): SignInResult? = try {
        supabase.sendCode(email)
        null
    } catch (_: IOException) {
        SignInResult.OFFLINE
    } catch (_: CloudDeniedException) {
        SignInResult.FAILED
    }

    suspend fun checkCode(email: String, code: String): SignInResult = finish { supabase.checkCode(email, code) }

    private suspend fun finish(signIn: suspend () -> SupabaseClient.SignedIn): SignInResult = try {
        val signedIn = signIn()
        // Every account has a profile of its own on this phone, so records of two people never mix.
        val target = active.suffixOf(signedIn.userId)
        supabaseOf(target).keep(signedIn)
        active.bind(target, signedIn.userId)
        if (target != active.suffix) {
            onSwitch(target)
            SignInResult.SWITCHED
        } else {
            mutableState.update { it.copy(account = address(), outcome = null) }
            val before = broughtKey
            val outcome = run()
            startPeriodic()
            val worked = outcome == SyncOutcome.DONE || outcome == SyncOutcome.FILES_PENDING
            if (broughtKey != before && worked) SignInResult.RESTORED else SignInResult.DONE
        }
    } catch (_: IOException) {
        SignInResult.OFFLINE
    } catch (_: CloudDeniedException) {
        SignInResult.FAILED
    }

    /** Own records stay on the phone. The connection ends, and with it everything others shared. */
    suspend fun signOut() {
        onSignOut()
        supabase.signOut()
        notes.edit().clear().apply()
        mutableState.value = SyncState(configured = enabled && supabase.isConfigured, account = null)
    }

    // The keys of the account

    /** To write down, for the next phone. Null before the first sync. */
    val recoveryCode: String? get() = keys.load()?.code

    fun codeWasSaved() {
        notes.edit().putBoolean(CODE_UNSAVED, false).apply()
        mutableState.update { it.copy(codeUnsaved = false) }
    }

    /** False when [code] is not the one of this account. */
    suspend fun enterCode(code: String): Boolean {
        val typed = AccountKeys.parse(code) ?: return false
        if (typed.publicKey != people.circle.value.me?.key) return false
        keys.save(typed)
        request()
        return true
    }

    /** Without the code: new keys, and everything on this phone goes up once more. What only the server had is lost. */
    suspend fun startAgain(): CloudAnswer = answer {
        val new = AccountKeys.create()
        // Nobody can open them without the old keys.
        files.deleteAll()
        people.set(cloud.startAgain(new.publicKey))
        begin(new)
        request()
    }

    private suspend fun begin(new: AccountKeys) {
        keys.save(new)
        val since = notes.getLong(LAST_SUCCESS, 0)
        notes.edit().clear().putLong(LAST_SUCCESS, since).putBoolean(CODE_UNSAVED, true).apply()
        mutableState.update { it.copy(codeUnsaved = true, inDrive = false) }
        engine(new).sendAllAgain()
    }

    /** The keys that fit to the account, or null when only the recovery code can bring them. */
    private suspend fun keysOf(circle: Circle): AccountKeys? {
        val here = keys.load()
        val there = circle.me?.key.orEmpty()
        if (here != null && here.publicKey == there) return here.also { putInDrive(it) }
        if (there.isNotEmpty()) return fromDrive(there)
        // The first phone of this account makes the keys.
        val new = here ?: AccountKeys.create()
        val profile = settings.settings.first().profile
        val today = clock.instant().atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val childUntil = profile.birthDate?.plusYears(Birthdays.CHILD_UNTIL.toLong())?.takeIf { it > today }
        people.set(cloud.setProfile(profile.nickname.ifBlank { "Hamrah" }, profile.avatar, new.publicKey, childUntil?.toString()))
        begin(new)
        putInDrive(new)
        return new
    }

    /** Right after signing in on a new phone: the key that was put into the Drive of the owner by the phone of before. */
    private suspend fun fromDrive(there: String): AccountKeys? {
        val token = supabase.driveToken ?: return null
        val account = supabase.session?.userId ?: return null
        val found = try {
            drive.find(token, account).mapNotNull(AccountKeys::parse).firstOrNull { it.publicKey == there }
        } catch (_: CloudDeniedException) {
            null // Not allowed on the page of Google: the code is asked for.
        }
        supabase.forgetDrive()
        if (found != null) {
            keys.save(found)
            broughtKey++
            isInDrive()
        }
        return found
    }

    /** Whatever goes wrong here holds up no record; without a connection it is tried again while the permission lasts. */
    private suspend fun putInDrive(own: AccountKeys) {
        val token = supabase.driveToken ?: return
        val account = supabase.session?.userId ?: return
        try {
            drive.keep(token, account, own.code)
            isInDrive()
            supabase.forgetDrive()
        } catch (_: CloudDeniedException) {
            supabase.forgetDrive()
        } catch (_: IOException) {
            // The next run.
        }
    }

    private fun isInDrive() {
        notes.edit().putBoolean(IN_DRIVE, true).putBoolean(CODE_UNSAVED, false).apply()
        mutableState.update { it.copy(inDrive = true, codeUnsaved = false) }
    }

    // Account and groups, at once and only with a connection

    /** [ask] returns the new state of the groups. */
    suspend fun change(ask: suspend SupabaseCloud.() -> Circle): CloudAnswer = answer {
        cards.circle(cloud.ask())
        request()
    }

    suspend fun <T : Any> fetch(ask: suspend SupabaseCloud.() -> T): Pair<CloudAnswer, T?> {
        var found: T? = null
        return answer { found = cloud.ask() } to found
    }

    /** For what the groups do together; [ask] returns the new state of all of it. */
    suspend fun together(ask: suspend SupabaseCloud.() -> Projects): CloudAnswer = answer { projects.set(cloud.ask()) }

    /** Others see the name and the figure of the profile. */
    suspend fun profileChanged() {
        val me = people.circle.value.me ?: return
        val profile = settings.settings.first().profile
        if (state.value.account == null || profile.nickname.isBlank() || me.key.isEmpty()) return
        change { setProfile(profile.nickname, profile.avatar, me.key, null) }
    }

    suspend fun nudge(person: Person): CloudAnswer = answer {
        cloud.nudge(person.id)
        settings.setNudgeSent(person, clock.millis())
    }

    /** Everything on the server goes; the records on this phone stay. */
    suspend fun deleteAccount(): CloudAnswer = answer {
        // Also those this phone never had. Without a connection nothing at all is done.
        files.deleteAll()
        cloud.deleteAccount()
        keys.load()?.let { engine(it).sendAllAgain() }
        keys.forget()
        active.unbind()
        signOut()
    }

    private suspend fun answer(ask: suspend () -> Unit): CloudAnswer = try {
        ask()
        CloudAnswer.DONE
    } catch (_: IOException) {
        CloudAnswer.OFFLINE
    } catch (_: CloudDeniedException) {
        CloudAnswer.REFUSED
    } catch (_: SessionEndedException) {
        mutableState.update { it.copy(outcome = SyncOutcome.SIGNED_OUT) }
        CloudAnswer.REFUSED
    }

    // Records

    /** How many own changes the server does not have yet. */
    suspend fun waiting(): Int {
        val dao = database.backupDao()
        val me = Person.ME.id
        val current = settings.settings.first()
        val always = dao.prayers().count { it.ownerId == me && it.pendingSync } + dao.trips().count { it.ownerId == me && it.pendingSync } +
            dao.nafl().count { it.ownerId == me && it.pendingSync } + dao.recitations().count { it.ownerId == me && it.pendingSync } +
            dao.gifts().count { it.fromId == me && it.pendingSync && !it.isDraft } +
            dao.debts().count { it.ownerId == me && it.pendingSync } + dao.hifz().count { it.ownerId == me && it.pendingSync }
        if (!current.keepHealth) return always
        return always + dao.health().count { it.pendingSync } + dao.symptoms().count { it.pendingSync } + dao.fasts().count { it.pendingSync }
    }

    /** Asks for a sync as soon as there is a connection, also after a restart of the phone. */
    fun request() {
        if (state.value.account == null) return
        changed.set(true)
        WorkManager.getInstance(context).enqueueUniqueWork(
            "sync-now",
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(NETWORK)
                .setInitialDelay(Duration.ofSeconds(2))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                .build(),
        )
    }

    /** Repeats while records changed during the run, since [request] does not queue a second one. */
    suspend fun run(): SyncOutcome = running.withLock {
        mutableState.update { it.copy(running = true) }
        var outcome: SyncOutcome
        do {
            changed.set(false)
            outcome = runOnce()
        } while (changed.get() && outcome == SyncOutcome.DONE)
        val now = clock.instant()
        val worked = outcome == SyncOutcome.DONE || outcome == SyncOutcome.FILES_PENDING
        if (worked) notes.edit().putLong(LAST_SUCCESS, now.toEpochMilli()).apply()
        mutableState.update { it.copy(running = false, outcome = outcome, finishedAt = now, lastSuccess = if (worked) now else it.lastSuccess) }
        onSynced()
        outcome
    }

    private suspend fun runOnce(): SyncOutcome {
        if (state.value.account == null) return SyncOutcome.SIGNED_OUT
        return try {
            val circle = cloud.circle()
            people.set(circle)
            val mine = keysOf(circle) ?: return SyncOutcome.NEEDS_CODE
            val report = engine(mine).sync()
            if (report != null) projects.set(cloud.projects())
            when {
                report == null -> SyncOutcome.WAITS_FOR_GUARDIAN
                report.filesPending -> SyncOutcome.FILES_PENDING
                else -> SyncOutcome.DONE
            }
        } catch (_: IOException) {
            SyncOutcome.OFFLINE
        } catch (_: SessionEndedException) {
            SyncOutcome.SIGNED_OUT
        } catch (_: CloudDeniedException) {
            SyncOutcome.REFUSED
        } catch (_: SerializationException) {
            SyncOutcome.FAILED
        }
    }

    /** False when offline, not signed in or no longer shared. */
    suspend fun downloadRecitation(recitation: Recitation): Boolean = try {
        files.download(recitation.ownerId.takeIf { it != Person.ME.id }, recitation.id, recitation.fileKey)
        true
    } catch (_: IOException) {
        false
    } catch (_: SessionEndedException) {
        false
    }

    /** While the app is open: says when somebody has something new. One small question every so often. */
    fun news(): Flow<Unit> = flow {
        var last = -1L
        while (true) {
            if (state.value.account != null) try {
                val now = cloud.pulse()
                if (last != -1L && now != last) emit(Unit)
                last = now
            } catch (_: IOException) {
                // Asked again after the pause.
            } catch (_: CloudDeniedException) {
                // The same.
            } catch (_: SessionEndedException) {
                return@flow
            }
            delay(PAUSE_MILLIS)
        }
    }

    fun startPeriodic() {
        if (state.value.account == null) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            "sync-hourly",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<SyncWorker>(Duration.ofHours(1)).setConstraints(NETWORK).build(),
        )
    }

    private companion object {
        const val LAST_SUCCESS = "last_success"
        const val CODE_UNSAVED = "code_unsaved"
        const val IN_DRIVE = "in_drive"
        const val PAUSE_MILLIS = 40_000L
        val NETWORK = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (applicationContext.container.sync.run()) {
        SyncOutcome.OFFLINE -> Result.retry()
        else -> Result.success()
    }
}
