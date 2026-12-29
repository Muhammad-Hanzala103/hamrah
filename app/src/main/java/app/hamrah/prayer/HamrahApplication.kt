// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer

import app.hamrah.prayer.ui.saidTranslation
import app.hamrah.prayer.ui.textLanguage
import app.hamrah.prayer.data.PlaceSearch
import app.hamrah.prayer.data.ProjectStore
import app.hamrah.prayer.data.Projects
import app.hamrah.prayer.data.QuranTexts
import app.hamrah.prayer.reminder.GiftReminders
import app.hamrah.prayer.ui.Pictures
import androidx.core.content.res.ResourcesCompat
import app.hamrah.prayer.data.Explained
import android.app.Application
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.room.Room
import androidx.work.WorkManager
import app.hamrah.prayer.assistant.AssistantStore
import app.hamrah.prayer.assistant.RafiqCloud
import app.hamrah.prayer.assistant.Talk
import app.hamrah.prayer.audio.QuranPlayer
import app.hamrah.prayer.audio.RomanUrdu
import app.hamrah.prayer.audio.Speaker
import app.hamrah.prayer.backup.AutoBackup
import app.hamrah.prayer.backup.BackupManager
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.PrayerSchedule
import app.hamrah.prayer.cycle.CycleBackup
import app.hamrah.prayer.cycle.CycleData
import app.hamrah.prayer.cycle.CycleRepository
import app.hamrah.prayer.cycle.CycleSurroundings
import app.hamrah.prayer.cycle.FastDay
import app.hamrah.prayer.cycle.PrivateDatabase
import app.hamrah.prayer.feedback.FeedbackStore
import app.hamrah.prayer.data.ActiveAccount
import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.CircleStore
import app.hamrah.prayer.data.AppLock
import app.hamrah.prayer.data.Downloads
import app.hamrah.prayer.data.Fast
import app.hamrah.prayer.data.FastKind
import app.hamrah.prayer.data.HadithStore
import app.hamrah.prayer.data.Library
import app.hamrah.prayer.data.Tafsir
import app.hamrah.prayer.data.ModuleRepository
import app.hamrah.prayer.data.HamrahDatabase
import app.hamrah.prayer.data.PauseStore
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.PrayerRepository
import app.hamrah.prayer.data.SettingsStore
import app.hamrah.prayer.data.StepCounter
import app.hamrah.prayer.data.TimesCheck
import app.hamrah.prayer.data.WeatherRepository
import app.hamrah.prayer.data.Whereabouts
import app.hamrah.prayer.debug.PreviewTools
import app.hamrah.prayer.diagnostics.CrashLog
import app.hamrah.prayer.reminder.AzanService
import app.hamrah.prayer.reminder.ReminderScheduler
import app.hamrah.prayer.secure.AccountKeyStore
import app.hamrah.prayer.secure.FingerSeal
import app.hamrah.prayer.secure.KeystoreFingerKey
import app.hamrah.prayer.secure.KeystoreKey
import app.hamrah.prayer.secure.PrivateVault
import app.hamrah.prayer.share.DoctorReport
import app.hamrah.prayer.sync.Choices
import app.hamrah.prayer.sync.FamilyView
import app.hamrah.prayer.sync.OwnDrive
import app.hamrah.prayer.sync.Projection
import app.hamrah.prayer.sync.ReceivedParts
import app.hamrah.prayer.sync.ShareCategory
import app.hamrah.prayer.sync.SharedCards
import app.hamrah.prayer.sync.SharedPart
import app.hamrah.prayer.sync.SupabaseClient
import app.hamrah.prayer.sync.SupabaseRafiq
import app.hamrah.prayer.sync.SyncManager
import app.hamrah.prayer.sync.SyncedFamily
import app.hamrah.prayer.ui.Language
import app.hamrah.prayer.update.AppUpdates
import app.hamrah.prayer.update.BeforeUpdate
import app.hamrah.prayer.widget.HamrahWidget
import app.hamrah.prayer.widget.WidgetRefreshWorker
import java.io.File
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** Hand-written dependency container; the app is small enough not to need a framework. */
class AppContainer(private val context: Context) {
    val appContext: Context get() = context

    val clock: Clock = Clock.systemUTC()
    /** Follows the phone, also on a journey. */
    val schedule = PrayerSchedule(ZoneId::systemDefault)
    val active = ActiveAccount(context, previewAllowed = PreviewTools.AVAILABLE)
    private val suffix = active.suffix
    val settings = SettingsStore(context, suffix)
    val weather = WeatherRepository(context, clock)
    val places = PlaceSearch(context)
    val whereabouts = Whereabouts(context, settings, clock)
    val timesCheck = TimesCheck(context, schedule)
    val quranTexts = QuranTexts(context)
    val library = Library(context.assets::open, quranTexts)
    val tafsir = Tafsir(context)
    val profilePhoto = File(context.filesDir, "profile$suffix.jpg")

