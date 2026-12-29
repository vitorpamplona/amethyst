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
package com.vitorpamplona.amethyst.appfunctions

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionNotSupportedException
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionServiceEntryPoint
import com.vitorpamplona.amethyst.Amethyst
import com.vitorpamplona.amethyst.commons.actions.FollowActions
import com.vitorpamplona.amethyst.commons.actions.SearchActions
import com.vitorpamplona.amethyst.commons.chats.privateDM.send.dmMessageTemplate
import com.vitorpamplona.amethyst.commons.defaults.DefaultNIP65RelaySet
import com.vitorpamplona.amethyst.commons.home.dal.HomeNewThreadFeedFilter
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.chats.ChatFeedType
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.model.payments.describe
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.describe
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.SubPurpose
import com.vitorpamplona.amethyst.commons.relayClient.subscriptions.taggedAs
import com.vitorpamplona.amethyst.commons.search.QueryParser
import com.vitorpamplona.amethyst.commons.service.InvoiceOutcome
import com.vitorpamplona.amethyst.commons.service.lnurl.LightningInvoiceResolver
import com.vitorpamplona.amethyst.commons.service.lnurl.OkHttpLnurlTransport
import com.vitorpamplona.amethyst.commons.service.zaps.ZapContext
import com.vitorpamplona.amethyst.commons.service.zaps.ZapPlanner
import com.vitorpamplona.marmot.RecipientRelayFetcher
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirmDetailed
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.base.BaseDMGroupEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip19Bech32.decodePublicKey
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent
import com.vitorpamplona.quartz.nip55AndroidSigner.client.NostrSignerExternal
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.LnurlForm
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.put

