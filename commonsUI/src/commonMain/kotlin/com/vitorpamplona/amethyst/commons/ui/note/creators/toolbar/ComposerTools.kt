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
package com.vitorpamplona.amethyst.commons.ui.note.creators.toolbar

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.vitorpamplona.amethyst.commons.drawing.RenderedDrawing
import com.vitorpamplona.amethyst.commons.drawing.ui.DrawingButton
import com.vitorpamplona.amethyst.commons.model.composer.IExpiration
import com.vitorpamplona.amethyst.commons.model.composer.IZapRaiser
import com.vitorpamplona.amethyst.commons.service.upload.MediaUploadTracker
import com.vitorpamplona.amethyst.commons.service.uploads.SelectedMedia
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectFromFiles
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.SelectFromGallery
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.TakePictureButton
import com.vitorpamplona.amethyst.commons.ui.actions.uploads.TakeVideoButton
import com.vitorpamplona.amethyst.commons.ui.note.creators.location.ILocationGrabber
import com.vitorpamplona.amethyst.commons.ui.note.creators.zapsplits.IZapField
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.ImmutableList

/** What a composer's media tools ([ComposerMediaTools]) need from its view model. */
interface IComposerMediaTools {
    val accountViewModel: AccountViewModel
    val mediaUploadTracker: MediaUploadTracker

    fun selectImage(uris: ImmutableList<SelectedMedia>)

    fun uploadDrawing(
        drawing: RenderedDrawing,
        alt: String?,
        onError: (title: String, message: String) -> Unit,
    )
}

/**
 * What a composer's post options need from its view model: the toggles the options sheet
 * ([ComposerPostOptionSheetSections]) flips and what their cards ([ComposerPostOptionCards]) edit.
 */
interface IComposerPostOptions :
    IZapField,
    IZapRaiser,
    IExpiration,
    ILocationGrabber {
    var contentWarningDescription: String

    var wantsForwardZapTo: Boolean
    val canAddZapRaiser: Boolean
    var wantsZapRaiser: Boolean
    var wantsToMarkAsSensitive: Boolean
    var wantsExpirationDate: Boolean
    var wantsToAddGeoHash: Boolean
    var wantsSecretEmoji: Boolean
    val canAddInvoice: Boolean
    var wantsInvoice: Boolean

    fun toggleMarkAsSensitive()

    fun toggleExpirationDate()

    fun hasLnAddress(): Boolean

    fun lnAddress(): String?

    /** Puts [newElement] (an invoice, a secret emoji) into the text at the cursor. */
    fun insertAtCursor(newElement: String)
}

/**
 * The media tools every composer offers, in one order: gallery, files, camera, video (where the
 * platform has a camera) and drawing. Put them in a [ComposerToolbar].
 */
@Composable
fun ComposerMediaTools(vm: IComposerMediaTools) {
    // The picked files upload on Post and show it on their cards; the buttons only wait. A spinner
    // here too made three for one video (card, Post, gallery).
    val busy = vm.mediaUploadTracker.isUploading
    SelectFromGallery(
        isUploading = vm.mediaUploadTracker.isUploadingDrawing,
        enabled = !busy,
        tint = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier,
    ) {
        vm.selectImage(it)
    }

    SelectFromFiles(
        isUploading = false,
        enabled = !busy,
        tint = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier,
    ) {
        vm.selectImage(it)
    }

    TakePictureButton(onPictureTaken = { vm.selectImage(it) })

    TakeVideoButton(onVideoTaken = { vm.selectImage(it) })

    DrawingButton(vm.accountViewModel, enabled = !busy) { drawing, alt ->
        vm.uploadDrawing(drawing, alt, vm.accountViewModel.toastManager::toast)
    }
}
