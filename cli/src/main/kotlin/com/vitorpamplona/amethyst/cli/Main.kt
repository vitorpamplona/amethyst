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

import com.vitorpamplona.amethyst.cli.commands.AccountCommands
import com.vitorpamplona.amethyst.cli.commands.AdminCommand
import com.vitorpamplona.amethyst.cli.commands.AgentCommands
import com.vitorpamplona.amethyst.cli.commands.AliasCommands
import com.vitorpamplona.amethyst.cli.commands.AppRecommendationCommand
import com.vitorpamplona.amethyst.cli.commands.ArticleCommands
import com.vitorpamplona.amethyst.cli.commands.AwaitCommands
import com.vitorpamplona.amethyst.cli.commands.BadgeCommands
import com.vitorpamplona.amethyst.cli.commands.BlossomCommands
import com.vitorpamplona.amethyst.cli.commands.Bolt12Commands
import com.vitorpamplona.amethyst.cli.commands.BunkerCommand
import com.vitorpamplona.amethyst.cli.commands.BuzzCommands
import com.vitorpamplona.amethyst.cli.commands.CalendarCommands
import com.vitorpamplona.amethyst.cli.commands.CatallaxCommands
import com.vitorpamplona.amethyst.cli.commands.ChatCommands
import com.vitorpamplona.amethyst.cli.commands.ChessCommands
import com.vitorpamplona.amethyst.cli.commands.ClassifiedCommand
import com.vitorpamplona.amethyst.cli.commands.CommunityCommands
import com.vitorpamplona.amethyst.cli.commands.ConcordCommands
import com.vitorpamplona.amethyst.cli.commands.CordnCommands
import com.vitorpamplona.amethyst.cli.commands.CountCommand
import com.vitorpamplona.amethyst.cli.commands.CreateCommand
import com.vitorpamplona.amethyst.cli.commands.CurlCommand
import com.vitorpamplona.amethyst.cli.commands.CustomFeedCommand
import com.vitorpamplona.amethyst.cli.commands.CyberspaceCommands
import com.vitorpamplona.amethyst.cli.commands.DebitCommands
import com.vitorpamplona.amethyst.cli.commands.DecodeCommand
import com.vitorpamplona.amethyst.cli.commands.DecryptCommand
import com.vitorpamplona.amethyst.cli.commands.DeleteCommand
import com.vitorpamplona.amethyst.cli.commands.DmCommands
import com.vitorpamplona.amethyst.cli.commands.DraftCommands
import com.vitorpamplona.amethyst.cli.commands.DvmCommand
import com.vitorpamplona.amethyst.cli.commands.EditCommand
import com.vitorpamplona.amethyst.cli.commands.EmojiCommands
import com.vitorpamplona.amethyst.cli.commands.EncodeCommand
import com.vitorpamplona.amethyst.cli.commands.EncryptCommand
import com.vitorpamplona.amethyst.cli.commands.EventCommand
import com.vitorpamplona.amethyst.cli.commands.FetchCommand
import com.vitorpamplona.amethyst.cli.commands.FilterCommand
import com.vitorpamplona.amethyst.cli.commands.FofCommand
import com.vitorpamplona.amethyst.cli.commands.FollowCommand
import com.vitorpamplona.amethyst.cli.commands.GalleryCommands
import com.vitorpamplona.amethyst.cli.commands.GeocacheCommands
import com.vitorpamplona.amethyst.cli.commands.GeochatCommands
import com.vitorpamplona.amethyst.cli.commands.GiftCommands
import com.vitorpamplona.amethyst.cli.commands.GitCommands
import com.vitorpamplona.amethyst.cli.commands.GrapeRankCommand
import com.vitorpamplona.amethyst.cli.commands.GroupCommands
import com.vitorpamplona.amethyst.cli.commands.HighlightCommand
import com.vitorpamplona.amethyst.cli.commands.InitCommands
import com.vitorpamplona.amethyst.cli.commands.KeyCommands
import com.vitorpamplona.amethyst.cli.commands.KeyExport
import com.vitorpamplona.amethyst.cli.commands.KeyPackageCommands
import com.vitorpamplona.amethyst.cli.commands.KindCommand
import com.vitorpamplona.amethyst.cli.commands.LiveCommands
import com.vitorpamplona.amethyst.cli.commands.LlamaGardenCommands
import com.vitorpamplona.amethyst.cli.commands.LoginCommand
import com.vitorpamplona.amethyst.cli.commands.LogoffCommand
import com.vitorpamplona.amethyst.cli.commands.MarketCommands
import com.vitorpamplona.amethyst.cli.commands.MarmotDevicesCommands
import com.vitorpamplona.amethyst.cli.commands.MarmotMediaCommands
import com.vitorpamplona.amethyst.cli.commands.MarmotPqCommands
import com.vitorpamplona.amethyst.cli.commands.MarmotPqSuiteCommand
import com.vitorpamplona.amethyst.cli.commands.MarmotResetCommand
import com.vitorpamplona.amethyst.cli.commands.MarmotTreeBlobCommands
import com.vitorpamplona.amethyst.cli.commands.McpCommand
import com.vitorpamplona.amethyst.cli.commands.MediaCommands
import com.vitorpamplona.amethyst.cli.commands.MessageCommands
import com.vitorpamplona.amethyst.cli.commands.MusicCommand
import com.vitorpamplona.amethyst.cli.commands.MuteSetCommands
import com.vitorpamplona.amethyst.cli.commands.NamecoinCommand
import com.vitorpamplona.amethyst.cli.commands.NappletCommands
import com.vitorpamplona.amethyst.cli.commands.NestCommands
import com.vitorpamplona.amethyst.cli.commands.NicknameCommand
import com.vitorpamplona.amethyst.cli.commands.Nip05Commands
import com.vitorpamplona.amethyst.cli.commands.NipCommand
import com.vitorpamplona.amethyst.cli.commands.NotesCommands
import com.vitorpamplona.amethyst.cli.commands.NotificationsCommand
import com.vitorpamplona.amethyst.cli.commands.NsiteCommands
import com.vitorpamplona.amethyst.cli.commands.NwcCommands
import com.vitorpamplona.amethyst.cli.commands.OfferCommands
import com.vitorpamplona.amethyst.cli.commands.OnchainCommands
import com.vitorpamplona.amethyst.cli.commands.OrderCommands
import com.vitorpamplona.amethyst.cli.commands.OtsCommands
import com.vitorpamplona.amethyst.cli.commands.OutboxCommand
import com.vitorpamplona.amethyst.cli.commands.PaymentTargetsCommand
import com.vitorpamplona.amethyst.cli.commands.Podcast20Commands
import com.vitorpamplona.amethyst.cli.commands.PodcastCommands
import com.vitorpamplona.amethyst.cli.commands.PollVoteCommand
import com.vitorpamplona.amethyst.cli.commands.PowCommands
import com.vitorpamplona.amethyst.cli.commands.ProfileCommands
import com.vitorpamplona.amethyst.cli.commands.PublishCommand
import com.vitorpamplona.amethyst.cli.commands.RelayCommands
import com.vitorpamplona.amethyst.cli.commands.RelayGroupCommands
import com.vitorpamplona.amethyst.cli.commands.RelayMembershipCommands
import com.vitorpamplona.amethyst.cli.commands.RelayProbeCommand
import com.vitorpamplona.amethyst.cli.commands.ReleasesCommands
import com.vitorpamplona.amethyst.cli.commands.ReportCommand
import com.vitorpamplona.amethyst.cli.commands.ReviewCommands
import com.vitorpamplona.amethyst.cli.commands.ScheduleCommands
import com.vitorpamplona.amethyst.cli.commands.SearchCommand
import com.vitorpamplona.amethyst.cli.commands.ServeCommand
import com.vitorpamplona.amethyst.cli.commands.SettingsCommand
import com.vitorpamplona.amethyst.cli.commands.SignerCommand
import com.vitorpamplona.amethyst.cli.commands.SnoCommands
import com.vitorpamplona.amethyst.cli.commands.SoftwareCommands
import com.vitorpamplona.amethyst.cli.commands.StatusCommand
import com.vitorpamplona.amethyst.cli.commands.StatusCommands
import com.vitorpamplona.amethyst.cli.commands.StoreCommands
import com.vitorpamplona.amethyst.cli.commands.SubscribeCommand
import com.vitorpamplona.amethyst.cli.commands.SyncCommand
import com.vitorpamplona.amethyst.cli.commands.TrustCommand
import com.vitorpamplona.amethyst.cli.commands.UseCommand
import com.vitorpamplona.amethyst.cli.commands.VanishCommands
import com.vitorpamplona.amethyst.cli.commands.VerifyCommand
import com.vitorpamplona.amethyst.cli.commands.VoiceCommands
import com.vitorpamplona.amethyst.cli.commands.WebBookmarkCommand
import com.vitorpamplona.amethyst.cli.commands.WikiCommand
import com.vitorpamplona.amethyst.cli.commands.WorkoutCommand
import com.vitorpamplona.amethyst.cli.commands.ZapCommand
import com.vitorpamplona.amethyst.cli.commands.ZapGoalCommand
import com.vitorpamplona.amethyst.cli.commands.cashu.CashuCommands
import com.vitorpamplona.amethyst.cli.commands.cashu.CashuMintCommands
import com.vitorpamplona.amethyst.cli.commands.lists.ListCommands
import com.vitorpamplona.amethyst.cli.commands.lists.MuteCommands
import com.vitorpamplona.amethyst.cli.commands.route
import com.vitorpamplona.amethyst.cli.secrets.SecretStore
import com.vitorpamplona.amethyst.commons.notices.NoteActionNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeException
import com.vitorpamplona.amethyst.commons.service.QuicLogBridge
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.PagingDiagnostics
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.LogLevel
import kotlinx.coroutines.runBlocking
import java.io.OutputStream
import java.io.PrintStream
import kotlin.system.exitProcess

/**
 * amy — non-interactive command-line interface to Amethyst.
 *
 * Covers Amethyst's account/social/Marmot surface plus a set of
 * nak-style army-knife primitives (`decode`, `encode`, `event`, `fetch`,
 * `subscribe`, …). The layout is intentionally extensible — new verbs
 * slot in as top-level subcommands.
 *
 * Usage: amy [GLOBAL FLAGS] SUBCOMMAND ARGS
 *
 * Exit codes:
 *   0 — success
 *   1 — runtime error
 *   2 — invalid arguments
 *   124 — await timeout
 *   141 — nobody reads stdout any more (`amy subscribe | head -1`)
 *
 * Default output is human-readable text on stdout. Pass `--json` to
 * switch to the machine contract: a single JSON object on stdout per
 * successful command, JSON `{"error": "...", "detail": "..."}` on stderr
 * for failures. The JSON shape is amy's stable public API; the text
 * shape is not. Diagnostic logs always go to stderr.
 */
fun main(argv: Array<String>) {
    Stdin.ignoreIfClosed()
    Output.watchStdout()
    exitProcess(runCli(argv))
}

/**
 * Everything [main] does except the process exit — the seam the JVM test
 * suite drives (`exitProcess` would kill the test JVM). Note the shared
 * mutable bits ([Output.mode], [Log.minLevel]) persist across calls; each call
 * sets them anew.
 */
fun runCli(argv: Array<String>): Int {
    // Force AWT headless before any class load that might touch ImageIO,
    // Toolkit, or Graphics2D (image upload pulls in BufferedImage via
    // commons MediaMetadataReader / ImageReencoder). The Gradle launcher
    // also sets this via applicationDefaultJvmArgs; this is a belt-and-
    // braces guard for invocations that bypass the launcher scripts.
    System.setProperty("java.awt.headless", "true")
    NativeLibrary.useUnpacked()

    // Quiet quartz's internal DEBUG chatter (relay auth, MLS restore, URL
    // rejection, throttle notices) by default so it doesn't drown a command's
    // own output; --verbose / -v restores full DEBUG. Set before dispatch so
    // even startup logging is gated.
    val globals = GlobalArgs.parse(argv)
    Log.minLevel =
        when {
            globals.verbose -> LogLevel.DEBUG
            globals.quiet > 0 -> LogLevel.ERROR
            else -> LogLevel.WARN
        }
    QuicLogBridge.install()
    // --verbose also reports how each relay ordered and repeated a paged walk's events.
    PagingDiagnostics.enabled = globals.verbose

    // Set before dispatch so even argument-parsing errors honour --json.
    Output.reset(globals.mode)
    RunOptions.reset(globals)
    Output.quiet = globals.quiet > 0
    Output.field = globals.field
    return if (globals.quiet > 1) withoutOutput { run(argv, globals) } else run(argv, globals)
}

/** `-qq`: the exit code is all there is. */
private fun withoutOutput(work: () -> Int): Int {
    val (out, err) = System.out to System.err
    val nowhere = PrintStream(OutputStream.nullOutputStream())
    System.setOut(nowhere)
    System.setErr(nowhere)
    try {
        return work()
    } finally {
        System.setOut(out)
        System.setErr(err)
    }
}

