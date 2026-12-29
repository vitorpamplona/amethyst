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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.hosting

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.hosting.Deployment
import com.vitorpamplona.amethyst.commons.hosting.HealthSample
import com.vitorpamplona.amethyst.commons.hosting.HostingAccount
import com.vitorpamplona.amethyst.commons.hosting.HostingPlan
import com.vitorpamplona.amethyst.commons.hosting.HostingProvider
import com.vitorpamplona.amethyst.commons.hosting.HostingRegion
import com.vitorpamplona.amethyst.commons.hosting.ImageUpdate
import com.vitorpamplona.amethyst.commons.hosting.Machine
import com.vitorpamplona.amethyst.commons.hosting.MachineRequest
import com.vitorpamplona.amethyst.commons.hosting.MachineSnapshot
import com.vitorpamplona.amethyst.commons.hosting.MoveStage
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerAddresses
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerGuide
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.Phase
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerHosting.Step
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerJoin
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerList
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerListState
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerMove
import com.vitorpamplona.amethyst.commons.hosting.PersonalServerStatus
import com.vitorpamplona.amethyst.commons.hosting.PlanRecommendation
import com.vitorpamplona.amethyst.commons.hosting.ServerAlert
import com.vitorpamplona.amethyst.commons.hosting.ServerLogs
import com.vitorpamplona.amethyst.commons.hosting.ServerTransfer
import com.vitorpamplona.amethyst.commons.hosting.SetupReport
import com.vitorpamplona.amethyst.commons.hosting.TransferUsage
import com.vitorpamplona.amethyst.commons.hosting.worthOffering
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import org.jetbrains.skia.EncodedImageFormat
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders every step of the personal server's screen, and the maintenance dialogs' content, in
 * both themes at a phone's width and at the reading column's. Checks that each drew something; set
 * PERSONAL_SERVER_RENDER_DIR to also write the PNGs for a human to look at.
 */
class PersonalServerRenderTest {
    private object FakeProvider : HostingProvider {
        override val id = "digitalocean"
        override val name = "DigitalOcean"
        override val signUpUrl = "https://example.com/signup"
        override val tokenUrl = "https://example.com/token"
        override val billingUrl = "https://example.com/billing"
        override val snapshotPricePerGbMonth = "$0.06"

        override suspend fun account(token: String) = error("not in a render")

        override suspend fun plans(
            token: String,
            minMemoryMb: Int,
        ) = error("not in a render")

        override suspend fun create(
            token: String,
            request: MachineRequest,
        ): Machine = error("not in a render")

        override suspend fun machine(
            token: String,
            machineId: String,
        ): Machine? = null

        override suspend fun destroy(
            token: String,
            machineId: String,
        ) {}

        override suspend fun reboot(
            token: String,
            machineId: String,
        ) {}

        override suspend fun snapshot(
            token: String,
            machineId: String,
            name: String,
        ) {}

        override suspend fun snapshots(
            token: String,
            machineId: String,
        ) = emptyList<MachineSnapshot>()

        override suspend fun deleteSnapshot(
            token: String,
            snapshotId: String,
        ) {}

        override suspend fun resize(
            token: String,
            machineId: String,
            planId: String,
        ) {}
    }

    private val regions = listOf(HostingRegion("nyc1", "New York 1"), HostingRegion("ams3", "Amsterdam 3"), HostingRegion("sfo3", "San Francisco 3"), HostingRegion("fra1", "Frankfurt 1"))
    private val plans =
        listOf(
            HostingPlan("s-1vcpu-1gb", 1024, 1, 25, 1000, 600, "USD", regions),
            HostingPlan("s-1vcpu-1gb-amd", 1024, 1, 25, 1000, 700, "USD", regions),
            HostingPlan("s-1vcpu-1gb-intel", 1024, 1, 25, 1000, 700, "USD", regions),
            HostingPlan("s-1vcpu-2gb", 2048, 1, 50, 2000, 1200, "USD", regions),
            HostingPlan("s-2vcpu-2gb", 2048, 2, 60, 3000, 1800, "USD", regions),
            HostingPlan("s-2vcpu-4gb", 4096, 2, 80, 4000, 2400, "USD", regions),
        )
    private val host = "203.0.113.42"
    private val deployment = Deployment("digitalocean", "1234", "s-1vcpu-1gb", "nyc1", "geode-personal", "1", 600, "USD", 0, host)
    private val status =
        PersonalServerStatus(
            version = "geode 1.18.0",
            startedAt = 0,
            diskFree = 18L * 1024 * 1024 * 1024,
            diskTotal = 25L * 1024 * 1024 * 1024,
            storeBytes = mapOf("inbox" to 812_000_000L, "dm" to 3_000_000L),
            blobCount = 41,
            blobBytes = 260_000_000L,
            follows = 812,
            network = 48_211,
            minRank = 5,
            trustLastUpdate = 0,
            pulledRelays = null,
            update = ImageUpdate("sha256:a", null, null),
        )
    private val log = (1..30).map { "2026-12-22T10:00:${it.toString().padStart(2, '0')}Z docker pull ghcr.io/vitorpamplona/geode@sha256:abcdef0123456789 layer $it of 30: downloading" }

