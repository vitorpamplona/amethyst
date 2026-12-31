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
package com.vitorpamplona.amethyst.commons.nip34Git.local

import com.sun.net.httpserver.HttpServer
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The working-copy helpers against the machine's own git, in throwaway repositories. */
class LocalGitRepositoryTest {
    private val scratch: File = Files.createTempDirectory("amethyst-local-git").toFile()
    private val git = LocalGit()
    private val owner = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"

    @AfterTest
    fun cleanUp() {
        letReadOnlyFilesGo(scratch)
        assertTrue(scratch.deleteRecursively())
    }

    private fun repository(name: String = "app"): LocalGitRepository {
        val dir = File(scratch, name)
        assertTrue(dir.mkdirs())
        val repository = LocalGitRepository.init(git, dir, "main")
        run(dir, "config", "user.name", "Test")
        run(dir, "config", "user.email", "test@example.com")
        run(dir, "config", "commit.gpgsign", "false")
        run(dir, "config", "tag.gpgsign", "false")
        // On by default in Git for Windows, which then changes the files these tests compare.
        run(dir, "config", "core.autocrlf", "false")
        return repository
    }

    private fun run(
        dir: File,
        vararg args: String,
    ): String =
        git
            .run(dir, *args)
            .orThrow(args.first())
            .stdout
            .trim()

    private fun commit(
        repository: LocalGitRepository,
        file: String,
        text: String,
        message: String = "change $file",
    ): String {
        File(repository.dir, file).writeText(text)
        run(repository.dir, "add", "--", file)
        run(repository.dir, "commit", "-q", "-m", message)
        return assertNotNull(repository.commitOf("HEAD"))
    }

    private fun state(vararg refs: Pair<String, String>) = GitRepositoryStateEvent("0".repeat(64), owner, 1, arrayOf(arrayOf("d", "app")) + refs.map { arrayOf(it.first, it.second) }, "", "")

    private fun announcement(
        identifier: String = "app",
        name: String = "App",
    ) = GitRepositoryEvent("0".repeat(64), owner, 1, arrayOf(arrayOf("d", identifier), arrayOf("name", name), arrayOf("relays", "wss://grasp.one")), "", "")

    private fun patchOf(
        repository: LocalGitRepository,
        commit: String,
    ) = git.run(repository.dir, "format-patch", "-1", "--stdout", commit).orThrow("format-patch").stdout

    // --- the runner

    /** A git hook that calls amy hands down GIT_DIR, which would send every command to the hook's repository. */
    @Test
    fun anInheritedRepositoryIsForgotten() {
        val environment = mutableMapOf("GIT_DIR" to "/x", "GIT_WORK_TREE" to "/x", "GIT_INDEX_FILE" to "/x", "GIT_AUTHOR_NAME" to "Me", "PATH" to "/bin")
        environment.forgetInheritedGitRepository()
        assertEquals(setOf("GIT_AUTHOR_NAME", "PATH"), environment.keys)
    }

    @Test
    fun gitDoesNotSeeTheHiddenVariables() {
        val repository = repository()
        // Not HOME, PATH or anything else Git for Windows sets for itself.
        val name = listOf("USERNAME", "JAVA_HOME", "LOGNAME", "USER", "HOME").first { it in System.getenv() }
        run(repository.dir, "config", "alias.variables", "!env")

        fun names(git: LocalGit) =
            git
                .run(repository.dir, "variables")
                .orThrow("env")
                .stdout
                .lines()
                .map { it.substringBefore('=') }
        assertTrue(name in names(git))
        assertTrue(name !in names(LocalGit(hidden = setOf(name))))
    }

    @Test
    fun aMissingGitSaysSo() {
        val thrown = runCatching { LocalGit("no-such-git-here").run(scratch, "status") }.exceptionOrNull()
        assertTrue(thrown is GitMissingException, thrown.toString())
    }

