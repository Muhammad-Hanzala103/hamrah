// SPDX-License-Identifier: LicenseRef-Hamrah
// Copyright (C) 2026 Muhammad Hanzala and the contributors of Hamrah

package app.hamrah.prayer.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.hamrah.prayer.R
import app.hamrah.prayer.container
import app.hamrah.prayer.core.time.HijriCalendar
import app.hamrah.prayer.data.Fitrana
import app.hamrah.prayer.data.Livestock
import app.hamrah.prayer.data.Settings
import app.hamrah.prayer.data.Ushr
import app.hamrah.prayer.data.Watering
import app.hamrah.prayer.data.Zakat
import app.hamrah.prayer.data.ZakatInput
import java.text.NumberFormat
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.launch

private enum class Sum(@StringRes val label: Int) { ZAKAT(R.string.calc_zakat), USHR(R.string.calc_ushr), FITRANA(R.string.calc_fitrana) }

/** What was typed, by the text of its label. Nothing of it is stored. */
private class Amounts(private val texts: SnapshotStateMap<Int, String>) {
    fun text(@StringRes label: Int) = texts[label].orEmpty()
    fun set(@StringRes label: Int, text: String) { texts[label] = text }
    fun number(@StringRes label: Int) = text(label).toDoubleOrNull() ?: 0.0
    fun clear() = texts.clear()

    companion object {
        val SAVER = listSaver<Amounts, Any>(
            save = { amounts -> amounts.texts.flatMap { listOf(it.key, it.value) } },
            restore = { all -> Amounts(mutableStateMapOf<Int, String>().apply { all.chunked(2).forEach { (key, value) -> put(key as Int, value as String) } }) },
        )
    }
}

@Composable
private fun Amounts.Field(@StringRes label: Int, modifier: Modifier = Modifier) = OutlinedTextField(
    text(label), { typed -> set(label, typed.filter { it.isDigit() || it == '.' }.take(13)) }, modifier.fillMaxWidth(),
    label = { Text(stringResource(label), maxLines = 1) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
)

@Composable
private fun rememberAmounts() = rememberSaveable(saver = Amounts.SAVER) { Amounts(mutableStateMapOf()) }

/** Zakat, the share of a harvest, and what is given at Eid or for fasts. */
@Composable
fun Calculators(today: LocalDate, settings: Settings) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    var shown by rememberSaveable { mutableStateOf(Sum.ZAKAT) }
    Segments(Sum.entries, shown, { stringResource(it.label) }) { shown = it }
    when (shown) {
        Sum.ZAKAT -> {
            ZakatCard()
            ZakatDayCard(today, settings)
            LivestockCard()
        }
        Sum.USHR -> UshrCard()
        Sum.FITRANA -> FitranaCard()
    }
}

