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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dlist_open_in_osm
import com.vitorpamplona.amethyst.commons.resources.invoice_expired
import com.vitorpamplona.amethyst.commons.resources.invoice_expires_on
import com.vitorpamplona.amethyst.commons.resources.kc_agent_ext_free
import com.vitorpamplona.amethyst.commons.resources.openfumes_any_fuel
import com.vitorpamplona.amethyst.commons.resources.openfumes_cash
import com.vitorpamplona.amethyst.commons.resources.openfumes_charger
import com.vitorpamplona.amethyst.commons.resources.openfumes_charging_report
import com.vitorpamplona.amethyst.commons.resources.openfumes_claim
import com.vitorpamplona.amethyst.commons.resources.openfumes_confirmed
import com.vitorpamplona.amethyst.commons.resources.openfumes_fast
import com.vitorpamplona.amethyst.commons.resources.openfumes_fuel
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
import com.vitorpamplona.amethyst.commons.resources.openfumes_pump_mismatch
import com.vitorpamplona.amethyst.commons.resources.openfumes_pump_showed
import com.vitorpamplona.amethyst.commons.resources.openfumes_pump_warning
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_confirmation
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_confirmed_bonus
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_name_confirmation
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_price_change
import com.vitorpamplona.amethyst.commons.resources.openfumes_reason_station_name
import com.vitorpamplona.amethyst.commons.resources.openfumes_seen
import com.vitorpamplona.amethyst.commons.resources.openfumes_session_fee
import com.vitorpamplona.amethyst.commons.resources.openfumes_slow
import com.vitorpamplona.amethyst.commons.resources.openfumes_source_photo
import com.vitorpamplona.amethyst.commons.resources.openfumes_source_receipt
import com.vitorpamplona.amethyst.commons.resources.openfumes_source_sign
import com.vitorpamplona.amethyst.commons.resources.openfumes_stale
import com.vitorpamplona.amethyst.commons.resources.openfumes_station
import com.vitorpamplona.amethyst.commons.resources.openfumes_station_name
import com.vitorpamplona.amethyst.commons.resources.openfumes_station_prices
import com.vitorpamplona.amethyst.commons.resources.wallet_tx_from
import com.vitorpamplona.amethyst.commons.resources.wallet_tx_to
import com.vitorpamplona.amethyst.commons.ui.components.LocalMediaCapture
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocationPreviewMap
import com.vitorpamplona.amethyst.commons.ui.note.timeAgo
import com.vitorpamplona.amethyst.commons.ui.note.timeAheadNoDot
import com.vitorpamplona.amethyst.commons.ui.note.types.trust.LabeledInlineUser
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.tags.geohash.toGeoHash
import com.vitorpamplona.quartz.openfumes.ChargerSpeed
import com.vitorpamplona.quartz.openfumes.FuelGrade
import com.vitorpamplona.quartz.openfumes.OsmStationId
import com.vitorpamplona.quartz.openfumes.PaymentType
import com.vitorpamplona.quartz.openfumes.PriceFreshness
import com.vitorpamplona.quartz.openfumes.PriceSource
import com.vitorpamplona.quartz.openfumes.chargeReport.ChargingPriceReportEvent
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeBasis
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeCostTag
import com.vitorpamplona.quartz.openfumes.claim.FuelPledgeClaimEvent
import com.vitorpamplona.quartz.openfumes.move.FuelKeyMoveEvent
import com.vitorpamplona.quartz.openfumes.pledge.FuelPledgeEvent
import com.vitorpamplona.quartz.openfumes.points.FuelPointsAwardEvent
import com.vitorpamplona.quartz.openfumes.points.tags.AwardReason
import com.vitorpamplona.quartz.openfumes.priceReport.FuelPriceReportEvent
import com.vitorpamplona.quartz.openfumes.stationName.FuelStationNameEvent
import com.vitorpamplona.quartz.openfumes.stationName.tags.NameEvidenceTag
import com.vitorpamplona.quartz.openfumes.stationPrice.FuelStationPriceEvent

