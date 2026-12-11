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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.decentralizedLists.httpHost
import com.vitorpamplona.amethyst.commons.decentralizedLists.httpUrl
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteZaps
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
import com.vitorpamplona.amethyst.commons.resources.openfumes_fuel_warning
import com.vitorpamplona.amethyst.commons.resources.openfumes_key_move
import com.vitorpamplona.amethyst.commons.resources.openfumes_move_from
import com.vitorpamplona.amethyst.commons.resources.openfumes_move_to
import com.vitorpamplona.amethyst.commons.resources.openfumes_overdue
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_gallon
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_hour
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_kwh
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_minute
import com.vitorpamplona.amethyst.commons.resources.openfumes_per_session
import com.vitorpamplona.amethyst.commons.resources.openfumes_pledge
import com.vitorpamplona.amethyst.commons.resources.openfumes_pledge_subtitle
import com.vitorpamplona.amethyst.commons.resources.openfumes_points
import com.vitorpamplona.amethyst.commons.resources.openfumes_points_award
import com.vitorpamplona.amethyst.commons.resources.openfumes_price_plus_session
import com.vitorpamplona.amethyst.commons.resources.openfumes_price_report
import com.vitorpamplona.amethyst.commons.resources.openfumes_pump_warning
import com.vitorpamplona.amethyst.commons.resources.openfumes_pump_warning_cash
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_confirmation
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_confirmed_bonus
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_name_confirmation
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_price_change
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_station_name
import com.vitorpamplona.amethyst.commons.resources.openfumes_seen
import com.vitorpamplona.amethyst.commons.resources.openfumes_slow
import com.vitorpamplona.amethyst.commons.resources.openfumes_station_name
import com.vitorpamplona.amethyst.commons.resources.openfumes_station_prices
import com.vitorpamplona.amethyst.commons.resources.paid
import com.vitorpamplona.amethyst.commons.ui.components.LocalMediaCapture
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.LoadNote
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocationPreviewMap
import com.vitorpamplona.amethyst.commons.ui.note.rememberTimeAgoLabels
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.note.timeAgoWith
import com.vitorpamplona.amethyst.commons.ui.note.timeAheadNoDot
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.StatusAmber
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip01Core.tags.geohash.toGeoHash
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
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
import com.vitorpamplona.quartz.utils.toLongValue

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
 *
 * Maps: a card someone wrote about a place (a report, a bounty, a name) gets a live map. The
 * scorer's records (price lists, awards, claims) come by the hundred, so theirs is a still picture
 * that a drag scrolls past instead of panning.
 */

private const val GAS_PIN = "⛽"
private const val CHARGER_PIN = "⚡"

/** The map that leads a card about a station; a card that only mentions one gets a thin strip. */
private const val HERO_MAP_RATIO = 2.5f
private const val STRIP_MAP_RATIO = 4f

/** An offline report signed this long after it was seen says when it was seen; a live one doesn't. */
private const val SEEN_LATE_SECONDS = 30 * 60L

/** A stale price is greyed to this. */
private const val DIMMED_ALPHA = 0.55f

/**
 * Above this many thousandths of a dollar (a million dollars a gallon, kWh or session) an amount is
 * not a price but a broken or hostile event, and shows as a dash.
 */
private const val MAX_SHOWN_MILLS = 1_000_000_000L

/** What stands for an amount that cannot be shown, and for an expired price. */
private const val NO_PRICE = "—"

