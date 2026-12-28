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
package com.vitorpamplona.amethyst.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The offline half of the money verbs: a wrong argument exits 2 before an account, a relay, a
 * wallet or a mint is touched. A mistyped flag of a verb that pays must never be dropped, since
 * `--dryrun` would then pay.
 */
class MoneyVerbsTest {
    private val hex = "ab".repeat(32)
    private val mint = "https://mint.example.com"

    private fun refuses(vararg cases: String) {
        for (case in cases) {
            val r = amy(*case.split(" ").toTypedArray())
            assertEquals(2, r.exit, "amy $case → ${r.stderr}")
            assertTrue(r.stderr.contains("bad_args"), "amy $case → ${r.stderr}")
        }
    }

    @Test
    fun zapsAndGoals() =
        refuses(
            "zap user $hex 21 --dryrun",
            "zap user $hex 21 --with",
            "zap user $hex 21 --with cash",
            "zap user $hex 21 extra --with nwc",
            "zap event $hex 0",
            "zap event $hex -5",
            "zap list",
            "zap list $hex extra",
            "zap received --since soon",
            "zap verify",
            "goal create",
            "goal show",
            "goal show $hex --limt 5",
            "goal list $hex extra",
        )

    @Test
    fun nwc() =
        refuses(
            "nwc pay",
            "nwc pay lnbc1 extra",
            "nwc pay lnbc1 --dryrun",
            "nwc pay lnbc1 --sats 0",
            "nwc pay not-an-invoice",
            "nwc keysend $hex 21",
            "nwc keysend 02$hex",
            "nwc keysend 02$hex 0",
            "nwc keysend 02$hex 21 --tlv nonsense",
            "nwc lookup",
            "nwc history --type sideways",
            "nwc invoice 21 --expiry soon",
            "nwc export",
            "nwc backup",
            "nwc backup delete",
            "nwc backup publish --replce",
        )

    @Test
    fun onchain() =
        refuses(
            "onchain send",
            "onchain send bc1qxyz",
            "onchain send 1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa",
            "onchain send 1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa 1000 --max",
            "onchain send 1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa 1000 --dryrun",
            "onchain send 1A1zP1eP5QGefi2DMPTfTL5SLmv7DivfNa 1000 --fee-rate 0",
            "onchain zap user $hex 1000 --max-fee lots",
            "onchain history --zaps-only --non-zaps",
            "onchain balance extra",
            "onchain fees extra",
        )

    @Test
    fun pointersOffersAndTargets() =
        refuses(
            "debit add nonsense",
            "debit remove",
            "debit list extra",
            "debit pay",
            "offer pay noffer1x",
            "bolt12 offer set",
            "bolt12 offer add lnbc1",
            "bolt12 offer clear",
            "payment-targets add bitcoin",
            "payment-targets list $hex extra",
        )

    @Test
    fun cashu() =
        refuses(
            "cashu wallet edit",
            "cashu wallet destroy",
            "cashu wallet rotate-key",
            "cashu wallet create --mnt $mint",
            "cashu send ln",
            "cashu send ln lnbc1 --dryrun",
            "cashu send token 0",
            "cashu send token 5 extra",
            "cashu send nutzap $hex",
            "cashu move 5 --from $mint",
            "cashu move 5 --from $mint --to $mint",
            "cashu token show",
            "cashu token show nonsense",
            "cashu receive cancel",
            "cashu receive complete q1 --wait soon",
            "cashu history --limit many",
            "cashu nutzaps extra",
            "cashu maintenance restore",
        )

    @Test
    fun helpListsTheVerbsThatSpendWithTheirDryRun() {
        for (group in listOf("zap", "nwc", "onchain", "debit", "offer")) {
            val r = amy(group, "--help")
            assertEquals(0, r.exit)
            assertTrue("--dry-run" in r.stdout, "amy $group --help should mention --dry-run")
        }
    }
}