/**
 * Bridge that exposes Amethyst's "verbs" (commons/.../actions/) to the Android
 * App Functions runtime, which Gemini and other system agents can drive.
 *
 * Built against androidx.appfunctions 1.0.0. Scoped to the `play` build
 * flavor only — the F-Droid channel ships without any Google AI
 * dependencies.
 *
 * The service's entry point: the KSP compiler reads the
 * `@AppFunctionDeclaration` methods declared here (not inherited ones),
 * generates [AmethystAppFunctionService], the concrete subclass that
 * dispatches each request to them, and writes their descriptions to the
 * `amethyst_app_functions.xml` asset. play/AndroidManifest.xml declares
 * that service. It needs API 36 ([AppFunctionService]): Android 14–15
 * devices with the AppFunctions extension library, which alpha09's
 * merged-in extension service also served, are not covered.
 *
 * Read verbs work with any account state. Write verbs (post / follow /
 * unfollow / sendDm) require a signer that can sign in-process — i.e.
 * a local [NostrSignerInternal] or a remote NIP-46 bunker. NIP-55
 * external signers (Amber) are refused with
 * [AppFunctionNotSupportedException] for now because the agent
 * dispatch happens outside the foreground task stack — the user can't
 * see the Amber approval activity from inside Gemini. See
 * `amethyst/plans/2026-05-25-appfunctions-signer-prompts.md` for the
 * design and the planned PendingIntent escape hatch.
 *
 * Account scoping uses the currently active account from
 * [com.vitorpamplona.amethyst.Amethyst.instance.sessionManager] — the same
 * Account the foreground UI is bound to. When no account is signed in,
 * every function returns an empty result rather than failing the call.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
@AppFunctionServiceEntryPoint(
    serviceName = "AmethystAppFunctionService",
    appFunctionXmlFileName = "amethyst_app_functions",
)
abstract class AmethystAppFunctions : AppFunctionService() {
    /**
     * Find a person on Nostr by name, handle, or NIP-05. Use when the user
     * wants to look someone up on Nostr ("find vitor on nostr", "search for
     * jack dorsey", "who is alice@damus on nostr"), translate a display
     * name to an npub, or discover a user before following / DMing /
     * zapping them.
     *
     * Backed by NIP-50 full-text search across the active account's
     * configured search relays (kind:10007), with a fallback to
     * Amethyst's curated default search-relay set.
     *
     * Results carrying a NIP-05 claim are verified in parallel and dropped
     * when the claim explicitly fails — the listed domain doesn't sign for
     * that pubkey, or returns a different one. Profiles with no NIP-05 at
     * all are kept (no claim, nothing to refute). This is the
     * anti-impersonation guard for the downstream write verbs: if Gemini
     * asks the user "do you mean alice@damus.io?" the user should be able
     * to trust that the npub actually controls that handle.
     *
     * @param query free-form search text (display name, NIP-05 handle, etc.)
     * @param limit max number of profiles to return — capped to 50.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchProfiles(
        query: String,
        limit: Int = 10,
    ): SearchProfilesResult {
        val cappedLimit = limit.coerceIn(1, 50)
        val filter = SearchActions.searchProfilesFilter(query, cappedLimit) ?: return SearchProfilesResult.empty()

        // Snapshot the active account + relay set + client at function entry
        // and never touch sessionManager again from this dispatch. If the
        // user switches account mid-fetch, this snapshot keeps the request
        // routed to the relays we originally queried — caller still gets a
        // coherent result rather than events mixed across accounts.
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchProfilesResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.SEARCH, ASSISTANT)

        // SearchRelayListState's flow already resolves to a concrete relay
        // set: NIP-44-decrypted private entries + public entries, or the
        // curated default set when the user has no kind:10007. Same source
        // of truth the foreground UI uses.
        val relays = account.searchRelayList.flow.value
        if (relays.isEmpty()) return SearchProfilesResult.empty()

        // Quartz's INostrClient.fetchAll handles subscribe → drain on
        // EOSE/closed/cannot-connect → unsubscribe → dedup by id → sort
        // newest-first. Wraps everything in a withTimeoutOrNull(idleTimeoutMs)
        // so a slow relay can't stall the dispatch.
        val events =
            client.fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val candidates =
            events
                .mapNotNull { it as? MetadataEvent }
                .distinctBy { it.pubKey }
                .sortedByDescending { it.createdAt }
                .take(cappedLimit)

        // Verify NIP-05 claims in parallel with a bounded timeout, then
        // drop only the ones that explicitly fail (the domain returns a
        // different pubkey, or no entry for the local part). Network
        // errors / DNS failures / timeouts are inconclusive — keep those
        // so a flaky .well-known doesn't censor legitimate users.
        val verified =
            withTimeoutOrNull(NIP05_FILTER_TIMEOUT_MS) {
                coroutineScope {
                    candidates
                        .map { meta ->
                            async { meta to nip05IsExplicitlyFailed(meta) }
                        }.awaitAll()
                }
            } ?: candidates.map { it to false }

        val hits =
            verified
                .filterNot { (_, failed) -> failed }
                .map { (meta, _) -> meta.toProfileHit() }

        return SearchProfilesResult(matches = hits)
    }

    /**
     * Returns true only when the recipient's kind:0 carries a NIP-05 claim
     * that the listed domain actively refuses to sign for. Returns false
     * for "no claim", "unparseable claim", "network error", "namecoin
     * unreachable" — those are inconclusive, not refutations.
     */
    private suspend fun nip05IsExplicitlyFailed(meta: MetadataEvent): Boolean {
        val claim =
            meta
                .contactMetaData()
                ?.nip05
                ?.trim()
                .orEmpty()
        if (claim.isEmpty()) return false
        val parsed = Nip05Id.parse(claim) ?: return false
        return runCatchingCancellable {
            !Amethyst.instance.nip05Client.verify(parsed, meta.pubKey)
        }.getOrElse {
            // verify() throws IllegalStateException on network / parse
            // errors — treat as inconclusive rather than a failure.
            false
        }
    }

    /**
     * Read the user's Nostr timeline / home feed. Use when the user asks
     * "what's new on Nostr", "what's happening on Nostr today", "catch me
     * up on my Nostr feed", or wants a summary of recent posts from
     * people they follow.
     *
     * Drains recent kind:1 short text notes from the people the active
     * account follows; the same query the Amethyst home-feed UI runs,
     * truncated to one batch. Queries the account's home relays (NIP-65
     * outbox + any private storage + local relays).
     *
     * @param limit max notes to return, capped to 200. Default 30.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getRecentFromFollows(limit: Int = 30): SearchNotesResult {
        val cappedLimit = limit.coerceIn(1, 200)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchNotesResult.empty()

        val events = fetchFollowFeed(account = account, sinceSecs = null, limit = cappedLimit)
        return SearchNotesResult(matches = events.map { it.toNoteHit() })
    }

    /**
     * Build a structured digest of the user's Nostr home feed for an
     * AI summary. Use when the user asks "summarize my Nostr feed",
     * "give me a digest of what my follows posted today", "recap
     * Nostr for me", "what have people been talking about on Nostr",
     * "summarize what's on my Nostr home screen", or any "summary /
     * digest / recap of my Nostr timeline" intent.
     *
     * **Mirrors the home page exactly.** Runs the same
     * `HomeNewThreadFeedFilter` the Amethyst home screen uses against
     * the local event cache — so the LLM sees what the user would see
     * if they opened the app: short text notes, reposts (deduped),
     * long-form articles, polls, comments, audio, classifieds,
     * highlights, and the rest. Respects the user's currently selected
     * NIP-51 follow list (not just plain kind:3), filters muted users,
     * and excludes replies (top-level threads only).
     *
     * Because the feed is read from the local cache rather than drained
     * fresh from relays, the digest reflects what the foreground app
     * has previously gathered — sparse if the app hasn't been opened
     * recently. Open Amethyst before asking the agent to summarise if
     * you want the freshest possible result.
     *
     * Returns the raw notes plus pre-extracted signals the LLM needs
     * to write a useful summary without re-deriving them: total note
     * count, unique author count, top hashtags in the window, and the
     * most-mentioned users (display names resolved from local kind:0
     * cache). The LLM composes the natural-language summary from
     * these.
     *
     * @param hoursBack window size in hours. Capped to 168 (7 days),
     *   default 12. Events older than this are excluded from both the
     *   stats and the body.
     * @param maxNotes max notes returned in the body. Capped to 200.
     *   Default 60 — big enough for a meaningful summary, small enough
     *   to fit comfortably in the LLM's prompt. Stats are computed
     *   over the full in-window set, not just the trimmed body.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getFeedDigest(
        hoursBack: Int = 12,
        maxNotes: Int = 60,
    ): FeedDigestResult {
        val cappedHours = hoursBack.coerceIn(1, 24 * 7)
        val cappedMaxNotes = maxNotes.coerceIn(1, 200)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return FeedDigestResult.empty()

        val sinceSecs = TimeUtils.now() - cappedHours.toLong() * 3600L

        // Use the same filter the home screen uses, so the digest
        // mirrors what the user actually sees in the UI. The filter
        // reads from LocalCache (already maintained by the foreground
        // subscriptions) and applies the user's selected follow list,
        // mutes, repost dedup, and new-thread-only rule.
        val feed =
            HomeNewThreadFeedFilter(account)
                .feed()
                .asSequence()
                .mapNotNull { it.event }
                // Private notes (unsigned rumors) stay out of what the OS assistant reads.
                .filter { it.sig.isNotEmpty() }
                .filter { it.createdAt >= sinceSecs }
                .toList()

        // Hashtag frequencies — case-folded so `#Bitcoin` and
        // `#bitcoin` collapse to one bucket.
        val hashtagCounts = HashMap<String, Int>()
        // Mention frequencies, keyed by mentioned pubkey hex.
        val mentionCounts = HashMap<HexKey, Int>()
        val uniqueAuthors = HashSet<HexKey>()

        for (ev in feed) {
            uniqueAuthors.add(ev.pubKey)
            for (tag in ev.tags) {
                if (tag.size < 2) continue
                when (tag[0]) {
                    "t" -> {
                        val cleaned = tag[1].trim().removePrefix("#").lowercase()
                        if (cleaned.isNotEmpty()) {
                            hashtagCounts.merge(cleaned, 1, Int::plus)
                        }
                    }

                    "p" -> {
                        // Skip self-mentions (the author tags themself
                        // in some clients) — not useful for the digest.
                        if (tag[1].length == 64 && tag[1] != ev.pubKey) {
                            mentionCounts.merge(tag[1], 1, Int::plus)
                        }
                    }
                }
            }
        }

        val topHashtags =
            hashtagCounts.entries
                .sortedByDescending { it.value }
                .take(TOP_HASHTAGS_LIMIT)
                .map { HashtagFrequency(tag = it.key, noteCount = it.value) }

        val topMentions =
            mentionCounts.entries
                .sortedByDescending { it.value }
                .take(TOP_MENTIONS_LIMIT)
                .map { (pub, count) ->
                    MentionFrequency(
                        npub = NPub.create(pub),
                        pubkeyHex = pub,
                        displayName = displayNameOf(pub),
                        mentionCount = count,
                    )
                }

        return FeedDigestResult(
            windowHours = cappedHours,
            totalNoteCount = feed.size,
            uniqueAuthorCount = uniqueAuthors.size,
            topHashtags = topHashtags,
            topMentions = topMentions,
            // Truncate to the caller-requested limit for the body —
            // the LLM has the stats either way and doesn't need every
            // note quoted. Sorted newest-first.
            notes =
                feed
                    .sortedByDescending { it.createdAt }
                    .take(cappedMaxNotes)
                    .map { it.toFeedNoteHit() },
        )
    }

    /**
     * Shared core of [getRecentFromFollows] and [getFeedDigest]: drain
     * recent kind:1 notes from the active account's follow set,
     * optionally filtered by `since`. Returns empty when there's no
     * account, no follows, or no relays configured.
     */
    private suspend fun fetchFollowFeed(
        account: com.vitorpamplona.amethyst.commons.model.Account,
        sinceSecs: Long?,
        limit: Int,
    ): List<TextNoteEvent> {
        val authors = account.kind3FollowList.flow.value.authors
        if (authors.isEmpty()) return emptyList()

        val relays =
            account.homeRelays.flow.value
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return emptyList()

        val filter =
            Filter(
                kinds = listOf(TextNoteEvent.KIND),
                authors = authors.toList(),
                since = sinceSecs,
                limit = limit,
            )
        return Amethyst.instance.client
            .taggedAs(SubPurpose.HOME_FEED, ASSISTANT)
            .fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            ).mapNotNull { it as? TextNoteEvent }
            .take(limit)
    }

    /**
     * Read recent Nostr posts from a specific user. Use when the user
     * asks "what did Snowden post recently on Nostr", "catch me up on
     * what Jack has been posting", "show me Alice's latest notes", or
     * wants to see one specific Nostr user's activity.
     *
     * Pass the target user's npub or hex pubkey — use [searchProfiles]
     * first if you only have a display name. Queries the target's
     * NIP-65 write relays when cached, falling back to the active
     * account's home relays.
     *
     * @param user npub (`npub1…`) or 64-character hex pubkey.
     * @param limit max notes to return, capped to 100. Default 20.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getNotesByUser(
        user: String,
        limit: Int = 20,
    ): SearchNotesResult {
        val cappedLimit = limit.coerceIn(1, 100)
        val pubkey = decodeUserOrThrow(user)

        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchNotesResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.USER_PROFILE, ASSISTANT)

        val targetWriteRelays =
            account.cache
                .checkGetOrCreateUser(pubkey)
                ?.outboxRelays()
                ?.toSet()
                .orEmpty()
        val relays =
            targetWriteRelays
                .ifEmpty { account.homeRelays.flow.value }
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return SearchNotesResult.empty()

        val filter =
            Filter(
                kinds = listOf(TextNoteEvent.KIND),
                authors = listOf(pubkey),
                limit = cappedLimit,
            )
        val events =
            client.fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val hits =
            events
                .mapNotNull { it as? TextNoteEvent }
                .filter { it.pubKey == pubkey }
                .take(cappedLimit)
                .map { it.toNoteHit() }

        return SearchNotesResult(matches = hits)
    }

    /**
     * Look up one Nostr profile by npub or hex pubkey. Use when the user
     * asks "who is npub1…", "tell me about [npub]", "what's [user]'s
     * Nostr profile", or wants the bio / NIP-05 / Lightning address of a
     * specific Nostr user.
     *
     * Returns the latest kind:0 metadata — cache-first, with a short
     * network fallback when the user's profile hasn't been observed
     * locally yet.
     *
     * @param user npub (`npub1…`) or 64-character hex pubkey.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getProfile(user: String): GetProfileResult {
        val pubkey = decodeUserOrThrow(user)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return GetProfileResult.notFound(pubkey)

        // Cache-first: the foreground UI keeps observed metadata around.
        val cached =
            account.cache
                .checkGetOrCreateUser(pubkey)
                ?.metadataOrNull()
        if (cached != null) {
            val info = cached.flow.value?.info
            return GetProfileResult(
                found = true,
                profile =
                    ProfileHit(
                        npub = NPub.create(pubkey),
                        pubkeyHex = pubkey,
                        displayName = cached.bestName(),
                        about = info?.about,
                        nip05 = cached.nip05(),
                        picture = cached.profilePicture(),
                        lnAddress = cached.lnAddress(),
                    ),
            )
        }

        // Cache miss: drain bootstrap relays for the latest kind:0.
        val client = Amethyst.instance.client.taggedAs(SubPurpose.USER_PROFILE, ASSISTANT)
        val relays =
            account.homeRelays.flow.value
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return GetProfileResult.notFound(pubkey)

        val filter =
            Filter(
                kinds = listOf(MetadataEvent.KIND),
                authors = listOf(pubkey),
                limit = 1,
            )
        val event =
            client
                .fetchAll(
                    filters = relays.associateWith { listOf(filter) },
                    idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
                ).mapNotNull { it as? MetadataEvent }
                .filter { it.pubKey == pubkey }
                .maxByOrNull { it.createdAt }
                ?: return GetProfileResult.notFound(pubkey)

        return GetProfileResult(found = true, profile = event.toProfileHit())
    }

    /**
     * Find Nostr posts about a topic via hashtag. Use when the user asks
     * "show me Nostr posts about Bitcoin", "find Nostr discussion of
     * #Tor", "what's the Nostr take on [topic]", or wants to browse
     * conversation about a specific subject.
     *
     * Pass the tag value without the leading `#` — "bitcoin", not
     * "#bitcoin". The hashtag is lowercased before matching (the
     * convention most Nostr clients follow).
     *
     * @param hashtag the tag value without the leading `#`.
     * @param limit max notes to return, capped to 100. Default 30.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchByHashtag(
        hashtag: String,
        limit: Int = 30,
    ): SearchNotesResult {
        val tag = hashtag.trim().removePrefix("#").lowercase()
        if (tag.isEmpty()) throw AppFunctionInvalidArgumentException("hashtag must not be blank")
        val cappedLimit = limit.coerceIn(1, 100)

        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchNotesResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.TAG_FEED, ASSISTANT)
        val relays =
            account.homeRelays.flow.value
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return SearchNotesResult.empty()

        val filter =
            Filter(
                kinds = listOf(TextNoteEvent.KIND),
                tags = mapOf("t" to listOf(tag)),
                limit = cappedLimit,
            )
        val events =
            client.fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val hits =
            events
                .mapNotNull { it as? TextNoteEvent }
                .take(cappedLimit)
                .map { it.toNoteHit() }

        return SearchNotesResult(matches = hits)
    }

    /**
     * Report who the user is signed in as on Nostr. Use when the user
     * asks "who am I logged in as on Nostr", "what's my npub", "what's
     * my Nostr identity", "how many people do I follow on Nostr", or
     * any other "tell me about my Nostr account" query.
     *
     * Returns the active account's npub, display name, NIP-05 handle,
     * follow count, and how many relays are configured for outbox /
     * DM inbox. Use this for Nostr-side diagnostics rather than as a
     * general "who am I" answer.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getActiveAccountInfo(): AccountInfoResult {
        val account =
            Amethyst.instance.sessionManager.loggedInAccount() ?: return AccountInfoResult.signedOut()

        val myPub = account.signer.pubKey
        val myUser = account.cache.checkGetOrCreateUser(myPub)
        val meta = myUser?.metadataOrNull()

        return AccountInfoResult(
            signedIn = true,
            npub = NPub.create(myPub),
            pubkeyHex = myPub,
            displayName = meta?.bestName(),
            nip05 = meta?.nip05(),
            followCount = account.kind3FollowList.userList.value.size,
            outboxRelayCount = account.homeRelays.flow.value.size,
            dmRelayCount = account.dmRelays.flow.value.size,
        )
    }

    /**
     * Most recent kind:1 notes the active account itself published. For
     * "what did I post recently?" — drains the user's own outbox relays
     * filtered to their own pubkey.
     *
     * @param limit max notes to return, capped to 100. Default 20.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getMyRecentNotes(limit: Int = 20): SearchNotesResult {
        val cappedLimit = limit.coerceIn(1, 100)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchNotesResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.ACCOUNT_DATA, ASSISTANT)
        val relays =
            account.homeRelays.flow.value
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return SearchNotesResult.empty()

        val myPub = account.signer.pubKey
        val filter =
            Filter(
                kinds = listOf(TextNoteEvent.KIND),
                authors = listOf(myPub),
                limit = cappedLimit,
            )
        val events =
            client.fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val hits =
            events
                .mapNotNull { it as? TextNoteEvent }
                .filter { it.pubKey == myPub }
                .take(cappedLimit)
                .map { it.toNoteHit() }

        return SearchNotesResult(matches = hits)
    }

    /**
     * Notes where someone tagged the active account with a `p` tag —
     * the Nostr equivalent of being @-mentioned. Use this for "did
     * anyone mention me recently?".
     *
     * @param limit max notes to return, capped to 100. Default 20.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getMyMentions(limit: Int = 20): SearchNotesResult {
        val cappedLimit = limit.coerceIn(1, 100)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchNotesResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.NOTIFICATIONS, ASSISTANT)
        val relays =
            account.homeRelays.flow.value
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return SearchNotesResult.empty()

        val myPub = account.signer.pubKey
        val filter =
            Filter(
                kinds = listOf(TextNoteEvent.KIND),
                tags = mapOf("p" to listOf(myPub)),
                limit = cappedLimit,
            )
        val events =
            client.fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val hits =
            events
                .mapNotNull { it as? TextNoteEvent }
                .take(cappedLimit)
                .map { it.toNoteHit() }

        return SearchNotesResult(matches = hits)
    }

    /**
     * Replies to a specific note (kind:1 events with an `e` tag
     * pointing at [eventId]). Used for "did anyone respond to my last
     * post?" — pass `getMyRecentNotes(1).matches.first().eventId`
     * from a previous call, or any other note you want to track.
     *
     * @param eventId 64-character hex id of the note being replied to.
     * @param limit max replies to return, capped to 100. Default 20.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getRepliesToNote(
        eventId: String,
        limit: Int = 20,
    ): SearchNotesResult {
        if (eventId.length != 64) {
            throw AppFunctionInvalidArgumentException("eventId must be 64-character hex (nevent bech32 not yet supported)")
        }
        val cappedLimit = limit.coerceIn(1, 100)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchNotesResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.THREAD, ASSISTANT)
        val relays =
            account.homeRelays.flow.value
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return SearchNotesResult.empty()

        val filter =
            Filter(
                kinds = listOf(TextNoteEvent.KIND),
                tags = mapOf("e" to listOf(eventId)),
                limit = cappedLimit,
            )
        val events =
            client.fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val hits =
            events
                .mapNotNull { it as? TextNoteEvent }
                .filter { it.id != eventId } // self-reference safety
                .take(cappedLimit)
                .map { it.toNoteHit() }

        return SearchNotesResult(matches = hits)
    }

    /**
     * Report how many sats the user earned on Nostr in a time window.
     * Use when the user asks "did I get any zaps today", "how many sats
     * did I earn on Nostr this week", "did anyone zap my last post",
     * or wants a summary of incoming NIP-57 Lightning zaps.
     *
     * Drains kind:9735 zap receipts addressed to the user in the window
     * and parses the bolt11 invoice from each to compute total sats.
     * Returns total + per-window zap count + unique zapper count.
     *
     * @param hoursBack window size in hours. Capped to 168 (7 days),
     *   default 24.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getZapsReceived(hoursBack: Int = 24): ZapsReceivedResult {
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return ZapsReceivedResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.NOTIFICATIONS, ASSISTANT)
        val relays =
            account.homeRelays.flow.value
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return ZapsReceivedResult.empty()

        val cappedHours = hoursBack.coerceIn(1, 24 * 7)
        val sinceSecs = TimeUtils.now() - cappedHours.toLong() * 3600L
        val myPub = account.signer.pubKey

        val filter =
            Filter(
                kinds = listOf(ZapReceiptEvent.KIND, Bolt12ZapEvent.KIND),
                tags = mapOf("p" to listOf(myPub)),
                since = sinceSecs,
                limit = 500,
            )
        val events =
            client.fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val receipts = events.mapNotNull { it as? ZapReceiptEvent }
        val zapperIds = mutableSetOf<HexKey>()
        var totalSats = 0L
        var unparseable = 0
        for (z in receipts) {
            val bolt11 =
                z.tags
                    .firstOrNull { it.size > 1 && it[0] == "bolt11" }
                    ?.get(1)
            val sats =
                bolt11
                    ?.let { runCatching { LnInvoiceUtil.getAmountInSats(it).toLong() }.getOrNull() }
                    ?: run {
                        unparseable++
                        0L
                    }
            totalSats += sats
            // Zap sender is recorded in the description's signed kind:9734;
            // we only have it as a pubkey-id mention via `P` tag on some
            // receipts. Best-effort:
            z.tags
                .firstOrNull { it.size > 1 && (it[0] == "P" || (it[0] == "p" && it[1] != myPub)) }
                ?.get(1)
                ?.let { zapperIds.add(it) }
        }

        return ZapsReceivedResult(
            windowHours = cappedHours,
            totalSats = totalSats,
            zapCount = receipts.size,
            uniqueZapperCount = zapperIds.size,
            unparseableInvoiceCount = unparseable,
        )
    }

    /**
     * Read recent Nostr direct messages. Use when the user asks "did I
     * get any Nostr DMs", "what did Alice DM me", "show me my recent
     * Nostr messages", "summarize my unread Nostr DMs", or wants
     * decrypted message content (not just notifications) from Nostr.
     *
     * Drains NIP-17 gift wraps from the active account's DM-inbox
     * relays, decrypts each in-process (Amethyst is the only place
     * the user's NIP-44 keys live), and returns the inner kind:14
     * messages with sender display names attached. File-attachment
     * DMs (kind:15) are filtered out for now to keep the response
     * small.
     *
     * @param peer optional npub/hex; when set, only returns messages
     *   to/from that specific peer. When null, returns conversations
     *   with anyone.
     * @param hoursBack window size in hours. Capped to 168 (7 days),
     *   default 24.
     * @param limit max messages to return, capped to 100. Default 20.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getRecentDms(
        peer: String?,
        hoursBack: Int = 24,
        limit: Int = 20,
    ): DmsResult {
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return DmsResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.DIRECT_MESSAGES, ASSISTANT)
        val cappedHours = hoursBack.coerceIn(1, 24 * 7)
        val cappedLimit = limit.coerceIn(1, 100)
        val peerPub = peer?.takeIf { it.isNotBlank() }?.let { decodeUserOrThrow(it) }

        // DM-inbox relays per kind:10050; fall back to home relays if the
        // user never published a kind:10050 (interop with stale clients).
        val relays =
            account.dmRelays.flow.value
                .ifEmpty { account.homeRelays.flow.value }
        if (relays.isEmpty()) return DmsResult.empty()

        val myPub = account.signer.pubKey
        val sinceSecs = TimeUtils.now() - cappedHours.toLong() * 3600L

        // NIP-59 gift wraps randomise their `created_at` up to two days
        // in the past, so we widen the filter by 2 days. Same trick the
        // foreground client and amy use.
        val filter =
            Filter(
                kinds = listOf(GiftWrapEvent.KIND),
                tags = mapOf("p" to listOf(myPub)),
                since = sinceSecs - TimeUtils.twoDays(),
                limit = 200,
            )
        val wraps =
            client
                .fetchAll(
                    filters = relays.associateWith { listOf(filter) },
                    idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
                ).mapNotNull { it as? GiftWrapEvent }

        val seen = HashSet<HexKey>()
        val messages = mutableListOf<DmMessage>()
        for (wrap in wraps) {
            val inner = wrap.unwrapAndUnsealOrNull(account.signer) ?: continue
            if (inner !is BaseDMGroupEvent) continue
            if (inner !is ChatMessageEvent) continue // skip file headers for v1; keep payload small
            if (!seen.add(inner.id)) continue
            // After widening for randomised `created_at`, drop anything
            // outside the requested window so the result honours the
            // caller's hoursBack.
            if (inner.createdAt < sinceSecs) continue
            if (peerPub != null && peerPub !in inner.groupMembers()) continue

            messages.add(
                DmMessage(
                    fromNpub = NPub.create(inner.pubKey),
                    fromPubkeyHex = inner.pubKey,
                    fromDisplayName = displayNameOf(inner.pubKey),
                    sentByMe = inner.pubKey == myPub,
                    content = inner.content,
                    createdAt = inner.createdAt,
                ),
            )
        }

        return DmsResult(
            windowHours = cappedHours,
            messages =
                messages
                    .sortedByDescending { it.createdAt }
                    .take(cappedLimit),
        )
    }

    /**
     * NIP-50 search restricted to NIP-23 long-form articles
     * (kind:30023). Use for "find Nostr articles about [topic]" when
     * the user wants written-up posts rather than short notes.
     *
     * @param query free-form search text.
     * @param limit max articles to return, capped to 50. Default 10.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchArticles(
        query: String,
        limit: Int = 10,
    ): SearchNotesResult {
        val cappedLimit = limit.coerceIn(1, 50)
        val filters =
            SearchActions
                .searchNotesFilters(
                    query = query,
                    kinds = listOf(LongFormContentEvent.KIND),
                    limit = cappedLimit,
                ).ifEmpty { return SearchNotesResult.empty() }

        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchNotesResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.SEARCH, ASSISTANT)
        val relays = account.searchRelayList.flow.value
        if (relays.isEmpty()) return SearchNotesResult.empty()

        val events =
            client.fetchAll(
                filters = relays.associateWith { filters },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val hits =
            events
                .mapNotNull { it as? LongFormContentEvent }
                .take(cappedLimit)
                .map { (it as com.vitorpamplona.quartz.nip01Core.core.Event).toFeedNoteHit() }

        return SearchNotesResult(matches = hits)
    }

    /**
     * Live audio/video streams currently broadcasting on Nostr (NIP-53
     * kind:30311 events with `status=live`). Use for "what's live on
     * Nostr right now?".
     *
     * @param limit max streams to return, capped to 50. Default 20.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getLiveStreams(limit: Int = 20): LiveStreamsResult {
        val cappedLimit = limit.coerceIn(1, 50)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return LiveStreamsResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.DISCOVER_FEED, ASSISTANT)
        val relays =
            account.homeRelays.flow.value
                .ifEmpty { DefaultNIP65RelaySet }
        if (relays.isEmpty()) return LiveStreamsResult.empty()

        // NIP-53 has no `since` semantics — a live activity can have an
        // arbitrarily old createdAt. We over-fetch and post-filter for
        // `isLive()`, which also applies the 8-hour staleness guard
        // (status=live + recent createdAt) baked into quartz.
        val filter =
            Filter(
                kinds = listOf(LiveActivitiesEvent.KIND),
                limit = cappedLimit * 4,
            )
        val events =
            client.fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val streams =
            events
                .mapNotNull { it as? LiveActivitiesEvent }
                .filter { it.isLive() }
                .take(cappedLimit)
                .map { ev ->
                    val hostPub = ev.host()?.pubKey
                    LiveStreamHit(
                        eventId = ev.id,
                        title = ev.title(),
                        summary = ev.summary(),
                        streamingUrl = ev.streaming(),
                        hostNpub = hostPub?.let { NPub.create(it) },
                        hostPubkeyHex = hostPub,
                        hostDisplayName = hostPub?.let { displayNameOf(it) },
                        startsAt = ev.starts(),
                        createdAt = ev.createdAt,
                    )
                }

        return LiveStreamsResult(streams = streams)
    }

    // ------------------------------------------------------------------
    // Write verbs — gated on a signer that can sign without launching a
    // foreground activity. See requireInProcessSigner below.
    // ------------------------------------------------------------------

    /**
     * Publish a short text note on Nostr. Use when the user asks "post
     * this to Nostr", "tweet this on Nostr", "share [X] on Nostr",
     * "publish a Nostr note saying [X]", or any other "send to Nostr"
     * intent for plain-text content.
     *
     * Publishes a NIP-10 kind:1 short text note as the signed-in user,
     * broadcast to the account's configured outbox relays. Returns per-
     * relay ack so the caller can confirm the post landed.
     *
     * @param text the note body. Cannot be blank; capped at 8000
     *   characters so an accidentally-pasted document doesn't try to
     *   become a Nostr post.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun postNote(text: String): WriteResult {
        val body = text.trim()
        if (body.isEmpty()) throw AppFunctionInvalidArgumentException("text cannot be blank")
        if (body.length > MAX_NOTE_LENGTH) {
            throw AppFunctionInvalidArgumentException("text is $${body.length} chars; cap is $MAX_NOTE_LENGTH")
        }

        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: throw notSignedIn()
        requireInProcessSigner(account.signer)
        val relays = account.outboxRelays.flow.value
        if (relays.isEmpty()) throw AppFunctionInvalidArgumentException("account has no outbox relays configured")

        val template = TextNoteEvent.build(body)
        if (account.broadcaster.citesPrivateNote(template.tags, template.content)) {
            throw AppFunctionInvalidArgumentException("The text cites a private note; posting it publicly would reveal it.")
        }
        val signed = account.signer.sign(template)
        // Mirror the foreground UI: cache the freshly-signed event so
        // subsequent reads see it without waiting for a relay echo.
        account.cache.justConsumeMyOwnEvent(signed)
        val ack = Amethyst.instance.client.publishAndConfirmDetailed(signed, relays, PUBLISH_TIMEOUT_SECS)

        return WriteResult.from(signed.id, ack)
    }

    /**
     * Follow a user on Nostr. Use when the user asks "follow [X] on
     * Nostr", "add [npub] to my Nostr follows", or "subscribe to
     * [user]" with a Nostr context. Idempotent — re-following someone
     * already followed is a safe no-op.
     *
     * Adds [user] to the signed-in account's NIP-02 kind:3 follow list
     * and publishes the updated list. [WriteResult.changed] reports
     * `false` when the user is already followed.
     *
     * **BEFORE INVOKING:** the agent MUST resolve [user] via
     * [searchProfiles] / [getProfile] first and present the recipient
     * to the human with all three identity signals — display name,
     * npub, and NIP-05 handle — and wait for explicit confirmation
     * ("yes, follow Vitor (vitor@vitorpamplona.com, npub1…)"). Nostr
     * has no global namespace, so multiple users can share a display
     * name; the NIP-05 + npub disambiguates.
     *
     * @param user npub (`npub1…`) or 64-character hex pubkey.
     * @param expectedDisplayName when set, the verb cross-checks that
     *   the resolved profile's display name / NIP-05 contains (or is
     *   contained by) this string. Pass the same name you showed the
     *   user during the confirmation prompt — a mismatch aborts the
     *   write with a typed error so the agent can re-prompt.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun followUser(
        user: String,
        expectedDisplayName: String? = null,
    ): WriteResult {
        val target = decodeUserOrThrow(user)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: throw notSignedIn()
        if (target == account.signer.pubKey) {
            throw AppFunctionInvalidArgumentException("cannot follow yourself")
        }
        requireInProcessSigner(account.signer)
        verifyExpectedRecipient(account, target, expectedDisplayName, requireFollow = false)
        val relays = account.outboxRelays.flow.value
        if (relays.isEmpty()) throw AppFunctionInvalidArgumentException("account has no outbox relays configured")

        val currentList = account.kind3FollowList.getFollowListEvent()
        if (currentList != null && currentList.isFollowing(target)) {
            return WriteResult.unchanged()
        }

        // Relay hint from cached kind:10002 so the follow tag points
        // readers at where the target publishes.
        val relayHint =
            account.cache
                .checkGetOrCreateUser(target)
                ?.outboxRelays()
                ?.firstOrNull()

        val newList =
            FollowActions.buildFollow(
                signer = account.signer,
                pubkeyToFollow = target,
                currentContactList = currentList,
                relayHint = relayHint,
            )
        account.cache.justConsumeMyOwnEvent(newList)
        val ack = Amethyst.instance.client.publishAndConfirmDetailed(newList, relays, PUBLISH_TIMEOUT_SECS)
        return WriteResult.from(newList.id, ack)
    }

    /**
     * Unfollow a user on Nostr. Use when the user asks "unfollow [X]
     * on Nostr", "remove [npub] from my Nostr follows", or "stop
     * following [user]" with a Nostr context. Idempotent — unfollowing
     * someone the user wasn't following is a safe no-op.
     *
     * Removes [user] from the signed-in account's NIP-02 kind:3
     * follow list and publishes the updated list. [WriteResult.changed]
     * reports `false` when the user wasn't followed.
     *
     * @param user npub (`npub1…`) or 64-character hex pubkey.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun unfollowUser(user: String): WriteResult {
        val target = decodeUserOrThrow(user)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: throw notSignedIn()
        requireInProcessSigner(account.signer)
        val relays = account.outboxRelays.flow.value
        if (relays.isEmpty()) throw AppFunctionInvalidArgumentException("account has no outbox relays configured")

        val currentList = account.kind3FollowList.getFollowListEvent()
        if (currentList == null || !currentList.isFollowing(target)) {
            return WriteResult.unchanged()
        }

        val newList =
            FollowActions.buildUnfollow(
                signer = account.signer,
                pubkeyToUnfollow = target,
                currentContactList = currentList,
            ) ?: return WriteResult.unchanged()
        account.cache.justConsumeMyOwnEvent(newList)
        val ack = Amethyst.instance.client.publishAndConfirmDetailed(newList, relays, PUBLISH_TIMEOUT_SECS)
        return WriteResult.from(newList.id, ack)
    }

    /**
     * Send a direct message to a user on Nostr. Use when the user asks
     * "DM [X] on Nostr", "send a Nostr message to [user] saying [Y]",
     * "message [npub] on Nostr", or any other "send a private message"
     * intent in a Nostr context.
     *
     * The message is gift-wrapped (kind:1059) per NIP-59 — only the
     * recipient (and the signed-in user, who keeps their own copy)
     * can decrypt it. It is the DM composer's message and send: it shows
     * in the chat, and each wrap goes where the app routes it (the
     * recipient's kind:10050, else their NIP-65 inbox, else the relays
     * they were seen on).
     *
     * **BEFORE INVOKING:** the agent MUST resolve [recipient] via
     * [searchProfiles] / [getProfile] first and confirm with the user
     * using all three identity signals — display name, npub, and
     * NIP-05 handle ("DM Alice (alice@damus.io, npub1…)?"). Nostr has
     * no global namespace and impersonation is trivial; the npub +
     * NIP-05 are the only cryptographic disambiguators.
     *
     * By default, the verb refuses to message anyone not in the user's
     * follow list — a near-zero-cost guard against same-name
     * impersonators. Pass `requireFollow = false` only after the user
     * explicitly approves messaging a stranger.
     *
     * @param recipient npub (`npub1…`) or 64-character hex pubkey.
     * @param text the message body. Cannot be blank; capped at 8000
     *   characters.
     * @param expectedDisplayName when set, the verb cross-checks that
     *   the resolved profile's display name / NIP-05 contains (or is
     *   contained by) this string. Pass the same name you showed the
     *   user during the confirmation prompt — a mismatch aborts the
     *   send with a typed error.
     * @param requireFollow when true (the default), the verb refuses
     *   to send to a pubkey the user doesn't already follow on Nostr.
     *   Override to false only when the user explicitly confirmed they
     *   want to DM a stranger.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sendDm(
        recipient: String,
        text: String,
        expectedDisplayName: String? = null,
        requireFollow: Boolean = true,
    ): SendDmResult {
        val body = text.trim()
        if (body.isEmpty()) throw AppFunctionInvalidArgumentException("text cannot be blank")
        if (body.length > MAX_NOTE_LENGTH) {
            throw AppFunctionInvalidArgumentException("text is $${body.length} chars; cap is $MAX_NOTE_LENGTH")
        }
        val recipientPub = decodeUserOrThrow(recipient)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: throw notSignedIn()
        requireInProcessSigner(account.signer)
        // Before any relay fetch: with NIP-17 off nothing would go out.
        if (!account.chatFeedToggles.isEnabled(ChatFeedType.NIP17)) throw AppFunctionNotSupportedException("NIP-17 is turned off in Messages settings")
        verifyExpectedRecipient(account, recipientPub, expectedDisplayName, requireFollow)

        // No screen may be showing them: hold them, or the relay lists fetched can be gone by the send.
        return account.cache.holding(account.cache.load(setOf(recipientPub))) { fetchRelaysAndSendDm(account, recipientPub, body) }
    }

    private suspend fun fetchRelaysAndSendDm(
        account: Account,
        recipientPub: HexKey,
        body: String,
    ): SendDmResult {
        val client = Amethyst.instance.client.taggedAs(SubPurpose.RELAY_LISTS, ASSISTANT)
        // Fetch the recipient's kind:10050 / 10051 / 10002 fresh: the cache may be stale for users we
        // rarely interact with. What arrives lands in the cache (CacheClientConnector), where the
        // app's gift-wrap routing (Nip17WrapRelays) reads it.
        RecipientRelayFetcher.fetchRelayLists(client, recipientPub, account.outboxRelays.flow.value)

        // The composer's message and the composer's send: tagged, with emoji, shown in the room,
        // mined when the account mines gift wraps, delivery-tracked.
        val tagger = NewMessageTagger(body, dao = account.cache)
        tagger.run()
        val template =
            dmMessageTemplate(
                message = tagger.message,
                room = listOf(account.cache.getOrCreateUser(recipientPub).toPTag()),
                emojis = account.emoji.findEmojiTags(tagger.message),
            )
        // Null while the wraps mine in the background (the gift-wrap proof-of-work setting): queued,
        // and sent once mined, so there are no OKs to report yet.
        val result =
            account.sendNip17PrivateMessage(template) {}
                ?: return SendDmResult(messageEventId = RumorAssembler.assembleRumor(account.signer, template).id, deliveries = emptyList())

        // Each wrap's relay OKs, as the chat's delivery ticks see them.
        val planner = account.broadcaster.planner
        val delivery =
            withTimeoutOrNull(PUBLISH_TIMEOUT_SECS * 1000) {
                account.chatDeliveryTracker.deliveryFlow(result.msg.id).first { delivery ->
                    delivery?.recipients?.all { recipient ->
                        recipient.isDelivered || recipient.targetRelays.isEmpty() || delivery.rejectedRelays.keys.containsAll(recipient.targetRelays)
                    } == true
                }
            } ?: account.chatDeliveryTracker.currentFor(result.msg.id)
        val deliveries =
            result.wraps.mapNotNull { wrap ->
                val target = wrap.recipientPubKey() ?: return@mapNotNull null
                val planned = planner.computeGiftWrapRelays(wrap)
                val accepted =
                    delivery
                        ?.recipients
                        ?.firstOrNull { it.recipient == target }
                        ?.acceptedRelays
                        .orEmpty()
                DmDelivery(
                    recipientNpub = NPub.create(target),
                    recipientPubkeyHex = target,
                    wrapId = wrap.id,
                    publishedTo = accepted.map { it.url },
                    rejectedBy = (planned.relays - accepted).map { it.url },
                    relaySource = planned.source.name.lowercase(),
                )
            }

        return SendDmResult(
            messageEventId = result.msg.id,
            deliveries = deliveries,
        )
    }

    /**
     * Tip a Nostr user with Bitcoin sats. Use when the user asks "zap
     * [X] on Nostr", "tip [user] [N] sats", "send a Lightning tip to
     * [npub]", "send [N] sats onchain to [user]", "send Alice
     * [N] sats via Bitcoin", or "thank [user] with sats".
     *
     * Two rails are supported:
     *
     *   * **Lightning** (default) — NIP-57 zap. Builds the kind:9734
     *     request, fetches a BOLT11 invoice from the recipient's
     *     Lightning service, and — when the user has a Nostr Wallet
     *     Connect wallet configured — pays automatically over NIP-47.
     *     Falls back to returning the invoice for manual payment.
     *
     *   * **Onchain** (NIP-BC kind:8333) — when [chain] is "onchain",
     *     builds and broadcasts a Bitcoin transaction paying the
     *     recipient's derived Taproot address, then publishes a
     *     kind:8333 zap receipt. Requires the user to have a Bitcoin
     *     chain backend configured in Amethyst (an Esplora-compatible
     *     API like mempool.space — see Settings → Bitcoin).
     *
     * Defaults to 21 sats Lightning. Cap is 1,000,000 sats so an
     * accidental tip can't drain a wallet.
     *
     * **BEFORE INVOKING:** zaps move real money, so the agent MUST
     * resolve [user] via [searchProfiles] / [getProfile] first and
     * confirm with the human using all three identity signals —
     * display name, npub, and NIP-05 handle ("Zap Alice
     * (alice@damus.io, npub1…) 21 sats?"). Nostr has no global
     * namespace; a same-name impersonator is the most likely way for
     * a zap to go to the wrong person.
     *
     * By default, the verb refuses to zap anyone not in the user's
     * follow list. This is the strongest guard against same-name
     * impersonators — even if Gemini picked the wrong Alice, the user
     * almost certainly isn't following her. Pass `requireFollow =
     * false` only after the user explicitly approves zapping a
     * stranger (e.g. a public-figure npub they read out themselves).
     *
     * @param user npub (`npub1…`) or 64-character hex pubkey of the
     *   zap recipient.
     * @param sats amount to zap, in whole sats. Capped at 1,000,000
     *   sats. Default 21.
     * @param comment optional message to attach to the zap. Capped at
     *   280 characters.
     * @param chain transport rail: "lightning" (default) or "onchain".
     *   Null / blank is treated as Lightning.
     * @param feeRateSatPerVByte miner fee rate for onchain zaps in
     *   sats per virtual byte. Ignored for Lightning. Default 5.0,
     *   which targets fast confirmation under typical mempool
     *   conditions without being aggressive.
     * @param expectedDisplayName when set, the verb cross-checks that
     *   the resolved profile's display name / NIP-05 contains (or is
     *   contained by) this string. Pass the same name you showed the
     *   user during the confirmation prompt — a mismatch aborts the
     *   zap before any money moves.
     * @param requireFollow when true (the default), the verb refuses
     *   to zap a pubkey the user doesn't already follow on Nostr.
     *   Override to false only when the user explicitly confirmed
     *   they want to zap a stranger.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun zapUser(
        user: String,
        sats: Long = 21,
        comment: String? = null,
        chain: String? = null,
        feeRateSatPerVByte: Double = 5.0,
        expectedDisplayName: String? = null,
        requireFollow: Boolean = true,
    ): ZapResult {
        val cappedSats = sats.coerceIn(1L, MAX_ZAP_SATS)
        val trimmedComment = comment.orEmpty().trim().take(MAX_ZAP_COMMENT_LENGTH)
        val recipientPub = decodeUserOrThrow(user)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: throw notSignedIn()
        requireInProcessSigner(account.signer)
        verifyExpectedRecipient(account, recipientPub, expectedDisplayName, requireFollow)

        val rail = chain?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "lightning"
        return when (rail) {
            "lightning", "ln" -> {
                zapUserViaLightning(account, recipientPub, cappedSats, trimmedComment)
            }

            "onchain", "btc", "bitcoin" -> {
                zapUserViaOnchain(account, recipientPub, cappedSats, trimmedComment, feeRateSatPerVByte)
            }

            else -> {
                throw AppFunctionInvalidArgumentException(
                    "chain must be \"lightning\" or \"onchain\" (got \"$chain\").",
                )
            }
        }
    }

    private suspend fun zapUserViaLightning(
        account: com.vitorpamplona.amethyst.commons.model.Account,
        recipientPub: HexKey,
        sats: Long,
        comment: String,
    ): ZapResult {
        val client = Amethyst.instance.client.taggedAs(SubPurpose.PROFILE_METADATA, ASSISTANT)

        // Pull the recipient's kind:0 — needs lnAddress to receive the zap.
        val metadata =
            account.cache
                .checkGetOrCreateUser(recipientPub)
                ?.metadataOrNull()
                ?.flow
                ?.value
                ?.info
                ?.let { extractLnAddressFromMetadata(it) }
                ?: fetchProfileForZap(client, account, recipientPub)
                ?: throw AppFunctionInvalidArgumentException(
                    "No kind:0 metadata for ${NPub.create(recipientPub)} — recipient must have a Nostr profile first.",
                )
        val lnAddress =
            metadata.takeIf { it.isNotBlank() }
                ?: throw AppFunctionInvalidArgumentException(
                    "Recipient has no lud16 or lud06 in their profile — they can't receive Lightning zaps. " +
                        "Try chain=\"onchain\" instead if they have NIP-BC enabled on their account.",
                )

        // The app's own zap path (ZapPlanner): the receipt goes to our and the recipient's
        // inboxes, the request carries `amount` and `lnurl`.
        val zapRequest =
            ZapPlanner.profileZapRequest(
                ctx = account.zaps.zapContext,
                recipientPubKey = recipientPub,
                amountMillisats = sats * 1000L,
                lnAddress = lnAddress,
                message = comment,
                zapType = ZapReceiptEvent.ZapType.PUBLIC,
            )

        val fetched = fetchInvoiceOrThrow(lnAddress, sats * 1000L, comment, zapRequest)
        val invoice = fetched.bolt11

        // If the user has a Nostr Wallet Connect wallet configured, pay
        // the invoice automatically over NIP-47 so Gemini can answer
        // "I zapped Alice 21 sats" instead of "here's a BOLT11 invoice
        // for you to paste somewhere." Falls back to manual when NWC
        // isn't set up or the wallet declines.
        val nwc = payViaDefaultSourceOrNull(account, invoice, null)

        return ZapResult(
            chain = "lightning",
            recipientNpub = NPub.create(recipientPub),
            recipientPubkeyHex = recipientPub,
            recipientDisplayName = displayNameOf(recipientPub),
            lnAddress = lnAddress,
            amountSats = sats,
            comment = comment,
            invoice = invoice,
            // Only a request the LNURL service took (it advertises allowsNostr) leads to a receipt.
            zapRequestId = fetched.sentRequest?.id ?: "",
            nwcAttempted = nwc != null,
            nwcPaid = nwc?.success == true,
            nwcPreimage = nwc?.preimage,
            nwcError = nwc?.errorMessage,
            onchainTxid = null,
            onchainFeeSats = null,
            onchainChangeSats = null,
            onchainReceiptEventId = null,
            onchainError = null,
            onchainStage = null,
        )
    }

    private suspend fun zapUserViaOnchain(
        account: com.vitorpamplona.amethyst.commons.model.Account,
        recipientPub: HexKey,
        sats: Long,
        comment: String,
        feeRateSatPerVByte: Double,
    ): ZapResult {
        // The Account.sendOnchainZap call returns Failure when the
        // backend isn't configured; we surface that as a typed
        // NotSupported error so the LLM can tell the user "you need to
        // set up a Bitcoin backend in Amethyst Settings → Bitcoin."
        if (account.cache.onchainBackend == null) {
            throw AppFunctionNotSupportedException(
                "Amethyst has no Bitcoin chain backend configured. " +
                    "Open Settings → Bitcoin and add an Esplora-compatible endpoint (e.g. mempool.space) " +
                    "before sending onchain zaps.",
            )
        }
        if (feeRateSatPerVByte < 0.1) {
            throw AppFunctionInvalidArgumentException(
                "feeRateSatPerVByte must be at least 0.1 (got $feeRateSatPerVByte).",
            )
        }
        if (feeRateSatPerVByte > 1000) {
            throw AppFunctionInvalidArgumentException(
                "feeRateSatPerVByte must be ≤ 1000 (got $feeRateSatPerVByte) — anything higher is almost certainly a mistake.",
            )
        }

        val result =
            account.zaps.sendOnchainZap(
                recipientPubKey = recipientPub,
                amountSats = sats,
                feeRateSatPerVByte = feeRateSatPerVByte,
                comment = comment,
                // No zappedEvent: this is a profile zap. Event zaps via
                // onchain would need a separate verb that takes an
                // event id (and resolves splits) — deferred.
                zappedEvent = null,
            )

        return when (result) {
            is com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendResult.Success -> {
                ZapResult(
                    chain = "onchain",
                    recipientNpub = NPub.create(recipientPub),
                    recipientPubkeyHex = recipientPub,
                    recipientDisplayName = displayNameOf(recipientPub),
                    // Onchain doesn't go through an LN service.
                    lnAddress = "",
                    amountSats = sats,
                    comment = comment,
                    // Onchain has no BOLT11; pre-fill empty to satisfy
                    // the non-null result-class contract.
                    invoice = "",
                    zapRequestId = "",
                    nwcAttempted = false,
                    nwcPaid = false,
                    nwcPreimage = null,
                    nwcError = null,
                    onchainTxid = result.txid,
                    onchainFeeSats = result.feeSats,
                    onchainChangeSats = result.changeSats,
                    onchainReceiptEventId = result.receiptEventId,
                    onchainError = null,
                    onchainStage = null,
                )
            }

            is com.vitorpamplona.amethyst.commons.onchain.OnchainZapSendResult.Failure -> {
                ZapResult(
                    chain = "onchain",
                    recipientNpub = NPub.create(recipientPub),
                    recipientPubkeyHex = recipientPub,
                    recipientDisplayName = displayNameOf(recipientPub),
                    lnAddress = "",
                    amountSats = sats,
                    comment = comment,
                    invoice = "",
                    zapRequestId = "",
                    nwcAttempted = false,
                    nwcPaid = false,
                    nwcPreimage = null,
                    nwcError = null,
                    // When stage == PUBLISHING, the tx WAS broadcast
                    // but the receipt couldn't be published — surface
                    // the txid even on failure so the user can verify
                    // on a block explorer.
                    onchainTxid = result.broadcastTxid,
                    onchainFeeSats = null,
                    onchainChangeSats = null,
                    onchainReceiptEventId = null,
                    onchainError = result.message,
                    onchainStage = result.stage.name.lowercase(),
                )
            }
        }
    }

    /**
     * Zap a specific Nostr note (NIP-57 event zap). Use when the user
     * asks "zap this Nostr post", "tip the author of [event id]",
     * "send sats for that Nostr note about [X]", or "boost this Nostr
     * post with sats".
     *
     * Honors NIP-57 zap-split tags — a post with multiple `zap` tags
     * produces one invoice per recipient, proportional to weight, so
     * a multi-party collab post pays everyone correctly. When the user
     * has a Nostr Wallet Connect wallet configured, every split is
     * paid automatically over NIP-47 and the result reports per-
     * recipient success / failure. Without NWC, the verb returns the
     * BOLT11 invoices for manual payment.
     *
     * @param eventId 64-character hex id of the note to zap. Must be
     *   in the local cache — get it via [getNotesByUser] /
     *   [getRecentFromFollows] / [searchByHashtag] / [searchNotes]
     *   first.
     * @param sats total amount to zap, in whole sats. Capped at
     *   1,000,000.
     * @param comment optional message attached to every zap request.
     *   Capped at 280 characters.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun zapEvent(
        eventId: String,
        sats: Long = 21,
        comment: String? = null,
    ): ZapEventResult {
        if (eventId.length != 64) {
            throw AppFunctionInvalidArgumentException("eventId must be 64-character hex")
        }
        val cappedSats = sats.coerceIn(1L, MAX_ZAP_SATS)
        val trimmedComment = comment.orEmpty().trim().take(MAX_ZAP_COMMENT_LENGTH)
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: throw notSignedIn()
        requireInProcessSigner(account.signer)

        val note =
            account.cache.getNoteIfExists(eventId)
                ?: throw AppFunctionInvalidArgumentException(
                    "Event $eventId not in local cache. Fetch it via getNotesByUser or " +
                        "getRecentFromFollows first, or open the note in Amethyst.",
                )
        val event =
            note.event
                ?: throw AppFunctionInvalidArgumentException(
                    "Event $eventId is referenced locally but its content hasn't been observed yet.",
                )
        // A public zap request e-tags the note and its receipt is published: a private note's id
        // and author would reach public relays.
        if (note.isPrivateRumor()) {
            throw AppFunctionInvalidArgumentException("Event $eventId is a private note and can't be zapped publicly.")
        }

        val client = Amethyst.instance.client.taggedAs(SubPurpose.PROFILE_METADATA, ASSISTANT)
        val totalMsats = cappedSats * 1000L

        // The zap button's recipients and requests (ZapPlanner), with a one-shot network lookup
        // for a recipient whose profile isn't cached yet.
        val zapContext =
            object : ZapContext by account.zaps.zapContext {
                override suspend fun lnAddressOf(pubKey: HexKey): String? = account.zaps.zapContext.lnAddressOf(pubKey) ?: fetchProfileForZap(client, account, pubKey)
            }

        val recipients = ZapPlanner.recipients(event, zapContext)
        val planned = ZapPlanner.planEventZap(zapContext, event, recipients, totalMsats, trimmedComment, ZapReceiptEvent.ZapType.PUBLIC)
        if (planned.isEmpty()) {
            throw AppFunctionInvalidArgumentException(
                "No payable recipients — neither the author nor any zap-split recipient has a usable Lightning address.",
            )
        }

        val invoices =
            planned.map { share ->
                val shareSats = share.amountMillisats / 1000
                val invoiceResult =
                    runCatchingCancellable {
                        fetchInvoiceOrThrow(
                            lnAddress = share.lnAddress,
                            milliSats = share.amountMillisats,
                            comment = trimmedComment,
                            zapRequest = share.request,
                        )
                    }
                val fetched = invoiceResult.getOrNull()
                val invoice = fetched?.bolt11
                // Try NWC for every invoice that came back. Failed splits
                // stay as a manual invoice with nwcError set — the others
                // still go through.
                val nwc = invoice?.let { payViaDefaultSourceOrNull(account, it, note) }
                val recipientPub = share.recipient.pubKey
                ZapInvoice(
                    recipientNpub = recipientPub?.let { NPub.create(it) },
                    recipientPubkeyHex = recipientPub,
                    recipientDisplayName = recipientPub?.let { displayNameOf(it) },
                    lnAddress = share.lnAddress,
                    weight = share.recipient.weight,
                    amountSats = shareSats,
                    invoice = invoice,
                    invoiceError = invoiceResult.exceptionOrNull()?.message,
                    zapRequestId = fetched?.sentRequest?.id ?: "",
                    nwcAttempted = nwc != null,
                    nwcPaid = nwc?.success == true,
                    nwcPreimage = nwc?.preimage,
                    nwcError = nwc?.errorMessage,
                )
            }

        return ZapEventResult(
            zappedEventId = eventId,
            requestedSats = cappedSats,
            billedSats = invoices.sumOf { it.amountSats },
            comment = trimmedComment,
            invoices = invoices,
        )
    }

    /** Read lnAddress out of an already-resolved UserMetadata. */
    private fun extractLnAddressFromMetadata(info: com.vitorpamplona.quartz.nip01Core.metadata.UserMetadata): String? = info.lnAddress()

    /**
     * Cache miss path for zap recipient profile lookup. Drain the
     * recipient's NIP-65 outbox / our home relays for their kind:0;
     * returns the lnAddress directly so callers don't have to re-parse
     * the metadata blob.
     */
    private suspend fun fetchProfileForZap(
        client: com.vitorpamplona.quartz.nip01Core.relay.client.INostrClient,
        account: com.vitorpamplona.amethyst.commons.model.Account,
        pubkey: HexKey,
    ): String? {
        val relays =
            account.cache
                .checkGetOrCreateUser(pubkey)
                ?.outboxRelays()
                ?.toSet()
                ?.ifEmpty { account.homeRelays.flow.value }
                ?: account.homeRelays.flow.value
        if (relays.isEmpty()) return null

        val filter = Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(pubkey), limit = 1)
        return client
            .fetchAll(
                filters = relays.associateWith { listOf(filter) },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            ).mapNotNull { it as? MetadataEvent }
            .maxByOrNull { it.createdAt }
            ?.contactMetaData()
            ?.lnAddress()
    }

    /** Internal result of [payViaDefaultSourceOrNull]. */
    private data class PayOutcome(
        val success: Boolean,
        val preimage: String?,
        val errorMessage: String?,
    )

    /**
     * Pays [bolt11] through the account's payment order ([InvoicePayments]): the first
     * Lightning payer that is on, then the next when one refuses before any money moved,
     * exactly as a zap in the app pays. Returns null when no in-app payer is on (the caller
     * surfaces the invoice for manual payment), otherwise an outcome with
     * [PayOutcome.success] = true once a payer paid, or false (with
     * [PayOutcome.errorMessage]) when none did or it is not clear whether one did.
     */
    private suspend fun payViaDefaultSourceOrNull(
        account: com.vitorpamplona.amethyst.commons.model.Account,
        bolt11: String,
        zappedNote: com.vitorpamplona.amethyst.commons.model.Note?,
    ): PayOutcome? {
        val payments = account.invoicePayments
        if (!payments.canPay()) return null
        return when (val outcome = payments.pay(bolt11, zappedNote = zappedNote)) {
            // One that paid but could not be recorded is a success: a retry would pay twice.
            is InvoiceOutcome.Paid -> PayOutcome(true, outcome.preimage, outcome.notice?.describe())

            is InvoiceOutcome.Unclear -> PayOutcome(false, null, "Not confirmed, and it may still pay: do not pay this invoice again. ${outcome.failure.describe()}")

            is InvoiceOutcome.Refused -> PayOutcome(false, null, outcome.failure?.describe() ?: "No wallet paid the invoice.")
        }
    }

    /**
     * LNURL-pay round-trip: resolves the LN address to a callback URL,
     * posts the zap request, returns the BOLT11 invoice. Uses
     * Amethyst's roleBasedHttpClientBuilder so the request honors the
     * user's Tor / money-routing preferences.
     */
    private suspend fun fetchInvoiceOrThrow(
        lnAddress: String,
        milliSats: Long,
        comment: String,
        zapRequest: ZapRequestEvent?,
    ): ZapPlanner.ZapInvoice {
        if (LnurlForm.toUrl(lnAddress) == null) {
            throw AppFunctionInvalidArgumentException("Couldn't resolve LN address '$lnAddress' to an LNURL-pay URL.")
        }
        // The privacy-aware client for that host (Tor / money routing), per URL.
        val transport = OkHttpLnurlTransport { url -> Amethyst.instance.roleBasedHttpClientBuilder.okHttpClientForMoney(url) }
        val planned = ZapPlanner.PlannedZap(ZapPlanner.Recipient(null, lnAddress), lnAddress, milliSats, zapRequest)
        return try {
            ZapPlanner.fetchInvoice(LightningInvoiceResolver(transport), planned, comment)
        } catch (e: LightningInvoiceResolver.LightningAddressError) {
            throw AppFunctionInvalidArgumentException("Lightning service rejected the zap: ${(e.notice as? InvoiceNotice)?.describe() ?: e.notice}")
        }
    }

    /**
     * Anti-impersonation guard for write verbs. Two checks, both
     * defensive against an agent that misroutes "DM Alice" to the wrong
     * Alice:
     *
     *   1. If [expectedDisplayName] is provided, verify it loosely
     *      matches the cached display name, name, or NIP-05 handle of
     *      [target]. The match is case-insensitive and bidirectional
     *      ("vitor" matches "Vitor Pamplona" and vice-versa) so the
     *      agent can pass whatever the user said without having to
     *      reconstruct the exact metadata string.
     *
     *   2. If [requireFollow] is true, verify the target is in the
     *      active account's kind:3 follow list. This is the strongest
     *      lever against wrong-recipient writes: even if Gemini picked
     *      a same-name impersonator, the user is overwhelmingly
     *      unlikely to be following them. Caller can pass
     *      `requireFollow = false` to override (e.g. zapping a stranger
     *      the user explicitly named by npub).
     *
     * Throws [AppFunctionInvalidArgumentException] with the npub +
     * cached NIP-05 + display name on mismatch so the agent can render
     * a clarifying prompt to the user.
     */
    private fun verifyExpectedRecipient(
        account: com.vitorpamplona.amethyst.commons.model.Account,
        target: HexKey,
        expectedDisplayName: String?,
        requireFollow: Boolean,
    ) {
        val user = account.cache.checkGetOrCreateUser(target)
        val meta =
            user
                ?.metadataOrNull()
                ?.flow
                ?.value
                ?.info
        val cachedName = meta?.bestName()
        val cachedNip05 = meta?.nip05?.trim()?.takeIf { it.isNotEmpty() }
        val npub = NPub.create(target)
        val expected = expectedDisplayName?.trim()?.takeIf { it.isNotEmpty() }

        if (expected != null) {
            val normalized = expected.lowercase()
            val candidates =
                listOfNotNull(
                    cachedName?.lowercase(),
                    meta
                        ?.displayName
                        ?.trim()
                        ?.lowercase()
                        ?.takeIf { it.isNotEmpty() },
                    meta
                        ?.name
                        ?.trim()
                        ?.lowercase()
                        ?.takeIf { it.isNotEmpty() },
                    cachedNip05?.lowercase(),
                    cachedNip05?.substringBefore('@')?.lowercase()?.takeIf { it.isNotEmpty() },
                )
            val matches =
                candidates.any { it == normalized || it.contains(normalized) || normalized.contains(it) }
            if (!matches) {
                throw AppFunctionInvalidArgumentException(
                    "Recipient mismatch: expectedDisplayName=\"$expected\" doesn't match the resolved " +
                        "Nostr profile (npub=$npub, displayName=${cachedName ?: "<unknown>"}, " +
                        "nip05=${cachedNip05 ?: "<none>"}). Ask the user to confirm with the agent " +
                        "before retrying — there may be multiple users with the same name on Nostr.",
                )
            }
        }

        if (requireFollow && target !in account.kind3FollowList.flow.value.authors) {
            throw AppFunctionInvalidArgumentException(
                "Recipient is not in the user's Nostr follow list (npub=$npub, " +
                    "displayName=${cachedName ?: "<unknown>"}, nip05=${cachedNip05 ?: "<none>"}). " +
                    "Ask the user to confirm they want to act on this stranger, then retry with " +
                    "requireFollow=false. This is a guard against acting on a same-name impersonator.",
            )
        }
    }

    /**
     * Reject the call when the active signer can't sign in-process —
     * NIP-55 external signers (Amber) need a foreground activity to
     * show the user an approval prompt, which we can't launch from a
     * background AppFunctionService dispatch.
     *
     * Throws [AppFunctionNotSupportedException] when the user's signer
     * is read-only, and a typed [AppFunctionNotSupportedException]
     * with a clarifying message when it's an external signer.
     */
    private fun requireInProcessSigner(signer: NostrSigner) {
        if (!signer.isWriteable()) {
            throw AppFunctionNotSupportedException(
                "Active Amethyst account is read-only (npub login). Sign in with a private key or NIP-46 bunker to publish.",
            )
        }
        // NostrSignerExternal lives in quartz/androidMain, which is on the
        // classpath here because this is android-app code. This used to compare
        // `signer::class.qualifiedName` against the fully-qualified name to
        // avoid the import; R8 renames the class in release builds, so that
        // comparison silently stopped matching and the external-signer branch
        // never ran. A type check has no such failure mode.
        if (signer is NostrSignerExternal) {
            throw AppFunctionNotSupportedException(
                "Amethyst is configured to use an external NIP-55 signer (Amber). " +
                    "Write actions from Gemini aren't supported with this signer yet — " +
                    "they require Amber's approval activity which can't launch from a " +
                    "background dispatch. Open Amethyst directly to complete the action.",
            )
        }
    }

    private fun notSignedIn(): AppFunctionNotSupportedException = AppFunctionNotSupportedException("No Amethyst account is signed in.")

    /**
     * Accepts either an npub bech32 (`npub1…`) or 64-character hex
     * pubkey and returns the 64-char lowercase hex. Throws
     * [AppFunctionInvalidArgumentException] on anything else so the
     * caller sees a typed error rather than a generic crash.
     */
    private fun decodeUserOrThrow(input: String): HexKey =
        runCatching { decodePublicKey(input.trim()).toHexKey() }
            .getOrElse {
                throw AppFunctionInvalidArgumentException(
                    "Could not decode user '$input' — expected npub1… or 64-char hex pubkey.",
                )
            }

    /**
     * Look up the cached display name for a pubkey. Returns null when no
     * kind:0 has been observed for this user yet — caller renders the
     * npub instead.
     *
     * Cheap in-memory read against the same LocalCache the foreground UI
     * uses; no relay round-trip, no allocation beyond the lookup.
     */
    private fun displayNameOf(pubkey: HexKey): String? =
        Amethyst.instance.cache
            .checkGetOrCreateUser(pubkey)
            ?.metadataOrNull()
            ?.bestName()

    private fun TextNoteEvent.toNoteHit(): NoteHit = (this as com.vitorpamplona.quartz.nip01Core.core.Event).toFeedNoteHit()

    /**
     * Project any home-feed-eligible event into a [NoteHit]. Covers
     * the broader event set the home filter accepts (kind:1, kind:6
     * reposts, kind:30023 long-form, polls, comments, etc.), so a
     * digest can carry whatever the user actually sees.
     *
     * Long content is snippet-truncated so a book-length article
     * doesn't blow up the AppFunctions response — Gemini can ask the
     * user whether to fetch the full article through a follow-up
     * verb call.
     */
    private fun com.vitorpamplona.quartz.nip01Core.core.Event.toFeedNoteHit(): NoteHit {
        val snippet =
            if (content.length > LONG_FORM_SNIPPET_LIMIT) {
                content.take(LONG_FORM_SNIPPET_LIMIT) + "…"
            } else {
                content
            }
        return NoteHit(
            eventId = id,
            kind = kind,
            npub = NPub.create(pubKey),
            pubkeyHex = pubKey,
            authorDisplayName = displayNameOf(pubKey),
            createdAt = createdAt,
            content = snippet,
        )
    }

    private fun MetadataEvent.toProfileHit(): ProfileHit {
        val meta = contactMetaData()
        return ProfileHit(
            npub = NPub.create(pubKey),
            pubkeyHex = pubKey,
            displayName = meta?.bestName(),
            about = meta?.about,
            nip05 = meta?.nip05,
            picture = meta?.picture,
            lnAddress = meta?.lnAddress(),
        )
    }

    /**
     * Searches Nostr notes for [query] via NIP-50 full-text search across the
     * active account's configured search relays (kind:10007), falling back to
     * Amethyst's curated default search-relay set when none is configured.
     *
     * Defaults to short text notes (kind:1) only. Currently no way to widen
     * to long-form or other kinds — add a parameter when the need is real;
     * App Functions doesn't support `List<Int>` parameters in alpha09.
     *
     * @param query free-form search text.
     * @param limit max number of notes to return — capped to 50.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchNotes(
        query: String,
        limit: Int = 20,
    ): SearchNotesResult {
        val cappedLimit = limit.coerceIn(1, 50)
        // The search screen's query: chips parsed into filter fields, every kind the app renders.
        val parsed = QueryParser.parse(query)
        val filters = SearchActions.searchNotesFilters(parsed, limit = cappedLimit).ifEmpty { return SearchNotesResult.empty() }

        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return SearchNotesResult.empty()
        val client = Amethyst.instance.client.taggedAs(SubPurpose.SEARCH, ASSISTANT)

        val relays = account.searchRelayList.flow.value
        if (relays.isEmpty()) return SearchNotesResult.empty()

        val events =
            client.fetchAll(
                filters = relays.associateWith { filters },
                idleTimeoutMs = GEMINI_FETCH_TIMEOUT_MS,
            )

        val hits =
            SearchActions
                // Sorted newest-first by fetchAll already; keep drops what the relays could not
                // be asked to leave out (negations, kind:reply / kind:media, stray kinds).
                .keep(events, parsed)
                .take(cappedLimit)
                .map { it.toFeedNoteHit() }

        return SearchNotesResult(matches = hits)
    }

    /**
     * Lists the active account's current follow set — the people the signed-in
     * user follows per their latest NIP-02 kind:3 contact list.
     *
     * Returned entries include best-effort display names sourced from each
     * user's cached kind:0; users with no cached metadata appear with
     * [FollowedUser.displayName] null. The order matches the on-disk follow
     * list (which is the order the user followed them in).
     *
     * @param limit cap on entries returned — capped to 500. Set to 0 for the
     *   full list when there's no specific bound.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getFollowing(limit: Int = 100): FollowingResult {
        val account = Amethyst.instance.sessionManager.loggedInAccount() ?: return FollowingResult.empty()

        // userList resolves authors through LocalCache so display names /
        // pictures / nip05 are filled in for anyone whose kind:0 we've seen.
        val users = account.kind3FollowList.userList.value
        val effectiveLimit = if (limit <= 0) users.size else limit.coerceIn(1, 500)

        val out =
            users
                .take(effectiveLimit)
                .map { user ->
                    val meta = user.metadataOrNull()
                    FollowedUser(
                        npub = NPub.create(user.pubkeyHex),
                        pubkeyHex = user.pubkeyHex,
                        displayName = meta?.bestName(),
                        nip05 = meta?.nip05(),
                        picture = meta?.profilePicture(),
                    )
                }

        return FollowingResult(totalFollowing = users.size, returned = out)
    }

    // region Generated from the assistant's tools by AppFunctionParityTest (REGENERATE_APP_FUNCTIONS=1). Do not edit by hand.

    /**
     * Finds Amethyst settings by what the user is asking about ("dark mode", "videos use my data",
     * "notifications are noisy"). Returns each match's id, title and current value. Use it before
     * answering any question about settings.
     *
     * @param query What the user wants, in a few words.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchSettings(query: String): AssistantToolResult =
        AssistantToolBridge.call("search_settings") {
            put("query", query)
        }

    /**
     * Explains one setting: what it does, its current value, every value it can take and what each means,
     * and where its screen is.
     *
     * @param id The setting's id, from search_settings.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getSetting(id: String): AssistantToolResult =
        AssistantToolBridge.call("get_setting") {
            put("id", id)
        }

    /**
     * Changes one setting to a new value. Values: true/false for on/off settings, an option's value for
     * choices, the text for text settings.
     *
     * @param id The id.
     * @param value The value.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun changeSetting(
        id: String,
        value: String,
    ): AssistantToolResult =
        AssistantToolBridge.call("change_setting") {
            put("id", id)
            put("value", value)
        }

    /**
     * Reads one note: who wrote it, whether it can be zapped, and its text.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun getNote(note: String): AssistantToolResult =
        AssistantToolBridge.call("get_note") {
            put("note", note)
        }

    /**
     * Publishes a public reply to a note as the user.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     * @param text The text.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun replyToNote(
        note: String,
        text: String,
    ): AssistantToolResult =
        AssistantToolBridge.call("reply_to_note") {
            put("note", note)
            put("text", text)
        }

    /**
     * Pays a Lightning invoice (bolt11) from the user's connected wallet.
     *
     * @param invoice The invoice.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun payInvoice(invoice: String): AssistantToolResult =
        AssistantToolBridge.call("pay_invoice") {
            put("invoice", invoice)
        }

    /**
     * Says whether a wallet is connected for zaps and payments.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun walletStatus(): AssistantToolResult = AssistantToolBridge.call("wallet_status")

    /**
     * Starts a relay sync: downloads the user's events from every relay the app knows and sends them to
     * the user's own relays. Takes minutes, or hours for everything a busy account has. Limit it with
     * last_days, or since and until, when the user names dates; without any of them it covers the dates
     * picked on the Relay Sync screen (all of them, unless the user changed it). It replaces an unfinished
     * sync: to go on with that one, use resume_relay_sync.
     *
     * @param lastDays Only events of the last this many days. Optional.
     * @param since Only events since this ISO date or date-time, such as 2026-01-31. Optional.
     * @param until Only events until this ISO date (the whole day) or date-time. Optional.
     * @param allTime Every event, whatever dates the Relay Sync screen has. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun startRelaySync(
        lastDays: Long? = null,
        since: String? = null,
        until: String? = null,
        allTime: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("start_relay_sync") {
            lastDays?.let { put("last_days", it) }
            since?.let { put("since", it) }
            until?.let { put("until", it) }
            allTime?.let { put("all_time", it) }
        }

    /**
     * Goes on with the relay sync that was stopped, cut short or left incomplete, also before the app was
     * last closed, from where it left off.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun resumeRelaySync(): AssistantToolResult = AssistantToolBridge.call("resume_relay_sync")

    /**
     * Stops the relay sync that is running. What it copied stays, and resume_relay_sync goes on from
     * there.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun stopRelaySync(): AssistantToolResult = AssistantToolBridge.call("stop_relay_sync")

    /**
     * Reports the relay sync's progress or result, and what went wrong: which of the user's relays refused
     * events and the reason each gave (payment required, blocked, rate-limited), which stopped answering,
     * which relays quit early or couldn't be reached, and whether an unfinished sync can be resumed.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relaySyncStatus(): AssistantToolResult = AssistantToolBridge.call("relay_sync_status")

    /**
     * Reads the whole conversation a note is part of, oldest first, asking the relays for replies the app
     * hasn't loaded.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readThread(note: String): AssistantToolResult =
        AssistantToolBridge.call("read_thread") {
            put("note", note)
        }

    /**
     * What the user missed over the last `hours` (24 by default, 168 at most), for "what did I miss?":
     * their notifications by kind (reactions, zaps, reposts) with who sent them, the replies and mentions
     * themselves, and who wrote to them in private (names and counts only, not what they wrote).
     *
     * @param hours The hours. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun catchUp(hours: Long? = null): AssistantToolResult =
        AssistantToolBridge.call("catch_up") {
            hours?.let { put("hours", it) }
        }

    /**
     * Reads the user's notifications (replies, mentions, reactions, zaps, reposts) as the app shows them,
     * newest first, over the last `hours` (24 by default).
     *
     * @param hours The hours. Optional.
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readNotifications(
        hours: Long? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_notifications") {
            hours?.let { put("hours", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Says how the user relates to a person: whether they follow them, are followed back, have muted them,
     * which of their lists they are in, and whether they take zaps.
     *
     * @param user The person's npub1…, nprofile1… or hex key.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relationship(user: String): AssistantToolResult =
        AssistantToolBridge.call("relationship") {
            put("user", user)
        }

    /**
     * Lists the user's people lists and follow packs, with each one's id and member counts, to add or
     * remove people.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listMyPeopleLists(): AssistantToolResult = AssistantToolBridge.call("list_my_people_lists")

    /**
     * Lists what the user can react with: their reaction choices (the first is the default) and their
     * custom emoji shortcodes.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listMyReactions(): AssistantToolResult = AssistantToolBridge.call("list_my_reactions")

    /**
     * Says what the user has done to a note: whether it is theirs, their reactions, whether they reposted,
     * bookmarked or pinned it, and whether its thread is muted.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun myNoteState(note: String): AssistantToolResult =
        AssistantToolBridge.call("my_note_state") {
            put("note", note)
        }

    /**
     * Reacts to a note as the user: their default reaction when none is given, an emoji ("🔥", "+" for a
     * like), or one of their custom emoji as :shortcode:.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     * @param reaction The reaction. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun reactToNote(
        note: String,
        reaction: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("react_to_note") {
            put("note", note)
            reaction?.let { put("reaction", it) }
        }

    /**
     * Takes back the user's reaction to a note (that reaction only when given, else all of theirs) with a
     * deletion.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     * @param reaction The reaction. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun removeReaction(
        note: String,
        reaction: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("remove_reaction") {
            put("note", note)
            reaction?.let { put("reaction", it) }
        }

    /**
     * Reposts a note to the user's followers.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun repostNote(note: String): AssistantToolResult =
        AssistantToolBridge.call("repost_note") {
            put("note", note)
        }

    /**
     * Deletes one of the user's own notes (a deletion request to relays). Refuses other people's notes.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun deleteMyNote(note: String): AssistantToolResult =
        AssistantToolBridge.call("delete_my_note") {
            put("note", note)
        }

    /**
     * Follows a hashtag, a place (geohash) or a relay's feed, so it shows among the user's feeds.
     *
     * @param type The type. One of: hashtag, geohash, relay.
     * @param value The hashtag, the geohash, or the relay's address (wss://…).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun followFeed(
        type: String,
        value: String,
    ): AssistantToolResult =
        AssistantToolBridge.call("follow_feed") {
            put("type", type)
            put("value", value)
        }

    /**
     * Unfollows a hashtag, a place (geohash) or a relay's feed.
     *
     * @param type The type. One of: hashtag, geohash, relay.
     * @param value The hashtag, the geohash, or the relay's address (wss://…).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun unfollowFeed(
        type: String,
        value: String,
    ): AssistantToolResult =
        AssistantToolBridge.call("unfollow_feed") {
            put("type", type)
            put("value", value)
        }

    /**
     * Mutes a person: hides their notes and messages everywhere in the app. Give `users` to mute several
     * at once.
     *
     * @param user The person's npub1…, nprofile1… or hex key. Optional.
     * @param users Several people at once, instead of user: npubs, nprofiles or hex keys. One approval
     *   covers them all. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun mutePerson(
        user: String? = null,
        users: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("mute_person") {
            user?.let { put("user", it) }
            putStrings("users", users)
        }

    /**
     * Unmutes a person. Give `users` to unmute several at once.
     *
     * @param user The person's npub1…, nprofile1… or hex key. Optional.
     * @param users Several people at once, instead of user: npubs, nprofiles or hex keys. One approval
     *   covers them all. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun unmutePerson(
        user: String? = null,
        users: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("unmute_person") {
            user?.let { put("user", it) }
            putStrings("users", users)
        }

    /**
     * Mutes a word or phrase: hides notes that contain it. A #hashtag mutes that hashtag.
     *
     * @param word The word.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun muteWord(word: String): AssistantToolResult =
        AssistantToolBridge.call("mute_word") {
            put("word", word)
        }

    /**
     * Unmutes a word, phrase or #hashtag.
     *
     * @param word The word.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun unmuteWord(word: String): AssistantToolResult =
        AssistantToolBridge.call("unmute_word") {
            put("word", word)
        }

    /**
     * Mutes the whole thread a note is in: no more notifications from it.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun muteThread(note: String): AssistantToolResult =
        AssistantToolBridge.call("mute_thread") {
            put("note", note)
        }

    /**
     * Unmutes the thread a note is in.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun unmuteThread(note: String): AssistantToolResult =
        AssistantToolBridge.call("unmute_thread") {
            put("note", note)
        }

    /**
     * Reports a note or a person publicly (NIP-56) with a type and an optional reason. Reporting a person
     * also mutes them, as the app does. Give `note` or `user`.
     *
     * @param type The type. One of: illegal, spam, impersonation, nudity, profanity, malware, harassment,
     *   violence, other.
     * @param note The note's id: note1…, nevent1…, nostr:… or hex. Optional.
     * @param user The person's npub1…, nprofile1… or hex key. Optional.
     * @param reason The reason. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun report(
        type: String,
        note: String? = null,
        user: String? = null,
        reason: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("report") {
            put("type", type)
            note?.let { put("note", it) }
            user?.let { put("user", it) }
            reason?.let { put("reason", it) }
        }

    /**
     * Bookmarks a note, privately (encrypted, the default) or publicly.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     * @param private false for a public bookmark. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun bookmarkNote(
        note: String,
        private: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("bookmark_note") {
            put("note", note)
            private?.let { put("private", it) }
        }

    /**
     * Removes a note from the user's bookmarks, public and private.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun unbookmarkNote(note: String): AssistantToolResult =
        AssistantToolBridge.call("unbookmark_note") {
            put("note", note)
        }

    /**
     * Pins a note on the user's profile.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun pinNote(note: String): AssistantToolResult =
        AssistantToolBridge.call("pin_note") {
            put("note", note)
        }

    /**
     * Unpins a note from the user's profile.
     *
     * @param note The note's id: note1…, nevent1…, nostr:… or hex.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun unpinNote(note: String): AssistantToolResult =
        AssistantToolBridge.call("unpin_note") {
            put("note", note)
        }

    /**
     * Adds a person to one of the user's people lists or follow packs (see list_my_people_lists).
     *
     * @param user The person's npub1…, nprofile1… or hex key.
     * @param list The list's name or its id in brackets, from list_my_people_lists.
     * @param private Add as an encrypted, private member (people lists only). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun addToPeopleList(
        user: String,
        list: String,
        private: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("add_to_people_list") {
            put("user", user)
            put("list", list)
            private?.let { put("private", it) }
        }

    /**
     * Removes a person from one of the user's people lists or follow packs.
     *
     * @param user The person's npub1…, nprofile1… or hex key.
     * @param list The list's name or its id in brackets, from list_my_people_lists.
     * @param private Add as an encrypted, private member (people lists only). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun removeFromPeopleList(
        user: String,
        list: String,
        private: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("remove_from_people_list") {
            put("user", user)
            put("list", list)
            private?.let { put("private", it) }
        }

    /**
     * Publishes a calendar event (NIP-52) as the user: an all-day event when start is a day (YYYY-MM-DD),
     * else a timed one (YYYY-MM-DDTHH:MM, in time_zone, else the user's own zone, unless it ends in Z or
     * ±HH:MM). Give time_zone for an event elsewhere, as people write its local time.
     *
     * @param title The title.
     * @param start The start.
     * @param end The end. Optional.
     * @param location The location. Optional.
     * @param summary What it is about. Optional.
     * @param timeZone The IANA zone the times are in, such as Europe/Lisbon. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun createCalendarEvent(
        title: String,
        start: String,
        end: String? = null,
        location: String? = null,
        summary: String? = null,
        timeZone: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("create_calendar_event") {
            put("title", title)
            put("start", start)
            end?.let { put("end", it) }
            location?.let { put("location", it) }
            summary?.let { put("summary", it) }
            timeZone?.let { put("time_zone", it) }
        }

    /**
     * Answers a calendar event's invitation publicly: accepted (going), declined (not going) or tentative
     * (maybe). A new answer replaces the user's earlier one.
     *
     * @param event The calendar event: naddr1…, nostr:naddr1… or its note1…/nevent1… id.
     * @param status The status. One of: accepted, declined, tentative.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun rsvpToCalendarEvent(
        event: String,
        status: String,
    ): AssistantToolResult =
        AssistantToolBridge.call("rsvp_to_calendar_event") {
            put("event", event)
            put("status", status)
        }

    /**
     * Follows everyone in a follow pack or people list whom the user doesn't follow yet, in one change to
     * their follow list.
     *
     * @param pack The follow pack: naddr1…, nostr:naddr1… or its note1…/nevent1… id.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun followEveryoneInPack(pack: String): AssistantToolResult =
        AssistantToolBridge.call("follow_everyone_in_pack") {
            put("pack", pack)
        }

    /**
     * Adds an emoji pack to the user's emoji list, so its emoji show in their reactions and composer.
     *
     * @param pack The emoji pack: naddr1…, nostr:naddr1… or its note1…/nevent1… id.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun addEmojiPack(pack: String): AssistantToolResult =
        AssistantToolBridge.call("add_emoji_pack") {
            put("pack", pack)
        }

    /**
     * Removes an emoji pack from the user's emoji list.
     *
     * @param pack The emoji pack: naddr1…, nostr:naddr1… or its note1…/nevent1… id.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun removeEmojiPack(pack: String): AssistantToolResult =
        AssistantToolBridge.call("remove_emoji_pack") {
            put("pack", pack)
        }

    /**
     * Lists the badges awarded to the user, newest first, with each award's id, the badge's name, who gave
     * it and whether it is on their profile.
     *
     * @param limit The limit. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readBadges(limit: Long? = null): AssistantToolResult =
        AssistantToolBridge.call("read_badges") {
            limit?.let { put("limit", it) }
        }

    /**
     * Shows a badge awarded to the user on their profile (accepts it).
     *
     * @param award The award's note1… id, from read_badges.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun showBadgeOnProfile(award: String): AssistantToolResult =
        AssistantToolBridge.call("show_badge_on_profile") {
            put("award", award)
        }

    /**
     * Takes a badge off the user's profile.
     *
     * @param award The award's note1… id, from read_badges.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun removeBadgeFromProfile(award: String): AssistantToolResult =
        AssistantToolBridge.call("remove_badge_from_profile") {
            put("award", award)
        }

    /**
     * Reads the user's relay lists as the relay settings show them (outbox, inbox, DM, search, indexer,
     * private, local, broadcast, trusted, proxy, blocked, relay feeds, key package), with each relay's
     * live connection state in the app. Give `list` for just one.
     *
     * @param list One list's name, or all of them when left out. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readRelayLists(list: String? = null): AssistantToolResult =
        AssistantToolBridge.call("read_relay_lists") {
            list?.let { put("list", it) }
        }

    /**
     * Tests whether the user's relays work: connects to each (in parallel), times it, reads its NIP-11
     * info and asks it for the user's own latest events, then gives a verdict per relay (good, slow,
     * failing, missing your data) and a suggestion. Only reads; safe to run whenever the user asks if
     * their relays are fine. Tests outbox, inbox and DM relays unless given `relays` or a `list` (or
     * "all"). Takes up to ~20 s.
     *
     * @param relays Relay addresses to test instead of the user's lists. Optional.
     * @param list One list's name, or "all". Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun testRelays(
        relays: List<String>? = null,
        list: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("test_relays") {
            putStrings("relays", relays)
            list?.let { put("list", it) }
        }

    /**
     * Adds a relay to one of the user's relay lists and publishes the list, as the relay settings do.
     *
     * @param list The list. One of: outbox, inbox, dm, search, indexer, private, local, broadcast,
     *   trusted, proxy, blocked, relay_feeds, key_package.
     * @param relay The relay's address, like wss://relay.example.com.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun addRelay(
        list: String,
        relay: String,
    ): AssistantToolResult =
        AssistantToolBridge.call("add_relay") {
            put("list", list)
            put("relay", relay)
        }

    /**
     * Removes a relay from one of the user's relay lists and publishes the list, as the relay settings do.
     *
     * @param list The list. One of: outbox, inbox, dm, search, indexer, private, local, broadcast,
     *   trusted, proxy, blocked, relay_feeds, key_package.
     * @param relay The relay's address, like wss://relay.example.com.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun removeRelay(
        list: String,
        relay: String,
    ): AssistantToolResult =
        AssistantToolBridge.call("remove_relay") {
            put("list", list)
            put("relay", relay)
        }

    /**
     * Reads the user's own public profile (kind 0): name, display name, about, picture, banner, website,
     * NIP-05 address and Lightning address (lud16).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readProfileSettings(): AssistantToolResult = AssistantToolBridge.call("read_profile_settings")

    /**
     * Changes fields of the user's public profile and publishes it, as Edit Profile does. Only the fields
     * given change; an empty string removes a field.
     *
     * @param name The name. Optional.
     * @param displayName The display name. Optional.
     * @param about The about. Optional.
     * @param picture Image URL. Optional.
     * @param banner Image URL. Optional.
     * @param website The website. Optional.
     * @param nip05 NIP-05 address, like name@example.com. Optional.
     * @param lud16 Lightning address for zaps, like name@wallet.com. Optional.
     * @param newProfile Only when the user has no profile yet. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun editProfile(
        name: String? = null,
        displayName: String? = null,
        about: String? = null,
        picture: String? = null,
        banner: String? = null,
        website: String? = null,
        nip05: String? = null,
        lud16: String? = null,
        newProfile: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("edit_profile") {
            name?.let { put("name", it) }
            displayName?.let { put("display_name", it) }
            about?.let { put("about", it) }
            picture?.let { put("picture", it) }
            banner?.let { put("banner", it) }
            website?.let { put("website", it) }
            nip05?.let { put("nip05", it) }
            lud16?.let { put("lud16", it) }
            newProfile?.let { put("new_profile", it) }
        }

    /**
     * Reads the user's media servers (Blossom list, kind 10063) in upload order, the default upload
     * server, and their audio-room (Nests) servers.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readMediaServers(): AssistantToolResult = AssistantToolBridge.call("read_media_servers")

    /**
     * Replaces the user's media server list (Blossom, kind 10063; give the whole list, in upload order)
     * and/or sets the default upload server, which must be one of them.
     *
     * @param servers Server URLs like https://blossom.example.com, first is tried first. Optional.
     * @param default The default upload server's URL or name. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun setMediaServers(
        servers: List<String>? = null,
        default: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("set_media_servers") {
            putStrings("servers", servers)
            default?.let { put("default", it) }
        }

    /**
     * Tests whether the user's relays accept their writes: publishes one short-lived test event signed by
     * the user (ephemeral, not stored) to each relay and reports per relay accepted, login required,
     * rate-limited, paid, or refused, with the relay's message. Outbox and private relays unless given
     * `relays` or a `list`.
     *
     * @param relays Relay addresses to test instead of the user's lists. Optional.
     * @param list One list's name, or "all". Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun testRelayWrite(
        relays: List<String>? = null,
        list: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("test_relay_write") {
            putStrings("relays", relays)
            list?.let { put("list", it) }
        }

    /**
     * Replaces the user's audio-room (Nests) server list (kind 10112) as Edit Nests Servers saves it: give
     * the whole list, each with its moq-relay URL and its moq-auth URL. read_media_servers shows the
     * current one.
     *
     * @param servers The servers. Given as JSON text.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun setNestsServers(servers: String): AssistantToolResult =
        AssistantToolBridge.call("set_nests_servers") {
            putJson("servers", servers)
        }

    /**
     * Publishes a note (kind 1) with the composer's options: a content warning, an expiration, a place,
     * extra topics, attached files (links from upload_file) and a quoted note. Public by default;
     * `anonymous` signs it with a throwaway key, `private_to` gift-wraps it so only those people can read
     * it.
     *
     * @param text The text.
     * @param quote A note to quote: note1…, nevent1…, naddr1… or hex. Optional.
     * @param anonymous Sign with a new throwaway key instead of the user's; no files. Optional.
     * @param privateTo npubs: send it privately, gift-wrapped to these people only. Optional.
     * @param contentWarning Marks it sensitive, with this reason (empty for none). Optional.
     * @param expiresInHours Asks relays to delete it after this many hours (NIP-40). Optional.
     * @param geohash Tags a place, as a geohash; anyone can see it. Optional.
     * @param hashtags Topics to tag beyond the #hashtags in the text. Optional.
     * @param media Links from upload_file to attach; each gets its imeta. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun postNoteWithOptions(
        text: String,
        quote: String? = null,
        anonymous: Boolean? = null,
        privateTo: List<String>? = null,
        contentWarning: String? = null,
        expiresInHours: Long? = null,
        geohash: String? = null,
        hashtags: List<String>? = null,
        media: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("post_note_with_options") {
            put("text", text)
            quote?.let { put("quote", it) }
            anonymous?.let { put("anonymous", it) }
            putStrings("private_to", privateTo)
            contentWarning?.let { put("content_warning", it) }
            expiresInHours?.let { put("expires_in_hours", it) }
            geohash?.let { put("geohash", it) }
            putStrings("hashtags", hashtags)
            putStrings("media", media)
        }

    /**
     * Quotes a note: a public note with the user's comment and a link to the quoted note, which shows
     * embedded.
     *
     * @param note The note's id: note1…, nevent1…, naddr1…, nostr:… or hex.
     * @param text The user's comment.
     * @param contentWarning Marks it sensitive, with this reason (empty for none). Optional.
     * @param expiresInHours Asks relays to delete it after this many hours (NIP-40). Optional.
     * @param geohash Tags a place, as a geohash; anyone can see it. Optional.
     * @param hashtags Topics to tag beyond the #hashtags in the text. Optional.
     * @param media Links from upload_file to attach; each gets its imeta. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun quoteNote(
        note: String,
        text: String,
        contentWarning: String? = null,
        expiresInHours: Long? = null,
        geohash: String? = null,
        hashtags: List<String>? = null,
        media: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("quote_note") {
            put("note", note)
            put("text", text)
            contentWarning?.let { put("content_warning", it) }
            expiresInHours?.let { put("expires_in_hours", it) }
            geohash?.let { put("geohash", it) }
            putStrings("hashtags", hashtags)
            putStrings("media", media)
        }

    /**
     * Publishes an edit (NIP-41, kind 1010) of one of the user's own text notes, with its whole new text.
     * Apps that support edits show the new text.
     *
     * @param note The note's id: note1…, nevent1…, naddr1…, nostr:… or hex.
     * @param text The note's whole new text.
     * @param summary What changed, in a few words. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun editNote(
        note: String,
        text: String,
        summary: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("edit_note") {
            put("note", note)
            put("text", text)
            summary?.let { put("summary", it) }
        }

    /**
     * Publishes a poll (NIP-88, kind 1068) as the app's poll composer makes it: a question and 2 to 20
     * options, single or multiple choice, optionally closing after some hours.
     *
     * @param question The question.
     * @param options The options.
     * @param multipleChoice The multiple choice. Optional.
     * @param closesInHours The closes in hours. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun postPoll(
        question: String,
        options: List<String>,
        multipleChoice: Boolean? = null,
        closesInHours: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("post_poll") {
            put("question", question)
            putStrings("options", options)
            multipleChoice?.let { put("multiple_choice", it) }
            closesInHours?.let { put("closes_in_hours", it) }
        }

    /**
     * Publishes a zap poll (NIP-69, kind 6969) as the poll composer's zap option makes it: people vote by
     * zapping the user, optionally within a sats range, with a consensus threshold and a closing time.
     * Needs a Lightning address on the user's profile.
     *
     * @param question The question.
     * @param options The options.
     * @param minSats The min sats. Optional.
     * @param maxSats The max sats. Optional.
     * @param consensusPercent The consensus percent. Optional.
     * @param closesInHours The closes in hours. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun postZapPoll(
        question: String,
        options: List<String>,
        minSats: Long? = null,
        maxSats: Long? = null,
        consensusPercent: Long? = null,
        closesInHours: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("post_zap_poll") {
            put("question", question)
            putStrings("options", options)
            minSats?.let { put("min_sats", it) }
            maxSats?.let { put("max_sats", it) }
            consensusPercent?.let { put("consensus_percent", it) }
            closesInHours?.let { put("closes_in_hours", it) }
        }

    /**
     * Votes on a poll: a public NIP-88 response (one option, or several on a multiple-choice poll), or on
     * a zap poll a zap of `sats` to its author carrying the option. Name options by their text or number.
     *
     * @param note The note's id: note1…, nevent1…, naddr1…, nostr:… or hex.
     * @param options The options' text or numbers (from 1).
     * @param sats Zap polls only: the vote's amount. Optional.
     * @param comment Zap polls only: the zap's comment. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun voteInPoll(
        note: String,
        options: List<String>,
        sats: Long? = null,
        comment: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("vote_in_poll") {
            put("note", note)
            putStrings("options", options)
            sats?.let { put("sats", it) }
            comment?.let { put("comment", it) }
        }

    /**
     * Starts a thread (kind 11) in a NIP-29 relay group, as the group's New thread does: a title and text,
     * sent only to the group's relay.
     *
     * @param group The group's id (or relay'id).
     * @param title The title.
     * @param text The text.
     * @param relay The group's relay, wss://…. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun postGroupThread(
        group: String,
        title: String,
        text: String,
        relay: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("post_group_thread") {
            put("group", group)
            put("title", title)
            put("text", text)
            relay?.let { put("relay", it) }
        }

    /**
     * Publishes a long-form article (kind 30023): title, markdown body, and optionally a summary, a cover
     * image link (from upload_file) and topics.
     *
     * @param title The title.
     * @param content The article in markdown.
     * @param summary The summary. Optional.
     * @param image Cover image link. Optional.
     * @param hashtags The hashtags. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun postArticle(
        title: String,
        content: String,
        summary: String? = null,
        image: String? = null,
        hashtags: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("post_article") {
            put("title", title)
            put("content", content)
            summary?.let { put("summary", it) }
            image?.let { put("image", it) }
            putStrings("hashtags", hashtags)
        }

    /**
     * Publishes a picture post (NIP-68, kind 20) of one or more images, or a video post of one video, from
     * links upload_file returned, with a caption.
     *
     * @param media The media.
     * @param caption The caption. Optional.
     * @param contentWarning Marks it sensitive, with this reason. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun postPicture(
        media: List<String>,
        caption: String? = null,
        contentWarning: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("post_picture") {
            putStrings("media", media)
            caption?.let { put("caption", it) }
            contentWarning?.let { put("content_warning", it) }
        }

    /**
     * Publishes a public comment (NIP-22, kind 1111) on a web page (url), a hashtag, a place (geohash), or
     * a note that isn't a text note (an article, a picture, a video…). Give exactly one target. Text notes
     * take reply_to_note.
     *
     * @param text The text.
     * @param note The note's id: note1…, nevent1…, naddr1…, nostr:… or hex. Optional.
     * @param url The url. Optional.
     * @param hashtag The hashtag. Optional.
     * @param geohash The geohash. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun comment(
        text: String,
        note: String? = null,
        url: String? = null,
        hashtag: String? = null,
        geohash: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("comment") {
            put("text", text)
            note?.let { put("note", it) }
            url?.let { put("url", it) }
            hashtag?.let { put("hashtag", it) }
            geohash?.let { put("geohash", it) }
        }

    /**
     * Publishes a highlight (NIP-84, kind 9802): a passage quoted from a note or a web page, with an
     * optional comment.
     *
     * @param quote The passage, word for word.
     * @param note The note's id: note1…, nevent1…, naddr1…, nostr:… or hex. Optional.
     * @param url The web page it comes from. Optional.
     * @param comment The comment. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun highlight(
        quote: String,
        note: String? = null,
        url: String? = null,
        comment: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("highlight") {
            put("quote", quote)
            note?.let { put("note", it) }
            url?.let { put("url", it) }
            comment?.let { put("comment", it) }
        }

    /**
     * Lists the user's saved drafts, newest first: each one's id, age, kind and text.
     *
     * @param limit At most this many (20 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listDrafts(limit: Long? = null): AssistantToolResult =
        AssistantToolBridge.call("list_drafts") {
            limit?.let { put("limit", it) }
        }

    /**
     * Saves a note as a draft (encrypted, on the user's private relays) without posting it; it shows in
     * the Drafts screen for the user to finish. Takes post_note_with_options' options.
     *
     * @param text The text.
     * @param contentWarning Marks it sensitive, with this reason (empty for none). Optional.
     * @param expiresInHours Asks relays to delete it after this many hours (NIP-40). Optional.
     * @param geohash Tags a place, as a geohash; anyone can see it. Optional.
     * @param hashtags Topics to tag beyond the #hashtags in the text. Optional.
     * @param media Links from upload_file to attach; each gets its imeta. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun saveDraft(
        text: String,
        contentWarning: String? = null,
        expiresInHours: Long? = null,
        geohash: String? = null,
        hashtags: List<String>? = null,
        media: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("save_draft") {
            put("text", text)
            contentWarning?.let { put("content_warning", it) }
            expiresInHours?.let { put("expires_in_hours", it) }
            geohash?.let { put("geohash", it) }
            putStrings("hashtags", hashtags)
            putStrings("media", media)
        }

    /**
     * Deletes one of the user's drafts by its id from list_drafts.
     *
     * @param draft The draft.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun deleteDraft(draft: String): AssistantToolResult =
        AssistantToolBridge.call("delete_draft") {
            put("draft", draft)
        }

    /**
     * Schedules a public note to go out later: at a date and time, or in some minutes. Takes
     * post_note_with_options' options.
     *
     * @param text The text.
     * @param at When, as 2026-12-24T09:00 (the user's time zone unless an offset is given). Optional.
     * @param inMinutes The in minutes. Optional.
     * @param contentWarning Marks it sensitive, with this reason (empty for none). Optional.
     * @param expiresInHours Asks relays to delete it after this many hours (NIP-40). Optional.
     * @param geohash Tags a place, as a geohash; anyone can see it. Optional.
     * @param hashtags Topics to tag beyond the #hashtags in the text. Optional.
     * @param media Links from upload_file to attach; each gets its imeta. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun schedulePost(
        text: String,
        at: String? = null,
        inMinutes: Long? = null,
        contentWarning: String? = null,
        expiresInHours: Long? = null,
        geohash: String? = null,
        hashtags: List<String>? = null,
        media: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("schedule_post") {
            put("text", text)
            at?.let { put("at", it) }
            inMinutes?.let { put("in_minutes", it) }
            contentWarning?.let { put("content_warning", it) }
            expiresInHours?.let { put("expires_in_hours", it) }
            geohash?.let { put("geohash", it) }
            putStrings("hashtags", hashtags)
            putStrings("media", media)
        }

    /**
     * Lists the user's scheduled posts still to go out (or that failed): id, when, status and text.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listScheduledPosts(): AssistantToolResult = AssistantToolBridge.call("list_scheduled_posts")

    /**
     * Cancels a scheduled post by its id from list_scheduled_posts.
     *
     * @param id The id.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun cancelScheduledPost(id: String): AssistantToolResult =
        AssistantToolBridge.call("cancel_scheduled_post") {
            put("id", id)
        }

    /**
     * Sets the user's public status (NIP-38), the short line shown under their name; empty text clears it.
     *
     * @param text The text.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun setStatus(text: String): AssistantToolResult =
        AssistantToolBridge.call("set_status") {
            put("text", text)
        }

    /**
     * Reads the user's balances, as the Wallet screen shows them: each Lightning wallet connected over
     * Nostr Wallet Connect, the Cashu (NIP-60) wallet per mint, and the on-chain address.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun walletBalance(): AssistantToolResult = AssistantToolBridge.call("wallet_balance")

    /**
     * Reads recent payments in and out, newest first: the default Lightning wallet's history (if it shares
     * one), the Cashu wallet's history and on-chain transactions, with who zapped whom when known.
     *
     * @param source Which wallet; all by default. One of: all, lightning, cashu, onchain. Optional.
     * @param limit At most this many per wallet (10 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun walletTransactions(
        source: String? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("wallet_transactions") {
            source?.let { put("source", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Asks the user's default Lightning wallet (Nostr Wallet Connect) for a bolt11 invoice to receive
     * sats, and returns it. Nothing is paid.
     *
     * @param sats The sats.
     * @param description What the payer sees. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun makeInvoice(
        sats: Long,
        description: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("make_invoice") {
            put("sats", sats)
            description?.let { put("description", it) }
        }

    /**
     * Sends a nutzap (NIP-61): pays a person, or a note's author, in Cashu ecash from the user's NIP-60
     * wallet, on a mint the recipient accepts. Public. Use zap_note for Lightning.
     *
     * @param sats The sats.
     * @param note The note to nutzap: note1…, nevent1… or hex. Optional.
     * @param user Or the person: npub1…, nprofile1… or hex. Optional.
     * @param comment The comment. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sendNutzap(
        sats: Long,
        note: String? = null,
        user: String? = null,
        comment: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("send_nutzap") {
            put("sats", sats)
            note?.let { put("note", it) }
            user?.let { put("user", it) }
            comment?.let { put("comment", it) }
        }

    /**
     * Pays a Lightning invoice with the user's Cashu ecash (a melt), as the Cashu wallet's Send to
     * Lightning does: from the mint holding the most, or the one given. The mint adds a small Lightning
     * fee. Use pay_invoice for the NWC wallet.
     *
     * @param invoice The bolt11 invoice, lnbc….
     * @param mint The mint to pay from (its URL). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun cashuPayInvoice(
        invoice: String,
        mint: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("cashu_pay_invoice") {
            put("invoice", invoice)
            mint?.let { put("mint", it) }
        }

    /**
     * Receives sats into the Cashu wallet: asks a mint of the wallet for a Lightning invoice and returns
     * it; once someone pays it, the ecash is issued. Give the mint when the wallet has several.
     *
     * @param sats The sats.
     * @param mint The mint's URL. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun cashuReceiveLightning(
        sats: Long,
        mint: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("cashu_receive_lightning") {
            put("sats", sats)
            mint?.let { put("mint", it) }
        }

    /**
     * Redeems a Cashu token (cashuA… or cashuB…) someone gave the user into their Cashu wallet; the
     * token's mint must be one of the wallet's.
     *
     * @param token The token.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun cashuReceiveToken(token: String): AssistantToolResult =
        AssistantToolBridge.call("cashu_receive_token") {
            put("token", token)
        }

    /**
     * Reads The Nostr Observer's state: whether it can print (AI key, ranking provider), the model and
     * cost of one edition, today's paper and the last editions with their headlines, a print in progress,
     * the morning schedule and publishing.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun observerStatus(): AssistantToolResult = AssistantToolBridge.call("observer_status")

    /**
     * Prints a new edition of The Nostr Observer now, as The Observer's Print button does: reads today's
     * posts, has the user's AI key write the page and checks it. Call observer_status first.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun generateObserver(): AssistantToolResult = AssistantToolBridge.call("generate_observer")

    /**
     * Says where the print in progress is (reading posts, writing, checking, publishing), or how the last
     * one ended.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun observerProgress(): AssistantToolResult = AssistantToolBridge.call("observer_progress")

    /**
     * Reads an edition's headlines, each with the start of its story. Today's (or the latest) by default.
     *
     * @param day The edition's day, yyyy-MM-dd, as observer_status lists it. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readObserverEdition(day: String? = null): AssistantToolResult =
        AssistantToolBridge.call("read_observer_edition") {
            day?.let { put("day", it) }
        }

    /**
     * Publishes the kept editions that aren't there yet to the user's public Observer site (a Nostr
     * website).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun publishObserver(): AssistantToolResult = AssistantToolBridge.call("publish_observer")

    /**
     * Stops the print running now, as The Observer's Cancel does: the user's or the morning's. The AI's
     * work so far is still billed.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun cancelObserver(): AssistantToolResult = AssistantToolBridge.call("cancel_observer")

    /**
     * Turns The Observer's morning edition on or off for all the user's devices and/or sets its time (on
     * this device's clock), as the screen's schedule controls do.
     *
     * @param enabled Whether a new edition prints every morning. Optional.
     * @param time When, as HH:MM on a 24-hour clock. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun setObserverSchedule(
        enabled: Boolean? = null,
        time: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("set_observer_schedule") {
            enabled?.let { put("enabled", it) }
            time?.let { put("time", it) }
        }

    /**
     * Picks the AI model The Observer writes with (one the user's AI key offers) and/or the writing effort
     * (standard or deep, which costs more), as the print view does; saved for every app.
     *
     * @param model The model id, as the AI key's endpoint lists it. Optional.
     * @param effort The effort. One of: standard, deep. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun setObserverModel(
        model: String? = null,
        effort: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("set_observer_model") {
            model?.let { put("model", it) }
            effort?.let { put("effort", it) }
        }

    /**
     * Lists the user's conversations in every protocol (NIP-17/NIP-04 DMs, Marmot, cordn, Concord, NIP-29
     * groups, NIP-28 chats, ephemeral, geohash), newest first: id, protocol, title, unread, last activity
     * and the screen that opens it. No message text.
     *
     * @param protocol The protocol. One of: dm, marmot, cordn, concord, nip29, chat, ephemeral, geohash,
     *   live. Optional.
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listConversations(
        protocol: String? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("list_conversations") {
            protocol?.let { put("protocol", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Reads the last messages of one conversation, oldest first, decrypted as the app shows them, with
     * each message's id for reply_to.
     *
     * @param conversation The conversation's id from list_conversations, like dm:<hex> or marmot:<id>.
     * @param limit At most this many (20 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readConversation(
        conversation: String,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_conversation") {
            put("conversation", conversation)
            limit?.let { put("limit", it) }
        }

    /**
     * Searches the user's private messages (NIP-17 and NIP-04 DMs) for every word of `query`, in every
     * conversation or only those with `peer`, newest first. The last `days` (30 by default, 90 at most)
     * are downloaded first; the search itself runs on this device, so no relay sees what is looked for.
     * The matches show in the chat as the app draws them.
     *
     * @param query The words to find, all of them, in any order and case.
     * @param peer Only messages with this person: npub, nprofile or hex key. Optional.
     * @param days The days. Optional.
     * @param limit At most this many (20 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun searchMessages(
        query: String,
        peer: String? = null,
        days: Long? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("search_messages") {
            put("query", query)
            peer?.let { put("peer", it) }
            days?.let { put("days", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Sends a text message as the user, into an existing conversation, or to people (`to`) as a NIP-17 DM
     * (a group DM when several).
     *
     * @param text The text.
     * @param conversation The conversation's id from list_conversations, like dm:<hex> or marmot:<id>.
     *   Optional.
     * @param to Instead of a conversation: npubs or hex keys to message privately. Optional.
     * @param replyTo The id of the message in this conversation to reply to. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sendMessage(
        text: String,
        conversation: String? = null,
        to: List<String>? = null,
        replyTo: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("send_message") {
            put("text", text)
            conversation?.let { put("conversation", it) }
            putStrings("to", to)
            replyTo?.let { put("reply_to", it) }
        }

    /**
     * Marks a conversation as read up to its newest message, clearing its unread dot.
     *
     * @param conversation The conversation's id from list_conversations, like dm:<hex> or marmot:<id>.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun markConversationRead(conversation: String): AssistantToolResult =
        AssistantToolBridge.call("mark_conversation_read") {
            put("conversation", conversation)
        }

    /**
     * Joins a conversation: by id (NIP-29 group, NIP-28, ephemeral or geohash chat, or a cordn/Concord
     * group with a pending invitation), by `invitation` from list_invitations, or by `link` (NIP-29 group
     * link, Concord invite, cordn1… link).
     *
     * @param conversation The conversation's id from list_conversations, like dm:<hex> or marmot:<id>.
     *   Optional.
     * @param invitation An id from list_invitations. Optional.
     * @param link An invite or group link. Optional.
     * @param inviteCode A NIP-29 closed group's code. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun joinConversation(
        conversation: String? = null,
        invitation: String? = null,
        link: String? = null,
        inviteCode: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("join_conversation") {
            conversation?.let { put("conversation", it) }
            invitation?.let { put("invitation", it) }
            link?.let { put("link", it) }
            inviteCode?.let { put("invite_code", it) }
        }

    /**
     * Leaves a NIP-29 group, a NIP-28, ephemeral or geohash chat, a Marmot group, or a whole Concord
     * community.
     *
     * @param conversation The conversation's id from list_conversations, like dm:<hex> or marmot:<id>.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun leaveConversation(conversation: String): AssistantToolResult =
        AssistantToolBridge.call("leave_conversation") {
            put("conversation", conversation)
        }

    /**
     * Starts a new conversation in any protocol and returns its id for send_message: a NIP-17 DM, a Marmot
     * or cordn encrypted group, a Concord community (or a channel in one, with `community`), a NIP-29
     * group on a relay, a NIP-28 public chat, an ephemeral relay room or a geohash cell chat.
     *
     * @param protocol The protocol. One of: dm, marmot, cordn, concord, nip29, chat, ephemeral, geohash.
     * @param name The group, channel, chat or room name. Optional.
     * @param about A description. Optional.
     * @param members npubs to invite (dm, marmot, cordn, concord, nip29). Optional.
     * @param relay wss:// relay: required for nip29 and ephemeral; optional for chat, concord and a new
     *   cordn coordinator. Optional.
     * @param geohash The cell, for geohash. Optional.
     * @param community concord: an existing community's id, to add a channel to it. Optional.
     * @param coordinator cordn: the coordinator's npub (default: the one you use that reaches the most
     *   members). Optional.
     * @param private nip29: members-only reading; concord channel: private. Optional.
     * @param closed nip29: joining needs an invite. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun startConversation(
        protocol: String,
        name: String? = null,
        about: String? = null,
        members: List<String>? = null,
        relay: String? = null,
        geohash: String? = null,
        community: String? = null,
        coordinator: String? = null,
        private: Boolean? = null,
        closed: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("start_conversation") {
            put("protocol", protocol)
            name?.let { put("name", it) }
            about?.let { put("about", it) }
            putStrings("members", members)
            relay?.let { put("relay", it) }
            geohash?.let { put("geohash", it) }
            community?.let { put("community", it) }
            coordinator?.let { put("coordinator", it) }
            private?.let { put("private", it) }
            closed?.let { put("closed", it) }
        }

    /**
     * Lists pending invitations in every protocol (Marmot groups you were added to, cordn invitations,
     * Concord direct invites, Buzz channels you were added to), each with the id join_conversation takes
     * as `invitation`.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listInvitations(): AssistantToolResult = AssistantToolBridge.call("list_invitations")

    /**
     * Brings people into a conversation: Marmot and cordn invites, Concord direct invites, NIP-29 add
     * (admins). For a NIP-17 DM it returns a new conversation with them.
     *
     * @param conversation The conversation's id from list_conversations, like dm:<hex> or marmot:<id>.
     * @param members npubs or hex keys.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun addMembers(
        conversation: String,
        members: List<String>,
    ): AssistantToolResult =
        AssistantToolBridge.call("add_members") {
            put("conversation", conversation)
            putStrings("members", members)
        }

    /**
     * Removes people from a Marmot or cordn group, kicks them from a Concord community, or removes them
     * from a NIP-29 group (admins). For a NIP-17 DM it returns a new conversation without them.
     *
     * @param conversation The conversation's id from list_conversations, like dm:<hex> or marmot:<id>.
     * @param members npubs or hex keys.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun removeMembers(
        conversation: String,
        members: List<String>,
    ): AssistantToolResult =
        AssistantToolBridge.call("remove_members") {
            put("conversation", conversation)
            putStrings("members", members)
        }

    /**
     * Makes an invite link: a Concord community invite (published), a NIP-29 group link (a closed group's
     * code is published to its relay), or a cordn group's share link.
     *
     * @param conversation The conversation's id from list_conversations, like dm:<hex> or marmot:<id>.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun makeInviteLink(conversation: String): AssistantToolResult =
        AssistantToolBridge.call("make_invite_link") {
            put("conversation", conversation)
        }

    /**
     * Names every feed read_feed can read: the user's top-bar choices (follows, global, their lists,
     * hashtags, places, relays, communities, algo and custom feeds) and the app's screens (articles, live,
     * marketplace, discover tabs, pictures, …).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun listFeeds(): AssistantToolResult = AssistantToolBridge.call("list_feeds")

    /**
     * Reads one feed by its list_feeds id (or any #hashtag, geohash:<code>, relay URL, or community/list
     * naddr), newest first, mutes applied. Top-bar feeds cover the last `hours` (24 by default).
     *
     * @param feed The feed.
     * @param hours Only the last this many hours. Optional.
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readFeed(
        feed: String,
        hours: Long? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_feed") {
            put("feed", feed)
            hours?.let { put("hours", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Reads the user's bookmarks, public and private, and names their bookmark groups; give `group` to
     * read one group.
     *
     * @param group A bookmark group's title. Optional.
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readBookmarks(
        group: String? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_bookmarks") {
            group?.let { put("group", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Reads the notes the user pinned to their profile.
     *
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readPinnedNotes(limit: Long? = null): AssistantToolResult =
        AssistantToolBridge.call("read_pinned_notes") {
            limit?.let { put("limit", it) }
        }

    /**
     * Lists the user's follow sets, follow packs, favorited lists, interest sets, followed hashtags,
     * places, relays and mute sets; give `list` (a title or naddr) to see its public members. read_private
     * reads private members.
     *
     * @param list The list. Optional.
     * @param limit At most this many people or items per list (50 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readLists(
        list: String? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_lists") {
            list?.let { put("list", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Who follows the user (or `user`): the trust provider's follower count, and a sample of followers
     * found on relays, people the user follows first.
     *
     * @param user npub1…, nprofile1… or hex key. Optional.
     * @param limit At most this many people or items per list (50 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readFollowers(
        user: String? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_followers") {
            user?.let { put("user", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Reads the Articles screen (long-form posts) under its selection, newest first.
     *
     * @param hours Only the last this many hours. Optional.
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readArticles(
        hours: Long? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_articles") {
            hours?.let { put("hours", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Lists the communities the user follows, with their naddr for read_feed.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readCommunities(): AssistantToolResult = AssistantToolBridge.call("read_communities")

    /**
     * Reads the Calendar screen's events (appointments) under its selection, with their start times.
     *
     * @param hours Only the last this many hours. Optional.
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readCalendarEvents(
        hours: Long? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_calendar_events") {
            hours?.let { put("hours", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Zaps the user sent over the last `hours` (168 by default): amount, recipient, note and comment, with
     * the total. Private zaps are only counted; read_private reads them.
     *
     * @param hours Only the last this many hours. Optional.
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readZapsSent(
        hours: Long? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_zaps_sent") {
            hours?.let { put("hours", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * Lists what the user muted: people, words, hashtags and threads, and the subscribed mute sets.
     *
     * @param limit At most this many people or items per list (50 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readMutes(limit: Long? = null): AssistantToolResult =
        AssistantToolBridge.call("read_mutes") {
            limit?.let { put("limit", it) }
        }

    /**
     * Reads what only the user can see, which the other reads leave out: private list members and
     * hashtags, private (gift-wrapped) mentions, private zaps. Ask only when they want them.
     *
     * @param what The what. One of: lists, mentions, zaps_received, zaps_sent.
     * @param list lists: one list's title or naddr. Optional.
     * @param hours Only the last this many hours. Optional.
     * @param limit At most this many (30 by default). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readPrivate(
        what: String,
        list: String? = null,
        hours: Long? = null,
        limit: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("read_private") {
            put("what", what)
            list?.let { put("list", it) }
            hours?.let { put("hours", it) }
            limit?.let { put("limit", it) }
        }

    /**
     * What the app shows of a person's standing: the user's NIP-85 trust provider's rank and follower
     * count, and the rest of its card.
     *
     * @param user npub1…, nprofile1… or hex key.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun readTrust(user: String): AssistantToolResult =
        AssistantToolBridge.call("read_trust") {
            put("user", user)
        }

    /**
     * Downloads events matching any NIP-01 filters from any relays, through the app's relay pool: the app
     * answers relays' NIP-42 AUTH challenges under the user's login settings and routes over Tor as it
     * does. Without `relays` it asks the user's home relays and the default global ones. Returns each
     * relay's outcome (eose, closed: reason, auth-refused, no answer) and the events, newest first, as raw
     * JSON (or one line each with format "brief"). Signatures are verified; invalid events are dropped.
     * `all_pages` walks past a relay's per-request cap (bound it with each filter's limit). Events go into
     * the app's cache unless `store` is false, so open_note and read_thread find them.
     *
     * @param filters NIP-01 filters: ids, authors (hex), kinds, #e/#p/#t/#d/... (arrays of tag values),
     *   since, until (unix seconds), limit, search (NIP-50). Given as JSON text.
     * @param relays Relay addresses (wss://...). Optional.
     * @param maxEvents How many to show, newest first (default 50, at most 500). Optional.
     * @param allPages Page past each relay's cap. Optional.
     * @param timeoutSeconds Give up after this long (default 20, at most 120). Optional.
     * @param format The format. One of: json, brief. Optional.
     * @param store Keep them in the app's cache (default true). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun fetchEvents(
        filters: String,
        relays: List<String>? = null,
        maxEvents: Long? = null,
        allPages: Boolean? = null,
        timeoutSeconds: Long? = null,
        format: String? = null,
        store: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("fetch_events") {
            putJson("filters", filters)
            putStrings("relays", relays)
            maxEvents?.let { put("max_events", it) }
            allPages?.let { put("all_pages", it) }
            timeoutSeconds?.let { put("timeout_seconds", it) }
            format?.let { put("format", it) }
            store?.let { put("store", it) }
        }

    /**
     * Asks relays how many events match NIP-01 filters (NIP-45 COUNT), each relay on its own. Relays that
     * don't support COUNT say nothing.
     *
     * @param filters NIP-01 filters: ids, authors (hex), kinds, #e/#p/#t/#d/... (arrays of tag values),
     *   since, until (unix seconds), limit, search (NIP-50). Given as JSON text.
     * @param relays Relay addresses (wss://...). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun countEvents(
        filters: String,
        relays: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("count_events") {
            putJson("filters", filters)
            putStrings("relays", relays)
        }

    /**
     * Signs an event template with the user's key and returns the signed event, without publishing it: for
     * a relay_publish, a Blossom or HTTP auth, or anything that needs a signed event. Prefer the dedicated
     * tools (post_note, react_to_note, edit_profile...) when one fits: they build the tags the app
     * expects.
     *
     * @param event A signed event (id, pubkey, created_at, kind, tags, content, sig), or a template for
     *   the user to sign: kind, content, tags, optional created_at. Given as JSON text.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun signEvent(event: String): AssistantToolResult =
        AssistantToolBridge.call("sign_event") {
            putJson("event", event)
        }

    /**
     * Encrypts a text with the user's key for one person, NIP-44 by default (NIP-04 only for the old DMs
     * and lists that still use it), and returns the ciphertext without sending anything: for an encrypted
     * content or tag of an event to sign, or a payload someone asked for. Give the user's own key in `to`
     * for something only the user can read (private list items). Prefer the dedicated tools (send_message,
     * add_to_people_list with private...) when one fits: they encrypt for you.
     *
     * @param text The plain text to encrypt.
     * @param to Who can read it with the user: npub1…, nprofile1… or hex key.
     * @param scheme Default nip44. One of: nip44, nip04. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun encryptText(
        text: String,
        to: String,
        scheme: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("encrypt_text") {
            put("text", text)
            put("to", to)
            scheme?.let { put("scheme", it) }
        }

    /**
     * Decrypts a NIP-44 or NIP-04 ciphertext (told apart by its shape) with the user's key and returns the
     * text. `from` is the other side of it: the sender of something encrypted to the user, the recipient
     * of something the user encrypted, or the user's own key for their private list items. For reading
     * conversations use read_conversation and read_private, which decrypt for you.
     *
     * @param ciphertext The encrypted text, as in an event's content.
     * @param from The other person's npub1…, nprofile1… or hex key.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun decryptText(
        ciphertext: String,
        from: String,
    ): AssistantToolResult =
        AssistantToolBridge.call("decrypt_text") {
            put("ciphertext", ciphertext)
            put("from", from)
        }

    /**
     * Publishes an event through the app's relay pool and reports each relay's OK. Give a template to have
     * it signed as the user, or an event someone already signed to rebroadcast it. Without `relays` the
     * app picks them as for its own posts (the user's outbox relays plus the inboxes of people tagged). It
     * gets through NIP-42 AUTH. A replaceable event (kind 0, 3, 10000-19999) or addressable one
     * (30000-39999) replaces the user's current one: read it first and keep what should stay.
     *
     * @param event A signed event (id, pubkey, created_at, kind, tags, content, sig), or a template for
     *   the user to sign: kind, content, tags, optional created_at. Given as JSON text.
     * @param relays Relay addresses (wss://...). Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun publishEvent(
        event: String,
        relays: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("publish_event") {
            putJson("event", event)
            putStrings("relays", relays)
        }

    /**
     * Opens a raw WebSocket session to one relay, outside the app's pool: nothing automatic, no AUTH, no
     * reconnects, so you see exactly what the relay sends. Returns the session id and the relay's first
     * frames (an AUTH challenge, if it sends one). For testing and debugging relays; fetch_events is
     * simpler for just getting events. At most 6 sessions at once.
     *
     * @param relay The relay's address (wss://...).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayOpen(relay: String): AssistantToolResult =
        AssistantToolBridge.call("relay_open") {
            put("relay", relay)
        }

    /**
     * Sends one raw frame on a session (REQ, CLOSE, COUNT, NEG-OPEN, NEG-MSG, NEG-CLOSE, or any other
     * verb) and returns what the relay answers: for a REQ or COUNT it waits up to `wait_ms` for that
     * subscription's EOSE, CLOSED or COUNT. EVENT frames go through relay_publish and AUTH through
     * relay_auth.
     *
     * @param frame The message as a JSON array, like ["REQ","sub1",{"kinds":[1],"limit":5}]. Given as JSON
     *   text.
     * @param session The session id relay_open gave; may be left out when only one is open. Optional.
     * @param waitMs How long to wait for the answer (default 5000, at most 30000; 0 to not wait).
     *   Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relaySend(
        frame: String,
        session: String? = null,
        waitMs: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("relay_send") {
            putJson("frame", frame)
            session?.let { put("session", it) }
            waitMs?.let { put("wait_ms", it) }
        }

    /**
     * Returns the frames a session's relay sent since the last read (and connection news), waiting up to
     * `wait_ms` for one when none are waiting. Says whether an AUTH challenge is pending.
     *
     * @param session The session id relay_open gave; may be left out when only one is open. Optional.
     * @param waitMs Default 3000, at most 30000. Optional.
     * @param maxFrames Default 200. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayRead(
        session: String? = null,
        waitMs: Long? = null,
        maxFrames: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("relay_read") {
            session?.let { put("session", it) }
            waitMs?.let { put("wait_ms", it) }
            maxFrames?.let { put("max_frames", it) }
        }

    /**
     * Answers the AUTH challenge a session's relay sent (NIP-42) by signing it with the user's key, and
     * returns the relay's OK. The relay learns who the user is.
     *
     * @param session The session id relay_open gave; may be left out when only one is open. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayAuth(session: String? = null): AssistantToolResult =
        AssistantToolBridge.call("relay_auth") {
            session?.let { put("session", it) }
        }

    /**
     * Sends an EVENT on a session and returns the relay's OK. Give a template to have it signed as the
     * user, or an already-signed event.
     *
     * @param event A signed event (id, pubkey, created_at, kind, tags, content, sig), or a template for
     *   the user to sign: kind, content, tags, optional created_at. Given as JSON text.
     * @param session The session id relay_open gave; may be left out when only one is open. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayPublish(
        event: String,
        session: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("relay_publish") {
            putJson("event", event)
            session?.let { put("session", it) }
        }

    /**
     * Closes a session's socket ("all" closes every session), returning any frames still unread.
     *
     * @param session The session.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayClose(session: String): AssistantToolResult =
        AssistantToolBridge.call("relay_close") {
            put("session", session)
        }

    /**
     * Lists the open raw relay sessions: id, relay, state, unread frames, a pending AUTH challenge.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relaySessions(): AssistantToolResult = AssistantToolBridge.call("relay_sessions")

    /**
     * Everything the app knows right now about one relay in its own pool, for diagnosing it: connected or
     * not, ping, connection attempts, bytes and errors this session; the subscriptions (REQ with filters)
     * and counts the app has open on it; the events still waiting for its OK; and the last 100 things the
     * relay told the app, with their times: NOTICEs, CLOSED and OK-false reasons, connection errors, spam.
     * Says whether the relay is watched (relay_watch).
     *
     * @param relay The relay's address (wss://...).
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayDiagnostics(relay: String): AssistantToolResult =
        AssistantToolBridge.call("relay_diagnostics") {
            put("relay", relay)
        }

    /**
     * Starts recording every frame the app's own pool exchanges with one relay while the user uses the
     * app: each REQ, CLOSE, COUNT, EVENT, AUTH, NEG frame it sends and each EVENT, EOSE, CLOSED, OK,
     * NOTICE, AUTH the relay answers, plus connects, drops and failures. It only listens: the app behaves
     * as it would unwatched. Events are cut to id, kind and author unless `full_events`. Read with
     * relay_watch_read; stop with relay_watch_stop. At most 6 relays at once. It keeps recording while the
     * user goes to other screens; it stops when they stop it, on a new conversation, and by itself after
     * 15 min with no relay_watch_read. Unlike relay_open, this is the app's real traffic, not your own
     * socket.
     *
     * @param relay The relay's address (wss://...).
     * @param fullEvents Keep whole events (content, tags, sig); default false. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayWatch(
        relay: String,
        fullEvents: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("relay_watch") {
            put("relay", relay)
            fullEvents?.let { put("full_events", it) }
        }

    /**
     * Returns the frames a watched relay exchanged with the app since the last read, oldest first, each
     * with its time since the watch began (→ the app sent, ← the relay sent, • the connection), and a
     * tally by verb. Waits up to `wait_ms` when nothing is new.
     *
     * @param relay The watched relay; may be left out when only one is watched. Optional.
     * @param waitMs Default 3000, at most 30000. Optional.
     * @param maxFrames Default 200. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayWatchRead(
        relay: String? = null,
        waitMs: Long? = null,
        maxFrames: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("relay_watch_read") {
            relay?.let { put("relay", it) }
            waitMs?.let { put("wait_ms", it) }
            maxFrames?.let { put("max_frames", it) }
        }

    /**
     * Stops watching a relay ("all" stops every watch), returning its frames still unread. The recording
     * is dropped.
     *
     * @param relay The watched relay, or "all". Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun relayWatchStop(relay: String? = null): AssistantToolResult =
        AssistantToolBridge.call("relay_watch_stop") {
            relay?.let { put("relay", it) }
        }

    /**
     * Lists the blobs a user has on Blossom media servers (BUD-02 /list): hash, size, type, upload time,
     * link, and on how many of the servers each one is. The user's own blobs on their own servers when
     * left out.
     *
     * @param servers Blossom server addresses (https://...); the user's own list when left out. Optional.
     * @param pubkey Whose blobs (npub or hex); the user's when left out. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun blossomList(
        servers: List<String>? = null,
        pubkey: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("blossom_list") {
            putStrings("servers", servers)
            pubkey?.let { put("pubkey", it) }
        }

    /**
     * Asks Blossom servers whether they hold a blob (BUD-01 HEAD), each on its own.
     *
     * @param hash The blob's sha256 (64 hex), or a link ending in it.
     * @param servers Blossom server addresses (https://...); the user's own list when left out. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun blossomCheck(
        hash: String,
        servers: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("blossom_check") {
            put("hash", hash)
            putStrings("servers", servers)
        }

    /**
     * Downloads a blob by link (or by hash, from whichever of the servers holds it), checks its sha256
     * against the link, and shows it: text as text, an image as a picture you can see, anything else as
     * its size and type. Up to 20 MB.
     *
     * @param url The url. Optional.
     * @param hash The blob's sha256 (64 hex), or a link ending in it. Optional.
     * @param servers Blossom server addresses (https://...); the user's own list when left out. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun blossomDownload(
        url: String? = null,
        hash: String? = null,
        servers: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("blossom_download") {
            url?.let { put("url", it) }
            hash?.let { put("hash", it) }
            putStrings("servers", servers)
        }

    /**
     * Uploads a file from this device, or text, to Blossom servers exactly as it is (BUD-02, no
     * re-encoding), signed with the user's key, and returns each server's link. To all of the user's
     * servers when `servers` is left out. Anyone with a link can see it. For a picture in a post,
     * upload_file compresses it the way the app does.
     *
     * @param path A file on this device to send. Optional.
     * @param text Or the content itself, as text. Optional.
     * @param contentType Its MIME type (guessed from the file name when left out). Optional.
     * @param servers Blossom server addresses (https://...); the user's own list when left out. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun blossomUpload(
        path: String? = null,
        text: String? = null,
        contentType: String? = null,
        servers: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("blossom_upload") {
            path?.let { put("path", it) }
            text?.let { put("text", it) }
            contentType?.let { put("content_type", it) }
            putStrings("servers", servers)
        }

    /**
     * Copies a blob to Blossom servers (BUD-04 /mirror, or download and upload where a server lacks it),
     * from `source_url` or else from whichever of the user's servers holds it. To all of the user's
     * servers when `servers` is left out.
     *
     * @param hash The blob's sha256 (64 hex), or a link ending in it. Optional.
     * @param sourceUrl The source url. Optional.
     * @param contentType The content type. Optional.
     * @param size The size. Optional.
     * @param servers Blossom server addresses (https://...); the user's own list when left out. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun blossomMirror(
        hash: String? = null,
        sourceUrl: String? = null,
        contentType: String? = null,
        size: Long? = null,
        servers: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("blossom_mirror") {
            hash?.let { put("hash", it) }
            sourceUrl?.let { put("source_url", it) }
            contentType?.let { put("content_type", it) }
            size?.let { put("size", it) }
            putStrings("servers", servers)
        }

    /**
     * Deletes one of the user's blobs from Blossom servers (BUD-02), signed with the user's key. From all
     * of the user's servers when `servers` is left out. Notes that link to it stop showing it.
     *
     * @param hash The blob's sha256 (64 hex), or a link ending in it.
     * @param servers Blossom server addresses (https://...); the user's own list when left out. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun blossomDelete(
        hash: String,
        servers: List<String>? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("blossom_delete") {
            put("hash", hash)
            putStrings("servers", servers)
        }

    /**
     * Raw GET or HEAD to any media server address, returning status, headers and body (text, or the size
     * and hash of binary). `auth` adds a kind 24242 authorization signed with the user's key, for verb get
     * or list. For probing servers and endpoints the other tools don't cover.
     *
     * @param url The url.
     * @param method The method. One of: GET, HEAD. Optional.
     * @param headers The headers. Given as JSON text. Optional.
     * @param auth The auth. Given as JSON text. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun blossomGet(
        url: String,
        method: String? = null,
        headers: String? = null,
        auth: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("blossom_get") {
            put("url", url)
            method?.let { put("method", it) }
            putJson("headers", headers)
            putJson("auth", auth)
        }

    /**
     * Raw HTTP request with any method to a media server (PUT /upload, PUT /mirror, PUT /media, PUT
     * /report, DELETE /<sha256>, HEAD /upload preflight...), with headers and a body from `path` or
     * `text`. `auth` adds a kind 24242 authorization signed with the user's key: give its verb, and its
     * hash and size unless they are the body's.
     *
     * @param url The url.
     * @param method The method.
     * @param headers The headers. Given as JSON text. Optional.
     * @param path A file on this device to send. Optional.
     * @param text Or the content itself, as text. Optional.
     * @param contentType Its MIME type (guessed from the file name when left out). Optional.
     * @param auth The auth. Given as JSON text. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun blossomHttp(
        url: String,
        method: String,
        headers: String? = null,
        path: String? = null,
        text: String? = null,
        contentType: String? = null,
        auth: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("blossom_http") {
            put("url", url)
            put("method", method)
            putJson("headers", headers)
            path?.let { put("path", it) }
            text?.let { put("text", it) }
            contentType?.let { put("content_type", it) }
            putJson("auth", auth)
        }

    /**
     * A health check of the user's own server in one call: whether it answers (to its owner and from
     * outside over HTTPS), crashes, memory and processor trouble over the last week, a nearly full disk, a
     * failed update, a pending restart, the host's data transfer count and a domain not in use yet, each
     * with its fix, then the numbers. Call it first whenever the user asks how the server is or says
     * something is wrong.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun serverCheckup(): AssistantToolResult = AssistantToolBridge.call("server_checkup")

    /**
     * The server's full guide, filled in for this machine: what runs on it, how to reach it (SSH with the
     * user's key, or the host's console), files, the owner-only calls, updating, exporting and moving by
     * hand, then a troubleshooting table. Read it when the checkup doesn't make the cause obvious, or the
     * user asks how something works or how to run it without Amethyst.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun serverRunbook(): AssistantToolResult = AssistantToolBridge.call("server_runbook")

    /**
     * The user's own server (set up in Settings, Your own server): its address, host, size and price,
     * whether this device can act through the host, and the server's own report: version, uptime, disk,
     * database and file sizes, web of trust, the running image and the last update's result, and whether a
     * newer release is available.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun serverStatus(): AssistantToolResult = AssistantToolBridge.call("server_status")

    /**
     * The server's logs, newest last: the machine's report (uptime, a pending reboot, memory, disk,
     * containers, security updates, the TLS proxy's and the relay's recent output), the relay's own recent
     * lines, the image updates and the first boot. Read them to explain a problem before proposing a fix.
     *
     * @param lines Lines of each log, 1 to 500; 100 when left out. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun serverLogs(lines: Long? = null): AssistantToolResult =
        AssistantToolBridge.call("server_logs") {
            lines?.let { put("lines", it) }
        }

    /**
     * Lists the server's snapshots at its host, with their ids and sizes. Needs this device to be signed
     * in to the host.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun serverSnapshots(): AssistantToolResult = AssistantToolBridge.call("server_snapshots")

    /**
     * The sizes the server can move to at its host, in its region, with their price. Most hosts keep the
     * disk, so it can come back down; the answer says when the host grows it. With storage_gb, also what
     * that much storage costs a month (call it before server_grow_storage). Needs this device to be signed
     * in to the host.
     *
     * @param storageGb A storage size to price, in GB. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun serverSizes(storageGb: Long? = null): AssistantToolResult =
        AssistantToolBridge.call("server_sizes") {
            storageGb?.let { put("storage_gb", it) }
        }

    /**
     * Finds files and folders in Amethyst's source (or quartz's) by words of their path, at the version
     * this app runs: "RelayStats", "nip42 auth", "relayClient diagnostics". Every word must be in the
     * path.
     *
     * @param query Words of the path.
     * @param repo amethyst: the app (default); quartz: the Nostr protocol library it builds on. One of:
     *   amethyst, quartz. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sourceFind(
        query: String,
        repo: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("source_find") {
            put("query", query)
            repo?.let { put("repo", it) }
        }

    /**
     * Lists a folder of Amethyst's source (or quartz's) at the version this app runs: its subfolders and
     * files with sizes. Without `path`, the repository's root.
     *
     * @param path A folder from the repository's root. Optional.
     * @param repo amethyst: the app (default); quartz: the Nostr protocol library it builds on. One of:
     *   amethyst, quartz. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sourceList(
        path: String? = null,
        repo: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("source_list") {
            path?.let { put("path", it) }
            repo?.let { put("repo", it) }
        }

    /**
     * Reads a file of Amethyst's source (or quartz's) at the version this app runs, with line numbers, 300
     * lines at a time by default (at most 1000). Cite what you find as path:line.
     *
     * @param path The file's path from the repository's root.
     * @param repo amethyst: the app (default); quartz: the Nostr protocol library it builds on. One of:
     *   amethyst, quartz. Optional.
     * @param fromLine First line, from 1. Optional.
     * @param toLine Last line. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sourceRead(
        path: String,
        repo: String? = null,
        fromLine: Long? = null,
        toLine: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("source_read") {
            put("path", path)
            repo?.let { put("repo", it) }
            fromLine?.let { put("from_line", it) }
            toLine?.let { put("to_line", it) }
        }

    /**
     * Searches the text files under one folder (or one file) of Amethyst's source (or quartz's) at the
     * version this app runs for a text, or a regex with `regex`, and returns each matching line as
     * path:line: text. Case-insensitive unless `case_sensitive`. It reads up to 300 files, so give the
     * narrowest folder that holds what you look for.
     *
     * @param pattern The pattern.
     * @param path The folder or file to search, from the repository's root.
     * @param repo amethyst: the app (default); quartz: the Nostr protocol library it builds on. One of:
     *   amethyst, quartz. Optional.
     * @param regex The regex. Optional.
     * @param caseSensitive The case sensitive. Optional.
     * @param maxMatches Default 80, at most 400. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun sourceGrep(
        pattern: String,
        path: String,
        repo: String? = null,
        regex: Boolean? = null,
        caseSensitive: Boolean? = null,
        maxMatches: Long? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("source_grep") {
            put("pattern", pattern)
            put("path", path)
            repo?.let { put("repo", it) }
            regex?.let { put("regex", it) }
            caseSensitive?.let { put("case_sensitive", it) }
            maxMatches?.let { put("max_matches", it) }
        }

    /**
     * Finds Amethyst's own interface strings (its translations, not notes) by key or by the text the user
     * saw on screen, in English or in their language, with what `locale` shows for each now, and, where
     * the app has one, a picture of where it shows. Read-only.
     *
     * @param query A key, or a piece of the text as shown.
     * @param locale The language the user reads Amethyst in, as a code: pt, pt-BR, de, zh-TW…. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun translationFind(
        query: String,
        locale: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("translation_find") {
            put("query", query)
            locale?.let { put("locale", it) }
        }

    /**
     * Asks the user to point at the label on Amethyst's own screen: the app asks them to go to it, capture
     * the screen and tap the label. Returns a picture of it ringed and the same place with every label
     * drawn as its key, with every key that screen drew. Use it when they want to fix a label and can show
     * it. Read-only: nothing is sent.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun translationPoint(): AssistantToolResult = AssistantToolBridge.call("translation_point")

    /**
     * Checks a translation fix against English (placeholders such as %1$s, every plural category the
     * language needs, the files' escaping) and works out the change to that language's strings.xml,
     * without sending anything. Give each text as the app should show it: no XML or backslash escaping, a
     * real line break for a new line. Returns a draft id for translation_propose, or what to fix.
     *
     * @param locale The language the user reads Amethyst in, as a code: pt, pt-BR, de, zh-TW….
     * @param strings The strings. Given as JSON text.
     * @param unsureTerms Words you weren't sure how to translate, for a native speaker to check. Optional.
     * @param pictureId From translation_point: the picture of the label, shown in the pull request.
     *   Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun translationDraft(
        locale: String,
        strings: String,
        unsureTerms: List<String>? = null,
        pictureId: String? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("translation_draft") {
            put("locale", locale)
            putJson("strings", strings)
            putStrings("unsure_terms", unsureTerms)
            pictureId?.let { put("picture_id", it) }
        }

    /**
     * Shows a draft from translation_draft in place: the app draws the new text instead of the old one on
     * every screen until the user goes to the label, captures the screen and taps it. Returns that part of
     * the screen before and after the fix, to check the new text fits; the pull request shows both.
     * Read-only: nothing is sent or changed.
     *
     * @param draftId The draft id.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun translationTry(draftId: String): AssistantToolResult =
        AssistantToolBridge.call("translation_try") {
            put("draft_id", draftId)
        }

    /**
     * Sends a draft from translation_draft to Amethyst's developers as a public pull request (NIP-34)
     * signed with the user's key.
     *
     * @param draftId The draft id.
     * @param nativeSpeaker Whether the user said they are a native speaker of the language; leave it out
     *   when they didn't say. Optional.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun translationPropose(
        draftId: String,
        nativeSpeaker: Boolean? = null,
    ): AssistantToolResult =
        AssistantToolBridge.call("translation_propose") {
            put("draft_id", draftId)
            nativeSpeaker?.let { put("native_speaker", it) }
        }
    // endregion

    companion object {
        /** Detail on every relay request made for a system assistant, so its traffic is told apart from the app's own. */
        private const val ASSISTANT = "Assistant"

        /**
         * 6-second fetch window. App Functions invocations are user-initiated
         * foreground requests in the Gemini UI — anything beyond a few seconds
         * is a poor user experience.
         */
        private const val GEMINI_FETCH_TIMEOUT_MS = 6_000L

        /**
         * Cap on the content payload returned from [searchArticles] — NIP-23
         * articles can be book-length; truncate so the AppFunctions response
         * stays bounded. Gemini can show the snippet and ask the user
         * whether to fetch the full article.
         */
        private const val LONG_FORM_SNIPPET_LIMIT = 2_000

        /**
         * Cap on the body of a Gemini-driven write (postNote / sendDm).
         * Anything larger is almost certainly an accidentally-pasted
         * document; bail out with a typed error instead of silently
         * publishing a wall of text to relays.
         */
        private const val MAX_NOTE_LENGTH = 8_000

        /**
         * Per-publish ack window. We wait this long for OK responses
         * from each relay; relays that don't answer in time are
         * reported as `rejectedBy` (no ack, no event). 15 s lines up
         * with what `cli/Context.publish` uses.
         */
        private const val PUBLISH_TIMEOUT_SECS = 15L

        /** Upper bound on a single zap. Anything above this is almost
         *  certainly a typo; bail out instead of letting Gemini bill
         *  the user a million sats by accident. */
        private const val MAX_ZAP_SATS = 1_000_000L

        /** LN providers typically reject longer comments — capping at
         *  280 keeps us under the most aggressive ceilings while still
         *  fitting a tweet-length thank-you note. */
        private const val MAX_ZAP_COMMENT_LENGTH = 280

        /** Cap on the number of distinct hashtags surfaced in a feed
         *  digest. Picked to fit a one-paragraph summary without
         *  noise — the long tail won't help the LLM. */
        private const val TOP_HASHTAGS_LIMIT = 10

        /** Cap on the number of mentioned users surfaced in a feed
         *  digest. Same rationale as TOP_HASHTAGS_LIMIT. */
        private const val TOP_MENTIONS_LIMIT = 10

        /** Overall budget for the NIP-05 verification pass inside
         *  [searchProfiles]. We fan out one HTTP request per result so
         *  the wall-clock is dominated by the slowest .well-known.
         *  4s is short enough to keep search snappy and long enough to
         *  catch most genuine refutations. On timeout we keep all
         *  candidates rather than censoring them. */
        private const val NIP05_FILTER_TIMEOUT_MS = 4_000L
    }
}

