// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.icu.util.TimeZone
import android.net.ConnectivityManager
import android.os.Build
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.hamrah.prayer.BuildConfig
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.reminder.PrayerNotifications
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** A published version, as far as the app needs to know it. */
@Serializable
data class Release(@SerialName("tag_name") val tag: String, val body: String = "", val draft: Boolean = false, val prerelease: Boolean = false) {
    val versionName get() = tag.removePrefix("v")

    companion object {
        /** Whether version [there] comes after [here]; both are numbers with points between them. */
        fun isNewer(there: String, here: String): Boolean {
            val (new, old) = listOf(there, here).map { name -> name.substringBefore('-').split('.').map { it.toIntOrNull() ?: return false } }
            for (i in 0 until maxOf(new.size, old.size)) {
                val difference = (new.getOrNull(i) ?: 0) - (old.getOrNull(i) ?: 0)
                if (difference != 0) return difference > 0
            }
            return false
        }
    }
}

/** Says for one country by how much the Hijri date moves from a day on, after the moon was seen or not seen. */
@Serializable
data class MoonSighting(val from: String, val offset: Int)

enum class UpdatePhase { IDLE, CHECKING, UP_TO_DATE, AVAILABLE, CHECK_FAILED }

data class UpdateState(
    val phase: UpdatePhase = UpdatePhase.IDLE,
    val release: Release? = null,
    /** "Later" was tapped for this version not long ago; it still waits in the settings. */
    val postponed: Boolean = false,
    val isAutomatic: Boolean = false,
)

/**
 * Looks whether there is a new version, and opens its page. Nothing is downloaded or installed by the app itself:
 * that stays with the browser or the store, and with Android, which checks the signature.
 */
