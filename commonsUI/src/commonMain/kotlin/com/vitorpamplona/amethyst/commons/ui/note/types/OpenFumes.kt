/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.amethyst.commons.ui.note.types

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dlist_open_in_osm
import com.vitorpamplona.amethyst.commons.resources.invoice_expired
import com.vitorpamplona.amethyst.commons.resources.invoice_expires_on
import com.vitorpamplona.amethyst.commons.resources.kc_agent_ext_free
import com.vitorpamplona.amethyst.commons.resources.openfumes_any_fuel
import com.vitorpamplona.amethyst.commons.resources.openfumes_cash
import com.vitorpamplona.amethyst.commons.resources.openfumes_charging_report
import com.vitorpamplona.amethyst.commons.resources.openfumes_claim
import com.vitorpamplona.amethyst.commons.resources.openfumes_confirmed
import com.vitorpamplona.amethyst.commons.resources.openfumes_fast
import com.vitorpamplona.amethyst.commons.resources.openfumes_fuel_diesel
import com.vitorpamplona.amethyst.commons.resources.openfumes_fuel_midgrade
import com.vitorpamplona.amethyst.commons.resources.openfumes_fuel_premium
import com.vitorpamplona.amethyst.commons.resources.openfumes_fuel_regular
import com.vitorpamplona.amethyst.commons.resources.openfumes_move_from
import com.vitorpamplona.amethyst.commons.resources.openfumes_move_to
import com.vitorpamplona.amethyst.commons.resources.openfumes_overdue
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_gallon
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_hour
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_kwh
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_minute
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_session
import com.vitorpamplona.amethyst.commons.resources.openfumes_pledge
import com.vitorpamplona.amethyst.commons.resources.openfumes_points
import com.vitorpamplona.amethyst.commons.resources.openfumes_price_report
import com.vitorpamplona.amethyst.commons.resources.openfumes_pump_warning
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_confirmation
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_confirmed_bonus
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_name_confirmation
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_price_change
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_station_name
import com.vitorpamplona.amethyst.commons.resources.openfumes_seen
import com.vitorpamplona.amethyst.commons.resources.openfumes_slow
import com.vitorpamplona.amethyst.commons.resources.openfumes_station_name
import com.vitorpamplona.amethyst.commons.resources.openfumes_station_prices
import com.vitorpamplona.amethyst.commons.ui.components.LoadNote
import com.vitorpamplona.amethyst.commons.ui.components.LocalMediaCapture
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocationPreviewMap
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.note.timeAheadNoDot
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.StatusAmber
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip01Core.tags.geohash.toGeoHash
import com.vitorpamplona.quartz.openfumes.ChargerSpeed
import com.vitorpamplona.quartz.openfumes.FuelGrade
import com.vitorpamplona.quartz.openfumes.OsmStationId
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.PriceFreshness
import com.vitorpamplona.quartz.openfumes.chargeReport.ChargingPriceReportEvent
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeBasis
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeCostTag
import com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent
import com.vitorpamplona.quartz.openfumes.move.FuelKeyMoveEvent
import com.vitorpamplona.quartz.openfumes.pledge.FuelPledgeEvent
import com.vitorpamplona.quartz.openfumes.points.FuelPointsAwardEvent
import com.vitorpamplona.quartz.openfumes.points.tags.AwardReason
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.priceReport.tags.ReportedPriceTag
import com.vitorpamplona.quartz.openfumes.stationName.FuelStationNameEvent
import com.vitorpamplona.quartz.openfumes.stationPrice.FuelStationPriceEvent
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.StationPriceTag

/*
 * OpenFumes (openfumes.org): crowd-sourced gas and EV-charging prices. A reporter posts what a
 * station's sign or pump shows (1573, 1579), the scorer keeps one current price list per station
 * (31573) and awards points (1574), anyone can put sats on the next report at a station (1575),
 * and the scorer names who earned them (1576). Prices are US dollars in thousandths ("$2.899").
 *
 * A card leads with what a reader scans for: the place as a map, then the price. Everything a
 * reader cannot act on stays out: the reporter's word on where a price came from (a receipt, a
 * photo, a sign: the spec gives it no weight), a "seen" time that only repeats the note's own,
 * labels that restate the title. People are chips with their picture and name.
 *
 * `alt` tags are OpenFumes' one-line summary for apps that don't know these kinds. Reports and
 * bounties show it, translated like any note, because it is the only place that names the station
 * or charging site (the tags only number it); the scorer's records, names and key moves leave it
 * out, since it only repeats the card there or is absent.
 */

