// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import app.hamrah.prayer.sync.ShareCategory
import app.hamrah.prayer.sync.trips
import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.Prayer
import app.hamrah.prayer.data.Cities
import app.hamrah.prayer.data.ModuleRepository
import app.hamrah.prayer.data.Person
import app.hamrah.prayer.data.SafarRules
import app.hamrah.prayer.data.SafarRuling
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Trip
import app.hamrah.prayer.data.TripStage
import app.hamrah.prayer.data.TripStep
import app.hamrah.prayer.data.Trips
import app.hamrah.prayer.data.isInOrder
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class TripForm { NEW, PAST }

/** Setting out with one tap, the journey step by step, and every earlier one. */
@Composable
fun TravelScreen(owner: Person, settings: Settings) {
    val container = LocalContext.current.container
    val repository = container.modules
    val zone = container.schedule.zone
    val stored by remember(owner) { repository.trips(owner.id) }.collectAsStateWithLifecycle(null)
    val family by container.family.parts.collectAsStateWithLifecycle(emptyMap())
    var form by rememberSaveable { mutableStateOf<TripForm?>(null) }
    // An earlier trip that is to be made once more.
    var again by remember { mutableStateOf<Trip?>(null) }
    // Read again with every change, so that a trip started this second does not look planned.
    val now by produceState(container.clock.instant(), stored) {
        while (true) {
            value = container.clock.instant()
            delay(30_000)
        }
    }
    fun save(trip: Trip) { container.scope.launch { repository.save(trip) } }
    val trips = stored ?: return
    val open = trips.filter { it.returnedAt == null }.sortedBy { it.departedAt }
    val past = trips.filter { it.returnedAt != null }
    val here = Cities.near(settings.place)?.first?.name(LocalConfiguration.current.locales[0]) ?: stringArrayResource(R.array.trip_places)[0]

    ScreenList {
        items(open, key = { it.id }) { trip -> OpenTripCard(trip, now, ::save) }
        item(key = "start") {
            val shown = form
            if (shown != null) {
                TripFormCard(owner, shown, trips, again, here, settings.shares(ShareCategory.TRIPS), ::save) {
                    form = null
                    again = null
                }
            } else {
                StartCard(owner, open.none { it.departedAt <= now }, trips, here, settings.shares(ShareCategory.TRIPS), ::save) { form = it }
            }
        }
        items(family.trips(now), key = { it.ownerId + it.id }) { trip ->
            InfoCard(R.string.partner_trip, R.drawable.art_travel) {
                Text(Person(trip.ownerId).localName(), style = MaterialTheme.typography.titleSmall)
                Text(route(trip.origin, trip.destination), style = MaterialTheme.typography.titleMedium)
                StepsLine(trip, now)
                TripTimes(trip)
            }
        }
        if (past.isNotEmpty()) item(key = "totals") { TotalsCard(past) }
        Trips.byYear(past, zone).forEach { (year, list) ->
            item(key = "year$year") { SectionTitle(stringResource(R.string.trips_of_year, ltr("$year"), list.size)) }
            items(list, key = { it.id }) { trip ->
                PastTripCard(trip, ::save) {
                    again = trip
                    form = TripForm.NEW
                }
            }
        }
        item(key = "note") { Text(stringResource(R.string.trips_private), style = MaterialTheme.typography.bodySmall) }
    }
}

/** The places a trip usually leads to, those of earlier trips first. */
@Composable
private fun knownPlaces(trips: List<Trip>): List<String> =
    (trips.flatMap { listOf(it.destination, it.origin) } + stringArrayResource(R.array.trip_places)).distinct()

