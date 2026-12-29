// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer

import androidx.compose.ui.input.nestedscroll.nestedScroll
import app.hamrah.prayer.ui.rememberReading
import app.hamrah.prayer.ui.GoalsPage
import app.hamrah.prayer.ui.HifzPage
import app.hamrah.prayer.ui.KhatmPage
import app.hamrah.prayer.ui.QazaPage
import app.hamrah.prayer.ui.ReadingBar
import app.hamrah.prayer.ui.READING_BAR
import app.hamrah.prayer.ui.LocalBarSpace
import app.hamrah.prayer.ui.Hands
import androidx.compose.animation.core.tween
import app.hamrah.prayer.ui.mayOpen
import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.hamrah.prayer.data.Comfort
import app.hamrah.prayer.data.LogResult
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Section
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.ThemeMode
import app.hamrah.prayer.debug.PreviewTools
import app.hamrah.prayer.diagnostics.CrashLog
import app.hamrah.prayer.diagnostics.showRescue
import app.hamrah.prayer.ui.FeedbackPage
import app.hamrah.prayer.ui.AccountPage
import app.hamrah.prayer.ui.AzanPlanPage
import app.hamrah.prayer.ui.AppearancePage
import app.hamrah.prayer.ui.AssistantScreen
import app.hamrah.prayer.ui.BackupPage
import app.hamrah.prayer.ui.CalendarScreen
import app.hamrah.prayer.ui.CheckPage
import app.hamrah.prayer.ui.ComfortPage
import app.hamrah.prayer.ui.ContentScreen
import app.hamrah.prayer.ui.CreditsPage
import app.hamrah.prayer.ui.CycleScreen
import app.hamrah.prayer.ui.ExploreScreen
import app.hamrah.prayer.ui.FastsScreen
import app.hamrah.prayer.ui.GiftsScreen
import app.hamrah.prayer.ui.Glyphs
import app.hamrah.prayer.ui.HadithScreen
import app.hamrah.prayer.ui.RafiqBubble
import app.hamrah.prayer.ui.HealthScreen
import app.hamrah.prayer.ui.HijriPage
import app.hamrah.prayer.ui.HomePage
import app.hamrah.prayer.ui.HomeScreen
import app.hamrah.prayer.ui.Language
import app.hamrah.prayer.ui.LanguagePage
import app.hamrah.prayer.ui.LocalBottomSpace
import app.hamrah.prayer.ui.LocalOpen
import app.hamrah.prayer.ui.LockPage
import app.hamrah.prayer.ui.LockScreen
import app.hamrah.prayer.ui.MeScreen
import app.hamrah.prayer.ui.MoonScreen
import app.hamrah.prayer.ui.MosquePage
import app.hamrah.prayer.ui.HamrahBackground
import app.hamrah.prayer.ui.Page
import app.hamrah.prayer.ui.PageColumn
import app.hamrah.prayer.ui.PageFrame
import app.hamrah.prayer.ui.GroupsPage
import app.hamrah.prayer.ui.PersonScreen
import app.hamrah.prayer.ui.figureOf
import app.hamrah.prayer.ui.signInMessage
import app.hamrah.prayer.ui.restartApp
import app.hamrah.prayer.sync.SignInResult
import app.hamrah.prayer.sync.SupabaseClient
import android.content.Intent
import android.widget.Toast
import kotlinx.coroutines.flow.map
import app.hamrah.prayer.ui.PermissionsPage
import app.hamrah.prayer.ui.PlacePage
import app.hamrah.prayer.ui.PrayersScreen
import app.hamrah.prayer.ui.PrivacyPage
import app.hamrah.prayer.ui.ProfilePage
import app.hamrah.prayer.ui.QiblaScreen
import app.hamrah.prayer.ui.QuranScreen
import app.hamrah.prayer.ui.isRtl
import app.hamrah.prayer.ui.LocalHijriDay
import app.hamrah.prayer.ui.LocalPersonArt
import app.hamrah.prayer.ui.RamadanScreen
import app.hamrah.prayer.ui.Calculators
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.ui.RecitationScreen
import app.hamrah.prayer.ui.RemindersPage
import app.hamrah.prayer.ui.ScreenState
import app.hamrah.prayer.ui.SearchScreen
import app.hamrah.prayer.ui.ShareScreen
import app.hamrah.prayer.ui.SharingPage
import app.hamrah.prayer.ui.SpeakerProblems
import app.hamrah.prayer.ui.SunScreen
import app.hamrah.prayer.ui.TrackerState
import app.hamrah.prayer.ui.TrackerViewModel
import app.hamrah.prayer.ui.TravelScreen
import app.hamrah.prayer.ui.UpdateOffer
import app.hamrah.prayer.ui.UpdatePage
import app.hamrah.prayer.ui.WeatherScreen
import app.hamrah.prayer.ui.WelcomeScreen
import app.hamrah.prayer.ui.WidgetPage
import app.hamrah.prayer.ui.glass
import app.hamrah.prayer.ui.localName
import app.hamrah.prayer.ui.theme.LocalReduceMotion
import app.hamrah.prayer.ui.theme.HamrahTheme
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** A fragment activity, because Android's fingerprint prompt needs one. */
class MainActivity : FragmentActivity() {
    private val viewModel: TrackerViewModel by viewModels()
    private var leftAt: Long? = null

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(Language.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (CrashLog.isTroubled(this)) {
            showRescue(this)
            return
        }
        lifecycleScope.launch {
            delay(10_000)
            CrashLog.startedWell(applicationContext)
        }
        enableEdgeToEdge()
        // After a change of language or theme, the frame around the content would keep room for the
        // system bars, although the app draws behind them.
        (findViewById<View>(android.R.id.content).parent as? View)?.fitsSystemWindows = false
        clearNavigationBar()
        lifecycleScope.launch {
            // While the app is open, what others change appears within a minute.
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { container.updates.checkIfDue() }
                container.sync.state.map { it.account }.distinctUntilChanged().collectLatest { account ->
                    if (account == null) return@collectLatest
                    container.sync.request()
                    container.sync.news().conflate().collect { container.sync.run() }
                }
            }
        }
        if (savedInstanceState == null) signedIn(intent)
        container.quranTexts.followLanguage()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                container.whereabouts.refresh()
                val now = container.settingsNow()
                if (now.owner != null && now.hasPlace) container.timesCheck.run(now.place, container.clock.instant().atZone(container.schedule.zone).toLocalDate())
            }
        }
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val lock by container.lock.state.collectAsStateWithLifecycle()
            val dark = when (settings?.theme) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                else -> isSystemInDarkTheme()
            }
            LaunchedEffect(dark) {
                val bars = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
                clearNavigationBar()
            }
            LaunchedEffect(lock.enabled) {
                // With a lock, the app switcher shows no picture of the last screen.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(!lock.enabled)
            }
            HamrahTheme(dark, settings?.comfort ?: Comfort()) { HamrahBackground { HamrahApp(viewModel, settings, lock.locked) } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        signedIn(intent)
    }

    /** The browser comes back from signing in. */
    private fun signedIn(intent: Intent?) {
        val answer = intent?.data?.takeIf { it.toString().startsWith(SupabaseClient.RETURN) } ?: return
        lifecycleScope.launch {
            val result = container.sync.finishSignIn(answer)
            if (result == SignInResult.SWITCHED) restartApp(this@MainActivity)
            else signInMessage(result)?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show() }
        }
    }

    /** No grey strip behind the gesture line. */
    private fun clearNavigationBar() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
    }

    override fun onStop() {
        super.onStop()
        if (CrashLog.isTroubled(this)) return
        container.speaker.leave()
        container.cycle.close()
        leftAt = SystemClock.elapsedRealtime()
        // A dark screen means the phone was put away, whatever the time says.
        if (!getSystemService(PowerManager::class.java).isInteractive) container.lock.lock()
    }

    override fun onStart() {
        super.onStart()
        if (CrashLog.isTroubled(this)) return
        val after = container.lock.state.value.afterSeconds * 1000L
        leftAt?.let { if (SystemClock.elapsedRealtime() - it > after) container.lock.lock() }
        leftAt = null
    }
}

