// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import app.hamrah.prayer.core.time.AsrRule
import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.Mosque
import app.hamrah.prayer.core.time.Method
import app.hamrah.prayer.core.time.NightRule
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.core.time.TimeRules
import app.hamrah.prayer.diagnostics.CrashLog
import app.hamrah.prayer.sync.Grant
import app.hamrah.prayer.sync.ShareCategory
import app.hamrah.prayer.sync.ShareMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** How a prayer announces itself. The Azan is switched on once for everybody, see [SettingsStore.startAzan]. */
enum class ReminderMode { OFF, SILENT, SOUND, AZAN }

/** What a person says about themselves. The picture is a file next to the settings. */
@Serializable
data class Profile(
    val nickname: String = "",
    @Serializable(LocalDateSerializer::class) val birthDate: LocalDate? = null,
    val heightCm: Int = 0,
    val about: String = "",
    /** Changes with every new picture; 0 for none. */
    val photo: Long = 0,
    /** Stays on this phone and in the own backup; it is never a way to sign in. */
    val phone: String = "",
    val gender: Gender? = null,
    /** Only how the height is shown and typed; it is always stored in centimetres. */
    val feet: Boolean = false,
    /** A drawn figure in place of the picture, counted from 1; 0 shows the picture, or the first figure without one. */
    val avatar: Int = 0,
)

enum class Gender { MALE, FEMALE }

/** Reading and moving pictures, for eyes and nerves that need it. */
@Serializable
data class Comfort(
    val highContrast: Boolean = false,
    /** Percent on top of the size chosen in the phone. */
    val textPercent: Int = 100,
    val reduceMotion: Boolean = false,
    /** The microphone listens only after a tap on it. */
    val voiceCommands: Boolean = false,
)

/** Small reminders to choose from. Stored by name: never rename an entry. */
enum class Extra(val isWorship: Boolean = true, val standard: Boolean = false, /** The time is the point, so it also comes in the quiet hours. */ val wakes: Boolean = false) {
    SEHRI(standard = true, wakes = true), IFTAR(standard = true), MAKROOH, SPECIAL_DAY(isWorship = false, standard = true), WHITE_DAYS, MONDAY_THURSDAY,
    KAHF(standard = true), ADHKAR, TAHAJJUD(wakes = true), OPEN_PRAYERS, AIR(isWorship = false, standard = true),
}

/** Everything about notifications that does not belong to a single prayer. */
@Serializable
data class Notices(
    /** One notification per day with the state of the five prayers. */
    val daily: Boolean = false,
    /** Minutes after midnight. */
    val dailyAt: Int = 7 * 60,
    val quiet: Boolean = false,
    val quietFrom: Int = 23 * 60,
    val quietTo: Int = 4 * 60,
    /** A verse with its place in every prayer notification. */
    val ayah: Boolean = true,
    /** Vibration and tone for five seconds instead of the short standard one. */
    val fiveSeconds: Boolean = false,
    val jamaat: Boolean = true,
    val family: Boolean = true,
    /** Zero for off, otherwise every so many hours between nine and nine. */
    val waterHours: Int = 0,
    val walk: Boolean = false,
    /** For the walk and the nails, minutes after midnight. */
    val bodyAt: Int = 17 * 60,
    val nails: Boolean = false,
    /** Days from one time to the next. */
    val nailsEvery: Int = 7,
    val bed: Boolean = false,
    val bedAt: Int = 22 * 60 + 30,
    /** Asks for the health entries of the day while there are none. */
    val checkin: Boolean = false,
    val checkinAt: Int = 21 * 60,
    val extras: Set<Extra> = Extra.entries.filterTo(mutableSetOf()) { it.standard },
    /** Counts down to the next Azan, so many minutes ahead; zero for off. */
    val beforeAzan: Int = 10,
    val beforeSound: BeforeSound = BeforeSound.TONE,
) {
    fun isQuiet(minute: Int): Boolean = quiet && when {
        quietFrom <= quietTo -> minute in quietFrom until quietTo
        else -> minute >= quietFrom || minute < quietTo
    }
}

