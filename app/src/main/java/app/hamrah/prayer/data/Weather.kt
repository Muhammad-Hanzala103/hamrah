// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.data

import android.content.Context
import app.hamrah.prayer.core.time.GeoPoint
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

@Serializable
data class ForecastResponse(val current: Current, val daily: Daily) {
    @Serializable
    data class Current(
        @SerialName("temperature_2m") val temperature: Double,
        @SerialName("apparent_temperature") val feelsLike: Double,
        @SerialName("relative_humidity_2m") val humidity: Int,
        @SerialName("weather_code") val code: Int,
        @SerialName("wind_speed_10m") val windKmh: Double,
        @SerialName("uv_index") val uvIndex: Double? = null,
    )

    @Serializable
    data class Daily(
        @SerialName("time") val dates: List<String> = emptyList(),
        @SerialName("weather_code") val codes: List<Int?> = emptyList(),
        @SerialName("temperature_2m_max") val high: List<Double>,
        @SerialName("temperature_2m_min") val low: List<Double>,
        @SerialName("precipitation_probability_max") val rainChance: List<Int?>,
        @SerialName("uv_index_max") val uvIndex: List<Double?>,
    )
}

/** Fine dust in micrograms per cubic metre, and the American index of the last hours. */
@Serializable
data class Air(
    @SerialName("pm2_5") val fine: Double? = null,
    @SerialName("pm10") val coarse: Double? = null,
    @SerialName("us_aqi") val index: Int? = null,
) {
    val level: AirLevel? get() = index?.let(AirLevel::of)
}

/** Levels of the American environment agency. */
enum class AirLevel(val most: Int) {
    GOOD(50), MODERATE(100), SENSITIVE(150), UNHEALTHY(200), VERY_UNHEALTHY(300), HAZARDOUS(Int.MAX_VALUE),
    ;

    companion object {
        fun of(index: Int) = entries.first { index <= it.most }
    }
}

/** Levels of the World Health Organization for the strength of the sun. */
enum class UvLevel { LOW, MODERATE, HIGH, VERY_HIGH, EXTREME ;

    companion object {
        fun of(index: Double) = when (index.roundToInt()) {
            in 0..2 -> LOW
            in 3..5 -> MODERATE
            in 6..7 -> HIGH
            in 8..10 -> VERY_HIGH
            else -> EXTREME
        }
    }
}

@Serializable
private data class AirResponse(val current: Air)

@Serializable
private data class CachedForecast(val place: String, val fetchedAtMillis: Long, val forecast: ForecastResponse, val air: Air? = null)

/** [high] and the rest of one day; [date] is null only in a forecast stored by an older version. */
data class WeatherDay(val date: LocalDate?, val high: Double, val low: Double, val rainChance: Int?, val uvIndex: Double?, val code: Int?)

data class Weather(val forecast: ForecastResponse, val fetchedAt: Instant, val air: Air? = null) {
    val days: List<WeatherDay> = forecast.daily.let { daily ->
        daily.high.indices.map { index ->
            WeatherDay(
                daily.dates.getOrNull(index)?.let(LocalDate::parse), daily.high[index], daily.low[index],
                daily.rainChance.getOrNull(index), daily.uvIndex.getOrNull(index), daily.codes.getOrNull(index),
            )
        }
    }

    fun day(date: LocalDate): WeatherDay? = days.firstOrNull { it.date == date }
}

/**
 * Forecast from Open-Meteo, which needs no account or key. Only a position rounded to about a
 * kilometre is sent. Without a connection the last forecast is returned with its age.
 */
class WeatherRepository(context: Context, private val clock: Clock) {
    private val cache = File(context.cacheDir, "weather4.json")
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun load(place: GeoPoint): Weather? = withContext(Dispatchers.IO) {
        val key = String.format(Locale.ROOT, "%.2f,%.2f", place.latitude, place.longitude)
        val cached = readCache()?.takeIf { it.place == key }
        val now = clock.instant()
        val fresh = cached != null &&
            Duration.between(Instant.ofEpochMilli(cached.fetchedAtMillis), now) < Duration.ofMinutes(30)
        val result = if (fresh) cached else fetch(key, now) ?: cached
        result?.let { Weather(it.forecast, Instant.ofEpochMilli(it.fetchedAtMillis), it.air) }
    }

    private fun readCache(): CachedForecast? = try {
        if (cache.exists()) json.decodeFromString<CachedForecast>(cache.readText()) else null
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }

    private fun fetch(key: String, now: Instant): CachedForecast? {
        val (latitude, longitude) = key.split(",")
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,uv_index" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,uv_index_max,weather_code" +
                "&timezone=auto&past_days=3&forecast_days=3",
        )
        val air = answer(
            URL("https://air-quality-api.open-meteo.com/v1/air-quality?latitude=$latitude&longitude=$longitude&current=pm2_5,pm10,us_aqi&timezone=auto"),
        ) { json.decodeFromString<AirResponse>(it).current }
        return answer(url) { body ->
            CachedForecast(key, now.toEpochMilli(), json.decodeFromString(body), air)
                .also { cache.writeText(json.encodeToString(CachedForecast.serializer(), it)) }
        }
    }

    private fun <T> answer(url: URL, read: (String) -> T): T? = try {
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) null
            else read(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    } catch (_: IOException) {
        null
    } catch (_: SerializationException) {
        null
    }
}