/**
 * Single match in [SearchProfilesResult]. Nullable fields let callers
 * render whatever subset of metadata the profile happens to publish.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class ProfileHit(
    /** Bech32 npub identifier (`npub1…`) for the matched profile. */
    val npub: String,
    /** Hex-encoded pubkey (same identity as [npub], non-bech32 form). */
    val pubkeyHex: String,
    /** Best-effort display name (display_name then name). */
    val displayName: String?,
    /** Profile bio / about. */
    val about: String?,
    /** NIP-05 verified handle, e.g. `alice@example.com`. */
    val nip05: String?,
    /** Avatar image URL. */
    val picture: String?,
    /** Lightning address (lud16 preferred, otherwise lud06 LNURL). */
    val lnAddress: String?,
)

@AppFunctionSerializable(isDescribedByKDoc = true)
class SearchProfilesResult(
    /** Matched profiles, deduplicated by pubkey and sorted newest-first. */
    val matches: List<ProfileHit>,
) {
    companion object {
        fun empty() = SearchProfilesResult(matches = emptyList())
    }
}

/** One hashtag and how many notes in the digest window carried it.
 *  Lowercased and stripped of the leading `#`. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class HashtagFrequency(
    /** The hashtag value without the leading `#`, lowercased. */
    val tag: String,
    /** Number of notes in the digest window that carried this tag. */
    val noteCount: Int,
)