/** A gas price report (kind 1573): the station on a map, then each fuel's price per gallon. */
@Composable
fun RenderFuelPriceReport(
    baseNote: Note,
    backgroundColor: MutableState<Color>,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelPriceReportEvent ?: return
    val labels = rememberFumesLabels()
    val lines =
        remember(event, labels) {
            event.prices().sortedWith(reportOrder).map { price ->
                PriceLine(
                    label = labels.fuel(price.fuel),
                    price = gasPrice(price.mills),
                    chips = if (price.payment == PaymentType.CASH) listOf(labels.cash) else emptyList(),
                )
            }
        }
    // A reading is what the pump displayed, recorded whether or not it matched: only one that
    // differs from what was paid for that fuel (the credit price, when both are there) is news.
    val mismatches =
        remember(event) {
            val prices = event.prices()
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
        subtitle = if (lines.isNotEmpty()) stringRes(Res.string.openfumes_per_gallon) else null,
        tone = KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), GAS_PIN, KindTone.Money.color(), HERO_MAP_RATIO, interactive = true, accountViewModel)
        OpenFumesSummary(baseNote, event.alt(), backgroundColor, accountViewModel, nav)
        lines.forEach { OpenFumesPriceRow(it) }
        mismatches.forEach { PumpWarningLine(labels.fuel(it.fuel), it.shownMills, it.chargedMills, cash = false) }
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
    val labels = rememberFumesLabels()
    val ages = rememberTimeAgoLabels()
    val prices = remember(event) { event.prices().sortedWith(stationOrder) }
    // As the spec shows them: a fresh price plain, an aging one with its age, a stale one greyed
    // with its age, and an expired one as dashes, since it says nothing about today.
    val lines =
        rememberAtNow(Triple(prices, labels, ages)) { now ->
            prices.map { price ->
                val fresh = price.freshness(now)
                PriceLine(
                    label = labels.fuel(price.fuel),
                    price = if (fresh == PriceFreshness.EXPIRED) NO_PRICE else gasPrice(price.mills),
                    chips =
                        listOfNotNull(
                            if (price.payment == PaymentType.CASH) labels.cash else null,
                            if (price.isConfirmed() && fresh < PriceFreshness.STALE) labels.confirmed else null,
                            if (fresh == PriceFreshness.AGING || fresh == PriceFreshness.STALE) timeAgoWith(price.observedAt, ages, prefix = "") else null,
                        ),
                    dimmed = fresh >= PriceFreshness.STALE,
                )
            }
        }
    val warnings = rememberAtNow(event) { now -> event.activePumpWarnings(now) }

    KindCard(
        icon = MaterialSymbols.Storefront,
        title = stringRes(Res.string.openfumes_station_prices),
        subtitle = if (lines.isNotEmpty()) stringRes(Res.string.openfumes_per_gallon) else null,
        tone = KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), GAS_PIN, KindTone.Money.color(), HERO_MAP_RATIO, interactive = false, accountViewModel)
        lines.forEach { OpenFumesPriceRow(it) }
        warnings.forEach { PumpWarningLine(labels.fuel(it.fuel), it.shownMills, it.chargedMills, cash = it.payment == PaymentType.CASH) }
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
    val labels = rememberFumesLabels()
    // Points are positive: an award of none, fewer or an unreadable count names no number.
    val points = event.points()?.takeIf { it > 0 }
    val reporter = event.reporterKey()
    val station = event.station()
    val meta =
        remember(event, labels) {
            listOf(
                event.fuel()?.let { labels.fuel(it) },
                event.chargerSpeed()?.let { labels.speed(it) },
                if (event.payment() == PaymentType.CASH) labels.cash else null,
            )
        }
    // The report this pays for, signed by the reporter the award names.
    val linked = remember(event) { listOfNotNull(event.report()?.let { ETag(it.eventId, it.relay, it.author ?: reporter) }) }
    val stationAddress = remember(event) { station?.let { Address(FuelStationPriceEvent.KIND, event.pubKey, it) } }

    KindCard(
        icon = MaterialSymbols.MilitaryTech,
        title =
            if (points != null) {
                pluralStringRes(Res.plurals.openfumes_points, points.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), points)
            } else {
                stringRes(Res.string.openfumes_points_award)
            },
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
            KindCardMeta(meta)
        }
        // An award carries the station's id but not where it is: the report it pays for does,
        // and so does the station's price list, which the same scorer signs.
        OpenFumesLinkedPlace(
            event = event,
            linked = linked,
            stationAddress = stationAddress,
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
    // A pledge lives at most 30 days: an end before it was made or past that is a broken event,
    // and the card says nothing about when it ends rather than a date that means nothing.
    val expiresAt =
        remember(event) {
            event.expiresAt()?.takeIf { it > event.createdAt && it - event.createdAt <= FuelPledgeEvent.MAX_LIFETIME }
        }
    val expired = rememberAtNow(event) { now -> expiresAt != null && now >= expiresAt }
    val amount = event.amount()?.takeIf { it > 0 }
    val labels = rememberFumesLabels()
    val bounty = stringRes(Res.string.openfumes_pledge)
    val fuel = event.fuel()?.let { labels.fuel(it) } ?: stringRes(Res.string.openfumes_any_fuel)

    KindCard(
        icon = MaterialSymbols.CurrencyBitcoin,
        title = amount?.let { kindCardSats(it) } ?: bounty,
        subtitle = if (amount != null) stringRes(Res.string.openfumes_pledge_subtitle, bounty, fuel) else fuel,
        tone = KindTone.Money,
        status =
            when {
                expiresAt == null -> null
                expired -> stringRes(Res.string.invoice_expired)
                else -> stringRes(Res.string.invoice_expires_on, timeAheadNoDot(expiresAt))
            },
        statusTone = if (expired) KindTone.Neutral else KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), GAS_PIN, KindTone.Money.color(), HERO_MAP_RATIO, interactive = true, accountViewModel)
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

