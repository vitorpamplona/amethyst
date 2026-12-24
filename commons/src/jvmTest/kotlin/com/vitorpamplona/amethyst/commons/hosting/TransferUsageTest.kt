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

import com.vitorpamplona.amethyst.commons.hosting.digitalocean.DigitalOceanProvider
import com.vitorpamplona.amethyst.commons.hosting.hetzner.HetznerProvider
import com.vitorpamplona.amethyst.commons.hosting.sovereignhybrid.SovereignHybridProvider
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The hosts' own transfer counts, as their API references show them, and when the app speaks up. */
class TransferUsageTest {
    private val owner = "a".repeat(64)
    private val deployment = Deployment("hetzner", "42", "cx22", "fsn1", "geode-personal", "1", 379, "EUR", 1, "203.0.113.7")

    private fun utc(
        year: Int,
        month: Int,
        day: Int = 1,
    ) = LocalDate.of(year, month, day).atStartOfDay().toEpochSecond(ZoneOffset.UTC)

    @Test
    fun calendarMonthsAreUtcMonths() {
        assertEquals(utc(2026, 12) to utc(2027, 1), calendarMonthOf(utc(2026, 12, 24) + 3600))
        assertEquals(utc(2028, 2) to utc(2028, 3), calendarMonthOf(utc(2028, 2, 29)))
        assertEquals(utc(2026, 1) to utc(2026, 2), calendarMonthOf(utc(2026, 1)))
        assertEquals(utc(2026, 11) to utc(2026, 12), calendarMonth("2026-11"))
        assertNull(calendarMonth("2026-13"))
    }

    @Test
    fun amountsReadAsTheHostSellsThem() {
        assertEquals("20\u00A0TB", formatTransfer(20L * 1024 * 1024 * 1024 * 1024, binary = true))
        assertEquals("1\u00A0TB", formatTransfer(1_000_000_000_000))
        assertEquals("1.5\u00A0TB", formatTransfer(1_500_000_000_000))
        assertEquals("413\u00A0GB", formatTransfer(412_500_000_000))
        assertEquals("0.5\u00A0GB", formatTransfer(500_000_000))
    }

    @Test
    fun mostOfTheAllowanceOrAPacePastItIsWorthAnAlert() {
        val (start, end) = calendarMonthOf(utc(2026, 12, 15))

        fun usage(used: Long) = TransferUsage(used, 1000, start, end)

        assertNull(TransferRules.alert(usage(300), utc(2026, 12, 20)), "on track")
        val near = assertNotNull(TransferRules.alert(usage(850), utc(2026, 12, 28)))
        assertEquals(ServerAlert.Kind.TRANSFER, near.kind)
        assertEquals(850L to 1000L, near.usedBytes to near.includedBytes)
        assertNull(near.projectedBytes, "past 80 % says what is used, not the pace")

        // Half of it in a third of the month runs to about 150 %.
        val pace = assertNotNull(TransferRules.alert(usage(500), start + (end - start) / 3))
        assertTrue(pace.projectedBytes!! in 1450L..1550L)

        // A busy first day says little about the month.
        assertNull(TransferRules.alert(usage(100), start + 86_400))
        // Without an allowance there is nothing to measure against; without a period, no pace.
        assertNull(TransferRules.alert(TransferUsage(10_000, null, start, end), utc(2026, 12, 20)))
        assertNull(TransferRules.alert(TransferUsage(500, 1000), start + (end - start) / 3))
    }

    @Test
    fun hetznerCountsOutgoingTrafficInItsBillingMonth() =
        runTest {
            val tib = 1024L * 1024 * 1024 * 1024
            val http =
                ScriptedHttp { method, url, _ ->
                    assertEquals("GET", method)
                    assertTrue(url.endsWith("/servers/42"))
                    HostingHttpResponse(
                        200,
                        """{"server":{"id":42,"status":"running","location":{"name":"fsn1"},
                        "server_type":{"name":"cx22","prices":[{"location":"nbg1","price_per_tb_traffic":{"net":"9.0000","gross":"9.0000"}},{"location":"fsn1","price_per_tb_traffic":{"net":"1.0000","gross":"1.1900"}}]},
                        "outgoing_traffic":${17 * tib},"ingoing_traffic":${30 * tib},"included_traffic":${20 * tib}}}""",
                    )
                }
            val usage = assertNotNull(HetznerProvider(http).transfer("tok", deployment))
            assertEquals(17 * tib, usage.usedBytes, "only outgoing traffic is billed")
            assertEquals(20 * tib, usage.includedBytes)
            assertEquals("1.00 EUR", usage.overagePerTb, "the server's own location's price")
            assertTrue(usage.binaryUnits)
            assertNotNull(usage.periodStart)
        }

