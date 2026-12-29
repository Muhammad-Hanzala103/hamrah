// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.secure.DeviceKey
import java.io.File
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/** Somebody whose records the app can show. The id stands in the records: never change one. */
@JvmInline
value class Person(val id: String) {
    companion object {
        /** Whoever uses this profile. The same on every phone, with an account and without one. */
        val ME = Person("me")
    }
}

/** What somebody in a group is to the owner. Only the owner sees it. Stored by name: never rename an entry. */
@Serializable
enum class Relation { SPOUSE, PARENT, CHILD, SIBLING, FRIEND, OTHER }

/** Somebody who is in at least one group with the owner, as the server names them. */
@Serializable
data class Member(
    val id: String,
    val name: String,
    /** A drawn figure, counted from 1. */
    val avatar: Int = 0,
    /** What letters to them are sealed with; Base64. Empty until they have opened their account on a phone. */
    val key: String = "",
    val isChild: Boolean = false,
) {
    val person get() = Person(id)
}

@Serializable
data class GroupMember(val id: String, val isAdmin: Boolean = false)

@Serializable
data class Group(val id: String, val name: String, val members: List<GroupMember> = emptyList()) {
    fun isAdmin(id: String?) = members.any { it.id == id && it.isAdmin }
}

/** The own account as the server knows it. */
@Serializable
data class Account(
    val id: String,
    val name: String = "",
    val key: String = "",
    val isChild: Boolean = false,
    /** A child may not join, share or send before a grown-up has said yes. */
    val isApproved: Boolean = true,
    val guardian: String? = null,
    /** Children this account answers for. */
    val children: List<Member> = emptyList(),
)

/** The own groups and everybody in them. Nothing in it says what is shared. */
@Serializable
data class Circle(val me: Account? = null, val groups: List<Group> = emptyList(), val people: List<Member> = emptyList()) {
    fun find(person: Person): Member? = people.firstOrNull { it.id == person.id }
}

/** The last known state of the groups, so that names are there without a connection. */
class CircleStore(file: File, key: DeviceKey) : SealedState<Circle>(file, key, Circle.serializer(), Circle()) {
    val circle: StateFlow<Circle> get() = state
}

/** A year of age from the birthday on. */
object Birthdays {
    /** The coming birthday, or [today] itself on the day. The 29th of February is kept on the last day of the month. */
    fun next(born: java.time.LocalDate, today: java.time.LocalDate): java.time.LocalDate {
        val day = java.time.MonthDay.from(born)
        val thisYear = day.atYear(today.year)
        return if (thisYear < today) day.atYear(today.year + 1) else thisYear
    }

    fun age(born: java.time.LocalDate, today: java.time.LocalDate): Int = java.time.temporal.ChronoUnit.YEARS.between(born, today).toInt()

    /** Below this age an account needs the consent of a grown-up. */
    const val CHILD_UNTIL = 13
}