/** One pubkey that was mentioned via `p` tags in the digest window,
 *  with display name resolved from the local kind:0 cache when known. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class MentionFrequency(
    /** Bech32 npub of the mentioned user. */
    val npub: String,
    /** Hex pubkey of the mentioned user. */
    val pubkeyHex: String,
    /** Best-effort display name from the local kind:0 cache. Null when
     *  the user's profile hasn't been seen yet — caller falls back to
     *  the npub. */
    val displayName: String?,
    /** Number of notes in the digest window that mention this user. */
    val mentionCount: Int,
)

/**
 * Structured snapshot of the active account's Nostr feed for
 * [AmethystAppFunctions.getFeedDigest]. The LLM uses the aggregate
 * signals (counts + top hashtags + top mentions) to write a one- or
 * two-paragraph summary; the raw [notes] list is included for
 * follow-up questions ("which post was about X?").
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class FeedDigestResult(
    /** Window size in hours actually queried (after capping). */
    val windowHours: Int,
    /** Total notes scanned for stats. May exceed [notes].size when the
     *  body was truncated to fit the LLM prompt. */
    val totalNoteCount: Int,
    /** Distinct authors who posted in the window. */
    val uniqueAuthorCount: Int,
    /** Top hashtags by note count — at most 10. */
    val topHashtags: List<HashtagFrequency>,
    /** Most-mentioned users by note count — at most 10. */
    val topMentions: List<MentionFrequency>,
    /** Notes themselves (truncated to the caller's maxNotes). Newest-
     *  first; same fields as [NoteHit] returned by the search verbs. */
    val notes: List<NoteHit>,
) {
    companion object {
        fun empty() =
            FeedDigestResult(
                windowHours = 0,
                totalNoteCount = 0,
                uniqueAuthorCount = 0,
                topHashtags = emptyList(),
                topMentions = emptyList(),
                notes = emptyList(),
            )
    }
}