    @Test
    fun aServerThatMayNotBeReachedStartsNoGit() {
        val held = LocalGit("no-such-git-here", mayReach = { false })
        listOf("https://evil.example/app.git", "ext::sh -c id", "file:///etc").forEach { url ->
            val output = held.run(scratch, listOf("fetch", "--", url), GitNetwork(url), null)
            assertFalse(output.ok)
            assertTrue(output.reason().startsWith("refusing"), output.reason())
        }
    }

    @Test
    fun warningsStayOutOfTheOutput() {
        val repository = repository()
        val output = git.run(repository.dir, "rev-parse", "--verify", "nope")
        assertFalse(output.ok)
        assertEquals("", output.stdout)
        assertTrue(output.stderr.isNotBlank())
    }

    // --- refs

    @Test
    fun naksBookkeepingIsNotPublished() {
        val repository = repository()
        val tip = commit(repository, "a", "1")
        run(repository.dir, "update-ref", "refs/heads/nip34/state/main", tip)
        run(repository.dir, "tag", "-a", "v1", "-m", "one")
        assertEquals(listOf("refs/heads/main", "refs/tags/v1"), repository.publishableRefs().map { it.name })
    }

    @Test
    fun aSignedTipIsRecordedOnlyWhenItsCommitIsHere() {
        val repository = repository()
        val tip = commit(repository, "a", "1")
        val missing = "9".repeat(40)
        val signed = repository.recordSigned(state("refs/heads/main" to tip, "refs/heads/next" to missing, "refs/heads/--evil" to tip, "refs/heads/../../x" to tip))
        assertEquals(listOf("main" to true, "next" to false), signed.branches.take(2).map { it.name to it.present })
        assertEquals(tip, repository.commitOf("nostr-state/main"))
        assertNull(repository.commitOf("nostr-state/next"))
        assertFalse(File(repository.dir, ".git/x").exists())

        // A branch the maintainers dropped goes.
        repository.recordSigned(state("refs/heads/other" to tip))
        assertNull(repository.commitOf("nostr-state/main"))
        assertEquals(tip, repository.commitOf("nostr-state/other"))
    }

    @Test
    fun onlySignedTagsReachTheTags() {
        val repository = repository()
        val one = commit(repository, "a", "1")
        val two = commit(repository, "a", "2")
        val server = GitManagedRemote("nip34/grasp/one", "https://one/app.git")
        repository.addRemote(server)
        // What a fetch leaves: the server's tags in their own place.
        run(repository.dir, "update-ref", "refs/nostr-server-tags/${server.name}/v1", one)
        run(repository.dir, "update-ref", "refs/nostr-server-tags/${server.name}/evil", two)
        run(repository.dir, "tag", "mine", one)

        val signed = repository.recordSigned(state("refs/tags/v1" to one, "refs/tags/mine" to two, "refs/tags/gone" to "9".repeat(40)))
        assertEquals(mapOf("v1" to "CREATED", "mine" to "KEPT_LOCAL", "gone" to "MISSING"), signed.tags.associate { it.name to it.outcome.name })
        assertEquals(listOf("evil"), signed.unsignedTags)
        assertEquals(listOf("mine", "v1"), run(repository.dir, "tag").lines())
        assertEquals(one, repository.commitOf("refs/tags/mine"))

        assertEquals(
            "REPLACED",
            repository
                .recordSigned(state("refs/tags/mine" to two), force = true)
                .tags
                .single()
                .outcome.name,
        )
        assertEquals(two, repository.commitOf("refs/tags/mine"))
    }

    /** A relay that didn't answer looks the same as a repository without a state: neither says a branch was dropped. */
    @Test
    fun withoutAStateNothingRecordedIsDropped() {
        val repository = repository()
        val tip = commit(repository, "a", "1")
        repository.recordSigned(state("refs/heads/main" to tip, "refs/heads/dev" to tip))
        repository.recordSigned(null)
        assertEquals(tip, repository.commitOf("nostr-state/main"))
        assertEquals(tip, repository.commitOf("nostr-state/dev"))
    }

