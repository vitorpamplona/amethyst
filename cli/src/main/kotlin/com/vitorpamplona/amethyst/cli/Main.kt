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

import com.vitorpamplona.amethyst.cli.commands.AdminCommand
import com.vitorpamplona.amethyst.cli.commands.AgentCommands
import com.vitorpamplona.amethyst.cli.commands.AppRecommendationCommand
import com.vitorpamplona.amethyst.cli.commands.ArticleCommands
import com.vitorpamplona.amethyst.cli.commands.AwaitCommands
import com.vitorpamplona.amethyst.cli.commands.BadgeCommands
import com.vitorpamplona.amethyst.cli.commands.BlossomCommands
import com.vitorpamplona.amethyst.cli.commands.Bolt12Commands
import com.vitorpamplona.amethyst.cli.commands.BunkerCommand
import com.vitorpamplona.amethyst.cli.commands.BuzzCommands
import com.vitorpamplona.amethyst.cli.commands.CalendarCommands
import com.vitorpamplona.amethyst.cli.commands.ChatCommands
import com.vitorpamplona.amethyst.cli.commands.ChessCommands
import com.vitorpamplona.amethyst.cli.commands.ClassifiedCommand
import com.vitorpamplona.amethyst.cli.commands.CommunityCommands
import com.vitorpamplona.amethyst.cli.commands.ConcordCommands
import com.vitorpamplona.amethyst.cli.commands.CordnCommands
import com.vitorpamplona.amethyst.cli.commands.CountCommand
import com.vitorpamplona.amethyst.cli.commands.CreateCommand
import com.vitorpamplona.amethyst.cli.commands.CurlCommand
import com.vitorpamplona.amethyst.cli.commands.CyberspaceCommands
import com.vitorpamplona.amethyst.cli.commands.DebitCommands
import com.vitorpamplona.amethyst.cli.commands.DecodeCommand
import com.vitorpamplona.amethyst.cli.commands.DecryptCommand
import com.vitorpamplona.amethyst.cli.commands.DeleteCommand
import com.vitorpamplona.amethyst.cli.commands.DmCommands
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
import com.vitorpamplona.amethyst.cli.commands.ListCommands
import com.vitorpamplona.amethyst.cli.commands.LoginCommand
import com.vitorpamplona.amethyst.cli.commands.LogoffCommand
import com.vitorpamplona.amethyst.cli.commands.MarmotDevicesCommands
import com.vitorpamplona.amethyst.cli.commands.MarmotMediaCommands
import com.vitorpamplona.amethyst.cli.commands.MarmotPqCommands
import com.vitorpamplona.amethyst.cli.commands.MarmotPqSuiteCommand
import com.vitorpamplona.amethyst.cli.commands.MarmotResetCommand
import com.vitorpamplona.amethyst.cli.commands.MarmotTreeBlobCommands
import com.vitorpamplona.amethyst.cli.commands.McpCommand
import com.vitorpamplona.amethyst.cli.commands.MessageCommands
import com.vitorpamplona.amethyst.cli.commands.MusicCommand
import com.vitorpamplona.amethyst.cli.commands.MuteSetCommands
import com.vitorpamplona.amethyst.cli.commands.NamecoinCommand
import com.vitorpamplona.amethyst.cli.commands.NappletCommands
import com.vitorpamplona.amethyst.cli.commands.NestCommands
import com.vitorpamplona.amethyst.cli.commands.NipCommand
import com.vitorpamplona.amethyst.cli.commands.NotesCommands
import com.vitorpamplona.amethyst.cli.commands.NotificationsCommand
import com.vitorpamplona.amethyst.cli.commands.NsiteCommands
import com.vitorpamplona.amethyst.cli.commands.NwcCommands
import com.vitorpamplona.amethyst.cli.commands.OfferCommands
import com.vitorpamplona.amethyst.cli.commands.OnchainCommands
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
import com.vitorpamplona.amethyst.cli.commands.VerifyCommand
import com.vitorpamplona.amethyst.cli.commands.WebBookmarkCommand
import com.vitorpamplona.amethyst.cli.commands.WikiCommand
import com.vitorpamplona.amethyst.cli.commands.WorkoutCommand
import com.vitorpamplona.amethyst.cli.commands.ZapCommand
import com.vitorpamplona.amethyst.cli.commands.ZapGoalCommand
import com.vitorpamplona.amethyst.cli.commands.cashu.CashuCommands
import com.vitorpamplona.amethyst.cli.commands.cashu.CashuMintCommands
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

/** The commands, or command and verb, with a `--jsonl` form: their result is events, and each has an [Output.event] or a stream. */
private val JSONL_COMMANDS = setOf("event", "fetch", "subscribe", "filter", "gift wrap", "gift unwrap", "pow mine", "verify", "blossom list")

/** The commands that never answer a relay's NIP-42 challenge, so `--auth` / `--no-auth` would say nothing there. */
private val NO_AUTH_VERBS = setOf("use", "status", "whoami", "init", "store", "verify", "key", "kind", "sno", "cyberspace", "namecoin")

