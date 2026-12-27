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

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.amethyst.cli.commands.CordnMessageCommands
import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.geode.KtorRelay
import com.vitorpamplona.geode.RelayEngine
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `amy cordn` between two accounts, through a coordinator on a relay of this process: what one
 * writes the other reads back, through the same verbs a script would use. Loopback only.
 */
class CordnLiveTest {
    private lateinit var engine: RelayEngine
    private lateinit var relay: KtorRelay
    private lateinit var coordinator: CordnTestCoordinator

    @BeforeTest
    fun setup() {
        engine = RelayEngine(url = "ws://127.0.0.1:7791/".normalizeRelayUrl())
        relay = KtorRelay(engine, host = "127.0.0.1", port = 0).start()
        coordinator = CordnTestCoordinator(relay.url)
    }

    @AfterTest
    fun teardown() {
        coordinator.close()
        relay.stop(gracePeriodMillis = 0, timeoutMillis = 1_000)
        engine.close()
    }

    private fun run(
        who: String,
        vararg argv: String,
    ): CliResult = amy("--secret-backend", "plaintext", "--json", "--account", who, *argv)

    private fun ok(
        who: String,
        vararg argv: String,
    ): JsonNode {
        val r = run(who, *argv)
        assertEquals(0, r.exit, "$who: amy ${argv.joinToString(" ")} → ${r.stdout} ${r.stderr}")
        return JsonNode.parse(r.stdoutLines.last())
    }

    private fun refused(
        code: String,
        who: String,
        vararg argv: String,
    ) {
        val r = run(who, *argv)
        assertTrue(r.exit != 0, "$who: amy ${argv.joinToString(" ")} went through: ${r.stdout}")
        assertContains(r.stderr, "\"error\":\"$code\"")
    }

    private fun account(who: String): String {
        val pubKey = ok(who, "init")["hex"].asText()
        ok(who, "cordn", "coordinator", "add", "--coordinator", coordinator.pubKey, "--relay", relay.url)
        return pubKey
    }

    private fun ids(rows: JsonNode) = rows.map { it["id"].asText() }

    /** alice's group with bob in it: the three ids a test needs. */
    private inner class LunchRoom {
        val alice = account("alice")
        val bob = account("bob")
        val gid: String

        init {
            ok("bob", "cordn", "keypackage", "publish")
            gid = ok("alice", "cordn", "group", "create", "--name", "Lunch", "--admin", alice, "--invite", bob)["gid"].asText()
            ok("bob", "cordn", "join", "--gid", gid)
        }
    }

    @Test
    fun aCoordinatorIsFoundRelabelledAndPurged() =
        withSharedAmyHome {
            ok("alice", "init")
            val found = ok("alice", "cordn", "coordinator", "discover", "--relay", relay.url)["coordinators"]
            assertEquals(listOf(coordinator.pubKey), found.map { it["coordinator"].asText() })
            assertFalse(found[0]["known"].asBoolean())

            ok("alice", "cordn", "coordinator", "add", "--coordinator", coordinator.pubKey, "--relay", relay.url)
            assertTrue(ok("alice", "cordn", "coordinator", "info")["reachable"].asBoolean())
            ok("alice", "cordn", "coordinator", "relabel", "--coordinator", coordinator.pubKey, "--label", "Home")
            assertEquals("Home", ok("alice", "cordn", "coordinator", "list")["coordinators"][0]["label"].asText())

            ok("alice", "cordn", "group", "create", "--name", "Alone")
            refused("confirm", "alice", "cordn", "coordinator", "purge", "--coordinator", coordinator.pubKey)
            assertTrue(ok("alice", "cordn", "coordinator", "purge", "--coordinator", coordinator.pubKey, "--yes")["deleted"].asBoolean())
            ok("alice", "cordn", "coordinator", "add", "--coordinator", coordinator.pubKey, "--relay", relay.url)
            assertEquals(0, ok("alice", "cordn", "group", "list")["groups"].size())
        }

