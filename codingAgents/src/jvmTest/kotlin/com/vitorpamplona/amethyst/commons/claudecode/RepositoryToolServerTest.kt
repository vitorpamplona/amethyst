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

import com.vitorpamplona.agents.HostToolResult
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What an agent may do to a GitHub repository with the user's yes, with a stand-in for `gh`. */
class RepositoryToolServerTest {
    private val realGh = GitHubPullRequests.runGh
    private val calls = Collections.synchronizedList(mutableListOf<List<String>>())
    private val cards = mutableListOf<ApprovalCard>()
    private val closed = mutableListOf<PullRequestInfo>()
    private var whileAsking: () -> Boolean = { true }

    private val head = "a".repeat(40)
    private val tip = "b".repeat(40)
    private val mainTip = "c".repeat(40)
    private var prHead = head
    private var prState = "OPEN"
    private var runStatus = "completed"
    private var pullsOf = mapOf<String, String>()
    private val refs = mutableMapOf("heads/main" to mainTip, "heads/old" to tip, "tags/v1" to tip)
    private var network = true

    private val tool =
        RepositoryToolServer(GitHubActions(gh = { File("gh") }, onClosed = { closed.add(it) }), NostrActions({ null })) { _, _, card ->
            cards.add(card)
            whileAsking()
        }

    init {
        GitHubPullRequests.runGh = { _, command, _ ->
            val args = command.drop(1)
            calls.add(args)
            if (network) answer(args) else GitWorkspace.Result(1, "dial tcp: no route to host")
        }
    }

    private fun answer(args: List<String>): GitWorkspace.Result {
        val path = args.getOrNull(1).orEmpty()
        return when {
            args.take(2) == listOf("pr", "view") -> ok("""{"state":"$prState","title":"Fix it","baseRefName":"main","headRefOid":"$prHead"}""")
            args.take(2) == listOf("issue", "view") -> ok("""{"title":"It crashes"}""")
            args.take(2) == listOf("pr", "list") -> ok(pullsOf[args[args.indexOf("open") + 1]].orEmpty())
            args.take(2) == listOf("run", "view") -> ok("""{"status":"$runStatus","workflowName":"CI","headBranch":"fix"}""")
            args[0] != "api" || "-X" in args -> ok("")
            path == "user" -> ok("me\n")
            path == "repos/o/app" && ".parent" in args.last() -> ok("""{"parent":null,"branch":"main"}""")
            path == "repos/me/app" && ".parent" in args.last() -> ok("""{"parent":"o/app","branch":"main"}""")
            path == "repos/o/app" -> ok("main\n")
            path.startsWith("repos/o/app/compare/") -> ok("""{"ahead_by":3}""")
            path.startsWith("repos/o/app/git/ref/") -> refs[path.removePrefix("repos/o/app/git/ref/")]?.let { ok("""{"sha":"$it"}""") } ?: GitWorkspace.Result(1, "gh: Not Found (HTTP 404)")
            path.startsWith("repos/o/app/commits/") -> commit(path.removePrefix("repos/o/app/commits/"))
            else -> GitWorkspace.Result(1, "gh: Not Found (HTTP 404)")
        }
    }

    private fun commit(ref: String) = (refs[ref] ?: refs["heads/$ref"] ?: ref.takeIf { it.length == 40 })?.let { ok("$it\n") } ?: GitWorkspace.Result(1, "gh: Not Found (HTTP 404)")

    private fun ok(output: String) = GitWorkspace.Result(0, output)

    @AfterTest
    fun tearDown() {
        GitHubPullRequests.runGh = realGh
    }

    private fun call(
        name: String,
        arguments: String,
    ): HostToolResult = runBlocking { tool.call(name, Json.parseToJsonElement(arguments).jsonObject) }

    private val reads = setOf("view", "list")

    /** What changed something: all but the reads. */
    private fun changes() = calls.filter { it[1] !in reads && !(it[0] == "api" && "-X" !in it) }

    private fun card(key: CardKey) =
        cards
            .last()
            .lines
            .filterIsInstance<CardText.Text>()
            .any { it.key == key }

    private val pull = "https://github.com/o/app/pull/7"