/** The commands that work on their arguments alone: no account, no relays, no `~/.amy`. */
private val STATELESS_VERBS = setOf("decode", "encode", "verify", "key", "filter", "nip", "kind", "sno", "cyberspace", "namecoin")

/** `family verb` pairs that are as stateless as [STATELESS_VERBS], in families that are not. */
private val STATELESS_SUBVERBS = setOf("relay info", "cashu mint", "offer info", "debit info")

/** `key export` and its alias are the `key` verbs about an account's key. */
private val KEY_EXPORT = setOf("key export", "key default")

/** Whether [command] runs with an account, and so can run with a one-off key instead. */
private fun usesAccount(command: List<String>): Boolean {
    val pair = command.take(2).joinToString(" ")
    return pair in KEY_EXPORT || (command.first() !in STATELESS_VERBS && pair !in STATELESS_SUBVERBS)
}

private suspend fun dispatch(globals: GlobalArgs): Int {
    // `amy help CMD` is `amy CMD --help`.
    val asksHelp = globals.help || globals.command.firstOrNull() == "help"
    val command = if (globals.command.firstOrNull() == "help") globals.command.drop(1) else globals.command
    if (command.isEmpty()) {
        if (asksHelp) return Output.help(usageText())
        val code = Output.error("bad_args", "no subcommand given")
        printVerbList()
        return code
    }

    val head = command[0]
    // A help request prints the command's usage and does nothing else: no other argument reaches the
    // command, so none can forget to honour it. Only a marmot group keeps its place, for its own usage.
    val tail =
        when {
            !asksHelp -> command.drop(1).toTypedArray()
            head == "marmot" && command.getOrNull(1) in MARMOT_GROUPS -> arrayOf(command[1], HELP_FLAG)
            else -> arrayOf(HELP_FLAG)
        }
    if (globals.mode == Output.Mode.JSONL && !asksHelp && head !in JSONL_COMMANDS && "$head ${command.getOrNull(1)}" !in JSONL_COMMANDS) {
        throw BadArgs("--jsonl prints bare events, which `$head` has none of (${JSONL_COMMANDS.joinToString(", ")}); use --json")
    }

    if (globals.auth != null && !asksHelp && head in NO_AUTH_VERBS) throw BadArgs("--auth and --no-auth are for commands that use relays, and `$head` logs in to none")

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
        "kind" -> return KindCommand.run(tail)
        "sno" -> return SnoCommands.dispatch(tail)
        "cyberspace" -> return CyberspaceCommands.dispatch(tail)
        "namecoin" -> return NamecoinCommand.dispatch(tail)
    }

    // `relay info URL` is a stateless NIP-11 fetch — no account needed. The
    // rest of `relay …` (add/list/publish-lists) operates on the account and
    // falls through to the normal path below.
    if (head == "relay" && tail.firstOrNull() == "info") {
        return RelayCommands.info(tail.drop(1).toTypedArray())
    }

    // `cashu mint ping|info URL` is a stateless NIP-60 /v1/info probe — no
    // account, no relays. The rest of `cashu …` operates on the account.
    if (head == "cashu" && tail.firstOrNull() == "mint") {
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

        "emoji" -> {
            EmojiCommands.dispatch(dataDir, tail)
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

        "workout" -> {
            WorkoutCommand.dispatch(dataDir, tail)
        }

        "classified" -> {
            ClassifiedCommand.dispatch(dataDir, tail)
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
        |  identity:    init create login logoff whoami use status settings
        |  primitives:  decode encode verify key filter nip kind pow namecoin
        |  events:      event publish fetch subscribe count sync encrypt decrypt gift
        |  social:      notes delete notifications profile follow unfollow search zap dm outbox muteset
        |  groups:      marmot relaygroup concord cordn geochat chat
        |  relays:      relay admin serve store
        |  trust:       trust graperank fof
        |  media/sites: blossom emoji nsite napplet podcast podcast20 git
        |  http:        curl http-auth
        |  content:     nest calendar geocache relay-member badge community article highlight wiki
        |               goal workout classified music webbookmark report label user-status edit poll
        |               dvm app bookmark pin list pack
        |  releases:    releases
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

/** The `marmot` sub-verbs that are groups with a usage text of their own. */
private val MARMOT_GROUPS = setOf("key-package", "pq-key", "pq-suite", "group", "message", "media", "tree-blobs", "devices", "await")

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
        |  status                                     who is signed in and what each account has
        |                                              saved locally (no keychain prompt, no network;
        |                                              store size lives in `store stat`)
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
        |                                for any pubkey); exit 124 on timeout
        |  pow bench                    hash rate + expected seconds at 16/20/24/28 bits
        |  key generate                 mint a fresh keypair (nsec + npub + hex)
        |  key public NSEC|HEX          derive the public key from a secret key
        |  key encrypt NSEC|HEX [--logn N]      NIP-49 encrypt to ncryptsec1… (asks for the password)
        |  key decrypt NCRYPTSEC        NIP-49 decrypt back to a secret key
        |  key validate NPUB|HEX        whether a public key is a point on the curve
        |  key expand HEX               left-pad a short hex key to 64 digits
        |  key export [--ncryptsec]     the active account's own private key (needs an account)
        |  filter [--kind …] [--author …]   assemble + print a NIP-01 filter JSON from the
        |         [--id …] [--tag …] …        same flags fetch/subscribe use (no query sent);
        |         [--as req|count]             --as prints the websocket message
        |  filter EVENT|- [filter flags]    print the events that match, one per line
        |  nip N                        show a NIP (repo first, then a Nostr wiki/long-form fallback)
        |  nip [list]                   list the NIPs of the repo's index, with their titles
        |  nip open N                   open a NIP's page in the browser
        |  kind N|NAME                  look up an event kind's label + NIP (number, or search by name)
        |  sno <parse|work|verify>      Simple Nostr Objects (DECK-0003): validate, price, verify an avatar
        |  cyberspace <coord|region>    Cyberspace places (§2), region keys (§7.2), hint boxes
        |    <hint|open|sweep>          (§7.7), and opening or sweeping for a bag (§7.6)
        |  namecoin resolve IDENT       resolve a Namecoin identifier (.bit, d/, id/, alice@x.bit)
        |    [--server URL[,URL]]         to a Nostr pubkey + relays via the Namecoin blockchain
        |    [--timeout SECS]             (no account, talks to ElectrumX over TLS)
        |  namecoin servers             print the default ElectrumX server list
        |
        |Identity:
        |  init [--nsec NSEC|HEX]       create or import a bare identity (no defaults published)
        |  create [--name NAME]            provision a full Amethyst-style account + publish bootstrap events
        |  login KEY                    import (nsec|ncryptsec|mnemonic|npub|nprofile|hex|nip05|bunker://);
        |                                a private key is safer from --key-file PATH, --key-stdin or --prompt
        |  whoami                       print current identity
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
        |                                    Default (neither): approve everything.
        |    [--one-time] [-k PUBKEY] [-s SECRET]   a new secret per app; client keys and secrets to
        |    [--qrcode] [--log-requests]              accept in this run (`amy bunker --help`)
        |  bunker connect NOSTRCONNECT-URI             act as signer for a client's nostrconnect://
        |    [--perms P] [--interactive] [--timeout SECS]  offer (acks + services; same gating flags)
        |  bunker clients|forget|rotate|uri            the paired apps, and the address, also of the
        |                                                bunker already running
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
        |
        |Settings (the account's, as the apps keep them):
        |  settings                      list every key and its value
        |  settings get KEY | set KEY VALUE   client-tag on|off, relay-auth-policy
        |                                 always|never|custom (both synced: set reads the newest
        |                                 NIP-78 blob first, then publishes), relay-auth-ask allow|deny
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
        |  relay list                    print every configured relay bucket
        |  relay publish-lists           broadcast every configured relay list
        |  relay info URL…|-             print each relay's NIP-11 document as it is served
        |  relay checkup [--roles R,…]   the app's Relay Checkup: every relay tested for its role
        |  relay probe URL…|-            are these relays up, and how fast? Only the ones named,
        |    [--checks open,read,write,    with no account and nothing recorded; --checks prints
        |              nip11|all]          what a NIP-66 monitor would publish, unsigned
        |  relay probe [--file PATH]     relay census: mass-connect every relay the store
        |    [--timeout SECS]             knows and record live/dead + measured rtt-open
        |    [--concurrency N]            into the reachability cache (NIP-66 kind:30166),
        |    [--only]                     so reachability-aware commands (graperank crawl/
        |                                 refresh) skip dead relays and wait once
        |                                 (--timeout: per wave, default 15s; --only: just --file)
        |  admin RELAY[,RELAY…] METHOD   NIP-86 relay management (`amy admin --help` lists the
        |        [args] [--dry-run]       methods); --dry-run prints the request and stops
        |  serve [--port N] [--db FILE]  run a relay on this machine, in memory unless --db;
        |        [--auth|--no-auth]       needs no account (`amy serve --help` for the rest:
        |        [--events FILE|-]        --url, --admin, --grasp, --log, --buzz, …)
        |  outbox USER… [--refresh]      show each USER's NIP-65 read/write relays (outbox model)
        |        [--read] [--write]       --read/--write print that list alone; - reads USERs
        |        [--timeout SECS]         from stdin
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
        |               [--clink-offer NOFFER]
        |               [--timeout SECS]
        |
        |Notes (NIP-10 kind:1) and interactions (EVENT = hex | note1 | nevent1 | naddr1):
        |  notes post [TEXT] [--relay URL]             publish a kind:1 short text note
        |                                              (no TEXT: stdin; `-` too, or --file PATH)
        |             [--pow BITS [--pow-timeout SECS]] mine a NIP-13 proof of work first
        |                                              (exit 124 on timeout, nothing published)
        |                                              (--relay accepts comma-separated extras)
        |  notes feed [--author USER]                  fetch kind:1 notes
        |             [--following | --hashtag TAG]    (default: own; --author: one user;
        |             [--limit N]                       --following: every contact-list pubkey;
        |             [--since TS] [--until TS]         --hashtag: anyone's notes tagged TAG)
        |             [--timeout SECS]
        |  notes show EVENT [--raw] [--refresh]        render one event of any kind
        |  notes thread EVENT [--limit N]              the conversation EVENT is in, depth-first
        |  notes reply EVENT [TEXT]                    NIP-10 reply (kind:1) / NIP-22 comment (others)
        |  notes quote EVENT [TEXT]                    NIP-18 quote post
        |  notes react EVENT [--content +|-|EMOJI]     NIP-25 reaction (default +)
        |  notes repost EVENT                          NIP-18 repost (kind:6 / kind:16)
        |  delete EVENT… [--relay URL]                 NIP-09 deletion of your own events
        |                                              (also `notes delete`)
        |  notifications [--type reply,mention,…]     replies, mentions, reactions, reposts and zaps
        |                [--limit N] [--since TS]       aimed at you (types: mention reply reaction
        |                [--until TS]                   repost zap; DMs are `dm list`)
        |
        |Raw events (build / sign / broadcast):
        |  event --kind N [--content TEXT]             build + sign an arbitrary event with the active
        |        [--tags JSON] [--created-at TS]        account. Prints the signed event; add --publish
        |        [--publish] [--relay URL[,URL…]]       (or --relay) to broadcast. --tags takes a JSON
        |                                                array-of-arrays, e.g. '[["t","nostr"]]'.
        |        [--pow BITS] [--client-tag]             mine it first | add amy's client tag
        |        [--dry-run|--confirm] [--timeout SECS]  show, or ask, before sending (publish too)
        |  event EVENT-JSON|- [any of the above]       complete, change and sign events given as JSON
        |                                                (`amy event --help`)
        |  publish [EVENT-JSON…] [--relay URL[,URL…]]  broadcast pre-made signed events (verified
        |                                                first; reads stdin when the arg is omitted/`-`)
        |  publish --file PATH|- [--relay URL…]        stream many events to every relay at once,
        |          [--outbox]                            as they arrive (`amy publish --help`)
        |
        |Queries (filter flags shared by fetch/subscribe; all four also take filters as JSON with
        |--filter JSON|-, or from stdin when no filter flag is given):
        |  fetch  [--kind K[,K]] [--author U[,U]]      one-shot query: collect until EOSE, print, exit.
        |         [--id ID[,ID]] [--tag e=ID,p=PK,…]    --author/--id accept npub/nevent/note/hex.
        |         [--since TS] [--until TS] [--limit N]  default --limit 100, --timeout 8s.
        |         [--search TEXT] [--relay URL[,URL…]]
        |         [--limit-per-relay N] [--no-verify]
        |         [--timeout SECS]
        |  fetch CODE… [filter flags] [--refresh]      what an nevent, naddr, note, npub, name@domain…
        |                                                names, from where its author writes
        |  subscribe [<same filter flags as fetch>]    live stream: print each event as it arrives
        |         [--relay URL[,URL…]] [--timeout SECS]  (NDJSON). Runs until --timeout or interrupt.
        |  count  [<same filter flags as fetch>]        NIP-45 COUNT: per-relay match counts, no
        |         [--relay URL[,URL…]] [--timeout SECS]  event download.
        |  sync   --relay URL [<filter flags>]          NIP-77 Negentropy reconcile with the local
        |         [--down] [--up] [--timeout SECS]       store (--down default; --up to push ours;
        |                                                both for bidirectional).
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
        |Git (NIP-34):
        |  git init [--name N] [--clone URL]            bootstrap a repo from the local git checkout
        |      [--no-state] [--repo PATH]                 (derives fields via `git`; publishes 30617+30618)
        |  git announce --name N [--description D]      publish a kind:30617 repo announcement
        |      [--clone URL[,URL]] [--web URL[,URL]]     (--d sets the identifier; defaults to name)
        |      [--relay URL[,URL]] [--maintainer HEX[,]]
        |      [--hashtag T[,T]] [--earliest-commit C] [--d ID]
        |  git state REPO [--head B] [--branch n=c[,…]] publish a kind:30618 repository state
        |      [--tag n=c[,…]]
        |  git list [USER]                              list a user's repo announcements (default self)
        |  git show NADDR|kind:pubkey:id                print one repo announcement
        |  git grasp list [USER] | set URL[,URL]        GRASP hosting-server list (kind 10317)
        |  git browse REPO [PATH] | cat REPO PATH       read repo tree/file over git smart-HTTP
        |  git log REPO [--depth N]                     recent commit history (read-only)
        |  git issue REPO --subject S [BODY]            publish a kind:1621 issue against a repo
        |      [--hashtag T[,T]]                          (BODY arg, --file PATH or stdin; "" for none)
        |  git patch REPO [--file P] [--root]           publish a kind:1617 patch (format-patch/stdin)
        |      [--commit C] [--parent-commit P] [--in-reply-to ID]
        |  git pr REPO --commit TIP --clone URL[,URL]   publish a kind:1618 pull request [DESC|-]
        |      [--subject S] [--branch-name N] [--merge-base C] [--label L[,L]]
        |  git pr-update PR --commit TIP --clone URL    publish a kind:1619 pull-request update
        |  git comment TARGET [BODY]                    NIP-22 kind:1111 comment on issue/patch/PR/repo
        |  git label TARGET LABEL[,LABEL]               NIP-32 kind:1985 labels on an issue/patch/PR
        |  git apply PATCH_ID [--check|--print]         apply a fetched kind:1617 patch to the local tree
        |  git open|applied|close|draft TARGET [MSG]    publish a kind:1630/1631/1632/1633 status
        |  git issues|patches|prs REPO                  list a repo's issues/patches/PRs + status
        |      [--open|--applied|--closed|--draft] [--limit N]
        |  git thread EVENT_ID                          print an item + status timeline + comments
        |  (git-packfile clone/push transport is out of scope — see cli/ROADMAP.md)
        |
        |Podcasts (NIP-F4):
        |  podcast metadata --title T --image URL        publish kind:10154 show metadata
        |      --description D [--website URL[,URL]] [--author USER[:ROLE][,…]]
        |  podcast publish --title T --description D     publish a kind:54 episode
        |      --audio URL[,URL] [--audio-type MIME]
        |      [--image URL] [--content MARKDOWN]
        |  podcast list [USER…|-] [--limit N]           shows by these people, with their episodes
        |  podcast info [USER…|-]                       the shows alone
        |  podcast play USER|NEVENT [ID-PREFIX]         play an episode in mpv, vlc or ffplay
        |      [--player CMD] [--print-url]
        |
        |Podcasts (Podcasting 2.0 / podstr):
        |  podcast20 metadata --title T                 publish kind:30078 show metadata (JSON body)
        |      [--description D] [--author A] [--image URL] [--language L]
        |      [--categories A,B] [--funding URL,URL] [--website URL]
        |      [--copyright C] [--type episodic|serial] [--explicit] [--complete]
        |      [--value-json JSON]                       value-for-value split block
        |  podcast20 episode --title T --audio URL[,URL]  publish a kind:30054 episode
        |      [--d ID] [--audio-type MIME] [--description D] [--image URL]
        |      [--duration SECS] [--video URL] [--video-type MIME]
        |      [--episode N] [--season N] [--transcript URL] [--chapters URL]
        |      [--value-json JSON] [--topic A,B] [--content MARKDOWN] [--pubdate RFC2822]
        |  podcast20 trailer --title T --url URL          publish a kind:30055 trailer
        |      [--d ID] [--type MIME] [--length BYTES] [--season N] [--pubdate RFC2822]
        |  podcast20 list [USER] [--limit N]            list a creator's metadata + episodes + trailers
        |
        |Content (built by the app's shared commons templates; `amy <cmd> --help` for each):
        |  nest create|edit|close|presence|hand|react|role|remove   NIP-53 audio rooms
        |  calendar rsvp|add|remove                     NIP-52 RSVPs and calendar membership
        |  geocache log|archive|lock-ftf                geocache logs and owner revisions
        |  relay-member join|leave                      NIP-43 relay membership requests
        |  badge define|award|accept|unaccept           NIP-58 badges
        |  community define|approve                     NIP-72 moderated communities
        |  article publish|edit|draft                   NIP-23 articles and NIP-37 drafts
        |  highlight QUOTE --url|--event|--article      a NIP-84 highlight [--comment C]
        |  wiki publish SLUG --title T [BODY]           a NIP-54 wiki article [--fork EVENT]
        |  goal create --amount SATS [DESCRIPTION]      a NIP-75 zap goal
        |  workout log --exercise X --duration SECS     a workout record
        |  classified publish --title T --price SATS    a NIP-99 classified listing
        |  music publish --title T --artist A --audio U a music track [--edit TRACK]
        |  webbookmark save URL                         a NIP-B0 web bookmark
        |  report EVENT|USER TYPE [REASON]              a NIP-56 report
        |  label EVENT HASHTAG                          a NIP-32 hashtag label
        |  user-status set|clear                        a NIP-38 user status
        |  edit EVENT TEXT                              a NIP-41 note edit (or proposal)
        |  poll vote POLL OPTION[,OPTION]               a NIP-88 poll response
        |  dvm request DVM                              a NIP-90 content-discovery request
        |  app recommend|unrecommend APP                NIP-89 app recommendations
        |  bookmark add|remove EVENT [--private]        the NIP-51 bookmark list
        |  pin add|remove EVENT                         the NIP-51 pinned notes
        |  list create|add|remove                       NIP-51 people lists
        |  pack create|add|remove                       follow packs (kind 39089)
        |
        |${NsiteCommands.USAGE}
        |
        |Napplets (NIP-5D kind:5129/15129/35129):
        |  napplet fetch AUTHOR [--d ID] [--path P]    like `nsite fetch`, plus NIP-5D verification:
        |        [--server URL[,URL]] [--relay URL[,URL]]  recompute + check the `x` aggregate hash and
        |        [--out FILE] [--timeout SECS]          report the napplet's `requires` capabilities
        |        [--max-inline-bytes N]                 (--d selects a kind:35129 named napplet, else
        |  napplet fetch --snapshot EVENT-ID            the kind:15129 root; --snapshot pins a kind:5129
        |        [--path P] …                            immutable snapshot by event id)
        |
        |Releases (NIP-82: the desktop app's updater, Zapstore and Orchard):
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
        |  chess challenge [--opponent USER]           open (or direct) a game; prints its game_id
        |        [--color white|black]
        |  chess show GAME_ID                         players, moves, whose turn, result
        |  chess move GAME_ID FROM TO                 play a move (e2 e4; promote with e7 e8q)
        |  chess resign GAME_ID                       resign a game you play
        |  chess play GAME_ID [--engine random|minimax] [--depth N] [--seed N]
        |        [--max-plies N] [--think-ms MS]      a bot plays your side until the game ends;
        |        [--timeout SECS]
        |                                              takes an open seat by moving in it
        |
        |Contacts (NIP-02 kind:3):
        |  follow USER [--timeout SECS]               add USER to your contact list
        |  unfollow USER [--timeout SECS]             remove USER from your contact list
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
        |    [--timeout SECS]                          (Other providers: graperank register.)
        |  trust copy USER [--private]                copy USER's public kind:10040 rows into yours:
        |    [--timeout SECS]                          the network as USER sees it (_@brainstorm.world).
        |
        |AI agent keys (NIP-FA, kind 12000; keys are read from a file or stdin, never printed):
        |  agent show                                 the keys, the default first, masked
        |  agent set URL [--key-file PATH|--key-stdin] add or replace URL's key (no flag: no key)
        |    [--default]                               (a new key goes last unless --default)
        |  agent test [URL]                           check the default key (or URL's): ok / rejected /
        |                                              unreachable (exit 1 unless ok)
        |  agent default URL | remove URL | clear     reorder or drop keys (other tags are kept)
        |
        |Scheduled tasks (NIP-FB, kind 34817; amy edits them, never claims or runs one):
        |  schedule list                              every task, decrypted, with its next run
        |  schedule show [D]                          one task (D defaults to `observer`)
        |  schedule set [D] --cron EXPR [--tz ZONE]   when D runs; ZONE is an IANA name (default: the
        |    [--task NAME] [--paused]                  task's own, or this machine's for a new task)
        |  schedule pause [D] | resume [D]            stop runs / run again from now on
        |  schedule delete [D]                        NIP-09 deletion of the task's address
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
        |Zaps (NIP-57, NIP-B1):
        |  zap user USER SATS               sign the zap request, fetch a BOLT11 from USER's
        |    [--comment X]                     LN service (not paid unless --with)
        |    [--anon|--private|--nonzap]
        |    [--with NDEBIT|nwc[:WALLET]]      pay through a CLINK debit or a stored NWC wallet
        |    [--timeout SECS]                  (BOLT12 first when the wallet pays offers)
        |  zap event EVENT SATS              same for an event (hex, note1, nevent1, naddr1);
        |    [--poll-option N] [...]           splits honored, --poll-option votes in a poll
        |
        |Nostr Wallet Connect (NIP-47):
        |  nwc add URI [--name N]            store a wallet (secret kept like the account key)
        |  nwc list | nwc remove WALLET      stored wallets, without secrets
        |  nwc balance [--wallet W]          get_balance
        |  nwc history [--wallet W]          list_transactions [--offset N] [--limit N]
        |  nwc pay BOLT11|LNADDRESS          pay_invoice [--sats N] [--wallet W]
        |  nwc invoice SATS                  make_invoice [--description S] [--wallet W]
        |
        |On-chain zaps (NIP-BC):
        |  onchain zap user|event TARGET SATS pay their Taproot address, publish the kind:8333
        |    [--fee-rate N] [--comment X]      receipt (--explorer URL: another Esplora)
        |    [--explorer URL]
        |
        |Payment targets (NIP-A3):
        |  payment-targets list [USER]       a user's kind:10133 targets (yours by default)
        |  payment-targets add TYPE AUTH     add one (btc→bitcoin, cashapp→cashme), publish
        |  payment-targets remove TYPE AUTH  remove one, publish
        |
        |BOLT12 zaps (NIP-B1):
        |  bolt12 decode LNO1|LNP1           decode a BOLT12 offer or payer proof
        |  bolt12 verify EVENT-ID            validate a kind:9736 zap in the local store
        |  bolt12 offer get USER             fetch + show a user's kind:10058 offers
        |  bolt12 offer set LNO1 [LNO1 …]    publish your own kind:10058 offer list
        |  bolt12 intent [event] TARGET SATS sign a 9737 intent; prints its payer_note
        |    --offer LNO1 [--comment X]        (pay the offer out-of-band with that note;
        |    [--anon]                          --anon signs with a throwaway key)
        |  bolt12 zap --intent JSON          wrap a signed intent + settled proof into a
        |    --proof LNP1 [--anon-key HEX]     kind:9736, validate, and publish
        |
        |CLINK Offers:
        |  offer info NOFFER                          decode a noffer1… pointer (local, no network)
        |  offer discover USER                        find a user's published offers
        |  offer pay NOFFER --with NDEBIT             request an invoice AND settle it through the
        |    [--amount SATS] [--timeout SECS]          given debit pointer in one step (a variable-
        |    [--max-amount SATS]                       price offer pays up to --max-amount)
        |  offer request NOFFER [--amount SATS]       kind:21001 round-trip: ask the service for a
        |    [--follow] [--timeout SECS]               fresh BOLT11 (amount required for spontaneous
        |                                              offers, else the pointer's fixed price;
        |                                              --follow waits for settlement)
        |
        |CLINK Debits:
        |  debit info NDEBIT                          decode an ndebit1… pointer (local, no network)
        |  debit pay NDEBIT BOLT11 [--amount SATS]    kind:21002 round-trip: ask the wallet to pay the
        |    [--timeout SECS]                            invoice; prints the preimage or a GFY error
        |  debit budget NDEBIT --amount SATS          authorize a spending budget; omit --frequency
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
        |Direct messages (NIP-17):
        |  dm send RECIPIENT[,RECIPIENT…] TEXT|-      send a gift-wrapped DM; several recipients
        |    [--subject S] [--reply-to EVENT_ID]      make a group room (--subject names it)
        |    [--allow-fallback]                       (default: only deliver to recipient's kind:10050)
        |  dm send-file RECIPIENT --file PATH         encrypt + upload to Blossom + publish kind:15
        |    --server URL [--mime-type M]
        |  dm send-file RECIPIENT URL --key HEX       reference-mode: file already uploaded
        |    --nonce HEX [--mime-type M] [--hash H]
        |    [--size N] [--dim WxH] [--blurhash S]
        |  dm list [--peer NPUB] [--since TS]         list decrypted DMs (kind:14 text +
        |          [--limit N] [--timeout SECS]       kind:15 file with `type` discriminator)
        |  dm await --peer NPUB --match TEXT          wait for a matching DM
        |           [--timeout SECS]                  (default 30s, exit 124 on timeout)
        |
        |Relay groups (NIP-29):
        |  ADDR: RELAY GID, naddr1…, RELAY'GID or a web address (`amy relaygroup --help` for the rest)
        |  relaygroup list                            joined groups (from kind:10009)
        |  relaygroup browse RELAY                    every group a relay hosts
        |  relaygroup info ADDR                       a group's metadata + roster
        |  relaygroup create RELAY --name NAME        create a group (publishes 9007+9002)
        |    [--about A] [--private] [--closed]
        |  relaygroup join ADDR [--code CODE]         request to join (kind 9021)
        |  relaygroup leave ADDR                      leave (kind 9022)
        |  relaygroup message ADDR TEXT               post a kind-9 chat to the group, as the app does
        |    [--reply-to ID] [--cw R] [--expiration TS]
        |  relaygroup messages ADDR [--limit N]       the group's recent messages
        |  relaygroup topics ADDR                     the forum's topics; topic, topic-post and
        |                                             topic-comment read and write one
        |  relaygroup talk ADDR                       your way into its LiveKit audio/video room
        |  relaygroup delete-event ADDR ID[,ID…]      remove messages (kind 9005)
        |  relaygroup delete ADDR                     delete the group (kind 9008)
        |  relaygroup edit ADDR [--name N]            edit metadata (kind 9002, admin);
        |    [--about A] [--private|--public]         reads current visibility and only
        |    [--closed|--open]                        changes the axis you specify
        |  relaygroup invite ADDR --code CODE         mint an invite code (kind 9009)
        |  relaygroup put-user ADDR PUBKEY            add/promote a user (kind 9000)
        |    [--role admin|moderator]
        |  relaygroup remove-user ADDR PUBKEY         kick a user (kind 9001)
        |
        |Public chats (NIP-28 channels, ephemeral rooms, live-activity chat, geohash cells):
        |  chat send CHANNEL TEXT|- [--reply-to ID]   post as the app's chat composer does
        |  chat list CHANNEL [--limit N]              the newest messages
        |  geochat send GEOHASH TEXT [--as-self]      your per-cell identity, 8-bit PoW
        |  geochat listen|keys|nick …                 see `amy geochat --help`
        |
        |Buzz (block/buzz agent workspaces — NIP-29 dialect):
        |  buzz post RELAY GID <text>                 post a channel message (kind 9)
        |  buzz read RELAY GID [--limit N]            read recent workspace messages
        |  buzz attest AGENT [--kind K]               issue a NIP-OA attestation (offline)
        |  buzz console [--relays R,R]                aggregate my kind-44200 agent turn metrics
        |  buzz personas [--relays R,R]               list my kind-30175 personas
        |  buzz job request RELAY <text>              file an agent job (kind-43001)
        |  buzz job list/show/cancel RELAY …          track agent jobs (43001-43006)
        |  buzz workflow trigger RELAY WFID …         trigger a Buzz workflow run (kind-46020)
        |  buzz workflow run RELAY --exec CMD …       run the workflow runner (agent work → approval gate)
        |  buzz workflow approve/deny RELAY RUNID     grant/deny a run's approval gate (46030/46031)
        |  buzz agent up RELAY --repo DIR --approver NPUB  one-command gated runner (bundled wrapper)
        |  buzz agent doctor [--repo DIR]             preflight the host: gh token + branch protection
        |  buzz agent serve RELAY --exec CMD          run a parallel backlog scheduler (worktree-isolated)
        |
        |Marmot (MLS group messaging):
        |  marmot key-package publish                 publish a fresh KeyPackage
        |  marmot key-package check NPUB              fetch NPUB's KeyPackage from relays
        |  marmot tree-blobs list|maintain [--now T]  ratchet tree blobs kept for Welcomes by reference
        |  marmot pq-key show|pins|alerts             this account's post-quantum key, peers' pinned keys
        |  marmot pq-suite show|on|off                this account's post-quantum suite (0x0020), on by default
        |  marmot pq-key confirm NPUB HASH            trust a peer's new post-quantum key
        |  marmot group pq-status GID                 the group's identity proofs and members' keys
        |  marmot group require-pq GID [--drop-v2]    require the post-quantum proof 0x8011 (admin)
        |
        |  marmot group create [--name NAME]          create an empty group (self-only)
        |  marmot group list                          list joined groups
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
        |  marmot group disband GID --yes             end the group for everyone (irreversible)
        |
        |  marmot message send GID TEXT|-             publish kind:9 inner event into the group
        |  marmot message list GID [--limit N]        dump decrypted inner events
        |  marmot message react GID EVENT_ID EMOJI    publish kind:7 reaction targeting an inner event
        |  marmot message delete GID EVENT_ID…        publish kind:5 deletion targeting inner events
        |
        |  marmot await key-package NPUB              (all await verbs take --timeout SECS, default 30;
        |  marmot await group --name NAME              exit 124 on timeout)
        |  marmot await member GID NPUB
        |  marmot await admin GID NPUB
        |  marmot await message GID --match TEXT
        |  marmot await rename GID --name NAME
        |  marmot await epoch GID --min N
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
        |  concord members COMMUNITY                  the Guestbook: who is in, latest Join/Leave/Kick
        |  concord channels COMMUNITY                 list a community's channels
        |  concord send COMMUNITY CHANNEL TEXT        post a message (CHANNEL = general|name|id)
        |  concord read COMMUNITY CHANNEL [--limit N]  read a channel's messages
        |  concord invite COMMUNITY [--base URL]      mint + publish a shareable invite link
        |  concord invite COMMUNITY --to USER         send a Direct Invite (giftwrapped bundle)
        |  concord invites                            list Direct Invites waiting for you
        |  concord accept|decline WRAP-ID             join from / discard a Direct Invite
        |  concord revoke COMMUNITY TOKEN|URL         retire a link you minted (vsk=9 tombstone)
        |  concord join URL                           redeem an invite link and save the community
        |
        |  cordn coordinator add --coordinator PK --relay URL[,URL]
        |                                             remember one (it has no other address)
        |  cordn coordinator list|info|forget         what we know; MCP initialize; drop it
        |  cordn keypackage publish [--last-resort] [--count N]
        |                                             attributable: names this npub (§8.4)
        |  cordn keypackage list|withdraw             ours on the coordinator
        |  cordn group create --name N [--gid GID] [--admin PK[,PK]]
        |  cordn group list|info [--gid GID]          metadata, members, exposure
        |  cordn invite --pubkey PK [--gid GID]       take their KeyPackage, commit, leave a Welcome
        |  cordn request --gid GID | --ref cordn1…    ask to join (§8.1)
        |  cordn requests list|accept|decline         answer askers (any member may, §5.3)
        |  cordn welcomes                             open invitations without joining
        |  cordn join|decline --gid GID | --all       accept or refuse one
        |  cordn send --text "…" [--gid GID]          a kind-9 chat message
        |  cordn fetch                                drain the stream and print it
        |  cordn ref encode --gid GID [--coordinator PK] [--relay URL[,URL]]
        |                                             build a cordn1… group reference
        |  cordn ref decode REF                       read one back
        |  cordn exposure --coordinator PK [--groups N] [--published]
        |                                             what that coordinator would learn (spec/00.md §8)
        |
        |Local event store (shared, under `<data-dir>/shared/`):
        |  Backend selected by AMY_STORE: sqlite (default; `shared/events.db`)
        |  or fs (`AMY_STORE=fs`; the `shared/events-store/` tree). SQLite is
        |  far more compact at scale — the FS tree spends one file per index
        |  posting, so large crawls balloon on disk.
        |  store stat                                 event count + disk usage (kind histogram/mtime on fs)
        |  store sweep-expired                        delete events past their NIP-40 expiration
        |  store scrub                                fs: rebuild idx/ from canonical events; sqlite: no-op
        |  store compact                              fs: drop dangling idx entries; sqlite: VACUUM
        |  store reindex-fts                          rebuild the NIP-50 search index (after a searchable-kinds change)
        |  store import FILE|-                        add the events of an NDJSON file (.gz too) or stdin
        |  store export FILE|-                        write every event as NDJSON to a file or stdout
    """.trimMargin()