    @Test
    fun digitalOceanReportsTheAccountsPool() =
        runTest {
            val http =
                ScriptedHttp { _, url, _ ->
                    assertTrue(url.endsWith("/v2/billing/my/bandwidth_usage"))
                    HostingHttpResponse(
                        200,
                        """{"current":{"as_of":"2026-12-15T06:00:00Z","billing_period":"2026-12","projected_quota_gb":"2000","quota_gb":"1500","updated_at":"2026-12-15T06:05:00Z","usage_gb":"412.5"},
                        "previous":{"billing_period":"2026-11","quota_gb":"1000","usage_gb":"150.25"}}""",
                    )
                }
            val usage = assertNotNull(DigitalOceanProvider(http).transfer("tok", deployment.copy(providerId = DigitalOceanProvider.ID)))
            assertEquals(412_500_000_000L, usage.usedBytes)
            assertEquals(2_000_000_000_000L, usage.includedBytes, "what the pool holds by the month's end")
            assertEquals(utc(2026, 12) to utc(2027, 1), usage.periodStart to usage.periodEnd)
            assertTrue(usage.pooled)

            // A token without the billing scope: the host doesn't tell, the app doesn't guess.
            val noScope = ScriptedHttp { _, _, _ -> HostingHttpResponse(403, """{"id":"forbidden","message":"You are not authorized"}""") }
            assertNull(DigitalOceanProvider(noScope).transfer("tok", deployment))
        }

    @Test
    fun sovereignHybridReportsItsSyncedCountWithoutAPeriod() =
        runTest {
            val http =
                ScriptedHttp { method, url, _ ->
                    assertEquals("GET", method)
                    assertTrue(url.endsWith("/vm/451/bandwidth"))
                    HostingHttpResponse(
                        200,
                        """{"data":{"service_id":451,"used_bytes":15010866192,"used_gb":13.98,"limit_gb":1000,"count_direction":"both","as_of":"2026-06-03T20:22:00+00:00","as_of_epoch":1780544520}}""",
                    )
                }
            val usage = assertNotNull(SovereignHybridProvider(http, pollMs = 1).transfer("tok", deployment.copy(providerId = SovereignHybridProvider.ID, machineId = "451")))
            assertEquals(15_010_866_192L, usage.usedBytes)
            assertEquals(1_000_000_000_000L, usage.includedBytes)
            assertNull(usage.periodStart, "the API doesn't say when its count starts over")
        }

    @Test
    fun theWatchShowsTheHostsCountAndADismissalOutlastsAFailedCall() =
        runTest {
            var clock = utc(2026, 12, 25)
            var usage: TransferUsage? = TransferUsage(850, 1000, utc(2026, 12), utc(2027, 1))
            var hostAnswers = true
            val secrets = HostingSecrets(InMemoryVault())
            secrets.saveRecord(owner, DeploymentRecord(deployment, 1))
            val watch =
                PersonalServerWatch(
                    owner = owner,
                    secrets = secrets,
                    sync = DeploymentSync.None,
                    fetchStatus = { Result.success(PersonalServerStatus.parse(buildJsonObject { })) },
                    fetchHealth = { _, _ -> Result.success(ServerHealth(emptyList(), emptyList())) },
                    fetchTransfer = { if (hostAnswers) usage else error("timeout") },
                    canCheck = { true },
                    now = { clock },
                )

            watch.check()
            val alert = watch.alerts.value.single()
            assertEquals(ServerAlert.Kind.TRANSFER, alert.kind)
            assertEquals(850L, watch.transfer.value?.usedBytes)

            watch.dismiss(alert)
            hostAnswers = false
            clock += 1800
            watch.check()
            assertTrue(watch.alerts.value.isEmpty(), "a failed call keeps the dismissal")
            hostAnswers = true
            clock += 1800
            watch.check()
            assertTrue(watch.alerts.value.isEmpty(), "dismissed while it lasts")

            // A new month starts over: below the line the dismissal ends, and the next time is news.
            usage = TransferUsage(10, 1000, utc(2027, 1), utc(2027, 2))
            clock = utc(2027, 1, 2)
            watch.check()
            assertTrue(watch.alerts.value.isEmpty())
            usage = TransferUsage(900, 1000, utc(2027, 1), utc(2027, 2))
            clock = utc(2027, 1, 28)
            watch.check()
            assertEquals(listOf(ServerAlert.Kind.TRANSFER), watch.alerts.value.map { it.kind })

            // No token on this device, or a host that doesn't count: nothing to show.
            usage = null
            clock += 1800
            watch.check()
            assertTrue(watch.alerts.value.isEmpty())
        }
}