/** How the countdown to an Azan makes itself heard. Stored by name: never rename an entry. */
enum class BeforeSound { SILENT, TONE, AZAN }

/** What was done on one day of Ramadan beside the fast, which stands in the list of fasts. */
@Serializable
data class RamadanDay(val taraweeh: Boolean = false, val paras: Int = 0, val sadqa: Boolean = false) {
    val isEmpty get() = this == RamadanDay()
}

/** A small treat to look forward to. */
@Serializable
data class Reward(val goalDays: Int = 7, val treat: String = "") {
    companion object {
        val GOALS = listOf(3, 7, 14, 30)
        private val MILESTONES = listOf(3, 7, 14, 30, 40, 60, 100, 200, 365)

        /** After the first year, every further year. */
        fun nextMilestone(streak: Int): Int = MILESTONES.firstOrNull { it > streak } ?: ((streak / 365 + 1) * 365)
    }
}

/** What a prayer reminder with sound or Azan does besides. */
@Serializable
data class Alerts(
    val vibrate: Boolean = true,
    val torch: Boolean = false,
    /** Null for the phone's own notification tone. */
    val tone: String? = null,
    val azan: AzanVoice = AzanVoice.FULL_MALE,
    /** The Azan fills the screen when the phone lies there dark or locked. */
    val fullScreen: Boolean = true,
)

/** The app brings a full one and a short one of five seconds by a man; a recording of the owner takes their place. Stored by name: never rename an entry. */
enum class AzanVoice(val file: String) {
    FULL_MALE("azan_audio"), SHORT_MALE("azan_short_male"), FULL_FEMALE("azan_full_female"), SHORT_FEMALE("azan_short_female"),

    /** Recorded by the owner in the app. */
    OWN("azan_own"),
}

data class Settings(
    /** Null until the first page has been answered. */
    val owner: Person?,
    val place: GeoPoint,
    /** Where the phone is was measured or chosen; before that every time shown would be of another place. */
    val hasPlace: Boolean = true,
    val rules: TimeRules = TimeRules(),
    /** Null while [rules] follow what is usual in the country. */
    val method: Method? = null,
    val asr: AsrRule? = null,
    val theme: ThemeMode,
    val hijriOffsetDays: Int,
    val reminders: Map<Prayer, ReminderMode>,
    val hasAzanAudio: Boolean,
    val mosque: Mosque = Mosque(),
    val profile: Profile = Profile(),
    /** Whether a kind reminder from somebody in a group appears on this phone. */
    val acceptNudges: Boolean = true,
    /** Health and complaints stay on this phone unless their owner wants them in the account, too. */
    val keepHealth: Boolean = false,
    /** What the owner is to whom, by the id of the other person. */
    val relations: Map<String, Relation> = emptyMap(),
    /** What each person may see, by their id. A category that is not in it is off. */
    val grants: Map<String, Map<ShareCategory, Grant>> = emptyMap(),
    val alerts: Alerts = Alerts(),
    val comfort: Comfort = Comfort(),
    val notices: Notices = Notices(),
    val azanPlan: AzanPlan = AzanPlan(),
    val reward: Reward = Reward(),
    val home: HomeLayout = HomeLayout(),
    /** Minutes added to a calculated time, to match the timetable of the own mosque or city. */
    val minutes: Map<Prayer, Int> = emptyMap(),
    val placeFix: PlaceFix? = null,
    /** Read the place anew when the app opens. Choosing a place by hand ends it. */
    val followPlace: Boolean = true,
    /** The owner knows that the voice service of this phone may send the sound to its provider. */
    val voiceAgreed: Boolean = false,
    /** When a kind reminder last went to whom, in milliseconds. */
    val nudgesSent: Map<String, Long> = emptyMap(),
    /** The day on which the wealth first reached the nisab, in the common calendar. */
    val zakatDay: LocalDate? = null,
    /** How many of the prayers owed from before are to be made up each day. */
    val qazaPerDay: Int = 5,
) {
    /** The rulings for women and the page of the cycle are for whoever says so in the profile. */
    val isWoman get() = profile.gender == Gender.FEMALE

    fun grantsTo(person: Person): Map<ShareCategory, Grant> = grants[person.id].orEmpty()

    /** Whether anybody may see [category]. */
    fun shares(category: ShareCategory) = grants.values.any { it[category]?.mode.let { mode -> mode != null && mode != ShareMode.OFF } }
}