    /** One valid call of each GitHub tool, and what `gh` is told once the user says yes. */
    private val each =
        listOf(
            Triple(RepositoryToolServer.CLOSE, """{"pull_request":"$pull","comment":"superseded"}""", listOf("pr", "close", pull, "--comment=superseded")),
            Triple(
                RepositoryToolServer.REVIEW,
                """{"pull_request":"$pull","verdict":"approve","body":"@lgtm"}""",
                listOf("api", "-X", "POST", "repos/o/app/pulls/7/reviews", "-f", "commit_id=$head", "-f", "event=APPROVE", "-f", "body=@lgtm"),
            ),
            Triple(RepositoryToolServer.COMMENT, """{"pull_request":"$pull","body":"-looks good"}""", listOf("pr", "comment", pull, "--body=-looks good")),
            Triple(
                RepositoryToolServer.COMMENT,
                """{"pull_request":"https://github.com/o/app/issues/3/","body":"on it"}""",
                listOf("issue", "comment", "https://github.com/o/app/issues/3", "--body=on it"),
            ),
            Triple(RepositoryToolServer.CHANGE_BASE, """{"pull_request":"$pull","base":"release"}""", listOf("pr", "edit", pull, "--base", "release")),
            Triple(RepositoryToolServer.RUN_CI, """{"action":"rerun_failed","run":"https://github.com/o/app/actions/runs/9/job/1"}""", listOf("run", "rerun", "9", "--failed", "-R", "o/app")),
            Triple(
                RepositoryToolServer.RUN_CI,
                """{"action":"start","repository":"o/app","workflow":"ci.yml","inputs":{"deep":"yes"}}""",
                listOf("workflow", "run", "ci.yml", "-R", "o/app", "--ref", "main", "-f", "deep=yes"),
            ),
            Triple(
                RepositoryToolServer.RELEASE,
                """{"repository":"o/app","tag":"v2","notes":"-n","draft":true}""",
                listOf("release", "create", "v2", "-R", "o/app", "--target=$mainTip", "--title=v2", "--notes=-n", "--draft"),
            ),
            Triple(RepositoryToolServer.RELEASE, """{"repository":"o/app","tag":"v1"}""", listOf("release", "create", "v1", "-R", "o/app", "--verify-tag", "--title=v1", "--notes=")),
            Triple(
                RepositoryToolServer.TAG,
                """{"repository":"https://github.com/o/app.git","tag":"v2","target":"main"}""",
                listOf("api", "-X", "POST", "repos/o/app/git/refs", "-f", "ref=refs/tags/v2", "-f", "sha=$mainTip"),
            ),
            Triple(RepositoryToolServer.DELETE_BRANCH, """{"repository":"o/app","branch":"old"}""", listOf("api", "-X", "DELETE", "repos/o/app/git/refs/heads/old")),
            Triple(RepositoryToolServer.CREATE, """{"repository":"o/new"}""", listOf("repo", "create", "o/new", "--private")),
            Triple(RepositoryToolServer.FORK, """{"repository":"o/app"}""", listOf("repo", "fork", "o/app", "--clone=false")),
            Triple(RepositoryToolServer.SYNC_FORK, """{"repository":"me/app"}""", listOf("repo", "sync", "me/app", "--branch", "main")),
        )

    @Test
    fun eachIsDoneOnceTheUserSaysYesAndOnlyThen() {
        each.forEach { (name, arguments, expected) ->
            calls.clear()
            cards.clear()
            whileAsking = { false }
            val declined = call(name, arguments)
            assertContains(declined.text, "did not approve")
            assertTrue(changes().isEmpty(), "$name: ${changes()}")
            whileAsking = {
                assertTrue(changes().isEmpty(), "$name changed something before the answer")
                true
            }
            val done = call(name, arguments)
            assertFalse(done.isError, "$name: ${done.text}")
            assertEquals(listOf(expected), changes())
            assertEquals(2, cards.size)
        }
        assertEquals("CLOSED", closed.single().state)
    }

    @Test
    fun aCommentOnANostrProposalNeverReachesGh() {
        // Signed with the user's Amethyst account: with none signed in, nothing is sent anywhere.
        val refused = call(RepositoryToolServer.COMMENT, """{"pull_request":"nostr:nevent1qqswcz7nh058hcfry0w5aknyuzh6h6e822z29mu808h4u6zvwpy5uzg2ewre9","body":"hi"}""")
        assertTrue(refused.isError, refused.text)
        assertTrue(calls.isEmpty(), "$calls")
        assertTrue(cards.isEmpty())
    }

    @Test
    fun whatMovedWhileTheUserDecidedIsNotTouched() {
        whileAsking = {
            prHead = tip
            refs["heads/old"] = mainTip
            refs["tags/v1"] = mainTip
            refs["tags/v2"] = tip
            true
        }
        listOf(
            RepositoryToolServer.REVIEW to """{"pull_request":"$pull","verdict":"approve"}""",
            RepositoryToolServer.DELETE_BRANCH to """{"repository":"o/app","branch":"old"}""",
            RepositoryToolServer.RELEASE to """{"repository":"o/app","tag":"v1"}""",
            RepositoryToolServer.RELEASE to """{"repository":"o/app","tag":"v2"}""",
        ).forEach { (name, arguments) ->
            prHead = head
            refs.putAll(mapOf("heads/old" to tip, "tags/v1" to tip))
            refs.remove("tags/v2")
            val refused = call(name, arguments)
            assertTrue(refused.isError, "$name: ${refused.text}")
            assertContains(refused.text, "while the user was deciding")
        }
        assertEquals(4, cards.size)
        assertTrue(changes().isEmpty(), "${changes()}")
    }

