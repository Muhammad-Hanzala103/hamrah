// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.HomeLayout
import app.hamrah.prayer.data.HomeStyle
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.secure.VaultState
import app.hamrah.prayer.ui.theme.LocalReduceMotion
import kotlinx.coroutines.launch

private const val IN_ROW = 4

/** What may be a shortcut. The private area only after it was set up, and only for its owner. */
@Composable
private fun allowedShortcuts(profile: Profile): Set<String> {
    val vault by LocalContext.current.container.vault.state.collectAsStateWithLifecycle()
    val all = exploreSections(profile).flatMap { it.second }.map { it.name }.toSet()
    return if (vault == VaultState.NEW) all - Page.PERIOD.name else all
}

/** Never a value or a hint, only a name, and a neutral one if its owner wants it so. */
@Composable
private fun shortcutLabel(page: Page, home: HomeLayout): String =
    if (page == Page.PERIOD && home.discreet) stringResource(R.string.home_discreet) else pageLabel(page)

private fun shortcutArt(page: Page, home: HomeLayout) = if (page == Page.PERIOD && home.discreet) R.drawable.art_medal else page.art

/**
 * The shortcuts in pages, side by side in reading direction like the home screen of the phone: the
 * next page, and at the end the place to add one, lies to the right (to the left in Urdu and Arabic).
 */
@Composable
fun HomeShortcuts(profile: Profile, home: HomeLayout, onOpen: (Page) -> Unit, art: Dp = 66.dp) {
    val open = LocalOpen.current
    val pages = home.pages(allowedShortcuts(profile))
    val state = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val still = LocalReduceMotion.current
    fun go(to: Int) {
        if (to in pages.indices) scope.launch { if (still) state.scrollToPage(to) else state.animateScrollToPage(to) }
    }
    val position = stringResource(R.string.home_page, state.currentPage + 1, pages.size)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(state, Modifier.fillMaxWidth().semantics { stateDescription = position }, pageSpacing = 12.dp) { index ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                pages[index].chunked(IN_ROW).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { name ->
                            val page = name?.let { stored -> Page.entries.firstOrNull { it.name == stored } }
                            if (page == null) AddTile(Modifier.weight(1f), art) { open(Page.HOME, "add") }
                            else Tile(shortcutArt(page, home), shortcutLabel(page, home), Modifier.weight(1f), art) { onOpen(page) }
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Arrow(false, state.currentPage > 0) { go(state.currentPage - 1) }
            pages.indices.forEach { index ->
                Box(
                    Modifier.padding(3.dp).size(if (index == state.currentPage) 8.dp else 6.dp).background(
                        if (index == state.currentPage) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant, CircleShape,
                    ),
                )
            }
            Arrow(true, state.currentPage < pages.lastIndex) { go(state.currentPage + 1) }
        }
    }
}

@Composable
private fun Arrow(isNext: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val label = stringResource(if (isNext) R.string.home_next else R.string.home_previous)
    // Wide for the finger and low for the page; a swipe over the pictures does the same.
    Box(
        Modifier.clip(CircleShape).clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label }.size(56.dp, 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        // The glyph points in reading direction; the one that leads back is turned around.
        Icon(Glyphs.Forward, null, Modifier.size(14.dp).rotate(if (isNext) 0f else 180f), tint = LocalContentColor.current.copy(alpha = if (enabled) 1f else 0.35f))
    }
}

@Composable
private fun Tile(art: Int, label: String, modifier: Modifier, size: Dp = 66.dp, onClick: () -> Unit) = Column(
    modifier.pressable(MaterialTheme.shapes.medium, onClick = onClick).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally,
) {
    Art(art, size)
    TileLabel(label)
}

@Composable
private fun AddTile(modifier: Modifier, size: Dp, onClick: () -> Unit) {
    val label = stringResource(R.string.home_add)
    Column(
        modifier.pressable(MaterialTheme.shapes.medium, onClick = onClick).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(size).padding(5.dp).border(1.4.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Glyphs.Plus, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.secondary)
        }
        TileLabel(label)
    }
}

@Composable
private fun TileLabel(label: String) = Text(
    label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelMedium.fontSize),
)