    /** Releases are named with dots, and each cost a git process on every fetch. */
    @Test
    fun manyTagsTakeAFewCommands() {
        val repository = repository()
        val tip = commit(repository, "a", "1")
        var commands = 0
        val counting =
            LocalGitRepository(
                { dir, args, network, input ->
                    commands++
                    git.run(dir, args, network, input)
                },
                repository.dir,
            )
        val tags = state(*Array(200) { "refs/tags/v1.$it.0" to tip })
        assertEquals(setOf("CREATED"), counting.recordSigned(tags).tags.mapTo(HashSet()) { it.outcome.name })
        assertEquals(setOf("CURRENT"), counting.recordSigned(tags).tags.mapTo(HashSet()) { it.outcome.name })
        assertTrue(commands < 20, "$commands commands")
    }

    @Test
    fun namesGitRefusesStayRefused() {
        val repository = repository()
        val tip = commit(repository, "a", "1")
        val bad = listOf("a..b", "a.", ".a", "a.lock", "b.lock/c", "a//b", "a b", "a~1", "x.")
        val signed = repository.recordSigned(state(*bad.map { "refs/tags/$it" to tip }.toTypedArray(), "refs/tags/v1.0" to tip))
        assertEquals(bad.map { it to "INVALID" } + ("v1.0" to "CREATED"), signed.tags.map { it.name to it.outcome.name })
        assertEquals("v1.0", run(repository.dir, "tag"))
    }

    /** A name from an event may be as long as the event. */
    @Test
    fun aVeryLongNameIsJudgedToo() {
        val repository = repository()
        val tip = commit(repository, "a", "1")
        repository.recordSigned(state("refs/tags/v1.0" to tip, "refs/tags/" + "a/".repeat(30_000) + "a" to tip))
        assertEquals("v1.0", run(repository.dir, "tag"))
    }

    // --- fetching

