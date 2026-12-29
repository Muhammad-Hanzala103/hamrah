// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.reminder

import app.hamrah.prayer.ui.nameOf
import app.hamrah.prayer.sync.birthdays
import android.content.Context
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.GiftChoices
import app.hamrah.prayer.data.GiftEffect
import app.hamrah.prayer.data.GiftNotice
import app.hamrah.prayer.data.GiftWrap
import app.hamrah.prayer.data.Occasion
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.giftDays
import app.hamrah.prayer.data.giftNotices
import app.hamrah.prayer.ui.formatDate
import app.hamrah.prayer.ui.specialDayLabel
import java.time.Duration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Says when a gift can be opened, when an answer has come, and when a day is near that a gift fits to. */
class GiftReminders(private val context: Context, suffix: String, private val container: () -> AppContainer) {
    private val store = context.getSharedPreferences("gift_choices$suffix", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val mutableChoices = MutableStateFlow(read())
    val choices: StateFlow<GiftChoices> = mutableChoices.asStateFlow()

    private fun read() = GiftChoices().let { usual ->
        GiftChoices(
            store.getBoolean("tell", usual.tellOpening), store.getInt("prepare", usual.prepareDays), store.getInt("opens", usual.opensAt),
            GiftWrap.entries.firstOrNull { it.name == store.getString("wrap", null) } ?: usual.wrap,
            GiftEffect.entries.firstOrNull { it.name == store.getString("effect", null) } ?: usual.effect,
        )
    }

    suspend fun change(to: GiftChoices) {
        store.edit {
            putBoolean("tell", to.tellOpening).putInt("prepare", to.prepareDays).putInt("opens", to.opensAt)
                .putString("wrap", to.wrap.name).putString("effect", to.effect.name)
        }
        mutableChoices.value = to
        // What would be late already under the new choice is not told in a heap now.
        ring(silently = true)
    }

    suspend fun watch() = combine(container().modules.gifts, container().settings.settings) { _, _ -> }.collect { ring() }

    /** Tells what is due and arranges the next time. */
    suspend fun ring(silently: Boolean = false): Unit = lock.withLock {
        val container = container()
        val settings = container.settings.settings.first()
        val owner = settings.owner ?: return
        val now = container.clock.instant()
        val zone = container.schedule.zone
        val today = now.atZone(zone).toLocalDate()
        val all = giftNotices(
            owner, container.modules.gifts.first(), giftDays(container.family.parts.first().birthdays(now), today, settings.hijriOffsetDays), choices.value, zone, settings.notices::isQuiet,
        )
        val (due, coming) = all.partition { it.at <= now }
        // On the first run everything past is old news.
        val told = store.getStringSet("told", null)
        if (told != null && !silently) due.filter { it.key !in told }.forEach { show(it, container) }
        store.edit { putStringSet("told", due.mapTo(mutableSetOf()) { it.key }) }

        val work = WorkManager.getInstance(context)
        val next = coming.firstOrNull()
        if (next == null) {
            work.cancelUniqueWork(WORK)
        } else {
            work.enqueueUniqueWork(
                WORK, ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<GiftReminderWorker>().setInitialDelay(Duration.between(now, next.at).toMillis() + 1_000, TimeUnit.MILLISECONDS).build(),
            )
        }
    }

    private fun show(notice: GiftNotice, container: AppContainer) {
        val day = notice.day
        val name = (day?.person ?: notice.from)?.let(container::nameOf).orEmpty()
        when {
            day != null -> PrayerNotifications.showSmall(
                context, PREPARE_ID,
                context.getString(R.string.gift_prepare_title, if (day.occasion == Occasion.BIRTHDAY) context.getString(R.string.gift_birthday_of, name) else context.getString(specialDayLabel(day.day!!))),
                context.getString(R.string.gift_prepare_text, context.formatDate(day.date)),
            )
            notice.isAnswer -> PrayerNotifications.showSmall(context, ANSWER_ID, context.getString(R.string.gift_answered_title, name))
            else -> PrayerNotifications.showSmall(context, OPENS_ID, context.getString(R.string.gift_opens_title), context.getString(R.string.gift_opens_text, name))
        }
    }

    private companion object {
        const val WORK = "gift-reminder"
        const val OPENS_ID = 61
        const val PREPARE_ID = 62
        const val ANSWER_ID = 63
    }
}

class GiftReminderWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        applicationContext.container.giftReminders.ring()
        return Result.success()
    }
}
