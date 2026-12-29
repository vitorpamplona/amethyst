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
package com.vitorpamplona.amethyst.commons.cartridges

import com.vitorpamplona.amethyst.commons.model.preferences.AppPreferenceStores
import com.vitorpamplona.kiko.player.KikoPlayer
import com.vitorpamplona.kiko.player.KikoPlayerHost
import com.vitorpamplona.kiko.player.KikoSaveStore
import okio.Path.Companion.toPath
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Saves outlive a killed app: a separate JVM plays a game that saves, is killed with SIGKILL
 * (no shutdown hooks, no flush), and the next one must read the save back through `dget`.
 * How soon a save is written is kiko-player's own test, on virtual time: here a kill waits for the
 * write to reach the disk, so a busy machine cannot make the test flaky.
 *
 * "Reached the disk" is the game's own word for it: the child prints `saved` once the app's store
 * returned from the write (DataStore has renamed the new file into place by then). This test never
 * opens the save file while a game runs. It used to poll it, and on Windows a read handle without
 * delete sharing makes DataStore's rename over the file fail: the game's write threw, kiko's writer
 * stopped, and the save never landed (the Windows CI failures "dget(0) is 1, expected 2").
 */
class CartSaveKillTest {
    @get:Rule
    val folder = TemporaryFolder()

    // Killed after each test even when an assertion fails first, so no game outlives the test.
    private val games = ArrayList<Game>()

    @After
    fun killGames() = games.forEach { it.kill() }

    private fun play(mode: String) = Game(folder.root, mode).also { games.add(it) }

    @Test
    fun aCheckpointSurvivesAKillRightAfterIt() {
        // Two lives: the second saves over a save the first left behind a kill. Each life is a JVM.
        for (life in 0 until 2) {
            val game = play("checkpoint")
            assertEquals("loaded $life", game.waitFor { it.startsWith("loaded") })
            // A player who swipes the app away as soon as the checkpoint is on disk.
            assertEquals("saved ${life + 1}", game.waitFor { it.startsWith("saved") || it.startsWith("save failed") })
            game.kill()
        }
        val last = play("checkpoint")
        assertEquals("loaded 2", last.waitFor { it.startsWith("loaded") })
        last.kill()
    }

    @Test
    fun aGameThatSavesEveryFrameKeepsAWholeSave() {
        val game = play("everyframe")
        assertEquals("loaded 0", game.waitFor { it.startsWith("loaded") })
        // Two saves, so the kill lands on a game that is overwriting one. Waiting for a frame instead
        // killed it before its first write was done on a slow machine (the Windows CI "reloaded 0").
        game.nextSave()
        val saved = game.nextSave()
        game.kill()

        val next = play("everyframe")
        val loaded = next.waitFor { it.startsWith("loaded") }.removePrefix("loaded ").toInt()
        next.kill()
        // That save or a later one, whole: the game keeps playing while the kill lands, and a kill in the
        // middle of a write leaves the previous one.
        assertTrue("reloaded $loaded after saving $saved", loaded >= saved)
    }

    /** One run of [CartSaveKillChild] in its own process. */
    private class Game(
        root: File,
        mode: String,
    ) {
        private val process =
            ProcessBuilder(
                File(System.getProperty("java.home"), "bin/java").path,
                "-cp",
                System.getProperty("java.class.path"),
                CartSaveKillChild::class.java.name,
                root.path,
                mode,
            ).redirectErrorStream(true).start()
        private val lines = process.inputStream.bufferedReader()

        fun waitFor(match: (String) -> Boolean): String {
            while (true) {
                val line = lines.readLine() ?: error("the game exited before printing what was expected")
                if (match(line)) return line
            }
        }

        /** The value of the next save to reach the disk. */
        fun nextSave(): Int {
            val line = waitFor { it.startsWith("saved") || it.startsWith("save failed") }
            return line.removePrefix("saved ").toIntOrNull() ?: error(line)
        }

        fun kill() {
            process.destroyForcibly()
            process.waitFor(10, TimeUnit.SECONDS)
        }
    }
}

/** A game that saves, run the way the app runs it: a [KikoPlayer] over the app's DataStore file. */
object CartSaveKillChild {
    /** The `cartdata` id both carts save under. */
    private const val SAVE_ID = "killtest"

    private val CARTS =
        mapOf(
            // Saves once, like a game reaching a checkpoint or a high score.
            "checkpoint" to
                """
                cartdata("killtest")
                printh("loaded " .. dget(0))
                n = 0
                function _update()
                  n += 1
                  if (n == 30) dset(0, dget(0) + 1) printh("checkpoint")
                end
                """,
            // Saves its progress every frame.
            "everyframe" to
                """
                cartdata("killtest")
                printh("loaded " .. dget(0))
                n = dget(0)
                function _update()
                  n += 1
                  dset(0, n)
                  printh("frame " .. n)
                end
                """,
        )

    @JvmStatic
    fun main(args: Array<String>) {
        val stores = AppPreferenceStores(rootFilesDir = { args[0].toPath() })
        val host =
            object : KikoPlayerHost {
                override fun log(message: String) {
                    println(message)
                    System.out.flush()
                }
            }
        val code = CARTS.getValue(args[1]).trimIndent()
        val store = stores.cartSaveStore().forCart { "test-cart" }
        // Tells the test when a write is on disk, so it never has to open the file to find out.
        val saves =
            object : KikoSaveStore {
                override suspend fun loadAll() = store.loadAll()

                override suspend fun save(saves: Map<String, IntArray>) {
                    try {
                        store.save(saves)
                    } catch (e: Throwable) {
                        host.log("save failed: $e")
                        throw e
                    }
                    saves[SAVE_ID]?.let { host.log("saved ${it[0] shr 16}") }
                }
            }
        val player =
            KikoPlayer(
                source = { "__lua__\n$code\n".encodeToByteArray() },
                saves = saves,
                host = host,
                openAudio = { null },
            )
        player.resume()
        // The game's thread is a daemon: this one keeps the process up until the test kills it.
        while (true) Thread.sleep(1000)
    }
}
