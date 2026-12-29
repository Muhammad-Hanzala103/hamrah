// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import app.hamrah.prayer.secure.DeviceKey
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The last known state of something on the server, so that it is there without a connection. Encrypted with a key of this phone. */
open class SealedState<T>(private val file: File, private val key: DeviceKey, private val serializer: KSerializer<T>, private val empty: T) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val mutable = MutableStateFlow(read())
    val state: StateFlow<T> = mutable.asStateFlow()

    suspend fun set(value: T) {
        if (value == mutable.value) return
        withContext(Dispatchers.IO) {
            if (value == empty) file.delete() else file.writeBytes(key.seal(json.encodeToString(serializer, value).toByteArray()))
        }
        mutable.value = value
    }

    private fun read(): T = try {
        if (!file.exists()) empty else key.open(file.readBytes())?.let { json.decodeFromString(serializer, it.decodeToString()) } ?: empty
    } catch (_: SerializationException) {
        empty // It comes again with the next synchronisation.
    }
}