@Composable
private fun ZakatCard() {
    val amounts = rememberAmounts()
    var inGrams by rememberSaveable { mutableStateOf(false) }
    var karat by rememberSaveable { mutableStateOf(24) }
    fun tola(label: Int) = amounts.number(label) / if (inGrams) Zakat.GRAMS_IN_TOLA else 1.0
    val result = Zakat.of(
        ZakatInput(
            goldTola = tola(R.string.zakat_gold_weight), goldPrice = amounts.number(R.string.zakat_gold_price) * karat / 24,
            silverTola = tola(R.string.zakat_silver_weight), silverPrice = amounts.number(R.string.zakat_silver_price),
            money = amounts.number(R.string.zakat_cash), lent = amounts.number(R.string.zakat_lent), goods = amounts.number(R.string.zakat_goods),
            property = amounts.number(R.string.zakat_property), shares = amounts.number(R.string.zakat_shares),
            debts = amounts.number(R.string.zakat_debts), unpaid = amounts.number(R.string.zakat_unpaid), given = amounts.number(R.string.zakat_given),
        ),
    )
    InfoCard(R.string.zakat_calculator, R.drawable.art_coins) {
        Part(R.string.zakat_part_metal)
        Segments(listOf(false, true), inGrams, { stringResource(if (it) R.string.unit_gram else R.string.unit_tola) }) { inGrams = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            amounts.Field(R.string.zakat_gold_weight, Modifier.weight(1f))
            amounts.Field(R.string.zakat_gold_price, Modifier.weight(1f))
        }
        Text(stringResource(R.string.zakat_karat), style = MaterialTheme.typography.bodySmall)
        Segments(Zakat.KARATS, karat, { ltr("${it}K") }) { karat = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            amounts.Field(R.string.zakat_silver_weight, Modifier.weight(1f))
            amounts.Field(R.string.zakat_silver_price, Modifier.weight(1f))
        }
        Part(R.string.zakat_part_money)
        listOf(R.string.zakat_cash, R.string.zakat_lent, R.string.zakat_goods, R.string.zakat_property, R.string.zakat_shares).forEach { amounts.Field(it) }
        Part(R.string.zakat_part_owed)
        listOf(R.string.zakat_debts, R.string.zakat_unpaid, R.string.zakat_given).forEach { amounts.Field(it) }

        val nisab = result.nisab
        Part(R.string.zakat_part_result)
        if (nisab == null) {
            Text(stringResource(R.string.zakat_needs_price), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            if (result.gold > 0) InfoRow(R.string.zakat_row_gold, rupees(result.gold))
            if (result.silver > 0) InfoRow(R.string.zakat_row_silver, rupees(result.silver))
            if (result.besides > 0) InfoRow(R.string.zakat_row_money, rupees(result.besides))
            if (result.owed > 0) InfoRow(R.string.zakat_row_owed, "− " + rupees(result.owed))
            InfoRow(R.string.zakat_wealth, rupees(result.wealth))
            InfoRow(R.string.zakat_nisab, rupees(nisab))
            InfoRow(R.string.zakat_due, rupees(result.due))
            if (result.due == 0.0) {
                Text(stringResource(R.string.zakat_below), color = MaterialTheme.colorScheme.secondary)
            } else {
                if (result.left != result.due) InfoRow(R.string.zakat_left, rupees(result.left))
                InfoRow(R.string.zakat_monthly, rupees(result.left / 12))
            }
        }
        TextButton(onClick = amounts::clear) { Text(stringResource(R.string.calc_clear)) }
        Text(stringResource(R.string.zakat_note), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Part(@StringRes title: Int) = Text(stringResource(title), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall)

/** The year of Zakat is a lunar one, so its day moves through the common calendar. */
@Composable
private fun ZakatDayCard(today: LocalDate, settings: Settings) {
    val context = LocalContext.current
    val container = context.container
    val first = settings.zakatDay
    fun save(date: LocalDate?) { container.scope.launch { container.settings.setZakatDay(date) } }
    InfoCard(R.string.zakat_day, R.drawable.art_calendar) {
        Text(stringResource(R.string.zakat_day_note), style = MaterialTheme.typography.bodySmall)
        DateButton(R.string.zakat_day_first, first) { if (it <= today) save(it) else context.toast(R.string.error_in_future) }
        if (first != null) {
            val next = HijriCalendar.anniversary(first, today, settings.hijriOffsetDays)
            val left = ChronoUnit.DAYS.between(today, next).toInt()
            InfoRow(R.string.zakat_day_next, context.formatDate(next))
            Text(hijriText(HijriCalendar.of(next, settings.hijriOffsetDays)), style = MaterialTheme.typography.bodySmall)
            Text(
                if (left == 0) stringResource(R.string.today) else pluralStringResource(R.plurals.in_days, left, left),
                color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.titleSmall,
            )
            TextButton(onClick = { save(null) }) { Text(stringResource(R.string.delete_entry)) }
        }
    }
}

@Composable
private fun LivestockCard() {
    var goats by rememberSaveable { mutableStateOf("") }
    var cows by rememberSaveable { mutableStateOf("") }
    var camels by rememberSaveable { mutableStateOf("") }
    InfoCard(R.string.stock_title, R.drawable.art_shield) {
        Text(stringResource(R.string.stock_note), style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(R.string.stock_goats, goats, Modifier.weight(1f)) { goats = it }
            NumberField(R.string.stock_cows, cows, Modifier.weight(1f)) { cows = it }
        }
        NumberField(R.string.stock_camels, camels, Modifier.fillMaxWidth()) { camels = it }
        goats.toIntOrNull()?.let { count ->
            val due = Livestock.goats(count)
            InfoRow(R.string.stock_goats, if (due == 0) stringResource(R.string.stock_none) else stringResource(R.string.stock_goats_due, due))
        }
        cows.toIntOrNull()?.let { count ->
            val (one, two) = Livestock.cows(count)
            InfoRow(
                R.string.stock_cows,
                listOfNotNull(
                    one.takeIf { it > 0 }?.let { stringResource(R.string.stock_calf_one, it) }, two.takeIf { it > 0 }?.let { stringResource(R.string.stock_calf_two, it) },
                ).ifEmpty { listOf(stringResource(R.string.stock_none)) }.joinToString(" + "),
            )
        }
        camels.toIntOrNull()?.let { count ->
            val due = Livestock.camels(count)
            val parts = due.byYears.map { (years, number) -> stringResource(R.string.stock_camel_years, years, number) } +
                listOfNotNull(due.goats.takeIf { it > 0 }?.let { stringResource(R.string.stock_camel_goats, it) })
            InfoRow(R.string.stock_camels, parts.ifEmpty { listOf(stringResource(R.string.stock_none)) }.joinToString(" + "))
        }
    }
}

private enum class Weight(@StringRes val label: Int, val kilos: Double) { KG(R.string.unit_kg, 1.0), MAUND(R.string.unit_maund, 40.0) }

@Composable
private fun UshrCard() {
    val amounts = rememberAmounts()
    var unit by rememberSaveable { mutableStateOf(Weight.MAUND) }
    var watering by rememberSaveable { mutableStateOf(Watering.NATURE) }
    val share = amounts.text(R.string.ushr_share).toDoubleOrNull() ?: 100.0
    val harvest = amounts.number(R.string.ushr_harvest)
    val result = Ushr.of(harvest, amounts.number(R.string.ushr_price), watering, share)
    InfoCard(R.string.ushr_title, R.drawable.art_flower) {
        Text(stringResource(R.string.ushr_hint), style = MaterialTheme.typography.bodySmall)
        Segments(Weight.entries, unit, { stringResource(it.label) }) { unit = it }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            amounts.Field(R.string.ushr_harvest, Modifier.weight(1f))
            amounts.Field(R.string.ushr_price, Modifier.weight(1f))
        }
        Text(stringResource(R.string.ushr_water), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Watering.entries.forEach { way ->
                FilterChip(way == watering, { watering = way }, {
                    Text(
                        stringResource(
                            when (way) {
                                Watering.NATURE -> R.string.ushr_nature
                                Watering.EFFORT -> R.string.ushr_effort
                                Watering.MOSTLY_NATURE -> R.string.ushr_mostly_nature
                                Watering.BOTH -> R.string.ushr_both
                            },
                        ),
                    )
                })
            }
        }
        amounts.Field(R.string.ushr_share)
        if (harvest > 0) {
            Part(R.string.zakat_part_result)
            InfoRow(R.string.ushr_rate, ltr("${result.percent}%"))
            InfoRow(R.string.ushr_amount, amount(result.amount) + " " + stringResource(unit.label))
            if (unit == Weight.MAUND) InfoRow(R.string.ushr_amount_kg, amount(result.amount * unit.kilos) + " " + stringResource(R.string.unit_kg))
            if (result.value > 0) InfoRow(R.string.ushr_value, rupees(result.value))
        }
        TextButton(onClick = amounts::clear) { Text(stringResource(R.string.calc_clear)) }
        Text(stringResource(R.string.ushr_note), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun FitranaCard() {
    val amounts = rememberAmounts()
    val price = amounts.number(R.string.fitrana_price)
    val people = amounts.number(R.string.fitrana_people).toInt()
    val fasts = amounts.number(R.string.fitrana_fasts).toInt()
    InfoCard(R.string.fitrana_title, R.drawable.art_dates) {
        amounts.Field(R.string.fitrana_price)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            amounts.Field(R.string.fitrana_people, Modifier.weight(1f))
            amounts.Field(R.string.fitrana_fasts, Modifier.weight(1f))
        }
        if (price > 0) {
            Part(R.string.zakat_part_result)
            InfoRow(R.string.fitrana_one, rupees(Fitrana.of(1, price)))
            if (people > 0) InfoRow(R.string.fitrana_all, rupees(Fitrana.of(people, price)))
            if (fasts > 0) InfoRow(R.string.fidya_all, rupees(Fitrana.of(fasts, price)))
        }
        Text(stringResource(R.string.fitrana_note), style = MaterialTheme.typography.bodySmall)
    }
}

private fun amount(value: Double) = ltr(NumberFormat.getNumberInstance(Locale.ENGLISH).apply { maximumFractionDigits = 2 }.format(value))

private fun rupees(amount: Double) = ltr("Rs " + NumberFormat.getIntegerInstance(Locale.ENGLISH).format(amount))
