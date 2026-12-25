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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.relays.finder

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.relays.checkup.CheckStatus
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheck
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayCheckPhase
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayReach
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRole
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayRoleResult
import com.vitorpamplona.amethyst.commons.relays.checkup.RelayVerdict
import com.vitorpamplona.amethyst.commons.relays.checkup.WriteOutcome
import com.vitorpamplona.amethyst.commons.relays.finder.CandidateSource
import com.vitorpamplona.amethyst.commons.relays.finder.FinderFilter
import com.vitorpamplona.amethyst.commons.relays.finder.FitCriterion
import com.vitorpamplona.amethyst.commons.relays.finder.RelayCandidate
import com.vitorpamplona.amethyst.commons.relays.finder.RelayFinderState
import com.vitorpamplona.amethyst.commons.relays.finder.RoleFit
import com.vitorpamplona.amethyst.commons.ui.layouts.LocalScreenLayout
import com.vitorpamplona.amethyst.commons.ui.layouts.NavigationStyle
import com.vitorpamplona.amethyst.commons.ui.layouts.ScreenLayoutSpec
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.EmptyNav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationFee
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationFees
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation.RelayInformationLimitation
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.EncodedImageFormat
import org.junit.AfterClass
import org.junit.BeforeClass
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Renders the Relay Finder (mockup D) offscreen with sample states, phone and wide, light and dark,
 * into `core/commonsUI/build/relay-finder/`.
 */
class RelayFinderRenderTest {
    private val outDir = File("build/relay-finder").apply { mkdirs() }

    private fun relay(url: String) = RelayUrlNormalizer.normalize(url)

    private val follows = listOf("460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c", "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d", "32e1827635450ebb3c5a7d12c1f8e7b2b514439ac10a67eef3d9fd9c5c68e245")

    private fun candidate(
        url: String,
        fit: RoleFit,
        followsUsing: Int = 0,
        inMyList: Boolean = false,
        paid: Boolean? = false,
        sources: Set<CandidateSource> = setOf(CandidateSource.FOLLOWS),
        result: RelayResult? = null,
        info: Nip11RelayInformation? = null,
        failing: List<FitCriterion> = emptyList(),
        testing: Boolean = false,
        operator: String? = null,
    ) = RelayCandidate(
        relay = relay(url),
        sources = persistentSetOf(*sources.toTypedArray()),
        followsUsing = followsUsing,
        followSample = persistentListOf(*follows.take(followsUsing.coerceAtMost(3)).toTypedArray()),
        inMyList = inMyList,
        paid = paid,
        fit = fit,
        result = result,
        testing = testing,
        info = info,
        operator = operator,
        failing = persistentListOf(*failing.toTypedArray()),
    )

    private val wineResult =
        RelayResult(
            relay = relay("wss://inbox.nostr.wine"),
            roles = persistentSetOf(RelayRole.DM_INBOX),
            phase = RelayCheckPhase.DONE,
            common = persistentListOf(RelayCheck.Connects(RelayReach.CONNECTED, connectMs = 180, readMs = 240, status = CheckStatus.GOOD)),
            perRole =
                persistentMapOf(
                    RelayRole.DM_INBOX to
                        RelayRoleResult(
                            RelayRole.DM_INBOX,
                            RelayVerdict.GOOD,
                            persistentListOf(
                                RelayCheck.Write(asStranger = true, outcome = WriteOutcome.ACCEPTED, message = null, elapsedMs = 300, afterLogin = false, status = CheckStatus.GOOD),
                                RelayCheck.Anonymous(shouldRefuse = true, served = 0, refusedMessage = "auth-required: log in", status = CheckStatus.GOOD),
                            ),
                        ),
                ),
        )