    @Test
    fun aBranchThatMattersIsNotDeleted() {
        fun delete(branch: String) = call(RepositoryToolServer.DELETE_BRANCH, """{"repository":"o/app","branch":"$branch"}""")
        assertContains(delete("main").text, "default branch")
        assertContains(delete("refs/heads/main").text, "default branch")
        assertContains(delete("nothere").text, "no branch")
        listOf("--head", "--base").forEach {
            pullsOf = mapOf(it to "$pull\n")
            assertContains(delete("old").text, pull)
        }
        assertTrue(cards.isEmpty())
        // Opened while the user was deciding.
        pullsOf = emptyMap()
        whileAsking = {
            pullsOf = mapOf("--head" to "$pull\n")
            true
        }
        assertContains(delete("old").text, pull)
        assertTrue(changes().isEmpty())
        cards.clear()
        pullsOf = emptyMap()
        whileAsking = { true }
        assertFalse(delete("old").isError)
        assertEquals(phrase(CardKey.REPOSITORY_UNMERGED, verbatim("main"), verbatim("3")), cards.single().lines[1])
    }

    @Test
    fun theCardSaysWhatIsPublished() {
        call(RepositoryToolServer.RELEASE, """{"repository":"o/app","tag":"v2","notes":"The notes","draft":true,"prerelease":true}""")
        assertTrue(card(CardKey.REPOSITORY_RELEASE_DRAFT) && card(CardKey.REPOSITORY_RELEASE_PRERELEASE))
        assertTrue(quoted("The notes") in cards.last().lines)
        call(RepositoryToolServer.CREATE, """{"repository":"o/new","public":true}""")
        assertTrue(card(CardKey.REPOSITORY_CREATE_PUBLIC))
        call(RepositoryToolServer.CREATE, """{"repository":"o/new"}""")
        assertTrue(card(CardKey.REPOSITORY_CREATE_PRIVATE))
    }

    @Test
    fun whatCannotBeDoneIsNotAsked() {
        assertContains(call(RepositoryToolServer.RUN_CI, """{"action":"cancel","run":"https://github.com/o/app/actions/runs/9"}""").text, "over")
        runStatus = "in_progress"
        assertContains(call(RepositoryToolServer.RUN_CI, """{"action":"rerun","run":"https://github.com/o/app/actions/runs/9"}""").text, "still going")
        assertContains(call(RepositoryToolServer.TAG, """{"repository":"o/app","tag":"v1","target":"main"}""").text, "exists already")
        assertContains(call(RepositoryToolServer.RELEASE, """{"repository":"o/app","tag":"v1","target":"main"}""").text, "exists already")
        assertContains(call(RepositoryToolServer.SYNC_FORK, """{"repository":"o/app"}""").text, "not a fork")
        assertContains(call(RepositoryToolServer.REVIEW, """{"pull_request":"$pull","verdict":"comment"}""").text, "body")
        prState = "MERGED"
        assertContains(call(RepositoryToolServer.CLOSE, """{"pull_request":"$pull"}""").text, "merged")
        assertTrue(cards.isEmpty())
        assertTrue(changes().isEmpty())
    }

    /** A tag GitHub couldn't be asked about is not one that doesn't exist. */
    @Test
    fun aNetworkFailureIsNotAnAnswer() {
        network = false
        each.filter { it.first != RepositoryToolServer.CREATE }.forEach { (name, arguments, _) -> assertTrue(call(name, arguments).isError, name) }
        assertTrue(cards.isEmpty())
    }

    @Test
    fun onlyWhatEachFieldMayHoldReachesGh() {
        listOf("", "--force", "a b", "../main", "a..b", "x;y", "a?b", "a#b", "x.lock", "a//b", "a/.b").forEach {
            assertTrue(call(RepositoryToolServer.DELETE_BRANCH, """{"repository":"o/app","branch":"$it"}""").isError, it)
            assertTrue(call(RepositoryToolServer.TAG, """{"repository":"o/app","tag":"$it","target":"main"}""").isError, it)
        }
        listOf("app", "--x/app", "o/app/x", "o/..", "o/...git", "https://evil.example/o/app").forEach {
            assertTrue(call(RepositoryToolServer.CREATE, """{"repository":"$it"}""").isError, it)
        }
        listOf(
            RepositoryToolServer.RUN_CI to """{"action":"delete","run":"https://github.com/o/app/actions/runs/9"}""",
            RepositoryToolServer.RUN_CI to """{"action":"start","repository":"o/app","workflow":"--json"}""",
            RepositoryToolServer.RUN_CI to """{"action":"start","repository":"o/app","workflow":"ci.yml","ref":"main","inputs":{"--ref":"x"}}""",
            RepositoryToolServer.FORK to """{"repository":"o/app","organization":"--x"}""",
            RepositoryToolServer.CREATE to """{"repository":"o/new","public":"yes"}""",
            RepositoryToolServer.CLOSE to """{"pull_request":"--admin"}""",
            "nothing" to "{}",
        ).forEach { (name, arguments) -> assertTrue(call(name, arguments).isError, arguments) }
        assertTrue(changes().isEmpty(), "${changes()}")
        assertTrue(cards.isEmpty())
    }
}