private const val GAS_PIN = "⛽"
private const val CHARGER_PIN = "⚡"

/** The map that leads a card about a station; a card that only mentions one gets a thin strip. */
private const val HERO_MAP_RATIO = 2.5f
private const val STRIP_MAP_RATIO = 4f

/** An offline report signed this long after it was seen says when it was seen; a live one doesn't. */
private const val SEEN_LATE_SECONDS = 30 * 60L

/** A gas price report (kind 1573): the station on a map, then each fuel's price per gallon. */
@Composable
fun RenderFuelPriceReport(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelPriceReportEvent ?: return
    val prices = remember(event) { event.prices().sortedWith(reportOrder) }
    // A reading is what the pump displayed, recorded whether or not it matched: only one that
    // differs from what was paid for that fuel (the credit price, when both are there) is news.
    val mismatches =
        remember(event) {
            event.pumpReadings().mapNotNull { reading ->
                val paid =
                    prices.firstOrNull { it.fuel == reading.fuel && it.payment != PaymentType.CASH }
                        ?: prices.firstOrNull { it.fuel == reading.fuel }
                if (paid != null && paid.mills != reading.mills) PumpMismatch(reading.fuel, reading.mills, paid.mills) else null
            }
        }

    KindCard(
        icon = MaterialSymbols.Paid,
        title = stringRes(Res.string.openfumes_price_report),
        subtitle = if (prices.isNotEmpty()) stringRes(Res.string.openfumes_per_gallon) else null,
        tone = KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), GAS_PIN, HERO_MAP_RATIO, accountViewModel)
        OpenFumesSummary(baseNote, event.alt(), backgroundColor, accountViewModel, nav)
        prices.forEach { price ->
            OpenFumesPriceRow(
                label = fuelLabel(price.fuel),
                price = gasPrice(price.mills),
                chips = if (price.payment == PaymentType.CASH) listOf(stringRes(Res.string.openfumes_cash)) else emptyList(),
            )
        }
        mismatches.forEach { PumpWarningLine(it.fuel, it.shownMills, it.chargedMills) }
        SeenLate(event.observedAt(), event.createdAt)
        OpenFumesLinks(event.station())
    }
}

/** Each fuel's prices together, in pump order (regular first), the cash price after the card one. */
private fun <T> fuelThenCash(
    fuel: (T) -> String,
    payment: (T) -> PaymentType,
): Comparator<T> = compareBy({ FuelGrade.parse(fuel(it))?.ordinal ?: Int.MAX_VALUE }, { fuel(it) }, { payment(it) == PaymentType.CASH })

private val reportOrder = fuelThenCash<ReportedPriceTag>({ it.fuel }, { it.payment })
private val stationOrder = fuelThenCash<StationPriceTag>({ it.fuel }, { it.payment })

private class PumpMismatch(
    val fuel: String,
    val shownMills: Long,
    val chargedMills: Long,
)

