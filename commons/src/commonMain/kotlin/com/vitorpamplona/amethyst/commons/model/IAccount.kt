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
package com.vitorpamplona.amethyst.commons.model

import com.vitorpamplona.amethyst.commons.model.marmotGroups.MarmotGroupList
import com.vitorpamplona.amethyst.commons.model.nip51Lists.HiddenWordsMatcher
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEntries
import com.vitorpamplona.amethyst.commons.model.privateChats.ChatroomList
import com.vitorpamplona.amethyst.commons.relayClient.eoseManagers.CursorHoldersByKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.nip57Zaps.IPrivateZapsDecryptionCache
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent

/**
 * Interface for NIP-47 wallet connect signer state.
 * Used by Note.kt for checking NWC payment status.
 */
interface INwcSignerState {
    suspend fun decryptResponse(event: NwcResponseEvent): Response?

    suspend fun decryptRequest(event: NwcRequestEvent): Request?

    fun isNIP47Author(pubKey: String?): Boolean
}

/**
 * Hidden content settings for filtering notes.
 * Used by Note.isHiddenFor() to check if content should be hidden.
 */
data class LiveHiddenUsers(
    val showSensitiveContent: Boolean?,
    /**
     * [hiddenWords] and [listWords] together, built once per change of either. Handed out as the
     * same instance while both stay the same, so two values compare equal.
     */
    val hiddenWordsMatcher: HiddenWordsMatcher,
    val hiddenUsersHashCodes: Set<Int>,
    val spammersHashCodes: Set<Int>,
    // Raw sets for amethyst-specific usage
    val hiddenUsers: Set<String> = emptySet(),
    val spammers: Set<String> = emptySet(),
    /** The account's own hidden words, from its mute list and block list. */
    val hiddenWords: Set<String> = emptySet(),
    val mutedThreads: Set<String> = emptySet(),
    // Lowercased hashtags (without the leading '#') the user has muted via NIP-51 `"t"` entries.
    val hiddenHashtags: Set<String> = emptySet(),
    val maxHashtagLimit: Int = 8,
    /**
     * The words of the subscribed mute sets that apply, over every such set. No titles and no
     * grouping by set, so a new version of a set that changes only its title changes nothing here.
     */
    val listWords: Set<String> = emptySet(),
    /**
     * What the subscribed mute sets that apply hide besides [listWords] and the account's own
     * lists do not: these are also in [hiddenUsers], [hiddenHashtags] and [mutedThreads], which is
     * where hiding looks. Kept apart for the screens that list what the account itself muted.
     */
    val listEntries: MuteSetEntries = MuteSetEntries.EMPTY,
    /** The ids of the user's own notes whose deletion is being signed: gone from the screen on the tap. */
    val pendingDeletedNotes: Set<String> = emptySet(),
) {
    fun isUserHidden(userHex: String) = hiddenUsers.contains(userHex) || spammers.contains(userHex)

    /** The people the account itself muted or blocked. */
    fun ownHiddenUsers(): Set<String> = if (listEntries.users.isEmpty()) hiddenUsers else hiddenUsers - listEntries.users

    /**
     * Whether the account itself hides [userHex], or its spam filter does: what an unblock undoes.
     * Someone only a subscribed mute set hides is not one of them.
     */
    fun isUserHiddenByAccount(userHex: String) = (userHex in hiddenUsers && userHex !in listEntries.users) || userHex in spammers

    /** Whether the account itself muted this thread. */
    fun isThreadMutedByAccount(rootHex: String) = rootHex in mutedThreads && rootHex !in listEntries.threads

    /** Whether the account itself muted [hashtag]. */
    fun isHashtagHiddenByAccount(hashtag: String) = hashtag.lowercase().let { it in hiddenHashtags && it !in listEntries.hashtags }

    /** The threads the account itself muted. */
    fun ownMutedThreads(): Set<String> = if (listEntries.threads.isEmpty()) mutedThreads else mutedThreads - listEntries.threads

    // Asked once per hidden note on screen, and built from the whole sets.
    private val ownOnly by lazy {
        val ownUsers = ownHiddenUsers()
        copy(
            hiddenWordsMatcher = hiddenWordsMatcher.ownWordsOnly,
            hiddenUsersHashCodes = if (ownUsers === hiddenUsers) hiddenUsersHashCodes else ownUsers.mapTo(HashSet()) { it.hashCode() },
            hiddenUsers = ownUsers,
            hiddenHashtags = hiddenHashtags - listEntries.hashtags,
            mutedThreads = ownMutedThreads(),
            listWords = emptySet(),
            listEntries = MuteSetEntries.EMPTY,
        )
    }

    /** What hides without any subscribed mute set. */
    fun withoutLists(): LiveHiddenUsers = ownOnly

    fun isThreadMuted(rootHex: String) = mutedThreads.contains(rootHex)

    fun isHashtagHidden(hashtag: String) = hiddenHashtags.contains(hashtag.lowercase())

    /**
     * The spammers [newer] hides that this does not, when that is all that changed: spam detection
     * growing the transient set, which happens about once a second while a busy feed loads. Null
     * when anything else changed (a mute, a word, a hashtag, a setting) or someone was shown again,
     * since then notes can leave or come back anywhere.
     */
    fun spammersAddedOnly(newer: LiveHiddenUsers): Set<String>? {
        // `===` before `==`: a spam flag keeps every other set's instance (HiddenUsersState), so
        // none of the big ones is walked. `==` still covers equal sets built apart.
        if (!(newer.hiddenUsers === hiddenUsers || newer.hiddenUsers == hiddenUsers) ||
            !(newer.hiddenWords === hiddenWords || newer.hiddenWords == hiddenWords) ||
            !(newer.listWords === listWords || newer.listWords == listWords) ||
            !(newer.hiddenHashtags === hiddenHashtags || newer.hiddenHashtags == hiddenHashtags) ||
            !(newer.mutedThreads === mutedThreads || newer.mutedThreads == mutedThreads) ||
            newer.showSensitiveContent != showSensitiveContent ||
            newer.maxHashtagLimit != maxHashtagLimit ||
            !(newer.pendingDeletedNotes === pendingDeletedNotes || newer.pendingDeletedNotes == pendingDeletedNotes) ||
            !(newer.spammers === spammers || newer.spammers.containsAll(spammers))
        ) {
            return null
        }
        if (newer.spammers === spammers) return emptySet()
        return newer.spammers - spammers
    }

    companion object {
        /** Neutral value that hides nothing — a safe default before any list has loaded. */
        val EMPTY =
            LiveHiddenUsers(
                showSensitiveContent = null,
                hiddenWordsMatcher = HiddenWordsMatcher.EMPTY,
                hiddenUsersHashCodes = emptySet(),
                spammersHashCodes = emptySet(),
            )
    }
}

