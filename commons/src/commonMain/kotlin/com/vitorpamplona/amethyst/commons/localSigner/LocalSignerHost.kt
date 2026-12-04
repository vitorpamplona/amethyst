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
package com.vitorpamplona.amethyst.commons.localSigner

import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientInfo
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46ClientStore
import com.vitorpamplona.amethyst.commons.connectedApps.nip46.Nip46PermissionAuthorizer
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppConnectResult
import com.vitorpamplona.amethyst.commons.connectedApps.signers.AppSignerPolicy
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrOpDecision
import com.vitorpamplona.amethyst.commons.connectedApps.signers.NostrSignerOp
import com.vitorpamplona.amethyst.commons.connectedApps.signers.SensitiveSignerOps
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.nip46Signer.Nip46ConsentPrompter
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5f
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fPermission
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fCaller
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginDecision
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fLoginRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fOperation
import com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerHost
import com.vitorpamplona.quartz.nip89AppHandlers.clientTag.withoutClientTag
import com.vitorpamplona.quartz.utils.cache.LargeCache
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Amethyst's side of NIP-5F: the policy behind [com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer].
 *
 * A program on this computer logs in to one of the loaded accounts that can sign (never one that
 * itself signs through a local signer, which could be this very socket), and from then on is a
 * connected app of that account, gated like a NIP-46 client: the same Connected Apps ledger, under
 * `nip5f:<account>:<clientId>`, the same trust levels, and the same consent windows.
 *
 * Logging in is NIP-46's `nostrconnect://` consent: the program's name, the permissions it asked
 * for and a trust level. To pick among several accounts the question goes to each in turn, the
 * account on screen first, until the user connects one; "Block" stops there.
 *
 * Program names, urls and icons are what the program says: shown, never trusted.
 */
