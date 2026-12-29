// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.sky.Crescent
import app.hamrah.prayer.core.sky.Moon
import app.hamrah.prayer.core.sky.MoonPhase
import app.hamrah.prayer.core.time.GeoPoint
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.core.time.IslamicDay
import app.hamrah.prayer.core.time.Season
import app.hamrah.prayer.data.AirLevel
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.UvLevel
import app.hamrah.prayer.data.Weather
import app.hamrah.prayer.data.WeatherDay
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

private sealed interface WeatherState {
    data object Loading : WeatherState
    data class Done(val weather: Weather?) : WeatherState
}

/** A large picture with one value under it, the head of a sky page. */
@Composable
private fun SkyHead(value: String, label: String, picture: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
) {
    picture()
    Text(value, style = MaterialTheme.typography.displayMedium, textAlign = TextAlign.Center)
    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

/** The moon with the part that is lit at [now], as seen from the northern half of the earth. */
@Composable
fun MoonDisc(now: Instant, size: Dp, modifier: Modifier = Modifier) {
    val lit = Moon.illumination(now).toFloat()
    val waxing = Moon.phase(now) in setOf(
        MoonPhase.NEW, MoonPhase.WAXING_CRESCENT, MoonPhase.FIRST_QUARTER, MoonPhase.WAXING_GIBBOUS,
    )
    Canvas(modifier.size(size)) {
        val radius = this.size.minDimension / 2
        drawCircle(Color(0xFF27343A), radius)
        // The rim on the lit side, then back along the edge of the shadow, which is half an ellipse.
        val bulge = abs(1 - 2 * lit) * radius
        val light = Path().apply {
            arcTo(Rect(center, radius), -90f, 180f, forceMoveTo = true)
            arcTo(
                Rect(center.x - bulge, center.y - radius, center.x + bulge, center.y + radius),
                90f, if (lit > 0.5f) 180f else -180f, forceMoveTo = false,
            )
            close()
        }
        scale(if (waxing) 1f else -1f, 1f) {
            clipPath(light) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFFFFFDF4), Color(0xFFEDE6D2), Color(0xFFB9AE92)),
                        center = Offset(center.x - radius * 0.3f, center.y - radius * 0.35f), radius = radius * 1.7f,
                    ),
                    radius,
                )
                MARIA.forEach { (x, y, r) ->
                    val at = Offset(center.x + x * radius, center.y + y * radius)
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color(0x5C8E8468), Color(0x458E8468), Color.Transparent), center = at, radius = r * radius,
                        ),
                        r * radius, at,
                    )
                }
            }
        }
    }
}

/** The dark plains: x, y and radius as parts of the moon's radius. */
private val MARIA = listOf(
    Triple(-0.38f, -0.34f, 0.40f), Triple(0.16f, -0.36f, 0.26f), Triple(0.38f, -0.10f, 0.28f), Triple(-0.55f, 0.08f, 0.34f),
    Triple(0.60f, 0.10f, 0.17f), Triple(-0.22f, 0.36f, 0.24f), Triple(0.22f, 0.62f, 0.13f),
)