/** Single match in [SearchNotesResult] or entry in a feed result. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class NoteHit(
    /** Hex event id of the note. */
    val eventId: String,
    /** Nostr event kind. 1 = short text note, 6 = repost, 30023 =
     *  long-form article, 1111 = comment, 9802 = highlight, 1068 =
     *  poll, etc. Lets the LLM distinguish "Alice posted a note"
     *  from "Alice published an article" or "Alice ran a poll". */
    val kind: Int,
    /** Bech32 npub of the note's author. */
    val npub: String,
    /** Hex pubkey of the note's author. */
    val pubkeyHex: String,
    /** Best-effort display name of the author from the local kind:0 cache.
     *  Null when the author's profile hasn't been seen yet — caller renders
     *  the npub instead. */
    val authorDisplayName: String?,
    /** Unix-seconds timestamp the note was created at. */
    val createdAt: Long,
    /** Raw content of the note (plain text, may contain Nostr URIs /
     *  hashtags). Truncated at ~2000 chars for very long content; the
     *  full event is reachable by its [eventId] via a follow-up verb. */
    val content: String,
)

@AppFunctionSerializable(isDescribedByKDoc = true)
class SearchNotesResult(
    /** Matched notes, sorted newest-first by created_at. */
    val matches: List<NoteHit>,
) {
    companion object {
        fun empty() = SearchNotesResult(matches = emptyList())
    }
}