    /** A tested outbox candidate: [found] of the user's 1,210 notes, connecting in [connectMs]. */
    private fun outboxResult(
        url: String,
        found: Int,
        connectMs: Int,
        holdsStatus: CheckStatus,
        verdict: RelayVerdict,
    ) = RelayResult(
        relay = relay(url),
        roles = persistentSetOf(RelayRole.OUTBOX),
        phase = RelayCheckPhase.DONE,
        common = persistentListOf(RelayCheck.Connects(RelayReach.CONNECTED, connectMs = connectMs, readMs = connectMs + 60L, status = CheckStatus.GOOD)),
        perRole =
            persistentMapOf(
                RelayRole.OUTBOX to
                    RelayRoleResult(
                        RelayRole.OUTBOX,
                        verdict,
                        persistentListOf(
                            RelayCheck.Holds(found = found, expected = 1210, exact = true, oldestFound = null, status = holdsStatus),
                            RelayCheck.Anonymous(shouldRefuse = false, served = found, refusedMessage = null, status = CheckStatus.GOOD),
                        ),
                    ),
            ),
    )

    private val wineInfo =
        Nip11RelayInformation(
            limitation = RelayInformationLimitation(payment_required = true, auth_required = true),
            payments_url = "https://nostr.wine/invoices",
            fees = RelayInformationFees(subscription = listOf(RelayInformationFee(amount = 6000000, unit = "msats", period = 31536000))),
        )

    private val dmState =
        RelayFinderState(
            role = RelayRole.DM_INBOX,
            replacing = relay("wss://relay.example.net"),
            candidates =
                persistentListOf(
                    candidate("wss://auth.nostr1.com", RoleFit.GREAT, followsUsing = 3, inMyList = true),
                    candidate("wss://inbox.nostr.wine", RoleFit.GREAT, followsUsing = 48, paid = true, result = wineResult, info = wineInfo),
                    candidate("wss://relay.0xchat.com", RoleFit.GOOD, followsUsing = 21, testing = true),
                    candidate("wss://relay.damus.io", RoleFit.POOR, followsUsing = 2, failing = listOf(FitCriterion.AUTH_TO_READ), result = wineResult.copy(relay = relay("wss://relay.damus.io"))),
                ),
            filters = persistentSetOf(FinderFilter.USED_BY_FOLLOWS),
            loading = false,
            discovering = true,
            totalCandidates = 9,
            inRole = 2,
            settled = true,
        )

    private val outboxState =
        RelayFinderState(
            role = RelayRole.OUTBOX,
            replacing = null,
            candidates =
                persistentListOf(
                    candidate("wss://nos.lol", RoleFit.GREAT, followsUsing = 112, result = outboxResult("wss://nos.lol", 1186, 120, CheckStatus.GOOD, RelayVerdict.GOOD)),
                    candidate("wss://nostr.land", RoleFit.GOOD, followsUsing = 9, paid = true, result = outboxResult("wss://nostr.land", 750, 310, CheckStatus.WARN, RelayVerdict.MISSING_DATA), info = wineInfo),
                    candidate("wss://relay.primal.net", RoleFit.UNKNOWN, followsUsing = 87, paid = null, testing = true, operator = follows[2]),
                    candidate("wss://nostr.mom", RoleFit.UNKNOWN, sources = setOf(CandidateSource.KNOWN), paid = null),
                    candidate("wss://relay.nostr.band", RoleFit.UNKNOWN, sources = setOf(CandidateSource.NIP66), paid = null),
                    candidate("wss://filter.nostr.wine", RoleFit.POOR, followsUsing = 5, paid = true, failing = listOf(FitCriterion.OPEN_READ), result = outboxResult("wss://filter.nostr.wine", 0, 210, CheckStatus.WARN, RelayVerdict.NEEDS_LOGIN)),
                    candidate("wss://relay.damus.io", RoleFit.GOOD, followsUsing = 140, inMyList = true),
                    candidate("wss://relay.example.net", RoleFit.UNKNOWN, inMyList = true, paid = null, sources = emptySet()),
                ),
            filters = persistentSetOf(),
            loading = false,
            discovering = false,
            totalCandidates = 8,
            inRole = 2,
            settled = true,
        )