    @Test
    fun keyPackagesAreToppedUpCheckedAndWithdrawn() =
        withSharedAmyHome {
            val alice = account("alice")
            val bob = account("bob")
            assertEquals(5, ok("alice", "cordn", "keypackage", "maintain")["published"].size())
            assertEquals(0, ok("alice", "cordn", "keypackage", "maintain")["published"].size())

            // Exit 1 when someone cannot be invited, so a script can branch on it.
            val checked = run("bob", "cordn", "keypackage", "check", "--pubkey", "$alice,$bob")
            assertEquals(1, checked.exit)
            assertEquals(listOf(true, false), JsonNode.parse(checked.stdoutLines.last())["people"].map { it["can_be_invited"].asBoolean() })

            assertEquals(0, ok("alice", "cordn", "keypackage", "withdraw", "--orphans")["removed"].size())
            ok("alice", "cordn", "keypackage", "withdraw", "--all")
            assertEquals(0, ok("alice", "cordn", "keypackage", "list")["on_coordinator"].size())
        }

    @Test
    fun aRoomReadsBackAsItLooksNow() =
        withSharedAmyHome {
            val room = LunchRoom()
            val hello = ok("alice", "cordn", "send", "--text", "hello")["id"].asText()
            val typo = ok("alice", "cordn", "send", "--text", "se you")["id"].asText()
            val gone = ok("alice", "cordn", "send", "--text", "oops")["id"].asText()
            ok("alice", "cordn", "send", "--edit", typo, "--text", "see you")
            ok("alice", "cordn", "send", "--delete", gone)
            ok("alice", "cordn", "send", "--pin", hello)

            assertTrue(ok("bob", "cordn", "fetch")["drained"].asBoolean())
            assertEquals(3, ok("bob", "cordn", "group", "list")["groups"][0]["unread"].asInt())
            // The target's author and kind come from the message stored here.
            ok("bob", "cordn", "send", "--react-to", hello, "--text", "+")
            ok("alice", "cordn", "fetch")

            val rows = ok("alice", "cordn", "messages")["messages"]
            assertEquals(listOf(hello, typo, gone), ids(rows))
            assertEquals("see you", rows[1]["content"].asText())
            assertTrue(rows[1]["edited"].asBoolean())
            assertTrue(rows[2]["deleted"].asBoolean())
            assertTrue(rows[0]["pinned"].asBoolean())
            assertEquals(listOf(room.bob), rows[0]["reactions"]["+"].map { it.asText() })
            assertTrue(ok("alice", "cordn", "messages", "--raw")["messages"].size() > rows.size())

            ok("bob", "cordn", "read", "--gid", room.gid)
            assertEquals(0, ok("bob", "cordn", "messages", "--unread")["messages"].size())
            refused("bad_args", "bob", "cordn", "send", "--reply-to", "f".repeat(64), "--text", "hi")
        }

    @Test
    fun aGroupIsEditedByItsAdminOnly() =
        withSharedAmyHome {
            val room = LunchRoom()
            ok("alice", "cordn", "group", "edit", "--about", "every friday")
            ok("bob", "cordn", "fetch")
            val seen = ok("bob", "cordn", "group", "info")
            assertEquals("Lunch", seen["name"].asText())
            assertEquals("every friday", seen["about"].asText())
            refused("not_admin", "bob", "cordn", "group", "edit", "--name", "Mine")

            refused("confirm", "alice", "cordn", "group", "remove-member", "--pubkey", room.bob)
            assertEquals(listOf(room.alice), ok("alice", "cordn", "group", "remove-member", "--pubkey", room.bob, "--yes")["members"].map { it.asText() })
        }

    @Test
    fun askingThroughARefIsAnsweredByAnAdmin() =
        withSharedAmyHome {
            val alice = account("alice")
            val bob = ok("bob", "init")["hex"].asText()
            val group = ok("alice", "cordn", "group", "create", "--name", "Open", "--admin", alice)

            // The ref names the coordinator, so bob needs no `coordinator add` first.
            assertTrue(ok("bob", "cordn", "request", "--ref", group["ref"].asText())["coordinator_added"].asBoolean())
            assertEquals(listOf(bob), ok("alice", "cordn", "requests", "list")["requests"].map { it["pubkey"].asText() })
            ok("alice", "cordn", "requests", "accept", "--pubkey", bob)
            assertEquals(listOf(group["gid"].asText()), ok("bob", "cordn", "welcomes")["pending"].map { it["gid"].asText() })
            ok("bob", "cordn", "join", "--all")
            assertEquals(2, ok("bob", "cordn", "group", "list", "--all-coordinators")["by_coordinator"][0]["groups"][0]["members"].asInt())
        }

