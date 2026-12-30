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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.settings.marmotDevices

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotBackupsSnapshot
import com.vitorpamplona.amethyst.commons.model.marmot.devices.MarmotDevicesSnapshot
import com.vitorpamplona.amethyst.commons.model.marmot.devices.RecoveryWordsSetup
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The backups section and the recovery-words dialog compose with every state they show. With
 * `MARMOT_BACKUPS_RENDER_DIR=DIR` in the environment each frame is also written there as a PNG, to look at.
 */
class MarmotBackupsSectionRenderTest {
    private fun render(
        name: String,
        height: Int = 1000,
        content: @Composable () -> Unit,
    ) {
        val scene =
            ImageComposeScene(480, height, Density(1.5f)) {
                MaterialTheme(colorScheme = darkColorScheme()) { Surface { content() } }
            }
        try {
            scene.render(0)
            val image = scene.render(16_000_000L)
            assertTrue(image.width == 480)
            System.getenv("MARMOT_BACKUPS_RENDER_DIR")?.let { dir ->
                File(dir).mkdirs()
                File(dir, "$name.png").writeBytes(checkNotNull(image.encodeToData(EncodedImageFormat.PNG)).bytes)
            }
        } finally {
            scene.close()
        }
    }

    private fun screen(backups: MarmotBackupsSnapshot) {
        val model = MarmotDevicesScreenModel(switchAvailable = true, switchOn = true, runtimeOn = true, canSign = true, snapshot = MarmotDevicesSnapshot(backups = backups))
        render("screen-" + (if (backups.enabled) "on" else "off"), height = 2600) {
            MarmotDevicesContent(model, onSwitch = {}, onLinkNewDevice = {}, onLinkThisDevice = {}, onRemove = {}, onRejectSignIn = {})
        }
    }

    @Test
    fun backupsOff() = screen(MarmotBackupsSnapshot(keptLocally = true))

    @Test
    fun backupsOnAndWrittenHere() = screen(MarmotBackupsSnapshot(enabled = true, isWriter = true, lastBackupAt = 1_798_000_000L))

    @Test
    fun theRecoveryWordsDialog() {
        val setup = RecoveryWordsSetup.fresh()
        render("words") { RecoveryWordsDialog(setup, mismatch = false, onConfirm = {}, onDismiss = {}) }
    }
}
