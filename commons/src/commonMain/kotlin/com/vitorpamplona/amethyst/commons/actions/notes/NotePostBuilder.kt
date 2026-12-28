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
package com.vitorpamplona.amethyst.commons.actions.notes

import com.vitorpamplona.amethyst.commons.actions.ReplyActions
import com.vitorpamplona.amethyst.commons.model.Dao
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.EventCache
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.model.composer.messageTags
import com.vitorpamplona.amethyst.commons.model.composer.pTagsWithHints
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.experimental.zapPolls.closedAt
import com.vitorpamplona.quartz.experimental.zapPolls.consensusThreshold
import com.vitorpamplona.quartz.experimental.zapPolls.maxAmount
import com.vitorpamplona.quartz.experimental.zapPolls.minAmount
import com.vitorpamplona.quartz.experimental.zapPolls.tags.PollOptionTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtags
import com.vitorpamplona.quartz.nip01Core.tags.people.pTags
import com.vitorpamplona.quartz.nip10Notes.BaseThreadedEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip10Notes.content.findHashtags
import com.vitorpamplona.quartz.nip10Notes.content.findNostrUris
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip10Notes.tags.MarkedETag
import com.vitorpamplona.quartz.nip10Notes.tags.markedETags
import com.vitorpamplona.quartz.nip10Notes.tags.notify
import com.vitorpamplona.quartz.nip10Notes.tags.prepareETagsAsReplyTo
import com.vitorpamplona.quartz.nip14Subject.SubjectTag
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip18Reposts.quotes.quotes
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip22Comments.notify
import com.vitorpamplona.quartz.nip29RelayGroups.groupId
import com.vitorpamplona.quartz.nip29RelayGroups.hTag
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.previous
import com.vitorpamplona.quartz.nip30CustomEmoji.EmojiUrlTag
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip36SensitiveContent.isSensitiveOrNSFW
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplits
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiser
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiserAmount
import com.vitorpamplona.quartz.nip7DThreads.ThreadEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.poll.tags.OptionTag
import com.vitorpamplona.quartz.nip88Polls.poll.tags.PollType
import com.vitorpamplona.quartz.nip92IMeta.IMetaTag
import com.vitorpamplona.quartz.nip92IMeta.imetas

/** Signs a template of any kind ([NotePostBuilder.build] returns one whose kind depends on the options). */
suspend fun NostrSigner.signTemplate(template: EventTemplate<out Event>): Event = sign(template.createdAt, template.kind, template.tags, template.content)

/** Which kind a reply is written as. */
enum class ReplyForm {
    /** What the app picks: [ReplyActions.repliesAsComment], or a comment when [NotePostOptions.asComment] says so. */
    AUTO,

    /** A NIP-22 comment (kind 1111), whatever the parent is. */
    COMMENT,

    /** A NIP-10 kind 1, which only answers another kind 1. */
    REPLY,
}

/** One poll option as written: its NIP-88 id and its text (before tagging). */
class NotePollOption(
    val code: String,
    val label: String,
)

/** The poll a note post carries, if it is one. */
sealed interface NotePoll {
    val options: List<NotePollOption>
    val closesAt: Long?

    /** NIP-88 kind 1068: [relays] are where responses are read (the author's outbox). */
    class Choice(
        override val options: List<NotePollOption>,
        override val closesAt: Long?,
        val relays: List<NormalizedRelayUrl>,
        val type: PollType = PollType.SINGLE_CHOICE,
    ) : NotePoll

    /** The zap poll, kind 6969. [consensusThreshold] is a fraction (0.0 – 1.0). */
    class Zap(
        override val options: List<NotePollOption>,
        override val closesAt: Long?,
        val minAmount: Long? = null,
        val maxAmount: Long? = null,
        val consensusThreshold: Double? = null,
    ) : NotePoll
}

/**
 * Everything the note composer collects for one post. The composer fills it from its fields;
 * amy fills it from flags. Null or empty means "not asked for".
 *
 * [message] is the text as typed (media markers stripped, trimmed): the builder runs the
 * composer's [NewMessageTagger] over it. [audience] are the users to notify (the Notify chips
 * without the muted ones; for a reply, the thread members, [threadMembers]); [threadNotes] are the
 * notes the reply chain names (the parent and what it replies to).
 */
