// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.Section
import app.hamrah.prayer.data.Settings

/** Everything that opens on a page of its own. */
enum class Page(@StringRes val title: Int, @DrawableRes val art: Int, @StringRes val shortTitle: Int = title) {
    QURAN(R.string.quran_title, R.drawable.art_quran),
    HADITH(R.string.hadith_title, R.drawable.art_hadith, R.string.hadith_short),
    RECITATION(R.string.recitation_title, R.drawable.art_mic),
    LEARN(R.string.learn_title, R.drawable.art_pillars, R.string.learn_short),
    NAMAZ(R.string.namaz_title, R.drawable.art_rug, R.string.namaz_short),
    DUAS(R.string.duas_title, R.drawable.art_tasbih),
    ROZA(R.string.roza_title, R.drawable.art_dates, R.string.roza_short),
    ZAKAT(R.string.zakat_title, R.drawable.art_coins),
    HAJJ(R.string.hajj_title, R.drawable.art_kaaba, R.string.hajj_short),
    NAMES_ALLAH(R.string.names_allah_title, R.drawable.art_allah, R.string.names_allah_short),
    NAMES_PROPHET(R.string.names_prophet_title, R.drawable.art_madinah, R.string.names_prophet_short),
    HISTORY(R.string.history_title, R.drawable.art_hourglass, R.string.history_short),
    MASAIL_MEN(R.string.masail_men_title, R.drawable.art_rulings_men, R.string.masail_men_short),
    MASAIL_WOMEN(R.string.masail_women_title, R.drawable.art_rulings_women, R.string.masail_women_short),
    NIKAH(R.string.nikah_title, R.drawable.art_rings, R.string.nikah_short),
    CLEAN(R.string.clean_title, R.drawable.art_care, R.string.clean_short),
    HUQUQ(R.string.huquq_title, R.drawable.art_shield, R.string.huquq_short),
    NEWBORN(R.string.newborn_title, R.drawable.art_cradle, R.string.newborn_short),
    RAMADAN(R.string.ramadan_title, R.drawable.art_lantern, R.string.ramadan_short),
    SEARCH(R.string.search_title, R.drawable.art_logo),
    KALIMAS(R.string.kalimas_title, R.drawable.art_scroll, R.string.kalimas_short),
    FASTS(R.string.fasts_page, R.drawable.art_dates, R.string.fasts_short),
    QAZA(R.string.qz_title, R.drawable.art_rug, R.string.qz_short),
    HIFZ(R.string.hz_title, R.drawable.art_quran, R.string.hz_short),
    MOSQUE(R.string.mosque_title, R.drawable.art_mosque),
    QIBLA(R.string.qibla_title, R.drawable.art_kaaba, R.string.qibla_short),
    CALENDAR(R.string.calendar, R.drawable.art_calendar),
    SHARE(R.string.share_title, R.drawable.art_scroll),
    GROUPS(R.string.groups_title, R.drawable.art_partner, R.string.groups_short),

    /** One of the people in the groups; the place in it is their id. */
    PERSON(R.string.person_title, R.drawable.art_partner),
    KHATM(R.string.kh_title, R.drawable.art_quran, R.string.kh_short),
    GOALS(R.string.gl_title, R.drawable.art_tasbih, R.string.gl_short),
    GIFTS(R.string.gifts_title, R.drawable.art_gift),
    TRAVEL(R.string.travel_title, R.drawable.art_travel),
    HEALTH(R.string.health_title, R.drawable.art_heart),
    PERIOD(R.string.period_title, R.drawable.art_flower, R.string.period_short),
    SUN(R.string.sun, R.drawable.art_sun),
    MOON(R.string.moon, R.drawable.art_moon),
    WEATHER(R.string.weather, R.drawable.art_weather),

