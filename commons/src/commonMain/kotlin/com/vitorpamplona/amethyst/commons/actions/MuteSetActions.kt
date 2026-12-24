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
package com.vitorpamplona.amethyst.commons.actions

import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEditResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetEntries
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordCheck
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetWordRules
import com.vitorpamplona.amethyst.commons.model.nip51Lists.muteSets.MuteSetsLog
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.MuteSetSubscriptionResult
import com.vitorpamplona.amethyst.commons.model.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListDecryptionCache
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.Tag
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.nip51Lists.replaceAll
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.subscribedMuteSetsSet
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable

/**
 * Mute sets ([MuteSetEvent.KIND]) and the subscription list ([SubscribedMuteSetsListEvent.KIND]):
 * each edit takes the signer and the current version, builds the next one by the app's rules, and
 * signs it; the caller sends it. Finding the current version is the caller's job: the app's state
 * classes read the cache and the saved copy, `amy` fetches from the account's relays.
 *
 * The word rules ([MuteSetWordRules]) apply to the words this client adds, never to words a set
 * already holds.
 */
object MuteSetActions {
    /**
     * A new set with [words] run through [MuteSetWordRules.sanitize], under [dTag] when given, else
     * a random one. A blank title signs nothing. Those that name a hashtag, a person or a thread
     * ([MuteSetEntries.parse]) become that entry instead of a word.
     */
    suspend fun create(
        signer: NostrSigner,
        title: String,
        description: String?,
        words: List<String> = emptyList(),
        dTag: String? = null,
    ): MuteSetEditResult<MuteSetEvent> {
        val cleanTitle = cleanTitle(title) ?: return MuteSetEditResult.BlankTitle
        val cleanDescription = description?.trim()
        val entries = mutableListOf<Tag>()
        val plainWords = mutableListOf<String>()
        for (word in words) {
            val entry = MuteSetEntries.parse(word)
            when {
                entry == null -> plainWords.add(word)
                entries.none { it.names(entry.toTagIdOnly()) } -> entries.add(entry.toTagArray())
            }
        }
        val cleanWords = MuteSetWordRules.sanitize(plainWords)
        val template =
            if (dTag == null) {
                MuteSetEvent.build(cleanTitle, cleanDescription, cleanWords) { addAll(entries) }
            } else {
                MuteSetEvent.build(cleanTitle, cleanDescription, cleanWords, dTag) { addAll(entries) }
            }
        return sign(signer, template)
    }

    /**
     * The next version of [current] with this title and description. A null or blank description
     * removes it; asking for the title and description it already has signs nothing.
     */
    suspend fun rename(
        signer: NostrSigner,
        current: MuteSetEvent,
        title: String,
        description: String?,
    ): MuteSetEditResult<MuteSetEvent> {
        val cleanTitle = cleanTitle(title) ?: return MuteSetEditResult.BlankTitle
        val cleanDescription = description?.trim()?.ifEmpty { null }
        if (current.title() == cleanTitle && current.description() == cleanDescription) return MuteSetEditResult.Unchanged
        return sign(signer, MuteSetEvent.updateMetadata(current, cleanTitle, cleanDescription, TimeUtils.nextCreatedAt(current.createdAt)))
    }

    /** The next version of [current] with [word] appended, if [MuteSetWordRules.check] accepts it. A refusal signs nothing. */
    suspend fun addWord(
        signer: NostrSigner,
        current: MuteSetEvent,
        word: String,
    ): MuteSetEditResult<MuteSetEvent> {
        val result = addWords(signer, current, listOf(word))
        return result.event?.let { MuteSetEditResult.Signed(it) } ?: MuteSetEditResult.WordRefused(result.refused.single().second)
    }

    /**
     * What [addWords] did, word by word, in the order asked. [event] is null when no word was
     * accepted. [added] holds each accepted word as the set now holds it (trimmed, lowercased);
     * [refused] each refused one as it was given, with the reason.
     */
    class AddWordsResult(
        val event: MuteSetEvent?,
        val added: List<String>,
        val refused: List<Pair<String, MuteSetWordCheck.Refused>>,
    )

