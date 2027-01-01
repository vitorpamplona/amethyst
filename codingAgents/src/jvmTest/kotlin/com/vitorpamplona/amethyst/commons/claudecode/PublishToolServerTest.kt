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
package com.vitorpamplona.amethyst.commons.claudecode

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The agent's request to publish, against real workspaces. */
class PublishToolServerTest {
    private lateinit var tmp: File
    private lateinit var workspaces: AgentWorkspaces
    private val asked = mutableListOf<Pair<String, PublishRequest>>()
    private val opened = mutableListOf<Pair<String, PublishRequest>>()
    private val updated = mutableListOf<Pair<String, String>>()
    private val places = mutableListOf<PublishPlace?>()
    private var outcome: PublishOutcome = PublishOutcome.Opened("https://github.com/o/app/pull/7")

    private fun git(
        dir: File,
        vararg args: String,
    ): String {
        val result = GitWorkspace.run(dir, listOf("git", "-c", "user.email=t@t", "-c", "user.name=T") + args)
        assertEquals(0, result.code, result.output)
        return result.output
    }

    private fun remote(name: String): String {
        val bare = File(tmp, "remotes/$name.git").apply { mkdirs() }
        git(bare, "init", "--quiet", "--bare", "-b", "main")
        val seed = File(tmp, "seed-$name").apply { mkdirs() }
        git(seed, "init", "--quiet", "-b", "main")
        File(seed, "README.md").writeText("# $name\n")
        git(seed, "add", ".")
        git(seed, "commit", "--quiet", "-m", "init")
        git(bare, "fetch", "--quiet", seed.absolutePath, "main:main")
        return fileUrl(bare)
    }

    private fun tool(folder: File) =
        PublishToolServer(
            folder = folder,
            workspaceOf = { workspaces.of(it) },
            status = { workspaces.status(it) },
            request = { _, repo, request -> asked.add(repo.name to request) },
            open = { _, repo, request, via ->
                opened.add(repo.name to request)
                places.add(via)
                outcome
            },
            update = { _, repo, url ->
                updated.add(repo.name to url)
                PublishOutcome.Opened(url, updated = true)
            },
        )

    private fun args(vararg pairs: Pair<String, Any>) =
        JsonObject(
            pairs.associate { (k, v) -> k to if (v is Boolean) JsonPrimitive(v) else JsonPrimitive(v.toString()) },
        )

    @BeforeTest
    fun setUp() {
        tmp = Files.createTempDirectory("publish-tool").toFile()
        workspaces = AgentWorkspaces(File(tmp, "agents"))
    }

    @AfterTest
    fun tearDown() {
        tmp.deleteRecursively()
    }

    @Test
    fun committedWorkIsHandedToTheUserAsARequest() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app")), null, branch = "agent/p")
            val app = File(ws.dir, "app")
            val publish = tool(File(ws.dir))

            // Nothing committed yet: nothing to ask for.
            assertTrue(publish.call(PublishToolServer.REQUEST, args("title" to "Fix")).isError)
            File(app, "fix.txt").writeText("fixed\n")
            val uncommitted = publish.call(PublishToolServer.REQUEST, args("title" to "Fix"))
            assertTrue(uncommitted.isError)
            assertTrue(uncommitted.text.contains("not committed"))
            git(app, "add", ".")
            git(app, "commit", "--quiet", "-m", "fix")
            // A title is the least a pull request needs.
            assertTrue(publish.call(PublishToolServer.REQUEST, args("title" to " ")).isError)