/** Tonight, or the evening of any day of any year. */
@Composable
fun MoonScreen(state: TrackerState, place: GeoPoint, hijriOffset: Int) {
    val context = LocalContext.current
    val schedule = context.container.schedule
    val date = state.now.atZone(schedule.zone).toLocalDate()
    var chosenText by rememberSaveable { mutableStateOf(date.toString()) }
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(date).toString()) }
    var choosing by remember { mutableStateOf(false) }
    val chosen = LocalDate.parse(chosenText)
    val month = YearMonth.parse(monthText)
    fun evening(day: LocalDate) = day.atTime(21, 0).atZone(schedule.zone).toInstant()
    val at = if (chosen == date) state.now else evening(chosen)
    val night = remember(chosen, place) { schedule.times(chosen, place) }
    val visible = remember(night) { Moon.visibleWindow(night.maghrib, night.nextFajr, place) }
    val nextFull = remember(chosen) { Moon.nextFull(chosen.atStartOfDay(schedule.zone).toInstant()) }
    val nextNew = remember(chosen) { Moon.nextNew(chosen.atStartOfDay(schedule.zone).toInstant()) }
    PageColumn {
        SkyHead(
            stringResource(phaseLabel(Moon.phase(at))),
            context.formatDate(chosen) + " · " + stringResource(R.string.moon_lit) + " " +
                ltr("${(Moon.illumination(at) * 100).roundToInt()}%"),
        ) { MoonDisc(at, 150.dp, Modifier.padding(vertical = 20.dp)) }
        HamrahCard {
            val hijri = HijriCalendar.of(chosen, hijriOffset)
            Text(
                stringResource(
                    R.string.hijri_date, hijri.day, stringArrayResource(R.array.hijri_months)[hijri.month - 1], hijri.year,
                ),
                color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleMedium,
            )
            val (rise, set) = remember(chosen, place) {
                Moon.riseAndSet(chosen.atStartOfDay(schedule.zone).toInstant(), chosen.plusDays(1).atStartOfDay(schedule.zone).toInstant(), place)
            }
            InfoRow(R.string.moonrise, rise?.let(context::formatTime) ?: stringResource(R.string.moon_not_today))
            InfoRow(R.string.moonset, set?.let(context::formatTime) ?: stringResource(R.string.moon_not_today))
            InfoRow(R.string.next_full_moon, context.formatDate(nextFull.atZone(schedule.zone).toLocalDate()))
            InfoRow(R.string.next_new_moon, context.formatDate(nextNew.atZone(schedule.zone).toLocalDate()))
            Text(
                if (visible == null) {
                    stringResource(R.string.moon_not_visible)
                } else {
                    stringResource(
                        R.string.moon_visible, context.formatTime(visible.start), context.formatTime(visible.end),
                    )
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            remember(night) { Moon.crescent(night.maghrib, place) }?.let { chance ->
                InfoRow(
                    R.string.crescent,
                    stringResource(
                        when (chance) {
                            Crescent.LIKELY -> R.string.crescent_likely
                            Crescent.HARD -> R.string.crescent_hard
                            Crescent.UNLIKELY -> R.string.crescent_unlikely
                        },
                    ),
                )
                Text(stringResource(R.string.crescent_note), style = MaterialTheme.typography.bodySmall)
            }
        }
        MonthCard(month, null, { monthText = it.toString() }, { choosing = true }) { day ->
            val shape = RoundedCornerShape(14.dp)
            val colors = MaterialTheme.colorScheme
            Column(
                Modifier.fillMaxWidth().clip(shape)
                    .background(if (day == chosen) colors.primaryContainer else Color.Transparent)
                    .then(if (day == date) Modifier.border(1.5.dp, colors.secondary, shape) else Modifier)
                    .clickable { chosenText = day.toString() }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                MoonDisc(evening(day), 26.dp)
                Text("${day.dayOfMonth}", style = MaterialTheme.typography.labelMedium)
            }
        }
        if (chosen != date) {
            TextButton(onClick = {
                chosenText = date.toString()
                monthText = YearMonth.from(date).toString()
            }) { Text(stringResource(R.string.back_to_today)) }
        }
    }
    if (choosing) {
        DateDialog(chosen, {
            chosenText = it.toString()
            monthText = YearMonth.from(it).toString()
        }) { choosing = false }
    }
}
@Composable
fun WeatherScreen(settings: Settings, today: LocalDate) {
    val place = settings.place
    val container = LocalContext.current.container
    val weather by produceState<WeatherState>(WeatherState.Loading, place) {
        value = WeatherState.Done(container.weather.load(place))
    }
    PageColumn {
        Text(placeName(place), Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        FollowPlace(settings, onlyWhenOff = true)
        when (val current = weather) {
            WeatherState.Loading -> Text(stringResource(R.string.loading))
            is WeatherState.Done -> WeatherDetails(current.weather, today)
        }
    }
}

@Composable
private fun WeatherDetails(weather: Weather?, today: LocalDate) {
    if (weather == null) {
        InfoCard(R.string.weather, R.drawable.art_weather) { Text(stringResource(R.string.weather_unavailable)) }
        return
    }
    val current = weather.forecast.current
    val now = weather.day(today)
    SkyHead(ltr("${current.temperature.roundToInt()}°C"), stringResource(weatherLabel(current.code))) {
        Art(R.drawable.art_weather, 190.dp)
    }
    HamrahCard {
        InfoRow(R.string.feels_like, ltr("${current.feelsLike.roundToInt()}°C"))
        now?.let { InfoRow(R.string.high_low, highLow(it)) }
        InfoRow(R.string.humidity, "${current.humidity}%")
        InfoRow(R.string.wind, ltr("${current.windKmh.roundToInt()} km/h"))
        now?.rainChance?.let { InfoRow(R.string.rain_chance, "$it%") }
    }
    HamrahCard {
        current.uvIndex?.let { InfoRow(stringResource(R.string.uv_now), "${it.roundToInt()} · " + stringResource(uvLabel(UvLevel.of(it)))) }
        now?.uvIndex?.let { InfoRow(stringResource(R.string.uv_today), "${it.roundToInt()} · " + stringResource(uvLabel(UvLevel.of(it)))) }
        val air = weather.air
        air?.fine?.let { InfoRow(R.string.air_fine, ltr("${it.roundToInt()} µg/m³")) }
        air?.coarse?.let { InfoRow(R.string.air_coarse, ltr("${it.roundToInt()} µg/m³")) }
        air?.level?.let { level ->
            InfoRow(stringResource(R.string.air_index), "${air.index} · " + stringResource(airLabel(level)))
            if (level > AirLevel.MODERATE) Text(stringResource(R.string.air_advice), color = MaterialTheme.colorScheme.error)
        }
    }
    HamrahCard {
        val context = LocalContext.current
        weather.days.forEach { day ->
            val date = day.date ?: return@forEach
            val color = when {
                date == today -> MaterialTheme.colorScheme.secondary
                date < today -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.onSurface
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (date == today) stringResource(R.string.today) else context.formatDate(date),
                        style = MaterialTheme.typography.titleSmall, color = color,
                    )
                    day.code?.let {
                        Text(
                            stringResource(weatherLabel(it)), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (date >= today) {
                    day.rainChance?.let {
                        Art(R.drawable.art_drop, 20.dp)
                        Text(ltr("$it%"), Modifier.padding(end = 14.dp), style = MaterialTheme.typography.labelMedium)
                    }
                }
                Text(highLow(day), style = MaterialTheme.typography.titleSmall, color = color)
            }
        }
    }
    val context = LocalContext.current
    val container = context.container
    val fetched = context.formatDate(weather.fetchedAt.atZone(container.schedule.zone).toLocalDate()) + ", " + context.formatTime(weather.fetchedAt)
    Text(stringResource(R.string.updated_at, fetched), style = MaterialTheme.typography.bodySmall)
    // Hours later the page would otherwise look as if it were of now.
    if (Duration.between(weather.fetchedAt, container.clock.instant()) > Duration.ofHours(3)) {
        Text(stringResource(R.string.weather_kept), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
    }
}

@StringRes
internal fun airLabel(level: AirLevel) = when (level) {
    AirLevel.GOOD -> R.string.air_good
    AirLevel.MODERATE -> R.string.air_moderate
    AirLevel.SENSITIVE -> R.string.air_sensitive
    AirLevel.UNHEALTHY -> R.string.air_unhealthy
    AirLevel.VERY_UNHEALTHY -> R.string.air_very_unhealthy
    AirLevel.HAZARDOUS -> R.string.air_hazardous
}

@StringRes
internal fun uvLabel(level: UvLevel) = when (level) {
    UvLevel.LOW -> R.string.uv_low
    UvLevel.MODERATE -> R.string.uv_moderate
    UvLevel.HIGH -> R.string.uv_high
    UvLevel.VERY_HIGH -> R.string.uv_very_high
    UvLevel.EXTREME -> R.string.uv_extreme
}

private fun highLow(day: WeatherDay) = ltr("${day.high.roundToInt()}° / ${day.low.roundToInt()}°")

internal fun seasonLabel(season: Season) = when (season) {
    Season.SPRING -> R.string.season_spring
    Season.SUMMER -> R.string.season_summer
    Season.MONSOON -> R.string.season_monsoon
    Season.AUTUMN -> R.string.season_autumn
    Season.WINTER -> R.string.season_winter
}

private fun phaseLabel(phase: MoonPhase) = when (phase) {
    MoonPhase.NEW -> R.string.moon_new
    MoonPhase.WAXING_CRESCENT -> R.string.moon_waxing_crescent
    MoonPhase.FIRST_QUARTER -> R.string.moon_first_quarter
    MoonPhase.WAXING_GIBBOUS -> R.string.moon_waxing_gibbous
    MoonPhase.FULL -> R.string.moon_full
    MoonPhase.WANING_GIBBOUS -> R.string.moon_waning_gibbous
    MoonPhase.LAST_QUARTER -> R.string.moon_last_quarter
    MoonPhase.WANING_CRESCENT -> R.string.moon_waning_crescent
}

internal fun specialDayLabel(day: IslamicDay) = when (day) {
    IslamicDay.NEW_YEAR -> R.string.day_new_year
    IslamicDay.ASHURA -> R.string.day_ashura
    IslamicDay.URS_ALA_HAZRAT -> R.string.day_urs_ala_hazrat
    IslamicDay.EID_MILAD_UN_NABI -> R.string.day_eid_milad
    IslamicDay.GYARVI_SHARIF -> R.string.day_gyarvi
    IslamicDay.SHAB_E_MERAJ -> R.string.day_meraj
    IslamicDay.SHAB_E_BARAT -> R.string.day_barat
    IslamicDay.RAMADAN_BEGINS -> R.string.day_ramadan
    IslamicDay.BATTLE_OF_BADR -> R.string.day_badr
    IslamicDay.MARTYRDOM_OF_ALI -> R.string.day_ali
    IslamicDay.HIJRAH -> R.string.day_hijrah
    IslamicDay.MUTAH -> R.string.day_mutah
    IslamicDay.CONSTANTINOPLE -> R.string.day_constantinople
    IslamicDay.QIBLA_CHANGED -> R.string.day_qibla
    IslamicDay.JERUSALEM -> R.string.day_jerusalem
    IslamicDay.WISAL_AISHA -> R.string.day_aisha
    IslamicDay.LAYLAT_UL_QADR -> R.string.day_qadr
    IslamicDay.PAKISTAN -> R.string.day_pakistan
    IslamicDay.BATTLE_OF_UHUD -> R.string.day_uhud
    IslamicDay.BIRTH_OF_BUKHARI -> R.string.day_birth_bukhari
    IslamicDay.HUDAYBIYAH -> R.string.day_hudaybiyah
    IslamicDay.TASHREEQ -> R.string.day_tashreeq
    IslamicDay.EID_UL_FITR -> R.string.day_eid_fitr
    IslamicDay.DAY_OF_ARAFAH -> R.string.day_arafah
    IslamicDay.EID_UL_ADHA -> R.string.day_eid_adha
    IslamicDay.MARTYRDOM_OF_UTHMAN -> R.string.day_uthman
    IslamicDay.URS_DATA_SAHIB -> R.string.day_data_sahib
    IslamicDay.WISAL_ABU_BAKR -> R.string.day_abu_bakr
    IslamicDay.URS_GHARIB_NAWAZ -> R.string.day_gharib_nawaz
    IslamicDay.BIRTH_OF_ALI -> R.string.day_birth_ali
    IslamicDay.IMAM_ABU_HANIFA -> R.string.day_abu_hanifa
    IslamicDay.BIRTH_OF_HUSAIN -> R.string.day_birth_husain
    IslamicDay.WISAL_FATIMA -> R.string.day_fatima
    IslamicDay.WISAL_KHADIJA -> R.string.day_khadija
    IslamicDay.BIRTH_OF_HASAN -> R.string.day_birth_hasan
    IslamicDay.CONQUEST_OF_MAKKAH -> R.string.day_makkah
    IslamicDay.SHAWWAL_FASTS -> R.string.day_shawwal
    IslamicDay.TEN_DAYS_BEGIN -> R.string.day_ten_days
    IslamicDay.HAJJ_BEGINS -> R.string.day_hajj
    IslamicDay.KHAYBAR -> R.string.day_khaybar
    IslamicDay.URS_BABA_FARID -> R.string.day_baba_farid
    IslamicDay.FALL_OF_BAGHDAD -> R.string.day_baghdad
    IslamicDay.URS_MUJADDID -> R.string.day_mujaddid
    IslamicDay.URS_MEHR_ALI -> R.string.day_mehr_ali
    IslamicDay.WISAL_HASAN -> R.string.day_wisal_hasan
    IslamicDay.HABSHA -> R.string.day_habsha
    IslamicDay.TABUK -> R.string.day_tabuk
    IslamicDay.JAFAR_SADIQ -> R.string.day_jafar_sadiq
    IslamicDay.FIRST_REVELATION -> R.string.day_first_revelation
    IslamicDay.KHANDAQ -> R.string.day_khandaq
    IslamicDay.HUNAYN -> R.string.day_hunayn
    IslamicDay.FAREWELL_SERMON -> R.string.day_farewell_sermon
    IslamicDay.MARTYRDOM_OF_UMAR -> R.string.day_umar
}

/** WMO weather interpretation codes as used by Open-Meteo. */
internal fun weatherLabel(code: Int) = when (code) {
    0 -> R.string.weather_clear
    1, 2 -> R.string.weather_partly_cloudy
    3 -> R.string.weather_overcast
    45, 48 -> R.string.weather_fog
    in 51..57 -> R.string.weather_drizzle
    in 61..67, in 80..82 -> R.string.weather_rain
    in 71..77, 85, 86 -> R.string.weather_snow
    in 95..99 -> R.string.weather_thunderstorm
    else -> R.string.weather_unknown
}