/** A station's current prices as the scorer keeps them (kind 31573), with pumps that charged more than they showed. */
@Composable
fun RenderFuelStationPrice(
    baseNote: Note,
    accountViewModel: AccountViewModel,
) {
    val event = baseNote.event as? FuelStationPriceEvent ?: return
    val prices = remember(event) { event.prices().sortedWith(stationOrder) }
    val freshness = rememberAtNow(event) { now -> prices.map { it.freshness(now) } }
    val warnings = rememberAtNow(event) { now -> event.activePumpWarnings(now) }

    KindCard(
        icon = MaterialSymbols.Storefront,
        title = stringRes(Res.string.openfumes_station_prices),
        subtitle = if (prices.isNotEmpty()) stringRes(Res.string.openfumes_per_gallon) else null,
        tone = KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), GAS_PIN, HERO_MAP_RATIO, accountViewModel)
        prices.forEachIndexed { index, price ->
            val fresh = freshness.getOrNull(index) ?: PriceFreshness.FRESH
            // As the spec shows them: a fresh price plain, an aging one with its age, a stale one
            // greyed with its age, and an expired one as dashes, since it says nothing about today.
            OpenFumesPriceRow(
                label = fuelLabel(price.fuel),
                price = if (fresh == PriceFreshness.EXPIRED) "—" else gasPrice(price.mills),
                chips =
                    listOfNotNull(
                        if (price.payment == PaymentType.CASH) stringRes(Res.string.openfumes_cash) else null,
                        if (price.isConfirmed() && fresh < PriceFreshness.STALE) stringRes(Res.string.openfumes_confirmed) else null,
                        if (fresh == PriceFreshness.AGING || fresh == PriceFreshness.STALE) timeAgo(price.observedAt, prefix = "") else null,
                    ),
                dimmed = fresh >= PriceFreshness.STALE,
            )
        }
        warnings.forEach { PumpWarningLine(it.fuel, it.shownMills, it.chargedMills) }
        OpenFumesLinks(event.station())
    }
}

/** The scorer's award of points for a report or a station name (kind 1574). */
@Composable
fun RenderFuelPointsAward(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelPointsAwardEvent ?: return
    val points = event.points() ?: 0L
    val reporter = event.reporterKey()
    val station = event.station()

    KindCard(
        icon = MaterialSymbols.MilitaryTech,
        title = pluralStringRes(Res.plurals.openfumes_points, points.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), points),
        subtitle = event.reason()?.let { reasonLabel(it) },
        tone = KindTone.Positive,
    ) {
        // Who earned them, and for which price, on one line.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (reporter != null) KindCardPerson(reporter, accountViewModel, nav)
            KindCardMeta(
                listOf(
                    event.fuel()?.let { fuelLabel(it) },
                    event.chargerSpeed()?.let { speedLabel(it) },
                    if (event.payment() == PaymentType.CASH) stringRes(Res.string.openfumes_cash) else null,
                ),
            )
        }
        // An award carries the station's id but not where it is: the report it pays for does,
        // and so does the station's price list, which the same scorer signs.
        OpenFumesLinkedPlace(
            event = event,
            linkedIds = listOfNotNull(event.reportId()),
            stationAddress = station?.let { Address(FuelStationPriceEvent.KIND, event.pubKey, it) },
            stationId = station ?: event.charger(),
            pin = if (event.isCharging()) CHARGER_PIN else GAS_PIN,
            accountViewModel = accountViewModel,
        )
    }
}

/** Sats offered to whoever next reports a price at a station (kind 1575). */
@Composable
fun RenderFuelPledge(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelPledgeEvent ?: return
    val expired = rememberAtNow(event) { now -> event.isExpired(now) }
    val expiresAt = event.expiresAt()
    val amount = event.amount()
    val bounty = stringRes(Res.string.openfumes_pledge)
    val fuel = event.fuel()?.let { fuelLabel(it) } ?: stringRes(Res.string.openfumes_any_fuel)

    KindCard(
        icon = MaterialSymbols.CurrencyBitcoin,
        title = amount?.let { kindCardSats(it) } ?: bounty,
        subtitle = if (amount != null) "$bounty  ·  $fuel" else fuel,
        tone = KindTone.Money,
        status =
            when {
                expired -> stringRes(Res.string.invoice_expired)
                expiresAt != null -> stringRes(Res.string.invoice_expires_on, timeAheadNoDot(expiresAt))
                else -> null
            },
        statusTone = if (expired) KindTone.Neutral else KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), GAS_PIN, HERO_MAP_RATIO, accountViewModel)
        // The pledger's own words, else the summary naming the station; translated like any note.
        val note = event.note()
        if (note != null) {
            KindCardProse(null, baseNote, note, backgroundColor, accountViewModel, nav)
        } else {
            OpenFumesSummary(baseNote, event.alt(), backgroundColor, accountViewModel, nav)
        }
        OpenFumesLinks(event.station())
    }
}