            val done = publish.call(PublishToolServer.REQUEST, args("title" to "Fix the relay list", "body" to "Why and how", "draft" to true))
            assertFalse(done.isError, done.text)
            assertTrue(done.text.contains("Pull requests screen"))
            assertTrue(opened.isEmpty())
            val (repo, request) = asked.single()
            assertEquals("app", repo)
            assertEquals(Triple("Fix the relay list", "Why and how", true), Triple(request.title, request.body, request.draft))
        }

    @Test
    fun openingChecksTheWorkThenOpensAndGivesTheAgentTheLink() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app")), null, branch = "agent/n")
            val app = File(ws.dir, "app")
            val publish = tool(File(ws.dir))

            // The same checks as a request: nothing to open, then work not committed.
            assertTrue(publish.call(PublishToolServer.OPEN, args("title" to "Fix")).isError)
            File(app, "fix.txt").writeText("fixed\n")
            assertTrue(publish.call(PublishToolServer.OPEN, args("title" to "Fix")).text.contains("not committed"))
            assertTrue(opened.isEmpty())
            git(app, "add", ".")
            git(app, "commit", "--quiet", "-m", "fix")

            outcome = PublishOutcome.Opened("https://github.com/o/app/pull/7", notes = listOf("Consider a plural for wallet_count"))
            val done = publish.call(PublishToolServer.OPEN, args("title" to "Fix it", "body" to "Why"))
            assertFalse(done.isError, done.text)
            assertTrue(done.text.contains("https://github.com/o/app/pull/7"), done.text)
            assertTrue(done.text.contains("wallet_count"), done.text)
            // Not a draft unless asked, and nothing left waiting for the user.
            val (repo, request) = opened.single()
            assertEquals("app", repo)
            assertEquals(Triple("Fix it", "Why", false), Triple(request.title, request.body, request.draft))
            assertTrue(asked.isEmpty())
        }

    @Test
    fun aBlockedOpeningTellsTheAgentWhatToFix() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app")), null, branch = "agent/b")
            val app = File(ws.dir, "app")
            File(app, "fix.txt").writeText("fixed\n")
            git(app, "add", ".")
            git(app, "commit", "--quiet", "-m", "fix")
            outcome = PublishOutcome.Blocked("the repository's agent hooks", "BLOCKED: spotlessApply reformatted Kotlin files")
            val blocked = tool(File(ws.dir)).call(PublishToolServer.OPEN, args("title" to "Fix"))
            assertTrue(blocked.isError)
            assertTrue(blocked.text.contains("spotlessApply reformatted"), blocked.text)
            assertTrue(blocked.text.contains(PublishToolServer.OPEN), blocked.text)

            outcome = PublishOutcome.Blocked("gh pr create", "a pull request for branch agent/b already exists", pushed = true)
            val pushed = tool(File(ws.dir)).call(PublishToolServer.OPEN, args("title" to "Fix"))
            assertTrue(pushed.isError)
            assertTrue(pushed.text.startsWith("Pushed agent/b"), pushed.text)

            outcome = PublishOutcome.Blocked("gh", "The GitHub CLI (gh) is not installed on this computer", forUser = true)
            val forUser = tool(File(ws.dir)).call(PublishToolServer.OPEN, args("title" to "Fix"))
            assertTrue(forUser.isError)
            assertTrue(forUser.text.contains("for the user to sort out"), forUser.text)
        }

    @Test
    fun theBriefPointsAtEachClonesInstructionsTheAgentWontLoadItself() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app"), remote("lib"), remote("bare")), null, branch = "agent/i")
            File(ws.dir, "app/.claude").mkdirs()
            File(ws.dir, "app/.claude/CLAUDE.md").writeText("@../AGENTS.md\n")
            File(ws.dir, "app/AGENTS.md").writeText("rules\n")
            File(ws.dir, "lib/AGENTS.md").writeText("rules\n")
            // Claude Code loads app's CLAUDE.md (and the AGENTS.md it imports), not lib's lone AGENTS.md.
            assertEquals(
                "Each repository has its own instructions for agents, and they apply to your work there. Read them before you plan or change anything in that repository: lib/AGENTS.md.",
                ws.instructionsBrief(loadsClaudeMd = true),
            )
            // An agent that loads neither reads both.
            assertTrue(ws.instructionsBrief(loadsClaudeMd = false).orEmpty().contains("app/AGENTS.md, app/.claude/CLAUDE.md, lib/AGENTS.md"))
            assertTrue(ws.brief.endsWith(AgentWorkspace.VERIFY))
        }

    @Test
    fun withSeveralRepositoriesTheAgentSaysWhich() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app"), remote("lib")), null, branch = "agent/q")
            val lib = File(ws.dir, "lib")
            File(lib, "x.txt").writeText("x\n")
            git(lib, "add", ".")
            git(lib, "commit", "--quiet", "-m", "x")
            val publish = tool(File(ws.dir, "lib"))
            val which = publish.call(PublishToolServer.REQUEST, args("title" to "X"))
            assertTrue(which.isError)
            assertTrue(which.text.contains("app") && which.text.contains("lib"))
            assertFalse(publish.call(PublishToolServer.REQUEST, args("title" to "X", "repo" to "lib/")).isError)
            assertEquals("lib", asked.single().first)
        }

    @Test
    fun outsideAWorkstreamThereIsNothingToPublish() =
        runBlocking {
            val result = tool(tmp).call(PublishToolServer.REQUEST, args("title" to "X"))
            assertTrue(result.isError)
            assertTrue(asked.isEmpty())
        }

    @Test
    fun aRequestIsKeptWithItsWorkspaceUntilAnswered() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app")), null, branch = "agent/r")
            val request = PublishRequest("Title", "Body", draft = false, requestedAt = 5)
            workspaces.recordPublishRequest(ws.id, "app", request)
            assertEquals(mapOf("app" to request), workspaces.list().single().publishRequests)
            // Through a free and a restore too.
            val back = workspaces.restore(workspaces.free(workspaces.list().single()))
            assertEquals(mapOf("app" to request), back.publishRequests)
            workspaces.recordPublishRequest(ws.id, "app", null)
            assertTrue(
                workspaces
                    .list()
                    .single()
                    .publishRequests
                    .isEmpty(),
            )
            assertNull(workspaces.recordPublishRequest("gone", "app", request))
        }

    @Test
    fun whereItGoesIsHandedToTheAppAndANostrProposalIsWordedAsOne() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app")), null, branch = "agent/v")
            val app = File(ws.dir, "app")
            File(app, "fix.txt").writeText("fixed\n")
            git(app, "add", ".")
            git(app, "commit", "--quiet", "-m", "fix")
            val publish = tool(File(ws.dir))

            assertTrue(publish.call(PublishToolServer.OPEN, args("title" to "Fix", "via" to "gitlab")).isError)
            assertTrue(opened.isEmpty())

            outcome = PublishOutcome.Opened("nostr:nevent1abc", nostr = NostrProposalPublisher.ProposalRoute.SEND_PATCHES.words)
            val sent = publish.call(PublishToolServer.OPEN, args("title" to "Fix", "via" to "nostr"))
            assertFalse(sent.isError, sent.text)
            assertEquals(listOf<PublishPlace?>(PublishPlace.NOSTR), places)
            assertTrue(sent.text.contains("a patch series"), sent.text)
            assertTrue(sent.text.contains("Nostr proposal nostr:nevent1abc"), sent.text)
        }

    @Test
    fun anOpenNostrProposalTakesTheNewVersionAndRefusesAGitHubOne() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app")), null, branch = "agent/w")
            val app = File(ws.dir, "app")
            File(app, "more.txt").writeText("more\n")
            git(app, "add", ".")
            git(app, "commit", "--quiet", "-m", "more")
            workspaces.recordPullRequest(ws.id, "app", PullRequestInfo("nostr:nevent1abc", "OPEN", isDraft = false))
            // One branch, one proposal: a GitHub pull request beside it is refused.
            val other = tool(File(ws.dir)).call(PublishToolServer.OPEN, args("title" to "More", "via" to "github"))
            assertTrue(other.isError)
            assertTrue(other.text.contains("Nostr proposal"), other.text)
            assertTrue(updated.isEmpty())
            // Its own place, said or not, takes the new version.
            assertFalse(tool(File(ws.dir)).call(PublishToolServer.OPEN, args("title" to "More", "via" to "nostr")).isError)
            assertEquals(listOf("app" to "nostr:nevent1abc"), updated)
            assertTrue(opened.isEmpty())
        }

    @Test
    fun aRepositoryGoesWhereItWasClonedFromUnlessTheAgentSaysOtherwise() {
        val nostr = NostrRepoRef("a".repeat(64), "app", 30617)
        val gitHub = WorkspaceRepo("https://github.com/o/app.git", "app", "main", "agent/x")
        val grasp = WorkspaceRepo("https://relay.ngit.dev/npub1x/app.git", "app", "main", "agent/x")
        assertEquals(PublishPlace.GITHUB, PublishPlace.choose(gitHub, null, null).first)
        // On both: GitHub, where it was cloned from, unless the agent asks for Nostr.
        // On both, nothing is guessed: the agent says which, asking the user if they didn't.
        val (unsaid, ask) = PublishPlace.choose(gitHub, nostr, null)
        assertNull(unsaid)
        assertTrue(ask.orEmpty().contains("via \"nostr\""), ask)
        assertEquals(PublishPlace.GITHUB, PublishPlace.choose(gitHub, nostr, PublishPlace.GITHUB).first)
        assertEquals(PublishPlace.NOSTR, PublishPlace.choose(gitHub, nostr, PublishPlace.NOSTR).first)
        // Only on Nostr: never gh.
        assertEquals(PublishPlace.NOSTR, PublishPlace.choose(grasp, nostr, null).first)
        val (none, why) = PublishPlace.choose(grasp, nostr, PublishPlace.GITHUB)
        assertNull(none)
        assertTrue(why.orEmpty().contains("only on Nostr"), why)
        // No announcement names it: no Nostr proposal.
        assertNull(PublishPlace.choose(gitHub, null, PublishPlace.NOSTR).first)
    }

    @Test
    fun anOpenPullRequestTakesTheNewCommitsSoTheAgentIsNotAskedToRequestAnother() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app")), null, branch = "agent/o")
            val app = File(ws.dir, "app")
            File(app, "more.txt").writeText("more\n")
            git(app, "add", ".")
            git(app, "commit", "--quiet", "-m", "more")
            workspaces.recordPullRequest(ws.id, "app", PullRequestInfo("https://github.com/o/app/pull/4", "OPEN", isDraft = false))
            val refused = tool(File(ws.dir)).call(PublishToolServer.REQUEST, args("title" to "More"))
            assertTrue(refused.isError)
            assertTrue(refused.text.contains("https://github.com/o/app/pull/4"), refused.text)
            assertTrue(asked.isEmpty())
            // Asked to open it, the agent's new commits go to the open one instead, pushed by the app (a fork the agent can't reach included).
            val pushed = tool(File(ws.dir)).call(PublishToolServer.OPEN, args("title" to "More"))
            assertFalse(pushed.isError, pushed.text)
            assertTrue(pushed.text.startsWith("Pushed agent/o to its open pull request https://github.com/o/app/pull/4"), pushed.text)
            assertEquals(listOf("app" to "https://github.com/o/app/pull/4"), updated)
            assertTrue(opened.isEmpty())
            // Merged since: new work needs a new pull request, and the agent may ask for it.
            workspaces.recordPullRequest(ws.id, "app", PullRequestInfo("https://github.com/o/app/pull/4", "MERGED", isDraft = false))
            assertFalse(tool(File(ws.dir)).call(PublishToolServer.REQUEST, args("title" to "More")).isError)
            assertEquals("app", asked.single().first)
        }

    @Test
    fun aRequestWaitsUntilAPullRequestIsOpenOrOpenedAfterIt() {
        val request = PublishRequest("Next", requestedAt = 1_000)
        assertEquals(request, ClaudeCodeWorkspaceViewModel.pendingRequest(request, null))
        // An earlier pull request of the branch, merged or closed before the agent asked: still waiting.
        assertEquals(request, ClaudeCodeWorkspaceViewModel.pendingRequest(request, PullRequestInfo("u", "MERGED", isDraft = false, createdAt = 500)))
        assertEquals(request, ClaudeCodeWorkspaceViewModel.pendingRequest(request, PullRequestInfo("u", "CLOSED", isDraft = false)))
        // Answered: one is open, or one was opened after the request (and merged since).
        assertNull(ClaudeCodeWorkspaceViewModel.pendingRequest(request, PullRequestInfo("u", "OPEN", isDraft = false, createdAt = 500)))
        assertNull(ClaudeCodeWorkspaceViewModel.pendingRequest(request, PullRequestInfo("u", "MERGED", isDraft = false, createdAt = 2_000)))
        assertNull(ClaudeCodeWorkspaceViewModel.pendingRequest(null, null))
    }

    @Test
    fun aPullRequestsCreationTimeIsRead() {
        val pr = GitHubPullRequests.parseState("""{"url":"https://github.com/o/app/pull/1","state":"MERGED","isDraft":false,"createdAt":"2026-01-02T03:04:05Z"}""")
        assertEquals(
            java.time.Instant
                .parse("2026-01-02T03:04:05Z")
                .toEpochMilli(),
            pr?.createdAt,
        )
    }

    @Test
    fun askingForAnotherRepositoryNamesItAndHandsItToTheApp() =
        runBlocking {
            val ws = workspaces.create(listOf(remote("app")), null, branch = "agent/w")
            val asked = mutableListOf<String>()
            val cards = mutableListOf<ApprovalCard>()
            var yes = false
            val tools =
                WorkstreamToolServer(
                    File(ws.dir),
                    { workspaces.of(it) },
                    confirm = { _, _, card ->
                        cards.add(card)
                        yes
                    },
                ) { workspace, url ->
                    asked.add(url)
                    workspaces.addRepo(workspace, url)
                }
            val url = remote("lib")
            val args = JsonObject(mapOf("url" to JsonPrimitive(url)))
            // Without the user's yes, nothing is cloned.
            assertTrue(tools.call(WorkstreamToolServer.ADD_REPOSITORY, args).isError)
            assertEquals(ApprovalCard(listOf(CardText.Text(CardKey.WORKSTREAM_ADD_REPOSITORY, listOf(CardText.Verbatim(url))))), cards.single())
            assertTrue(asked.isEmpty())
            yes = true
            val added = tools.call(WorkstreamToolServer.ADD_REPOSITORY, args)
            assertFalse(added.isError, added.text)
            assertTrue(added.text.contains("lib/") && added.text.contains("After this turn"), added.text)
            assertEquals(listOf(url), asked)
            // A second time: refused by the workstream, said to the agent.
            val again = tools.call(WorkstreamToolServer.ADD_REPOSITORY, args)
            assertTrue(again.isError && again.text.contains("already"), again.text)
            assertTrue(tools.call(WorkstreamToolServer.ADD_REPOSITORY, JsonObject(emptyMap())).isError)
        }
}