    @Test
    fun aWatchPrintsWhatArrivesAndKeepsIt() =
        withSharedAmyHome {
            LunchRoom()
            val hello = ok("alice", "cordn", "send", "--text", "hello")["id"].asText()
            assertEquals(listOf(hello), ids(ok("bob", "cordn", "watch", "--timeout", "4")["messages"]))
            assertEquals(listOf(hello), ids(ok("bob", "cordn", "messages")["messages"]))
        }

    /** A watch lets go of the account's groups now and then: each message still prints once. */
    @Test
    fun aWatchInSlicesPrintsAMessageOnce() {
        val slice = CordnMessageCommands.watchSliceMs
        CordnMessageCommands.watchSliceMs = 1_000
        try {
            withSharedAmyHome {
                LunchRoom()
                val hello = ok("alice", "cordn", "send", "--text", "hello")["id"].asText()
                coordinator.holdsStreams = true
                val before = coordinator.streams
                assertEquals(listOf(hello), ids(ok("bob", "cordn", "watch", "--timeout", "5")["messages"]))
                assertTrue(coordinator.streams - before > 1, "the watch took one slice")
                assertEquals(0, ok("bob", "cordn", "fetch")["messages"].size())
            }
        } finally {
            CordnMessageCommands.watchSliceMs = slice
        }
    }

    @Test
    fun aDeclinedRequestIsRetired() =
        withSharedAmyHome {
            val alice = account("alice")
            val bob = account("bob")
            val gid = ok("alice", "cordn", "group", "create", "--name", "Closed", "--admin", alice)["gid"].asText()
            ok("bob", "cordn", "request", "--gid", gid)
            ok("alice", "cordn", "requests", "decline", "--pubkey", bob)
            assertEquals(0, ok("alice", "cordn", "requests", "list")["requests"].size())
            assertEquals(0, ok("bob", "cordn", "welcomes")["pending"].size())
        }

    @Test
    fun aPollIsCountedAndAVoteReplaced() =
        withSharedAmyHome {
            LunchRoom()
            val poll = ok("alice", "cordn", "poll", "create", "--question", "Where?", "--options", "Pizza,Sushi")["id"].asText()
            ok("bob", "cordn", "fetch")
            ok("bob", "cordn", "vote", "--id", poll, "--option", "0")
            ok("bob", "cordn", "vote", "--id", poll, "--option", "1")
            refused("bad_args", "bob", "cordn", "vote", "--id", poll, "--option", "7")
            ok("alice", "cordn", "fetch")
            val counted = ok("alice", "cordn", "poll", "show", "--id", poll)
            assertEquals(listOf(0, 1), counted["options"].map { it["votes"].asInt() })
        }

    @Test
    fun anEventIsAnswered() =
        withSharedAmyHome {
            val room = LunchRoom()
            val tags = """[["d","lunch-1"],["title","Friday lunch"],["start","2030-01-04"]]"""
            val event = ok("alice", "cordn", "send", "--kind", "31922", "--tags", tags, "--text", "come")["id"].asText()
            ok("bob", "cordn", "fetch")
            assertEquals("Friday lunch", ok("bob", "cordn", "calendar", "list")["events"][0]["title"].asText())
            ok("bob", "cordn", "rsvp", "--id", event, "--status", "accepted")
            ok("alice", "cordn", "fetch")
            assertEquals(listOf(room.bob), ok("alice", "cordn", "calendar", "list")["events"][0]["going"].map { it.asText() })
        }