    private val steps: List<Pair<String, @Composable () -> Unit>> =
        listOf(
            "pick-provider" to { PickProvider(listOf(FakeProvider, FakeProvider), emptyList(), {}, {}) },
            "pick-provider-compare" to {
                PickProvider(
                    listOf(FakeProvider),
                    listOf(
                        PersonalServerHosting.HostOffer(FakeProvider, PlanRecommendation(plans[0], regions[0], nearYou = true)),
                        PersonalServerHosting.HostOffer(FakeProvider, PlanRecommendation(plans[3], regions[1], nearYou = false)),
                        PersonalServerHosting.HostOffer(FakeProvider, loading = true),
                        PersonalServerHosting.HostOffer(FakeProvider, failed = true),
                    ),
                    {},
                    {},
                )
            },
            "connect" to { Connect(Step.Connect(error = PersonalServerHosting.ConnectError.NOT_ANSWERING, detail = host), {}, {}) },
            "sign-in" to { SignIn(Step.SignIn(FakeProvider, error = "Unable to authenticate you"), {}, {}) },
            "pick-plan" to { PickPlan(Step.PickPlan(FakeProvider, HostingAccount("someone@example.com", canCreate = true), plans), {}, {}, { _, _, _ -> }) },
            "pick-plan-recommended" to {
                PickPlan(
                    Step.PickPlan(FakeProvider, HostingAccount("someone@example.com", canCreate = true), plans, PlanRecommendation.of(plans.worthOffering(), "Europe/Amsterdam")),
                    {},
                    {},
                    { _, _, _ -> },
                )
            },
            "creating-machine" to { Creating(Step.Creating(deployment.copy(host = null), Phase.MACHINE)) },
            "creating-payment" to { Creating(Step.Creating(deployment.copy(host = null), Phase.MACHINE, paymentUrl = "https://pay.example/i/abc")) },
            "creating-images" to { Creating(Step.Creating(deployment, Phase.SERVER, SetupReport(SetupReport.Stage.IMAGES, failed = false))) },
            "failed-setup" to { Failed(Step.Failed("", deployment, SetupReport(SetupReport.Stage.CERTIFICATE, failed = true, log = log)), destroying = false, listed = true, {}, {}) },
            "failed-destroying" to { Failed(Step.Failed("Unable to reach the host", deployment), destroying = true, listed = true, {}, {}) },
            "running" to { runningScreen(Step.Running(deployment, status), PersonalServerListState(setOf(PersonalServerList.HOME, PersonalServerList.INBOX)), canUpdate = true) },
            "running-joined" to { runningScreen(Step.Running(deployment, status), PersonalServerListState(PersonalServerList.entries.toSet()), canUpdate = false, joined = PersonalServerJoin(PersonalServerList.entries.toSet(), null)) },
            "destroy-dialog" to { DestroyDialog(listed = true, onDismiss = {}, onConfirm = {}) },
            "running-steady" to { runningScreen(Step.Running(deployment, status), PersonalServerListState(PersonalServerList.entries.toSet()), canUpdate = false) },
            "running-low-disk" to {
                runningScreen(
                    Step.Running(deployment, status.copy(diskFree = 1L * 1024 * 1024 * 1024, network = null), updating = true),
                    PersonalServerListState(emptySet()),
                    canUpdate = false,
                )
            },
            "running-elsewhere" to { runningScreen(Step.Running(deployment, null, signedInHere = false), PersonalServerListState(emptySet()), canUpdate = false, signedInHere = false) },
            "logs" to { LogsContent(ServerLogs(log, log.take(8) + "reboot required: yes", emptyList(), log), Job.Idle, {}) },
            "snapshots" to {
                SnapshotsContent(
                    listOf(MachineSnapshot("1", "amethyst-1", 1_766_000_000, 1.4, true), MachineSnapshot("2", "amethyst-2", 1_766_400_000, 1.6, true)),
                    "DigitalOcean keeps each snapshot, and bills it every month at $0.06 per GB, until you delete it.",
                    Job.Running,
                    deleting = setOf("2"),
                    {},
                    {},
                )
            },
            "resize" to { ResizeContent(plans.drop(3), null, "s-2vcpu-2gb", keepsDisk = true, enabled = true) {} },
            "running-low-disk-storage" to {
                runningScreen(
                    Step.Running(onVolume, status.copy(diskFree = 1L * 1024 * 1024 * 1024)),
                    PersonalServerListState(PersonalServerList.entries.toSet()),
                    canUpdate = false,
                    diskAdvice = DiskAdvice.ADD_STORAGE,
                )
            },
            "running-low-disk-move" to {
                runningScreen(Step.Running(deployment, status.copy(diskFree = 1L * 1024 * 1024 * 1024)), PersonalServerListState(PersonalServerList.entries.toSet()), canUpdate = false, diskAdvice = DiskAdvice.MOVE)
            },
            "running-moved" to {
                runningScreen(Step.Running(moved.copy(moveStage = MoveStage.DONE), status), PersonalServerListState(PersonalServerList.entries.toSet()), canUpdate = false)
            },
            "running-moved-destroying-old" to {
                runningScreen(Step.Running(moved.copy(moveStage = MoveStage.DONE), status, destroyingOld = true), PersonalServerListState(PersonalServerList.entries.toSet()), canUpdate = false)
            },
            "moving-copying" to { Moving(Step.Moving(moved, transfer), canUpdateOld = true, onRetry = {}, onUpdateOld = {}, onCancel = {}) },
            "moving-catching-up" to { Moving(Step.Moving(moved.copy(moveStage = MoveStage.SWITCHED), null), canUpdateOld = true, onRetry = {}, onUpdateOld = {}, onCancel = {}) },
            "moving-old-too-old" to { Moving(Step.Moving(moved, null, problem = PersonalServerMove.Problem.OLD_SERVER_TOO_OLD), canUpdateOld = true, onRetry = {}, onUpdateOld = {}, onCancel = {}) },
            "moving-failed" to { Moving(Step.Moving(moved, transfer, error = "inbox: the source refused"), canUpdateOld = true, onRetry = {}, onUpdateOld = {}, onCancel = {}) },
            "alerts" to {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ServerAlert.Kind.entries.forEach { kind ->
                        val alert = ServerAlert(kind, 1_766_400_000, 1_766_410_000)
                        val shown = if (kind == ServerAlert.Kind.TRANSFER) alert.copy(usedBytes = 870_000_000_000, includedBytes = 1_000_000_000_000) else alert
                        ServerAlertCard(shown, onFix = {}, onDismiss = {})
                    }
                    ServerAlertCard(
                        ServerAlert(ServerAlert.Kind.TRANSFER, 1_766_400_000, 1_766_400_000, 420_000_000_000, 1_000_000_000_000, 1_600_000_000_000),
                        onFix = {},
                        onDismiss = {},
                    )
                }
            },
            "running-memory" to {
                runningScreen(
                    Step.Running(deployment, status.copy(health = HealthSample(1, 300, 1, 2.4, 1L * 1024 * 1024 * 1024, 70L * 1024 * 1024, 0, 0, 300_000_000, 400_000_000, 52_000, null, null))),
                    PersonalServerListState(PersonalServerList.entries.toSet()),
                    canUpdate = false,
                )
            },
            "running-transfer" to {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val tib = 1024L * 1024 * 1024 * 1024
                    runningScreen(
                        Step.Running(deployment, status),
                        PersonalServerListState(PersonalServerList.entries.toSet()),
                        canUpdate = false,
                        transfer = TransferUsage(17 * tib, 20 * tib, 1_764_547_200, 1_767_225_600, overagePerTb = "1.00 EUR", binaryUnits = true),
                    )
                }
            },
            "running-transfer-pooled" to {
                runningScreen(
                    Step.Running(deployment, status),
                    PersonalServerListState(PersonalServerList.entries.toSet()),
                    canUpdate = false,
                    transfer = TransferUsage(412_500_000_000, 2_000_000_000_000, pooled = true),
                )
            },
            "running-access" to {
                Running(
                    Step.Running(deployment, status),
                    diskAdvice = DiskAdvice.BIGGER_SIZE,
                    onAddStorage = {},
                    onMove = {},
                    onDestroyOld = {},
                    onKeepOld = {},
                    billingUrl = null,
                    canUpdate = false,
                    destroying = false,
                    joined = null,
                    listed = false,
                    onUndoJoin = {},
                    onDismissJoin = {},
                    onUpdate = {},
                    onRefresh = {},
                    onDestroy = {},
                    onForget = {},
                    lists = {},
                    maintenanceSections = {},
                    ownAccess = {
                        OwnAccessSection(deployment, status.copy(domain = "relay.example.com", domainReady = true), PersonalServerHosting.DomainCheck("relay.example.com", PersonalServerHosting.DomainCheck.State.WAITING), { "" }, {}, {}, {}, {})
                    },
                )
            },
            "domain-ask" to { DomainContent(deployment, ready = true, check = PersonalServerHosting.DomainCheck("relay..example", PersonalServerHosting.DomainCheck.State.INVALID), pending = null, text = "relay..example") {} },
            "domain-waiting" to { DomainContent(deployment, ready = true, check = PersonalServerHosting.DomainCheck("relay.example.com", PersonalServerHosting.DomainCheck.State.NOT_YET), pending = "relay.example.com", text = "") {} },
            "domain-active" to { DomainContent(deployment.copy(domain = "relay.example.com"), ready = true, check = null, pending = null, text = "") {} },
            "domain-old-setup" to { DomainContent(deployment, ready = false, check = null, pending = null, text = "") {} },
            "guide" to { GuideContent(PersonalServerGuide.render(deployment, "npub1owner", FakeProvider.name, status)) },
            "storage" to { StorageContent(10, mapOf(20 to 200L, 60 to 600L, 110 to 1100L), "USD", null, picked = 60) {} },
        )

    private val onVolume get() = deployment.copy(volumeId = "vol-9", volumeGb = 10, volumeMonthlyCents = 100)
    private val moved get() = onVolume.copy(host = "203.0.113.8", movingFrom = deployment, moveStage = MoveStage.COPYING)
    private val transfer =
        ServerTransfer(
            state = "running",
            startedAt = 1,
            finishedAt = null,
            relays = listOf(ServerTransfer.Relay("inbox", "done", 18_204, null), ServerTransfer.Relay("dm", "running", 2_311, null)),
            files = ServerTransfer.Files("running", 412, 120, 3, 0, 1_000_000, null),
        )

    @Composable
    private fun runningScreen(
        step: Step.Running,
        lists: PersonalServerListState,
        canUpdate: Boolean,
        signedInHere: Boolean = true,
        joined: PersonalServerJoin? = null,
        diskAdvice: DiskAdvice = DiskAdvice.BIGGER_SIZE,
        transfer: TransferUsage? = null,
    ) {
        Running(
            step,
            transfer = transfer,
            diskAdvice = diskAdvice,
            onAddStorage = {},
            onMove = {},
            onDestroyOld = {},
            onKeepOld = {},
            billingUrl = FakeProvider.billingUrl,
            canUpdate = canUpdate,
            destroying = false,
            joined = joined,
            listed = lists.present.isNotEmpty(),
            onUndoJoin = {},
            onDismissJoin = {},
            onUpdate = {},
            onRefresh = {},
            onDestroy = {},
            onForget = {},
            lists = { UseYourServerSections(lists, PersonalServerAddresses(host), adding = false, onAdd = {}, onCopy = { _, _ -> }) },
            maintenanceSections = {
                MaintenanceCard(
                    managed = true,
                    signedInHere = signedInHere,
                    providerName = FakeProvider.name,
                    rebootPending = false,
                    restartJob = Job.Done,
                    snapshotJob = Job.Idle,
                    snapshotCount = 2,
                    resizeJob = Job.Idle,
                    volumeGb = step.deployment.volumeGb,
                    storageJob = Job.Idle,
                    onStorage = {},
                    onMove = {},
                    onLogs = {},
                    onRestart = {},
                    onSnapshots = {},
                    onResize = {},
                    onSignInHere = {},
                )
            },
        )
    }

    private fun render(
        name: String,
        dark: Boolean,
        widthDp: Int,
        content: @Composable () -> Unit,
    ): Int {
        val density = 2f
        val heightDp = 2200
        val scene =
            ImageComposeScene(width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                AmethystPreviewTheme(dark = dark) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(
                            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) { content() }
                    }
                }
            }
        return try {
            scene.render(0)
            val png = scene.render(700_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes
            System.getenv("PERSONAL_SERVER_RENDER_DIR")?.let { dir ->
                File(dir, "personal-server-$name-$widthDp-${if (dark) "dark" else "light"}.png").writeBytes(png)
            }
            val image = ImageIO.read(ByteArrayInputStream(png))
            val seen = mutableSetOf<Int>()
            for (x in 0 until image.width step 4) for (y in 0 until image.height step 4) seen += image.getRGB(x, y)
            seen.size
        } finally {
            scene.close()
        }
    }

    @Test
    fun everyStepRenders() {
        for ((name, content) in steps) {
            for (dark in listOf(false, true)) {
                for (width in listOf(400, 600)) {
                    val colours = render(name, dark, width, content)
                    assertTrue(colours > 20, "$name drew $colours colours")
                }
            }
        }
    }
}
