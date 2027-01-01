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
package com.vitorpamplona.amethyst.commons.model.marmot

import com.vitorpamplona.amethyst.commons.model.marmot.devices.DeviceGroupBlobs
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSetting
import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotChatSettings
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarmotChatSettingsTest {
    private class MemoryBlobs : DeviceGroupBlobs {
        val saved = HashMap<String, ByteArray>()

        override suspend fun load(name: String) = saved[name]

        override suspend fun save(
            name: String,
            bytes: ByteArray,
        ) {
            saved[name] = bytes
        }

        override suspend fun delete(name: String) {
            saved.remove(name)
        }

        override suspend fun names() = saved.keys.toSet()
    }

    private val a = "aa".repeat(32)
    private val b = "bb".repeat(32)

    @Test
    fun settingsSurviveARestartAndMuteTimesPass() =
        runBlocking {
            val blobs = MemoryBlobs()
            val first = MarmotChatSettings(blobs)
            first.load()
            assertTrue(first.set(a, MarmotChatSetting.PIN, true))
            assertFalse("the same value changes nothing", first.set(a, MarmotChatSetting.PIN, true))
            first.set(b, MarmotChatSetting.ARCHIVE, true)
            // A linked device muted b until a time already past: not muted here.
            first.applyRemote(b, MarmotChatSetting.MUTE, "1000")
            first.applyRemote(a, MarmotChatSetting.MUTE, "true")

            val second = MarmotChatSettings(blobs)
            second.load()
            val s = second.state.value
            assertTrue(s.isPinned(a))
            assertTrue(s.isArchived(b))
            assertTrue(s.isMuted(a))
            assertFalse(s.isMuted(b, now = 2000))
            assertEquals(
                setOf(Triple(a, MarmotChatSetting.PIN, "true"), Triple(a, MarmotChatSetting.MUTE, "true"), Triple(b, MarmotChatSetting.ARCHIVE, "true")),
                s.nonDefault(now = 2000).toSet(),
            )

            second.forget(a)
            assertFalse(second.state.value.isPinned(a))
        }

    @Test
    fun archivingUnpinsAndAnArchivedChatIsNeverPinned() =
        runBlocking {
            val settings = MarmotChatSettings(MemoryBlobs())
            settings.load()
            settings.set(a, MarmotChatSetting.PIN, true)
            // Archiving unpins: both changes come back, for the linked devices.
            assertEquals(
                listOf(MarmotChatSetting.ARCHIVE to "true", MarmotChatSetting.PIN to "false"),
                settings.setAll(a, MarmotChatSetting.ARCHIVE, true),
            )
            assertFalse(settings.state.value.isPinned(a))
            assertTrue(settings.state.value.isArchived(a))
            // Pinning an archived chat changes nothing.
            assertTrue(settings.setAll(a, MarmotChatSetting.PIN, true).isEmpty())
            assertFalse(settings.state.value.isPinned(a))
            settings.set(a, MarmotChatSetting.ARCHIVE, false)
            assertTrue(settings.set(a, MarmotChatSetting.PIN, true))
        }

    @Test
    fun aSiblingsArchiveUnpinsHereAndThatUnpinIsThisDevicesChange() =
        runBlocking {
            val settings = MarmotChatSettings(MemoryBlobs())
            settings.load()
            settings.set(b, MarmotChatSetting.PIN, true)
            // The archive is the sibling's; the unpin it brings is this device's own, to send on.
            assertEquals(listOf(MarmotChatSetting.PIN to "false"), settings.applyRemote(b, MarmotChatSetting.ARCHIVE, "true"))
            assertFalse(settings.state.value.isPinned(b))
            // A pin settled while the chat stays archived waits.
            assertTrue(settings.applyRemote(b, MarmotChatSetting.PIN, "true").isEmpty())
            assertFalse(settings.state.value.isPinned(b))
            // Once unarchived, the same settled pin applies.
            settings.applyRemote(b, MarmotChatSetting.ARCHIVE, "false")
            settings.applyRemote(b, MarmotChatSetting.PIN, "true")
            assertTrue(settings.state.value.isPinned(b))
        }

    @Test
    fun everyMuteIsReportedOnceEvenWhenTheStateEndsWhereItStarted() =
        runBlocking {
            val settings = MarmotChatSettings(MemoryBlobs())
            settings.load()
            settings.set(a, MarmotChatSetting.MUTE, true)
            // Unmuted and muted again: the state equals the one before, and it is still a new mute.
            settings.set(a, MarmotChatSetting.MUTE, false)
            settings.set(a, MarmotChatSetting.MUTE, true)
            // Muted again while muted, a pin, an archive: no new mute.
            settings.set(a, MarmotChatSetting.MUTE, true)
            settings.applyRemote(a, MarmotChatSetting.MUTE, (TimeUtils.now() + 3600).toString())
            settings.set(a, MarmotChatSetting.PIN, true)
            settings.set(b, MarmotChatSetting.ARCHIVE, true)
            // A mute that already ran out is none; muting the chat after it is.
            settings.applyRemote(b, MarmotChatSetting.MUTE, "1000")
            settings.set(b, MarmotChatSetting.MUTE, true)

            assertEquals(listOf(a, a, b), withTimeout(5_000) { settings.newlyMuted.take(3).toList() })
        }

    @Test
    fun aReInitSuccessorTakesThePredecessorsPinMuteAndArchive() =
        runBlocking {
            val blobs = MemoryBlobs()
            val settings = MarmotChatSettings(blobs)
            settings.load()
            val c = "cc".repeat(32)
            val d = "dd".repeat(32)
            val until = TimeUtils.now() + 3600
            settings.set(a, MarmotChatSetting.PIN, true)
            settings.applyRemote(a, MarmotChatSetting.MUTE, until.toString())
            settings.set(c, MarmotChatSetting.ARCHIVE, true)

            val carried = settings.carry(a, b)
            val s = settings.state.value
            assertTrue(s.isPinned(b))
            assertEquals("the mute keeps its end", until, s.muted[b])
            assertFalse("the predecessor's settings go with it, so a restart does not carry them again", s.isPinned(a) || a in s.muted)
            assertEquals(setOf(Triple(b, MarmotChatSetting.PIN, "true"), Triple(b, MarmotChatSetting.MUTE, until.toString())), carried.toSet())

            // A value a linked device already gave the successor wins over the carried one.
            settings.carry(c, d, settledElsewhere = setOf(MarmotChatSetting.ARCHIVE))
            assertFalse(settings.state.value.isArchived(d))
            assertFalse(settings.state.value.isArchived(c))

            val reloaded = MarmotChatSettings(blobs)
            reloaded.load()
            assertTrue(reloaded.state.value.isPinned(b))
            assertTrue(reloaded.state.value.isMuted(b))
        }
}