@Composable
private fun StartCard(
    owner: Person, mayStart: Boolean, trips: List<Trip>, here: String, shares: Boolean, onSave: (Trip) -> Unit, onForm: (TripForm) -> Unit,
) {
    val clock = LocalContext.current.container.clock
    PageCard(R.drawable.art_travel) {
        if (mayStart) {
            Text(stringResource(R.string.trip_quick_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.trip_quick_note, here), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                knownPlaces(trips).filter { it != here }.take(6).forEach { place ->
                    SuggestionChip({
                        val now = clock.instant()
                        onSave(
                            Trip(
                                id = ModuleRepository.newId(), ownerId = owner.id, origin = here, destination = place,
                                distanceKm = Trips.knownKilometres(trips, here, place) ?: Trips.estimate(here, place) ?: SafarRules.UNKNOWN,
                                destinationIsHometown = trips.any { it.destination == place && it.destinationIsHometown },
                                plannedStayDays = SafarRules.UNKNOWN, departedAt = now, arrivedAt = null, leftForReturnAt = null, returnedAt = null,
                                updatedAt = now, shared = shares,
                            ),
                        )
                    }, { Text(place) })
                }
            }
        } else {
            Text(stringResource(R.string.trip_one_open), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onForm(TripForm.NEW) }) { Text(stringResource(R.string.trip_plan)) }
            OutlinedButton(onClick = { onForm(TripForm.PAST) }) { Text(stringResource(R.string.trip_add_past)) }
        }
    }
}

@Composable
private fun TripFormCard(
    owner: Person, form: TripForm, trips: List<Trip>, again: Trip?, here: String, shares: Boolean, onSave: (Trip) -> Unit, onClose: () -> Unit,
) {
    val context = LocalContext.current
    val clock = context.container.clock
    val isPast = form == TripForm.PAST
    var departure by remember(form) { mutableStateOf(if (isPast) null else clock.instant()) }
    var back by remember(form) { mutableStateOf<Instant?>(null) }
    // The hometown is whatever was marked as one before.
    val home = trips.firstOrNull { it.destinationIsHometown }?.destination
    val places = knownPlaces(trips)
    var origin by remember(again) { mutableStateOf(again?.origin ?: here) }
    var destination by remember(again) { mutableStateOf(again?.destination ?: home.orEmpty()) }
    var distance by remember(again) { mutableStateOf(again?.distanceKm?.takeIf { it > 0 }?.toString().orEmpty()) }
    // Typed by hand it is never replaced.
    var typed by remember(again) { mutableStateOf(again != null) }
    var stay by remember { mutableStateOf("") }
    var hometown by remember(again) { mutableStateOf(again?.destinationIsHometown ?: (home != null)) }
    val known = Trips.knownKilometres(trips, origin, destination)
    val guess = Trips.estimate(origin, destination)
    if (!typed) distance = (known ?: guess)?.toString().orEmpty()
    InfoCard(if (isPast) R.string.trip_add_past else R.string.trip_plan, R.drawable.art_travel) {
        OutlinedTextField(origin, { origin = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.trip_from)) }, singleLine = true)
        PlaceChips(places, origin) { origin = it }
        OutlinedTextField(destination, { destination = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.trip_to)) }, singleLine = true)
        PlaceChips(places, destination) {
            destination = it
            hometown = it == home
        }
        MomentButton(R.string.trip_departure, departure) { departure = it }
        MomentButton(if (isPast) R.string.trip_returned else R.string.trip_planned_return, back) { picked ->
            back = picked
            // Counted from the departure; can still be changed below.
            departure?.let { stay = Duration.between(it, picked).toDays().coerceAtLeast(0).toString() }
        }
        NumberField(R.string.trip_distance, distance) {
            typed = true
            distance = it
        }
        if (!typed && known == null && guess != null) Text(stringResource(R.string.trip_guess), style = MaterialTheme.typography.bodySmall)
        if (!isPast) NumberField(R.string.trip_stay, stay) { stay = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(hometown, { hometown = it })
            Text(stringResource(R.string.trip_hometown))
        }
        if (!isPast) Text(stringResource(R.string.trip_open_note), style = MaterialTheme.typography.bodySmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val left = departure
            Button(
                enabled = origin.isNotBlank() && destination.isNotBlank() && left != null && (!isPast || back != null),
                onClick = {
                    val now = clock.instant()
                    val returned = back
                    if (left == null || isPast && (returned == null || returned <= left || returned > now)) {
                        context.toast(R.string.trip_order)
                        return@Button
                    }
                    onSave(
                        Trip(
                            id = ModuleRepository.newId(), ownerId = owner.id, origin = origin.trim(), destination = destination.trim(),
                            distanceKm = distance.toIntOrNull() ?: SafarRules.UNKNOWN, destinationIsHometown = hometown,
                            plannedStayDays = stay.toIntOrNull() ?: SafarRules.UNKNOWN, departedAt = left,
                            plannedReturnAt = returned?.takeIf { !isPast && it > left },
                            arrivedAt = null, leftForReturnAt = null, returnedAt = returned.takeIf { isPast }, updatedAt = now, shared = shares,
                        ),
                    )
                    onClose()
                },
            ) { Text(stringResource(R.string.save)) }
            TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
        }
    }
}

