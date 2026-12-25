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
package com.vitorpamplona.amethyst.commons.model.payments

import androidx.compose.runtime.Immutable
import com.vitorpamplona.amethyst.commons.model.clink.ClinkDebitWalletEntryNorm
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcWalletEntryNorm

/**
 * One way Amethyst can pay without leaving the app: a row of the user's payment order.
 *
 * There is no default wallet. Each payment walks the order and takes the first route that
 * works for it ([PaymentOrder]); when a wallet refuses before any money moved, the next
 * route pays ([com.vitorpamplona.amethyst.commons.service.PaymentRouter]). On-chain is
 * not a route: it costs a miner fee and pays from a public address, so it stays a choice
 * the user makes, and confirms, on each payment.
 */
@Immutable
sealed interface PaymentRoute {
    val id: String

    /**
     * Ecash sent straight to the recipient as a NIP-61 nutzap. Only reaches a zap's author
     * who publishes a nutzap info event naming a mint the cashu wallet holds enough at:
     * free and instant then, so it comes first in a new order.
     */
    data object Nutzap : PaymentRoute {
        const val ID = "nutzap"
        override val id: String get() = ID
    }

    /** A Lightning invoice, paid by [source]: an NWC wallet, a CLINK debit, or ecash melted at a mint. */
    data class Lightning(
        val source: PaymentSource,
    ) : PaymentRoute {
        override val id: String get() = source.id
    }
}

/** A route in the user's order, with whether Amethyst may use it on its own. */
@Immutable
data class PaymentRouteEntry(
    val route: PaymentRoute,
    val enabled: Boolean,
)

/**
 * What the stored order is made of, before it meets the wallets that exist: route ids in
 * order, the ones turned off, and whether an invoice no in-app payer paid goes to a wallet
 * app on the device.
 */
@Immutable
data class StoredPaymentOrder(
    val order: List<String>,
    val off: Set<String>,
    val walletAppFallback: Boolean = true,
)

/**
 * One line for [StoredPaymentOrder], kept in the encrypted account secrets beside the old
 * default id. Route ids are UUIDs and fixed words, so none holds the separators.
 */
object PaymentOrderCodec {
    private const val VERSION = "1"

    fun encode(stored: StoredPaymentOrder): String =
        listOf(
            VERSION,
            stored.order.joinToString(","),
            stored.off.joinToString(","),
            if (stored.walletAppFallback) "1" else "0",
        ).joinToString(";")

    /** Null for a line this version cannot read, which then reads as an order never edited. */
    fun decode(line: String): StoredPaymentOrder? {
        val parts = line.split(";")
        if (parts.size != 4 || parts[0] != VERSION) return null
        return StoredPaymentOrder(
            order = parts[1].split(",").filter { it.isNotBlank() },
            off = parts[2].split(",").filterTo(LinkedHashSet()) { it.isNotBlank() },
            walletAppFallback = parts[3] != "0",
        )
    }
}

/**
 * The user's payment order: pure functions over the ids the settings store and the wallets
 * that exist, shared by every payment path and the screen that edits the order.
 */
object PaymentOrder {
    /**
     * The order a new account gets: ecash as a nutzap first (no fee, no wait), then every
     * Lightning wallet in the order it was added, NWC before CLINK, then ecash melted to pay
     * an invoice.
     */
    fun defaultIds(
        nwcWallets: List<NwcWalletEntryNorm>,
        debitWallets: List<ClinkDebitWalletEntryNorm>,
        cashuWalletConfigured: Boolean,
    ): List<String> =
        buildList {
            if (cashuWalletConfigured) add(PaymentRoute.Nutzap.ID)
            nwcWallets.forEach { add(it.id) }
            debitWallets.forEach { add(it.id) }
            if (cashuWalletConfigured) add(PaymentSource.Cashu.ID)
        }

    /**
     * Every route that exists, in the user's [stored] order. A route the stored order does not
     * name yet (a wallet added since) goes at the end, enabled; ids of wallets that are gone
     * are dropped. Ecash melted over Lightning ranks last, so it pays only what the Lightning
     * wallets above it would not. With [cashuOffered]
     * false (a front end that shows no in-app ecash wallet) neither ecash route is listed,
     * and the stored order keeps them for the front ends that do.
     */
    fun resolve(
        stored: StoredPaymentOrder,
        nwcWallets: List<NwcWalletEntryNorm>,
        debitWallets: List<ClinkDebitWalletEntryNorm>,
        cashuWalletConfigured: Boolean,
        cashuOffered: Boolean = true,
    ): List<PaymentRouteEntry> {
        val hasCashu = cashuWalletConfigured && cashuOffered
        val routes = LinkedHashMap<String, PaymentRoute>()
        if (hasCashu) routes[PaymentRoute.Nutzap.ID] = PaymentRoute.Nutzap
        nwcWallets.forEach { routes[it.id] = PaymentRoute.Lightning(PaymentSource.Nwc(it)) }
        debitWallets.forEach { routes[it.id] = PaymentRoute.Lightning(PaymentSource.ClinkDebit(it)) }
        if (hasCashu) routes[PaymentSource.Cashu.ID] = PaymentRoute.Lightning(PaymentSource.Cashu)

        val ordered = LinkedHashSet<String>()
        stored.order.forEach { if (it in routes) ordered.add(it) }
        defaultIds(nwcWallets, debitWallets, hasCashu).forEach { ordered.add(it) }

        return ordered.map { id -> PaymentRouteEntry(routes.getValue(id), id !in stored.off) }
    }