class AppUpdates(
    private val context: Context,
    /** owner/name on GitHub; empty for a build that has no such place. */
    private val repository: String,
    private val clock: Clock,
    private val onMoonSighting: suspend (key: String, offset: Int) -> Unit = { _, _ -> },
) {
    private val store = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    /** A store renews its apps by itself, and asking elsewhere would only tell one more server. */
    private val isFromStore = installer() in STORES
    private val mutableState = MutableStateFlow(read())
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    val isConfigured: Boolean get() = repository.isNotEmpty()

    fun setAutomatic(on: Boolean) {
        store.edit { putBoolean(AUTOMATIC, on) }
        mutableState.value = state.value.copy(isAutomatic = on)
        startPeriodic()
    }

    fun postpone() {
        val version = state.value.release?.versionName ?: return
        store.edit { putString(LATER, version).putLong(LATER_AT, clock.millis()) }
        mutableState.value = state.value.copy(postponed = true)
    }

    /** For opening the app and for the daily look: with a pause in between, and silent when it does not work. */
    suspend fun checkIfDue() {
        if (!isConfigured || !state.value.isAutomatic) return
        if (clock.millis() - store.getLong(CHECKED, 0) !in 0 until PAUSE.toMillis()) check(quiet = true)
    }

    suspend fun check(quiet: Boolean = false) {
        if (!isConfigured || state.value.phase == UpdatePhase.CHECKING) return
        if (!quiet) mutableState.value = state.value.copy(phase = UpdatePhase.CHECKING)
        try {
            val found = withContext(Dispatchers.IO) {
                moonSighting()
                val text = get("https://api.github.com/repos/$repository/releases/latest")
                json.decodeFromString(Release.serializer(), text).also { store.edit { putString(FOUND, text) } }
            }
            store.edit { putLong(CHECKED, clock.millis()) }
            show(found)
        } catch (_: FileNotFoundException) {
            show(null) // Nothing has been published yet.
        } catch (_: IOException) {
            if (!quiet) mutableState.value = state.value.copy(phase = UpdatePhase.CHECK_FAILED)
        } catch (_: SerializationException) {
            if (!quiet) mutableState.value = state.value.copy(phase = UpdatePhase.CHECK_FAILED)
        }
    }

    private fun show(found: Release?) {
        val new = found?.takeIf(::isOffer)
        mutableState.value = state.value.copy(phase = if (new == null) UpdatePhase.UP_TO_DATE else UpdatePhase.AVAILABLE, release = new, postponed = isPostponed(new))
    }

    private fun isOffer(release: Release) = !release.draft && !release.prerelease && Release.isNewer(release.versionName, BuildConfig.VERSION_NAME)

    private fun isPostponed(release: Release?) = release != null && store.getString(LATER, null) == release.versionName &&
        clock.millis() - store.getLong(LATER_AT, 0) in 0 until LATER_FOR.toMillis()

    /** An offer found earlier is there again without a connection. */
    private fun read(): UpdateState {
        val kept = store.getString(FOUND, null)?.let {
            try {
                json.decodeFromString(Release.serializer(), it)
            } catch (_: SerializationException) {
                null
            }
        }?.takeIf(::isOffer)
        return UpdateState(if (kept == null) UpdatePhase.IDLE else UpdatePhase.AVAILABLE, kept, isPostponed(kept), store.getBoolean(AUTOMATIC, !isFromStore))
    }

    /** False when the phone has no browser. */
    fun openPage(from: Context): Boolean = try {
        // The address is made here and not taken from the answer.
        from.startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/$repository/releases/latest".toUri()))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }

    private suspend fun moonSighting() {
        val country = TimeZone.getRegion(ZoneId.systemDefault().id).takeIf { it.length == 2 } ?: return
        val all = try {
            json.decodeFromString<Map<String, MoonSighting>>(get("https://raw.githubusercontent.com/$repository/main/announcements/moon.json"))
        } catch (_: IOException) {
            return // There is none, and the update is worth more than it.
        } catch (_: SerializationException) {
            return
        } catch (_: IllegalArgumentException) {
            return
        }
        all[country]?.takeIf { it.offset in -3..3 }?.let { onMoonSighting("$country ${it.from}", it.offset) }
    }

    private fun get(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            return when (connection.responseCode) {
                200 -> connection.inputStream.bufferedReader().use { it.readText() }
                404 -> throw FileNotFoundException(address)
                else -> throw IOException("GitHub answered ${connection.responseCode}")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun installer(): String? = try {
        if (Build.VERSION.SDK_INT >= 30) context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(context.packageName)
    } catch (_: Exception) {
        null
    }

    fun isMetered(): Boolean = context.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    /** One quiet line for each version, not one every day. */
    internal fun tell() {
        val release = state.value.release ?: return
        if (store.getString(TOLD, null) == release.versionName) return
        store.edit { putString(TOLD, release.versionName) }
        PrayerNotifications.showSmall(context, NOTIFICATION, context.getString(R.string.update_title), context.getString(R.string.update_waits))
    }

    fun startPeriodic() {
        val work = WorkManager.getInstance(context)
        if (!isConfigured || !state.value.isAutomatic) {
            work.cancelUniqueWork(WORK)
            return
        }
        work.enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(Duration.ofDays(1))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build(),
        )
    }

    private companion object {
        val STORES = setOf("org.fdroid.fdroid", "org.fdroid.basic", "com.aurora.store", "com.android.vending", "com.machiav3lli.fdroid", "com.looker.droidify")
        val PAUSE: Duration = Duration.ofHours(12)
        val LATER_FOR: Duration = Duration.ofDays(3)
        const val WORK = "update-daily"
        const val FOUND = "found"
        const val CHECKED = "checked_at"
        const val AUTOMATIC = "automatic"
        const val LATER = "later"
        const val LATER_AT = "later_at"
        const val TOLD = "told"
        const val NOTIFICATION = 7301
    }
}

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val updates = applicationContext.container.updates
        updates.checkIfDue()
        updates.tell()
        return Result.success()
    }
}