/** Single entry in [FollowingResult]. Metadata fields may be null when the
 *  user's kind:0 hasn't been cached locally. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class FollowedUser(
    /** Bech32 npub of the followed user. */
    val npub: String,
    /** Hex pubkey of the followed user. */
    val pubkeyHex: String,
    /** Best-effort display name (display_name then name). */
    val displayName: String?,
    /** NIP-05 verified handle, e.g. `alice@example.com`. */
    val nip05: String?,
    /** Avatar image URL. */
    val picture: String?,
)

@AppFunctionSerializable(isDescribedByKDoc = true)
class FollowingResult(
    /** Total number of follows in the active account's kind:3 — may exceed
     *  [returned] when the caller passed a limit. */
    val totalFollowing: Int,
    /** Subset of follows returned to the caller, in original on-disk order. */
    val returned: List<FollowedUser>,
) {
    companion object {
        fun empty() = FollowingResult(totalFollowing = 0, returned = emptyList())
    }
}

/**
 * Result of [AmethystAppFunctions.getProfile]. Distinguishes "user has no
 * cached + observable kind:0 metadata" (`found = false`) from "user has a
 * stub profile with empty fields" — the latter shouldn't normally happen
 * but the explicit flag keeps callers from rendering a hollow card.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class GetProfileResult(
    /** True when a kind:0 was found (cache or relay). False means the
     *  user exists as a pubkey but no profile event was reachable. */
    val found: Boolean,
    /** Resolved profile when [found] is true, otherwise a stub with
     *  pubkey-only fields populated. */
    val profile: ProfileHit?,
) {
    companion object {
        fun notFound(pubkeyHex: String) =
            GetProfileResult(
                found = false,
                profile =
                    ProfileHit(
                        npub = NPub.create(pubkeyHex),
                        pubkeyHex = pubkeyHex,
                        displayName = null,
                        about = null,
                        nip05 = null,
                        picture = null,
                        lnAddress = null,
                    ),
            )
    }
}