data class NotePostOptions(
    val message: String,
    val audience: List<User>? = null,
    val threadNotes: List<Note>? = null,
    val replyingTo: Note? = null,
    val forkedFrom: Note? = null,
    /** A private note stays a kind 1 (only a kind 1 is gift-wrapped), even where a public reply would be a comment. */
    val privateNote: Boolean = false,
    /** NIP-14 subject; blank is none. For a [groupThreadId] post, its required title. */
    val subject: String? = null,
    val geohash: String? = null,
    val zapRaiser: Long? = null,
    val zapSplits: List<ZapSplitSetup>? = null,
    val contentWarning: String? = null,
    val expiration: Long? = null,
    /** The event's time, for a post dated by hand; now without it. */
    val createdAt: Long? = null,
    /** Uploaded files' `imeta`; those whose URL the text carries go on the event. */
    val attachments: List<IMetaTag> = emptyList(),
    val poll: NotePoll? = null,
    /** A NIP-29 kind-11 thread in this group (the composer's group-thread mode). */
    val groupThreadId: String? = null,
    /**
     * Reply with a NIP-22 comment whatever [replyingTo] is. Without it only the replies
     * [ReplyActions.repliesAsComment] picks are comments; [ReplyActions.replyOptions] sets it for
     * every parent that is not a kind 1.
     */
    val asComment: Boolean = false,
    /** A choice made by hand, over [asComment] and the app's own rule. */
    val replyForm: ReplyForm = ReplyForm.AUTO,
    /** People to notify besides those the text cites and the thread's: a `p` tag each, in every kind. */
    val mentions: List<User> = emptyList(),
    /** Tags to add as they are, except one whose name and value the event already has. */
    val extraTags: List<Array<String>> = emptyList(),
    /** For a [groupThreadId] post, the group's recent events it names (`previous`: RelayGroupChannel.previousEventRefs). */
    val groupPrevious: List<String> = emptyList(),
)

/**
 * The note composer's event templates — kind 1 (post, reply, fork), NIP-22 kind 1111 (a reply
 * to an Amethyst thread root), NIP-88 polls, zap polls and NIP-29 kind-11 group threads —
 * built from [NotePostOptions] over an [EventCache]. `ShortNotePostViewModel` and amy's
 * `notes post/reply/quote` both call [build], so the two put the same tags on the wire.
 *
 * Reply rules, one copy:
 *  * **p tags**: every [threadMembers] member (the parent's p tags and the authors up the
 *    chain) plus everyone the text cites, with a relay hint from [cache] when the tag has none.
 *  * **e tags**: NIP-10 marked root/reply (or fork), each author and relay hint repaired from
 *    what [cache] knows about the note ([repairReplyTags]).
 *  * **h tag**: a reply to NIP-29 group content carries the group's `h`, so it stays in the
 *    group (the planner then routes it to the host), as reactions and comments do.
 *
 * [dao] resolves cited users and notes (the app passes its account view model, which reads
 * `LocalCache`); [emojiTags] resolves `:shortcode:`s against the account's emoji packs.
 */
