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

import kotlinx.coroutines.delay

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

    /**
     * Rents a machine that runs [userData] at first boot. Returns at once; [machine] follows it.
     * A host that can't take a startup script with the order ([installsAfterCreate]) ignores
     * [MachineRequest.userData] here and gets it through [install] instead.
     */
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

    /** Restarts the machine gracefully (an ACPI reboot), returning once the host says it is done. */
    suspend fun reboot(
        token: String,
        machineId: String,
    )

    /**
     * Takes a snapshot of the whole disk as it runs, returning once the host has it (minutes). The
     * databases come back as after a power cut, which SQLite is built to survive. The host bills its
     * storage every month until [deleteSnapshot]; it outlives the machine.
     */
    suspend fun snapshot(
        token: String,
        machineId: String,
        name: String,
    )

    /** This machine's snapshots, newest first. */
    suspend fun snapshots(
        token: String,
        machineId: String,
    ): List<MachineSnapshot>

    /** Deletes a snapshot and its bill. Gone already counts as done. */
    suspend fun deleteSnapshot(
        token: String,
        snapshotId: String,
    )

    /**
     * Moves the machine to [planId]'s processors and memory and, where [resizeKeepsDisk], keeps its
     * disk, so it can move back down later to any plan whose disk is at least as big. The host needs the machine off for it:
     * a graceful shutdown (a hard one if that hangs), the change, a start. A few minutes offline.
     */
    suspend fun resize(
        token: String,
        machineId: String,
        planId: String,
    )

    /**
     * True when the host takes no startup script with the order: the app hands the setup to
     * [install] once the machine is up and has its address, before following the server.
     */
    val installsAfterCreate: Boolean get() = false

    /**
     * Puts [userData] on a running machine and runs it as a first boot would, returning once the
     * machine is up again with it. Only called when [installsAfterCreate]; it may run twice when
     * the app stops halfway, so it starts over cleanly.
     */
    suspend fun install(
        token: String,
        machineId: String,
        userData: String,
    ) {}

    /** What a snapshot costs a month for each GB it holds, as the host prices it, or null when not known. */
    val snapshotPricePerGbMonth: String?

    /** Whether [resize] leaves the disk as it is, so the machine can move back down; false when the disk grows with the plan. */
    val resizeKeepsDisk: Boolean get() = true

    /**
     * Whether the host rents storage volumes: a disk apart from the machine that the server keeps
     * its data on ([SetupScript.render]'s `dataDevice`), which grows without a restart and outlives
     * the machine. The app makes one with every server here, attached at [create].
     */
    val volumes: Boolean get() = false

    /** What a [sizeGb] volume costs a month in [regionId], in the plans' currency's cents; null when the host doesn't say. */
    suspend fun volumePriceCents(
        token: String,
        regionId: String,
        sizeGb: Int,
    ): Long? = null

    /** Makes an empty volume in [regionId], for [MachineRequest.volumeId]. */
    suspend fun createVolume(
        token: String,
        regionId: String,
        sizeGb: Int,
        name: String,
    ): HostingVolume = throw HostingException(0, "$name has no volumes")

    /** Grows the volume to [sizeGb] while the server runs; the setup's report timer grows its file system after. Never shrinks. */
    suspend fun resizeVolume(
        token: String,
        volumeId: String,
        sizeGb: Int,
    ): Unit = throw HostingException(0, "$name has no volumes")

    /** Deletes the volume and its data, once the machine it was attached to is gone. Gone already counts as done. */
    suspend fun deleteVolume(
        token: String,
        volumeId: String,
    ) {}

    /**
     * The data transfer the host counted for [deployment]'s machine this billing period, or null
     * when its API doesn't report it. Only the host's own count: the app never measures it.
     */
    suspend fun transfer(
        token: String,
        deployment: Deployment,
    ): TransferUsage? = null
}

/** A disk the host rents apart from the machine, and the block device it appears as inside it. */
data class HostingVolume(
    val id: String,
    val sizeGb: Int,
    val device: String,
)

/** The size of the volume a new server's data gets, in GB: Hetzner's smallest. It grows later. */
const val DEFAULT_VOLUME_GB = 10

/** A copy of a machine's disk kept by the host. */
data class MachineSnapshot(
    val id: String,
    val name: String,
    /** Unix seconds. */
    val createdAt: Long?,
    /** What the host bills: the data in it, not the disk's size. Null while it is being made. */
    val sizeGb: Double?,
    val ready: Boolean,
)

/**
 * Asks [check] every [pollMs] until it answers, for at most [timeoutMs]. Hosts do long jobs
 * (snapshots, resizes) as actions that finish later.
 */