/**
 * The scorer's word that a report earned a pledge: who owes whom, how much (kind 1576). It is paid
 * once a zap receipt for it is known; only a claim that went [FuelPledgeClaimEvent.TIME_TO_PAY]
 * without one is unpaid.
 */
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
    val amount = event.amount()?.takeIf { it > 0 }
    // Asks the relays for the receipts that name the claim, and follows the ones that arrive.
    val zapsState by observeNoteZaps(baseNote, accountViewModel)
    val paid = remember(zapsState, event) { isClaimPaid(zapsState?.note ?: baseNote, reporter, amount) }
    // The winning report, signed by the reporter, then the pledge, signed by the pledger.
    val linked =
        remember(event) {
            listOfNotNull(
                event.report()?.let { ETag(it.eventId, it.relay, reporter) },
                event.pledge()?.let { ETag(it.eventId, it.relay, pledger) },
            )
        }
    val stationAddress = remember(event) { station?.let { Address(FuelStationPriceEvent.KIND, event.pubKey, it) } }

    KindCard(
        icon = MaterialSymbols.Payment,
        title = stringRes(Res.string.openfumes_claim),
        subtitle = amount?.let { kindCardSats(it) },
        tone = KindTone.Money,
        status =
            when {
                paid -> stringRes(Res.string.paid)
                overdue -> stringRes(Res.string.openfumes_overdue)
                else -> null
            },
        statusTone = if (paid) KindTone.Positive else KindTone.Warning,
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
            linked = linked,
            stationAddress = stationAddress,
            stationId = station,
            pin = GAS_PIN,
            accountViewModel = accountViewModel,
        )
    }
}

/**
 * Whether [claim] has a zap receipt that pays it, as the scorer counts one: to the [reporter], for
 * the claim's [sats] when it names them. The cache files a receipt under every event its `e` tags
 * name, and has already checked it against the reporter's Lightning provider where it could.
 */
internal fun isClaimPaid(
    claim: Note,
    reporter: HexKey?,
    sats: Long?,
): Boolean =
    claim.zaps.values.any { receiptNote ->
        val receipt = receiptNote?.event as? ZapReceiptEvent ?: return@any false
        (reporter == null || reporter in receipt.zappedAuthor()) &&
            (sats == null || receipt.amount?.toLongValue() == sats)
    }