    PROFILE(R.string.profile_title, R.drawable.art_me),
    SHARING(R.string.sharing_title, R.drawable.art_heart),
    ACCOUNT(R.string.account_title, R.drawable.art_refresh),
    LOCK(R.string.lock_title, R.drawable.art_lock),
    REMINDERS(R.string.reminders, R.drawable.art_bell),
    AZAN(R.string.plan_title, R.drawable.art_mosque),
    PLACE(R.string.place, R.drawable.art_pin),
    APPEARANCE(R.string.theme, R.drawable.art_palette),
    COMFORT(R.string.comfort_title, R.drawable.art_eye),
    WIDGET(R.string.widget_title, R.drawable.art_tiles),
    PERMISSIONS(R.string.permissions_title, R.drawable.art_key),
    PRIVACY(R.string.privacy_title, R.drawable.art_shield),
    ASSISTANT(R.string.assistant_title, R.drawable.rafiq, R.string.assistant_short),
    LANGUAGE(R.string.language, R.drawable.art_globe),
    HIJRI(R.string.hijri_adjust, R.drawable.art_lantern),
    BACKUP(R.string.backup, R.drawable.art_cloud),
    UPDATE(R.string.update_title, R.drawable.art_logo),
    CREDITS(R.string.credits_title, R.drawable.art_heart),
    CHECK(R.string.check_title, R.drawable.art_care),
    FEEDBACK(R.string.feedback_title, R.drawable.art_scroll),
    HOME(R.string.home_title, R.drawable.art_tiles),
}

/** Opens a page from anywhere inside another one, optionally at a place in it. */
val LocalOpen = staticCompositionLocalOf<(Page, String?) -> Unit> { { _, _ -> } }

private val WORSHIP = listOf(
    Page.QURAN, Page.HADITH, Page.NAMAZ, Page.DUAS, Page.FASTS, Page.RAMADAN, Page.QAZA, Page.HIFZ, Page.RECITATION, Page.MOSQUE, Page.QIBLA,
)
private val DEEN = listOf(
    Page.LEARN, Page.KALIMAS, Page.NAMES_ALLAH, Page.NAMES_PROPHET, Page.ROZA, Page.ZAKAT, Page.HAJJ, Page.HISTORY, Page.CALENDAR,
)
/** The rulings for men are hidden from whoever says to be a woman, and those for women from whoever says to be a man. */
private fun masail(profile: Profile) =
    listOfNotNull(Page.MASAIL_MEN.takeIf { profile.gender != Gender.FEMALE }, Page.MASAIL_WOMEN.takeIf { profile.gender != Gender.MALE }, Page.HUQUQ, Page.NIKAH, Page.NEWBORN, Page.CLEAN)
internal fun hiddenSections(profile: Profile): Set<Section> = when (profile.gender) {
    Gender.FEMALE -> setOf(Section.MASAIL_MEN)
    Gender.MALE -> setOf(Section.MASAIL_WOMEN)
    null -> emptySet()
}

/** Asked again before a page opens, so that no shortcut, link or restored page leads around what is hidden. */
internal fun mayOpen(page: Page, profile: Profile): Boolean = when (page) {
    Page.MASAIL_MEN -> profile.gender != Gender.FEMALE
    Page.MASAIL_WOMEN -> profile.gender != Gender.MALE
    Page.PERIOD -> profile.gender == Gender.FEMALE
    else -> true
}
private val TOGETHER = listOf(Page.GROUPS, Page.KHATM, Page.GOALS, Page.GIFTS, Page.TRAVEL, Page.SHARE)
private val SKY = listOf(Page.SUN, Page.MOON, Page.WEATHER)
private val SETTINGS_GROUPS = listOf(
    R.string.settings_account to listOf(Page.PROFILE, Page.ACCOUNT, Page.GROUPS, Page.SHARING, Page.BACKUP),
    R.string.settings_look to listOf(Page.LANGUAGE, Page.APPEARANCE, Page.HOME, Page.COMFORT, Page.WIDGET),
    R.string.settings_prayer to listOf(Page.REMINDERS, Page.AZAN, Page.PLACE, Page.HIJRI),
    R.string.settings_safety to listOf(Page.LOCK, Page.PRIVACY, Page.PERMISSIONS),
    R.string.settings_help to listOf(Page.FEEDBACK, Page.ASSISTANT, Page.UPDATE, Page.CHECK, Page.CREDITS),
)
private val SETTINGS = SETTINGS_GROUPS.flatMap { it.second }

