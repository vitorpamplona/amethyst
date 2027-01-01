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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip99Classifieds

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.drawing.RenderedDrawing
import com.vitorpamplona.amethyst.commons.model.Account
import com.vitorpamplona.amethyst.commons.model.AddressableNote
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.composer.DraftTagState
import com.vitorpamplona.amethyst.commons.model.composer.IExpiration
import com.vitorpamplona.amethyst.commons.model.composer.IZapRaiser
import com.vitorpamplona.amethyst.commons.model.composer.NewMessageTagger
import com.vitorpamplona.amethyst.commons.model.composer.PreviewState
import com.vitorpamplona.amethyst.commons.model.composer.SplitBuilder
import com.vitorpamplona.amethyst.commons.model.composer.toZapSplitSetup
import com.vitorpamplona.amethyst.commons.model.location.DeviceLocation
import com.vitorpamplona.amethyst.commons.model.location.LocationResult
import com.vitorpamplona.amethyst.commons.model.mediaServers.ServerName
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.EmojiPackState
import com.vitorpamplona.amethyst.commons.model.nip30CustomEmojis.EmojiSuggestionState
import com.vitorpamplona.amethyst.commons.model.refuseSecretKey
import com.vitorpamplona.amethyst.commons.nip99Classifieds.actions.ClassifiedTemplates
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.DescriptionExtras
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.EditBase
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingForm
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ListingPlanner
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishResult
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.PublishedListing
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.SellerActions
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopCatalog
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.ShopSnapshot
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantMatrix
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantOption
import com.vitorpamplona.amethyst.commons.nip99Classifieds.sell.VariantRow
import com.vitorpamplona.amethyst.commons.service.upload.MediaUploadTracker
import com.vitorpamplona.amethyst.commons.service.upload.SuspendableConfirmation
import com.vitorpamplona.amethyst.commons.service.uploads.MediaUploadOptions
import com.vitorpamplona.amethyst.commons.service.uploads.MultiOrchestrator
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMediaProcessing
import com.vitorpamplona.amethyst.commons.service.uploads.UploadOrchestrator
import com.vitorpamplona.amethyst.commons.ui.note.creators.location.ILocationGrabber
import com.vitorpamplona.amethyst.commons.ui.note.creators.messagefield.IMessageField
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.IComposerMediaTools
import com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar.IComposerPostOptions
import com.vitorpamplona.amethyst.commons.ui.note.creators.userSuggestions.UserSuggestionState
import com.vitorpamplona.amethyst.commons.ui.note.creators.zapsplits.IZapField
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.privateDM.send.IMetaAttachments
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.home.UserSuggestionAnchor
import com.vitorpamplona.amethyst.commons.ui.text.currentWord
import com.vitorpamplona.amethyst.commons.ui.text.insertUrlAtCursor
import com.vitorpamplona.amethyst.commons.ui.text.onUiThread
import com.vitorpamplona.amethyst.commons.ui.text.replaceCurrentWord
import com.vitorpamplona.amethyst.commons.ui.uploads.uploadDrawing
import com.vitorpamplona.amethyst.commons.util.IO
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.geohash.geohash
import com.vitorpamplona.quartz.nip01Core.tags.geohash.getGeoHash
import com.vitorpamplona.quartz.nip10Notes.content.findURLs
import com.vitorpamplona.quartz.nip30CustomEmoji.emojis
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarning
import com.vitorpamplona.quartz.nip36SensitiveContent.contentWarningReason
import com.vitorpamplona.quartz.nip36SensitiveContent.isSensitive
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip40Expiration.expiration
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplits
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiser
import com.vitorpamplona.quartz.nip57Zaps.zapraiser.zapraiserAmount
import com.vitorpamplona.quartz.nip92IMeta.imetas
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.ProductImageMeta
import com.vitorpamplona.quartz.nip99Classifieds.tags.ProductType
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Stable
open class NewProductViewModel :
    ViewModel(),
    ILocationGrabber,
    IMessageField,
    IComposerMediaTools,
    IComposerPostOptions,
    IZapField,
    IZapRaiser,
    IExpiration {
    val draftTag = DraftTagState()

    // Strong reference to the live cache note for the current draft tag (derived from the
    // versions flow below), so LocalCache cannot weakly collect it before a deletion needs it.
    var draftNote: AddressableNote? = null
        private set

    override lateinit var accountViewModel: AccountViewModel
    lateinit var account: Account

    init {
        viewModelScope.launch(Dispatchers.IO) {
            draftTag.versions.collectLatest {
                // don't save the first
                if (it > 0) {
                    draftNote = account.getOrCreateDraftNote(draftTag.current)
                    accountViewModel.launchSigner {
                        sendDraftSync()
                    }
                }
            }
        }
    }

    /** Every field of the listing but its description, which is [message]. */
    var form by mutableStateOf(ListingForm())
        private set

    /** What is being edited, as it was opened; null for a new product. */
    private var published: PublishedListing? = null

    /** What the edit was started from, which its draft keeps. */
    private var editBase: EditBase? = null

    /** The screen as it was filled: what the seller didn't change is neither saved nor drafted. */
    private var filledWith: Snapshot? = null

    private var extrasChanged = false

    var isEditing by mutableStateOf(false)
        private set

    /** Waiting for the relays: an edit needs the product's variations before it can change them. */
    var isLoading by mutableStateOf(false)
        private set

    /** The listing to edit wasn't found: saving would write a second one over it. */
    var isMissing by mutableStateOf(false)
        private set

    /** No relay answered: the listing here may be old, or miss variations, and saving would undo them. */
    var isOffline by mutableStateOf(false)
        private set

    /** The listing is not what this draft was started from: saving puts the draft over newer changes. */
    var hasChangedSince by mutableStateOf(false)
        private set

    var isPublishing by mutableStateOf(false)
        private set

    private class Snapshot(
        val form: ListingForm,
        val message: String,
        val extras: List<Any?>,
    )

    val iMetaDescription = IMetaAttachments()

    override val message = TextFieldState()

    val urlPreviews = PreviewState()

    override val mediaUploadTracker = MediaUploadTracker()
    val isUploadingImage: Boolean get() = mediaUploadTracker.isUploadingImage
    val isUploadingFile: Boolean get() = mediaUploadTracker.isUploadingFile

    var userSuggestions: UserSuggestionState? = null
    var userSuggestionsMainMessage: UserSuggestionAnchor? = null

    var emojiSuggestions: EmojiSuggestionState? = null

    // Images and Videos
    var multiOrchestrator by mutableStateOf<MultiOrchestrator?>(null)

    // Stripping failure dialog
    val strippingFailureConfirmation = SuspendableConfirmation()

    // Classifieds
    fun edit(change: ListingForm.() -> ListingForm) {
        val next = form.change()
        if (next == form) return
        form = next
        draftTag.newVersion()
    }

    /** The last change to the options was refused: it made more combinations than one product takes. */
    var hasTooManyVariants by mutableStateOf(false)
        private set

    /** Rows taken out of the form, so a value typed again is the same listing. */
    private var droppedRows: List<VariantRow> = emptyList()

    fun editOptions(options: List<VariantOption>) {
        if (options.isEmpty()) {
            hasTooManyVariants = false
            droppedRows = droppedRows + form.variants
            edit { copy(options = emptyList(), variants = emptyList()) }
            return
        }
        val now = VariantMatrix.change(form.options, options, form.variants, droppedRows)
        hasTooManyVariants = now == null
        if (now == null) return
        droppedRows = now.dropped
        edit { copy(options = options, variants = now.rows) }
    }

    /** One combination the seller doesn't have. */
    fun removeVariant(row: VariantRow) {
        droppedRows = droppedRows + row
        edit { copy(variants = variants.filter { it.dTag != row.dTag }) }
    }

    fun editVariant(
        dTag: String,
        change: VariantRow.() -> VariantRow,
    ) = edit { copy(variants = variants.map { if (it.dTag == dTag) it.change() else it }) }

    private fun addPicture(picture: ProductImageMeta) = edit { copy(pictures = (pictures + picture).distinctBy { it.url }) }

    // Invoices
    override var canAddInvoice by mutableStateOf(false)
    override var wantsInvoice by mutableStateOf(false)

    override var wantsSecretEmoji by mutableStateOf(false)

    // Forward Zap to
    override var wantsForwardZapTo by mutableStateOf(false)
    override var forwardZapTo = mutableStateOf<SplitBuilder<User>>(SplitBuilder())
    override val forwardZapToEditting = TextFieldState()

    // NSFW, Sensitive
    override var wantsToMarkAsSensitive by mutableStateOf(false)
    override var contentWarningDescription by mutableStateOf("")

    // Expiration Date (NIP-40)
    override var wantsExpirationDate by mutableStateOf(false)
    override var expirationDate by mutableLongStateOf(TimeUtils.oneDayAhead())

    // GeoHash
    override var wantsToAddGeoHash by mutableStateOf(false)
    override var pickedGeoHash by mutableStateOf<String?>(null)
    var location: StateFlow<LocationResult>? = null

    // ZapRaiser
    override var canAddZapRaiser by mutableStateOf(false)
    override var wantsZapRaiser by mutableStateOf(false)
    override val zapRaiserAmount = mutableStateOf<Long?>(null)

    var relayList by mutableStateOf<ImmutableList<NormalizedRelayUrl>?>(null)

    override fun lnAddress(): String? = account.userProfile().lnAddress()

    override fun hasLnAddress(): Boolean = account.userProfile().lnAddress() != null

    fun user(): User = account.userProfile()

    open fun init(accountVM: AccountViewModel) {
        this.accountViewModel = accountVM
        this.account = accountVM.account
        this.canAddInvoice = hasLnAddress()
        this.canAddZapRaiser = hasLnAddress()

        this.userSuggestions?.reset()
        this.userSuggestions = UserSuggestionState(accountVM.account, accountVM.nip05ClientBuilder())

        this.emojiSuggestions?.reset()
        this.emojiSuggestions = EmojiSuggestionState(accountVM.account.emoji)
    }

    private var isStarted = false

    /**
     * Fills the form with what the screen was opened with. Only once: a screen opened over this one
     * (a new shipping option) runs its effects again when it closes, over what was typed since.
     * False when it was filled already.
     */
    fun start(
        draft: Note?,
        quoted: Note?,
        text: String?,
    ): Boolean {
        if (isStarted) return false
        isStarted = true
        draft?.let { editFromDraft(it) }
        quoted?.let { quote(it) }
        text?.ifBlank { null }?.let {
            message.setTextAndPlaceCursorAtEnd(it)
            onMessageChanged()
        }
        return true
    }

    fun editFromDraft(draft: Note) {
        val noteEvent = draft.event
        val noteAuthor = draft.author

        if (noteEvent is DraftWrapEvent && noteAuthor != null) {
            viewModelScope.launch(Dispatchers.IO) {
                accountViewModel.createTempDraftNote(noteEvent)?.let { innerNote ->
                    val oldTag = (draft.event as? AddressableEvent)?.dTag()
                    if (oldTag != null) {
                        draftTag.set(oldTag)
                        draftNote = account.getOrCreateDraftNote(oldTag)
                    }
                    loadFromDraft(innerNote)
                }
            }
        }
    }

    open fun quote(quote: Note) {
        val accountViewModel = accountViewModel

        message.setTextAndPlaceCursorAtEnd(message.text.toString() + "\nnostr:${quote.toNEvent()}")

        quote.author?.let { quotedUser ->
            if (quotedUser.pubkeyHex != accountViewModel.userProfile().pubkeyHex) {
                if (forwardZapTo.value.items.none { it.key.pubkeyHex == quotedUser.pubkeyHex }) {
                    forwardZapTo.value.addItem(quotedUser)
                }
                if (forwardZapTo.value.items.none { it.key.pubkeyHex == accountViewModel.userProfile().pubkeyHex }) {
                    forwardZapTo.value.addItem(accountViewModel.userProfile())
                }

                val pos = forwardZapTo.value.items.indexOfFirst { it.key.pubkeyHex == quotedUser.pubkeyHex }
                forwardZapTo.value.updatePercentage(pos, 0.9f)
            }
        }

        if (!forwardZapTo.value.items.isEmpty()) {
            wantsForwardZapTo = true
        }

        urlPreviews.update(message.text.toString())
    }

    private suspend fun loadFromDraft(draft: Note) {
        val draftEvent = draft.event as? ClassifiedsEvent ?: return
        val base = EditBase.of(draftEvent)
        val filled = ListingForm.of(draftEvent)
        onUiThread {
            if (base != null) {
                isEditing = true
                // The draft's options may differ from the listing's: publishing writes them all.
                extrasChanged = true
                reload = { resumeDraft(filled.dTag, base) }
            }
            fill(draftEvent, filled)
        }
        if (base != null) resumeDraft(filled.dTag, base)
    }

    /** Finds what the draft of an edit changes. Until the relays answered, it can't be published. */
    private suspend fun resumeDraft(
        dTag: String,
        base: EditBase,
    ) {
        onUiThread { isLoading = true }
        val found = find(Address(ClassifiedsEvent.KIND, account.signer.pubKey, dTag))
        onUiThread {
            isLoading = false
            isOffline = found.isOffline
            isMissing = found.listing == null && !found.isOffline
            val listing = found.listing?.takeUnless { found.isOffline } ?: return@onUiThread
            published = listing
            hasChangedSince = base.isOutdated(listing)
            editBase = base.including(listing)
            form = base.withAdded(form, listing)
        }
    }

    /**
     * Opens the seller's own listing at [address], or a copy of it as a new product. One the cache
     * holds shows at once, unless it is sold in variations; the relays are asked either way, since
     * a save goes over the newest version.
     */
    fun open(
        address: Address,
        duplicate: Boolean,
    ) {
        if (published != null || isLoading || filledWith != null) return
        isEditing = !duplicate
        isLoading = true
        reload = { openNow(address, duplicate) }
        tryAgain()
    }

    private suspend fun openNow(
        address: Address,
        duplicate: Boolean,
    ) {
        onUiThread { isLoading = true }
        ShopCatalog
            .listing(address)
            ?.takeIf { it.productType()?.type != ProductType.VARIABLE }
            ?.let { held -> onUiThread { if (filledWith == null) show(publishedAs(held), duplicate) } }
        val found = find(address)
        onUiThread {
            isLoading = false
            isOffline = found.isOffline
            isMissing = found.listing == null && !found.isOffline
            if (found.listing != null && (filledWith == null || !hasChanges())) {
                show(found.listing, duplicate)
            } else if (!found.isOffline && published != null) {
                // The seller is typing already: their changes go over what the relays have.
                published?.let { opened ->
                    val now = opened.over(found.listing)
                    form = EditBase.of(opened).withAdded(form, now)
                    published = now
                    editBase = EditBase.of(now)
                }
            }
        }
    }

    private fun show(
        found: PublishedListing,
        duplicate: Boolean,
    ) {
        published = found.takeIf { !duplicate }
        editBase = published?.let { EditBase.of(it) }
        fill(found.event, if (duplicate) SellerActions.duplicate(found) else found.form)
    }

    private var reload: (suspend () -> Unit)? = null

    /** Asks the relays again for the listing being edited. */
    fun tryAgain() {
        val again = reload ?: return
        viewModelScope.launch(Dispatchers.IO) { again() }
    }

    private class Found(
        val listing: PublishedListing?,
        val isOffline: Boolean,
    )

    /** Asks the account's relays what it sells; null when none answered. */
    internal var askRelays: suspend () -> ShopSnapshot? = { ShopCatalog.fetch(account) }

    /** The listing as the relays have it, or as the cache does while none answers. */
    private suspend fun find(address: Address): Found {
        val shop = runCatchingCancellable { askRelays() }.getOrNull() ?: return Found(ShopCatalog.listing(address)?.let { publishedAs(it) }, isOffline = true)
        val listing = shop.listing(address) ?: return Found(null, isOffline = false)
        return Found(PublishedListing(listing, shop.variationsOf(listing)) { newest(it, shop) }, isOffline = false)
    }

    /** The cache may have let go of what [shop] still holds. */
    private fun newest(
        event: ClassifiedsEvent,
        shop: ShopSnapshot,
    ) = listOfNotNull(shop.listing(event.address()), ShopCatalog.listing(event.address())).maxByOrNull { it.createdAt }

    private fun publishedAs(listing: ClassifiedsEvent) = PublishedListing(listing, ShopCatalog.variationsOf(listing)) { ShopCatalog.listing(it.address()) }

    private fun fill(
        draftEvent: ClassifiedsEvent,
        filled: ListingForm,
    ) {
        val localfowardZapTo = draftEvent.tags.filter { it.size > 1 && it[0] == "zap" }
        forwardZapTo.value = SplitBuilder()
        localfowardZapTo.forEach {
            val user = LocalCache.getOrCreateUser(it[1])
            val value = it.last().toFloatOrNull() ?: 0f
            forwardZapTo.value.addItem(user, value)
        }
        forwardZapToEditting.clearText()
        wantsForwardZapTo = localfowardZapTo.isNotEmpty()

        wantsToMarkAsSensitive = draftEvent.isSensitive()
        contentWarningDescription = draftEvent.contentWarningReason() ?: ""

        val draftExpiration = draftEvent.expiration()
        wantsExpirationDate = draftExpiration != null
        expirationDate = draftExpiration ?: TimeUtils.oneDayAhead()

        val geohash = draftEvent.getGeoHash()
        wantsToAddGeoHash = geohash != null
        pickedGeoHash = geohash

        val zapraiser = draftEvent.zapraiserAmount()
        wantsZapRaiser = zapraiser != null
        zapRaiserAmount.value = null
        if (zapraiser != null) {
            zapRaiserAmount.value = zapraiser
        }

        form = filled
        val images = draftEvent.images().toSet()
        draftEvent.imetas().filter { it.url !in images }.forEach { iMetaDescription.add(it) }

        message.setTextAndPlaceCursorAtEnd(draftEvent.content)
        filledWith = snapshot()

        urlPreviews.update(message.text.toString())
    }

    private fun snapshot() = Snapshot(form, message.text.toString(), extrasState())

    /** The post options as the screen holds them, to tell whether the seller touched any. */
    private fun extrasState(): List<Any?> =
        listOf(
            wantsToAddGeoHash,
            pickedGeoHash,
            zapRaiserAmount.value.takeIf { wantsZapRaiser },
            wantsForwardZapTo,
            forwardZapTo.value.items.map { it.key.pubkeyHex to it.percentage },
            contentWarningDescription.takeIf { wantsToMarkAsSensitive },
            expirationDate.takeIf { wantsExpirationDate },
        )

    private fun hasChanges(): Boolean {
        val before = filledWith ?: return true
        return before.form != form || before.message != message.text.toString() || before.extras != extrasState()
    }

    /**
     * Signs and sends the product, its variations and whatever else the form changed. Null when a
     * text was refused. An incomplete result leaves the form open on what is out already, so
     * publishing again sends only the rest.
     */
    suspend fun publish(): PublishResult? {
        if (!canPost()) return null
        isPublishing = true
        // What was on screen at the press: writing the description takes a while, and the form can change meanwhile.
        val sent = snapshot()
        val sentExtras = extras()
        val original = published
        val draftToDelete = draftNote
        var result: PublishResult? = null
        try {
            val description = describe(sent.message, original)
            val written = sent.form.copy(description = description.text)
            val plan =
                ListingPlanner.plan(
                    form = written,
                    seller = account.signer.pubKey,
                    published = original,
                    extras = sentExtras.takeIf { original == null || extrasChanged || filledWith?.extras != sent.extras },
                    description = description.extras,
                    myCollections = ShopCatalog.collections(account.signer.pubKey),
                )
            // Before the composer is cleared, so a refused text stays in it.
            plan.listing?.let { account.signer.refuseSecretKey(it) }
            plan.variations.forEach { account.signer.refuseSecretKey(it.template) }

            result = SellerActions.of(account).publish(plan, original?.event)
            if (result.isComplete) {
                onUiThread { reset() }
                account.deleteDraftInBackground(draftToDelete)
            } else {
                result.listing?.let { listing ->
                    val now = (original ?: publishedAs(listing)).after(plan, written, result)
                    onUiThread {
                        published = now
                        editBase = EditBase.of(now)
                        isEditing = true
                    }
                }
            }
            return result
        } finally {
            isPublishing = false
            if (hasLeft && result?.isComplete != true) leave()
        }
    }

    /** The seller left the screen while it was publishing, so there is no screen to close after. */
    var hasLeft = false
        private set

    /** The seller goes back: what they typed is kept as a draft. A publish on its way finishes first. */
    suspend fun leave() {
        hasLeft = true
        if (isPublishing) return
        withContext(NonCancellable) {
            sendDraftSync()
            onUiThread { cancel() }
        }
    }

    suspend fun sendDraftSync() {
        // Offline, the form of an edit may miss variations: a draft would forget them.
        if (isLoading || isMissing || isPublishing || (isEditing && isOffline)) return
        if (form.isBlank() && message.text.isBlank()) {
            account.deleteDraftIgnoreErrors(draftNote)
        } else if (accountViewModel.settings.automaticallyCreateDrafts() && hasChanges()) {
            account.createAndSendDraftIgnoreErrors(draftTag.current, draftTemplate())
        }
    }

    /** The whole form in one private event: the listing as typed, and the rows of its variations. */
    private suspend fun draftTemplate(): EventTemplate<ClassifiedsEvent> {
        val typed = form
        val typedExtras = extras()
        val base = editBase.takeIf { isEditing }
        val description = describe(message.text.toString(), published)
        val listing =
            ClassifiedTemplates.listing(
                typed.copy(description = description.text).toListing(typedExtras).copy(emojis = description.extras.emojis, imetas = description.extras.imetas),
            )
        return EventTemplate(listing.createdAt, listing.kind, listing.tags + VariantMatrix.draftTags(typed, base), listing.content)
    }

    private class Description(
        val text: String,
        val extras: DescriptionExtras,
    )

    private suspend fun describe(
        typed: String,
        original: PublishedListing?,
    ): Description {
        // An untouched description is published as it was written, not as this app would tag it.
        val text =
            if (typed == original?.event?.content) {
                typed
            } else {
                NewMessageTagger(message = typed, dao = accountViewModel).also { it.run() }.message
            }
        val urls = findURLs(text)
        iMetaDescription.awaitLinkedImages()
        return Description(text, DescriptionExtras(account.emoji.findEmojiTags(text), iMetaDescription.filterIsIn(urls.toSet())))
    }

    private fun extras() =
        ClassifiedTemplates.Extras(
            geohash = if (wantsToAddGeoHash) (pickedGeoHash ?: (location?.value as? LocationResult.Success)?.geoHash?.toString()) else null,
            zapRaiserAmount = if (wantsZapRaiser) zapRaiserAmount.value else null,
            zapSplits = if (wantsForwardZapTo) forwardZapTo.value.toZapSplitSetup() else null,
            contentWarning = if (wantsToMarkAsSensitive) contentWarningDescription else null,
            expiration = if (wantsExpirationDate) expirationDate else null,
        )

    /** Uploads a hand drawing ([uploadDrawing]) and adds its GIF to the product's pictures. */
    override fun uploadDrawing(
        drawing: RenderedDrawing,
        alt: String?,
        onError: (title: String, message: String) -> Unit,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            // A listing's pictures have no `image` preview, so the drawing's still would be an orphan.
            val uploaded = uploadDrawing(drawing, alt, account, accountViewModel.mediaUploader, mediaUploadTracker, uploadStill = false, onError) ?: return@launch
            val header = uploaded.gif.fileHeader
            addPicture(
                ProductImageMeta(
                    url = uploaded.link,
                    mimeType = header.mimeType,
                    blurhash = header.blurHash?.blurhash,
                    dimension = header.dim,
                    alt = alt,
                    hash = header.hash,
                    size = header.size,
                    thumbhash = header.thumbHash?.thumbhash,
                ),
            )
        }
    }

    /**
     * The media studio's Add: uploads every picked file with its own options to [server]. Photos
     * join the listing's images; other files are linked in the description. When any fails, the
     * studio stays open with the reason on the file, and Add sends only what failed.
     */
    fun uploadFromStudio(server: ServerName) {
        viewModelScope.launch(Dispatchers.IO) {
            val batch = multiOrchestrator ?: return@launch
            mediaUploadTracker.startUpload(batch.hasNonMedia())
            try {
                val results =
                    batch.uploadEach(
                        server,
                        account,
                        accountViewModel.mediaUploader,
                        onStrippingFailed = strippingFailureConfirmation::awaitConfirmation,
                    )
                if (!results.allGood) return@launch

                val links =
                    results.successful.mapNotNull { done ->
                        val uploaded = done.finished.result as? UploadOrchestrator.OrchestratorResult.ServerResult ?: return@mapNotNull null
                        val options = done.item.options
                        if (uploaded.fileHeader.mimeType?.startsWith("image") == true) {
                            addPicture(
                                ProductImageMeta(
                                    url = uploaded.url,
                                    mimeType = uploaded.fileHeader.mimeType,
                                    blurhash = uploaded.fileHeader.blurHash?.blurhash,
                                    dimension = uploaded.fileHeader.dim,
                                    alt = options.altOrNull,
                                    hash = uploaded.fileHeader.hash,
                                    size = uploaded.fileHeader.size,
                                    thumbhash = uploaded.fileHeader.thumbHash?.thumbhash,
                                ),
                            )
                            null
                        } else {
                            iMetaDescription.add(uploaded, options.altOrNull, options.contentWarningReason)
                            uploaded.url
                        }
                    }
                if (links.isNotEmpty()) onUiThread { message.insertUrlAtCursor(links.joinToString(" ")) }
                urlPreviews.update(message.text.toString())
                if (multiOrchestrator === batch) multiOrchestrator = null
            } finally {
                mediaUploadTracker.finishUpload()
            }
        }
    }

    /** Empties the form. Not while it is being published: that ends with its own reset. */
    open fun cancel() {
        if (!isPublishing) reset()
    }

    private fun reset() {
        draftTag.rotate()

        message.setTextAndPlaceCursorAtEnd("")

        multiOrchestrator = null
        mediaUploadTracker.finishUpload()

        wantsInvoice = false
        wantsZapRaiser = false
        zapRaiserAmount.value = null

        form = ListingForm()
        droppedRows = emptyList()
        hasTooManyVariants = false
        published = null
        filledWith = null
        editBase = null
        extrasChanged = false
        reload = null
        isEditing = false
        isMissing = false
        isOffline = false
        hasChangedSince = false

        wantsForwardZapTo = false
        wantsToMarkAsSensitive = false
        contentWarningDescription = ""
        wantsToAddGeoHash = false
        pickedGeoHash = null
        wantsSecretEmoji = false

        forwardZapTo.value = SplitBuilder()
        forwardZapToEditting.clearText()

        urlPreviews.reset()

        userSuggestions?.reset()
        userSuggestionsMainMessage = null

        iMetaDescription.reset()

        emojiSuggestions?.reset()

        reloadRelaySet()
    }

    fun reloadRelaySet() {
        relayList =
            accountViewModel.account.outboxRelays.flow.value
                .toImmutableList()
    }

    fun deleteMediaToUpload(selected: SelectedMediaProcessing) {
        val orchestrator = multiOrchestrator ?: return
        orchestrator.remove(selected)
        // An empty orchestrator still renders the gallery, which reads its first item.
        if (orchestrator.size() == 0) multiOrchestrator = null
    }

    override fun onMessageChanged() {
        urlPreviews.update(message.text.toString())

        if (message.selection.collapsed) {
            val lastWord = message.currentWord()
            // A query may span words ("@Lab Owner") while a suggested name still holds them.
            if (userSuggestions?.processMentionIn(message) == true) {
                userSuggestionsMainMessage = UserSuggestionAnchor.MAIN_MESSAGE
                emojiSuggestions?.reset()
            } else {
                userSuggestionsMainMessage = null
                emojiSuggestions?.processCurrentWord(lastWord)
            }
        }

        draftTag.newVersion()
    }

    override fun onForwardZapTextChanged() {
        if (forwardZapToEditting.selection.collapsed) {
            val lastWord = forwardZapToEditting.text.toString()
            userSuggestionsMainMessage = UserSuggestionAnchor.FORWARD_ZAPS
            userSuggestions?.processCurrentWord(lastWord)
        }
    }

    open fun autocompleteWithUser(item: User) {
        userSuggestions?.let { userSuggestions ->
            if (userSuggestionsMainMessage == UserSuggestionAnchor.MAIN_MESSAGE) {
                val lastWord = userSuggestions.mentionQueryIn(message) ?: message.currentWord()
                userSuggestions.replaceCurrentWord(message, lastWord, item)
                urlPreviews.update(message.text.toString())
            } else if (userSuggestionsMainMessage == UserSuggestionAnchor.FORWARD_ZAPS) {
                forwardZapTo.value.addItem(item)
                forwardZapToEditting.clearText()
            }

            userSuggestionsMainMessage = null
            userSuggestions.reset()
        }

        draftTag.newVersion()
    }

    open fun autocompleteWithEmoji(item: EmojiPackState.EmojiMedia) {
        emojiSuggestions?.autocompleteInto(message, item)
        urlPreviews.update(message.text.toString())

        draftTag.newVersion()
    }

    open fun autocompleteWithEmojiUrl(item: EmojiPackState.EmojiMedia) {
        val wordToInsert = item.link + " "

        viewModelScope.launch(Dispatchers.IO) {
            iMetaDescription.downloadAndPrepare(item.link, accountViewModel.mediaUploader, accountViewModel.httpClientBuilder)
        }

        message.replaceCurrentWord(wordToInsert)
        urlPreviews.update(message.text.toString())

        emojiSuggestions?.reset()

        draftTag.newVersion()
    }

    fun canPost(): Boolean =
        !isLoading &&
            !isMissing &&
            !isOffline &&
            !isPublishing &&
            !mediaUploadTracker.isUploading &&
            !wantsInvoice &&
            (!wantsZapRaiser || zapRaiserAmount.value != null) &&
            form.isPublishable() &&
            multiOrchestrator == null

    override fun insertAtCursor(newElement: String) {
        message.insertUrlAtCursor(newElement)
    }

    override fun selectImage(uris: ImmutableList<SelectedMedia>) {
        val strip = account.settings.stripLocationOnUpload
        multiOrchestrator = MultiOrchestrator(uris) { MediaUploadOptions.defaultFor(it, stripMetadata = strip) }
    }

    override fun locationFlow(): StateFlow<LocationResult> {
        if (location == null) {
            location = locationManager().geohashStateFlow
        }

        return location!!
    }

    override fun onCleared() {
        Log.d("Init") { "OnCleared: ${this::class.simpleName}" }
    }

    override fun updateZapPercentage(
        index: Int,
        sliderValue: Float,
    ) {
        forwardZapTo.value.updatePercentage(index, sliderValue)
    }

    override fun updateZapFromText() {
        viewModelScope.launch(Dispatchers.IO) {
            val tagger = NewMessageTagger(message.text.toString(), emptyList(), emptyList(), accountViewModel)
            tagger.run()
            tagger.pTags?.forEach { taggedUser ->
                if (!forwardZapTo.value.items.any { it.key == taggedUser }) {
                    forwardZapTo.value.addItem(taggedUser)
                }
            }
        }
    }

    override fun updateZapRaiserAmount(newAmount: Long?) {
        zapRaiserAmount.value = newAmount
        draftTag.newVersion()
    }

    override fun toggleMarkAsSensitive() {
        wantsToMarkAsSensitive = !wantsToMarkAsSensitive
        draftTag.newVersion()
    }

    override fun toggleExpirationDate() {
        wantsExpirationDate = !wantsExpirationDate
        if (wantsExpirationDate) {
            expirationDate = TimeUtils.oneDayAhead()
        }
        draftTag.newVersion()
    }

    override fun locationManager(): DeviceLocation = accountViewModel.host.deviceLocation
}