/** One half of moving an OpenFumes account, its points and pledges, to another key (kind 1578). */
@Composable
fun RenderFuelKeyMove(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelKeyMoveEvent ?: return
    val other = event.otherKey()

    if (other == null) {
        // A move that names no other key, or not which way: only what kind of note it is.
        KindCard(
            icon = MaterialSymbols.SwapHoriz,
            title = stringRes(Res.string.openfumes_key_move),
            tone = KindTone.Neutral,
        )
        return
    }

    KindCard(
        icon = MaterialSymbols.SwapHoriz,
        title = stringRes(if (other.isTo()) Res.string.openfumes_move_to else Res.string.openfumes_move_from),
        tone = KindTone.Neutral,
    ) {
        KindCardUsers(listOf(other.pubKey), accountViewModel, nav)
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
    val links = remember(event) { event.links().mapNotNull(::evidenceLink) }

    KindCard(
        icon = MaterialSymbols.AutoMirrored.Label,
        title = name ?: stringRes(Res.string.openfumes_station_name),
        subtitle = if (name != null) stringRes(Res.string.openfumes_station_name) else null,
    ) {
        OpenFumesMap(event.geohash(), GAS_PIN, KindTone.Money.color(), HERO_MAP_RATIO, interactive = true, accountViewModel)
        if (name == null) OpenFumesSummary(baseNote, event.alt(), backgroundColor, accountViewModel, nav)
        OpenFumesLinks(event.station(), links)
    }
}

/** A page a link opens, named by the site it goes to. */
@Immutable
internal class OpenFumesLinkTarget(
    val label: String,
    val url: String,
)

/**
 * A station name's evidence page, labelled with the host it really opens: `https` only, a plain
 * ASCII host with a dot in it, and nothing (a `user@`, a backslash, a space) that could make the
 * label name another site than the one it goes to. Null for anything else, which shows no link.
 */
internal fun evidenceLink(url: String): OpenFumesLinkTarget? {
    val clean = httpUrl(url) ?: return null
    if (!clean.startsWith("https://", ignoreCase = true)) return null
    val host = httpHost(clean)
    if ('.' !in host || host.endsWith('.') || host.any { it.code > 127 }) return null
    return OpenFumesLinkTarget(host, clean)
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
    val labels = rememberFumesLabels()
    val price = event.price()
    val fee = event.sessionFee()?.mills

    KindCard(
        icon = MaterialSymbols.Bolt,
        title = stringRes(Res.string.openfumes_charging_report),
        subtitle = event.speed()?.let { labels.speed(it) },
        tone = KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), CHARGER_PIN, KindTone.Money.color(), HERO_MAP_RATIO, interactive = true, accountViewModel)
        OpenFumesSummary(baseNote, event.alt(), backgroundColor, accountViewModel, nav)
        if (price != null) {
            val main = chargeLabel(price)
            // One sentence, so a language can put the fee where it goes; the main price stands out.
            val full = if (fee != null) stringRes(Res.string.openfumes_price_plus_session, main, usdText(fee)) else main
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Text(
                text =
                    remember(full, main, muted) {
                        buildAnnotatedString {
                            append(full)
                            val at = full.indexOf(main)
                            if (fee != null && at >= 0) {
                                val rest = SpanStyle(color = muted, fontWeight = FontWeight.Normal)
                                if (at > 0) addStyle(rest, 0, at)
                                if (at + main.length < full.length) addStyle(rest, at + main.length, full.length)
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

/** One price line, built once per event (and per clock tick for a price list's ages). */
@Immutable
private data class PriceLine(
    val label: String,
    val price: String,
    val chips: List<String>,
    val dimmed: Boolean = false,
)

/**
 * A price line: the fuel, a chip or two (cash, confirmed, age) and the price on the right. The
 * price is laid out first, so a long fuel name a reporter made up is cut short, never the price.
 */
@Composable
private fun OpenFumesPriceRow(line: PriceLine) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = if (line.dimmed) Modifier.fillMaxWidth().alpha(DIMMED_ALPHA) else Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(
                text = line.label,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            KindCardChips(line.chips)
        }
        Text(
            text = line.price,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** "Regular: Pump showed $2.99⁹, charged $2.89⁹" ("… in cash" for a cash price), in the warning color. */
@Composable
private fun PumpWarningLine(
    fuel: String,
    shownMills: Long,
    chargedMills: Long,
    cash: Boolean,
) {
    val warning =
        stringRes(
            if (cash) Res.string.openfumes_pump_warning_cash else Res.string.openfumes_pump_warning,
            gasPrice(shownMills),
            gasPrice(chargedMills),
        )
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
            text = stringRes(Res.string.openfumes_fuel_warning, fuel, warning),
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
    extra: List<OpenFumesLinkTarget> = emptyList(),
) {
    val osm = remember(id) { id?.let { OsmStationId.osmUrl(it) } }
    if (osm == null && extra.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (osm != null) OpenFumesLink(stringRes(Res.string.dlist_open_in_osm), osm)
        extra.forEach { OpenFumesLink(it.label, it.url) }
    }
}

/** A link as small primary text, with a finger-sized touch target around it. */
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
                .minimumInteractiveComponentSize()
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button) { val _ = runCatching { uriHandler.openUri(url) } }
                .padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

/** Whether a card here may draw a map: the reader shows images, and the row allows previews (not in a quote). */
@Composable
private fun openFumesMapAllowed(accountViewModel: AccountViewModel): Boolean = (LocalMediaCapture.current != null || accountViewModel.settings.showImages()) && kindCardCanPreview()

/**
 * The zoom that shows a whole geohash cell, the only place an event gives: a 6-character cell is
 * about 1.2 by 0.6 km, so a street-level map would pretend to a precision the event doesn't have.
 */
internal fun geohashZoom(length: Int): Double =
    when {
        length >= 8 -> 17.0
        length == 7 -> 16.0
        length == 6 -> 14.0
        length == 5 -> 12.0
        length == 4 -> 10.0
        length == 3 -> 7.0
        else -> 5.0
    }

/**
 * A map at the center of [geohash], pinned with [pin] on [pinColor], when the card may draw one.
 * [interactive] false for the scorer's high-volume records: a still map a feed scrolls over.
 */
@Composable
private fun OpenFumesMap(
    geohash: String?,
    pin: String,
    pinColor: Color,
    aspectRatio: Float,
    interactive: Boolean,
    accountViewModel: AccountViewModel,
) {
    if (geohash.isNullOrBlank() || !openFumesMapAllowed(accountViewModel)) return
    val point = remember(geohash) { runCatching { geohash.toGeoHash() }.getOrNull() } ?: return
    LocationPreviewMap(
        latitude = point.centerLat,
        longitude = point.centerLon,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)),
        zoom = geohashZoom(geohash.length),
        aspectRatio = aspectRatio,
        pinColor = pinColor,
        pinEmoji = pin,
        interactive = interactive,
    )
}

/**
 * The place of a scorer's event that names a station but not where it is (an award, a claim): a
 * still map strip at the location of the first event it links to ([linked]) or, while that one
 * says nothing, of the station's price list ([stationAddress]). Both load the standard way: the
 * linked event by id with its author and relay hint, so it is asked on its author's outbox, and the
 * price list by address, on its scorer's outbox. Where none says, or no map can show, the station's
 * link stands in.
 */
@Composable
private fun OpenFumesLinkedPlace(
    event: Event,
    linked: List<ETag>,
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
            linked.firstNotNullOfOrNull { LocalCache.getNoteIfExists(it.eventId)?.event?.getGeoHash() }
                ?: stationAddress?.let { LocalCache.getAddressableNoteIfExists(it)?.event?.getGeoHash() }
        }
    if (cached != null) {
        PlaceStripOrLink(cached, stationId, pin, accountViewModel)
        return
    }
    val first = linked.firstOrNull()
    if (first == null) {
        StationPlace(stationAddress, stationId, pin, accountViewModel)
        return
    }
    LoadNote(first) { note ->
        val linkedEvent = note?.let { observeNoteEvent<Event>(it, accountViewModel).value }
        val geohash = remember(linkedEvent) { linkedEvent?.getGeoHash() }
        if (geohash != null) {
            PlaceStripOrLink(geohash, stationId, pin, accountViewModel)
        } else {
            StationPlace(stationAddress, stationId, pin, accountViewModel)
        }
    }
}

/** The station's price list (kind 31573), loaded by its address, for where the station is. */
@Composable
private fun StationPlace(
    stationAddress: Address?,
    stationId: String?,
    pin: String,
    accountViewModel: AccountViewModel,
) {
    if (stationAddress == null) {
        PlaceStripOrLink(null, stationId, pin, accountViewModel)
        return
    }
    LoadAddressableNote(stationAddress) { note ->
        val list = note?.let { observeNoteEvent<Event>(it, accountViewModel).value }
        val geohash = remember(list) { list?.getGeoHash() }
        PlaceStripOrLink(geohash, stationId, pin, accountViewModel)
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
        OpenFumesMap(geohash, pin, KindTone.Money.color(), STRIP_MAP_RATIO, interactive = false, accountViewModel)
    } else {
        OpenFumesLinks(stationId)
    }
}

/**
 * "$2.89⁹": dollars and cents, with the tenth of a cent as a superscript digit, the way gas price
 * signs (and OpenFumes itself) write it; "$2.90" when there is no tenth. A negative or absurd
 * amount, which only a broken or hostile event carries, is a dash.
 */
internal fun gasPrice(mills: Long): String {
    if (mills !in 0..MAX_SHOWN_MILLS) return NO_PRICE
    val tenth = (mills % 10).toInt()
    return if (tenth == 0) usdText(mills) else usdText(mills - tenth) + SUPERSCRIPT_DIGITS[tenth]
}

private val SUPERSCRIPT_DIGITS = charArrayOf('⁰', '¹', '²', '³', '⁴', '⁵', '⁶', '⁷', '⁸', '⁹')

/**
 * "$0.48", "$1.00": dollars and cents, a tenth of a cent kept only when there is one ("$0.485").
 * A negative or absurd amount is a dash.
 */
internal fun usdText(mills: Long): String {
    if (mills !in 0..MAX_SHOWN_MILLS) return NO_PRICE
    val dollars = mills / 1000
    val rest = mills % 1000
    val fraction = if (rest % 10 == 0L) (rest / 10).toString().padStart(2, '0') else rest.toString().padStart(3, '0')
    return "$$dollars.$fraction"
}

/** The words the cards repeat in loops, read once per composition instead of once per line. */
@Immutable
private class FumesLabels(
    val regular: String,
    val midgrade: String,
    val premium: String,
    val diesel: String,
    val cash: String,
    val confirmed: String,
    val fast: String,
    val slow: String,
) {
    fun fuel(code: String): String =
        when (FuelGrade.parse(code)) {
            FuelGrade.REGULAR -> regular

            FuelGrade.MIDGRADE -> midgrade

            FuelGrade.PREMIUM -> premium

            FuelGrade.DIESEL -> diesel

            // Pump names, the same in every language.
            FuelGrade.E85 -> "E85"

            FuelGrade.UNL88 -> "E15"

            null -> code
        }

    fun speed(speed: ChargerSpeed): String =
        when (speed) {
            ChargerSpeed.FAST -> fast
            ChargerSpeed.SLOW -> slow
        }
}

@Composable
private fun rememberFumesLabels(): FumesLabels {
    val regular = stringRes(Res.string.openfumes_fuel_regular)
    val midgrade = stringRes(Res.string.openfumes_fuel_midgrade)
    val premium = stringRes(Res.string.openfumes_fuel_premium)
    val diesel = stringRes(Res.string.openfumes_fuel_diesel)
    val cash = stringRes(Res.string.openfumes_cash)
    val confirmed = stringRes(Res.string.openfumes_confirmed)
    val fast = stringRes(Res.string.openfumes_fast)
    val slow = stringRes(Res.string.openfumes_slow)
    return remember(regular, midgrade, premium, diesel, cash, confirmed, fast, slow) {
        FumesLabels(regular, midgrade, premium, diesel, cash, confirmed, fast, slow)
    }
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