/** The scorer's word that a report earned a pledge: who owes whom, how much (kind 1576). */
@Composable
fun RenderFuelPledgeClaim(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelPledgeClaimEvent ?: return
    val overdue = rememberAtNow(event) { now -> event.isOverdue(now) }
    val pledger = event.pledgerKey()
    val reporter = event.reporterKey()
    val station = event.station()

    KindCard(
        icon = MaterialSymbols.Payment,
        title = stringRes(Res.string.openfumes_claim),
        subtitle = event.amount()?.let { kindCardSats(it) },
        tone = KindTone.Money,
        status = if (overdue) stringRes(Res.string.openfumes_overdue) else null,
        statusTone = KindTone.Warning,
    ) {
        // Like a zap: the payer, an arrow, the payee.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (pledger != null) KindCardPerson(pledger, accountViewModel, nav)
            if (pledger != null && reporter != null) {
                Icon(
                    symbol = MaterialSymbols.AutoMirrored.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (reporter != null) KindCardPerson(reporter, accountViewModel, nav)
        }
        OpenFumesLinkedPlace(
            event = event,
            linkedIds = listOfNotNull(event.reportId(), event.pledgeId()),
            stationAddress = station?.let { Address(FuelStationPriceEvent.KIND, event.pubKey, it) },
            stationId = station,
            pin = GAS_PIN,
            accountViewModel = accountViewModel,
        )
    }
}

/** A reporter's name for a station that the map has no name for (kind 1577). */
@Composable
fun RenderFuelStationName(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelStationNameEvent ?: return
    val name = event.name()
    // Pages that show the name, so a reader can check it without going there. The sign or the
    // receipt the reporter saw is their word only, and adds nothing a reader can use.
    val links = remember(event) { event.links().filter { it.startsWith("https://") } }

    KindCard(
        icon = MaterialSymbols.AutoMirrored.Label,
        title = name ?: stringRes(Res.string.openfumes_station_name),
        subtitle = if (name != null) stringRes(Res.string.openfumes_station_name) else null,
    ) {
        OpenFumesMap(event.geohash(), GAS_PIN, HERO_MAP_RATIO, accountViewModel)
        if (name == null) OpenFumesSummary(baseNote, event.alt(), backgroundColor, accountViewModel, nav)
        OpenFumesLinks(event.station(), links)
    }
}

/** One half of moving an OpenFumes account, its points and pledges, to another key (kind 1578). */
@Composable
fun RenderFuelKeyMove(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelKeyMoveEvent ?: return
    val other = event.otherKey() ?: return

    KindCard(
        icon = MaterialSymbols.SwapHoriz,
        title = stringRes(if (other.isTo()) Res.string.openfumes_move_to else Res.string.openfumes_move_from),
        tone = KindTone.Neutral,
    ) {
        KindCardUsers(listOf(other.pubKey), accountViewModel, nav)
    }
}

/** What an EV charger costs (kind 1579): per kWh, minute, hour or session, or free. */
@Composable
fun RenderChargingPriceReport(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? ChargingPriceReportEvent ?: return
    val price = event.price()
    val fee = event.sessionFee()?.mills

    KindCard(
        icon = MaterialSymbols.Bolt,
        title = stringRes(Res.string.openfumes_charging_report),
        subtitle = event.speed()?.let { speedLabel(it) },
        tone = KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), CHARGER_PIN, HERO_MAP_RATIO, accountViewModel)
        OpenFumesSummary(baseNote, event.alt(), backgroundColor, accountViewModel, nav)
        if (price != null) {
            val main = chargeLabel(price)
            val extra = fee?.let { "  +  " + stringRes(Res.string.openfumes_per_session, usdText(it)) }
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                text =
                    remember(main, extra, muted) {
                        buildAnnotatedString {
                            append(main)
                            if (extra != null) {
                                withStyle(SpanStyle(color = muted, fontWeight = FontWeight.Normal)) { append(extra) }
                            }
                        }
                    },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        SeenLate(event.observedAt(), event.createdAt)
        OpenFumesLinks(event.charger())
    }
}

/**
 * OpenFumes' one-line `alt` summary, the only text that names the station or charging site: a
 * muted caption under the map, translated like any note.
 */
@Composable
private fun OpenFumesSummary(
    baseNote: Note,
    text: String?,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (text.isNullOrBlank()) return
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    CompositionLocalProvider(LocalContentColor provides muted) {
        ProvideTextStyle(MaterialTheme.typography.bodySmall.copy(color = muted)) {
            KindCardText(baseNote, text, backgroundColor, accountViewModel, nav)
        }
    }
}