class NotePostBuilder(
    private val cache: EventCache,
    private val dao: Dao = cache,
    private val emojiTags: (String) -> List<EmojiUrlTag> = { emptyList() },
) {
    /**
     * The template for [options], or null when it can't be built (a poll without options, a reply to a
     * note not loaded). A private key typed into any of its fields stays, for the signer to refuse ([com.vitorpamplona.amethyst.commons.model.SecretKeyGuardSigner]).
     */
    suspend fun build(options: NotePostOptions): EventTemplate<out Event>? = buildNow(options)?.let { finish(it, options) }

    private suspend fun buildNow(options: NotePostOptions): EventTemplate<out Event>? {
        val tagger = NewMessageTagger(options.message, options.audience, options.threadNotes, dao)
        tagger.run()

        val emojis = emojiTags(tagger.message)
        val urls = findURLs(tagger.message).toSet()
        val usedAttachments = options.attachments.filter { it.url in urls }

        val groupThread = options.groupThreadId
        val poll = options.poll
        return if (groupThread != null) {
            // NIP-29 kind-11 group thread. The title is the required subject field (no first-line
            // fallback); the body is the full message. Scoped to the group by `h`; the host relay
            // authorizes the write.
            ThreadEvent.build(tagger.message, options.subject.orEmpty()) {
                hTag(groupThread)
                previous(options.groupPrevious)
                // `p` mentions for everyone cited in the body, so a named member is notified and the
                // `nostr:` reference resolves — matching the poll branches below.
                pTags(tagger.directMentionsUsers.map { it.toPTag() })

                messageTags(tagger.message)

                options.geohash?.let { geohash(it) }
                options.contentWarning?.let { contentWarning(it) }
                options.expiration?.let { expiration(it) }

                emojis(emojis)
                imetas(usedAttachments)
            }
        } else if (poll is NotePoll.Choice) {
            val tagged = tagOptions(poll.options)
            if (tagged.isEmpty()) return null

            PollEvent.build(tagger.message, tagged.map { OptionTag(it.code, it.tagger.message) }, poll.closesAt, poll.relays, poll.type) {
                pTags(pollMentions(tagger, tagged).map { it.toPTag() })
                quotes(pollQuotes(tagger, tagged))
                hashtags(findHashtags(tagger.message))

                // Quartz's subject() builder takes only text notes; the tag itself fits any kind.
                options.subject?.takeIf { it.isNotBlank() }?.let { addUnique(SubjectTag.assemble(it)) }

                options.geohash?.let { geohash(it) }
                options.zapRaiser?.let { zapraiser(it) }
                options.zapSplits?.let { zapSplits(it) }
                options.contentWarning?.let { contentWarning(it) }
                options.expiration?.let { expiration(it) }

                emojis(pollEmojis(emojis, tagged))
                imetas(usedAttachments)
            }
        } else if (poll is NotePoll.Zap) {
            val tagged = tagOptions(poll.options)
            if (tagged.isEmpty()) return null

            ZapPollEvent.build(tagger.message, tagged.mapIndexed { index, option -> PollOptionTag(index, option.tagger.message) }) {
                poll.closesAt?.let { closedAt(it) }
                poll.minAmount?.let { minAmount(it) }
                poll.maxAmount?.let { maxAmount(it) }
                poll.consensusThreshold?.let { consensusThreshold(it) }

                pTags(pollMentions(tagger, tagged).map { it.toPTag() })
                quotes(pollQuotes(tagger, tagged))
                hashtags(findHashtags(tagger.message))

                // Quartz's subject() builder takes only text notes; the tag itself fits any kind.
                options.subject?.takeIf { it.isNotBlank() }?.let { addUnique(SubjectTag.assemble(it)) }

                options.geohash?.let { geohash(it) }
                options.zapRaiser?.let { zapraiser(it) }
                options.zapSplits?.let { zapSplits(it) }
                options.contentWarning?.let { contentWarning(it) }
                options.expiration?.let { expiration(it) }

                emojis(pollEmojis(emojis, tagged))
                imetas(usedAttachments)
            }
        } else if (repliesAsComment(options)) {
            // NIP-22: replies to a brand-new Amethyst kind-1 thread root are kind 1111 comments.
            val eventHint = options.replyingTo?.toEventHint<Event>() ?: return null

            CommentEvent.replyBuilder(tagger.message, eventHint) {
                eventHint.event.groupId()?.let { hTag(it) }
                // replyBuilder already writes the parent's author as the reply `p`.
                tagger
                    .pTagsWithHints(cache.relayHints)
                    ?.filter { it.pubKey != eventHint.event.pubKey }
                    ?.ifEmpty { null }
                    ?.let { notify(it) }

                messageTags(tagger.message)

                options.geohash?.let { geohash(it) }
                options.zapRaiser?.let { zapraiser(it) }
                options.zapSplits?.let { zapSplits(it) }
                options.contentWarning?.let { contentWarning(it) }
                options.expiration?.let { expiration(it) }

                emojis(emojis)
                imetas(usedAttachments)
            }
        } else {
            TextNoteEvent.build(tagger.message) {
                val replyingTo = options.replyingTo?.toEventHint<TextNoteEvent>()
                val forkingFrom = options.forkedFrom?.toEventHint<TextNoteEvent>()

                if (replyingTo != null || forkingFrom != null) {
                    val tags = prepareETagsAsReplyTo(replyingTo, forkingFrom)
                    repairReplyTags(tags)
                    markedETags(tags)
                }
                // A reply in a NIP-29 group stays in the group (and on its host relay).
                replyingTo?.event?.groupId()?.let { hTag(it) }

                tagger.pTagsWithHints(cache.relayHints)?.let { notify(it) }

                messageTags(tagger.message)

                options.subject?.takeIf { it.isNotBlank() }?.let { subject(it) }

                options.geohash?.let { geohash(it) }
                options.zapRaiser?.let { zapraiser(it) }
                options.zapSplits?.let { zapSplits(it) }
                options.contentWarning?.let { contentWarning(it) }
                options.expiration?.let { expiration(it) }

                emojis(emojis)
                imetas(usedAttachments)
            }
        }
    }

    /**
     * Fixes the author and relay hint of each reply e-tag from what the cache knows about that
     * note: clients write stale hints and leave authors out, and the cache has seen the note.
     */
    fun repairReplyTags(tags: List<MarkedETag>) {
        tags.forEach {
            val note = cache.getNoteIfExists(it.eventId)
            val ourAuthor = note?.author?.pubkeyHex
            val ourHint = note?.relayHintUrl()
            if (it.author.isNullOrBlank()) {
                it.author = ourAuthor
            } else if (ourAuthor != null && it.author != ourAuthor) {
                it.author = ourAuthor
            }
            if (ourHint != null && it.relay != ourHint) it.relay = ourHint
        }
    }

    private fun repliesAsComment(options: NotePostOptions): Boolean {
        if (options.privateNote || options.forkedFrom != null) return false
        val parent = options.replyingTo?.event ?: return false
        return when (options.replyForm) {
            ReplyForm.AUTO -> {
                options.asComment || ReplyActions.repliesAsComment(parent)
            }

            ReplyForm.COMMENT -> {
                true
            }

            ReplyForm.REPLY -> {
                require(parent is TextNoteEvent) { "a kind ${parent.kind} is answered with a comment: only a kind 1 takes a kind-1 reply" }
                false
            }
        }
    }

    private class TaggedOption(
        val code: String,
        val tagger: NewMessageTagger,
    )

    /** Each option's text through the same tagger as the message: `@` mentions become `nostr:` references. */
    private suspend fun tagOptions(options: List<NotePollOption>) = options.map { TaggedOption(it.code, NewMessageTagger(it.label, dao = dao).also { t -> t.run() }) }

    /** Everyone the question or an option mentions, so the poll notifies them and renders their names. */
    private fun pollMentions(
        tagger: NewMessageTagger,
        options: List<TaggedOption>,
    ): Set<User> = tagger.directMentionsUsers + options.flatMap { it.tagger.directMentionsUsers }

    /** The notes the question or an option cites, so readers can fetch and show them. */
    private fun pollQuotes(
        tagger: NewMessageTagger,
        options: List<TaggedOption>,
    ) = (findNostrUris(tagger.message) + options.flatMap { findNostrUris(it.tagger.message) }).distinct()

    /** The custom emojis of the question and of every option: the card draws an option's `:code:` from these tags. */
    private fun pollEmojis(
        messageEmojis: List<EmojiUrlTag>,
        options: List<TaggedOption>,
    ): List<EmojiUrlTag> = (messageEmojis + options.flatMap { emojiTags(it.tagger.message) }).distinctBy { it.code }

    companion object {
        /** A finished [template] of any kind, with what [options] adds to it: the people to notify, then the extra tags, and its time. */
        fun <T : Event> finish(
            template: EventTemplate<T>,
            options: NotePostOptions,
        ): EventTemplate<T> {
            val present = template.tags.mapTo(HashSet()) { it.take(2) }
            val people = options.mentions.map { it.toPTag().toTagArray() }
            val added = (people + options.extraTags).filter { it.isNotEmpty() && present.add(it.take(2)) }
            if (added.isEmpty() && options.createdAt == null) return template
            return EventTemplate(options.createdAt ?: template.createdAt, template.kind, template.tags + added, template.content)
        }

        /**
         * Who a reply to [replyNote] notifies: whoever the parent already p-tags, plus the author
         * of every note in the reply chain ([threadNotes]) and of the parent. The composer shows
         * each as a Notify chip; amy notifies all of them.
         */
        fun threadMembers(
            replyNote: Note,
            threadNotes: List<Note>?,
            dao: Dao,
        ): List<User> {
            val mentions =
                (replyNote.event as? TextNoteEvent)
                    ?.mentions()
                    ?.map { dao.getOrCreateUser(it.pubKey) }
                    ?: emptyList()
            val authors = threadNotes?.mapNotNull { it.author } ?: emptyList()
            return (mentions + authors + listOfNotNull(replyNote.author)).distinct()
        }

        /**
         * The zap splits a quote of a note by [quotedAuthor] starts with: 90% to the quoted
         * author, 10% to [me], each with their best relay hint. Null when quoting yourself or a
         * note whose author is unknown. The composer pre-fills its split editor with these; amy
         * uses them unless `--zap-split` says otherwise. Without [me] (an anonymous post, which these
         * shares would sign) all of it goes to the quoted author.
         */
        fun quoteZapSplits(
            quotedAuthor: User?,
            me: User?,
        ): List<ZapSplitSetup>? {
            if (quotedAuthor == null || quotedAuthor.pubkeyHex == me?.pubkeyHex) return null
            if (me == null) return listOf(ZapSplitSetup(quotedAuthor.pubkeyHex, quotedAuthor.bestRelayHint(), 1.0))
            return listOf(
                ZapSplitSetup(quotedAuthor.pubkeyHex, quotedAuthor.bestRelayHint(), QUOTED_AUTHOR_SHARE),
                ZapSplitSetup(me.pubkeyHex, me.bestRelayHint(), QUOTER_SHARE),
            )
        }

        /**
         * What the composer starts from when it opens as a fork of [forked] with [message] typed:
         * the original's author notified, its sensitive-content mark and zapraiser kept, and its
         * zap splits, or without any 80% to its author and 20% to [me], all of it to its author
         * without [me] (an anonymous fork).
         */
        fun forkOptions(
            forked: Note,
            message: String,
            me: User?,
        ): NotePostOptions {
            val event = forked.event
            val author = forked.author
            val shares = event?.zapSplitSetup()?.filterIsInstance<ZapSplitSetup>().orEmpty()
            val total = shares.sumOf { it.weight }
            val splits =
                if (shares.isNotEmpty() && total > 0) {
                    shares.map { ZapSplitSetup(it.pubKeyHex, it.relay, it.weight / total) }
                } else if (author != null && me == null) {
                    listOf(ZapSplitSetup(author.pubkeyHex, author.bestRelayHint(), 1.0))
                } else if (author != null && me != null && author.pubkeyHex != me.pubkeyHex) {
                    listOf(
                        ZapSplitSetup(author.pubkeyHex, author.bestRelayHint(), FORKED_AUTHOR_SHARE),
                        ZapSplitSetup(me.pubkeyHex, me.bestRelayHint(), FORKER_SHARE),
                    )
                } else {
                    null
                }
            return NotePostOptions(
                message = message,
                audience = listOfNotNull(author),
                forkedFrom = forked,
                contentWarning = if (event?.isSensitiveOrNSFW() == true) "" else null,
                zapRaiser = event?.zapraiserAmount(),
                zapSplits = splits,
            )
        }

        /** The original author's share of a fork's zaps ([forkOptions]). */
        const val FORKED_AUTHOR_SHARE = 0.8
        private const val FORKER_SHARE = 0.2

        /** The quoted author's share of a quote's zaps ([quoteZapSplits]). */
        const val QUOTED_AUTHOR_SHARE = 0.9

        /** The quoter's share of a quote's zaps ([quoteZapSplits]). */
        const val QUOTER_SHARE = 0.1

        /** The notes a reply to [replyNote] names: what a threaded parent replies to, then the parent. */
        fun threadNotes(replyNote: Note): List<Note> =
            if (replyNote.event is BaseThreadedEvent) {
                (replyNote.replyTo ?: emptyList()).plus(replyNote)
            } else {
                listOf(replyNote)
            }
    }
}
