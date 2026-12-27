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
import com.vitorpamplona.amethyst.cli.AmyPlatformFactories
import com.vitorpamplona.amethyst.cli.Args
import com.vitorpamplona.amethyst.cli.CliFailure
import com.vitorpamplona.amethyst.cli.DataDir
import com.vitorpamplona.amethyst.cli.Identity
import com.vitorpamplona.amethyst.cli.LocalOnly
import com.vitorpamplona.amethyst.cli.Output
import com.vitorpamplona.amethyst.commons.account.LoginKeyParser
import com.vitorpamplona.amethyst.commons.account.ParsedLogin
import com.vitorpamplona.amethyst.commons.domain.nip46.BunkerLoginUseCase
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.TcpNoDelaySocketFactory
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.OkHttpNip05Fetcher
import com.vitorpamplona.quartz.nip05DnsIdentifiers.resolveUserHexOrNull
import com.vitorpamplona.quartz.nip19Bech32.Bech32Transcription
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlin.coroutines.cancellation.CancellationException

/**
 * `amy login KEY [--password X]` — import any of the identifier forms
 * Amethyst's login screen accepts and persist the identity to the
 * data-dir. Mirrors [AccountSessionManager.loginSync] but on the JVM.
 *
 * Accepted forms (tried in this order):
 *  - nsec1…                                → full account
 *  - ncryptsec… + --password X             → NIP-49 decrypt → full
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
        |  login KEY [--password X]     KEY: nsec | ncryptsec (needs --password, alias --pw) |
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
        """.trimMargin()

    suspend fun run(
        dataDir: DataDir,
        rest: Array<String>,
    ): Int {
        if (rest.firstOrNull() == "--help" || rest.firstOrNull() == "-h") {
            System.err.println(USAGE)
            return 0
        }
        val args = Args(rest)
        // NIP-46 NostrConnect (client-initiated) login: no key positional —
        // amy mints a transport key, prints an offer, and waits for a signer.
        if (args.bool("nostrconnect")) {
            return NostrConnect.login(dataDir, args)
        }
        if (args.positional.isEmpty()) {
            return Output.error("bad_args", "login <nsec|ncryptsec|mnemonic|npub|nprofile|hex|nip05|bunker://|-|--nostrconnect> [--password X]")
        }
        val readOnly = args.bool("read-only")
        val replace = args.bool("replace")
        val timeoutMs = args.timeoutMs(120)
        val bareHexIsPrivateKey = args.bool("private")
        val passwordFlag = args.flag("password")
        val pwAlias = args.flag("pw")
        args.rejectUnknown()
        // Not echoed: the stray words may be a mnemonic's.
        require(args.positional.size == 1) { "login takes one KEY (quote a mnemonic, or pass `-` and type it on stdin)" }
        requireRoom(dataDir, replace)?.let { return it }

        val key = SecretInput.read(args.positional(0, "key"), "the key").trim()
        val password = (passwordFlag ?: pwAlias)?.let { SecretInput.read(it, "the password") }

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
                if (signer != null) return Nip05SignerLogin.login(dataDir, key, signer, timeoutMs)
            }
        }

        val identity =
            resolveIdentity(Bech32Transcription.normalize(key), bareHexIsPrivateKey, password)
                ?: return Output.error(
                    "bad_key",
                    "could not read the key given as any supported identifier",
                )

        // For a bunker, the pubkey in the URI is the REMOTE SIGNER's key, which for many signer apps
        // (Amber, Amethyst) is a transport key distinct from the user's identity key: log in as the
        // app does ([BunkerLoginUseCase]: connect, then get_public_key) and save the account it names.
        // A signer that can't say which account it signs for fails the login: guessing would save
        // an account that is not the user's.
        val account =
            if (identity.bunker != null) {
                bunkerLogin(Bech32Transcription.normalize(key), identity, timeoutMs) ?: return Output.error(
                    "signer_error",
                    "the bunker did not say which account it signs for (get_public_key); nothing was saved",
                )
            } else {
                identity
            }
        save(dataDir, account)

        Output.emit(
            mapOf(
                "npub" to account.npub,
                "hex" to account.pubKeyHex,
                "read_only" to !account.canSign,
                "signer" to if (account.bunker != null) "bunker" else "local",
                "bunker_relays" to account.bunker?.relays,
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
     * replaces a held private key.
     */
    internal fun save(
        dataDir: DataDir,
        account: Identity,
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
        dataDir.saveIdentity(account)
        // The key left behind in a backend this account no longer uses (the keychain).
        old?.secret?.let { if (it != dataDir.loadIdentityFileOrNull()?.secret) dataDir.secrets.delete(it) }
        Aliases.setSelf(dataDir, account.npub)
    }

    /**
     * Connects to the bunker of [provisional] with its transport key, as the app's login does
     * ([BunkerLoginUseCase]), and returns the identity of the account the signer names (NIP-46
     * `get_public_key`), or null when the bunker can't be reached or won't answer. The connect
     * secret stays in the identity: amy's runs reconnect with it.
     */
    private suspend fun bunkerLogin(
        uri: String,
        provisional: Identity,
        timeoutMs: Long,
    ): Identity? {
        if (provisional.bunker == null) return null
        val okhttp = LocalOnly.httpClientBuilder().socketFactory(TcpNoDelaySocketFactory).build()
        val client = NostrClient(websocketBuilder = BasicOkHttpWebSocket.Builder { okhttp })
        return try {
            client.connect()
            val result =
                BunkerLoginUseCase.execute(
                    bunkerUri = uri,
                    ephemeralSigner = NostrSignerInternal(provisional.clientKeyPair()),
                    client = client,
                    clientMetadata = AmyPlatformFactories.CLIENT_METADATA,
                    onAuthUrl = { url -> System.err.println("[nip46] authorize this request in a browser, then it will continue:\n  $url") },
                    answerTimeoutMs = timeoutMs,
                )
            result.signer.closeSubscription()
            val real = result.pubKeyHex.lowercase()
            provisional.copy(pubKeyHex = real, npub = real.hexToByteArray().toNpub())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            System.err.println("[nip46] could not resolve identity via get_public_key: ${e.message}")
            null
        } finally {
            client.close()
        }
    }

    private suspend fun resolveIdentity(
        key: String,
        bareHexIsPrivateKey: Boolean,
        password: String?,
    ): Identity? {
        // The app's parser, with amy's one difference: a bare 64-hex string is a pubkey (read-only)
        // unless --private says it is a private key.
        return when (val parsed = LoginKeyParser.parse(key, bareHexIsPrivateKey = bareHexIsPrivateKey, password = password)) {
            is ParsedLogin.Bunker -> Identity.fromBunkerUri(parsed.uri)

            is ParsedLogin.PrivateKey -> Identity.fromPrivateKey(parsed.privKey)

            is ParsedLogin.PublicKey -> Identity.fromPublicKeyHex(parsed.pubKeyHex)

            // Read-only: the address's pubkey (a signer it names was tried before this).
            is ParsedLogin.Nip05 -> resolveUserHexOrNull(parsed.address, nip05Client())?.let { Identity.fromPublicKeyHex(it) }

            ParsedLogin.NeedsPassword -> throw IllegalArgumentException("ncryptsec input requires --password")

            is ParsedLogin.Invalid -> null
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