/** A price line: the fuel, a chip or two (cash, confirmed, age) and the price on the right. */
@Composable
private fun OpenFumesPriceRow(
    label: String,
    price: String,
    chips: List<String>,
    dimmed: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().alpha(if (dimmed) 0.55f else 1f),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(Modifier.weight(1f)) { KindCardChips(chips) }
        Text(
            text = price,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** "Regular: Pump showed $2.99⁹, charged $2.89⁹", in the warning color. */
@Composable
private fun PumpWarningLine(
    fuel: String,
    shownMills: Long,
    chargedMills: Long,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            symbol = MaterialSymbols.Warning,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = StatusAmber,
        )
        Text(
            text = fuelLabel(fuel) + ": " + stringRes(Res.string.openfumes_pump_warning, gasPrice(shownMills), gasPrice(chargedMills)),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** When the price was seen, only for a report queued offline: otherwise the note's own time says it. */
@Composable
private fun SeenLate(
    observedAt: Long,
    createdAt: Long,
) {
    if (createdAt - observedAt < SEEN_LATE_SECONDS) return
    KindCardField(stringRes(Res.string.openfumes_seen), timeAgo(observedAt, prefix = ""))
}

/**
 * The station or charger's page, as small links on one line: OpenStreetMap when the id is an OSM
 * element, then any [extra] pages, each named by its site. A charger's AFDC id has no page to open,
 * and an id is never printed raw.
 */
@Composable
private fun OpenFumesLinks(
    id: String?,
    extra: List<String> = emptyList(),
) {
    val osm = remember(id) { id?.let { OsmStationId.osmUrl(it) } }
    if (osm == null && extra.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (osm != null) OpenFumesLink(stringRes(Res.string.dlist_open_in_osm), osm)
        extra.forEach { url -> OpenFumesLink(url.substringAfter("://").substringBefore('/'), url) }
    }
}

@Composable
private fun OpenFumesLink(
    label: String,
    url: String,
) {
    val uriHandler = LocalUriHandler.current
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier =
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { val _ = runCatching { uriHandler.openUri(url) } }
                .padding(vertical = 2.dp),
    )
}

/** Whether a card here may draw a map: the reader shows images, and the row allows previews (not in a quote). */
@Composable
private fun openFumesMapAllowed(accountViewModel: AccountViewModel): Boolean = (LocalMediaCapture.current != null || accountViewModel.settings.showImages()) && kindCardCanPreview()

/** A map at the center of [geohash], pinned with [pin], when the card may draw one. */
@Composable
private fun OpenFumesMap(
    geohash: String?,
    pin: String,
    aspectRatio: Float,
    accountViewModel: AccountViewModel,
) {
    if (geohash.isNullOrBlank() || !openFumesMapAllowed(accountViewModel)) return
    val point = remember(geohash) { runCatching { geohash.toGeoHash() }.getOrNull() } ?: return
    LocationPreviewMap(
        latitude = point.centerLat,
        longitude = point.centerLon,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)),
        aspectRatio = aspectRatio,
        pinEmoji = pin,
    )
}

/**
 * The place of a scorer's event that names a station but not where it is (an award, a claim): a
 * map strip at the location of the first event it links to that says ([linkedIds], fetched like a
 * quote when it is not in memory yet) or of the station's price list ([stationAddress], when the
 * app already holds it). Where none says, or no map can show, the station's link stands in.
 */
@Composable
private fun OpenFumesLinkedPlace(
    event: Event,
    linkedIds: List<HexKey>,
    stationAddress: Address?,
    stationId: String?,
    pin: String,
    accountViewModel: AccountViewModel,
) {
    if (!openFumesMapAllowed(accountViewModel)) {
        OpenFumesLinks(stationId)
        return
    }
    val cached =
        remember(event) {
            linkedIds.firstNotNullOfOrNull { LocalCache.getNoteIfExists(it)?.event?.getGeoHash() }
                ?: stationAddress?.let { LocalCache.getAddressableNoteIfExists(it)?.event?.getGeoHash() }
        }
    val first = linkedIds.firstOrNull()
    if (cached != null || first == null) {
        PlaceStripOrLink(cached, stationId, pin, accountViewModel)
        return
    }
    LoadNote(first) { note ->
        if (note == null) {
            PlaceStripOrLink(null, stationId, pin, accountViewModel)
        } else {
            val linked by observeNoteEvent<Event>(note, accountViewModel)
            val geohash = remember(linked) { linked?.getGeoHash() }
            PlaceStripOrLink(geohash, stationId, pin, accountViewModel)
        }
    }
}