private fun run(
    argv: Array<String>,
    globals: GlobalArgs,
): Int {
    val code =
        try {
            globals.error?.let { throw it }
            Proxies.flag = globals.proxy
            rejectDamagedArguments(argv)
            RelaySockets.configure(globals.connectTimeout, globals.traceRelays)
            runBlocking { dispatch(globals) }
        } catch (e: BadArgs) {
            Output.error("bad_args", e.message, mapOf("did_you_mean" to e.didYouMean))
        } catch (e: NoAccountException) {
            Output.error("no_account", e.message?.let(::withoutKeys), mapOf("did_you_mean" to e.didYouMean))
        } catch (e: IllegalArgumentException) {
            Output.error("bad_args", e.message?.let(::withoutKeys))
        } catch (e: CliFailure) {
            Output.error(e.code, e.message, e.extra)
        } catch (e: UserNoticeException) {
            if (e.notice == NoteActionNotice.ContainsSecretKey) {
                Output.error("secret_key_in_text", "the text or a tag holds a private key: nothing was signed or sent. Whoever reads an nsec can post as its owner")
            } else {
                Output.error("runtime", "${e::class.simpleName}: ${e.message}")
            }
        } catch (e: AwaitTimeout) {
            Output.error("timeout", e.message)
        } catch (e: RemoteSignerException) {
            Output.error("signer_error", e.message, mapOf("client_pubkey" to e.clientPubkey))
        } catch (e: UnsupportedPlatform) {
            Output.error("unsupported_platform", e.message)
        } catch (e: Exception) {
            if (Output.isClosed) Output.EXIT_CLOSED else Output.error("runtime", "${e::class.simpleName}: ${e.message}")
        } catch (e: LinkageError) {
            // An Error, not an Exception: a native library that isn't there or didn't load.
            Log.d("Main", "a class or a native library did not load", e)
            val (error, detail) = NativeLibrary.describe(e)
            Output.error(error, detail)
        }
    return when {
        Output.isClosed -> Output.closedCode()
        code == 0 && Output.fieldMissing -> 1
        else -> code
    }
}

/**
 * Refuses an argument the JVM could not decode, rather than sign it with U+FFFD where the user typed a
 * letter. The launchers start Java in a UTF-8 locale; this is for a machine that has none, or for amy's
 * jars run without a launcher. With a UTF-8 command line a U+FFFD is what the user passed.
 */
internal fun rejectDamagedArguments(
    argv: Array<String>,
    encoding: String? = System.getProperty("sun.jnu.encoding"),
) {
    if (encoding.equals("UTF-8", ignoreCase = true)) return
    val damaged = argv.indexOfFirst { '\uFFFD' in it }
    if (damaged >= 0) {
        throw BadArgs(
            "argument ${damaged + 1} has characters Java cannot read in this locale ($encoding); " +
                "set LC_ALL to an installed UTF-8 locale, such as C.UTF-8, or pass the text on stdin or in a file",
        )
    }
}

/** A failure a helper found deep in a verb, ending it as `return Output.error(code, message)` would. */
class CliFailure(
    val code: String,
    message: String,
    val extra: Map<String, Any?> = emptyMap(),
) : RuntimeException(message)

class AwaitTimeout(
    message: String,
) : RuntimeException(message)

/**
 * Verbs that create, select, or delete the account/identity on disk. They
 * write to (or read) the per-account directory directly rather than through
 * `Context.open`, so they need a concrete account and must resolve strictly —
 * an accountless run has nowhere to put a new identity. Every other verb
 * resolves via [DataDir.resolveOptional] and either runs anonymously (reads)
 * or re-asserts the requirement inside `Context.open` (signing).
 */
private val STRICT_ACCOUNT_VERBS = setOf("init", "create", "login", "logoff", "whoami")

private const val HELP_FLAG = "--help"

private val VERSION_VERBS = setOf("version", "--version", "-V")

/**
 * Groups inside a group that have a help text of their own: `amy marmot group --help` shows that one,
 * not marmot's. `HelpEverywhereTest` fails when a command file routes a pair this set lacks.
 */
internal val NESTED_GROUPS =
    setOf(
        "blossom servers",
        "bolt12 offer",
        "buzz agent",
        "buzz canvas",
        "buzz community",
        "buzz dm",
        "buzz forum",
        "buzz job",
        "buzz persona",
        "buzz report",
        "buzz send-later",
        "buzz workflow",
        "calendar event",
        "catallax arbiter",
        "catallax task",
        "classified collection",
        "classified shipping",
        "cashu maintenance",
        "cashu mint",
        "cashu mint-rec",
        "cashu receive",
        "cashu send",
        "cashu wallet",
        "concord admin",
        "concord await",
        "concord category",
        "concord channel",
        "cordn backup",
        "cordn calendar",
        "cordn coordinator",
        "cordn group",
        "cordn keypackage",
        "cordn media",
        "cordn migrate",
        "cordn poll",
        "cordn ref",
        "cordn requests",
        "dvm favorite",
        "emoji pack",
        "geocache hunt",
        "git grasp",
        "marmot await",
        "marmot devices",
        "marmot group",
        "marmot key-package",
        "marmot media",
        "marmot message",
        "marmot pq-key",
        "marmot pq-suite",
        "marmot tree-blobs",
        "music playlist",
        "notes scheduled",
        "nwc backup",
        "relaygroup await",
        "schedule runner",
        "trust provider",
    )

/** The commands, or command and verb, with a `--jsonl` form: their result is events, and each has an [Output.event] or a stream. */
private val JSONL_COMMANDS = setOf("event", "fetch", "subscribe", "filter", "gift wrap", "gift unwrap", "pow mine", "verify", "blossom list", "store query")

/** The commands that never answer a relay's NIP-42 challenge, so `--auth` / `--no-auth` would say nothing there. */
private val NO_AUTH_VERBS = setOf("use", "status", "whoami", "init", "store", "verify", "key", "kind", "sno", "cyberspace", "namecoin")

/** The commands that work on their arguments alone: no account, no relays, no `~/.amy`. */
private val STATELESS_VERBS = setOf("decode", "encode", "verify", "key", "filter", "nip", "kind", "sno", "cyberspace", "account", "version")

/** `family verb` pairs that are as stateless as [STATELESS_VERBS], in families that are not. */
private val STATELESS_SUBVERBS = setOf("relay info", "cashu mint", "offer info", "debit info")

/** `family verb` pairs that read relays, in families that are otherwise stateless. */
private val ACCOUNT_SUBVERBS = setOf("kind usage")

/** `key export` and its alias are the `key` verbs about an account's key. */
private val KEY_EXPORT = setOf("key export", "key default")

/** Whether [command] runs with an account, and so can run with a one-off key instead. */
private fun usesAccount(command: List<String>): Boolean {
    val pair = command.take(2).joinToString(" ")
    if (pair in ACCOUNT_SUBVERBS) return true
    return pair in KEY_EXPORT || (command.first() !in STATELESS_VERBS && pair !in STATELESS_SUBVERBS)
}

private suspend fun dispatch(globals: GlobalArgs): Int {
    // `amy help CMD` is `amy CMD --help`.
    val asksHelp = globals.help || globals.command.firstOrNull() == "help"
    val command = if (globals.command.firstOrNull() == "help") globals.command.drop(1) else globals.command
    if (command.firstOrNull() in VERSION_VERBS && !asksHelp) {
        Args(command.drop(1).toTypedArray()).rejectUnknown()
        Output.emit(mapOf("name" to "amy", "version" to BuildConfig.VERSION)) { "amy ${BuildConfig.VERSION}" }
        return 0
    }
    if (command.isEmpty()) {
        if (asksHelp) return Output.help(usageText())
        val code = Output.error("bad_args", "no subcommand given")
        printVerbList()
        return code
    }

    val head = command[0]
    // A help request prints the command's usage and does nothing else: no other argument reaches the
    // command, so none can forget to honour it. Only a group with its own usage keeps its place.
    val tail =
        when {
            !asksHelp -> command.drop(1).toTypedArray()
            "$head ${command.getOrNull(1)}" in NESTED_GROUPS -> arrayOf(command[1], HELP_FLAG)
            else -> arrayOf(HELP_FLAG)
        }
    if (globals.mode == Output.Mode.JSONL && !asksHelp && head !in JSONL_COMMANDS && "$head ${command.getOrNull(1)}" !in JSONL_COMMANDS) {
        throw BadArgs("--jsonl prints bare events, which `$head` has none of (${JSONL_COMMANDS.joinToString(", ")}); use --json")
    }

    if (globals.auth != null && !asksHelp && head in NO_AUTH_VERBS && command.take(2).joinToString(" ") !in ACCOUNT_SUBVERBS) throw BadArgs("--auth and --no-auth are for commands that use relays, and `$head` logs in to none")

    if (asksHelp) return dispatch(globals, command, tail, asksHelp = true, oneOff = null)
    OneOffFolder.sweep()
    val oneOff = OneOffKey.open(globals, command, usesAccount(command))
    // A flag nothing reads is a mistake, and this one may mean the password never got where it was meant to.
    if (globals.passwordFile != null && oneOff == null && head != "key" && head != "login") throw BadArgs("--password-file is the password of an ncryptsec, and this command was given none")
    if (globals.noOpen && oneOff?.namesBrowser != true) throw BadArgs("--no-open goes with --nip07")
    return if (oneOff == null) dispatch(globals, command, tail, asksHelp = false, oneOff = null) else oneOff.use { dispatch(globals, command, tail, asksHelp = false, oneOff = it) }
}

