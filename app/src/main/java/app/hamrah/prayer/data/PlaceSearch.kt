// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context
import androidx.core.content.edit
import app.hamrah.prayer.core.time.GeoPoint
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A place that was looked for, with its name in the language it was found in. */
@Serializable
data class FoundPlace(val name: String, val latitude: Double, val longitude: Double, val region: String = "") {
    val point get() = GeoPoint(latitude, longitude)
}

/**
 * Finds every town and village of the world by its name, from the free service of Open-Meteo (names of GeoNames). What
 * is typed goes there only when the person asks for it. The places that were chosen are kept on this phone and
 * give their names to what is near them.
 */
class PlaceSearch(context: Context) {
    private val store = context.getSharedPreferences("places", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(read())

    /** Chosen before, the last one first. */
    val known: StateFlow<List<FoundPlace>> = mutable.asStateFlow()

    /** Null without a connection. [language] is "en", "ur" or "ar". */
    suspend fun find(name: String, language: String): List<FoundPlace>? = withContext(Dispatchers.IO) {
        try {
            val address = "https://geocoding-api.open-meteo.com/v1/search?count=12&format=json&language=$language&name=" + URLEncoder.encode(name.trim(), "UTF-8")
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) null else parse(connection.inputStream.bufferedReader().use { it.readText() })
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            null
        }
    }

    fun remember(place: FoundPlace) {
        val all = (listOf(place) + mutable.value.filter { it.point != place.point }).take(MOST)
        store.edit { putString(KNOWN, json.encodeToString(ListSerializer(FoundPlace.serializer()), all)) }
        mutable.value = all
    }

    private fun read(): List<FoundPlace> = try {
        store.getString(KNOWN, null)?.let { json.decodeFromString(ListSerializer(FoundPlace.serializer()), it) }.orEmpty()
    } catch (_: SerializationException) {
        emptyList()
    }

    companion object {
        private const val KNOWN = "known"
        private const val MOST = 12
        private val json = Json { ignoreUnknownKeys = true }

        @Serializable
        private data class Result(val name: String, val latitude: Double, val longitude: Double, val country: String? = null, val admin1: String? = null)

        @Serializable
        private data class Answer(val results: List<Result> = emptyList())

        /** Null when it is something else. */
        internal fun parse(text: String): List<FoundPlace>? = try {
            json.decodeFromString<Answer>(text).results.filter { it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 }
                .map { FoundPlace(it.name, it.latitude, it.longitude, listOfNotNull(it.admin1?.takeIf { region -> region != it.name }, it.country).joinToString(" · ")) }
        } catch (_: SerializationException) {
            null
        }

        /** The place of [all] nearest to [point], not farther than 30 kilometres. */
        fun near(all: List<FoundPlace>, point: GeoPoint): Pair<FoundPlace, Int>? =
            all.map { it to Cities.kilometres(point, it.point) }.minByOrNull { it.second }?.takeIf { it.second < 30 }?.let { it.first to Math.round(it.second).toInt() }
    }
}
