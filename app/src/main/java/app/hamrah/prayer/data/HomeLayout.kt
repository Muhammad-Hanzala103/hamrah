// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import kotlinx.serialization.Serializable

/** Stored by name: never rename an entry. */
enum class HomeStyle(val slots: Int) {
    /** One row of four, further ones beside it. */
    SWIPE(4),

    /** Two rows of four, further ones beside them. */
    TWO_ROWS(8),
}

/**
 * The shortcuts of the first page, by the names of their pages. Changing the style keeps them and
 * their order; nothing is ever dropped because it does not fit.
 */
@Serializable
data class HomeLayout(
    val tiles: List<String> = START,
    /** Still in the list, but not on the first page at the moment. */
    val hidden: Set<String> = emptySet(),
    val style: HomeStyle = HomeStyle.SWIPE,
    /** The private area appears under a name that says nothing. */
    val discreet: Boolean = true,
) {
    /** Only what exists for this person; an unknown name stays stored and is passed over. */
    fun shown(allowed: Set<String>): List<String> = tiles.distinct().filter { it in allowed && it !in hidden }

    /** Every page has all its slots; null stands for "+". After the last full page there is always one more. */
    fun pages(allowed: Set<String>): List<List<String?>> {
        val filled = shown(allowed).chunked(style.slots).map { page -> page + List(style.slots - page.size) { null } }
        return if (filled.lastOrNull()?.contains(null) == true) filled else filled + listOf(List(style.slots) { null })
    }

    fun add(name: String) = if (name in tiles) copy(hidden = hidden - name) else copy(tiles = tiles + name)

    fun remove(name: String) = copy(tiles = tiles - name, hidden = hidden - name)

    fun toggleHidden(name: String) = copy(hidden = if (name in hidden) hidden - name else hidden + name)

    /** [new] takes the place of [old]; if it was there already, the two change places. */
    fun replace(old: String, new: String): HomeLayout {
        val at = tiles.indexOf(old)
        if (at < 0 || old == new) return this
        val other = tiles.indexOf(new)
        return copy(
            tiles = tiles.mapIndexed { index, name -> if (index == at) new else if (index == other) old else name },
            hidden = if (other >= 0) hidden - new else hidden - old - new,
        )
    }

    /** One step towards the beginning or the end. */
    fun move(name: String, forward: Boolean): HomeLayout {
        val from = tiles.indexOf(name)
        val to = if (forward) from + 1 else from - 1
        if (from < 0 || to !in tiles.indices) return this
        return copy(tiles = tiles.toMutableList().apply { add(to, removeAt(from)) })
    }

    /** The start again; the style is a matter of taste and stays. */
    fun reset() = HomeLayout(style = style, discreet = discreet)

    companion object {
        val START = listOf("QURAN", "NAMAZ", "DUAS", "GROUPS")
    }
}