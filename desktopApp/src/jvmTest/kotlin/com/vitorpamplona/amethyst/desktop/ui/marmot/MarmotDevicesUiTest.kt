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
package com.vitorpamplona.amethyst.desktop.ui.marmot

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.vitorpamplona.amethyst.commons.marmot.devices.DeviceLinkRole
import com.vitorpamplona.amethyst.commons.marmot.devices.DeviceLinkScreenState
import com.vitorpamplona.amethyst.commons.model.marmot.devices.CompromiseWarningItem
import com.vitorpamplona.amethyst.commons.model.marmot.devices.LinkedDevice
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevicesSnapshot
import com.vitorpamplona.amethyst.commons.model.marmot.devices.SasSymbol
import com.vitorpamplona.amethyst.commons.model.marmot.devices.SignIn
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotDevices.MarmotDeviceLinkContent
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotDevices.MarmotDevicesContent
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotDevices.MarmotDevicesScreenModel
import com.vitorpamplona.amethyst.commons.ui.theme.AmethystPreviewTheme
import com.vitorpamplona.marmot.appComponents.DeviceEntryV1
import com.vitorpamplona.marmot.appComponents.DeviceStatusV1
import com.vitorpamplona.marmot.features.deviceGroup.MarmotDeviceGroupManager
import com.vitorpamplona.marmot.features.devicePairing.SasEmoji
import com.vitorpamplona.quartz.utils.TimeUtils
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The device screens' buttons reach the right action, and a removal asks first. */
class MarmotDevicesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val code = listOf(0, 1, 2, 3, 4, 5, 6).map { SasSymbol.of(SasEmoji.TABLE[it]) }

    @Test
    fun theExistingDeviceConfirmsWithTheLabelTyped() {
        var confirmed: String? = null
        var settings: Int? = null
        var rejected = 0
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MarmotDeviceLinkContent(
                    DeviceLinkRole.EXISTING_DEVICE,
                    DeviceLinkScreenState.Comparing(code, true, "f".repeat(64)),
                    onConfirm = { label, chosen ->
                        confirmed = label
                        settings = chosen
                    },
                    onReject = { rejected++ },
                    onCancel = {},
                    onRetry = {},
                    onDone = {},
                )
            }
        }
        // The code waits for "I started this" and the screen lock (approved at once on the desktop).
        compose.onNodeWithContentDescription("Dog").assertDoesNotExist()
        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()
        // Every emoji carries its name, translated from the table's number.
        compose.onNodeWithContentDescription("Dog").assertExists()
        compose.onNodeWithContentDescription("Unicorn").assertExists()
        compose.onNodeWithText("New device").performTextReplacement("Work laptop")
        compose.onNodeWithText("Bring chat history").performClick()
        compose.onNodeWithText("They match").performClick()
        compose.waitForIdle()
        assertEquals("Work laptop", confirmed)
        // Added to every chat, without the history the switch turned off.
        assertEquals(DeviceEntryV1.ADD_TO_ALL_CHATS, settings)

        compose.onNodeWithText("They don't match").performClick()
        compose.waitForIdle()
        assertEquals(1, rejected)
    }

    @Test
    fun aRemovalAsksBeforeItRuns() {
        var removed: LinkedDevice? = null
        val other = LinkedDevice("b".repeat(64), "Laptop", "White Noise", "Linux", false, DeviceStatusV1.ACTIVE, 1, null, true, false, null)
        val mine = other.copy(slot = "a".repeat(64), label = "Phone", isThisDevice = true)
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MarmotDevicesContent(
                    MarmotDevicesScreenModel(true, true, true, true, MarmotDevicesSnapshot(ownSlot = mine.slot, linked = true, devices = listOf(mine, other))),
                    onSwitch = {},
                    onLinkNewDevice = {},
                    onLinkThisDevice = {},
                    onRemove = { removed = it },
                    onRejectSignIn = {},
                )
            }
        }
        compose.onNodeWithText("This device").assertExists()
        // Only the sibling has a remove button.
        compose.onNodeWithContentDescription("Remove").performClick()
        compose.waitForIdle()
        assertNull(removed)
        compose.onNodeWithText("Remove Laptop?").assertExists()
        compose.onNodeWithText("Remove").performClick()
        compose.waitForIdle()
        assertEquals(other, removed)
    }

    @Test
    fun notMeAsksBeforeItRejects() {
        var rejected: SignIn? = null
        val signIn = SignIn("c".repeat(64), TimeUtils.now() - 60, MarmotDeviceGroupManager.SignInClass.NEW_SIGN_IN)
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MarmotDevicesContent(
                    MarmotDevicesScreenModel(true, true, true, true, MarmotDevicesSnapshot(ownSlot = "a".repeat(64), linked = true, signIns = listOf(signIn))),
                    onSwitch = {},
                    onLinkNewDevice = {},
                    onLinkThisDevice = {},
                    onRemove = {},
                    onRejectSignIn = { rejected = it },
                )
            }
        }
        compose.onNodeWithText("Not me").performClick()
        compose.waitForIdle()
        assertNull(rejected)
        compose.onNodeWithText("Mark this sign-in as not you?").assertExists()
        compose.onNodeWithText("It wasn\u2019t me").performClick()
        compose.waitForIdle()
        assertEquals(signIn, rejected)
    }

    @Test
    fun theCompromiseWarningShowsUntilUnderstood() {
        var dismissed = 0
        val warning = listOf(CompromiseWarningItem(rejectedSignIn = true, slot = "c".repeat(64), occurredAt = TimeUtils.now() - 3600))
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MarmotDevicesContent(
                    MarmotDevicesScreenModel(true, true, true, true, MarmotDevicesSnapshot(ownSlot = "a".repeat(64), linked = true, compromiseWarning = warning)),
                    onSwitch = {},
                    onLinkNewDevice = {},
                    onLinkThisDevice = {},
                    onRemove = {},
                    onRejectSignIn = {},
                    onDismissCompromise = { dismissed++ },
                )
            }
        }
        compose.onNodeWithText("Someone else may be using your account").assertExists()
        compose.onNodeWithText("I understand").performClick()
        compose.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun aDevicesSettingsChangeOneAtATime() {
        var changed: List<Boolean?>? = null
        val other = LinkedDevice("b".repeat(64), "Laptop", "White Noise", "Linux", false, DeviceStatusV1.ACTIVE, 1, null, true, true, null)
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MarmotDevicesContent(
                    MarmotDevicesScreenModel(true, true, true, true, MarmotDevicesSnapshot(ownSlot = "a".repeat(64), linked = true, devices = listOf(other))),
                    onSwitch = {},
                    onLinkNewDevice = {},
                    onLinkThisDevice = {},
                    onRemove = {},
                    onRejectSignIn = {},
                    onSettings = { _, all, history, keep -> changed = listOf(all, history, keep) },
                )
            }
        }
        compose.onNodeWithContentDescription("Device settings").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Keep while inactive").performClick()
        compose.waitForIdle()
        assertEquals(listOf(null, null, true), changed)
    }

    @Test
    fun anUnreadableWorkRecordOffersToStartOver() {
        var cleared = 0
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MarmotDevicesContent(
                    MarmotDevicesScreenModel(true, true, true, true, MarmotDevicesSnapshot(ownSlot = "a".repeat(64), linked = true, workUnreadable = true)),
                    onSwitch = {},
                    onLinkNewDevice = {},
                    onLinkThisDevice = {},
                    onRemove = {},
                    onRejectSignIn = {},
                    onClearUnreadableWork = { cleared++ },
                )
            }
        }
        compose.onNodeWithText("Device sync is on hold").assertExists()
        compose.onNodeWithText("Start over").performClick()
        compose.waitForIdle()
        assertEquals(1, cleared)
    }

    @Test
    fun whenOffOnlyTheSwitchIsOffered() {
        var switched: Boolean? = null
        compose.setContent {
            AmethystPreviewTheme(dark = false) {
                MarmotDevicesContent(
                    MarmotDevicesScreenModel(true, false, false, true, MarmotDevicesSnapshot()),
                    onSwitch = { switched = it },
                    onLinkNewDevice = {},
                    onLinkThisDevice = {},
                    onRemove = {},
                    onRejectSignIn = {},
                )
            }
        }
        compose.onNodeWithText("Link a new device").assertDoesNotExist()
        compose.onNodeWithText("On for accounts you add from this version on. A change applies the next time Amethyst starts.").performClick()
        compose.waitForIdle()
        assertEquals(true, switched)
    }
}