    /** Takes connections and never answers. */
    private fun <T> withSilentServer(work: (GitManagedRemote) -> T): T = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).use { work(GitManagedRemote("nip34/grasp/silent", "http://127.0.0.1:${it.localPort}/app.git")) }

    /** [source] over git's plain-file HTTP. */
    private fun <T> withServerOf(
        source: LocalGitRepository,
        work: (GitManagedRemote) -> T,
    ): T {
        run(source.dir, "update-server-info")
        val root = File(source.dir, ".git")
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/app.git/") { exchange ->
            val file = File(root, exchange.requestURI.path.removePrefix("/app.git/"))
            val bytes = if (file.isFile) file.readBytes() else null
            exchange.sendResponseHeaders(if (bytes == null) 404 else 200, bytes?.size?.toLong()?.takeIf { it > 0 } ?: -1)
            if (bytes != null) exchange.responseBody.write(bytes)
            exchange.close()
        }
        server.start()
        return try {
            work(GitManagedRemote("nip34/grasp/live", "http://127.0.0.1:${server.address.port}/app.git"))
        } finally {
            server.stop(0)
        }
    }

    private val direct = LocalGit(direct = true)

    @Test
    fun aSilentServerDoesNotHoldUpAClone() {
        val source = repository("source")
        val tip = commit(source, "a", "1")
        val target = LocalGitRepository(direct, repository("target").dir)
        withServerOf(source) { live ->
            withSilentServer { silent ->
                val began = System.nanoTime()
                val fetched = runBlocking { target.fetchAll(listOf(silent, live), patience = GitPatience(tryNextMillis = 300, giveUpMillis = 60_000)) }
                assertEquals(listOf(silent.name, live.name), fetched.map { it.remote.name })
                assertNotNull(fetched[0].error)
                assertNull(fetched[1].error)
                assertEquals(tip, target.commitOf("refs/remotes/${live.name}/main"))
                assertTrue(System.nanoTime() - began < 20_000_000_000)
            }
        }
    }

    @Test
    fun aServerThatNeverSaysAnythingIsGivenUpOn() {
        val target = LocalGitRepository(direct, repository("target").dir)
        commit(repository("other"), "a", "1")
        withSilentServer { silent ->
            val fetched = runBlocking { target.fetchAll(listOf(silent), patience = GitPatience(tryNextMillis = 100, giveUpMillis = 1_000)) }
            assertEquals("sent nothing for 1s", fetched.single().error)
        }
    }

    /** Windows deletes no folder a program still runs in, so whoever cleans up after a fetch needs git gone, not going. */
    @Test
    fun aGitGivenUpOnIsGoneWhenTheFetchReturns() {
        val target = LocalGitRepository(direct, repository("target").dir)
        val before = ProcessHandle.current().descendants().toList()
        val started = ConcurrentHashMap.newKeySet<ProcessHandle>()
        withSilentServer { silent ->
            runBlocking(Dispatchers.IO) {
                val watching =
                    launch {
                        while (true) {
                            ProcessHandle.current().descendants().forEach { started += it }
                            delay(5)
                        }
                    }
                // More than once: a killed git is often, not always, still there right after.
                repeat(3) {
                    target.fetchAll(listOf(silent), patience = GitPatience(tryNextMillis = 100, giveUpMillis = 500))
                    assertEquals(emptyList(), (started - before.toSet()).filter { it.isAlive })
                }
                watching.cancel()
            }
        }
        assertTrue(started.isNotEmpty())
    }

    /** The first server that works is enough: the next one isn't bothered. */
    @Test
    fun aServerThatAnswersIsTheOnlyOneAsked() {
        val source = repository("source")
        commit(source, "a", "1")
        val target = LocalGitRepository(direct, repository("target").dir)
        withServerOf(source) { live ->
            withSilentServer { silent ->
                val first = runBlocking { target.fetchFirst(listOf(live, silent)) }
                assertEquals(listOf(live), first.tried.map { it.remote })
                assertEquals(listOf(silent), first.untried)
            }
        }
    }

    @Test
    fun aRewriteToAnotherTransportIsNamed() {
        val repository = repository()
        run(repository.dir, "config", "url.ssh://git@127.0.0.1/.insteadOf", "http://127.0.0.1:1/")
        val output = runBlocking { LocalGitRepository(direct, repository.dir).fetch(GitManagedRemote("nip34/grasp/x", "http://127.0.0.1:1/app.git")) }
        assertFalse(output.ok)
        assertTrue("url.ssh://git@127.0.0.1/.insteadOf=http://127.0.0.1:1/" in output.reason(), output.reason())
        assertTrue("over ssh" in output.reason(), output.reason())
    }

    // --- branches

    @Test
    fun theUsersPullSettingsChooseTheStrategy() {
        val repository = repository()
        // Git for Windows ships with pull.rebase=false: a setting like any other.
        val shipped = listOf("pull.rebase", "pull.ff").any { git.run(repository.dir, "config", "--get", it).ok }
        if (!shipped) assertNull(repository.configuredStrategy("main"))
        run(repository.dir, "config", "pull.ff", "only")
        assertEquals(LocalGitRepository.Strategy.FF_ONLY, repository.configuredStrategy("main"))
        run(repository.dir, "config", "pull.rebase", "true")
        assertEquals(LocalGitRepository.Strategy.REBASE, repository.configuredStrategy("main"))
        run(repository.dir, "config", "branch.main.rebase", "false")
        run(repository.dir, "config", "--unset", "pull.ff")
        assertEquals(LocalGitRepository.Strategy.MERGE, repository.configuredStrategy("main"))
    }

    @Test
    fun aConflictIsLeftInTheFiles() {
        val repository = repository()
        commit(repository, "a", "base\n")
        run(repository.dir, "checkout", "-q", "-b", "theirs")
        val theirs = commit(repository, "a", "theirs\n")
        run(repository.dir, "checkout", "-q", "main")
        val mine = commit(repository, "a", "mine\n")
        assertEquals(1 to 1, repository.aheadBehind("HEAD", theirs))
        assertFalse(repository.integrate(theirs, LocalGitRepository.Strategy.FF_ONLY).ok)
        assertFalse(repository.integrate(theirs, LocalGitRepository.Strategy.MERGE).ok)
        assertEquals(listOf("a"), repository.conflictedFiles())
        assertEquals("merge", repository.unfinished())
        assertEquals(mine, repository.commitOf("HEAD"))

        run(repository.dir, "merge", "--abort")
        assertNull(repository.unfinished())
        assertFalse(repository.integrate(theirs, LocalGitRepository.Strategy.REBASE).ok)
        assertEquals("rebase", repository.unfinished())
        run(repository.dir, "rebase", "--abort")
        assertFalse(git.run(repository.dir, "cherry-pick", theirs).ok)
        assertEquals("cherry-pick", repository.unfinished())
    }

    // --- the checkout's name

    @Test
    fun aCheckoutRemembersItsRepository() {
        val repository = repository()
        val checkout = LocalGitCheckout(git)
        assertNull(checkout.find(repository.dir))
        assertNull(checkout.write(repository.dir, announcement()))
        val found = assertNotNull(checkout.find(repository.dir))
        assertEquals(GitCheckoutName.Source.CONFIG, found.source)
        assertEquals("30617:$owner:app", found.name.address?.toValue())
        // nak's file is there and git doesn't see it.
        assertTrue(File(repository.dir, "nip34.json").isFile)
        assertEquals("", run(repository.dir, "status", "--porcelain"))
        assertEquals(emptySet(), checkout.nakDifferences(repository.dir, announcement())?.keys)
        assertEquals(setOf("name"), checkout.nakDifferences(repository.dir, announcement(name = "Other"))?.keys)

        // Another repository's announcement leaves it alone.
        assertEquals("30617:$owner:app", checkout.write(repository.dir, announcement("fork"))?.toValue())
        assertEquals(
            "30617:$owner:app",
            checkout
                .find(repository.dir)
                ?.name
                ?.address
                ?.toValue(),
        )
    }

    @Test
    fun naksFileNamesTheRepositoryUnlessTheRepositoryCarriesIt() {
        val repository = repository()
        File(repository.dir, "nip34.json").writeText("""{"identifier":"app","owner":"$owner","grasp-servers":["grasp.one"],"extra":1}""")
        val checkout = LocalGitCheckout(git)
        val found = assertNotNull(checkout.find(repository.dir))
        assertEquals(GitCheckoutName.Source.NAK_FILE, found.source)
        assertEquals(listOf("wss://grasp.one/"), found.name.relays.map { it.url })

        // Tracked, it is the project's word, and could send the user's issues anywhere.
        run(repository.dir, "add", "nip34.json")
        assertNull(checkout.find(repository.dir))
    }

    @Test
    fun aNostrRemoteNamesTheRepository() {
        val repository = repository()
        run(repository.dir, "remote", "add", "origin", "nostr://$owner/grasp.one/app")
        val found = assertNotNull(LocalGitCheckout(git).find(repository.dir))
        assertEquals(GitCheckoutName.Source.REMOTE, found.source)
        assertEquals("30617:$owner:app", found.name.address?.toValue())
    }

    @Test
    fun aLinkedWorktreeHidesNaksFileToo() {
        val repository = repository()
        commit(repository, "a", "1")
        val worktree = File(scratch, "linked")
        run(repository.dir, "worktree", "add", "-q", worktree.path, "-b", "other")
        assertNull(LocalGitCheckout(git).write(worktree, announcement()))
        assertEquals("", run(worktree, "status", "--porcelain"))
    }

    // --- patches

    @Test
    fun aPatchAppliesAfterItsContextMoved() {
        val source = repository("source")
        val lines = (1..20).map { "line $it" }
        commit(source, "a", lines.joinToString("\n", postfix = "\n"))
        val patch = patchOf(source, commit(source, "a", (lines.take(10) + "new" + lines.drop(10)).joinToString("\n", postfix = "\n")))
        run(source.dir, "reset", "-q", "--hard", "HEAD~1")
        // The lines around it changed since, which `git apply` alone refuses.
        commit(source, "a", lines.joinToString("\n", postfix = "\n") { if (it == "line 8") "changed" else it })

        val patches = LocalGitPatches(git, source.dir)
        val trial = patches.tryOut(listOf(patch))
        assertTrue(trial.applies)
        assertTrue(trial.threeWay)
        assertFalse(trial.clean)
        assertFalse(source.isDirty())

        val applied = patches.apply(listOf(patch))
        assertTrue(applied.ok, applied.output)
        assertEquals(listOf(source.commitOf("HEAD")), applied.commits)
    }

    @Test
    fun aConflictIsUndoneUnlessKept() {
        val repository = repository()
        commit(repository, "a", "base\n")
        val patch = patchOf(repository, commit(repository, "a", "theirs\n"))
        run(repository.dir, "reset", "-q", "--hard", "HEAD~1")
        val mine = commit(repository, "a", "mine\n")
        File(repository.dir, "notes").writeText("untracked")
        val patches = LocalGitPatches(git, repository.dir)

        val trial = patches.tryOut(listOf(patch))
        assertFalse(trial.applies)
        assertEquals(listOf("a"), trial.conflicts)

        val undone = patches.apply(listOf(patch))
        assertFalse(undone.ok)
        assertEquals(listOf("a"), undone.conflicts)
        assertFalse(undone.sessionOpen)
        assertFalse(patches.isSessionOpen())
        assertEquals(mine, repository.commitOf("HEAD"))
        assertEquals("mine\n", File(repository.dir, "a").readText())
        assertEquals("untracked", File(repository.dir, "notes").readText())

        val kept = patches.apply(listOf(patch), keepSession = true)
        assertTrue(kept.sessionOpen)
        assertTrue(patches.isSessionOpen())
        File(repository.dir, "a").writeText("both\n")
        run(repository.dir, "add", "a")
        run(repository.dir, "am", "--continue")
        assertFalse(patches.isSessionOpen())
    }

    @Test
    fun aPatchReachesARepositoryWithoutCommits() {
        val source = repository("source")
        val patch = patchOf(source, commit(source, "a", "1\n"))
        val empty = repository("empty")
        val patches = LocalGitPatches(git, empty.dir)
        assertTrue(patches.tryOut(listOf(patch)).clean)
        assertEquals(1, patches.apply(listOf(patch)).commits.size)
    }

    /** Patches are anyone's to publish: one that writes outside the checkout or into .git must not. */
    @Test
    fun aPatchCannotLeaveTheCheckout() {
        val repository = repository()
        commit(repository, "a", "1\n")
        listOf("../escaped", ".git/hooks/post-commit").forEach { path ->
            val patch =
                """
                From ${"1".repeat(40)} Mon Sep 17 00:00:00 2001
                From: X <x@example.com>
                Date: Mon, 1 Jan 2024 00:00:00 +0000
                Subject: [PATCH] x

                ---
                diff --git a/$path b/$path
                new file mode 100755
                index 0000000..e69de29
                --- /dev/null
                +++ b/$path
                @@ -0,0 +1 @@
                +evil
                """.trimIndent() + "\n"
            val patches = LocalGitPatches(git, repository.dir)
            assertFalse(patches.tryOut(listOf(patch)).applies, path)
            assertFalse(patches.apply(listOf(patch)).ok, path)
            assertFalse(File(repository.dir, path).exists(), path)
            assertFalse(patches.isSessionOpen())
        }
    }
}
