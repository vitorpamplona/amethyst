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
package com.vitorpamplona.amethyst.commons.hosting

/**
 * One hosting company's API: what the app does on the user's own account there. No two hosts
 * share an API, so each gets a small adapter; everything inside the machine is the same for all
 * ([SetupScript]). Every call takes the user's token, which only lives in the device's secure
 * storage. Calls throw [HostingException] with what the host said.
 */
interface HostingProvider {
    val id: String

    /** The provider's name, a brand, shown as is. */
    val name: String

    /** Where the user creates an account, makes a token and sees the bill. */
    val signUpUrl: String
    val tokenUrl: String
    val billingUrl: String

    /** Checks [token] with one read call: the account's email or name, for "signed in as". */
    suspend fun account(token: String): HostingAccount

    /** Sizes that fit [minMemoryMb], cheapest first, each with the regions that have it now. */
    suspend fun plans(
        token: String,
        minMemoryMb: Int,
    ): List<HostingPlan>

    /** Rents a machine that runs [userData] at first boot. Returns at once; [machine] follows it. */
    suspend fun create(
        token: String,
        request: MachineRequest,
    ): Machine

    /** The machine now, or null when it is gone. */
    suspend fun machine(
        token: String,
        machineId: String,
    ): Machine?

    /** Destroys the machine and stops its bill. Gone already counts as done. */
    suspend fun destroy(
        token: String,
        machineId: String,
    )
}

class HostingException(
    val status: Int,
    message: String,
) : Exception(message)

data class HostingAccount(
    val label: String,
    /** False while the host still needs something from the user (email check, card). */
    val canCreate: Boolean,
    val problem: String? = null,
)

data class HostingPlan(
    val id: String,
    val memoryMb: Int,
    val cpus: Int,
    val diskGb: Int,
    val transferGb: Int?,
    val monthlyPriceCents: Long,
    val currency: String,
    val regions: List<HostingRegion>,
)

data class HostingRegion(
    val id: String,
    val name: String,
)

data class MachineRequest(
    val name: String,
    val planId: String,
    val regionId: String,
    val userData: String,
    val tags: List<String> = listOf("amethyst"),
)

data class Machine(
    val id: String,
    val status: Status,
    val ipv4: String?,
) {
    enum class Status { CREATING, RUNNING, STOPPED, OTHER }
}

/** A monthly price as the host bills it: `$4.00`, or `4.00 EUR` for other currencies. */
fun formatPrice(
    cents: Long,
    currency: String,
): String {
    val amount = "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
    return if (currency == "USD") "$$amount" else "$amount $currency"
}