/*
 * OpenFumes (openfumes.org): crowd-sourced gas and EV-charging prices. A reporter posts what a
 * station's sign or pump shows (1573, 1579), the scorer keeps one current price list per station
 * (31573) and awards points (1574), anyone can put sats on the next report at a station (1575),
 * and the scorer names who earned them (1576). Prices are US dollars in thousandths ("$2.899").
 */

/** A gas price report (kind 1573): where, the prices per gallon and what backs them. */
@Composable
fun RenderFuelPriceReport(
    baseNote: Note,
    accountViewModel: AccountViewModel,
) {
    val event = baseNote.event as? FuelPriceReportEvent ?: return
    val prices = remember(event) { event.prices() }
    // A reading is what the pump displayed, recorded whether or not it matched: only one that
    // differs from the price paid for that fuel is worth a line.
    val readings =
        remember(event) {
            event.pumpReadings().filter { reading -> prices.any { it.fuel == reading.fuel && it.mills != reading.mills } }
        }

    KindCard(
        icon = MaterialSymbols.Paid,
        title = stringRes(Res.string.openfumes_price_report),
        tone = KindTone.Money,
        status = if (readings.isNotEmpty()) stringRes(Res.string.openfumes_pump_mismatch) else null,
        statusTone = KindTone.Warning,
    ) {
        OpenFumesMap(event.geohash(), accountViewModel)
        KindCardSection(stringRes(Res.string.openfumes_per_gallon))
        prices.forEach { price ->
            OpenFumesPriceRow(
                label = fuelLabel(price.fuel),
                price = "$" + price.amount(),
                chips =
                    listOfNotNull(
                        if (price.payment == PaymentType.CASH) stringRes(Res.string.openfumes_cash) else null,
                        sourceLabel(event.sourceOf(price.fuel)),
                    ),
            )
        }
        readings.forEach { KindCardField(stringRes(Res.string.openfumes_pump_showed), fuelLabel(it.fuel) + "  $" + it.amount()) }
        KindCardField(stringRes(Res.string.openfumes_seen), timeAgo(event.observedAt(), prefix = ""))
        OpenFumesPlace(event.station(), stringRes(Res.string.openfumes_station))
    }
}