class LocalSignerHost(
    /** The accounts loaded right now. */
    private val accounts: () -> Collection<Account>,
    /** The account on screen, asked first. */
    private val activeAccount: () -> HexKey?,
    private val clientStore: Nip46ClientStore,
    private val consent: Nip46ConsentPrompter,
    override val name: String = "Amethyst",
) : Nip5fSignerHost {
    /**
     * One authorizer per loaded account, so session grants ("until restart") last while it stays
     * loaded. Kept with the [Account] it was built for: one logged out and back in is a new
     * instance, with its own ledger and signer, and gets a new authorizer.
     */
    private val authorizers = LargeCache<HexKey, Pair<Account, Nip46PermissionAuthorizer>>()

    /** One login question at a time: two programs logging in at once would stack windows. */
    private val loginLock = Mutex()

    private val revisionState = MutableStateFlow(0)

    /** Moves on every login and logout, so a screen listing [loggedIn] knows when to read it again. */
    val revision: StateFlow<Int> = revisionState

    private fun eligible(account: Account): Boolean = account.settings.isWriteable() && !account.settings.usesLocalSigner() && account.signer.isWriteable()

    private fun loaded(pubKey: HexKey): Account? = accounts().firstOrNull { it.signer.pubKey == pubKey }

    private fun accountFor(pubKey: HexKey): Account? = loaded(pubKey)?.takeIf(::eligible)

    private fun authorizerFor(account: Account): Nip46PermissionAuthorizer {
        authorizers.get(account.signer.pubKey)?.let { (builtFor, authorizer) -> if (builtFor === account) return authorizer }
        return newAuthorizer(account).also { authorizers.put(account.signer.pubKey, account to it) }
    }

    private fun newAuthorizer(account: Account): Nip46PermissionAuthorizer {
        val signer = account.signer.withoutClientTag()
        return Nip46PermissionAuthorizer(
            ledger = account.signerPermissionLedger,
            signerPubKey = account.signer.pubKey,
            // The NIP-5F secret was checked before the host is asked anything.
            validateSecret = { _, _ -> true },
            clientStore = clientStore,
            opConsent = { coordinate, clientId, op, request -> consent.requestOp(coordinate, clientId, op, request, signer) },
            coordinatePrefix = Nip46PermissionAuthorizer.NIP5F_COORDINATE_PREFIX,
        )
    }

    /** The login's record in the shared client store: there even while its account isn't loaded. */
    private fun coordinateOf(
        pubKey: HexKey,
        clientId: String,
    ) = "${Nip46PermissionAuthorizer.NIP5F_COORDINATE_PREFIX}:$pubKey:$clientId"

    override suspend fun isKnownClient(clientId: String): Boolean = clientStore.load(knownClientKey(clientId)) != null

    override suspend fun login(request: Nip5fLoginRequest): Nip5fLoginDecision =
        loginLock.withLock {
            val active = activeAccount()
            val candidates = accounts().filter(::eligible).sortedByDescending { it.signer.pubKey == active }
            if (candidates.isEmpty()) return Nip5fLoginDecision.Declined("no account can sign")

            val hello = request.client.hello
            val requestedOps = request.permissions.mapNotNull(::opOf).distinct()

            for (account in candidates) {
                val authorizer = authorizerFor(account)
                val coordinate = authorizer.coordinateFor(request.client.id)
                // NIP-5F: get_public_key always asks, even when the program already has this account.
                when (val answer = consent.requestNostrConnectConsent(coordinate, hello.client, hello.url, hello.image, requestedOps)) {
                    is AppConnectResult.Connected -> {
                        val ledger = account.signerPermissionLedger
                        ledger.setPolicy(coordinate, answer.policy)
                        // Sensitive ops are never pre-granted from the declared permissions.
                        if (answer.policy != AppSignerPolicy.PARANOID) {
                            requestedOps.filterNot(SensitiveSignerOps::isSensitive).forEach { ledger.setOpDecision(coordinate, it, NostrOpDecision.ALLOW) }
                        }
                        ledger.updateLastUsed(coordinate)
                        val info = Nip46ClientInfo(name = hello.client, url = hello.url, image = hello.image)
                        clientStore.store(coordinate, info)
                        clientStore.store(knownClientKey(request.client.id), info)
                        revisionState.update { it + 1 }
                        return Nip5fLoginDecision.Approved(account.signer.pubKey)
                    }

                    AppConnectResult.Blocked -> {
                        return Nip5fLoginDecision.Declined("blocked by user")
                    }

                    AppConnectResult.Cancelled -> {
                        continue
                    }
                }
            }
            Nip5fLoginDecision.Declined()
        }

    override suspend fun isLoggedIn(
        clientId: String,
        pubKey: HexKey,
    ): Boolean {
        // An account not loaded yet (Amethyst starting) or no longer eligible keeps its logins:
        // answering false would be error 4 and make the program log in again. Its signerFor is
        // null instead, error 10, so the program keeps the login and only this request fails.
        // A login is the ledger's policy plus the client record; a logout drops both.
        val coordinate = coordinateOf(pubKey, clientId)
        val account = loaded(pubKey) ?: return clientStore.load(coordinate) != null
        val authorizer = authorizerFor(account)
        if (!authorizer.isPaired(clientId)) return false
        if (clientStore.load(coordinate) != null) return true
        // Logged out while the account wasn't loaded: finish that logout in its ledger.
        authorizer.forget(clientId)
        return false
    }

    override suspend fun logout(
        clientId: String,
        pubKey: HexKey,
    ) {
        val account = loaded(pubKey)
        if (account != null) {
            authorizerFor(account).forget(clientId)
        } else {
            // Its ledger can't be reached while it isn't loaded; dropping the record ends the login.
            clientStore.remove(coordinateOf(pubKey, clientId))
        }
        revisionState.update { it + 1 }
    }

    override suspend fun authorize(
        client: Nip5fCaller,
        pubKey: HexKey,
        operation: Nip5fOperation,
    ): Boolean {
        val account = accountFor(pubKey) ?: return false
        return authorizerFor(account).authorize(client.id, requestOf(operation))
    }

    override suspend fun signerFor(pubKey: HexKey): NostrSigner? =
        // Signing for another program: its template is signed as received, without our client tag.
        accountFor(pubKey)?.signer?.withoutClientTag()

    /** The programs logged in to [account]: their coordinate and what they said they are. */
    suspend fun loggedIn(account: Account): Map<String, Nip46ClientInfo?> {
        val prefix = coordinateOf(account.signer.pubKey, "")
        return account.signerPermissionLedger.store
            .allPolicies()
            .keys
            .filter { it.startsWith(prefix) }
            .associateWith { clientStore.load(it) }
    }

    companion object {
        /** Where a client this signer gave a secret to is remembered, apart from its logins. */
        fun knownClientKey(clientId: String) = "nip5fclient:$clientId"

        /** A NIP-55 permission as the ledger's op; one the ledger can't express is dropped. */
        fun opOf(permission: Nip5fPermission): NostrSignerOp? =
            when (permission.type) {
                Nip5f.METHOD_SIGN_EVENT -> permission.kind?.let { NostrSignerOp.SignKind(it) }
                Nip5f.METHOD_NIP44_ENCRYPT, Nip5f.METHOD_NIP04_ENCRYPT -> NostrSignerOp.Encrypt
                Nip5f.METHOD_NIP44_DECRYPT, Nip5f.METHOD_NIP04_DECRYPT -> NostrSignerOp.Decrypt
                else -> null
            }

        /**
         * The operation as the NIP-46 request the authorizer and the consent windows understand. The
         * id is never sent anywhere; the windows only read the method and its fields.
         */
        fun requestOf(operation: Nip5fOperation): BunkerRequest =
            when (operation) {
                is Nip5fOperation.SignEvent -> BunkerRequestSign(event = operation.template)
                is Nip5fOperation.Encrypt ->
                    if (operation.method == Nip5f.METHOD_NIP04_ENCRYPT) {
                        BunkerRequestNip04Encrypt(pubKey = operation.peer, message = operation.plaintext)
                    } else {
                        BunkerRequestNip44Encrypt(pubKey = operation.peer, message = operation.plaintext)
                    }
                is Nip5fOperation.Decrypt ->
                    if (operation.method == Nip5f.METHOD_NIP04_DECRYPT) {
                        BunkerRequestNip04Decrypt(pubKey = operation.peer, ciphertext = operation.ciphertext)
                    } else {
                        BunkerRequestNip44Decrypt(pubKey = operation.peer, ciphertext = operation.ciphertext)
                    }
            }
    }
}
