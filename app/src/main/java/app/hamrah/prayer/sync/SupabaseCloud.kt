// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.GoalKind
import app.hamrah.prayer.data.Projects
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the owner does with a para of a khatm. */
enum class PartChange { TAKE, GIVE_BACK, DONE, NOT_DONE }

/** The tables and functions of server/schema.sql. Every rule about who may see what is there, not here. */
class SupabaseCloud(private val supabase: SupabaseClient) : Cloud {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

    @Serializable
    private data class Row(val kind: String, val name: String, val data: String, @SerialName("server_ms") val serverAt: Long = 0)

    override suspend fun changedSince(kind: String, since: Long): List<CloudRow> {
        val all = mutableListOf<Row>()
        do {
            // Ordered by name as well, because one batch has one time.
            val page = read(
                "/rest/v1/records?kind=eq.$kind&server_ms=gt.$since&select=kind,name,data,server_ms&order=server_ms,name&limit=$PAGE&offset=${all.size}",
                ListSerializer(Row.serializer()),
            )
            all += page
        } while (page.size == PAGE)
        return all.map { CloudRow(it.name, it.data, it.serverAt) }
    }

    override suspend fun put(kind: String, rows: List<CloudRow>) {
        call("put_records") { put("rows", json.encodeToJsonElement(ListSerializer(Row.serializer()), rows.map { Row(kind, it.name, it.data) })) }
    }

    override suspend fun clear(kind: String): Unit = withContext(Dispatchers.IO) {
        supabase.delete("/rest/v1/records?kind=eq.$kind", supabase.accessToken())
    }

    override suspend fun circle(): Circle = json.decodeFromString(Circle.serializer(), call("my_circle"))

    override suspend fun putShare(share: CloudShare) {
        call("put_share") {
            put("to_person", share.recipient)
            put("what", share.category)
            put("made", share.version)
            put("ends_ms", share.until)
            put("content", share.data)
        }
    }

    override suspend fun sharesForMe(): List<CloudShare> = json.decodeFromString(ListSerializer(CloudShare.serializer()), call("shares_for_me"))

    override suspend fun putGift(gift: CloudGift, content: String) {
        call("put_gift") {
            put("gift", gift.id)
            put("to_person", gift.recipient)
            put("opens_ms", gift.unlockAt)
            put("wrapping", gift.stub)
            put("inside", content)
            put("gone", gift.deleted)
        }
    }

    override suspend fun giftsForMe(since: Long): List<CloudGift> =
        json.decodeFromString(ListSerializer(CloudGift.serializer()), call("gifts_for_me") { put("since_ms", since) })

    override suspend fun giftContent(id: String): String? = json.decodeFromString(String.serializer().nullable, call("open_gift") { put("gift", id) }.ifEmpty { "null" })

    override suspend fun nudge(recipient: String) {
        call("nudge") { put("to_person", recipient) }
    }

    override suspend fun nudgesForMe(): List<CloudNudge> = json.decodeFromString(ListSerializer(CloudNudge.serializer()), call("nudges_for_me"))

    /** Changes whenever there is something new for this account. Small, so that an open app can ask often. */
    suspend fun pulse(): Long = call("pulse").toLongOrNull() ?: 0

    // Account and groups. The answer of the server is always the new state of the circle.

    suspend fun setProfile(name: String, avatar: Int, key: String, childUntil: String?) = circleOf("set_profile") {
        put("new_name", name)
        put("new_avatar", avatar)
        put("new_key", key)
        put("child_until", childUntil)
    }

    /** New keys: whatever was sealed with the ones of before is deleted, because nobody can read it any more. */
    suspend fun startAgain(key: String) = circleOf("start_again") { put("new_key", key) }

    suspend fun createGroup(name: String) = circleOf("create_group") { put("new_name", name) }
    suspend fun renameGroup(id: String, name: String) = circleOf("rename_group") { put("which", id); put("new_name", name) }
    suspend fun join(code: String) = circleOf("join_group") { put("code", code) }
    suspend fun leave(id: String) = circleOf("leave_group") { put("which", id) }
    suspend fun removeMember(group: String, person: String) = circleOf("remove_member") { put("which", group); put("person", person) }
    suspend fun setAdmin(group: String, person: String, on: Boolean) = circleOf("set_admin") { put("which", group); put("person", person); put("is_on", on) }

    /** A code for others to join with. It ends after some days, and every new one replaces the one of before. */
    suspend fun invite(group: String): String = json.decodeFromString(call("invite") { put("which", group) })

    /** On the phone of a child: what the grown-up types into theirs. */
    suspend fun childCode(): String = json.decodeFromString(call("child_code"))
    suspend fun approveChild(code: String) = circleOf("approve_child") { put("code", code) }
    suspend fun releaseChild(id: String) = circleOf("release_child") { put("child", id) }

    /** Deletes everything the server has of this account. */
    suspend fun deleteAccount() {
        call("delete_account")
    }

    // What groups do together. Every answer is the whole of it.

    suspend fun projects() = projectsOf("my_projects")
    suspend fun startKhatm(group: String, title: String, ends: LocalDate?) = projectsOf("start_khatm") { put("which", group); put("new_title", title); put("ends", ends?.toString()) }
    suspend fun setPart(khatm: String, part: Int, wanted: PartChange) = projectsOf("set_part") { put("khatm", khatm); put("which_part", part); put("wanted", wanted.name) }
    suspend fun endKhatm(khatm: String) = projectsOf("end_khatm") { put("khatm", khatm) }
    suspend fun startGoal(group: String, kind: GoalKind, title: String, target: Long, ends: LocalDate?) = projectsOf("start_goal") {
        put("which", group); put("new_kind", kind.name); put("new_title", title); put("new_target", target); put("ends", ends?.toString())
    }
    suspend fun addToGoal(goal: String, amount: Long) = projectsOf("add_to_goal") { put("goal", goal); put("amount", amount) }
    suspend fun endGoal(goal: String) = projectsOf("end_goal") { put("goal", goal) }

    private suspend fun projectsOf(name: String, fields: JsonObjectBuilder.() -> Unit = {}) = json.decodeFromString(Projects.serializer(), call(name, fields))

    /** Without a profile in the answer the server knew the code, but not what it is for. */
    private suspend fun circleOf(name: String, fields: JsonObjectBuilder.() -> Unit) =
        json.decodeFromString(Circle.serializer(), call(name, fields)).also { if (it.me == null) throw CloudDeniedException(name) }

    /** One of the functions in the database, by its name. */
    internal suspend fun call(name: String, fields: JsonObjectBuilder.() -> Unit = {}): String = withContext(Dispatchers.IO) {
        supabase.postJson("/rest/v1/rpc/$name", supabase.accessToken(), buildJsonObject(fields).toString())
    }

    private suspend fun <T> read(path: String, type: KSerializer<T>): T = withContext(Dispatchers.IO) {
        json.decodeFromString(type, supabase.get(path, supabase.accessToken()))
    }

    private companion object {
        const val PAGE = 1000
    }
}
