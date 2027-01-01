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
package com.vitorpamplona.amethyst.cli.commands

import com.vitorpamplona.amethyst.cli.AmyProcess
import com.vitorpamplona.amethyst.cli.BunkerRig
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a Buzz runner leaves behind when it is stopped (SIGTERM: `kill`, a service manager) or its command fails. */
class BuzzRunnerStopTest {
    private val rig = BunkerRig()
    private val relay by lazy { rig.relay() }
    private val repo = File(rig.home, "repo")
    private val pids = File(rig.home, "pids")

    /** Works until it is stopped, with a child of its own. Both write their process id down. */
    private val hangs = "sleep 60 & echo $! >> \"${pids.path}\"; echo $$ >> \"${pids.path}\"; wait"

    @BeforeTest
    fun setUp() {
        assumeTrue(File("/bin/sh").exists())
        repo.mkdirs()
        git("init", "-q", "-b", "main")
        git("-c", "user.name=t", "-c", "user.email=t@e.st", "commit", "-q", "--allow-empty", "-m", "one")
        listOf("alice", "bot").forEach { rig.run("init", account = it) }
    }

    @AfterTest
    fun cleanUp() {
        // What a failed test left running or checked out.
        started().forEach { it.destroyForcibly() }
        if (repo.exists()) worktrees().forEach { git("worktree", "remove", "--force", it) }
        rig.close()
    }

    @Test
    fun aStoppedAgentEndsItsCommandAndRemovesTheWorktree() {
        rig.run("buzz", "job", "request", relay, "work", "--agent", pubkey("bot"))
        val agent = rig.start("buzz", "agent", "serve", relay, "--exec", hangs, "--worktree", repo.path, "--poll", "1", account = "bot")
        awaitCommand(agent)
        assertEquals(1, worktrees().size)

        agent.interrupt()

        assertCommandStopped()
        assertEquals(emptyList(), worktrees())
        // Nobody picks a stopped job up again.
        assertEquals("", git("branch", "--list", "claude/*"))
    }

    @Test
    fun aStoppedWorkflowRunnerEndsItsCommandAndRemovesTheWorktree() {
        val run = trigger()
        val runner = runner("--exec", "echo half > work; $hangs")
        awaitCommand(runner)
        assertEquals(1, worktrees().size)

        runner.interrupt()

        assertCommandStopped()
        assertEquals(emptyList(), worktrees())
        assertEquals("half", savedWork(run))
    }

    /** The next runner picks the run up again, and ships what is in its worktree. */
    @Test
    fun aStoppedWorkflowRunnerKeepsTheWorkThatWaitsForApproval() {
        val run = trigger()
        val runner = runner("--exec", "echo done > work")
        runner.awaitThat("the gate", 60_000) { state(run) == "awaiting_approval" }

        runner.interrupt()

        assertTrue(File(worktrees().single(), "work").exists())
    }

    @Test
    fun aRunStoppedWhileItShipsIsShippedByTheNextRunner() {
        val run = trigger()
        runner("--exec", "echo done > work", "--once").exit()
        rig.run("buzz", "workflow", "approve", relay, run)
        val runner = runner("--exec", "true", "--on-approve", hangs)
        awaitCommand(runner)

        runner.interrupt()

        assertCommandStopped()
        assertEquals(1, worktrees().size)
        runner("--exec", "true", "--on-approve", "cat work", "--once").exit()
        assertEquals("completed", state(run))
        assertEquals(emptyList(), worktrees())
    }

    /** A terminal sends its Ctrl-C to the command as well, which may end before the runner hears of it: stopped, not failed. */
    @Test
    fun aCtrlCWhileARunShipsDoesNotFailTheRun() {
        val run = trigger()
        runner("--exec", "echo done > work", "--once").exit()
        rig.run("buzz", "workflow", "approve", relay, run)
        val runner = runner("--exec", "true", "--on-approve", "echo $$ >> \"${pids.path}\"; exec sleep 60")
        awaitCommand(runner, processes = 1)

        val command = stillRunning().single()
        val amy = command.parent().get()
        assertEquals(0, ProcessBuilder("kill", "-INT", "${command.pid()}", "${amy.pid()}").start().waitFor())
        runner.exit()

        assertEquals("approved", state(run))
        assertEquals(1, worktrees().size)
    }