@Composable
private fun PlaceStripOrLink(
    geohash: String?,
    stationId: String?,
    pin: String,
    accountViewModel: AccountViewModel,
) {
    if (geohash != null) {
        OpenFumesMap(geohash, pin, STRIP_MAP_RATIO, accountViewModel)
    } else {
        OpenFumesLinks(stationId)
    }
}

/**
 * "$2.89⁹": dollars and cents, with the tenth of a cent as a superscript digit, the way gas price
 * signs (and OpenFumes itself) write it; "$2.90" when there is no tenth.
 */
private fun gasPrice(mills: Long): String {
    val tenth = (mills % 10).toInt()
    return if (tenth == 0) usdText(mills) else usdText(mills - tenth) + SUPERSCRIPT_DIGITS[tenth]
}

private val SUPERSCRIPT_DIGITS = charArrayOf('\u2070', '\u00B9', '\u00B2', '\u00B3', '\u2074', '\u2075', '\u2076', '\u2077', '\u2078', '\u2079')

/** "$0.48", "$1.00": dollars and cents, a tenth of a cent kept only when there is one ("$0.485"). */
private fun usdText(mills: Long): String {
    val dollars = mills / 1000
    val rest = mills % 1000
    val fraction = if (rest % 10 == 0L) (rest / 10).toString().padStart(2, '0') else rest.toString().padStart(3, '0')
    return "$$dollars.$fraction"
}

@Composable
private fun fuelLabel(code: String): String =
    when (FuelGrade.parse(code)) {
        FuelGrade.REGULAR -> stringRes(Res.string.openfumes_fuel_regular)

        FuelGrade.MIDGRADE -> stringRes(Res.string.openfumes_fuel_midgrade)

        FuelGrade.PREMIUM -> stringRes(Res.string.openfumes_fuel_premium)

        FuelGrade.DIESEL -> stringRes(Res.string.openfumes_fuel_diesel)

        // Pump names, the same in every language.
        FuelGrade.E85 -> "E85"

        FuelGrade.UNL88 -> "E15"

        null -> code
    }

@Composable
private fun speedLabel(speed: ChargerSpeed): String =
    when (speed) {
        ChargerSpeed.FAST -> stringRes(Res.string.openfumes_fast)
        ChargerSpeed.SLOW -> stringRes(Res.string.openfumes_slow)
    }

@Composable
private fun reasonLabel(reason: AwardReason): String =
    when (reason) {
        AwardReason.PRICE_CHANGE -> stringRes(Res.string.openfumes_reason_price_change)
        AwardReason.CONFIRMATION -> stringRes(Res.string.openfumes_reason_confirmation)
        AwardReason.CONFIRMED_BONUS -> stringRes(Res.string.openfumes_reason_confirmed_bonus)
        AwardReason.STATION_NAME -> stringRes(Res.string.openfumes_reason_station_name)
        AwardReason.NAME_CONFIRMATION -> stringRes(Res.string.openfumes_reason_name_confirmation)
    }

@Composable
private fun chargeLabel(cost: ChargeCostTag): String {
    val amount = cost.mills?.let { usdText(it) } ?: "$"
    return when (cost.basis) {
        ChargeBasis.FREE -> stringRes(Res.string.kc_agent_ext_free)
        ChargeBasis.KWH -> stringRes(Res.string.openfumes_per_kwh, amount)
        ChargeBasis.MINUTE -> stringRes(Res.string.openfumes_per_minute, amount)
        ChargeBasis.HOUR -> stringRes(Res.string.openfumes_per_hour, amount)
        ChargeBasis.SESSION -> stringRes(Res.string.openfumes_per_session, amount)
    }
}