    /** The account's last Checkup: damus is fine as an outbox; example.net was never checked. */
    private val outboxCheckup =
        persistentMapOf(
            relay("wss://relay.damus.io") to
                RelayResult(
                    relay = relay("wss://relay.damus.io"),
                    roles = persistentSetOf(RelayRole.OUTBOX),
                    phase = RelayCheckPhase.DONE,
                    common = persistentListOf(RelayCheck.Connects(RelayReach.CONNECTED, connectMs = 90, readMs = 120, status = CheckStatus.GOOD)),
                    perRole =
                        persistentMapOf(
                            RelayRole.OUTBOX to
                                RelayRoleResult(
                                    RelayRole.OUTBOX,
                                    RelayVerdict.GOOD,
                                    persistentListOf(
                                        RelayCheck.Anonymous(shouldRefuse = false, served = 2, refusedMessage = null, status = CheckStatus.GOOD),
                                    ),
                                ),
                        ),
                ),
        )

    private val emptyState = RelayFinderState(RelayRole.SEARCH, null, filters = persistentSetOf(), loading = false, discovering = false)

    private val filteredEmpty = RelayFinderState(RelayRole.INBOX, null, filters = persistentSetOf(FinderFilter.PAID), loading = false, totalCandidates = 12)

    @Test
    fun rendersPhoneAndWideInBothThemes() {
        listOf(false, true).forEach { dark ->
            val theme = if (dark) "dark" else "light"
            render("dm-replacing-phone-$theme", dark, wide = false, dmState)
            render("dm-replacing-wide-$theme", dark, wide = true, dmState)
            render("outbox-adding-phone-$theme", dark, wide = false, outboxState, outboxCheckup, heightDp = 1700)
            render("outbox-adding-wide-$theme", dark, wide = true, outboxState, outboxCheckup, heightDp = 1500)
            render("search-empty-phone-$theme", dark, wide = false, emptyState)
            render("inbox-filtered-phone-$theme", dark, wide = false, filteredEmpty)
        }
        assertTrue(File(outDir, "dm-replacing-phone-light.png").length() > 0)
    }

    private fun render(
        name: String,
        dark: Boolean,
        wide: Boolean,
        state: RelayFinderState,
        checkup: ImmutableMap<NormalizedRelayUrl, RelayResult> = persistentMapOf(),
        heightDp: Int = 1150,
    ) {
        val density = 2f
        val widthDp = if (wide) 1100 else 412
        val spec = if (wide) ScreenLayoutSpec(NavigationStyle.NAV_RAIL, hasRoomForNotificationPanel = false) else ScreenLayoutSpec.Phone
        val scene =
            ImageComposeScene(width = (widthDp * density).toInt(), height = (heightDp * density).toInt(), density = Density(density)) {
                AmethystPreviewTheme(dark = dark) {
                    CompositionLocalProvider(LocalScreenLayout provides spec) {
                        Surface(color = MaterialTheme.colorScheme.background) { Screen(state, checkup) }
                    }
                }
            }
        try {
            var image = scene.render(0)
            repeat(SETTLE_FRAMES) { frame ->
                Thread.sleep(FRAME_MILLIS)
                image = scene.render((frame + 1) * FRAME_MILLIS * 1_000_000L)
            }
            File(outDir, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun Screen(
        state: RelayFinderState,
        checkup: ImmutableMap<NormalizedRelayUrl, RelayResult>,
    ) {
        val nav = EmptyNav()
        val accountViewModel = mockAccountViewModel()
        Scaffold(topBar = { TopBarWithBackButton(stringRes(state.role.finderTitle()), nav) }) { padding ->
            RelayFinderContent(
                state = state,
                padding = padding,
                roles = FinderRoleOrder,
                saveFailed = null,
                checkupResults = checkup,
                onRole = {},
                onToggle = {},
                onTest = {},
                onShown = {},
                onAtTop = {},
                onUse = {},
                onDetails = {},
                accountViewModel = accountViewModel,
                nav = nav,
            )
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    companion object {
        // Rows collect on Dispatchers.Main, which a headless JVM lacks; unset, the failure leaks into
        // the next runTest of the module.
        @JvmStatic
        @BeforeClass
        fun mainDispatcher() = Dispatchers.setMain(Dispatchers.Unconfined)

        @JvmStatic
        @AfterClass
        fun resetMainDispatcher() = Dispatchers.resetMain()

        const val SETTLE_FRAMES = 12
        const val FRAME_MILLIS = 60L
    }
}