    @Test
    fun anAgentStoppedWhileItChecksOutLeavesNothing() {
        rig.run("buzz", "job", "request", relay, "work", "--agent", pubkey("bot"))
        checkoutsAreSlow()
        val agent = rig.start("buzz", "agent", "serve", relay, "--exec", "true", "--worktree", repo.path, "--poll", "1", account = "bot")
        awaitCheckout(agent)

        agent.interrupt()

        assertEquals(emptyList(), worktrees())
        assertEquals("", git("branch", "--list", "claude/*"))
    }

    @Test
    fun aWorkflowRunnerStoppedWhileItChecksOutLeavesNoWorktree() {
        trigger()
        checkoutsAreSlow()
        val runner = runner("--exec", "true")
        awaitCheckout(runner)

        runner.interrupt()

        assertEquals(emptyList(), worktrees())
    }

    /** An agent commits when it is done, so what it had written by then is committed for it: also where a hook would refuse it. */
    @Test
    fun aFailedRunLeavesItsWorkOnItsBranchAndNoWorktree() {
        hook("pre-commit", "exit 1")
        val run = trigger()
        runner("--exec", "echo half > work; exit 3", "--once").exit()
        assertEquals("failed", state(run))
        assertEquals(emptyList(), worktrees())
        assertEquals("half", savedWork(run))
    }

    private fun savedWork(run: String) = git("show", "claude/run-${run.take(12)}:work")

    private fun pubkey(account: String) = rig.run("whoami", account = account)["hex"].asText()

    private fun trigger() = rig.run("buzz", "workflow", "trigger", relay, "build", "--task", "work", "--channel", CHANNEL)["run_id"].asText()

    private fun state(run: String) = rig.run("buzz", "workflow", "show", relay, run)["state"].asText()

    private fun runner(vararg argv: String) = rig.start("buzz", "workflow", "run", relay, "--channel", CHANNEL, "--approver", pubkey("alice"), "--worktree", repo.path, "--poll", "1", *argv, account = "bot")

    private val checkingOut = File(rig.home, "checking-out")

    private fun checkoutsAreSlow() = hook("post-checkout", "touch \"${checkingOut.path}\"\nsleep 2")

    private fun hook(
        name: String,
        script: String,
    ) = File(repo, ".git/hooks/$name").run {
        parentFile.mkdirs()
        writeText("#!/bin/sh\n$script\n")
        assertTrue(setExecutable(true))
    }

    private fun awaitCheckout(amy: AmyProcess) = amy.awaitThat("checkout", 60_000) { !amy.isAlive || checkingOut.exists() }

    /** What it had in the background is the system's to clear away by then, which may take a moment. */
    private fun assertCommandStopped() {
        val end = System.nanoTime() + 5_000_000_000
        while (stillRunning().isNotEmpty() && System.nanoTime() < end) Thread.sleep(20)
        assertEquals(emptyList(), stillRunning())
    }

    private fun awaitCommand(
        amy: AmyProcess,
        processes: Int = 2,
    ) {
        amy.awaitThat("running command", 60_000) { !amy.isAlive || stillRunning().size == processes }
        assertEquals(processes, stillRunning().size, amy.log())
    }

    private fun started(): List<ProcessHandle> = if (pids.exists()) pids.readLines().mapNotNull { pid -> pid.toLongOrNull()?.let { ProcessHandle.of(it).orElse(null) } } else emptyList()

    private fun stillRunning() = started().filter { it.isAlive }

    /** The checkouts of [repo] other than itself. */
    private fun worktrees() =
        git("worktree", "list", "--porcelain")
            .lines()
            .filter { it.startsWith("worktree ") }
            .drop(1)
            .map { it.removePrefix("worktree ") }

    private fun git(vararg args: String): String {
        val process = ProcessBuilder("git", *args).directory(repo).redirectErrorStream(true).start()
        val said = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), said)
        return said.trim()
    }

    private companion object {
        const val CHANNEL = "3f2504e0-4f89-41d3-9a0c-0305e82c3301"
    }
}