    /** The Lightning payers Amethyst may use, in order: who pays an invoice, and who pays next when one refuses. */
    fun lightningPayers(entries: List<PaymentRouteEntry>): List<PaymentSource> = entries.mapNotNull { if (it.enabled) (it.route as? PaymentRoute.Lightning)?.source else null }

    /**
     * The NWC wallet that pays first among the Lightning payers that are on, or null when
     * every NWC wallet is off: the wallet the NWC-only payments (BOLT12 offers, keysend,
     * napplets, Routstr) use.
     */
    fun firstNwcPayer(entries: List<PaymentRouteEntry>): NwcWalletEntryNorm? = lightningPayers(entries).firstNotNullOfOrNull { (it as? PaymentSource.Nwc)?.wallet }

    /**
     * The NWC wallet that pays a BOLT12 offer, or null when the offer should not be used.
     * [paysOffers] says whether a wallet advertises the nwc#2 `pay` method, which a BOLT12
     * zap needs for its payer proof.
     *
     * When the recipient also takes BOLT11 ([recipientTakesBolt11]), the offer is used only
     * if the first Lightning payer can pay it, so the zap follows the order as ranked: a
     * lower-ranked wallet never jumps ahead just because the recipient publishes an offer.
     * When the offer is the recipient's only Lightning route, the first wallet in the order
     * that can pay it does.
     */
    fun bolt12Payer(
        entries: List<PaymentRouteEntry>,
        recipientTakesBolt11: Boolean,
        paysOffers: (NwcWalletEntryNorm) -> Boolean,
    ): NwcWalletEntryNorm? {
        val payers = lightningPayers(entries)
        return if (recipientTakesBolt11) {
            (payers.firstOrNull() as? PaymentSource.Nwc)?.wallet?.takeIf(paysOffers)
        } else {
            payers.firstNotNullOfOrNull { (it as? PaymentSource.Nwc)?.wallet?.takeIf(paysOffers) }
        }
    }

    /**
     * Whether a zap should go as a nutzap when the recipient can take one: the nutzap route
     * is on and ranks above every Lightning payer that is on.
     */
    fun prefersNutzap(entries: List<PaymentRouteEntry>): Boolean = entries.firstOrNull { it.enabled }?.route == PaymentRoute.Nutzap

    /** Whether the nutzap route is on at all, anywhere in the order. */
    fun nutzapEnabled(entries: List<PaymentRouteEntry>): Boolean = entries.any { it.enabled && it.route == PaymentRoute.Nutzap }

    /**
     * The stored order for an account that only kept a default wallet
     * ([legacyDefaultId], the id the previous version stored). That wallet ranks first, above
     * the nutzap route, so an upgrade pays and one-tap zaps as it did; "another wallet app" turns every
     * in-app route off, so the invoice still goes to a wallet app. Ecash melted over Lightning
     * joins last, after the wallets, so it pays only what they refuse. Every upgrade keeps sending an invoice no in-app payer paid
     * to a wallet app, as before.
     */
    fun migrate(
        legacyDefaultId: String?,
        nwcWallets: List<NwcWalletEntryNorm>,
        debitWallets: List<ClinkDebitWalletEntryNorm>,
        cashuWalletConfigured: Boolean,
    ): StoredPaymentOrder {
        val ids = defaultIds(nwcWallets, debitWallets, cashuWalletConfigured)
        return when {
            legacyDefaultId == null -> {
                StoredPaymentOrder(emptyList(), emptySet())
            }

            legacyDefaultId == EXTERNAL_WALLET_APP_ID -> {
                // Every route there is now, and ecash ones yet to come, stays off.
                StoredPaymentOrder(ids, ids.toSet() + PaymentRoute.Nutzap.ID + PaymentSource.Cashu.ID)
            }

            else -> {
                // The pick ranks above the nutzap route: the previous version's one-tap zap
                // paid Lightning only, so an upgrade keeps zapping through the picked wallet
                // until the user drags ecash up. A picked cashu wallet is named even while it
                // is still loading from relays.
                val rest = ids.filter { it != legacyDefaultId }
                StoredPaymentOrder(listOf(legacyDefaultId) + rest, emptySet())
            }
        }
    }

    /** [entries] with the route [id] moved [by] places, clamped to the list. */
    fun move(
        entries: List<PaymentRouteEntry>,
        id: String,
        by: Int,
    ): List<PaymentRouteEntry> {
        val from = entries.indexOfFirst { it.route.id == id }
        if (from < 0) return entries
        val to = (from + by).coerceIn(0, entries.lastIndex)
        if (to == from) return entries
        return entries.toMutableList().apply { add(to, removeAt(from)) }
    }

    /**
     * What to store for [entries]: their order, and the ids that are off. Ids of [previous]
     * that [entries] does not list (ecash routes a front end without the wallet hides) are kept
     * after them, as they were.
     */
    fun toStored(
        entries: List<PaymentRouteEntry>,
        previous: StoredPaymentOrder = StoredPaymentOrder(emptyList(), emptySet()),
    ): StoredPaymentOrder {
        val listed = entries.mapTo(HashSet()) { it.route.id }
        return StoredPaymentOrder(
            order = entries.map { it.route.id } + previous.order.filter { it !in listed },
            off = entries.filterNot { it.enabled }.mapTo(LinkedHashSet()) { it.route.id } + previous.off.filter { it !in listed },
            walletAppFallback = previous.walletAppFallback,
        )
    }
}