/** When and how exactly the phone found the place; null for one that was chosen or typed. */
data class PlaceFix(val at: Long, val accuracyMetres: Int)

data class Reading(val lastRead: AyahRef?, val bookmarks: Set<AyahRef>)

/** [suffix] keeps the settings of several profiles on one phone apart. */
class SettingsStore(context: Context, suffix: String = "") {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val dataStore = PreferenceDataStoreFactory.create(
        ReplaceFileCorruptionHandler { error ->
            // A damaged file must not keep the app from opening. It is set aside, not thrown away.
            CrashLog.note(context, "settings", error)
            val file = context.preferencesDataStoreFile("settings$suffix")
            if (file.exists()) file.copyTo(File(file.path + ".damaged"), overwrite = true)
            emptyPreferences()
        },
    ) { context.preferencesDataStoreFile("settings$suffix") }

    private fun readGrants(prefs: Preferences): Map<String, Map<ShareCategory, Grant>> = read(prefs, GRANTS, GRANT_MAP, emptyMap())

    private fun Map<String, Map<ShareCategory, Grant>>.with(person: String, category: ShareCategory, grant: Grant) =
        this + (person to this[person].orEmpty() + (category to grant))

    /** Every change gets a new version, so that an older choice of another phone can never win over it. */
    suspend fun setGrant(person: Person, category: ShareCategory, edit: (Grant) -> Grant) {
        dataStore.edit {
            val now = readGrants(it)
            val old = now[person.id]?.get(category) ?: Grant()
            val new = edit(old)
            if (new != old) it[GRANTS] = json.encodeToString(GRANT_MAP, now.with(person.id, category, new.copy(version = old.version + 1)))
        }
    }

    /** A choice made on another phone of the same person, with its version. */
    suspend fun takeGrant(person: String, category: ShareCategory, grant: Grant) {
        dataStore.edit { it[GRANTS] = json.encodeToString(GRANT_MAP, readGrants(it).with(person, category, grant)) }
    }

    /** Ends everything that goes to somebody who is no longer in a group with the owner. */
    suspend fun stopSharingWith(gone: (String) -> Boolean) {
        dataStore.edit { prefs ->
            val now = readGrants(prefs)
            val after = now.mapValues { (person, grants) ->
                if (!gone(person)) grants else grants.mapValues { (_, grant) -> if (grant.mode == ShareMode.OFF) grant else grant.stopped().copy(version = grant.version + 1) }
            }
            if (after != now) prefs[GRANTS] = json.encodeToString(GRANT_MAP, after)
        }
    }

    suspend fun setRelation(person: Person, relation: Relation) = update(RELATIONS, RELATION_MAP, emptyMap()) { it + (person.id to relation) }
    suspend fun setKeepHealth(on: Boolean) = set(KEEP_HEALTH, on)
    suspend fun setAcceptNudges(on: Boolean) = set(ACCEPT_NUDGES, on)

    /** Null follows what is usual in the country. */
    suspend fun setMethod(method: Method?) = setOrClear(METHOD, method?.name)
    suspend fun setAsr(rule: AsrRule?) = setOrClear(ASR, rule?.name)
    suspend fun setNight(rule: NightRule) = set(NIGHT, rule.name)

    private suspend fun setOrClear(key: Preferences.Key<String>, value: String?) {
        dataStore.edit { if (value == null) it.remove(key) else it[key] = value }
    }