private enum class MainTab(@StringRes val title: Int, val icon: ImageVector) {
    HOME(R.string.tab_home, Glyphs.Home),
    PRAYERS(R.string.today_title, Glyphs.Prayers),
    EXPLORE(R.string.explore_title, Glyphs.Explore),
    ME(R.string.tab_me, Glyphs.Me),
}

@Composable
private fun HamrahApp(viewModel: TrackerViewModel, settings: Settings?, lockOn: Boolean) {
    val locked = lockOn
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    val container = LocalContext.current.container
    var tab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    // Open pages, the latest last, each as "PAGE" or "PAGE|place in it".
    var pages by rememberSaveable { mutableStateOf(emptyList<String>()) }
    fun open(page: Page, target: String? = null) {
        val entry = listOfNotNull(page.name, target).joinToString("|")
        if (entry != pages.lastOrNull()) pages = pages + entry // A double tap opens it once.
    }
    SpeakerProblems()

    LaunchedEffect(viewModel) {
        // The latest tap replaces the message of the one before.
        viewModel.results.collectLatest { event ->
            val message = when (event.result) {
                LogResult.LOGGED -> R.string.cy_saved
                LogResult.ALREADY_LOGGED -> R.string.error_already_logged
                LogResult.TOO_EARLY -> R.string.error_too_early
                LogResult.IN_FUTURE -> R.string.error_in_future
                LogResult.WINDOW_OVER -> R.string.error_window_over
            }
            val undo = event.undo
            val answer = snackbar.showSnackbar(
                resources.getString(message), undo?.let { resources.getString(R.string.undo) }, duration = SnackbarDuration.Short,
            )
            if (answer == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }

    val tracker = (state as? ScreenState.Ready)?.tracker
    val calm = !locked
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = { if (tracker != null && calm && pages.isEmpty()) BottomBar(tab) { tab = it } },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        val bottom = padding.calculateBottomPadding()
        val sides = Modifier.padding(
            padding.calculateStartPadding(direction), padding.calculateTopPadding(), padding.calculateEndPadding(direction),
        )
        val persons = settings?.let { figureOf(it.profile) to R.drawable.art_partner }
        val hijriDay = if (tracker == null || settings == null) 0 else {
            val day = tracker.now.atZone(container.schedule.zone).toLocalDate()
            HijriCalendar.of(day, settings.hijriOffsetDays).day
        }
        // On Home everything stands on one screen, so nothing may lie over it there.
        val barHere = calm && tracker != null && (pages.isNotEmpty() || tab != MainTab.HOME)
        val barSpace = if (rememberReading() && barHere) READING_BAR else 0.dp
        CompositionLocalProvider(LocalBottomSpace provides bottom, LocalBarSpace provides barSpace, LocalOpen provides ::open, LocalHijriDay provides hijriDay, LocalPersonArt provides persons) { Box(sides.nestedScroll(Hands)) {
            Column {
            PreviewTools.Banner()
            when {
                locked -> Box(Modifier.padding(bottom = bottom)) { LockScreen() }
                state == ScreenState.ChooseOwner ->
                    Box(Modifier.padding(bottom = bottom)) { settings?.let { WelcomeScreen(it) } }
                tracker != null && settings != null -> {
                    val saved = rememberSaveableStateHolder()
                    val still = LocalReduceMotion.current
                    BackHandler(enabled = pages.isEmpty() && tab != MainTab.HOME) { tab = MainTab.HOME }
                    BackHandler(enabled = pages.isNotEmpty()) {
                        saved.removeState(pages.joinToString(" "))
                        pages = pages.dropLast(1)
                    }
                    AnimatedContent(
                        pages to tab,
                        transitionSpec = {
                            if (still) {
                                EnterTransition.None togetherWith ExitTransition.None
                            } else if (targetState.first.size > initialState.first.size) {
                                (fadeIn(tween(170)) + slideInVertically(tween(210)) { it / 16 }) togetherWith fadeOut(tween(90))
                            } else {
                                fadeIn(tween(150)) togetherWith fadeOut(tween(90))
                            }
                        },
                        label = "page",
                    ) { (openPages, openTab) ->
                        val openPage = openPages.lastOrNull()
                        if (openPage != null) {
                            // The whole way there, as the page that is leaving is still shown for a moment.
                            saved.SaveableStateProvider(openPages.joinToString(" ")) {
                                PageContent(
                                    Page.valueOf(openPage.substringBefore("|")),
                                    openPage.substringAfter("|", "").ifEmpty { null }, tracker, settings, ::open,
                                ) { day ->
                                    viewModel.showDate(day, tracker.today)
                                    pages = emptyList()
                                    tab = MainTab.PRAYERS
                                }
                            }
                        } else {
                            saved.SaveableStateProvider(openTab) {
                                TabContent(openTab, tracker, settings, viewModel, { tab = it }) { open(it) }
                            }
                        }
                    }
                }
            }
            }
            val rafiq by container.assistant.options.collectAsStateWithLifecycle()
            if (calm && tracker != null && pages.isEmpty()) {
                UpdateOffer { open(Page.UPDATE) }
                if (rafiq.bubble && tab.name in rafiq.bubbleOn) {
                    // On Home it rests beside the dots of the shortcuts, where it covers nothing.
                    if (tab == MainTab.HOME) RafiqBubble(62.dp, 76.dp) { open(Page.ASSISTANT) } else RafiqBubble(lift = barSpace) { open(Page.ASSISTANT) }
                }
            }
            if (barHere) ReadingBar(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom))
        } }
    }
}

