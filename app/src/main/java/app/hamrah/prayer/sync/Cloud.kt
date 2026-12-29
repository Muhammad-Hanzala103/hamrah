// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.sync

import app.hamrah.prayer.data.Circle
import app.hamrah.prayer.data.InstantSerializer
import java.io.IOException
import java.time.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The server refused: this account may not see or change that. */
class CloudDeniedException(message: String? = null) : Exception(message)

/** The server no longer knows this sign-in. Nothing is lost; the person signs in once more. */
class SessionEndedException(cause: Throwable? = null) : Exception(cause)

/** An own record as the server holds it. Neither [name] nor [data] says anything without the keys of the account. */
data class CloudRow(
    val name: String,
    val data: String,
    /** When the server stored it, in milliseconds; ignored when writing. */
    val serverAt: Long = 0,
)

/** What [owner] lets [recipient] see of one category, sealed for the recipient. Without [data] nothing may be seen any more. */
@Serializable
data class CloudShare(
    val owner: String,
    val recipient: String,
    val category: String,
    val version: Int,
    /** The server stops handing it out at this moment by its own clock. */
    @SerialName("until_ms") val until: Long? = null,
    val data: String? = null,
)

/** A gift as both sides may know it before the day. [stub] is sealed for the recipient. */
@Serializable
data class CloudGift(
    val id: String,
    val sender: String,
    val recipient: String,
    @SerialName("unlock_ms") val unlockAt: Long,
    val stub: String,
    val deleted: Boolean = false,
    @SerialName("server_ms") val serverAt: Long = 0,
)

@Serializable
data class CloudNudge(val sender: String, @SerialName("at_ms") val at: Long)

/**
 * The server as the sync sees it. Every call throws [IOException] when offline, [CloudDeniedException] when refused
 * and [SessionEndedException] when the sign-in is over.
 */
interface Cloud {
    /** Own records of one kind that the server took after [since], oldest first. */
    suspend fun changedSince(kind: String, since: Long): List<CloudRow>
    suspend fun put(kind: String, rows: List<CloudRow>)
    suspend fun clear(kind: String)

    suspend fun circle(): Circle

    /** An older version than the one it has is refused. */
    suspend fun putShare(share: CloudShare)
    suspend fun sharesForMe(): List<CloudShare>

    /** The [content] stays closed to the recipient until the time of the gift, by the clock of the server. */
    suspend fun putGift(gift: CloudGift, content: String)
    suspend fun giftsForMe(since: Long): List<CloudGift>

    /** Null while its time has not come, or when it no longer exists. */
    suspend fun giftContent(id: String): String?

    suspend fun nudge(recipient: String)
    suspend fun nudgesForMe(): List<CloudNudge>
}

/** Bytes of gift files and recitations; contents are encrypted with their own key before they leave. */
interface FileStore {
    fun isOnPhone(id: String): Boolean
    fun removeFromPhone(id: String)
    suspend fun upload(id: String, key: String)

    /** [owner] is the account whose file it is; null for the own one. */
    suspend fun download(owner: String?, id: String, key: String)
    suspend fun delete(id: String)
}

interface SyncCursors {
    fun get(path: String): Long
    fun set(path: String, value: Long)
}

/** All the receiver may know before the day: that a gift exists, how it is wrapped and what the sender lets them guess. */
@Serializable
data class GiftStub(
    @Serializable(InstantSerializer::class) val updatedAt: Instant,
    val hint: String = "",
    val wrap: String = "",
    val secret: Boolean = false,
    val replyTo: String = "",
)

/** [filesPending] means records are in sync but some files still have to be transferred. */
data class SyncReport(val filesPending: Boolean)