    /** For writes that must finish even if the screen that started them is closed. */
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, error -> CrashLog.note(context, "background work", error) },
    )

    val speaker = Speaker(context, scope)

    /** For the voice only: Roman Urdu in Urdu letters. */
    val romanUrdu by lazy { context.assets.open("roman-urdu.txt").bufferedReader().useLines(RomanUrdu::parse) }

    // No destructive migration on purpose: an update must fail loudly rather than erase records.
    private val database = Room.databaseBuilder(context, HamrahDatabase::class.java, "hamrah$suffix.db").build()

    private val onLocalChange: suspend () -> Unit = {
        HamrahWidget.refresh(context)
        sync.request()
    }

    val prayers = PrayerRepository(database.prayerDao(), schedule, clock, onLocalChange)

    /** Encrypted, and closed until its owner opens it with the PIN or fingerprint. */
    val vault = PrivateVault(
        File(context.filesDir, "vault$suffix.json"), KeystoreKey("hamrah_private$suffix"),
        FingerSeal(KeystoreFingerKey("hamrah_private_finger$suffix")), clock,
    )

    val modules = ModuleRepository(context, database.moduleDao(), clock, onLocalChange)
    val hadiths = HadithStore(context.assets::open, File(context.filesDir, "hadith"))
    val downloads: Downloads = Downloads(context, scope) { key -> recitation.parcel(key) }
    val recitation: QuranPlayer = QuranPlayer(
        context, suffix, scope, speaker, downloads,
        translationOf = { ref -> library.surah(ref.surah).firstOrNull { it.number == ref.ayah }?.takeIf { it.translation.isNotEmpty() }?.saidTranslation(context.resources.configuration.textLanguage()) },
        tafsirOf = { ref -> tafsir.surah(ref.surah).firstOrNull { ref.ayah in it.first..it.last } ?: Explained(ref.ayah, ref.ayah, "") },
    )
    val assistant by lazy { AssistantStore(context, suffix, KeystoreKey("hamrah_assistant$suffix")) }
    val feedback by lazy { FeedbackStore(File(context.filesDir, "feedback/own$suffix"), clock) }
    val talk by lazy { Talk(assistant, scope) }
    val giftReminders = GiftReminders(context, suffix) { this }
    val steps = StepCounter(context, suffix, clock, schedule, settings, modules)
    val backup = BackupManager(context, database, modules, settings, profilePhoto, clock, onLocalChange)
    val autoBackup = AutoBackup(context, suffix, backup, KeystoreKey("hamrah_backup$suffix"), clock)
    private fun supabaseOf(suffix: String) = SupabaseClient(context, BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_KEY, clock, suffix)
    val rafiq = RafiqCloud(SupabaseRafiq(supabaseOf(suffix)))
    val updates = AppUpdates(context, BuildConfig.REPOSITORY, clock, settings::applyMoonSighting)
    val beforeUpdate = BeforeUpdate(context, suffix, autoBackup, backup, updates::isMetered)
    val lock = AppLock(context, clock, suffix, FingerSeal(KeystoreFingerKey("hamrah_app_finger$suffix")))

    /** When not to ask about prayer. All that is known of the private area while it is closed. */
    val pauses = PauseStore(File(context.filesDir, "quiet$suffix"), KeystoreKey("hamrah_quiet$suffix"))
    val cycle: CycleRepository by lazy {
        CycleRepository(
            Room.databaseBuilder(context, PrivateDatabase::class.java, "private$suffix.db").build().records(),
            vault, surroundings, pauses::save, clock, schedule::zone,
        )
    }
    private val surroundings = object : CycleSurroundings {
        override suspend fun fasts() = modules.fasts(Person.ME.id).first()
        override suspend fun recordMissedFast(date: LocalDate) = modules.recordFast(Person.ME.id, date, FastKind.MISSED)
        override suspend fun removeFast(fast: Fast) = modules.remove(fast)
        override suspend fun stopSharing() {
            for ((person, grants) in settings.settings.first().grants) if (ShareCategory.CYCLE in grants) settings.setGrant(Person(person), ShareCategory.CYCLE) { it.stopped() }
            settings.setCycleShares(emptyMap())
            sync.request()
        }

        override suspend fun share(data: CycleData) {
            val now = clock.instant()
            // Only the allowed fields ever leave the encrypted area, only while they are allowed, and for each person their own.
            val shares = settings.settings.first().grants.mapNotNull { (person, grants) ->
                val grant = grants[ShareCategory.CYCLE]?.takeIf { it.isOn(now) } ?: return@mapNotNull null
                person to Json.encodeToString(SharedPart.serializer(), Projection.cycle(grant, data, now.atZone(schedule.zone).toLocalDate()))
            }.toMap()
            if (shares == settings.cycleShares.first()) return
            settings.setCycleShares(shares)
            sync.request()
        }

        override fun changed() = autoBackup.areaChanged()

        override suspend fun keepCopy(data: CycleData) {
            val copies = autoBackup.state.value
            if (copies.area && data.extras.copyCode != null && (copies.areaWaits || copies.areaAt == null)) toSeal.trySend(data)
        }

        override suspend fun fastDays(from: LocalDate, to: LocalDate): List<FastDay> {
            val current = settings.settings.first()
            val now = clock.instant()
            return generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }
                .filter { HijriCalendar.of(it, current.hijriOffsetDays).month == HijriCalendar.RAMADAN }
                .map { date -> schedule.times(date, current.place).let { FastDay(date, it.fajr, it.maghrib) } }
                .filter { it.sunset <= now }.toList()
        }
    }

    /** Sealing takes a moment, and only the latest state matters. */
    private val toSeal = Channel<CycleData>(Channel.CONFLATED)

    init {
        scope.launch {
            for (data in toSeal) {
                val code = data.extras.copyCode ?: continue
                val copy = CycleBackup(savedAt = clock.instant(), items = data.items().values.toList())
                autoBackup.saveArea(CycleBackup.seal(copy, code))
            }
        }
    }

    /** The own groups, and what the people in them share with this phone. */
    val people = CircleStore(File(context.filesDir, "circle$suffix"), KeystoreKey("hamrah_circle$suffix"))
    val projects = ProjectStore(File(context.filesDir, "projects$suffix"), KeystoreKey("hamrah_projects$suffix"))
    private val received = ReceivedParts(File(context.filesDir, "received$suffix"), KeystoreKey("hamrah_received$suffix"))
    val cards = SharedCards(context, settings, prayers, modules, received, people, clock, schedule, pauses.pauses)
    val sync: SyncManager = SyncManager(
        context, database, settings, modules, active, ::supabaseOf,
        AccountKeyStore(File(context.filesDir, "account$suffix"), KeystoreKey("hamrah_account$suffix")), people, projects, clock, cards,
        choices = object : Choices {
            override suspend fun read() = backup.choices()
            override suspend fun take(text: String) = backup.takeChoices(text).also { active.setName(settingsNow().profile.nickname) }
        },
        drive = OwnDrive(),
        onSwitch = ::switchTo,
        onSignOut = {
            lockAll()
            rest()
            received.clear()
            people.set(Circle())
            projects.set(Projects())
        },
        enabled = !active.isPreview,
    ) { HamrahWidget.refresh(context) }

    /** Invented people only ever see invented people. */
    val family: FamilyView by lazy { if (active.isPreview) PreviewTools.family(context, this) ?: SyncedFamily(received) else SyncedFamily(received) }

    suspend fun settingsNow() = settings.settings.first()

    /** Which prayers have an entry. */
    suspend fun prayersNow() = prayers.observeAll(Person.ME.id).first().map { it.date to it.prayer }.toSet()

    /** Shows the profile with the files [to] from the next start on. The records of this one stay on the phone, out of sight. */
    suspend fun switchTo(to: String) {
        lockAll()
        rest()
        // Whoever signs in has read the first page already.
        SettingsStore(context, to).setStarted()
        active.switchTo(to)
    }

    /** Nothing of one profile may still be shown or heard while another one is open. */
    fun rest() {
        recitation.rest()
        speaker.stop()
        AzanService.stop(context)
        NotificationManagerCompat.from(context).cancelAll()
        WorkManager.getInstance(context).cancelUniqueWork("sync-now")
    }

    /** Before anybody else may hold the phone. */
    fun lockAll() {
        lock.lock()
        cycle.close()
    }
}

class HamrahApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(Language.wrap(base))
        CrashLog.install(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) Pictures.forget()
    }

    override fun onCreate() {
        super.onCreate()
        // Whatever keeps the app from opening is then not started again; the owner sees a report instead.
        if (CrashLog.isTroubled(this)) return
        // What the first page needs, opened beside the start instead of in its way.
        container.scope.launch(Dispatchers.IO) {
            ResourcesCompat.getFont(this@HamrahApplication, R.font.urdu)
            ResourcesCompat.getFont(this@HamrahApplication, R.font.quran)
            Pictures.prepare(this@HamrahApplication)
        }
        container.scope.launch { container.assistant }
        container.scope.launch {
            WidgetRefreshWorker.start(this@HamrahApplication)
            container.sync.startPeriodic()
            container.updates.startPeriodic()
            container.autoBackup.arrange()
        }
        if (container.active.isPreview) PreviewTools.start(container) else container.scope.launch { container.giftReminders.watch() }
        container.scope.launch(Dispatchers.IO) { DoctorReport.clean(this@HamrahApplication) }
        container.scope.launch {
            delay(20_000) // The first screen goes first.
            try {
                container.hadiths.prepare()
            } catch (_: IOException) {
                // No room on the phone: the search makes what it needs, or finds less.
            }
        }
        // Every settings change that matters (place, owner, reminder modes) and every pause moves the next alarm.
        container.scope.launch {
            container.settings.startAzan()
            combine(container.settings.settings, container.pauses.pauses, ::Pair).collect { (settings, pauses) ->
                ReminderScheduler.schedule(this@HamrahApplication, settings, pauses)
                HamrahWidget.refresh(this@HamrahApplication)
            }
        }
    }
}

val Context.container: AppContainer
    get() = (applicationContext as HamrahApplication).container
