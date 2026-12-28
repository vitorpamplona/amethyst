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

import com.vitorpamplona.amethyst.cli.Aliases
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.BadArgs
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Identity
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.cli.PendingLogin
import com.vitorpamplona.amethyst.cli.Stdin
import com.vitorpamplona.amethyst.cli.secrets.IdentitySecret
import com.vitorpamplona.amethyst.cli.secrets.KeyPassword
import com.vitorpamplona.amethyst.cli.secrets.TerminalPrompt
import com.vitorpamplona.amethyst.cli.secrets.readSecretFile
import com.vitorpamplona.amethyst.commons.account.LoginKeyParser
import com.vitorpamplona.amethyst.commons.account.ParsedLogin
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.OkHttpNip05Fetcher
import com.vitorpamplona.quartz.nip05DnsIdentifiers.resolveUserHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.Bech32Transcription
import com.vitorpamplona.quartz.nip46RemoteSigner.NostrConnectURI
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy login KEY` (or `--key-file`, `--key-stdin`, `--prompt`) — import any of the identifier forms
 * Amethyst's login screen accepts and persist the identity to the
 * data-dir. Mirrors [AccountSessionManager.loginSync] but on the JVM.
 *
 * Accepted forms (tried in this order):
 *  - nsec1…                                → full account
 *  - ncryptsec… + its password             → NIP-49 decrypt → full
 *  - BIP-39 mnemonic (space-separated)     → NIP-06 derive → full
 *  - 64-hex private key (with --private)   → full
 *  - npub1… / nprofile1… / 64-hex pubkey   → read-only
 *  - NIP-05 identifier (name@domain.tld)   → read-only (HTTP lookup)
 */
object LoginCommand {
    val USAGE: String =
        """
        |amy login — import an identifier and persist the identity
        |
        |  login (KEY | --key-file PATH | --key-stdin | --prompt)
        |                                give a private key by the last three: an argument shows in
        |                                 `ps` and in the shell's history (--prompt types it hidden)
        |                                KEY: nsec | ncryptsec (its password: --password-file PATH,
        |                                 AMY_KEY_PASSWORD, a prompt, or --password X, alias --pw) |
        |                                BIP-39 mnemonic | 64-hex privkey (with --private) |
        |                                npub/nprofile/64-hex pubkey (read-only) |
        |                                NIP-05 name@domain | bunker://…
        |  login name@domain [--read-only] [--timeout SECS]
        |                                through the NIP-46 signer the domain advertises,
        |                                else (or with --read-only) the address's npub
        |  login - [--password -]        read the key (then the password) from stdin, one per line,
        |                                so neither shows in `ps` or the shell history
        |  login KEY --replace           change how this account signs: give a read-only account its
        |                                key or signer, or move the key with --secret-backend.
        |                                The KEY must be the same user's
        |  login bunker://PUBKEY?relay=…&secret=…      sign through a remote NIP-46 bunker
        |  login --nostrconnect [--relay URL[,URL…]]   client-initiated: print a nostrconnect://
        |    [--name N] [--perms P] [--timeout SECS]    offer, wait for a signer, persist it
        |    [--qrcode]                                 and draw the offer as a QR code
        |      both: [--connect-as NSEC|HEX | --connect-as-file PATH]   the client key the signer
        |                                sees (or ${"$"}NOSTR_CLIENT_KEY); a new one per login without it
        |  login --discard-pending       forget a bunker:// login its signer never answered
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            return Output.help(USAGE)
        }
        // NIP-46 NostrConnect (client-initiated) login: no key positional —
        // amy mints a transport key, prints an offer, and waits for a signer.
        val args = Args(rest, sensitive = true, booleanFlags = setOf("prompt"))
        if (args.bool("nostrconnect")) {
            return NostrConnect.login(dataDir, args)
        }
        if (args.bool("discard-pending")) {
            args.rejectUnknown()
            Output.emit(mapOf("discarded" to PendingLogin.discard(dataDir)))
            return 0
        }
        val keyFile = args.flag("key-file")
        val fromStdin = args.bool("key-stdin")
        val prompted = args.bool("prompt")
        val sources = listOf(keyFile != null, fromStdin, prompted).count { it }
        if (sources > 1) return Output.error("bad_args", "pass one of --key-file PATH, --key-stdin or --prompt")
        val argument = if (sources == 0) args.firstPositionals(1, "login <nsec|ncryptsec|mnemonic|npub|nprofile|hex|nip05|bunker://|-|--key-file PATH|--key-stdin|--prompt|--nostrconnect>").first() else null
        requireRoom(dataDir, args.bool("replace"))?.let { return it }

        // --password/--pw/--private are read branch-dependently inside
        // resolveIdentity, so whitelist them up front.
        val readOnly = args.bool("read-only")
        val timeoutMs = args.timeoutMs(120)
        val clientKey = ClientKeyFlag.read(args)
        args.rejectUnknown("password", "pw", "private")
        val key =
            when {
                argument != null -> SecretInput.read(argument, "the key")
                keyFile != null -> readSecretFile(keyFile, "--key-file")
                fromStdin -> Stdin.readTextInsteadOf("key").ifBlank { throw BadArgs("--key-stdin read nothing") }
                else -> TerminalPrompt.secret("Key: ") ?: throw BadArgs("--prompt needs a terminal to ask on: use --key-file or --key-stdin")
            }.trim()

        val address = Bech32Transcription.normalize(key)
        if (address.startsWith(NostrConnectURI.BUNKER_SCHEME)) return BunkerLogin.login(dataDir, address, clientKey?.keyPair, timeoutMs)

        // A name@domain whose domain advertises a NIP-46 signer logs in through it.
        if (!readOnly) {
            Nip05Id.parse(key)?.let { nip05 ->
                val signer =
                    try {
                        nip05Client().loadRemoteSigner(nip05)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        null
                    }
                if (signer != null) return Nip05SignerLogin.login(dataDir, key, signer, timeoutMs, clientKey?.keyPair)
            }
        }

        if (clientKey?.explicit == true) throw BadArgs("--connect-as is the key amy shows a remote signer: it needs a bunker:// address, --nostrconnect, or an address with a signer")
        val identity =
            resolveIdentity(address, args)
                ?: return Output.error(
                    "bad_key",
                    // Never echoed: it may be a mistyped secret.
                    "could not read the key given as any supported identifier",
                )

        save(dataDir, identity)

        Output.emit(
            mapOf(
                "npub" to identity.npub,
                "hex" to identity.pubKeyHex,
                "read_only" to !identity.canSign,
                "signer" to "local",
                "bunker_relays" to null,
                "data_dir" to dataDir.root.absolutePath,
            ),
        )
        return 0
    }

    /** The `exists` error when this account already has an identity and `--replace` was not given. */
    internal fun requireRoom(
        dataDir: DataDir,
        replace: Boolean,
    ): Int? {
        if (replace || !dataDir.identityExists()) return null
        return Output.error(
            "exists",
            "identity already exists at ${dataDir.identityFile}; use another --account, or --replace to change how this account signs",
        )
    }

    /**
     * Saves [account], over the identity the account already has when it is the same user: a
     * read-only account gains its key or signer, a bunker moves, a key changes backend
     * (`--secret-backend`). As in the app's session store, a login that can do less never
     * replaces a held private key. [storedKey] is the client key of a remote signer when it was
     * stored before the signer was asked.
     */
    internal fun save(
        dataDir: DataDir,
        account: Identity,
        storedKey: IdentitySecret? = null,
    ) {
        val old = dataDir.loadIdentityFileOrNull()
        if (old != null) {
            if (old.pubKeyHex != account.pubKeyHex) {
                throw CliFailure("different_account", "account '${dataDir.accountName}' is ${old.npub}, not ${account.npub}; use another --account")
            }
            val signer = StatusReport.classifySigner(old, fileExists = true)
            if (signer.kind == "local" && account.privKeyHex == null) {
                throw CliFailure("exists", "account '${dataDir.accountName}' holds its private key, which this login would drop; `key export` and `logoff` first")
            }
            if (signer.canSign && !account.canSign) {
                throw CliFailure("exists", "account '${dataDir.accountName}' can sign, and this login could only read")
            }
        }
        dataDir.saveIdentity(account, storedKey)
        // The key left behind in a backend this account no longer uses (the keychain).
        old?.secret?.let { if (it != dataDir.loadIdentityFileOrNull()?.secret) dataDir.deleteSecret(it) }
        PendingLogin.discard(dataDir, keep = storedKey)
        Aliases.setSelf(dataDir, account.npub)
    }

    private suspend fun resolveIdentity(
        key: String,
        args: Args,
    ): Identity? {
        // Read both spellings eagerly so passing both doesn't trip rejectUnknown().
        val pwAlias = args.flag("pw")
        val typedPassword = (args.flag("password") ?: pwAlias)?.let { SecretInput.read(it, "the password") }
        val bareHexIsPrivateKey = args.bool("private")
        if (!bareHexIsPrivateKey && key.length == 64 && SecretKeyText.isHex(key)) {
            System.err.println("warning: read the hex key as a public key, so this account can only read; if it is a private key, log in again with --private --replace")
        }
        // The app's parser, with amy's one difference: a bare 64-hex string is a pubkey (read-only)
        // unless --private says it is a private key.
        var parsed = LoginKeyParser.parse(key, bareHexIsPrivateKey)
        if (parsed == ParsedLogin.NeedsPassword) {
            parsed = KeyPassword(typedPassword).unlock { LoginKeyParser.parse(key, bareHexIsPrivateKey, it) as? ParsedLogin.PrivateKey }
                ?: throw IllegalArgumentException("could not decrypt the key: wrong password")
        }
        return when (parsed) {
            // Logged in by [BunkerLogin] before this.
            is ParsedLogin.Bunker -> null

            is ParsedLogin.PrivateKey -> Identity.fromPrivateKey(parsed.privKey)

            is ParsedLogin.PublicKey -> Identity.fromPublicKeyHex(parsed.pubKeyHex)

            // Read-only: the address's pubkey (a signer it names was tried before this).
            is ParsedLogin.Nip05 -> resolveUserHexOrNull(parsed.address, nip05Client())?.let { Identity.fromPublicKeyHex(it) }

            ParsedLogin.NeedsPassword, is ParsedLogin.Invalid -> null
        }
    }

    /**
     * Builds the NIP-05 client login resolves addresses with. A seam for tests, which serve a
     * domain's `nostr.json` without HTTPS; like `amy.home`, nothing else sets it.
     */
    internal var nip05ClientBuilder: () -> Nip05Client = {
        // Build a throwaway OkHttp client — we don't hold a Context here and
        // login is a one-shot CLI invocation anyway.
        val http = LocalOnly.httpClientBuilder().build()
        Nip05Client(fetcher = OkHttpNip05Fetcher(okHttpClient = { _ -> http }))
    }

    private fun nip05Client(): Nip05Client = nip05ClientBuilder()
}