    @Test
    fun aPhotoLosesItsLocationOnTheWay() =
        withSharedAmyHome { home ->
            Blobs().use { blobs ->
                LunchRoom()
                val photo = File(home, "photo.jpg").apply { writeBytes(photoWithLocation()) }
                val sent = ok("alice", "cordn", "send", "--attach", photo.path, "--blossom", blobs.url, "--alt", "us")["id"].asText()
                ok("bob", "cordn", "fetch")
                val out = File(home, "got.jpg")
                ok("bob", "cordn", "media", "get", "--id", sent, "--out", out.path)
                assertFalse(LOCATION in out.readText(Charsets.ISO_8859_1), "the photo still says where it was taken")
                assertTrue(blobs.stored.values.none { it.contentEquals(out.readBytes()) }, "the server holds the photo in the clear")

                val kept = ok("alice", "cordn", "send", "--attach", photo.path, "--blossom", blobs.url, "--keep-metadata")["id"].asText()
                ok("bob", "cordn", "fetch")
                ok("bob", "cordn", "media", "get", "--id", kept, "--out", out.path)
                assertTrue(out.readBytes().contentEquals(photo.readBytes()))
            }
        }

    @Test
    fun aBackupOpensInAnEmptyHome() =
        withSharedAmyHome { home ->
            val room = LunchRoom()
            val hello = ok("alice", "cordn", "send", "--text", "hello")["id"].asText()
            val password = File(home, "password").apply { writeText("correct horse battery\n") }
            val backup = File(home, "cordn.backup")
            assertEquals(1, ok("alice", "cordn", "backup", "export", "--out", backup.path, "--password-file", password.path)["groups"].asInt())

            // The original home is gone; its backup brings the group back, history and membership.
            ok("alice", "cordn", "coordinator", "purge", "--coordinator", coordinator.pubKey, "--yes")
            refused("confirm", "alice", "cordn", "backup", "import", backup.path, "--password-file", password.path)
            ok("alice", "cordn", "backup", "import", backup.path, "--password-file", password.path, "--yes")
            assertEquals(listOf(hello), ids(ok("alice", "cordn", "messages")["messages"]))
            ok("alice", "cordn", "send", "--text", "back")
            assertEquals(listOf("hello", "back"), ok("bob", "cordn", "fetch")["messages"].map { it["content"].asText() })
            assertEquals(room.gid, ok("alice", "cordn", "group", "list")["groups"][0]["gid"].asText())
        }

    /** A Blossom server that keeps what it is given. */
    private class Blobs : AutoCloseable {
        val stored = ConcurrentHashMap<String, ByteArray>()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val url = "http://127.0.0.1:${server.address.port}"

        init {
            server.createContext("/") { it.use(::answer) }
            server.start()
        }

        private fun answer(exchange: HttpExchange) {
            if (exchange.requestMethod == "PUT") {
                val bytes = exchange.requestBody.readBytes()
                val hash = sha256(bytes).toHexKey()
                stored[hash] = bytes
                val body = """{"url":"$url/$hash","sha256":"$hash","size":${bytes.size},"type":"application/octet-stream","uploaded":1}""".encodeToByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.write(body)
                return
            }
            val blob =
                stored[
                    exchange.requestURI.path
                        .removePrefix("/")
                        .substringBefore("."),
                ]
            when {
                blob == null -> {
                    exchange.sendResponseHeaders(404, -1)
                }

                exchange.requestMethod == "HEAD" -> {
                    exchange.sendResponseHeaders(200, -1)
                }

                else -> {
                    exchange.sendResponseHeaders(200, blob.size.toLong())
                    exchange.responseBody.write(blob)
                }
            }
        }

        override fun close() = server.stop(0)
    }

    /** A JPEG with an EXIF segment right after its start, where cameras write it. */
    private fun photoWithLocation(): ByteArray {
        val jpeg = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "jpg", it) }.toByteArray()
        val exif = "Exif\u0000\u0000$LOCATION".encodeToByteArray()
        val length = exif.size + 2
        val segment = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + exif
        return jpeg.copyOfRange(0, 2) + segment + jpeg.copyOfRange(2, jpeg.size)
    }

    private companion object {
        const val LOCATION = "GPS 51.5007N 0.1246W"
    }
}