@Composable
private fun PlaceChips(places: List<String>, chosen: String, onPick: (String) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        places.take(8).forEach { place -> FilterChip(place == chosen, { onPick(place) }, { Text(place) }) }
    }

/** Where the journey stands, what to pray, and one large button for what comes next. */
@Composable
private fun OpenTripCard(trip: Trip, now: Instant, onSave: (Trip) -> Unit) {
    val context = LocalContext.current
    val container = context.container
    val clock = container.clock
    val zone = container.schedule.zone
    val open = LocalOpen.current
    val stage = SafarRules.stage(trip, now)
    var details by rememberSaveable(trip.id) { mutableStateOf(false) }
    InfoCard(if (stage == TripStage.PLANNED) R.string.trip_planned else R.string.current_trip, R.drawable.art_travel) {
        Text(route(trip.origin, trip.destination), style = MaterialTheme.typography.titleLarge)
        if (stage == TripStage.PLANNED) {
            val left = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), trip.departedAt.atZone(zone).toLocalDate()).toInt()
            Text(
                (if (left > 0) pluralStringResource(R.plurals.in_days, left, left) + " · " else "") +
                    "${context.formatDate(trip.departedAt.atZone(zone).toLocalDate())}, ${context.formatTime(trip.departedAt)}",
                color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall,
            )
        } else {
            StepsLine(trip, now)
            val since = trip.leftForReturnAt ?: trip.arrivedAt ?: trip.departedAt
            val label = if (stage == TripStage.AT_DESTINATION) R.string.trip_there_for else R.string.trip_on_way_for
            InfoRow(label, lasting(Duration.between(since, now)))
            if (stage == TripStage.AT_DESTINATION) Trips.daysToReturn(trip, now.atZone(zone).toLocalDate(), zone)?.let { days ->
                Text(
                    if (days >= 0) stringResource(R.string.trip_planned_return) + ": " + pluralStringResource(R.plurals.in_days, days, days)
                    else stringResource(R.string.trip_return_over),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
        }
        val ruling = SafarRules.ruling(trip, now)
        Text(stringResource(rulingLabel(ruling)), color = MaterialTheme.colorScheme.secondary)
        if (ruling == SafarRuling.QASR) ShortPrayers()
        val (label, next) = when {
            stage == TripStage.PLANNED -> R.string.trip_leave_now to { trip.copy(departedAt = clock.instant()) }
            stage == TripStage.AT_DESTINATION -> R.string.trip_return_now to { trip.copy(leftForReturnAt = clock.instant()) }
            trip.leftForReturnAt == null -> R.string.trip_arrived_now to { trip.copy(arrivedAt = clock.instant()) }
            else -> R.string.trip_back_now to { trip.copy(returnedAt = clock.instant()) }
        }
        GoldButton(stringResource(label), { onSave(next()) }, Modifier.fillMaxWidth())
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { open(Page.DUAS, "travel") }) { Text(stringResource(R.string.trip_duas)) }
            TextButton(onClick = { open(Page.NAMAZ, "safar") }) { Text(stringResource(R.string.trip_namaz)) }
            Trips.undo(trip)?.let { before -> TextButton(onClick = { onSave(before) }) { Text(stringResource(R.string.trip_undo)) } }
            TextButton(onClick = { details = !details }) { Text(stringResource(if (details) R.string.hide else R.string.trip_details)) }
        }
        if (details) {
            TripNumbers(trip, onSave)
            TripTimes(trip, onSave)
            ShareTrip(trip, onSave)
            TextButton(onClick = { onSave(trip.copy(deleted = true)) }) { Text(stringResource(R.string.delete_entry)) }
            Text(stringResource(R.string.safar_note), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** "3 h 20 min", or in days once it is more than two. */
@Composable
private fun lasting(time: Duration): String {
    val minutes = time.toMinutes().coerceAtLeast(0)
    val days = (minutes / (24 * 60)).toInt()
    return if (days >= 2) pluralStringResource(R.plurals.count_days, days, days) else ltr("%d:%02d h".format(minutes / 60, minutes % 60))
}

/** Left, there, on the way back, home: what is done is filled. */
@Composable
private fun StepsLine(trip: Trip, now: Instant) {
    val done = if (trip.departedAt > now) emptySet() else Trips.done(trip)
    val line = MaterialTheme.colorScheme.outlineVariant
    val gold = MaterialTheme.colorScheme.secondary
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        TripStep.entries.forEach { step ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val before = if (step == TripStep.LEFT) null else step in done
                    val after = TripStep.entries.getOrNull(step.ordinal + 1)?.let { it in done }
                    Track(before?.let { if (it) gold else line }, Modifier.weight(1f))
                    StatusDisc(step in done, 28.dp, if (step in done) gold else line)
                    Track(after?.let { if (it) gold else line }, Modifier.weight(1f))
                }
                Text(
                    stringResource(
                        when (step) {
                            TripStep.LEFT -> R.string.trip_departed
                            TripStep.ARRIVED -> R.string.trip_arrived
                            TripStep.STARTED_BACK -> R.string.trip_left_back
                            TripStep.BACK -> R.string.trip_returned
                        },
                    ),
                    style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                    color = if (step in done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Track(color: androidx.compose.ui.graphics.Color?, modifier: Modifier) =
    Box(modifier.height(3.dp).then(if (color != null) Modifier.background(color) else Modifier))

/** The farz of a day on a journey, each with its rakats. */
@Composable
private fun ShortPrayers() = Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    val context = LocalContext.current
    val today = context.container.clock.instant().atZone(context.container.schedule.zone).toLocalDate()
    Prayer.farz.forEach { prayer ->
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (prayer == Prayer.MAGHRIB) "3" else "2", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.secondary)
            Text(context.prayerLabel(prayer, today), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 1)
        }
    }
}

@Composable
private fun TotalsCard(past: List<Trip>) {
    val zone = LocalContext.current.container.schedule.zone
    val totals = Trips.totals(past, zone)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(stringResource(R.string.trips_history))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(totals.trips, R.string.trips_count, Modifier.weight(1f))
            Stat(totals.kilometres, R.string.trips_km, Modifier.weight(1f))
            Stat(totals.days, R.string.trips_days, Modifier.weight(1f))
        }
        totals.often?.let { Text(stringResource(R.string.trips_often, it), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun PastTripCard(trip: Trip, onSave: (Trip) -> Unit, onAgain: () -> Unit) {
    val context = LocalContext.current
    val zone = context.container.schedule.zone
    val back = trip.returnedAt ?: return
    var open by rememberSaveable(trip.id) { mutableStateOf(false) }
    HamrahCard(Modifier.animateContentSize(), onClick = { open = !open }, padding = 14.dp) {
        Text(route(trip.origin, trip.destination), style = MaterialTheme.typography.titleMedium)
        val dates = listOf(trip.departedAt, back).map { context.formatDate(it.atZone(zone).toLocalDate()) }.distinct().joinToString(" – ")
        Text(dates, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        val days = Trips.daysAway(trip, zone, back)
        Text(
            listOfNotNull(pluralStringResource(R.plurals.count_days, days, days), trip.distanceKm.takeIf { it > 0 }?.let { ltr("$it km") }).joinToString(" · "),
            color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall,
        )
        if (open) {
            TripTimes(trip, onSave)
            TripNumbers(trip, onSave, withStay = false)
            ShareTrip(trip, onSave)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onAgain) { Text(stringResource(R.string.trip_again)) }
                TextButton(onClick = { onSave(trip.copy(deleted = true)) }) { Text(stringResource(R.string.delete_entry)) }
            }
        }
    }
}

/** Distance and stay can be added or changed later, since the ruling follows the intention. */
@Composable
private fun TripNumbers(trip: Trip, onSave: (Trip) -> Unit, withStay: Boolean = true) {
    var distance by remember(trip.id) { mutableStateOf(trip.distanceKm.takeIf { it >= 0 }?.toString().orEmpty()) }
    var stay by remember(trip.id) { mutableStateOf(trip.plannedStayDays.takeIf { it >= 0 }?.toString().orEmpty()) }
    val changed = trip.copy(
        distanceKm = distance.toIntOrNull() ?: SafarRules.UNKNOWN, plannedStayDays = stay.toIntOrNull() ?: SafarRules.UNKNOWN,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NumberField(R.string.trip_distance, distance, Modifier.weight(1f)) { distance = it }
        if (withStay) NumberField(R.string.trip_stay, stay, Modifier.weight(1f)) { stay = it }
    }
    if (changed != trip) TextButton(onClick = { onSave(changed) }) { Text(stringResource(R.string.save)) }
}

@Composable
private fun ShareTrip(trip: Trip, onSave: (Trip) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(trip.shared, { onSave(trip.copy(shared = it)) })
        Text(stringResource(R.string.trip_share))
    }
}

@Composable
private fun TripTimes(trip: Trip, onSave: ((Trip) -> Unit)? = null) {
    val context = LocalContext.current
    val zone = context.container.schedule.zone
    fun text(at: Instant) = "${context.formatDate(at.atZone(zone).toLocalDate())}, ${context.formatTime(at)}"
    listOfNotNull<Triple<Int, Instant, (Instant) -> Trip>>(
        Triple(R.string.trip_departed, trip.departedAt) { trip.copy(departedAt = it) },
        trip.arrivedAt?.let { at -> Triple(R.string.trip_arrived, at) { trip.copy(arrivedAt = it) } },
        trip.plannedReturnAt?.takeIf { trip.leftForReturnAt == null }
            ?.let { at -> Triple(R.string.trip_planned_return, at) { trip.copy(plannedReturnAt = it) } },
        trip.leftForReturnAt?.let { at -> Triple(R.string.trip_left_back, at) { trip.copy(leftForReturnAt = it) } },
        trip.returnedAt?.let { at -> Triple(R.string.trip_returned, at) { trip.copy(returnedAt = it) } },
    ).forEach { (label, at, changed) ->
        if (onSave == null) {
            InfoRow(label, text(at))
        } else {
            MomentButton(label, at) { picked ->
                val next = changed(picked)
                if (next.isInOrder()) onSave(next) else context.toast(R.string.trip_order)
            }
        }
    }
    if (trip.arrivedAt != null) {
        val end = trip.leftForReturnAt ?: context.container.clock.instant()
        val days = ChronoUnit.DAYS.between(
            trip.arrivedAt.atZone(zone).toLocalDate(), end.atZone(zone).toLocalDate(),
        ).toInt()
        InfoRow(R.string.trip_days_there, "$days")
    }
}

private fun rulingLabel(ruling: SafarRuling) = when (ruling) {
    SafarRuling.QASR -> R.string.ruling_qasr
    SafarRuling.FULL_PLANNED -> R.string.ruling_planned
    SafarRuling.FULL_SHORT_DISTANCE -> R.string.ruling_short
    SafarRuling.FULL_HOMETOWN -> R.string.ruling_hometown
    SafarRuling.FULL_LONG_STAY -> R.string.ruling_long_stay
    SafarRuling.FULL_FINISHED -> R.string.ruling_finished
    SafarRuling.UNSURE_DISTANCE -> R.string.ruling_unsure_distance
    SafarRuling.UNSURE_NEAR_LIMIT -> R.string.ruling_near_limit
    SafarRuling.UNSURE_STAY -> R.string.ruling_unsure_stay
}