suspend fun <T : Any> waitFor(
    what: String,
    pollMs: Long,
    timeoutMs: Long,
    check: suspend () -> T?,
): T {
    // Counted in polls, not read off the clock: a slow answer from the host counts as one poll.
    repeat((timeoutMs / pollMs).coerceAtLeast(1).toInt()) {
        check()?.let { return it }
        delay(pollMs)
    }
    return check() ?: throw HostingException(0, "$what took longer than ${timeoutMs / 60_000} minutes")
}

class HostingException(
    val status: Int,
    message: String,
    /** The region has no room for the size right now (Hetzner's "error during placement"): another region may. */
    val noRoom: Boolean = false,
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
    /** The monthly data transfer included, in the host's GB ([transferBinary]), or null when it doesn't say. */
    val transferGb: Int?,
    val monthlyPriceCents: Long,
    val currency: String,
    val regions: List<HostingRegion>,
    /** True when the host's GB is 1024³ bytes ([TransferUsage.binaryUnits]). */
    val transferBinary: Boolean = false,
    /** What the disk is, when the host says: the relay reads from it all the time. */
    val disk: DiskKind = DiskKind.UNKNOWN,
) {
    /** [transferGb] in bytes. */
    val transferBytes: Long? get() = transferGb?.let { it.toLong() * if (transferBinary) 1024L * 1024 * 1024 else 1_000_000_000L }
}

/** A plan's disk, slowest first by [speed]. A host that doesn't say counts as an SSD. */
enum class DiskKind(
    val speed: Int,
) {
    HDD(0),
    UNKNOWN(1),
    SSD(1),
    NVME(2),
    ;

    companion object {
        /** The kind a host's own words name ("NVMe VPS - Starter", "Katy, Texas — HDD"), else [UNKNOWN]. */
        fun named(vararg words: String?): DiskKind {
            val text = words.filterNotNull().joinToString(" ").uppercase()
            return when {
                "NVME" in text -> NVME
                "SSD" in text -> SSD
                "HDD" in text -> HDD
                else -> UNKNOWN
            }
        }
    }
}

data class HostingRegion(
    val id: String,
    val name: String,
    /** Where it is, when the host says; [RegionCoordinates] knows the rest. */
    val coordinates: Coordinates? = null,
)

/**
 * The plans worth offering: each one that another plan matches or beats on every count (processors,
 * memory, disk size and speed, transfer, regions) at the same or a lower price is left out. Of two
 * identical plans the first stays. [keep] stays even when beaten: the size a server already has.
 */
fun List<HostingPlan>.worthOffering(keep: String? = null): List<HostingPlan> =
    filterIndexed { index, plan ->
        plan.id == keep ||
            withIndex().none { (otherIndex, other) ->
                otherIndex != index && other.currency == plan.currency && other.covers(plan) && (otherIndex < index || other.beats(plan))
            }
    }

private fun HostingPlan.covers(plan: HostingPlan): Boolean =
    monthlyPriceCents <= plan.monthlyPriceCents &&
        cpus >= plan.cpus &&
        memoryMb >= plan.memoryMb &&
        diskGb >= plan.diskGb &&
        disk.speed >= plan.disk.speed &&
        (transferGb ?: 0) >= (plan.transferGb ?: 0) &&
        regions.map { it.id }.containsAll(plan.regions.map { it.id })

/** Strictly better somewhere, given [covers]: otherwise the two are the same plan. */
private fun HostingPlan.beats(plan: HostingPlan): Boolean =
    monthlyPriceCents < plan.monthlyPriceCents ||
        cpus > plan.cpus ||
        memoryMb > plan.memoryMb ||
        diskGb > plan.diskGb ||
        disk.speed > plan.disk.speed ||
        (transferGb ?: 0) > (plan.transferGb ?: 0) ||
        regions.size > plan.regions.size

data class MachineRequest(
    val name: String,
    val planId: String,
    val regionId: String,
    val userData: String,
    val tags: List<String> = listOf("amethyst"),
    /** A volume made in the same region ([HostingProvider.createVolume]) to attach as it starts. */
    val volumeId: String? = null,
)

data class Machine(
    val id: String,
    val status: Status,
    val ipv4: String?,
    /** Where the user pays the host's invoice, while [Status.AWAITING_PAYMENT]. */
    val paymentUrl: String? = null,
) {
    enum class Status {
        CREATING,
        RUNNING,
        STOPPED,

        /** Ordered, but the host starts it only once its invoice is paid ([paymentUrl]). */
        AWAITING_PAYMENT,
        OTHER,
    }
}

/** A monthly price as the host bills it: `$4.00`, or `4.00 EUR` for other currencies. */
fun formatPrice(
    cents: Long,
    currency: String,
): String {
    val amount = "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
    return if (currency == "USD") "$$amount" else "$amount $currency"
}