/**
 * Interface for account operations needed by Note.kt.
 * Abstracts Android-specific Account class for use in commons.
 */
interface IAccount {
    /** How far each relay has been asked for this account's own messages in each channel. */
    val myChannelMessagesCursors: CursorHoldersByKey<Channel>

    /** NIP-47 wallet connect state for payment verification */
    val nip47SignerState: INwcSignerState

    /** Private zaps decryption cache */
    val privateZapsDecryptionCache: IPrivateZapsDecryptionCache

    /** Current user's profile */
    fun userProfile(): User

    /** Whether account has write permissions */
    fun isWriteable(): Boolean

    /** Nostr signer for signing/encrypting events */
    val signer: NostrSigner

    /** Current user's public key */
    val pubKey: String

    /** Content filter settings */
    val showSensitiveContent: Boolean?
    val hiddenWordsMatcher: HiddenWordsMatcher
    val hiddenUsersHashCodes: Set<Int>
    val spammersHashCodes: Set<Int>

    /** Set of followed user pubkeys (for feed ordering/highlighting) */
    fun followingKeySet(): Set<String>

    /**
     * The Web of Trust provider's score for [pubkey] (1..100), or null when it has none or no
     * network is loaded. Lists of people sort on it after follows: the ones you follow, then the
     * highest scores, then everyone else.
     */
    fun trustRankOf(pubkey: String): Int? = null

    fun isHidden(user: User): Boolean

    /** Chatroom list for private DM conversations */
    val chatroomList: ChatroomList

    /** Marmot MLS group chat list */
    val marmotGroupList: MarmotGroupList

    /** Whether a note is acceptable (not hidden, not blocked, etc.) */
    fun isAcceptable(note: Note): Boolean

    /** Send a NIP-04 encrypted direct message */
    suspend fun sendNip04PrivateMessage(eventTemplate: EventTemplate<EncryptedDmEvent>)

    /** Send a NIP-17 gift-wrapped direct message */
    suspend fun sendNip17PrivateMessage(template: EventTemplate<ChatMessageEvent>)

    /** Send a NIP-17 gift-wrapped encrypted file header */
    suspend fun sendNip17EncryptedFile(template: EventTemplate<ChatMessageEncryptedFileHeaderEvent>)

    /** Broadcast pre-created gift wraps (e.g. reactions within group DMs) */
    suspend fun sendGiftWraps(wraps: List<GiftWrapEvent>)
}