/**
 * Aggregate of NIP-57 zaps received in a recent time window. Returned
 * by [AmethystAppFunctions.getZapsReceived].
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class ZapsReceivedResult(
    /** Window size in hours that was actually queried (after capping). */
    val windowHours: Int,
    /** Sum of sats from every parseable bolt11 invoice in the window. */
    val totalSats: Long,
    /** Total kind:9735 receipts observed — includes ones with unparseable invoices. */
    val zapCount: Int,
    /** Distinct zapping pubkeys, best-effort from the `P` / second-`p` tag. */
    val uniqueZapperCount: Int,
    /** Receipts whose bolt11 couldn't be parsed and didn't contribute to [totalSats]. */
    val unparseableInvoiceCount: Int,
) {
    companion object {
        fun empty() =
            ZapsReceivedResult(
                windowHours = 0,
                totalSats = 0L,
                zapCount = 0,
                uniqueZapperCount = 0,
                unparseableInvoiceCount = 0,
            )
    }
}

/** One decrypted NIP-17 direct message returned by [AmethystAppFunctions.getRecentDms]. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class DmMessage(
    /** Bech32 npub of the sender. */
    val fromNpub: String,
    /** Hex pubkey of the sender. */
    val fromPubkeyHex: String,
    /** Best-effort display name of the sender from the local kind:0 cache. */
    val fromDisplayName: String?,
    /** True when the active account sent this message — useful for the
     *  caller to distinguish "Alice said X" from "I said Y" when both
     *  appear in the same thread snapshot. */
    val sentByMe: Boolean,
    /** Plaintext message body. */
    val content: String,
    /** Unix-seconds timestamp of the inner kind:14 event. */
    val createdAt: Long,
)