/** What the search may lead to. */
internal fun searchablePages(profile: Profile = Profile()): List<Page> =
    WORSHIP + DEEN + masail(profile) + TOGETHER + Page.HEALTH + listOfNotNull(Page.PERIOD.takeIf { mayOpen(it, profile) }) + SKY + SETTINGS

@Composable
internal fun pageLabel(page: Page): String = stringResource(page.shortTitle)

/** Everything there is to open, in its groups. */
internal fun exploreSections(profile: Profile): List<Pair<Int, List<Page>>> = listOf(
        R.string.section_worship to WORSHIP,
        R.string.section_deen to DEEN,
        R.string.section_masail to masail(profile),
        R.string.section_together to TOGETHER,
        R.string.section_you to listOfNotNull(Page.HEALTH, Page.PERIOD.takeIf { mayOpen(it, profile) }, Page.ASSISTANT),
        R.string.section_sky to SKY,
    )

@Composable
fun ExploreScreen(profile: Profile, onOpen: (Page) -> Unit) {
    val sections = exploreSections(profile)
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = pagePadding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchPill(Modifier.weight(1f)) { onOpen(Page.SEARCH) }
                LanguageButton()
            }
        }
        item {
            HamrahCard(onClick = { onOpen(Page.HOME) }, padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Art(Page.HOME.art, 36.dp)
                    Text(stringResource(R.string.home_arrange), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Icon(Glyphs.Forward, null, Modifier.size(18.dp))
                }
            }
        }
        sections.forEach { (title, pages) ->
            item { SectionTitle(stringResource(title)) }
            items(pages.chunked(3)) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { page ->
                        ArtTile(page.art, pageLabel(page), { onOpen(page) }, Modifier.weight(1f))
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The signed-in person and the settings, one page each. */
@Composable
fun MeScreen(settings: Settings, onOpen: (Page) -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val sync by container.sync.state.collectAsStateWithLifecycle()
    val lock by container.lock.state.collectAsStateWithLifecycle()

    @Composable
    fun valueOf(page: Page): String? = when (page) {
        Page.LOCK -> stringResource(if (lock.enabled) R.string.on else R.string.off)
        Page.PLACE -> placeName(settings.place)
        Page.APPEARANCE -> stringResource(themeLabel(settings.theme))
        Page.LANGUAGE -> stringResource(languageLabel(Language.current(context)))
        Page.HIJRI -> ltr("%+d".format(settings.hijriOffsetDays))
        else -> null
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = pagePadding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            HamrahCard(onClick = { onOpen(Page.PROFILE) }, padding = 22.dp) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ProfilePhoto(settings.profile, 66.dp)
                    Column(Modifier.weight(1f)) {
                        Text(callName(settings.profile), style = MaterialTheme.typography.headlineSmall)
                        Text(
                            sync.account ?: stringResource(R.string.profile_this_phone),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        SETTINGS_GROUPS.forEach { (group, pages) -> item { SectionTitle(stringResource(group)) }; items(pages) { page ->
            val shape = MaterialTheme.shapes.medium
            Row(
                Modifier.fillMaxWidth().pressable(shape) { onOpen(page) }.glass(shape)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Art(page.art, 46.dp)
                Text(stringResource(page.title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                valueOf(page)?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Icon(Glyphs.Forward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } }
    }
}

/** Title bar of a page; going back first leaves whatever is open inside the page. */
@Composable
fun PageFrame(title: String, onSearch: (() -> Unit)?, content: @Composable () -> Unit) {
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val speaker = LocalContext.current.container.speaker
    DisposableEffect(Unit) { onDispose { speaker.leave() } }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RoundIconButton(Glyphs.Back, stringResource(R.string.back), { back?.onBackPressed() })
            Text(
                title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = MaterialTheme.typography.headlineSmall.fontSize),
            )
            if (onSearch != null) RoundIconButton(Glyphs.Search, stringResource(R.string.search_title), onSearch)
            LanguageButton()
        }
        content()
    }
}