@Composable
private fun TabContent(
    tab: MainTab,
    tracker: TrackerState,
    settings: Settings,
    viewModel: TrackerViewModel,
    onTab: (MainTab) -> Unit,
    onOpen: (Page) -> Unit,
) = when (tab) {
    MainTab.HOME -> HomeScreen(
        tracker, settings,
        onLogNow = { viewModel.logNow(tracker, it.date, it.prayer) },
        onShowPrayers = {
            viewModel.showDate(tracker.today, tracker.today)
            onTab(MainTab.PRAYERS)
        },
        onOpen = onOpen,
    )
    MainTab.PRAYERS -> PrayersScreen(
        state = tracker,
        settings = settings,
        onShowDate = { viewModel.showDate(it, tracker.today) },
        onLogNow = { date, prayer -> viewModel.logNow(tracker, date, prayer) },
        onSetTime = { prayer, time -> viewModel.setTime(tracker, prayer, time) },
        onMissed = { viewModel.markMissed(tracker, it) },
        onDelete = { viewModel.delete(tracker, it) },
    )
    MainTab.EXPLORE -> ExploreScreen(settings.profile, onOpen)
    MainTab.ME -> MeScreen(settings, onOpen)
}

@Composable
private fun PageContent(
    page: Page,
    target: String?,
    tracker: TrackerState,
    settings: Settings,
    onOpen: (Page, String?) -> Unit,
    onEditDay: (LocalDate) -> Unit,
) {
    val owner = tracker.owner
    val container = LocalContext.current.container
    val date = tracker.now.atZone(LocalContext.current.container.schedule.zone).toLocalDate()
    val title = if (page == Page.PERSON && target != null) Person(target).localName() else stringResource(page.title)
    PageFrame(title, onSearch = { onOpen(Page.SEARCH, null) }.takeIf { page != Page.SEARCH }) {
        when (page) {
            Page.QURAN -> QuranScreen(target)
            Page.HADITH -> HadithScreen(date, target)
            Page.RECITATION -> RecitationScreen(owner, target)
            Page.LEARN -> ContentScreen(Section.BASICS, target)
            Page.KALIMAS -> ContentScreen(Section.KALIMAS, target)
            Page.NAMAZ -> ContentScreen(Section.NAMAZ, target)
            Page.DUAS -> ContentScreen(Section.DUAS, target)
            Page.ROZA -> ContentScreen(Section.ROZA, target)
            Page.ZAKAT -> ContentScreen(Section.ZAKAT, target) { item { Calculators(date, settings) } }
            Page.HAJJ -> ContentScreen(Section.HAJJ, target)
            Page.NAMES_ALLAH -> ContentScreen(Section.NAMES_ALLAH)
            Page.NAMES_PROPHET -> ContentScreen(Section.NAMES_PROPHET)
            Page.HISTORY -> ContentScreen(Section.HISTORY, target)
            Page.MASAIL_MEN -> if (mayOpen(page, settings.profile)) ContentScreen(Section.MASAIL_MEN, target)
            Page.MASAIL_WOMEN -> if (mayOpen(page, settings.profile)) ContentScreen(Section.MASAIL_WOMEN, target)
            Page.NIKAH -> ContentScreen(Section.NIKAH, target)
            Page.CLEAN -> ContentScreen(Section.CLEAN, target)
            Page.HUQUQ -> ContentScreen(Section.HUQUQ, target)
            Page.NEWBORN -> ContentScreen(Section.NEWBORN, target)
            Page.RAMADAN -> RamadanScreen(owner, date, tracker.now, settings)
            Page.SEARCH -> SearchScreen(owner, settings, target, onOpen)
            Page.PROFILE -> ProfilePage(owner, settings, date)
            Page.SHARING -> SharingPage(settings, target, onOpen)
            Page.FASTS -> FastsScreen(owner, date, tracker.now, settings, target)
            Page.QAZA -> QazaPage(owner, date, settings)
            Page.HIFZ -> HifzPage(owner, date)
            Page.KHATM -> KhatmPage(owner, onOpen)
            Page.GOALS -> GoalsPage(owner, onOpen)
            Page.MOSQUE -> MosquePage(settings, date)
            Page.QIBLA -> QiblaScreen(settings, tracker.now)
            Page.CALENDAR -> CalendarScreen(owner, date, tracker, settings, target, onEditDay)
            Page.SHARE -> ShareScreen(owner, tracker, settings, target)
            Page.GROUPS -> GroupsPage(owner, settings, onOpen)
            Page.PERSON -> target?.let { PersonScreen(Person(it), tracker.today, tracker.now, settings, onOpen) }
            Page.GIFTS -> GiftsScreen(owner, date, tracker.now, tracker.stats.streakDays, settings.hijriOffsetDays)
            Page.FEEDBACK -> FeedbackPage(owner, settings)
            Page.TRAVEL -> TravelScreen(owner, settings)
            Page.HEALTH -> HealthScreen(owner, tracker.today, settings, target, onOpen)
            Page.PERIOD -> if (mayOpen(page, settings.profile)) CycleScreen(settings) { onOpen(it, null) }
            Page.SUN -> SunScreen(tracker, settings.place)
            Page.MOON -> MoonScreen(tracker, settings.place, settings.hijriOffsetDays)
            Page.WEATHER -> WeatherScreen(settings, date)
            Page.ACCOUNT -> AccountPage(owner, settings, onOpen)
            Page.CHECK -> CheckPage()
            Page.HOME -> HomePage(settings, target)
            Page.LOCK -> LockPage()
            Page.REMINDERS -> RemindersPage(settings, tracker.today)
            Page.AZAN -> AzanPlanPage(settings, tracker.now)
            Page.PLACE -> PlacePage(settings)
            Page.APPEARANCE -> AppearancePage(settings)
            Page.COMFORT -> ComfortPage(settings)
            Page.WIDGET -> WidgetPage()
            Page.PERMISSIONS -> PermissionsPage()
            Page.PRIVACY -> PrivacyPage(settings)
            Page.ASSISTANT -> AssistantScreen(owner, tracker, settings, target)
            Page.LANGUAGE -> LanguagePage()
            Page.HIJRI -> HijriPage(settings)
            Page.BACKUP -> BackupPage(tracker.today)
            Page.UPDATE -> UpdatePage()
            Page.CREDITS -> CreditsPage()
        }
    }
}

@Composable
private fun BottomBar(selected: MainTab, onSelect: (MainTab) -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    Row(
        Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .shadow(10.dp, shape).background(MaterialTheme.colorScheme.surfaceContainer, shape)
            .glass(shape).padding(6.dp).selectableGroup(),
    ) {
        MainTab.entries.forEach { tab ->
            val chosen = tab == selected
            val color = if (chosen) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                    .selectable(chosen, role = Role.Tab) { onSelect(tab) }.padding(vertical = if (isRtl()) 3.dp else 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                // Urdu letters climb above their line.
                verticalArrangement = Arrangement.spacedBy(if (isRtl()) 10.dp else 0.dp),
            ) {
                Icon(tab.icon, null, Modifier.size(25.dp), tint = color)
                Text(stringResource(tab.title), color = color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}