/** Decrypted recent NIP-17 DMs in a time window. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class DmsResult(
    /** Window size in hours that was actually queried. */
    val windowHours: Int,
    /** Messages, newest first. Capped to the caller's limit. */
    val messages: List<DmMessage>,
) {
    companion object {
        fun empty() = DmsResult(windowHours = 0, messages = emptyList())
    }
}

/** Single hit from [AmethystAppFunctions.getLiveStreams]. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class LiveStreamHit(
    /** Hex event id of the kind:30311 announcement. */
    val eventId: String,
    /** Stream title from the `title` tag, or null when absent. */
    val title: String?,
    /** Short description from the `summary` tag, or null when absent. */
    val summary: String?,
    /** The URL where the stream is playable (HLS / WebRTC / etc.) from
     *  the `streaming` tag. Null when the announcement carries no
     *  streaming endpoint — caller has nothing to play. */
    val streamingUrl: String?,
    /** Bech32 npub of the host, when a host tag is present. */
    val hostNpub: String?,
    /** Hex pubkey of the host, when a host tag is present. */
    val hostPubkeyHex: String?,
    /** Best-effort display name of the host from the local kind:0 cache. */
    val hostDisplayName: String?,
    /** Unix-seconds timestamp the stream's `starts` tag points to. */
    val startsAt: Long?,
    /** Unix-seconds timestamp of the kind:30311 event itself. */
    val createdAt: Long,
)

@AppFunctionSerializable(isDescribedByKDoc = true)
class LiveStreamsResult(
    /** Currently-live streams, in the order they were observed. */
    val streams: List<LiveStreamHit>,
) {
    companion object {
        fun empty() = LiveStreamsResult(streams = emptyList())
    }
}

/**
 * Summary of the active Nostr account on this device. Returned by
 * [AmethystAppFunctions.getActiveAccountInfo].
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class AccountInfoResult(
    /** False when no account is currently logged into Amethyst. */
    val signedIn: Boolean,
    /** Bech32 npub of the active account, or null when signed out. */
    val npub: String?,
    /** Hex pubkey of the active account, or null when signed out. */
    val pubkeyHex: String?,
    /** Best-effort display name from cached kind:0. */
    val displayName: String?,
    /** NIP-05 verified handle. */
    val nip05: String?,
    /** Number of pubkeys in the user's current kind:3 follow list. */
    val followCount: Int,
    /** Number of NIP-65 outbox / home relays configured. */
    val outboxRelayCount: Int,
    /** Number of NIP-17 DM-inbox relays (kind:10050) configured. */
    val dmRelayCount: Int,
) {
    companion object {
        fun signedOut() =
            AccountInfoResult(
                signedIn = false,
                npub = null,
                pubkeyHex = null,
                displayName = null,
                nip05 = null,
                followCount = 0,
                outboxRelayCount = 0,
                dmRelayCount = 0,
            )
    }
}

/**
 * Result of a single-event write verb (postNote / followUser /
 * unfollowUser). When the verb is a no-op — already following, not
 * following, content unchanged — [changed] is false and [eventId] is
 * null; the relay lists are empty for the same reason.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class WriteResult(
    /** True when a new event was actually signed and published. */
    val changed: Boolean,
    /** Hex event id of the signed event, or null when the verb was a no-op. */
    val eventId: String?,
    /** Relays that ACK'd the publish. */
    val publishedTo: List<String>,
    /** Relays that rejected the event or didn't answer in time. */
    val rejectedBy: List<String>,
) {
    companion object {
        fun unchanged() =
            WriteResult(
                changed = false,
                eventId = null,
                publishedTo = emptyList(),
                rejectedBy = emptyList(),
            )

        fun from(
            eventId: String,
            ack: Map<com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl, Boolean>,
        ) = WriteResult(
            changed = true,
            eventId = eventId,
            publishedTo = ack.filterValues { it }.keys.map { it.url },
            rejectedBy = ack.filterValues { !it }.keys.map { it.url },
        )
    }
}

/**
 * Per-recipient delivery status for a NIP-17 DM send. A 1:1 DM
 * produces two entries — the recipient's wrap and the sender's own
 * copy on their own DM-inbox relays. [relaySource] reports which
 * bucket the relays were drawn from: `kind_10050`, `nip65_read`,
 * `bootstrap`, or `none`.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class DmDelivery(
    /** Bech32 npub of the recipient this wrap was addressed to. */
    val recipientNpub: String,
    /** Hex pubkey of the recipient. */
    val recipientPubkeyHex: String,
    /** Hex event id of the kind:1059 gift wrap published to this recipient. */
    val wrapId: String,
    /** Relays that ACK'd this wrap. */
    val publishedTo: List<String>,
    /** Relays that rejected this wrap or didn't answer in time. */
    val rejectedBy: List<String>,
    /** Where the relays came from: kind_10050 / notification / nip65_inbox / hints / none. */
    val relaySource: String,
)

/** Result of [AmethystAppFunctions.sendDm]. */
@AppFunctionSerializable(isDescribedByKDoc = true)
class SendDmResult(
    /** Hex event id of the inner kind:14 (the plaintext message — only the
     *  signer and the recipient know it; relays only see the kind:1059 wraps). */
    val messageEventId: String,
    /** One entry per gift-wrap delivery. */
    val deliveries: List<DmDelivery>,
)

/**
 * Result of [AmethystAppFunctions.zapUser]. Carries either the
 * Lightning BOLT11 invoice (+ NWC payment outcome when configured) or
 * the onchain Bitcoin broadcast result, depending on the rail used.
 * The [chain] field tells callers which set of fields to read.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class ZapResult(
    /** Transport rail actually used: "lightning" or "onchain". */
    val chain: String,
    /** Bech32 npub of the zap recipient. */
    val recipientNpub: String,
    /** Hex pubkey of the recipient. */
    val recipientPubkeyHex: String,
    /** Best-effort display name from the local kind:0 cache. */
    val recipientDisplayName: String?,
    /** LN address the invoice was fetched from. Empty for onchain zaps. */
    val lnAddress: String,
    /** Amount actually billed (after capping). For onchain, the
     *  miner fee is reported separately in [onchainFeeSats]. */
    val amountSats: Long,
    /** Comment attached to the zap (truncated to 280 chars). */
    val comment: String,
    /** BOLT11 invoice — populated for Lightning, empty for onchain.
     *  Pay manually if [nwcPaid] is false. */
    val invoice: String,
    /** Hex event id of the signed kind:9734 zap request. Empty for onchain. */
    val zapRequestId: String,
    /** True when the user has NWC configured and we tried to auto-pay.
     *  Always false for onchain. */
    val nwcAttempted: Boolean,
    /** True only when an NWC wallet confirmed the payment. */
    val nwcPaid: Boolean,
    /** Payment preimage from the wallet on success, otherwise null. */
    val nwcPreimage: String?,
    /** Failure reason when [nwcAttempted] is true but [nwcPaid] is false. */
    val nwcError: String?,
    /** Bitcoin transaction id on a successful onchain zap, or — when
     *  the tx was broadcast but the receipt failed to publish — the
     *  txid so the user can verify the payment manually. Null for
     *  Lightning zaps. */
    val onchainTxid: String?,
    /** Miner fee paid in sats on a successful onchain zap. */
    val onchainFeeSats: Long?,
    /** Change returned to the sender's address on an onchain zap. */
    val onchainChangeSats: Long?,
    /** Hex event id of the kind:8333 onchain zap receipt. */
    val onchainReceiptEventId: String?,
    /** Failure reason when an onchain zap failed. */
    val onchainError: String?,
    /** Stage at which an onchain zap failed: "loading_utxos",
     *  "building", "signing", "broadcasting", or "publishing"
     *  (last means the tx is on-chain but the receipt didn't land
     *  on relays — the payment is still real). */
    val onchainStage: String?,
)

/**
 * Per-recipient BOLT11 invoice for an event zap. Multiple invoices
 * appear when the zapped note carries NIP-57 zap-split tags. When NWC
 * is configured we try to pay each invoice automatically; per-split
 * NWC results are reported in the `nwc*` fields.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class ZapInvoice(
    /** Bech32 npub of the recipient, or null when the split tag carried
     *  only an LN address with no pubkey. */
    val recipientNpub: String?,
    /** Hex pubkey of the recipient, or null when only an LN address was given. */
    val recipientPubkeyHex: String?,
    /** Best-effort display name from the cache, when the recipient is known. */
    val recipientDisplayName: String?,
    /** LN address the invoice was fetched from. */
    val lnAddress: String,
    /** Relative weight in the zap split — 1.0 for unweighted recipients. */
    val weight: Double,
    /** This recipient's share of the total in whole sats. */
    val amountSats: Long,
    /** BOLT11 invoice, or null when the Lightning provider failed
     *  (see [invoiceError] for the reason). */
    val invoice: String?,
    /** Failure reason from the Lightning provider when [invoice] is null. */
    val invoiceError: String?,
    /** Hex event id of this recipient's kind:9734 zap request. */
    val zapRequestId: String,
    /** True when NWC was configured and we tried to auto-pay this
     *  invoice. False when no NWC was set up or the invoice itself
     *  couldn't be fetched. */
    val nwcAttempted: Boolean,
    /** True only when an NWC wallet confirmed the payment for this split. */
    val nwcPaid: Boolean,
    /** Payment preimage from the wallet on success, otherwise null. */
    val nwcPreimage: String?,
    /** Failure reason when [nwcAttempted] is true but [nwcPaid] is false. */
    val nwcError: String?,
)

/**
 * Result of [AmethystAppFunctions.zapEvent]. Total billed sats may
 * differ from requested by a few sats due to whole-sat rounding in the
 * splits — same drift the foreground UI has.
 */
@AppFunctionSerializable(isDescribedByKDoc = true)
class ZapEventResult(
    /** Hex event id of the note being zapped. */
    val zappedEventId: String,
    /** Total sats the caller asked for (capped, post-validation). */
    val requestedSats: Long,
    /** Sum of per-recipient sats actually billed across all invoices. */
    val billedSats: Long,
    /** Comment attached to every zap request. */
    val comment: String,
    /** One invoice per recipient — multiple entries when the note has
     *  NIP-57 zap-split tags. Pay each one in a Lightning wallet to
     *  complete the zap; invoices with non-null [ZapInvoice.invoiceError]
     *  couldn't be fetched and won't go through. */
    val invoices: List<ZapInvoice>,
)