private suspend fun dispatch(
    globals: GlobalArgs,
    command: List<String>,
    tail: Array<String>,
    asksHelp: Boolean,
    oneOff: OneOffKey?,
): Int {
    val head = command.first()

    // `use` operates on `<root>/current` directly and must work even
    // when account auto-pick would fail (the whole point of `use` is to
    // resolve "multiple accounts, ambiguous" cases) — so it skips
    // DataDir.resolve. Other commands fall through to the normal path.
    if (head == "use") {
        return UseCommand.run(tail)
    }

    // `status` is the cross-account, read-only "who am I and what have I
    // got" overview. Like `use`, it must work regardless of how many
    // accounts exist (zero, one, or many), so it dispatches before account
    // resolution rather than through the single-account DataDir path.
    if (head == "status") {
        return StatusCommand.run(tail, oneOff)
    }

    val secrets = { SecretStore.from(backendFlag = globals.secretBackend, passphraseFile = globals.passphraseFile) }
    // For a verb that is local until it has to look a name up, or that reads without an account.
    val optionalDataDir = { DataDir.resolveOptional(accountFlag = globals.account, secrets = secrets()) }

    // Stateless local primitives (nak-style army-knife verbs). They operate
    // purely on their arguments — no identity, no relays, no `~/.amy/` — so
    // they dispatch before account resolution and work with zero state.
    when (head) {
        "decode" -> return DecodeCommand.run(optionalDataDir, tail)
        "encode" -> return EncodeCommand.run(optionalDataDir, tail)
        "verify" -> return VerifyCommand.run(tail)
        "key" -> if (!usesAccount(command) || asksHelp) return KeyCommands.dispatch(tail)
        "filter" -> return FilterCommand.run(optionalDataDir, tail)
        "nip" -> return NipCommand.run(tail)
        "kind" -> if (tail.firstOrNull() != "usage") return KindCommand.run(tail)
        "sno" -> return SnoCommands.dispatch(tail)
        "cyberspace" -> return CyberspaceCommands.dispatch(tail)
        "account" -> return AccountCommands.dispatch(tail)
    }

    // `relay info URL` is a stateless NIP-11 fetch — no account needed. The
    // rest of `relay …` (add/list/publish-lists) operates on the account and
    // falls through to the normal path below.
    if (head == "relay" && tail.firstOrNull() == "info") {
        return RelayCommands.info(tail.drop(1).toTypedArray())
    }

    // `cashu mint ping|info URL` is a stateless NIP-60 /v1/info probe — no
    // account, no relays. `cashu mint list` and the rest of `cashu …` read them.
    if (head == "cashu" && tail.firstOrNull() == "mint" && tail.getOrNull(1) != "list") {
        return CashuMintCommands.dispatch(tail.drop(1).toTypedArray())
    }

    // `offer info NOFFER` / `debit info NDEBIT` decode a CLINK pointer locally —
    // no network, no account. The rest of `offer`/`debit` operates on the account.
    if (head == "offer" && tail.firstOrNull() == "info") {
        return OfferCommands.info(tail.drop(1).toTypedArray())
    }
    if (head == "debit" && tail.firstOrNull() == "info") {
        return DebitCommands.info(tail.drop(1).toTypedArray())
    }

    // Identity-lifecycle verbs create / select / delete the account itself, so
    // they need a concrete account and resolve strictly (helpful ambiguity
    // errors). Everything else resolves optionally: read-only verbs then run
    // anonymously when there is no account, while signing verbs re-assert the
    // requirement through `Context.open`.
    val resolveDataDir = {
        when {
            // Usage needs no account, and several accounts must not make it an error.
            asksHelp -> DataDir.resolveOptional(accountFlag = null, secrets = secrets())

            oneOff != null -> oneOff.dataDir(secrets())

            head in STRICT_ACCOUNT_VERBS -> DataDir.resolve(accountFlag = globals.account, secrets = secrets())

            else -> optionalDataDir()
        }
    }

    // Probing named relays needs no account either, but the census does need the shared store.
    if (head == "relay" && tail.firstOrNull() == "probe" && !asksHelp) {
        return RelayProbeCommand.run(tail.drop(1).toTypedArray(), resolveDataDir)
    }
    val dataDir = resolveDataDir()

    return when (head) {
        "init" -> {
            InitCommands.init(dataDir, tail)
        }

        "create" -> {
            CreateCommand.run(dataDir, tail)
        }

        "login" -> {
            LoginCommand.run(dataDir, tail)
        }

        "logoff" -> {
            LogoffCommand.run(dataDir, tail)
        }

        "whoami" -> {
            InitCommands.whoami(dataDir, tail, oneOff)
        }

        "key" -> {
            KeyExport.run(dataDir, tail.drop(1).toTypedArray())
        }

        "alias" -> {
            AliasCommands.dispatch(dataDir, tail)
        }

        "nip05" -> {
            Nip05Commands.dispatch(dataDir, tail)
        }

        "vanish" -> {
            VanishCommands.dispatch(dataDir, tail)
        }

        "relay" -> {
            RelayCommands.dispatch(dataDir, tail)
        }

        "settings" -> {
            SettingsCommand.dispatch(dataDir, tail)
        }

        "marmot" -> {
            marmotDispatch(dataDir, tail)
        }

        "relaygroup" -> {
            RelayGroupCommands.dispatch(dataDir, tail)
        }

        "buzz" -> {
            BuzzCommands.dispatch(dataDir, tail)
        }

        "dm" -> {
            DmCommands.dispatch(dataDir, tail)
        }

        "geochat" -> {
            GeochatCommands.dispatch(dataDir, tail)
        }

        "chat" -> {
            ChatCommands.dispatch(dataDir, tail)
        }

        "profile" -> {
            ProfileCommands.dispatch(dataDir, tail)
        }

        "notes" -> {
            NotesCommands.dispatch(dataDir, tail)
        }

        "draft" -> {
            DraftCommands.dispatch(dataDir, tail)
        }

        "ots" -> {
            OtsCommands.dispatch(dataDir, tail)
        }

        "delete" -> {
            DeleteCommand.run(dataDir, tail)
        }

        "notifications" -> {
            NotificationsCommand.run(dataDir, tail)
        }

        "pow" -> {
            PowCommands.dispatch(dataDir, tail)
        }

        "nsite" -> {
            NsiteCommands.dispatch(dataDir, tail)
        }

        "napplet" -> {
            NappletCommands.dispatch(dataDir, tail)
        }

        "releases" -> {
            ReleasesCommands.dispatch(dataDir, tail)
        }

        "software" -> {
            SoftwareCommands.dispatch(dataDir, tail)
        }

        "chess" -> {
            ChessCommands.dispatch(dataDir, tail)
        }

        "store" -> {
            StoreCommands.dispatch(dataDir, tail)
        }

        "follow" -> {
            FollowCommand.follow(dataDir, tail)
        }

        "unfollow" -> {
            FollowCommand.unfollow(dataDir, tail)
        }

        "graperank" -> {
            GrapeRankCommand.dispatch(dataDir, tail)
        }

        "search" -> {
            SearchCommand.dispatch(dataDir, tail)
        }

        "zap" -> {
            ZapCommand.dispatch(dataDir, tail)
        }

        "bolt12" -> {
            Bolt12Commands.dispatch(dataDir, tail)
        }

        "offer" -> {
            OfferCommands.dispatch(dataDir, tail)
        }

        "debit" -> {
            DebitCommands.dispatch(dataDir, tail)
        }

        "nwc" -> {
            NwcCommands.dispatch(dataDir, tail)
        }

        "payment-targets" -> {
            PaymentTargetsCommand.dispatch(dataDir, tail)
        }

        "onchain" -> {
            OnchainCommands.dispatch(dataDir, tail)
        }

        "event" -> {
            EventCommand.run(dataDir, tail)
        }

        "publish" -> {
            PublishCommand.run(dataDir, tail)
        }

        // `kind usage` asks relays; the rest of `kind` is stateless and answered earlier.
        "kind" -> {
            KindCommand.usage(dataDir, tail.drop(1).toTypedArray())
        }

        "fetch" -> {
            FetchCommand.run(dataDir, tail)
        }

        "subscribe" -> {
            SubscribeCommand.run(dataDir, tail)
        }

        "mcp" -> {
            McpCommand.run(dataDir, tail)
        }

        "count" -> {
            CountCommand.run(dataDir, tail)
        }

        "encrypt" -> {
            EncryptCommand.run(dataDir, tail)
        }

        "decrypt" -> {
            DecryptCommand.run(dataDir, tail)
        }

        "gift" -> {
            GiftCommands.dispatch(dataDir, tail)
        }

        "outbox" -> {
            OutboxCommand.run(dataDir, tail)
        }

        "curl" -> {
            CurlCommand.run(dataDir, tail)
        }

        "http-auth" -> {
            CurlCommand.httpAuth(dataDir, tail)
        }

        "blossom" -> {
            BlossomCommands.dispatch(dataDir, tail)
        }

        "media" -> {
            MediaCommands.dispatch(dataDir, tail)
        }

        "voice" -> {
            VoiceCommands.dispatch(dataDir, tail)
        }

        "gallery" -> {
            GalleryCommands.dispatch(dataDir, tail)
        }

        "llamagarden" -> {
            LlamaGardenCommands.dispatch(dataDir, tail)
        }

        "market" -> {
            MarketCommands.dispatch(dataDir, tail)
        }

        "p2p" -> {
            MarketCommands.p2p(dataDir, tail)
        }

        "emoji" -> {
            EmojiCommands.dispatch(dataDir, tail)
        }

        "mute" -> {
            MuteCommands.mute(dataDir, tail)
        }

        "unmute" -> {
            MuteCommands.unmute(dataDir, tail)
        }

        "muteset" -> {
            MuteSetCommands.dispatch(dataDir, tail)
        }

        "sync" -> {
            SyncCommand.run(dataDir, tail)
        }

        "git" -> {
            GitCommands.dispatch(dataDir, tail)
        }

        "admin" -> {
            AdminCommand.run(dataDir, tail)
        }

        "serve" -> {
            ServeCommand.run(dataDir, tail)
        }

        "cashu" -> {
            CashuCommands.dispatch(dataDir, tail)
        }

        "podcast" -> {
            PodcastCommands.dispatch(dataDir, tail)
        }

        "podcast20" -> {
            Podcast20Commands.dispatch(dataDir, tail)
        }

        "nest" -> {
            NestCommands.dispatch(dataDir, tail)
        }

        "namecoin" -> {
            NamecoinCommand.dispatch(dataDir, tail)
        }

        "live" -> {
            LiveCommands.dispatch(dataDir, tail)
        }

        "calendar" -> {
            CalendarCommands.dispatch(dataDir, tail)
        }

        "geocache" -> {
            GeocacheCommands.dispatch(dataDir, tail)
        }

        "relay-member" -> {
            RelayMembershipCommands.dispatch(dataDir, tail)
        }

        "badge" -> {
            BadgeCommands.dispatch(dataDir, tail)
        }

        "article" -> {
            ArticleCommands.dispatch(dataDir, tail)
        }

        "highlight" -> {
            HighlightCommand.run(dataDir, tail)
        }

        "wiki" -> {
            WikiCommand.dispatch(dataDir, tail)
        }

        "goal" -> {
            ZapGoalCommand.dispatch(dataDir, tail)
        }

        "catallax" -> {
            CatallaxCommands.dispatch(dataDir, tail)
        }

        "order" -> {
            OrderCommands.dispatch(dataDir, tail)
        }

        "workout" -> {
            WorkoutCommand.dispatch(dataDir, tail)
        }

        "classified" -> {
            ClassifiedCommand.dispatch(dataDir, tail)
        }

        "review" -> {
            ReviewCommands.dispatch(dataDir, tail)
        }

        "music" -> {
            MusicCommand.dispatch(dataDir, tail)
        }

        "webbookmark" -> {
            WebBookmarkCommand.dispatch(dataDir, tail)
        }

        "report" -> {
            ReportCommand.report(dataDir, tail)
        }

        "label" -> {
            ReportCommand.label(dataDir, tail)
        }

        "user-status" -> {
            StatusCommands.dispatch(dataDir, tail)
        }

        "edit" -> {
            EditCommand.run(dataDir, tail)
        }

        "poll" -> {
            PollVoteCommand.dispatch(dataDir, tail)
        }

        "dvm" -> {
            DvmCommand.dispatch(dataDir, tail)
        }

        "app" -> {
            AppRecommendationCommand.dispatch(dataDir, tail)
        }

        "bookmark" -> {
            ListCommands.bookmark(dataDir, tail)
        }

        "pin" -> {
            ListCommands.pin(dataDir, tail)
        }

        "list" -> {
            ListCommands.list(dataDir, tail)
        }

        "pack" -> {
            ListCommands.pack(dataDir, tail)
        }

        "interest" -> {
            ListCommands.interest(dataDir, tail)
        }

        "feed" -> {
            CustomFeedCommand.dispatch(dataDir, tail)
        }

        "nickname" -> {
            NicknameCommand.dispatch(dataDir, tail)
        }

        "community" -> {
            CommunityCommands.dispatch(dataDir, tail)
        }

        "bunker" -> {
            BunkerCommand.run(dataDir, tail)
        }

        "signer" -> {
            SignerCommand.run(dataDir, tail)
        }

        "fof" -> {
            FofCommand.dispatch(dataDir, tail)
        }

        "trust" -> {
            TrustCommand.dispatch(dataDir, tail)
        }

        // `wot` overclaimed the whole web-of-trust concept for a cheap
        // single-hop follower count; renamed to `fof` (follows-of-follows).
        // Kept as a warning alias — the real WoT engine is `graperank`.
        "wot" -> {
            System.err.println("[amy] `wot` is deprecated — use `fof` (follows-of-follows). The computed web of trust is `graperank`.")
            FofCommand.dispatch(dataDir, tail)
        }

        "agent" -> {
            AgentCommands.dispatch(dataDir, tail)
        }

        "schedule" -> {
            ScheduleCommands.dispatch(dataDir, tail)
        }

        "concord" -> {
            ConcordCommands.dispatch(dataDir, tail)
        }

        "cordn" -> {
            CordnCommands.dispatch(dataDir, tail)
        }

        else -> {
            val close = closest(head, VERBS)
            val code = Output.error("bad_args", "unknown subcommand: ${withoutKeys(head)}" + (close?.let { " (did you mean $it?)" } ?: ""), mapOf("did_you_mean" to close))
            printVerbList()
            code
        }
    }
}

/**
 * The one-screen alternative to the full usage dump: shown on an unknown or
 * missing subcommand so the error stays readable. `amy --help` still prints
 * the full reference.
 */
private fun printVerbList() = System.err.println("\n$VERB_LIST")

private val VERB_LIST =
    """
        |Commands (see `amy --help` for the full reference, `amy <cmd> --help` for one group):
        |  identity:    init create login logoff whoami use status account alias profile nip05 vanish settings
        |  primitives:  decode encode verify key filter nip kind pow ots namecoin sno cyberspace
        |  events:      event publish fetch subscribe count sync encrypt decrypt gift
        |  social:      notes draft delete notifications follow unfollow search zap dm outbox mute unmute muteset
        |               nickname feed
        |  groups:      marmot relaygroup concord cordn geochat chat buzz
        |  relays:      relay admin serve store
        |  trust:       trust graperank fof
        |  media/sites: blossom media voice gallery emoji nsite napplet podcast podcast20
        |               llamagarden git
        |  http:        curl http-auth
        |  content:     nest live calendar geocache relay-member badge community article highlight wiki
        |               goal catallax workout classified order review market p2p music webbookmark report label
        |               user-status
        |               edit poll dvm app bookmark pin list pack interest
        |  releases:    releases software
        |  games:       chess
        |  payments:    cashu offer debit nwc bolt12 onchain payment-targets
        |  signing:     bunker signer
        |  agents:      agent schedule mcp
    """.trimMargin()

/** Every top-level command, read off the list above, for the "did you mean" of an unknown one. */
internal val VERBS: List<String> by lazy {
    VERB_LIST
        .lines()
        .drop(1)
        .flatMap { it.substringAfter(':').trim().split(' ') }
}

private suspend fun marmotDispatch(
    dataDir: DataDir,
    tail: Array<String>,
): Int =
    route(
        name = "marmot",
        tail = tail,
        usage = "marmot <key-package|pq-key|pq-suite|group|message|media|tree-blobs|devices|await|reset>",
        routes =
            mapOf(
                "key-package" to { rest -> KeyPackageCommands.dispatch(dataDir, rest) },
                "pq-key" to { rest -> MarmotPqCommands.dispatch(dataDir, rest) },
                "pq-suite" to { rest -> MarmotPqSuiteCommand.dispatch(dataDir, rest) },
                "group" to { rest -> GroupCommands.dispatch(dataDir, rest) },
                "message" to { rest -> MessageCommands.dispatch(dataDir, rest) },
                "media" to { rest -> MarmotMediaCommands.dispatch(dataDir, rest) },
                "tree-blobs" to { rest -> MarmotTreeBlobCommands.dispatch(dataDir, rest) },
                "devices" to { rest -> MarmotDevicesCommands.dispatch(dataDir, rest) },
                "await" to { rest -> AwaitCommands.dispatch(dataDir, rest) },
                "reset" to { rest -> MarmotResetCommand.run(dataDir, rest) },
            ),
    )

