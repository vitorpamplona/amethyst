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
package com.vitorpamplona.amethyst.commons.relayClient.chatDelivery

import com.vitorpamplona.quartz.nip01Core.relay.client.EmptyNostrClient
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The send lifecycle a chat bubble is drawn from: shown optimistically while
 * the message is still being encrypted/wrapped, then either handed to the
 * relay pool or left failed with a retry attached.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatDeliveryTrackerSendStateTest {
    private val noteId = "a".repeat(64)
    private val wrapId = "b".repeat(64)
    private val relay = RelayUrlNormalizer.normalizeOrNull("wss://relay.example.com")!!

    private fun tracker() = ChatDeliveryTracker(EmptyNostrClient())

    @Test
    fun markSending_showsAsSendingBeforeAnythingIsPublished() {
        val tracker = tracker()
        tracker.markSending(noteId) { }

        val delivery = tracker.currentFor(noteId)
        assertNotNull(delivery)
        assertEquals(ChatSendState.SENDING, delivery.sendState)
        assertTrue(delivery.targetRelays.isEmpty())
        // Nothing has been published, so nothing may read as delivered.
        assertFalse(delivery.isFullyAccepted)
    }

    @Test
    fun trackWrappedPublic_keepsTheSendingStateUntilMarkSent() {
        val tracker = tracker()
        tracker.markSending(noteId) { }

        // Registering the relay targets is not the same as having sent: the
        // envelope may still be mid-build when this lands.
        tracker.trackWrappedPublic(noteId, wrapId, setOf(relay))
        assertEquals(ChatSendState.SENDING, tracker.currentFor(noteId)?.sendState)
        assertEquals(setOf(relay), tracker.currentFor(noteId)?.targetRelays)

        tracker.markSent(noteId)
        assertEquals(ChatSendState.SENT, tracker.currentFor(noteId)?.sendState)
    }

    @Test
    fun aSendThatNeverAnnouncesItselfStaysSent() {
        // Every pre-existing caller registers targets without a sending phase;
        // those must keep reading as sent rather than becoming stuck.
        val tracker = tracker()
        tracker.trackPublic(noteId, setOf(relay))

        assertEquals(ChatSendState.SENT, tracker.currentFor(noteId)?.sendState)
    }

    @Test
    fun markFailed_keepsTheRetryRegisteredBySending() =
        runTest {
            val tracker = tracker()
            var retries = 0
            tracker.markSending(noteId) { retries += 1 }
            tracker.markFailed(noteId)

            assertEquals(ChatSendState.FAILED, tracker.currentFor(noteId)?.sendState)

            val retry = tracker.retryFor(noteId)
            assertNotNull(retry)
            retry()
            assertEquals(1, retries)
        }

    @Test
    fun retryFor_isNullForAMessageWeNeverTracked() {
        assertNull(tracker().retryFor(noteId))
    }

    @Test
    fun aFullyAcceptedRoomMessageIsOnlyDeliveredOnceSent() {
        val tracker = tracker()
        tracker.markSending(noteId) { }
        tracker.trackWrappedPublic(noteId, wrapId, setOf(relay))

        // Same relay set on both sides, so the only thing standing between this
        // and "delivered" is the send state itself.
        val sending = tracker.currentFor(noteId)
        assertNotNull(sending)
        assertEquals(sending.targetRelays, sending.targetRelays.intersect(setOf(relay)))
        assertFalse(sending.isFullyAccepted)
    }

    @Test
    fun awaitFullyAcceptedWaitsForEveryOtherRecipient() =
        runTest {
            val tracker = tracker()
            val secondWrap = "c".repeat(64)
            val selfWrap = "d".repeat(64)
            val secondRelay = RelayUrlNormalizer.normalizeOrNull("wss://second.example.com")!!
            tracker.markSending(noteId) { }
            tracker.trackWrap(noteId, "1".repeat(64), wrapId, setOf(relay))
            tracker.trackWrap(noteId, "2".repeat(64), secondWrap, setOf(secondRelay))
            tracker.trackWrap(noteId, "3".repeat(64), selfWrap, setOf(relay), isSelf = true)
            tracker.markSent(noteId)

            val waiting = backgroundScope.launch { tracker.awaitFullyAccepted(noteId) }
            runCurrent()
            assertFalse(waiting.isCompleted)

            tracker.onAccepted(wrapId, relay)
            runCurrent()
            assertFalse(waiting.isCompleted)

            tracker.onAccepted(selfWrap, relay)
            runCurrent()
            assertFalse(waiting.isCompleted, "the sender's self-copy must not complete another recipient's delivery")

            tracker.onAccepted(secondWrap, secondRelay)
            runCurrent()
            assertTrue(waiting.isCompleted)
            tracker.destroy()
        }

    @Test
    fun awaitFullyAcceptedCompletesANoteToSelfOnceItsOwnCopyIsAccepted() =
        runTest {
            // A chat with only yourself has no other recipient: the self-copy is the whole delivery.
            val tracker = tracker()
            tracker.markSending(noteId) { }
            tracker.trackWrap(noteId, "3".repeat(64), wrapId, setOf(relay), isSelf = true)
            tracker.markSent(noteId)

            val waiting = backgroundScope.launch { tracker.awaitFullyAccepted(noteId) }
            runCurrent()
            assertFalse(waiting.isCompleted, "nothing was accepted yet")

            tracker.onAccepted(wrapId, relay)
            runCurrent()
            assertTrue(waiting.isCompleted, "a note to self never completed, so its draft is never deleted")
            tracker.destroy()
        }

    @Test
    fun anOkFromARelayTheRecipientDoesNotReadIsNotADelivery() =
        runTest {
            // LocalRelayCopyClient copies every wrap to the sender's local relays, whose OK reaches
            // the tracker too. The recipient never reads there, so it must not complete the send
            // (and delete the draft) while every relay of the recipient is down.
            val tracker = tracker()
            val localRelay = RelayUrlNormalizer.normalizeOrNull("ws://127.0.0.1:4869")!!
            tracker.markSending(noteId) { }
            tracker.trackWrap(noteId, "1".repeat(64), wrapId, setOf(relay))
            tracker.markSent(noteId)

            val waiting = backgroundScope.launch { tracker.awaitFullyAccepted(noteId) }
            tracker.onAccepted(wrapId, localRelay)
            runCurrent()
            assertFalse(
                tracker
                    .currentFor(noteId)!!
                    .recipients!!
                    .single()
                    .isDelivered,
            )
            assertFalse(waiting.isCompleted, "an OK from a relay outside the recipient's targets completed the delivery")

            tracker.onAccepted(wrapId, relay)
            runCurrent()
            assertTrue(waiting.isCompleted)
            tracker.destroy()
        }

    @Test
    fun aMessageStillAwaitedIsNotEvictedByScrollingALongChat() =
        runTest {
            // The draft of a sent DM is deleted when this wait completes. Rendering bubbles registers
            // an entry per message, so scrolling a long chat while a relay is down used to evict the
            // awaited one: its later OK then reached nothing and the draft was never deleted.
            val tracker = tracker()
            tracker.markSending(noteId) { }
            tracker.trackWrap(noteId, "1".repeat(64), wrapId, setOf(relay))
            tracker.markSent(noteId)

            val waiting = backgroundScope.launch { tracker.awaitFullyAccepted(noteId) }
            runCurrent()
            repeat(1_000) { tracker.deliveryFlow(it.toString().padStart(64, '0')) }

            tracker.onAccepted(wrapId, relay)
            runCurrent()
            assertTrue(waiting.isCompleted, "the awaited message was evicted and its OK was lost")

            // Once nothing waits on it, it is an ordinary entry again.
            repeat(1_000) { tracker.deliveryFlow(it.toString().padStart(64, '1')) }
            assertNull(tracker.currentFor(noteId))
            tracker.destroy()
        }

    @Test
    fun aMessageAcceptedWhileAnEarlierOneIsAwaitedIsStillCountedAfterScrolling() =
        runTest {
            // A text and its file: the file is accepted at once, the text waits for a slow relay, and
            // the user scrolls a long chat meanwhile. Held before they are sent, both stay tracked.
            val tracker = tracker()
            val fileId = "c".repeat(64)
            val fileWrap = "d".repeat(64)
            val hold = tracker.holdUntilAccepted(listOf(noteId, fileId))

            tracker.markSending(noteId) { }
            tracker.trackWrap(noteId, "1".repeat(64), wrapId, setOf(relay))
            tracker.markSent(noteId)
            tracker.markSending(fileId) { }
            tracker.trackWrap(fileId, "1".repeat(64), fileWrap, setOf(relay))
            tracker.markSent(fileId)
            tracker.onAccepted(fileWrap, relay)

            val waiting = backgroundScope.launch { hold.await() }
            runCurrent()
            repeat(1_000) { tracker.deliveryFlow(it.toString().padStart(64, '0')) }

            tracker.onAccepted(wrapId, relay)
            runCurrent()
            assertTrue(waiting.isCompleted, "the file was evicted while the text was awaited")

            hold.release()
            hold.release()
            repeat(1_000) { tracker.deliveryFlow(it.toString().padStart(64, '1')) }
            assertNull(tracker.currentFor(fileId))
            tracker.destroy()
        }

    @Test
    fun aFastRelayOkCannotCompleteAPartiallyRegisteredRecipientSet() =
        runTest {
            val tracker = tracker()
            val secondWrap = "c".repeat(64)
            val secondRelay = RelayUrlNormalizer.normalizeOrNull("wss://second.example.com")!!
            tracker.markSending(noteId) { }
            tracker.trackWrap(noteId, "1".repeat(64), wrapId, setOf(relay))

            // Account.broadcastPrivately registers and publishes one wrap at a time. A fast OK for
            // the first peer must not mark the whole send SENT while later peers are unregistered.
            tracker.onAccepted(wrapId, relay)
            val waiting = backgroundScope.launch { tracker.awaitFullyAccepted(noteId) }
            runCurrent()
            assertFalse(waiting.isCompleted, "the first peer's OK completed a recipient set that was still being built")
            assertEquals(ChatSendState.SENDING, tracker.currentFor(noteId)?.sendState)

            tracker.trackWrap(noteId, "2".repeat(64), secondWrap, setOf(secondRelay))
            tracker.markSent(noteId)
            runCurrent()
            assertFalse(waiting.isCompleted)

            tracker.onAccepted(secondWrap, secondRelay)
            runCurrent()
            assertTrue(waiting.isCompleted)
            tracker.destroy()
        }

    @Test
    fun anEarlyRejectionAlsoKeepsTheSendInRegistration() =
        runTest {
            val tracker = tracker()
            tracker.markSending(noteId) { }
            tracker.trackWrap(noteId, "1".repeat(64), wrapId, setOf(relay))

            tracker.onRejected(wrapId, relay, "rate-limited: slow down")
            assertEquals(ChatSendState.SENDING, tracker.currentFor(noteId)?.sendState)

            val waiting = backgroundScope.launch { tracker.awaitFullyAccepted(noteId) }
            tracker.onAccepted(wrapId, relay)
            runCurrent()
            assertFalse(waiting.isCompleted, "a rejection followed by an early OK bypassed final registration")
            tracker.destroy()
        }

    @Test
    fun destroy_dropsTheRetries() {
        val tracker = tracker()
        tracker.markSending(noteId) { }
        tracker.destroy()

        assertNull(tracker.retryFor(noteId))
    }
}
