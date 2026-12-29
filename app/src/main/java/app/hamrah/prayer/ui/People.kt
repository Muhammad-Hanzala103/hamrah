// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.AppContainer
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.Gender
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.Profile
import app.hamrah.prayer.data.Relation

/** The own groups and the people in them, as last known. */
@Composable
internal fun rememberCircle(): Circle {
    val circle by LocalContext.current.container.people.circle.collectAsStateWithLifecycle()
    return circle
}

/** Everybody but the owner, by name. */
internal fun Circle.persons(): List<Person> = people.sortedBy { it.name.lowercase() }.map { it.person }

/** As the person calls themselves. */
@Composable
internal fun Person.localName(): String =
    if (this == Person.ME) stringResource(R.string.person_me) else rememberCircle().find(this)?.name ?: stringResource(R.string.person_gone)

/** The same outside of a page. */
internal fun AppContainer.nameOf(person: Person): String =
    if (person == Person.ME) appContext.getString(R.string.person_me) else people.circle.value.find(person)?.name ?: appContext.getString(R.string.person_gone)

internal fun relationLabel(relation: Relation) = when (relation) {
    Relation.SPOUSE -> R.string.rel_spouse
    Relation.PARENT -> R.string.rel_parent
    Relation.CHILD -> R.string.rel_child
    Relation.SIBLING -> R.string.rel_sibling
    Relation.FRIEND -> R.string.rel_friend
    Relation.OTHER -> R.string.rel_other
}

/** Drawn, friendly figures. The number of one of them, counted from 1, is stored and sent: only ever add at the end. */
internal val FIGURES = listOf(R.drawable.art_man, R.drawable.art_man2, R.drawable.art_man3, R.drawable.art_woman, R.drawable.art_woman2)

/** Which of them to choose from, by what the person says about themselves. */
internal fun figuresFor(gender: Gender?): List<Int> = when (gender) {
    Gender.MALE -> listOf(1, 2, 3)
    Gender.FEMALE -> listOf(4, 5)
    null -> listOf(1, 2, 3, 4, 5)
}

/** The figure of the owner. Without a choice it is the first one that fits. */
@DrawableRes
internal fun figureOf(profile: Profile): Int = FIGURES[(profile.avatar.takeIf { it in figuresFor(profile.gender) } ?: figuresFor(profile.gender).first()) - 1]

/** The figure of somebody else, as they chose it. */
@DrawableRes
internal fun figureOf(avatar: Int): Int = FIGURES.getOrNull(avatar - 1) ?: R.drawable.art_partner

/** One tap for one person; nothing at all when there is only one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonChoice(people: List<Person>, chosen: Person?, onChoose: (Person) -> Unit) {
    if (people.size < 2) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        people.forEach { person -> FilterChip(person == chosen, { onChoose(person) }, { Text(person.localName()) }) }
    }
}

/** Hands a text to whatever app the person likes to write with. */
internal fun Context.shareText(text: String) =
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