    /**
     * The next version of [current] with each of [words] that [MuteSetWordRules.check] accepts,
     * one version for all of them. Each word is checked against the set as it stands with the
     * words accepted before it, so a repeat within [words] is refused as already there, and the
     * set fills up at [MuteSetWordRules.MAX_WORDS_PER_SET] part way through.
     *
     * A `#hashtag`, a profile or a note ([MuteSetEntries.parse]) is added as that entry (`t`, `p`,
     * `e`) rather than as a word, and is refused only when the set already has it.
     */
    suspend fun addWords(
        signer: NostrSigner,
        current: MuteSetEvent,
        words: List<String>,
    ): AddWordsResult {
        val held = current.words().toMutableList()
        val newTags = mutableListOf<Tag>()
        val added = mutableListOf<String>()
        val refused = mutableListOf<Pair<String, MuteSetWordCheck.Refused>>()
        for (word in words) {
            val entry = MuteSetEntries.parse(word)
            if (entry != null) {
                val id = entry.toTagIdOnly()
                if (current.tags.any { it.names(id) } || newTags.any { it.names(id) }) {
                    refused.add(word to MuteSetWordCheck.AlreadyThere)
                } else {
                    newTags.add(entry.toTagArray())
                    added.add(word.trim())
                }
                continue
            }
            when (val check = MuteSetWordRules.check(held, word)) {
                is MuteSetWordCheck.Accepted -> {
                    held.add(check.word)
                    newTags.add(WordTag.assemble(check.word))
                    added.add(check.word)
                }

                is MuteSetWordCheck.Refused -> {
                    refused.add(word to check)
                }
            }
        }
        if (newTags.isEmpty()) return AddWordsResult(null, added, refused)
        return AddWordsResult(signNextVersion(signer, current, current.tags + newTags), added, refused)
    }

    /**
     * What [text] names in a set. Any text after a `#` counts as its hashtag here: another client may
     * have written one with spaces, which [MuteSetEntries.parse] refuses for a new entry.
     */
    private fun entryId(text: String): Tag? =
        MuteSetEntries.parse(text)?.toTagIdOnly()
            ?: text.takeIf { it.length > 1 && it.startsWith('#') }?.let { HashtagTag.assemble(it.drop(1)) }

    /** Whether this tag is the entry [id], a tag's name and value; a hashtag in any case. */
    private fun Tag.names(id: Tag) = size > 1 && this[0] == id[0] && this[1].equals(id[1], ignoreCase = true)

    /**
     * The next version of [current] without [word], matched exactly as the set holds it, so a word
     * another client wrote with capitals can be removed too.
     */
    suspend fun removeWord(
        signer: NostrSigner,
        current: MuteSetEvent,
        word: String,
    ): MuteSetEditResult<MuteSetEvent> = removeWords(signer, current, listOf(word)).event?.let { MuteSetEditResult.Signed(it) } ?: MuteSetEditResult.Unchanged

    /** What [removeWords] did: [event] is null when the set held none of the words. */
    class RemoveWordsResult(
        val event: MuteSetEvent?,
        val removed: List<String>,
        val missing: List<String>,
    )

    /**
     * [removeWord] for several words, one version for all of them. Each is matched exactly as the
     * set holds it; a `#hashtag`, a profile or a note also names that entry ([MuteSetEntries.parse]).
     */
    suspend fun removeWords(
        signer: NostrSigner,
        current: MuteSetEvent,
        words: List<String>,
    ): RemoveWordsResult {
        val held = current.words().toSet()
        val wordsToRemove = HashSet<String>()
        val entriesToRemove = mutableListOf<Tag>()
        val (removed, missing) =
            words.distinct().partition { word ->
                val isWord = word in held
                if (isWord) wordsToRemove.add(word)
                val entry = entryId(word)?.takeIf { id -> current.tags.any { it.names(id) } }
                if (entry != null) entriesToRemove.add(entry)
                isWord || entry != null
            }
        if (removed.isEmpty()) return RemoveWordsResult(null, removed, missing)
        val next = current.tags.remove { tag -> WordTag.parseId(tag) in wordsToRemove || entriesToRemove.any { tag.names(it) } }
        return RemoveWordsResult(signNextVersion(signer, current, next), removed, missing)
    }

    /** A NIP-09 deletion of [current]: its address (`a`) and that version (`e`). */
    suspend fun delete(
        signer: NostrSigner,
        current: MuteSetEvent,
    ): DeletionRequestEvent = signer.sign(DeletionRequestEvent.build(listOf(current)))