private fun usageText(): String =
    """
        |amy — Amethyst command-line interface
        |
        |Usage:
        |  amy [--account ACCOUNT] [--data-dir DIR]
        |      [--sec KEY | --sec-file PATH | --prompt-sec | --nip07 [--no-open]]
        |      [--password-file PATH] [--auth|--no-auth]
        |      [--secret-backend auto|keychain|ncryptsec|plaintext]
        |      [--passphrase-file PATH]
        |      [--connect-timeout SECS] [--trace-relays]
        |      [--json|--jsonl|--field NAME]
        |      [--proxy URL|none]
        |      [--verbose|-v|--quiet|-q|-qq]
        |      <cmd> [args...]
        |
        |Network:
        |  HTTP and relay connections follow HTTP_PROXY, HTTPS_PROXY, ALL_PROXY and NO_PROXY;
        |  --proxy http://HOST:PORT|socks5://HOST:PORT overrides them, --proxy none ignores them.
        |  A proxy that is down is an error, never a direct connection. SSL_CERT_FILE and
        |  SSL_CERT_DIR replace the certificate authorities; without them the system's are
        |  trusted beside Java's. Neither covers audio rooms (QUIC) or Namecoin's servers.
        |
        |Account selection:
        |  All state lives under ~/.amy/. Per-account directories
        |  ~/.amy/<account>/ hold identity, cursors, MLS state, and
        |  aliases; every observed Nostr event lands in the shared
        |  store under ~/.amy/shared/ (a SQLite `events.db` by default, or
        |  the `events-store/` tree when AMY_STORE=fs). ACCOUNT is 1 to 64 of
        |  [a-zA-Z0-9_-], not starting with -. Only init, create and login make
        |  one; elsewhere an unknown name is `no_account`.
        |
        |  Resolution order:
        |    1. --account X if given.
        |    2. ~/.amy/current marker (set by `amy use X`).
        |    3. The only account under ~/.amy/, when there is one.
        |    4. Read-only verbs (fetch, subscribe, count, publish, outbox,
        |       search, sync, store, profile/git/podcast reads, nsite/napplet
        |       fetch, decode/encode/… primitives, offer/debit info) run
        |       ANONYMOUSLY — they query relays and the shared store with no
        |       account, they just can't sign. Signing verbs error here:
        |       disambiguate with --account or `amy use`.
        |
        |  --data-dir DIR, else ${'$'}AMY_HOME, replaces ~/.amy itself.
        |
        |  Test harnesses isolate by overriding ${'$'}HOME for the amy
        |  subprocess (`HOME=/tmp/run.123 amy --account alice ...`).
        |
        |  use NAME                                  pin NAME as the active account
        |  use --clear                                remove the pin
        |  use                                        print current pin + available accounts
        |  account rename OLD NEW                     rename an account's directory (and the pin)
        |  status                                     who is signed in and what each account has
        |                                              saved locally (no keychain prompt, no network;
        |                                              store size lives in `store stat`)
        |
        |Help and version:
        |  <cmd> --help | help <cmd>                  one command's full usage (needs no account)
        |  --version                                  amy's version
        |  --                                         what follows is never read as a flag
        |
        |Output:
        |  Default: human-readable text on stdout.
        |  --json:  one JSON object per success on stdout, JSON
        |           {"error":...,"detail":...} on stderr for failures
        |           (the stable machine-readable contract — exit codes
        |           0 success / 1 error / 2 bad args / 124 timeout /
        |           141 stdout closed).
        |  --jsonl: event, fetch, subscribe, filter, verify --pass, pow mine and
        |           gift wrap/unwrap print bare events, one per line; the rest
        |           of the result is one object on stderr.
        |  --field NAME: only that field of the result, bare: `amy key public
        |           --field npub`. A dotted path goes deeper (event.id), a list
        |           prints one element per line; a missing field is an error.
        |  --quiet: no warnings or notices, only errors; twice (-qq): nothing at
        |           all but the exit code.
        |  Verbs that take several inputs (decode, encode, verify, event,
        |  publish, filter, pow) take them as arguments or, with `-`, from
        |  stdin, give one result each and exit 1 when any failed.
        |
        |Arguments:
        |  Nothing is ignored: an unknown flag, an extra argument, a repeated
        |  single-value flag or a malformed value is bad_args (exit 2).
        |  Lists repeat or take commas (--kind 1 --kind 7, --kind 1,7).
        |  Times are unix seconds, a date (2024-03-01, yesterday) or a span
        |  (2h, "3 days ago"); a date in --until is the end of that day.
        |  After `--` everything is text. `amy help CMD` is `amy CMD --help`.
        |
        |One-off key (instead of an account, never saved):
        |  --sec-file PATH, --prompt-sec or ${'$'}AMY_SECRET_KEY give an nsec, a hex private key, an
        |  ncryptsec or a bunker:// address (amy is the same client to it every run; --connect-as
        |  or --connect-as-file KEY makes it another). --sec KEY does too, but shows in `ps`; it also
        |  takes `ephemeral` (a new key) and `machine` (this machine's key: any of its users can
        |  work it out). --nip07 signs with a browser extension. The password of an ncryptsec:
        |  --password-file PATH, ${'$'}AMY_KEY_PASSWORD, or a prompt.
        |
        |Logging in to relays (NIP-42):
        |  A relay that asks who you are is answered as `settings set relay-auth-policy` says.
        |  --no-auth answers none in this run; --auth answers all, without an account with a
        |  throwaway key. fetch, subscribe, count, sync, publish and event take --pre-auth, to log
        |  in before the first request.
        |
        |People:
        |  USER is an npub, nprofile, hex key, name@domain, bare domain, an alias, or a path of
        |  the names people gave each other in their follow lists (NIP-02): '~/erin/david' starts
        |  at yours, '~npub1…/erin' and '~name@domain/erin' at someone else's. Quote it: a shell
        |  turns ~/ into your home directory. A private key is never taken for a person.
        |
        |Relay connections:
        |  --connect-timeout SECS (or ${'$'}AMY_CONNECT_TIMEOUT) bounds each step of connecting to a
        |  relay, the websocket handshake included. --trace-relays prints every relay message to
        |  stderr: logins, private-message envelopes and all, so mind who sees that output.
        |
        |Private-key storage:
        |  Default (`auto`) uses the OS keychain when one is available
        |  (macOS `security`, or Linux `secret-tool` on a session D-Bus)
        |  and falls back to a NIP-49 ncryptsec blob otherwise. For the
        |  ncryptsec backend the passphrase is taken from --passphrase-file,
        |  then ${'$'}AMY_PASSPHRASE, then a TTY prompt. `plaintext` writes the
        |  private key directly into identity.json (still 0600) — dev only.
        |
        |Primitives (stateless — no account, and no network but to look a name up):
        |  decode ENTITY…               decode a NIP-19/21 entity (npub|nsec|note|nevent|
        |    [--pubkey | --id]           nprofile|naddr|nrelay|nembed) to JSON, or look up a
        |                                name@domain; --pubkey/--id print that field alone
        |  encode npub USER…            encode raw parts into a NIP-19 entity:
        |  encode nsec HEX…                nevent/nprofile/naddr accept --relay URL[,URL…] and
        |  encode note ID…                 --outbox[=N], the author's own write relays;
        |  encode nevent ID… [...]         nevent accepts --author USER --kind K;
        |  encode nprofile USER… [...]     naddr needs --kind K --pubkey USER --identifier D
        |  encode naddr --kind K --pubkey USER --identifier D [--relay URL[,URL…]]
        |  encode [JSON…]               an event or pointer as its nevent, naddr or nprofile
        |  verify [EVENT-JSON…]         check events' id hash + signature (reads stdin when
        |         [--strict] [--pass]    the arg is omitted or `-`); --strict exits 1 when any
        |                                is invalid, --pass prints the valid events
        |  pow check EVENT-JSON|-       NIP-13: leading-zero bits, committed target,
        |                                effective PoW (capped at the commitment)
        |  pow mine --target N [--pubkey HEX] [--timeout SECS] TEMPLATE-JSON|-
        |                               mine an UNSIGNED template (delegated PoW:
        |                                ids don't commit to sigs, so amy can mine
        |                                for any pubkey); exit 124 on timeout. Sign the
        |                                result with `event --template`
        |  pow bench                    hash rate + expected seconds at 16/20/24/28 bits
        |  key generate                 mint a fresh keypair (nsec + npub + hex)
        |  key public NSEC|HEX          derive the public key from a secret key
        |  key encrypt NSEC|HEX [--logn N]      NIP-49 encrypt to ncryptsec1… (asks for the password)
        |  key decrypt NCRYPTSEC        NIP-49 decrypt back to a secret key
        |  key validate NPUB|HEX        whether a public key is a point on the curve
        |  key expand HEX               left-pad a short hex key to 64 digits
        |  key export [--ncryptsec]     the active account's own private key (needs an account);
        |         [--out FILE]             whoever reads the bare nsec owns the account
        |  filter [--kind …] [--author …]   assemble + print a NIP-01 filter JSON from the
        |         [--id …] [--tag …] …        same flags fetch/subscribe use (no query sent);
        |         [--as req|count]             --as prints the websocket message
        |  filter EVENT|- [filter flags]    print the events that match, one per line
        |  nip05 resolve ID             the pubkey and relays name@domain points at
        |  nip N                        show a NIP (repo first, then a Nostr wiki/long-form fallback)
        |  nip [list]                   list the NIPs of the repo's index, with their titles
        |  nip open N                   open a NIP's page in the browser
        |  encode nembed EVENT-JSON|-   a whole signed event as one code
        |  kind N|NAME                  look up an event kind's label + NIP (number, or search by name)
        |  kind usage N [--relay …]     sample how kind N is written on relays: clients and shapes
        |  sno <parse|work|verify>      Simple Nostr Objects (DECK-0003): validate, price, verify an avatar
        |  cyberspace <coord|region>    Cyberspace places (§2), region keys (§7.2), hint boxes
        |    <hint|open|sweep>          (§7.7), and opening or sweeping for a bag (§7.6)
        |  namecoin resolve IDENT       resolve a Namecoin identifier (.bit, d/, id/, alice@x.bit)
        |    [--server URL[,URL]]         to a Nostr pubkey + relays via the Namecoin blockchain
        |    [--timeout SECS]             (no account needed, talks to ElectrumX over TLS)
        |  namecoin servers             print the default ElectrumX server list
        |  namecoin test [--server …]   connect to each server and say how it answered
        |  namecoin settings [set …]    your servers or Namecoin Core, and whether lookups are on
        |
        |Identity:
        |  init [--nsec NSEC|HEX]       create or import a bare identity (no defaults published)
        |  create [--name NAME]            provision a full Amethyst-style account + publish bootstrap events
        |  login KEY                    import (nsec|ncryptsec|mnemonic|npub|nprofile|hex|nip05|bunker://);
        |                                a private key is safer from --key-file PATH, --key-stdin or --prompt
        |    [--replace]                  --replace changes how this account signs
        |  whoami                       print current identity
        |  alias [list] | set NAME USER | remove NAME   names usable wherever a USER is asked for
        |  nip05 verify USER [ID]       does the domain confirm USER's NIP-05?
        |  vanish request --relay URL[,URL]|--everywhere [--reason T] [--before TS] --yes
        |                               NIP-62: ask relays to delete everything you published there
        |  vanish list | vanish check [EVENT]     your requests, and whether the relays complied
        |  logoff [--yes] [--keep-events]   log off: delete this account's key, per-account state,
        |                                and its events in the shared store (--keep-events skips the
        |                                cache purge). Requires --yes; without it, prints a dry run.
        |
        |Remote signing (NIP-46):
        |  bunker [RELAY…] [--with-inbox]  run a remote signer for this (local-key) account; prints a
        |    [--secret S] [--timeout SECS]  bunker:// uri and signs requests until interrupt/timeout.
        |    [--perms P] [--interactive]    --perms sign_event:1,nip44_encrypt,… restricts which ops
        |                                    are allowed (rest rejected); --interactive prompts y/N on
        |                                    the terminal for anything not pre-allowed (needs a TTY).
        |                                    Default (neither): approve everything but stored
        |                                    denials. Gates apply to every client, also ones an
        |                                    earlier ungated run approved.
        |    [--trust full|reasonable|paranoid]  judge clients by their stored grants instead; the
        |                                    level is what a new client gets
        |    [--one-time] [-k PUBKEY] [-s SECRET]   a new secret per app; client keys and secrets to
        |    [--qrcode] [--log-requests]              accept in this run (`amy bunker --help`)
        |  bunker connect NOSTRCONNECT-URI             act as signer for a client's nostrconnect://
        |    [--perms P] [--interactive] [--timeout SECS]  offer (acks + services; same gating flags)
        |  bunker clients                               the paired apps, their trust and grants (also `apps`)
        |  bunker trust CLIENT full|reasonable|paranoid
        |  bunker allow CLIENT OP[,OP] [--for SECS] | deny CLIENT OP[,OP] | reset CLIENT [OP[,OP]]
        |  bunker forget CLIENT[,CLIENT…] | --all       unpair apps (the address still pairs them again)
        |  bunker rotate [--address]                    a new pairing secret, or a new key too
        |  bunker uri [--offline]                       the running bunker's address, or the kept one
        |  login bunker://PUBKEY?relay=…&secret=…       sign through a remote bunker (mints a local
        |                                                client key; the signer says whose it is)
        |  login --nostrconnect [--relay URL[,URL…]]   client-initiated: print a nostrconnect:// offer,
        |    [--name N] [--perms P] [--timeout SECS]     wait for a signer to connect, then persist it
        |    [--qrcode] [--connect-as NSEC|HEX]
        |                                                (--perms sign_event:1,nip44_encrypt,… requests ops)
        |
        |Local signer (NIP-5F):
        |  signer [--socket PATH]          sign for programs on this computer over a Unix socket
        |    [--perms P] [--interactive]    (default: ~/.local/share/nostr/signer.sock); same gating
        |    [--timeout SECS]               flags as bunker. Runs until interrupt/timeout.
        |  signer clients | signer logout CLIENT   programs logged in over the socket
        |
        |Settings (the account's, as the apps keep them):
        |  settings                      list every key and its value
        |  settings get KEY | set KEY VALUE   content filters, relay login, uploads, zaps, reactions,
        |                                 proof of work, languages, chat and home feeds, … Synced keys
        |                                 read the newest NIP-78 blob first, then publish it.
        |                                 `settings --help` lists the keys and their values
        |
        |Relays: `relay NOUN [add|remove|set|clear|list] …` (bare NOUN lists it)
        |  NOUN = outbox|inbox|nip65 (kind:10002)  dm (10050)  key-package (10051)
        |         search (10007)  private (10013)  blocked|trusted|proxy|indexer|
        |         broadcast|feeds (NIP-51, encrypted)  app-catalog (10067)
        |  relay outbox add URL          add URL as a write relay (read-only → both)
        |  relay inbox add URL           add URL as a read relay (write-only → both)
        |  relay outbox remove URL       drop write (both → read; write-only → gone)
        |  relay blocked add URL         e.g. private lists: add/remove/set/clear
        |  relay nip65                   show the combined read/write list
        |  relay add URL                 fan-out: nip65(both)+dm+key-package
        |  relay remove URL              fan-out remove from those three
        |  relay replace NOUN OLD NEW    NEW takes OLD's place in the list
        |  relay list                    print every configured relay bucket
        |  relay defaults [NOUN]         the relays the apps start a list with
        |  relay refresh [NOUN…] [--theirs]   read the published lists back and compare
        |  relay publish-lists [NOUN…] [--relay URL,…] [--force]
        |                                broadcast the lists (an edit stays local until then, or takes
        |                                 --publish); refuses to drop a published list it never saw
        |  relay auth [list] | allow|deny|forget URL   per-relay NIP-42 login exceptions
        |  relay local [add|remove|set|clear|sync]     relays of this machine that keep a copy
        |  relay gather [--from URL,…]   copy your notes, mentions and DMs to the relays you list
        |  relay move --to URL [--from URL]   copy a relay's job to another, verify, switch the list
        |  relay info URL…|-             print each relay's NIP-11 document as it is served
        |  relay checkup [URL] [--roles R,…]   the app's Relay Checkup: every relay tested for its role
        |    [--send-lists] [--remove-dead --yes] [--dry-run]   and its two fixes
        |  relay probe URL…|-            are these relays up, and how fast? Only the ones named,
        |    [--checks open,read,write,    with no account and nothing recorded; --checks prints
        |              nip11|all]          what a NIP-66 monitor would publish, unsigned
        |  relay probe [--file PATH]     relay census: mass-connect every relay the store
        |    [--timeout SECS]             knows and record live/dead + measured rtt-open
        |    [--concurrency N]            into the reachability cache (NIP-66 kind:30166),
        |    [--only]                     so reachability-aware commands (graperank crawl/
        |                                 refresh) skip dead relays and wait once
        |                                 (--timeout: per wave, default 15s; --only: just --file)
        |  outbox USER… [--refresh]      show each USER's NIP-65 read/write relays (outbox model)
        |        [--read] [--write]       --read/--write print that list alone; - reads USERs
        |        [--timeout SECS]         from stdin
        |  relay-member list RELAY       a NIP-43 relay's members and roles; join RELAY CLAIM | leave RELAY
        |  admin RELAY[,RELAY…] METHOD   NIP-86 relay management (`amy admin --help` lists the
        |        [args] [--dry-run]       methods); --dry-run prints the request and stops
        |  serve [--port N] [--db FILE]  run a relay on this machine, in memory unless --db;
        |        [--auth|--no-auth]       needs no account (`amy serve --help` for the rest:
        |        [--events FILE|-]        --url, --admin, --grasp, --log, --buzz, …)
        |
        |Profile (NIP-01 kind:0):
        |  profile show [USER… | -] [--refresh]       latest kind:0 metadata (--refresh forces a
        |               [--full] [--relay URL[,URL…]] relay round-trip past the local cache; --full
        |               [--timeout SECS]              adds nprofile, relays, nip05_verified and
        |                                              follow_count)
        |  profile edit [--name NAME]                  patch kind:0; unset flags keep prior values,
        |               [--display-name N]             blank values delete the field
        |               [--about TEXT]
        |               [--picture URL] [--banner URL]
        |               [--website URL] [--nip05 ID]
        |               [--lud16 X] [--lud06 X]
        |               [--pronouns P]
        |               [--twitter H] [--mastodon H] [--github H]
        |               [--bluesky H] [--discord ID]       (--picture and --banner take a FILE too,
        |               [--server URL]                      uploaded to your Blossom server)
        |               [--clink-offer NOFFER]
        |               [--timeout SECS]
        |  profile identities [USER]                   NIP-39 linked accounts and whether each proof holds
        |
        |Notes (NIP-10 kind:1) and interactions (EVENT = hex | note1 | nevent1 | naddr1):
        |  notes post [TEXT]                           publish a kind:1 note (no TEXT: stdin; `-` too, or
        |                                              --file PATH). Every verb that writes
        |             [--pow BITS [--pow-timeout SECS]] text also takes --attach FILE, --cw, --expire,
        |             [--relay URL]                     --zap-split, --emoji, --private, --anonymous,
        |                                              --at WHEN and --draft: `amy notes --help`
        |  notes reply EVENT TEXT                      NIP-10 reply (kind:1) / NIP-22 comment (others)
        |  notes quote EVENT [TEXT]                    NIP-18 quote post
        |  notes fork EVENT TEXT                       your version of someone's note
        |  notes comment|comments SUBJECT              NIP-22 comments on '#hashtag', geo:HASH or a URL
        |  notes message USER TEXT                     NIP-A4 public message
        |  notes scheduled list|cancel|publish-now     posts parked with --at (`run-due` sends them)
        |  notes feed [--author USER|--following       fetch notes (default: yours; also --global,
        |             |--hashtag TAG|…]                 --relay, --geohash, --list, --community)
        |             [--type T,…] [--limit N]
        |             [--since TS] [--until TS]
        |             [--timeout SECS]
        |  notes show EVENT [--raw] [--refresh]        render one event of any kind
        |  notes thread EVENT [--limit N]              the conversation EVENT is in, depth-first
        |  notes interactions EVENT                    who reacted, reposted, zapped, replied, quoted
        |  notes react EVENT [--content +|-|EMOJI]     NIP-25 reaction (default +); `unreact` undoes it
        |  notes repost EVENT                          NIP-18 repost (kind:6 / kind:16); `unrepost`
        |  notes broadcast EVENT                       send an event again, as it is
        |  draft save|edit|list|show|publish|delete    NIP-37 private drafts of any kind
        |  ots stamp|list|upgrade|verify               NIP-03 OpenTimestamps attestations
        |  delete EVENT… [--relay URL]                 NIP-09 deletion of your own events
        |                                              (also `notes delete`)
        |  notifications [--type reply,mention,…|all] replies, mentions, reactions, reposts and zaps
        |                [--from USER] [--limit N]     aimed at you, less what you muted (DMs are
        |                [--since TS] [--until TS]     `dm list`)
        |
        |Raw events (build / sign / broadcast):
        |  event --kind N [--content TEXT]             build + sign an arbitrary event with the active
        |        [--tags JSON] [--created-at TS]        account. Prints the signed event; add --publish
        |        [--publish] [--relay URL[,URL…]]       (or --relay) to broadcast. --tags takes a JSON
        |                                                array-of-arrays, e.g. '[["t","nostr"]]'.
        |        [--content-file PATH|-] [--tag NAME=VALUE,…]
        |        [--pow BITS] [--client-tag|--no-client-tag]   mine it first | add or leave out amy's tag
        |        [--dry-run|--confirm] [--timeout SECS]  show, or ask, before sending (publish too)
        |  event --template JSON|- [--pow BITS]         sign an unsigned event exactly as written
        |        [--publish] [--relay URL[,URL…]]        (e.g. `pow mine`'s template_json)
        |  event EVENT-JSON|- [any of the above]       complete, change and sign events given as JSON
        |                                                (`amy event --help`)
        |  publish [EVENT-JSON…] [--relay URL[,URL…]]  broadcast pre-made signed events (verified
        |                                                first; reads stdin when the arg is omitted/`-`)
        |  publish --file PATH|- [--relay URL…]        stream many events to every relay at once,
        |          [--outbox]                            as they arrive (`amy publish --help`)
        |
        |  publish EVENT [--relay URL[,URL…]]          send a published event again, by its code: to
        |                                                --relay or where the app's Broadcast would
        |  ots stamp EVENT | list | upgrade             NIP-03: stamp an event's id, see the stamps
        |                                                waiting, publish the ones Bitcoin confirmed
        |  ots verify EVENT                             check an event's timestamp proofs
        |
        |Queries (filter flags shared by fetch/subscribe/count/sync/filter/store; the relay ones also
        |take filters as JSON with --filter JSON|-, or from stdin when no filter flag is given):
        |  fetch  [--kind K[,K]] [--author U[,U]]      one-shot query: collect until EOSE, print, exit.
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]    --author takes npub/hex/alias/NIP-05; --id
        |         [--since TS] [--until TS] [--limit N]  note/nevent/naddr/hex. `--tag &t=x` = has all.
        |         [--search TEXT] [--relay URL[,URL…]]   default --limit 100, --timeout 8s.
        |         [--limit-per-relay N] [--no-verify]
        |         [--timeout SECS]
        |  fetch CODE… [filter flags] [--refresh]      what an nevent, naddr, note, npub, name@domain…
        |                                                names, from where its author writes
        |  subscribe [<same filter flags as fetch>]    live stream: print each event as it arrives
        |         [--relay URL[,URL…]] [--timeout SECS]  (NDJSON). Runs until --timeout or interrupt.
        |         [--new] [--limit-events N]            only new events; stop after N.
        |  count  [<same filter flags as fetch>]        NIP-45 COUNT: per-relay match counts, no
        |         [--relay URL[,URL…]] [--timeout SECS]  event download; `total` merges them.
        |  sync   --relay URL[,URL…] [<filter flags>]   NIP-77 Negentropy reconcile with the local
        |         [--down] [--up] [--timeout SECS]       store (--down default; --up to push ours;
        |         [--dry-run] [--or-fetch]               both for bidirectional). --or-fetch pages a
        |                                                relay that has no NIP-77.
        |
        |For AI agents:
        |  mcp [--allow-publish]                       an MCP server on stdin/stdout with tools to look
        |                                                up, search and read; --allow-publish adds one
        |                                                that posts as the active account
        |
        |Encryption (active account's key):
        |  encrypt --to USER [TEXT] [--nip04]           NIP-44 (default) or NIP-04 encrypt. Reads
        |                                                stdin when TEXT is omitted or `-`.
        |  decrypt --from USER [CIPHERTEXT] [--nip04]   inverse of encrypt.
        |  gift wrap --to USER [EVENT-JSON]             NIP-59: seal + wrap an event, signed or not, for
        |         [--relay URL[,URL…]]                   USER (add --relay to broadcast the wrap).
        |  gift unwrap [GIFTWRAP-JSON]                  decrypt + unseal a kind:1059 wrap addressed
        |         [--allow-unverified]                  to the active account; a forged seal exits 1.
        |
        |${BlossomCommands.USAGE}
        |
        |${MediaCommands.USAGE}
        |
        |${VoiceCommands.USAGE}
        |
        |${GalleryCommands.USAGE}
        |
        |${CurlCommand.USAGE}
        |
        |Custom emoji packs (NIP-30, kind:30030 / 10030):
        |  emoji pack list [USER]                       a user's emoji packs (default self)
        |  emoji pack show PACK                         one pack and its emojis (PACK: your d tag,
        |                                                naddr1…, or 30030:<pubkey>:<d>)
        |  emoji pack create --title T [--description D] [--image URL] [--d DTAG]
        |  emoji pack edit PACK [--title T] [--description D] [--image URL]
        |  emoji pack delete PACK                       NIP-09 delete one of your packs
        |  emoji add PACK SHORTCODE URL [--private] [--replace]
        |  emoji remove PACK SHORTCODE[,…] [--private]
        |  emoji import PACK SOURCE [--private]         bulk add from a folder / .zip of images
        |      [--replace] [--server URL] [--dry-run]     (uploaded to Blossom, named by file) or a
        |                                                 `shortcode url` text list
        |  emoji list | use PACK | unuse PACK           your kind:10030 emoji list
        |
        |Mute sets (NIP-51 sets of words to hide, and your subscriptions to them):
        |  mute list [USER]                             whom and what you hide (kind 10000), private or public
        |  mute|unmute user USER… | word W[,W…]         hide people, words, hashtags, whole threads, or
        |                  | hashtag T… | thread EVENT…  show them again; kept encrypted, as in the app
        |  muteset list [USER]                          a user's mute sets (default self)
        |  muteset show SET                             one set, its words, and whether you subscribe
        |                                                (SET: your d tag, naddr1…, or <kind>:<pubkey>:<d>)
        |  muteset create --title T [--description D]   publish a new set; --subscribe also subscribes
        |      [--words W[,W…]] [--d DTAG] [--subscribe]
        |  muteset edit SET [--title T] [--description D]
        |  muteset add SET WORD[,…] | remove SET WORD[,…]
        |  muteset delete SET                           NIP-09 delete one of your sets
        |  muteset subscriptions                        the sets you subscribe to and whether each applies
        |  muteset subscribe SET [--relay URL] | unsubscribe SET
        |
        |Git (NIP-34; `amy git --help` has every flag):
        |  git init | announce --name N                 announce a repository (30617) and its branches (30618)
        |      [--clone URL,..] [--grasp HOST,..] [--private]
        |  git update REPO [--name N] [--clone URL,..]  change your announcement; the rest of it stays
        |  git list [USER] | show REPO [--counts]       repositories and one repository
        |  git explore [--following] [--hashtag T,..]   repositories others announce
        |  git follow|unfollow REPO | following [USER]  followed repositories (kind 10018)
        |  git grasp list [USER] | set|add|remove URL   GRASP hosting-server list (kind 10317)
        |  git refs REPO                                the signed branches, tags and default branch
        |  git state REPO [--branch n=c,..] [--tag n=c,..] [--head B]
        |      [--delete-branch B,..] [--delete-tag T,..] [--replace]
        |  git push-ref REPO --branch B --commit C      sign a branch and move it on the GRASP servers
        |  git tag REPO NAME BRANCH|COMMIT | delete-branch REPO BRANCH --yes
        |  git browse REPO [PATH] | cat REPO PATH       read a repository over git smart-HTTP
        |  git log REPO [--path P] | blame REPO PATH | show-commit REPO OID
        |  git grep REPO TEXT | find REPO NAME          search file contents or names
        |  git inbox [--needs-you|--unread|--all]       what waits on you in your and followed repositories
        |  git issue REPO --subject S [BODY]            open an issue (BODY from arg or stdin)
        |  git issues|patches|prs REPO [--open|..]      list them with status, title and labels
        |      [--label L,..] [--search TEXT] [--author USER] [--limit N]
        |  git thread|diff|checks TARGET                an item's discussion, changes with line numbers, or CI
        |  git pr REPO --local | --source URL --branch B | --commit TIP --clone URL,..
        |  git pr-update PR --local | --source URL | --commit TIP --clone URL,..
        |  git edit REPO --path P --message M (--file F | --text T | --delete)
        |  git translate LOCALE KEY=TEXT [KEY[one]=TEXT ..] [--native yes|no] [--unsure T,..] [--dry-run]
        |                                               fix Amethyst's translation of some strings, as a PR
        |  git translate-find TEXT [--locale L]         find a string by key or by the text the app shows
        |  git send REPO [BASE]                         a checkout's commits as a patch series
        |  git patch REPO [--file P] [--root]           one kind:1617 patch (format-patch/stdin)
        |  git checkout PR                              fetch a PR's latest commits onto a local branch
        |  git apply PATCH_ID [--series] [--check|--print]
        |  git merge PR_OR_PATCH [--yes]                merge it on the GRASP servers
        |  git comment TARGET [BODY] [--path F --line N[-M]]
        |  git resolve TARGET COMMENT | unresolve COMMENT
        |  git review TARGET ack|nack|concept-ack|concept-nack|changes-required [--summary S]
        |  git label [remove] TARGET LABEL,.. | rename TARGET TITLE | cover-note TARGET [TEXT]
        |  git open|applied|close|draft TARGET [MSG]    set its status (1630/1631/1632/1633)
        |
        |${PodcastCommands.USAGE}
        |
        |${Podcast20Commands.USAGE}
        |
        |${MusicCommand.USAGE}
        |
        |${LlamaGardenCommands.USAGE}
        |
        |Content (built by the app's shared commons templates; `amy <cmd> --help` for each):
        |  nest list|show|watch|chat|create|edit|close        NIP-53 audio rooms: find, host and run them
        |  nest presence|hand|leave|react               … take part in one
        |  nest role|remove|mute|kick|servers           … its people, and your audio servers
        |  live list|show|chat                          NIP-53 live streams
        |  calendar list|show|rsvps|going|export        NIP-52 events and calendars
        |  calendar event create|edit                   … publish or change an event
        |  calendar create|edit|add|remove|rsvp         … your calendars and answers
        |  geocache list|show|create|edit|found|log     geocaches: find, hide and log them
        |  geocache archive|unarchive|lock-ftf|hunt     … the owner's changes, and routes
        |  badge define|edit|delete|award|list|show     NIP-58 badges, and those worn (list --worn)
        |  badge received | accept AWARD | unaccept AWARD   the ones given to you
        |  community show|feed|queue|browse|post        NIP-72 moderated communities
        |  community join|leave|joined|define|rules|approve
        |  article publish|edit|draft|list|delete       NIP-23 articles and NIP-37 drafts
        |  highlight QUOTE --url|--event|--article      a NIP-84 highlight [--comment C]; list|delete
        |  wiki publish SLUG --title T [BODY]           a NIP-54 wiki article [--fork EVENT]
        |  wiki edit|topic|list|redirect|merge-request|delete   (`amy wiki --help`)
        |  goal create --amount SATS [DESCRIPTION]      a NIP-75 zap goal
        |  goal show EVENT | goal list [USER]           a goal and what it raised, someone's goals
        |  catallax arbiter create|list                 Catallax contract work: arbiter services
        |  catallax task create|edit|move|show|list     … task proposals, where they stand
        |  catallax bid TASK | catallax conclude TASK   … a worker's bid, the arbiter's ruling
        |  workout log|list|stats                       workout records and the My Fitness totals
        |  order quote|place|list|show                  Open Markets orders, private like DMs
        |  order request|status|ship ORDER              … the seller's side of one
        |  order pay|receipt|cancel ORDER               … paying it, telling the seller, calling it off
        |  classified publish|edit|status|delete        NIP-99 classified listings and their variations
        |  classified list|show                         a shop's listings
        |  classified collection|shipping|payment       a shop's collections, shipping and payment choice
        |  review write|list|delete                     reviews of products and sellers
        |  market list|bids                             NIP-15 stalls, products and auctions (read only)
        |  p2p list                                     NIP-69 peer-to-peer orders (read only)
        |  webbookmark save|list|delete                 NIP-B0 web bookmarks
        |  report EVENT|USER TYPE [REASON] [--block]    a NIP-56 report; --block also mutes the author
        |  report list EVENT|USER [--follows]           who reported it, and for what
        |  label EVENT|USER LABEL[,…] [--namespace NS]  a NIP-32 label (a hashtag by default)
        |  label list EVENT|USER | label find HASHTAG   labels on something; what your follows labeled
        |  user-status show|set|clear                   a NIP-38 user status
        |  edit EVENT TEXT                              a NIP-41 note edit (or proposal); list|accept
        |  poll list|vote|results                       NIP-88 polls and zap polls
        |  dvm list [--all]                             NIP-90 algo feeds, the ones alive
        |  dvm request DVM [--await] [--pay MAX_SATS]   ask one for a feed (and wait, and pay it)
        |  dvm result REQUEST                           the answer: event ids, or status + bolt11
        |  dvm favorite list | add|remove APP           favourite algo feeds
        |  app list [USER] | search [TEXT] | show APP   NIP-89 app handlers and who recommends them
        |  app recommend|unrecommend APP                NIP-89 app recommendations
        |  bookmark list|add|remove|migrate             the NIP-51 bookmark list (EVENT… [--private])
        |  bookmark group list|show|create|edit|add|remove|move|clone|delete   bookmark groups (30003)
        |  pin list|add|remove                          the notes pinned on your profile
        |  list list|show|create|edit|add|remove|clone|delete    people lists (kind 30000)
        |  list favorites | favorite LIST | unfavorite LIST      the lists and packs you favorited
        |  pack list|show|create|edit|add|remove|clone|delete|follow    follow packs (kind 39089)
        |  interest list|show|create|edit|add|remove|move|clone|delete  hashtag sets (kind 30015)
        |
        |${NsiteCommands.USAGE}
        |
        |${NappletCommands.USAGE}
        |
        |Releases (NIP-82: the desktop app's updater, Zapstore and Orchard):
        |  releases apps [SCOPE]                         apps published on Nostr
        |  releases list|latest APP                      an app's releases, or the current one's files
        |  releases download APP [--out FILE]            the file for this machine, hash-checked
        |  releases publish DIR --version X.Y.Z          sign + publish the release of every app with
        |        [--only desktop|android|flatpak]        files in DIR (desktop files; APKs as zsp
        |        [--listing] [--zapstore-yaml F]         does, apksig-checked; Flatpak bundles for
        |        [--blossom URL]                         Orchard). Amethyst's key only unless
        |        [--android-flavor F] [--android-abis A]  --any-key; --dry-run signs + prints
        |        [--notes-file F] [--url-base URL]       (`amy releases --help` for details)
        |        [--relay URL[,URL]] [--dry-run] [--any-key]
        |        [--new-listing] [--min-checked-sdk N]
        |
        |Software (NIP-82 apps and their downloads, read-only):
        |  software apps [USER|wss://RELAY]            apps someone published, or the ones on a relay
        |        [--author USER] [--limit N] [--relay URL[,URL]]
        |  software releases NADDR|APP-ID…|-           an app's releases, highest version first, with
        |        [--limit N] [--relay URL[,URL]]        their files
        |
        |Chess (Jester kind:30, as the app plays it):
        |  chess list [--open] [--my-turn]             your games, or --following, --global, --author
        |  chess challenge [--opponent USER]           open (or direct) a game; prints its game_id
        |        [--color white|black|random]
        |  chess show GAME_ID                         players, moves, whose turn, result
        |  chess move GAME_ID FROM TO                 play a move (e2 e4; promote with e7 e8q)
        |        [--offer-draw]
        |  chess resign GAME_ID                       resign a game you play
        |  chess accept-draw|claim GAME_ID            take a draw offer; claim an abandoned game
        |  chess await GAME_ID [--timeout SECS]       wait until it is your turn or the game ends
        |  chess play GAME_ID [--engine random|minimax] [--depth N] [--seed N]
        |        [--max-plies N] [--think-ms MS]      a bot plays your side until the game ends;
        |        [--timeout SECS]
        |                                              takes an open seat by moving in it
        |
        |Contacts (NIP-02 kind:3):
        |  follow USER… | unfollow USER…              edit your contact list, in one kind 3
        |  follow list [USER]                         whom you (or USER) follow
        |  follow quiet [--since DAYS]                your follows who stopped posting
        |  follow|unfollow hashtag TAG… | geohash G…  followed hashtags and places (kept private)
        |  follow hashtags | geohashes [USER]         list them
        |  feed list|show|create|edit|delete          your custom feeds (the apps' Home menu)
        |  nickname set USER [NAME] [--summary TEXT]  a private name and note for someone
        |  nickname show USER | clear USER | list
        |                                              (USER: npub|nprofile|hex|name@domain)
        |
        |Web of Trust network (NIP-85 consumer; files in ~/.amy/<account>/wot/):
        |  trust sync [--update|--full|--redownload]  download / update / full-check your 30382:rank
        |    [--observer USER] [--min-score N]         provider's cards into a local index (every
        |    [--timeout SECS]                          signature checked). Default: whatever is due.
        |  trust status [--observer USER]             local index: provider, entries, how many pass,
        |    [--min-score N]                           last sync, what is due, sizes. No network.
        |  trust check USER… [--observer USER]        known or stranger, and why (the rule behind the
        |    [--min-score N] [--timeout SECS]          DM tabs, Curated notifications, collapsed replies).
        |                                              --observer: another user's network, read-only.
        |  trust setup brainstorm [--private]         Brainstorm sign-up + point your kind:10040 at it.
        |    [--timeout SECS]                          (Other providers: trust provider set.)
        |  trust provider set KEY --relay URL         any other score provider, in place of yours
        |    [--service T[,T]] [--private]
        |  trust remove --yes                         no score provider: Web of Trust off
        |  trust copy USER [--private]                copy USER's public kind:10040 rows into yours:
        |    [--timeout SECS]                          the network as USER sees it (_@brainstorm.world).
        |
        |AI agent keys (NIP-FA, kind 12000; keys are read from a file or stdin, never printed):
        |  agent show                                 the keys, the default first, masked
        |  agent set URL [--key-file PATH|--key-stdin] add or replace URL's key (no flag: no key)
        |    [--default]                               (a new key goes last unless --default)
        |  agent test [URL]                           check the default key (or URL's): ok / rejected /
        |                                              unreachable (exit 1 unless ok)
        |  agent models [URL]                         the models that key can use, with prices
        |  agent default URL | remove URL | clear     reorder or drop keys (other tags are kept)
        |
        |Scheduled tasks (NIP-FB, kind 34817; amy edits them, never claims or runs one):
        |  schedule list                              every task, decrypted, with its next run
        |  schedule show [D]                          one task (D defaults to `observer`)
        |  schedule set [D] --cron EXPR [--tz ZONE]   when D runs; ZONE is an IANA name (default: the
        |    [--task NAME] [--paused]                  task's own, or this machine's for a new task)
        |  schedule pause [D] | resume [D]            stop runs / run again from now on
        |  schedule delete [D]                        NIP-09 deletion of the task's address
        |  schedule param set|add|remove NAME [VALUE…] [--task D]   the task's options
        |  schedule runner clear [D]                  your own devices run it again
        |  (both read and write your NIP-65 write relays only; tasks need more than half to answer)
        |
        |Web of Trust (GrapeRank):
        |  graperank [OBSERVER]                       crawl + score: subjective trust (0..1) over the
        |    [--min-rank N] [--offline]                follow/mute/report graph, then persist the result
        |    [--limit N] [--min-score X]               as local NIP-85 kind:30382 cards (ranks >=
        |    [--rigor X] [--attenuation X]             --min-rank, default 2). --offline skips the crawl.
        |    [--max-hops N] [--diagnose]               OBSERVER: npub|nprofile|hex|name@domain (self).
        |  graperank crawl [OBSERVER]                 network only: crawl the graph (kind 3/10000/1984/
        |    [--max-hops N] [--max-rounds N]           10002) into the local store, no scoring.
        |    [--no-preconnect] [--preconnect-cap N]    Idempotent — run a few times to load everything.
        |  graperank followers [OBSERVER]             network only: find who follows OBSERVER
        |  graperank score [OBSERVER]                 local only: score from the store + persist cards
        |                                              (= bare --offline; same flags). No network.
        |  graperank publish [OBSERVER]               push local cards to the operator relay(s) via a
        |    [--relay URL[,URL…]] [--timeout SECS]     NIP-77 up-sync (nothing re-scored), and refresh
        |    [--relay-concurrency N]                   the observer's kind:10040 when we hold their key.
        |  graperank rank USER [--provider PUBKEY]    read the kind:30382 cards about USER, one rank per
        |    [--refresh] [--timeout SECS]              provider; --refresh drains relays on a miss.
        |  graperank status                           read-only local inventory: record counts, cache
        |                                              freshness, operator state, cards per observer.
        |  graperank refresh [--down] [--up]          re-sync known authors' records (kind 0/3/10002/
        |    [--relay-concurrency N] [--author-chunk N] 1984) from their outboxes via NIP-77, so score
        |    [--min-authors N] [--report-limit N]       runs on current data. (`update` is the alias.)
        |    [--no-sync-deletions] [--timeout SECS]
        |  graperank register [PROVIDER]              declare a NIP-85 provider in your kind:10040
        |    [--service KIND:TAG] [--relay URL]        (default: self as 30382:rank at your 1st outbox).
        |    [--private]
        |  graperank unregister PROVIDER              remove matching entries from your kind:10040;
        |    [--service KIND:TAG] [--relay URL]        --service/--relay narrow, else all for that key.
        |  graperank providers [USER] [--refresh]     list a user's declared NIP-85 providers.
        |    [--timeout SECS]
        |  graperank operator                         operator keys (~/.amy/operator/): `relay URL…`
        |    [status | relay URL… | keys]              sets the publish target; `keys` maps observer
        |                                              -> service-key. (default: status)
        |  graperank probe                            alias for `relay probe` (the relay census).
        |
        |Follows-of-follows (social proof — the cheap counterpart to graperank):
        |  fof get USER                               USER's score: how many accounts you follow also
        |                                              follow them (single-hop social proof, not trust).
        |  fof list [--threshold N] [--limit N]       accounts ranked by that score — who's most
        |                                              followed inside your network (default N: 1 / 50).
        |  fof sync [--timeout SECS]                  refresh your follows' kind:3 from the index relays
        |                                              so the next get/list is current (`wot` = alias).
        |
        |Payments: money is spent only with --with, or by a pay/send verb; those take --dry-run.
        |Exit 124 `payment_unconfirmed` = it may still go through: never pay again. Every group
        |lists its flags with --help.
        |
        |Zaps (NIP-57, NIP-B1):
        |  zap user USER SATS               sign the zap request, fetch a BOLT11 from USER's
        |    [--comment X]                     LN service (not paid unless --with)
        |    [--anon|--private|--nonzap]
        |    [--with WALLET] [--dry-run]     WALLET: NDEBIT, debit[:NAME], nwc[:WALLET] or
        |    [--timeout SECS]                  cashu[:MINT] (BOLT12 first when an nwc one pays offers)
        |  zap event EVENT SATS              same for an event (hex, note1, nevent1, naddr1);
        |    [--poll-option N] [...]           splits honored, --poll-option votes in a poll
        |  zap list EVENT                    an event's zaps over every rail, checked, and the total
        |  zap received [USER]               zaps USER (you) got, and who sent most
        |  zap verify EVENT                  judge one zap
        |
        |Cashu wallet (NIP-60 / NIP-61):
        |  cashu wallet create|edit|show     the wallet, its mints and its nutzap advertisement
        |  cashu sync | balance | history    pull it off the relays; what it holds, what moved
        |  cashu receive | send              lightning, tokens and nutzaps, in and out
        |  cashu move SATS --from M --to M   move ecash between mints
        |  cashu token show|redeem TOKEN     look at a token, or melt it to a lightning address
        |  cashu mint list|ping|info         find a mint, probe one
        |
        |Cashu wallet (NIP-60/61, `amy cashu --help`):
        |  cashu wallet|balance|receive|send|mint|…    ecash wallet, mints, nutzaps
        |
        |Nostr Wallet Connect (NIP-47):
        |  nwc add URI [--name N]            store a wallet (secret kept like the account key)
        |  nwc list|remove|export            stored wallets; export prints the secret URI
        |  nwc info|balance|budget           what the wallet is, holds and may still spend
        |  nwc history [--wallet W]          list_transactions [--offset N] [--limit N] [--type T]
        |  nwc pay BOLT11|LNADDRESS          pay_invoice [--sats N] [--wallet W] [--dry-run]
        |  nwc lookup INVOICE|HASH           was it paid? [--await]
        |  nwc keysend NODE SATS             pay a node without an invoice [--dry-run]
        |  nwc invoice SATS                  make_invoice [--description S] [--wallet W]
        |  nwc listen                        payment notifications, one JSON object per line
        |  nwc backup status|publish|…       the encrypted wallet backup shared with other apps
        |
        |On-chain wallet and zaps (NIP-BC):
        |  onchain balance|address|history   your Taproot address, what it holds and what moved
        |  onchain fees                      current fee rates
        |  onchain send ADDRESS SATS|--max   pay a Bitcoin address [--fee-rate N] [--dry-run]
        |  onchain zap user|event TARGET SATS pay their Taproot address, publish the kind:8333
        |    [--fee-rate N] [--max-fee SATS]   receipt (--explorer URL: another Esplora)
        |    [--comment X] [--dry-run]
        |
        |Payment targets (NIP-A3):
        |  payment-targets list [USER]       a user's kind:10133 targets (yours by default)
        |  payment-targets add TYPE AUTH     add one (btc→bitcoin, cashapp→cashme), publish
        |  payment-targets remove TYPE AUTH  remove one, publish
        |
        |BOLT12 zaps (NIP-B1):
        |  bolt12 decode LNO1|LNP1           decode a BOLT12 offer or payer proof
        |  bolt12 verify EVENT               validate a kind:9736 zap
        |  bolt12 offer get [USER]           a user's kind:10058 offers (yours by default)
        |  bolt12 offer set|add|remove LNO1… edit your own kind:10058 offer list
        |  bolt12 offer clear --yes          empty it
        |  bolt12 intent [event] TARGET SATS sign a 9737 intent; prints its payer_note
        |    --offer LNO1 [--comment X]        (pay the offer out-of-band with that note;
        |    [--anon]                          --anon signs with a throwaway key)
        |  bolt12 zap --intent JSON          wrap a signed intent + settled proof into a
        |    --proof LNP1 [--anon-key HEX]     kind:9736, validate, and publish
        |
        |CLINK Offers:
        |  offer info NOFFER                          decode a noffer1… pointer (local, no network)
        |  offer discover NIP05                       the offer a name@domain advertises
        |  offer pay NOFFER --with WALLET             request an invoice AND settle it with an
        |    [--amount SATS] [--timeout SECS]          NDEBIT, debit[:NAME], nwc[:WALLET] or
        |    [--max-amount SATS] [--dry-run]           cashu[:MINT] (a variable-price offer pays up
        |                                              to --max-amount)
        |  offer request NOFFER [--amount SATS]       kind:21001 round-trip: ask the service for a
        |    [--follow] [--timeout SECS]               fresh BOLT11 (amount required for spontaneous
        |                                              offers, else the pointer's fixed price;
        |                                              --follow chases a moved offer)
        |
        |CLINK Debits:
        |  debit info NDEBIT                          decode an ndebit1… pointer (local, no network)
        |  debit add NDEBIT | list | remove DEBIT     pointers kept for `--with debit[:NAME]`
        |  debit pay NDEBIT|DEBIT BOLT11              kind:21002 round-trip: ask the wallet to pay the
        |    [--amount SATS] [--timeout SECS]          invoice; prints the preimage or a GFY error
        |    [--dry-run]
        |  debit budget NDEBIT|DEBIT --amount SATS    authorize a spending budget; omit --frequency
        |    [--frequency day|week|month] [--timeout SECS] for a one-time budget
        |
        |Search (NIP-50):
        |  search user QUERY [--limit N]              search kind:0 profiles, closest names first
        |                    [--timeout SECS]          (a key or name@domain gives that person)
        |                    [--relay URL[,URL…]]
        |                    [--sort newest]
        |  search note QUERY [--limit N]              search event content, best match first
        |                    [--kind K[,K…]]           (the app's syntax: from:, #tag, since:…;
        |                    [--timeout SECS]           default every kind the app renders)
        |                    [--relay URL[,URL…]]
        |                    [--sort newest]           uses your kind:10007 search-relay
        |                                              list, falls back to Amethyst defaults
        |
        |  search emoji QUERY | search all QUERY      custom emojis | people and notes
        |      all: [--relay URL[,URL…]] [--local] [--follows] [--include-muted] [--timeout SECS]
        |
        |Direct messages (NIP-17):
        |  dm rooms [--known|--requests] [--unread]   your conversations; `amy dm --help` has every flag
        |  dm list [USER] [--room R[,R…]] [--type T]  decrypted messages, oldest first (newest 50)
        |          [--since WHEN] [--search TEXT] [--limit N] [--nip04]
        |  dm show EVENT_ID                           one message with its reactions
        |  dm watch|await [USER] [--match TEXT]       print messages as they arrive / wait for one
        |  dm send R[,R…] TEXT [--subject S]          send a gift-wrapped DM; several people make a
        |    [--reply-to EVENT_ID] [--expire WHEN]     group room; --strict: kind:10050 inboxes only
        |  dm send-file R[,R…] --file PATH            encrypt + upload to Blossom + publish kind:15
        |  dm send-file R[,R…] URL --key HEX --nonce HEX    reference an uploaded file
        |  dm get-file EVENT_ID --out PATH            download, check and decrypt one
        |  dm react EVENT_ID EMOJI [--remove]         react to a DM; dm delete EVENT_ID takes one back
        |  dm rename|pin|mark-read R[,R…]             name a group room, pin a room, move the read marker
        |  dm draft save|list|delete                  encrypted drafts the app shows in the room
        |
        |Relay groups (NIP-29; flags in `amy relaygroup --help`):
        |  ADDR: RELAY GID, naddr1…, RELAY'GID or a web address
        |  relaygroup list [add|remove ADDR]     joined groups (from kind:10009)
        |  relaygroup browse|tree RELAY               every group a relay hosts
        |  relaygroup discover [--hashtag T] …        groups across relays, by topic, place or follows
        |  relaygroup info|share ADDR                 a group's metadata + roster, or its link
        |  relaygroup create RELAY --name NAME        create a group (publishes 9007+9002)
        |  relaygroup join ADDR [--code CODE]         request to join (kind 9021); also an naddr1… link
        |  relaygroup leave ADDR                      leave (kind 9022)
        |  relaygroup message ADDR TEXT               post a kind-9 chat to the group, as the app does
        |  relaygroup messages ADDR [--limit N]       the group's recent messages
        |  relaygroup topics ADDR                     the forum's topics; topic, topic-post and
        |                                             topic-comment read and write one (`threads`, `thread` too)
        |  relaygroup talk ADDR                       your way into its LiveKit audio/video room
        |  relaygroup await message|member|metadata … wait for one of them (exit 124 on timeout)
        |  relaygroup edit ADDR [--name N] …          edit metadata (kind 9002, admin); keeps the rest
        |  relaygroup archive|unarchive ADDR          Buzz: hide a channel, or bring it back
        |  relaygroup invite ADDR [--code CODE]       the invite link, with a code when it needs one
        |  relaygroup requests|log ADDR               who waits to be let in; what moderators did
        |  relaygroup participants ADDR               who is in the audio room (39004)
        |  relaygroup put-user ADDR USER[,USER…] add/promote users (kind 9000)
        |  relaygroup remove-user ADDR USER[,…]  kick users (kind 9001)
        |  relaygroup pin|unpin ADDR REF              pin an event, or unpin it
        |  relaygroup pins ADDR                       the pinned messages
        |  relaygroup delete-event ADDR ID[,ID…] remove messages (kind 9005)
        |  relaygroup delete ADDR                     delete the group (kind 9008)
        |  relaygroup moved [ADDR]               other relays its admins or your follows list it on
        |  relaygroup move ADDR NEW_RELAY             point your list at the group's new relay
        |
        |Public chats (NIP-28 channels, ephemeral rooms, live-activity chat, geohash cells):
        |  chat send CHANNEL TEXT|- [--reply-to ID]   post as the app's chat composer does
        |  chat list CHANNEL [--limit N] [--activity] the newest messages
        |  chat listen CHANNEL [--seconds N]          what arrives live (ephemeral rooms aren't stored)
        |  chat show|join|leave|mute|unmute CHANNEL   see `amy chat --help`
        |  chat create|edit|browse|joined|hide-message|mute-user …
        |  geochat send GEOHASH TEXT [--as-self]      your per-cell identity, 8-bit PoW
        |  geochat react GEOHASH EVENT [REACTION]     react to a message `listen` heard
        |  geochat listen|presence|join|leave|joined|relays|cells|keys|nick …
        |                                             see `amy geochat --help`
        |
        |Buzz (block/buzz agent workspaces — NIP-29 dialect):
        |  buzz join URL                              redeem a workspace invite link
        |  buzz invite RELAY [--ttl S] [--max-uses N] mint one (owner/admin)
        |  buzz invites RELAY                         channels someone added me to; invites accept/decline RELAY GID
        |  buzz channels RELAY [--add-all]            the channels I am in; put them all on my list
        |  buzz workspaces [list|add|remove RELAY]    the workspaces console, personas and dm list read
        |  buzz profile-share RELAY                   my profile on a workspace
        |  buzz post RELAY GID <text>                 post a channel message (kind 9) [--mention --file --cw …]
        |  buzz reply RELAY GID MSG <text>            reply in a thread
        |  buzz edit RELAY GID MSG <text>             edit a message; its attachments stay
        |  buzz read RELAY GID [--limit N]            read recent workspace messages
        |  buzz thread RELAY GID MSG                  one whole thread
        |  buzz react/delete RELAY GID MSG …          react to, or remove, a message
        |  buzz mentions/membership RELAY [--live S]  my mentions; notices of being added or removed
        |  buzz send-later schedule/list/status/cancel …  messages the relay posts later
        |  buzz report file/list/resolve RELAY …      report to the moderators; work their queue
        |  buzz forum post/comment/vote/read RELAY GID …  forum channels
        |  buzz canvas get/set RELAY GID …            a channel's canvas
        |  buzz huddle RELAY GID                      the voice huddles live now
        |  buzz dm list/open/hide/unhide/add-member … Buzz DMs
        |  buzz community members/add/remove/role/grant/icon/ban/timeout RELAY …  the community roster
        |  buzz attest AGENT [--kind K]               issue a NIP-OA attestation (offline)
        |  buzz attest hold TAG_JSON/show/clear       the attestation my owner gave me
        |  buzz console [--relays R,R]                aggregate my kind-44200 agent turn metrics
        |  buzz observe RELAY [--live SECS]           my agents' live telemetry
        |  buzz personas [--relays R,R]               list my kind-30175 personas
        |  buzz persona set/show/delete SLUG …        create, change, read or delete one
        |  buzz job request RELAY <text>              file an agent job (kind-43001)
        |  buzz job list/show/cancel/upvote RELAY …   track agent jobs (43001-43006)
        |  buzz workflow def/defs RELAY --channel GID publish, or list, workflow definitions (kind-30620)
        |  buzz workflow trigger RELAY WFID …         trigger a Buzz workflow run (kind-46020)
        |  buzz workflow run RELAY --exec CMD …       run the workflow runner (agent work → approval gate)
        |  buzz workflow approve/deny RELAY RUNID     grant/deny a run's approval gate (46030/46031)
        |  buzz agent up RELAY --repo DIR --approver NPUB  one-command gated runner (bundled wrapper)
        |  buzz agent doctor [--repo DIR]             preflight the host: gh token + branch protection
        |  buzz agent serve RELAY --exec CMD          run a parallel backlog scheduler (worktree-isolated)
        |  buzz agent grant/retire/grants …           my agents' role grants to groups (kind 30181)
        |
        |Marmot (MLS group messaging):
        |  marmot key-package publish                 publish a fresh KeyPackage
        |  marmot key-package status                  which device gets your invites
        |  marmot key-package check NPUB              fetch NPUB's KeyPackage from relays
        |  marmot tree-blobs list|maintain [--now T]  ratchet tree blobs kept for Welcomes by reference
        |  marmot pq-key show|pins|alerts             this account's post-quantum key, peers' pinned keys
        |  marmot pq-suite show|on|off                this account's post-quantum suite (0x0020), on by default
        |  marmot pq-key confirm NPUB HASH            trust a peer's new post-quantum key
        |  marmot group pq-status GID                 the group's identity proofs and members' keys
        |  marmot group require-pq GID [--drop-v2]    require the post-quantum proof 0x8011 (admin)
        |
        |  marmot group create [--name NAME]          create a group (self-only unless --invite)
        |    [--description TEXT] [--image FILE] [--media] [--invite NPUB[,NPUB]]
        |  marmot group list [--known|--requests]     list joined groups with unread counts and settings
        |    [--unread]
        |  marmot group read GID|--all                mark read, here and on your linked devices
        |  marmot group pin|mute|archive GID [on|off] this chat's settings
        |  marmot group show GID                      print full group details
        |  marmot group members GID                   print members
        |  marmot group admins GID                    print admins
        |  marmot group add GID NPUB [NPUB...]        fetch KPs and invite
        |  marmot group rename GID NAME               commit a rename
        |  marmot group set-description GID TEXT      commit a new description (name kept; alias: describe)
        |  marmot group promote GID NPUB              add admin
        |  marmot group demote GID NPUB               remove admin
        |  marmot group set-retention GID SECS        set disappearing messages (0 disables)
        |  marmot group remove GID NPUB               remove member
        |  marmot group leave GID                     self-remove
        |  marmot group invites [--all]               invitations waiting for an answer (--all: answered too)
        |  marmot group accept GID                    accept an invitation, here and on linked devices
        |  marmot group decline GID                   decline (leave); linked devices leave too
        |  marmot group disband GID --yes             end the group for everyone (irreversible)
        |
        |  marmot message send GID TEXT|-             publish kind:9 inner event into the group
        |  marmot message list GID [--limit N]        dump decrypted inner events
        |    [--since T] [--before T] [--author USER] [--kind N]
        |  marmot message show GID EVENT_ID           one message with its edits, reactions and poll results
        |  marmot message watch GID|--all             print each new event as it arrives
        |  marmot message react GID EVENT_ID EMOJI    publish kind:7 reaction; unreact takes it back
        |  marmot message delete GID EVENT_ID…        publish kind:5 deletion targeting inner events
        |  marmot message poll|vote|poll-results GID  polls
        |  marmot media enable|send|get GID           encrypted attachments
        |
        |  marmot await key-package NPUB              (all await verbs take --timeout SECS, default 30;
        |  marmot await group --name NAME              exit 124 on timeout)
        |  marmot await member GID NPUB
        |  marmot await admin GID NPUB
        |  marmot await message GID [--match TEXT] [--author USER] [--kind N] [--after EVENT_ID]
        |  marmot await reaction|edit|delete|vote GID EVENT_ID
        |  marmot await removed|disbanded GID         also: retention GID SECS
        |  marmot await rename GID --name NAME
        |  marmot await epoch GID [--min N]
        |
        |  marmot devices enable|disable              the device-group switch (off by default)
        |  marmot devices list                        this account's linked devices
        |  marmot devices sync [--timeout SECS]       pairing + catch-up + device-group duties
        |  marmot devices link --new|--existing       link with the seven emoji
        |      [--confirm yes|no|stdin] [--code-file PATH] [--label L] [--timeout SECS] [--settle SECS]
        |  marmot devices remove SLOT                 remove a linked device
        |
        |  marmot reset [--yes]                       wipe all local MLS/KeyPackage state (destructive)
        |
        |  concord create --name NAME [--about T] [--relays wss://a,wss://b]
        |                                             create an encrypted Concord Channel community
        |  concord list                               list joined Concord communities
        |  concord import|publish-list                this account's encrypted Community List (kind 33302)
        |  concord metadata COMMUNITY [--name N] …    rename, describe, picture, relays
        |  concord members COMMUNITY                  the Guestbook: who is in, latest Join/Leave/Kick
        |  concord channels COMMUNITY                 list a community's channels
        |  concord send COMMUNITY CHANNEL TEXT        post a message (CHANNEL = general|name|id)
        |  concord read COMMUNITY CHANNEL [--limit N]  read a channel's messages
        |  concord edit|delete|react|unreact|reply|hide COMMUNITY CHANNEL ID …
        |                                             act on a message (ID from `read`)
        |  concord media|pins|pin|unpin|typing …      attachments, the Pin List, a typing heartbeat
        |  concord channel create|rename|delete|move|privatize|publicize|rekey COMMUNITY …
        |  concord category create|rename|delete COMMUNITY …
        |  concord roles|role|grant|admin COMMUNITY … roles, who holds them, "Make admin"
        |  concord ban|unban|kick COMMUNITY USER      moderation; a ban cuts their private channels
        |  concord refound|rekey|recover …            rotate the keys, follow a rotation, rejoin
        |  concord timer|dissolve COMMUNITY …         disappearing messages; close it for good
        |  concord await message|member|invite …      block until it arrives (exit 124 on timeout)
        |  concord invite COMMUNITY [--base URL]      mint + publish a shareable invite link
        |  concord links COMMUNITY                    the links you minted
        |  concord preview URL                        what a link opens, without joining
        |  concord invite COMMUNITY --to USER         send a Direct Invite (giftwrapped bundle)
        |  concord invites                            list Direct Invites waiting for you
        |  concord accept|decline WRAP-ID             join from / discard a Direct Invite
        |  concord revoke COMMUNITY TOKEN|URL         retire a link you minted (vsk=9 tombstone)
        |  concord join URL                           redeem an invite link and save the community
        |  concord leave|block|unblock COMMUNITY      leave it; never list its Direct Invites
        |
        |  cordn coordinator add --coordinator PK --relay URL[,URL]
        |                                             remember one (it has no other address)
        |  cordn coordinator discover|list|info       find announced ones; what we know; MCP initialize
        |  cordn coordinator relabel|forget|purge     purge --yes also deletes its groups here
        |  cordn keypackage publish [--last-resort] [--count N]
        |                                             attributable: names this npub (§8.4)
        |  cordn keypackage list|check|maintain|withdraw    ours on the coordinator, who can be invited
        |  cordn group create --name N [--gid GID] [--admin PK[,PK]] [--invite PK[,PK]]
        |  cordn group list|info|edit|remove-member   metadata, members, unread, exposure
        |  cordn invite --pubkey PK[,PK] [--gid GID]  take their KeyPackage, commit, leave a Welcome
        |  cordn request --gid GID | --ref cordn1…    ask to join (§8.1)
        |  cordn requests list|accept|decline         answer askers (admins, once a group names any)
        |  cordn welcomes                             open invitations without joining
        |  cordn join|decline --gid GID | --all       accept or refuse one
        |  cordn send --text "…" [--gid GID]          a chat message, reply, reaction, edit, attachment…
        |  cordn fetch | watch [--timeout SECS]       drain the stream and print it / hold it open
        |  cordn messages|read [--gid GID]            the room as stored here; mark it read
        |  cordn media get --id MSG --out PATH        download and decrypt an attachment
        |  cordn poll create|show, vote, calendar list, rsvp
        |  cordn backup export|import                 one encrypted file
        |  cordn migrate export|import|status|resume  move this home to another device
        |  cordn ref encode --gid GID [--coordinator PK] [--relay URL[,URL]]
        |                                             build a cordn1… group reference
        |  cordn ref decode REF                       read one back
        |  cordn exposure --coordinator PK [--groups N] [--published]
        |                                             what that coordinator would learn (spec/00.md §8)
        |
        |More in these groups, listed by `amy <group> --help`:
        |  marmot media, message edit|reply|poll|vote|report, group settings, devices, reset
        |  concord moderation, roles, private channels, pins, media; buzz forum, canvas, community
        |  git edit|review|merge|resolve; relaygroup pins; poll results; dm react|delete; chess
        |  accept-draw|claim; nsite and napplet publish|serve|list; blossom media|report;
        |  cordn watch|migrate; cyberspace; sno
        |
        |Local event store (shared, under `~/.amy/shared/`):
        |  Backend selected by AMY_STORE: sqlite (default; `shared/events.db`)
        |  or fs (`AMY_STORE=fs`; the `shared/events-store/` tree). SQLite is
        |  far more compact at scale — the FS tree spends one file per index
        |  posting, so large crawls balloon on disk.
        |  store stat                                 event count + disk usage (kind histogram/mtime on fs)
        |  store sweep-expired                        delete events past their NIP-40 expiration
        |  store scrub                                fs: rebuild idx/ from canonical events; sqlite: no-op
        |  store compact                              fs: drop dangling idx entries; sqlite: VACUUM
        |  store reindex-fts                          rebuild the NIP-50 search index (after a searchable-kinds change)
        |  store query [<filter flags>] [--count] [--ids]   the stored events a filter matches
        |  store import FILE|- | store export [FILE|-] [<filter flags>] [--out FILE]   NDJSON (.gz too)
        |  store delete <filter flags> --yes          drop matching events from this store only
        |  store missing-outbox                       authors with events but no kind:10002
    """.trimMargin()