/** Settings → Home, and where "+" leads: the order above, everything there is to choose from below. */
@Composable
fun HomePage(settings: Settings, place: String?) {
    val container = LocalContext.current.container
    val home = settings.home
    val allowed = allowedShortcuts(settings.profile)
    var replacing by rememberSaveable { mutableStateOf<String?>(null) }
    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    fun change(edit: (HomeLayout) -> HomeLayout) { container.scope.launch { container.settings.updateHome(edit) } }
    LaunchedEffect(place) { if (place == "add") list.scrollToItem(1) }

    androidx.compose.foundation.lazy.LazyColumn(contentPadding = pagePadding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), state = list) {
        item {
            InfoCard(R.string.home_layout) {
                Segments(HomeStyle.entries, home.style, { stringResource(if (it == HomeStyle.SWIPE) R.string.home_swipe else R.string.home_two_rows) }) { style ->
                    change { it.copy(style = style) }
                }
                Text(stringResource(if (home.style == HomeStyle.SWIPE) R.string.home_swipe_note else R.string.home_two_rows_note), style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            InfoCard(R.string.home_yours) {
                val names = home.tiles.filter { it in allowed }
                names.forEachIndexed { index, name ->
                    val page = Page.entries.first { it.name == name }
                    val label = shortcutLabel(page, home)
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Art(shortcutArt(page, home), 40.dp)
                            Column(Modifier.weight(1f)) {
                                Text(label, style = MaterialTheme.typography.titleSmall)
                                if (name in home.hidden) Text(stringResource(R.string.home_hidden), style = MaterialTheme.typography.bodySmall)
                            }
                            Step(-90f, stringResource(R.string.home_earlier, label), index > 0) { change { it.move(name, forward = false) } }
                            Step(90f, stringResource(R.string.home_later, label), index < names.lastIndex) { change { it.move(name, forward = true) } }
                        }
                        FlowRow {
                            TextButton(onClick = { replacing = name.takeIf { it != replacing } }) {
                                Text(stringResource(if (replacing == name) R.string.cancel else R.string.home_replace))
                            }
                            TextButton(onClick = { change { it.toggleHidden(name) } }) {
                                Text(stringResource(if (name in home.hidden) R.string.show else R.string.hide))
                            }
                            TextButton(onClick = { change { it.remove(name) } }) { Text(stringResource(R.string.remove)) }
                        }
                    }
                }
                if (Page.PERIOD.name in allowed) SwitchRow(R.string.home_discreet_switch, home.discreet, R.string.home_discreet_note) { on -> change { it.copy(discreet = on) } }
                TextButton(onClick = { change { it.reset() } }) { Text(stringResource(R.string.home_reset)) }
            }
        }
        replacing?.let { old ->
            item {
                val page = Page.entries.first { it.name == old }
                Text(stringResource(R.string.home_replace_with, shortcutLabel(page, home)), color = MaterialTheme.colorScheme.secondary)
            }
        }
        exploreSections(settings.profile).forEach { (title, pages) ->
            item { SectionTitle(stringResource(title)) }
            val choices = pages.filter { it.name in allowed }
            items(choices.chunked(IN_ROW).size) { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val tiles = choices.chunked(IN_ROW)[row]
                    tiles.forEach { page ->
                        val on = page.name in home.shown(allowed)
                        Box(Modifier.weight(1f)) {
                            Tile(shortcutArt(page, home), shortcutLabel(page, home), Modifier.fillMaxWidth()) {
                                val old = replacing
                                if (old != null) change { it.replace(old, page.name) } else change { if (on) it.remove(page.name) else it.add(page.name) }
                                replacing = null
                            }
                            if (on) Box(Modifier.align(Alignment.TopEnd)) { StatusDisc(true, 22.dp) }
                        }
                    }
                    repeat(IN_ROW - tiles.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun Step(turn: Float, label: String, enabled: Boolean, onClick: () -> Unit) =
    IconButton(onClick, Modifier.semantics { contentDescription = label }, enabled = enabled) {
        // Up and down look the same in both writing directions.
        val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
        Icon(Glyphs.Forward, null, Modifier.size(16.dp).rotate(if (mirrored) -turn else turn))
    }

/** Offered once inside the private area, after it was set up. */
@Composable
internal fun HomeOffer(settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    val store = androidx.compose.runtime.remember { context.getSharedPreferences("private_hints", android.content.Context.MODE_PRIVATE) }
    var answered by androidx.compose.runtime.remember { mutableStateOf(store.getBoolean("home", false)) }
    if (answered || Page.PERIOD.name in settings.home.tiles) return
    fun answer(edit: ((HomeLayout) -> HomeLayout)?) {
        store.edit().putBoolean("home", true).apply()
        answered = true
        if (edit != null) container.scope.launch { container.settings.updateHome(edit) }
    }
    fun put(home: HomeLayout) = if (Page.DUAS.name in home.tiles) home.replace(Page.DUAS.name, Page.PERIOD.name) else home.add(Page.PERIOD.name)
    HamrahCard {
        Text(stringResource(R.string.home_offer))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { answer { put(it).copy(discreet = true) } }) { Text(stringResource(R.string.home_offer_neutral)) }
            TextButton(onClick = { answer { put(it).copy(discreet = false) } }) { Text(stringResource(R.string.home_offer_named)) }
            TextButton(onClick = { answer(null) }) { Text(stringResource(R.string.not_now)) }
        }
    }
}