    /**
     * The next version of [list] with a private entry for [address], or a new list holding only
     * that entry when [list] is null. A null [list] must mean the account's relays answered without
     * one: a new list replaces whatever the account has.
     *
     * [list]'s private part is read through [decryption], and the next version's is kept there, so
     * reading it back asks the signer nothing. Already subscribed (publicly or privately) signs
     * nothing. A signer that refuses or times out, decrypting or signing, gives
     * [MuteSetSubscriptionResult.Failed].
     */
    suspend fun subscribe(
        signer: NostrSigner,
        decryption: SubscribedMuteSetsListDecryptionCache,
        list: SubscribedMuteSetsListEvent?,
        address: Address,
        relayHint: NormalizedRelayUrl?,
    ): MuteSetSubscriptionResult {
        require(address.kind == MuteSetEvent.KIND) { "Not a mute set: $address" }
        return signOrFail {
            val muteSet = AddressBookmark(address, relayHint)
            if (list == null) return@signOrFail MuteSetSubscriptionResult.Signed(SubscribedMuteSetsListEvent.create(muteSet, isPrivate = true, signer = signer))

            val privateTags = decryption.privateTagsOrThrow(list)
            if (address in list.subscribedAddresses(privateTags)) return@signOrFail MuteSetSubscriptionResult.AlreadySubscribed

            // What SubscribedMuteSetsListEvent.add does, on the tags already decrypted: with a
            // remote signer each decryption is a round trip or a prompt.
            val nextPrivateTags = privateTags.replaceAll(muteSet.toTagIdOnly(), muteSet.toTagArray())
            val next = SubscribedMuteSetsListEvent.resign(tags = list.tags, privateTags = nextPrivateTags, signer = signer, createdAt = TimeUtils.nextCreatedAt(list.createdAt))
            decryption.remember(next, nextPrivateTags)
            MuteSetSubscriptionResult.Signed(next)
        }
    }

    /**
     * The next version of [list] without any entry, public or private, for [address]. Not
     * subscribed, or no list, signs nothing. [decryption] as in [subscribe].
     */
    suspend fun unsubscribe(
        signer: NostrSigner,
        decryption: SubscribedMuteSetsListDecryptionCache,
        list: SubscribedMuteSetsListEvent?,
        address: Address,
    ): MuteSetSubscriptionResult =
        signOrFail {
            if (list == null) return@signOrFail MuteSetSubscriptionResult.NotSubscribed
            val privateTags = decryption.privateTagsOrThrow(list)
            if (address !in list.subscribedAddresses(privateTags)) return@signOrFail MuteSetSubscriptionResult.NotSubscribed

            // What SubscribedMuteSetsListEvent.remove does, on the tags already decrypted.
            val idOnly = AddressBookmark.assemble(address, null)
            val publicTags = list.tags.remove(idOnly)
            val createdAt = TimeUtils.nextCreatedAt(list.createdAt)
            MuteSetSubscriptionResult.Signed(
                if (list.content.isBlank()) {
                    SubscribedMuteSetsListEvent.resign(content = list.content, tags = publicTags, signer = signer, createdAt = createdAt)
                } else {
                    val nextPrivateTags = privateTags.remove(idOnly)
                    SubscribedMuteSetsListEvent.resign(tags = publicTags, privateTags = nextPrivateTags, signer = signer, createdAt = createdAt).also { decryption.remember(it, nextPrivateTags) }
                },
            )
        }

    private fun cleanTitle(title: String) = title.trim().ifEmpty { null }

    /**
     * [current] with [tags] in place of its own, stamped after it, signed. What quartz's
     * `MuteSetEvent.addWord` and `removeWord` build for one word; quartz has no builder for several.
     */
    private suspend fun signNextVersion(
        signer: NostrSigner,
        current: MuteSetEvent,
        tags: TagArray,
    ): MuteSetEvent = signer.sign(EventTemplate<MuteSetEvent>(TimeUtils.nextCreatedAt(current.createdAt), MuteSetEvent.KIND, tags, current.content))

    private suspend fun <T : Event> sign(
        signer: NostrSigner,
        template: EventTemplate<T>,
    ) = MuteSetEditResult.Signed(signer.sign(template))

    private fun SubscribedMuteSetsListEvent.subscribedAddresses(privateTags: TagArray): Set<Address> = tags.subscribedMuteSetsSet() + privateTags.subscribedMuteSetsSet()

    // A refusal or a timeout from a NIP-46 or NIP-55 signer, while decrypting the list or signing
    // the next version, reaches the caller as a result, logged here once: nothing was signed, so
    // nothing is sent. Cancellation is rethrown, never logged.
    private suspend inline fun signOrFail(edit: () -> MuteSetSubscriptionResult): MuteSetSubscriptionResult =
        runCatchingCancellable(edit).getOrElse {
            MuteSetsLog.failure("Subscription list edit not signed: the signer could not decrypt the list or sign the next version", it)
            MuteSetSubscriptionResult.Failed(it)
        }
}