    /** When the server last took each category, in milliseconds. It does not say that anybody read it. */
    val accepted: Flow<Map<String, Long>> = dataStore.data.map { read(it, ACCEPTED, ACCEPTED_MAP, emptyMap()) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun setAccepted(person: String, category: ShareCategory, at: Long) =
        update(ACCEPTED, ACCEPTED_MAP, emptyMap()) { it + ("$person/${category.name}" to at) }

    /** What of the cycle was prepared for whom while the private area was open, by their id. */
    val cycleShares: Flow<Map<String, String>> =
        dataStore.data.map { read(it, CYCLE_SHARES, TEXT_MAP, emptyMap()) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun setCycleShares(details: Map<String, String>) = update(CYCLE_SHARES, TEXT_MAP, emptyMap()) { details }

    /** False when a reminder of this time or a later one from [person] was already shown. */
    suspend fun markNudgeSeen(person: String, at: Long): Boolean {
        var isNew = false
        update(NUDGES_SEEN, ACCEPTED_MAP, emptyMap()) { seen ->
            isNew = at > (seen[person] ?: 0)
            if (isNew) seen + (person to at) else seen
        }
        return isNew
    }

    /**
     * The choices that belong in a backup. Left out on purpose: everything about sharing, what was
     * prepared for others, and what only makes sense on this phone.
     */
    suspend fun exportChoices(): Map<String, String> = dataStore.data.first().asMap().mapNotNull { (key, value) ->
        if (!isChoice(key.name)) null else when (value) {
            is String -> key.name to "s$value"
            is Int -> key.name to "i$value"
            is Double -> key.name to "d$value"
            is Boolean -> key.name to "b$value"
            else -> null
        }
    }.toMap()

    /** With [replace] the backup's choices win, otherwise only those that were never made here are taken. */
    suspend fun importChoices(choices: Map<String, String>, replace: Boolean) {
        dataStore.edit { prefs ->
            val here = prefs.asMap().keys.mapTo(mutableSetOf()) { it.name }
            for ((name, stored) in choices) {
                if (!isChoice(name) || (name in here && !replace)) continue
                val value = stored.drop(1)
                when (stored.firstOrNull()) {
                    's' -> prefs[stringPreferencesKey(name)] = value
                    'i' -> value.toIntOrNull()?.let { prefs[intPreferencesKey(name)] = it }
                    'd' -> value.toDoubleOrNull()?.let { prefs[doublePreferencesKey(name)] = it }
                    'b' -> value.toBooleanStrictOrNull()?.let { prefs[booleanPreferencesKey(name)] = it }
                }
            }
        }
    }

    suspend fun setNudgeSent(person: Person, at: Long) = update(NUDGES_SENT, ACCEPTED_MAP, emptyMap()) { it + (person.id to at) }
    suspend fun updateProfile(edit: (Profile) -> Profile) = update(PROFILE, Profile.serializer(), Profile(), edit)
    suspend fun updateComfort(edit: (Comfort) -> Comfort) = update(COMFORT, Comfort.serializer(), Comfort(), edit)
    suspend fun updateNotices(edit: (Notices) -> Notices) = update(NOTICES, Notices.serializer(), Notices(), edit)
    suspend fun updateAzanPlan(edit: (AzanPlan) -> AzanPlan) = update(AZAN_PLAN, AzanPlan.serializer(), AzanPlan(), edit)

    /** Once: the Azan is heard for all five prayers, with the short call. What is changed afterwards stays. */
    suspend fun startAzan() {
        dataStore.edit { prefs ->
            if (AZAN_STARTED in prefs) return@edit
            prefs[AZAN_STARTED] = true
            Prayer.farz.map(::reminderKey).forEach { if (prefs[it] != ReminderMode.SOUND.name) prefs[it] = ReminderMode.AZAN.name }
            val alerts = read(prefs, ALERTS, Alerts.serializer(), Alerts())
            if (alerts.azan == AzanVoice.FULL_MALE) prefs[ALERTS] = json.encodeToString(Alerts.serializer(), alerts.copy(azan = AzanVoice.SHORT_MALE))
        }
    }
    suspend fun updateHome(edit: (HomeLayout) -> HomeLayout) = update(HOME, HomeLayout.serializer(), HomeLayout(), edit)
    suspend fun updateReward(edit: (Reward) -> Reward) = update(REWARD, Reward.serializer(), Reward(), edit)
    suspend fun setMinutes(prayer: Prayer, minutes: Int) = set(minutesKey(prayer), minutes.coerceIn(-30, 30))
    suspend fun updateAlerts(edit: (Alerts) -> Alerts) = update(ALERTS, Alerts.serializer(), Alerts(), edit)

    private suspend fun <T> update(key: Preferences.Key<String>, type: KSerializer<T>, empty: T, edit: (T) -> T) {
        dataStore.edit { it[key] = json.encodeToString(type, edit(read(it, key, type, empty))) }
    }

    private fun <T> read(prefs: Preferences, key: Preferences.Key<String>, type: KSerializer<T>, empty: T): T =
        try {
            prefs[key]?.let { json.decodeFromString(type, it) } ?: empty
        } catch (_: SerializationException) {
            empty // One unreadable setting falls back to its start value; the others stay.
        }

    val reading: Flow<Reading> = dataStore.data.map { prefs ->
        Reading(
            lastRead = prefs[LAST_READ]?.let(AyahRef::parse),
            bookmarks = prefs[BOOKMARKS].orEmpty().mapNotNull(AyahRef::parse).toSet(),
        )
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    val hadithMarks: Flow<Set<HadithMark>> = dataStore.data.map { it[HADITH_MARKS].orEmpty().mapNotNull(HadithMark::parse).toSet() }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun setHadithMark(mark: HadithMark, marked: Boolean) {
        dataStore.edit {
            val current = it[HADITH_MARKS].orEmpty()
            it[HADITH_MARKS] = if (marked) current + "$mark" else current - "$mark"
        }
    }

    /** The hadith read last. */
    val hadithPlace: Flow<HadithMark?> = dataStore.data.map { it[HADITH_PLACE]?.let(HadithMark::parse) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun setHadithPlace(mark: HadithMark) = set(HADITH_PLACE, "$mark")

    suspend fun setLastRead(ref: AyahRef) = set(LAST_READ, ref.toString())

    suspend fun setBookmark(ref: AyahRef, marked: Boolean) {
        dataStore.edit {
            val current = it[BOOKMARKS].orEmpty()
            it[BOOKMARKS] = if (marked) current + ref.toString() else current - ref.toString()
        }
    }

    /** Days of Ramadan by their date. */
    val ramadan: Flow<Map<String, RamadanDay>> = dataStore.data.map { read(it, RAMADAN, RAMADAN_MAP, emptyMap()) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun updateRamadan(date: LocalDate, edit: (RamadanDay) -> RamadanDay) = update(RAMADAN, RAMADAN_MAP, emptyMap()) { all ->
        val day = edit(all["$date"] ?: RamadanDay())
        if (day.isEmpty) all - "$date" else all + ("$date" to day)
    }

    suspend fun setZakatDay(date: LocalDate?) {
        dataStore.edit { if (date == null) it.remove(ZAKAT_DAY) else it[ZAKAT_DAY] = "$date" }
    }

    val settings: Flow<Settings> = dataStore.data.map(::read).distinctUntilChanged().flowOn(Dispatchers.Default)

    private fun read(prefs: Preferences): Settings {
        val latitude = prefs[LATITUDE]
        val longitude = prefs[LONGITUDE]
        val usual = Method.of(ZoneId.systemDefault().id)
        val method = Method.entries.firstOrNull { it.name == prefs[METHOD] }
        val asr = AsrRule.entries.firstOrNull { it.name == prefs[ASR] }
        val night = NightRule.entries.firstOrNull { it.name == prefs[NIGHT] } ?: NightRule.MIDDLE
        return Settings(
            owner = Person.ME.takeIf { prefs[STARTED] == true },
            place = if (latitude != null && longitude != null) GeoPoint(latitude, longitude) else MAKKAH,
            hasPlace = latitude != null && longitude != null,
            rules = TimeRules(method ?: usual, asr ?: AsrRule.of(method ?: usual), night),
            method = method,
            asr = asr,
            theme = ThemeMode.entries.firstOrNull { it.name == prefs[THEME] } ?: ThemeMode.SYSTEM,
            // In South Asia a month mostly begins one day after the calendar of Makkah.
            hijriOffsetDays = prefs[HIJRI_OFFSET] ?: if (usual == Method.KARACHI) HijriCalendar.PAKISTAN_OFFSET_DAYS else 0,
            reminders = Prayer.farz.associateWith { prayer ->
                ReminderMode.entries.firstOrNull { it.name == prefs[reminderKey(prayer)] } ?: ReminderMode.SILENT
            },
            hasAzanAudio = prefs[HAS_AZAN] ?: false,
            mosque = readMosque(prefs),
            profile = read(prefs, PROFILE, Profile.serializer(), Profile()),
            acceptNudges = prefs[ACCEPT_NUDGES] ?: true,
            keepHealth = prefs[KEEP_HEALTH] ?: false,
            relations = read(prefs, RELATIONS, RELATION_MAP, emptyMap()),
            grants = readGrants(prefs),
            alerts = read(prefs, ALERTS, Alerts.serializer(), Alerts()),
            comfort = read(prefs, COMFORT, Comfort.serializer(), Comfort()),
            notices = read(prefs, NOTICES, Notices.serializer(), Notices()),
            azanPlan = read(prefs, AZAN_PLAN, AzanPlan.serializer(), AzanPlan()),
            reward = read(prefs, REWARD, Reward.serializer(), Reward()),
            home = read(prefs, HOME, HomeLayout.serializer(), HomeLayout()),
            minutes = Prayer.farz.mapNotNull { prayer -> prefs[minutesKey(prayer)]?.takeIf { it != 0 }?.let { prayer to it } }.toMap(),
            placeFix = prefs[PLACE_AT]?.let { PlaceFix(it, prefs[PLACE_ACCURACY] ?: 0) },
            followPlace = prefs[FOLLOW_PLACE] ?: true,
            voiceAgreed = prefs[VOICE_AGREED] ?: false,
            nudgesSent = read(prefs, NUDGES_SENT, ACCEPTED_MAP, emptyMap()),
            zakatDay = prefs[ZAKAT_DAY]?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            qazaPerDay = prefs[QAZA_PER_DAY] ?: 5,
        )
    }

    private fun readMosque(prefs: Preferences): Mosque = read(prefs, MOSQUE, Mosque.serializer(), Mosque())

    /** The first page has been answered. */
    suspend fun setStarted() = set(STARTED, true)
    suspend fun setTheme(mode: ThemeMode) = set(THEME, mode.name)
    suspend fun setQazaPerDay(count: Int) = set(QAZA_PER_DAY, count.coerceIn(1, 100))
    suspend fun setHijriOffset(days: Int) = set(HIJRI_OFFSET, days.coerceIn(-3, 3))

    /** Each announcement counts once, so a correction made by hand afterwards stays. */
    suspend fun applyMoonSighting(name: String, days: Int) {
        dataStore.edit {
            if (it[MOON_SIGHTING] == name) return@edit
            it[MOON_SIGHTING] = name
            it[HIJRI_OFFSET] = days.coerceIn(-3, 3)
        }
    }
    suspend fun setReminder(prayer: Prayer, mode: ReminderMode) = set(reminderKey(prayer), mode.name)
    suspend fun setHasAzanAudio(present: Boolean) = set(HAS_AZAN, present)

    suspend fun updateMosque(edit: (Mosque) -> Mosque) {
        dataStore.edit { it[MOSQUE] = json.encodeToString(Mosque.serializer(), edit(readMosque(it))) }
    }

    suspend fun setFollowPlace(on: Boolean) = set(FOLLOW_PLACE, on)
    suspend fun setVoiceAgreed() = set(VOICE_AGREED, true)

    /** Without a [fix] it was chosen by hand and stays. */
    suspend fun setPlace(place: GeoPoint, fix: PlaceFix? = null) {
        dataStore.edit {
            it[FOLLOW_PLACE] = fix != null
            if (fix == null) {
                it.remove(PLACE_AT)
                it.remove(PLACE_ACCURACY)
            } else {
                it[PLACE_AT] = fix.at
                it[PLACE_ACCURACY] = fix.accuracyMetres
            }
            it[LATITUDE] = place.latitude
            it[LONGITUDE] = place.longitude
        }
    }

    private suspend fun <T> set(key: Preferences.Key<T>, value: T) {
        dataStore.edit { it[key] = value }
    }

    companion object {
        /** Stands in until the place is known. */
        val MAKKAH = GeoPoint(21.4225, 39.8262)

        private val CHOICES = setOf(
            "theme", "hijri_offset", "comfort", "notices", "reward", "alerts", "latitude", "longitude", "follow_place", "home",
            "read_in", "ramadan", "zakat_day", "azan_plan", "method", "asr", "night",
        )
        private fun isChoice(name: String) = name in CHOICES || name.startsWith("reminder_") || name.startsWith("minutes_")

        private val STARTED = booleanPreferencesKey("started")
        private val METHOD = stringPreferencesKey("method")
        private val ASR = stringPreferencesKey("asr")
        private val NIGHT = stringPreferencesKey("night")
        private val LATITUDE = doublePreferencesKey("latitude")
        private val LONGITUDE = doublePreferencesKey("longitude")
        private val PLACE_AT = longPreferencesKey("place_at")
        private val FOLLOW_PLACE = booleanPreferencesKey("follow_place")

        /** Belongs to this phone and its voice service, so it is in no backup. */
        private val VOICE_AGREED = booleanPreferencesKey("voice_agreed")
        private val PLACE_ACCURACY = intPreferencesKey("place_accuracy")
        private val THEME = stringPreferencesKey("theme")
        private val QAZA_PER_DAY = intPreferencesKey("qaza_per_day")
        private val HIJRI_OFFSET = intPreferencesKey("hijri_offset")
        private val MOON_SIGHTING = stringPreferencesKey("moon_sighting")
        private val LAST_READ = stringPreferencesKey("last_read")
        private val BOOKMARKS = stringSetPreferencesKey("bookmarks")
        private val HADITH_MARKS = stringSetPreferencesKey("hadith_marks")
        private val HADITH_PLACE = stringPreferencesKey("hadith_place")
        private val HAS_AZAN = booleanPreferencesKey("has_azan")
        private val MOSQUE = stringPreferencesKey("mosque")
        private val PROFILE = stringPreferencesKey("profile")
        private val ACCEPT_NUDGES = booleanPreferencesKey("accept_nudges")
        private val KEEP_HEALTH = booleanPreferencesKey("keep_health")
        private val RELATIONS = stringPreferencesKey("relations")
        private val RELATION_MAP = MapSerializer(String.serializer(), Relation.serializer())
        private val TEXT_MAP = MapSerializer(String.serializer(), String.serializer())
        private val GRANTS = stringPreferencesKey("grants")
        private val GRANT_MAP = MapSerializer(String.serializer(), MapSerializer(ShareCategory.serializer(), Grant.serializer()))
        private val ACCEPTED = stringPreferencesKey("shares_accepted")
        private val ACCEPTED_MAP = MapSerializer(String.serializer(), Long.serializer())
        private val ALERTS = stringPreferencesKey("alerts")
        private val COMFORT = stringPreferencesKey("comfort")
        private val NOTICES = stringPreferencesKey("notices")
        private val AZAN_PLAN = stringPreferencesKey("azan_plan")
        private val AZAN_STARTED = booleanPreferencesKey("azan_started")
        private val REWARD = stringPreferencesKey("reward")
        private val HOME = stringPreferencesKey("home")
        private val RAMADAN = stringPreferencesKey("ramadan")
        private val RAMADAN_MAP = MapSerializer(String.serializer(), RamadanDay.serializer())
        private val ZAKAT_DAY = stringPreferencesKey("zakat_day")
        private fun minutesKey(prayer: Prayer) = intPreferencesKey("minutes_${prayer.name}")
        private val CYCLE_SHARES = stringPreferencesKey("cycle_shares")
        private val NUDGES_SENT = stringPreferencesKey("nudges_sent")
        private val NUDGES_SEEN = stringPreferencesKey("nudges_seen")
        private fun reminderKey(prayer: Prayer) = stringPreferencesKey("reminder_${prayer.name}")
    }
}