/** A station's current prices as the scorer keeps them (kind 31573), with pumps that charged more than they showed. */
@Composable
fun RenderFuelStationPrice(
    baseNote: Note,
    accountViewModel: AccountViewModel,
) {
    val event = baseNote.event as? FuelStationPriceEvent ?: return
    val prices = remember(event) { event.prices() }
    val freshness = rememberAtNow(event) { now -> prices.map { it.freshness(now) } }
    val warnings = rememberAtNow(event) { now -> event.activePumpWarnings(now) }

    KindCard(
        icon = MaterialSymbols.Storefront,
        title = stringRes(Res.string.openfumes_station_prices),
        tone = KindTone.Money,
        status = if (warnings.isNotEmpty()) stringRes(Res.string.openfumes_pump_mismatch) else null,
        statusTone = KindTone.Warning,
    ) {
        OpenFumesMap(event.geohash(), accountViewModel)
        KindCardSection(stringRes(Res.string.openfumes_per_gallon))
        prices.forEachIndexed { index, price ->
            val fresh = freshness.getOrNull(index) ?: PriceFreshness.FRESH
            // An expired price says nothing about today: the row stays, the number does not.
            OpenFumesPriceRow(
                label = fuelLabel(price.fuel),
                price = if (fresh == PriceFreshness.EXPIRED) "—" else "$" + price.amount(),
                chips =
                    listOfNotNull(
                        if (price.payment == PaymentType.CASH) stringRes(Res.string.openfumes_cash) else null,
                        if (price.isConfirmed()) stringRes(Res.string.openfumes_confirmed) else null,
                        if (fresh >= PriceFreshness.STALE) stringRes(Res.string.openfumes_stale) else null,
                    ),
                dimmed = fresh >= PriceFreshness.STALE,
            )
        }
        warnings.forEach {
            KindCardField(fuelLabel(it.fuel), stringRes(Res.string.openfumes_pump_warning, "$" + it.shown(), "$" + it.charged()))
        }
        OpenFumesPlace(event.station(), stringRes(Res.string.openfumes_station))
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

    KindCard(
        icon = MaterialSymbols.MilitaryTech,
        title = pluralStringRes(Res.plurals.openfumes_points, points.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), points),
        subtitle = event.reason()?.let { reasonLabel(it) },
        tone = KindTone.Positive,
    ) {
        if (reporter != null) KindCardUsers(listOf(reporter), accountViewModel, nav)
        KindCardMeta(
            listOf(
                event.fuel()?.let { fuelLabel(it) },
                event.chargerSpeed()?.let { speedLabel(it) },
                if (event.payment() == PaymentType.CASH) stringRes(Res.string.openfumes_cash) else null,
            ),
        )
        OpenFumesPlace(event.station() ?: event.charger(), stringRes(if (event.isCharging()) Res.string.openfumes_charger else Res.string.openfumes_station))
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

    KindCard(
        icon = MaterialSymbols.CurrencyBitcoin,
        title = stringRes(Res.string.openfumes_pledge),
        subtitle = event.amount()?.let { kindCardSats(it) },
        tone = KindTone.Money,
        status =
            when {
                expired -> stringRes(Res.string.invoice_expired)
                expiresAt != null -> stringRes(Res.string.invoice_expires_on, timeAheadNoDot(expiresAt))
                else -> null
            },
        statusTone = if (expired) KindTone.Neutral else KindTone.Money,
    ) {
        KindCardField(stringRes(Res.string.openfumes_fuel), event.fuel()?.let { fuelLabel(it) } ?: stringRes(Res.string.openfumes_any_fuel))
        OpenFumesPlace(event.station(), stringRes(Res.string.openfumes_station))
        KindCardProse(null, baseNote, event.note(), backgroundColor, accountViewModel, nav)
    }
}

/** The scorer's word that a report earned a pledge, and who owes whom (kind 1576). */
@Composable
fun RenderFuelPledgeClaim(
    baseNote: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val event = baseNote.event as? FuelPledgeClaimEvent ?: return
    val overdue = rememberAtNow(event) { now -> event.isOverdue(now) }

    KindCard(
        icon = MaterialSymbols.Payment,
        title = stringRes(Res.string.openfumes_claim),
        subtitle = event.amount()?.let { kindCardSats(it) },
        tone = KindTone.Money,
        status = if (overdue) stringRes(Res.string.openfumes_overdue) else null,
        statusTone = KindTone.Warning,
    ) {
        event.pledgerKey()?.let { LabeledInlineUser(stringRes(Res.string.wallet_tx_from), it, accountViewModel, nav) }
        event.reporterKey()?.let { LabeledInlineUser(stringRes(Res.string.wallet_tx_to), it, accountViewModel, nav) }
        OpenFumesPlace(event.station(), stringRes(Res.string.openfumes_station))
    }
}

/** A reporter's name for a station that the map has no name for (kind 1577). */
@Composable
fun RenderFuelStationName(baseNote: Note) {
    val event = baseNote.event as? FuelStationNameEvent ?: return
    val evidence = remember(event) { event.evidence() }

    KindCard(
        icon = MaterialSymbols.AutoMirrored.Label,
        title = event.name() ?: stringRes(Res.string.openfumes_station_name),
        subtitle = stringRes(Res.string.openfumes_station_name),
    ) {
        KindCardChips(evidence.mapNotNull { evidenceLabel(it) })
        OpenFumesPlace(event.station(), stringRes(Res.string.openfumes_station))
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
    accountViewModel: AccountViewModel,
) {
    val event = baseNote.event as? ChargingPriceReportEvent ?: return
    val price = event.price()

    KindCard(
        icon = MaterialSymbols.Bolt,
        title = stringRes(Res.string.openfumes_charging_report),
        subtitle = event.speed()?.let { speedLabel(it) },
        tone = KindTone.Money,
    ) {
        OpenFumesMap(event.geohash(), accountViewModel)
        if (price != null) {
            Text(
                text = chargeLabel(price),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        KindCardField(stringRes(Res.string.openfumes_session_fee), event.sessionFee()?.amount()?.let { "$$it" })
        KindCardField(stringRes(Res.string.openfumes_seen), timeAgo(event.observedAt(), prefix = ""))
        OpenFumesPlace(event.charger(), stringRes(Res.string.openfumes_charger))
    }
}

/** A price line: the fuel, small chips (cash, confirmed, evidence) and the price on the right. */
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

/**
 * The station or charger: a link to it on OpenStreetMap when the id is an OSM element (the usual
 * case), the bare id otherwise.
 */
@Composable
private fun OpenFumesPlace(
    id: String?,
    label: String,
) {
    if (id.isNullOrBlank()) return
    val osm = remember(id) { OsmStationId.osmUrl(id) }
    if (osm == null) {
        KindCardField(label, id, monospace = true, maxLines = 1)
        return
    }
    val uriHandler = LocalUriHandler.current
    Text(
        text = stringRes(Res.string.dlist_open_in_osm),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier =
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { val _ = runCatching { uriHandler.openUri(osm) } }
                .padding(vertical = 2.dp),
    )
}

/** A wide map strip at the center of the event's geohash, when the reader shows images. */
@Composable
private fun OpenFumesMap(
    geohash: String?,
    accountViewModel: AccountViewModel,
) {
    if (geohash.isNullOrBlank()) return
    val showImages = LocalMediaCapture.current != null || accountViewModel.settings.showImages()
    if (!showImages || !kindCardCanPreview()) return
    val point = remember(geohash) { runCatching { geohash.toGeoHash() }.getOrNull() } ?: return
    LocationPreviewMap(
        latitude = point.centerLat,
        longitude = point.centerLon,
        aspectRatio = 2.5f,
        pinEmoji = "⛽",
    )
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
private fun sourceLabel(source: PriceSource): String? =
    when (source) {
        PriceSource.RECEIPT -> stringRes(Res.string.openfumes_source_receipt)
        PriceSource.PHOTO -> stringRes(Res.string.openfumes_source_photo)
        PriceSource.SIGN -> stringRes(Res.string.openfumes_source_sign)
        PriceSource.STATION -> stringRes(Res.string.openfumes_station)
        PriceSource.NONE -> null
    }

@Composable
private fun evidenceLabel(evidence: NameEvidenceTag): String? =
    when {
        evidence.isLink() -> evidence.url?.substringAfter("://")?.substringBefore('/')
        evidence.source == NameEvidenceTag.SIGN -> stringRes(Res.string.openfumes_source_sign)
        evidence.source == NameEvidenceTag.RECEIPT -> stringRes(Res.string.openfumes_source_receipt)
        else -> null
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
    val amount = "$" + (cost.amount() ?: "")
    return when (cost.basis) {
        ChargeBasis.FREE -> stringRes(Res.string.kc_agent_ext_free)
        ChargeBasis.KWH -> stringRes(Res.string.openfumes_per_kwh, amount)
        ChargeBasis.MINUTE -> stringRes(Res.string.openfumes_per_minute, amount)
        ChargeBasis.HOUR -> stringRes(Res.string.openfumes_per_hour, amount)
        ChargeBasis.SESSION -> stringRes(Res.string.openfumes_per_session, amount)
    }
}
