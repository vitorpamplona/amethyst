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
package com.vitorpamplona.amethyst.web.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntRect
import androidx.lifecycle.viewModelScope
import com.vitorpamplona.amethyst.commons.audio.Spectrum
import com.vitorpamplona.amethyst.commons.model.nip71Video.CaptionTrack
import com.vitorpamplona.amethyst.commons.playback.CaptionFileParser
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.failed_to_save_the_audio
import com.vitorpamplona.amethyst.commons.resources.failed_to_save_the_file
import com.vitorpamplona.amethyst.commons.resources.failed_to_save_the_video
import com.vitorpamplona.amethyst.commons.resources.share_or_save
import com.vitorpamplona.amethyst.commons.richtext.BaseMediaContent
import com.vitorpamplona.amethyst.commons.service.http.DecryptInformation
import com.vitorpamplona.amethyst.commons.service.http.EncryptionKeyCache
import com.vitorpamplona.amethyst.commons.service.http.decryptBlob
import com.vitorpamplona.amethyst.commons.service.upload.blossom.bud10.BlossomUriResolver
import com.vitorpamplona.amethyst.commons.ui.components.rememberTextSharer
import com.vitorpamplona.amethyst.commons.ui.playback.composable.MediaControllerState
import com.vitorpamplona.amethyst.commons.ui.playback.mediaitem.MediaItemData
import com.vitorpamplona.amethyst.commons.ui.playback.pip.BackgroundMedia
import com.vitorpamplona.amethyst.commons.ui.playback.player.AmethystPlayer
import com.vitorpamplona.amethyst.commons.ui.playback.player.PlaybackPlatform
import com.vitorpamplona.amethyst.commons.ui.playback.player.VideoSurfaceStyle
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.qrcode.KeepScreenBrightAndAwake
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.platformFileSystem
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.web.openInNewTab
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import okio.IOException
import okio.Path
import org.jetbrains.compose.resources.StringResource

/**
 * The browser's half of the shared player: `<video>` elements ([WebAmethystPlayer]) under the
 * canvas ([WebVideoSurface]), the browser's picture-in-picture window, downloads and share sheet.
 *
 * A page can't cast or change the device's volume and brightness, so those keep the interface's
 * defaults.
 *
 * [download] fetches a file's bytes (encrypted media, captions, saved files) over the app's HTTP
 * client; null when it can't, which includes a server that sends no CORS headers. [resolve] finds the
 * server of a `blossom:` address: any that answers will do, as a media element needs no CORS headers.
 */
class WebPlaybackPlatform(
    private val keyCache: EncryptionKeyCache,
    private val download: suspend (String) -> ByteArray?,
    private val resolve: suspend (String) -> String? = { null },
) : PlaybackPlatform {
    // Players. A hidden tab's players stay: the shared UI pauses them, and the browser stops their loading.

    @Composable
    override fun GetVideoController(
        mediaItem: MediaItemData,
        muted: Boolean,
        play: Boolean,
        releaseOnBackgroundTimeout: Boolean,
        inner: @Composable (MediaControllerState) -> Unit,
    ) {
        key(mediaItem.videoUri) {
            val keys = remember { keyCache.get(mediaItem.videoUri) }
            if (keys == null && BlossomUriResolver.isBlossomUri(mediaItem.videoUri)) {
                val entry by produceState(WebPlayerPool.find(mediaItem.videoUri)) {
                    val known = value
                    if (known == null) {
                        // With no server it keeps the address no player opens, and says it can't play, until a retry finds one.
                        val found = resolve(mediaItem.videoUri)
                        value =
                            WebPlayerPool.obtain(
                                mediaItem.videoUri,
                                mediaItem.mimeType,
                                isAudio(mediaItem, mediaItem.mimeType),
                                source = found ?: mediaItem.videoUri,
                                findSource = if (found == null) ({ resolve(mediaItem.videoUri) }) else null,
                            )
                    } else if (known.player.findSource != null) {
                        known.player.prepare()
                    }
                }
                entry?.let { HoldPlayer(it, mediaItem, muted, play, inner) }
            } else if (keys == null) {
                val entry = remember { WebPlayerPool.obtain(mediaItem.videoUri, mediaItem.mimeType, isAudio(mediaItem, mediaItem.mimeType)) }
                HoldPlayer(entry, mediaItem, muted, play, inner)
            } else {
                // An encrypted attachment opens only as a whole; the placeholder stays until it has.
                val entry by produceState(WebPlayerPool.find(mediaItem.videoUri)) {
                    if (value == null) value = openEncrypted(mediaItem, keys)
                }
                entry?.let { HoldPlayer(it, mediaItem, muted, play, inner) }
            }
        }
    }

    private suspend fun openEncrypted(
        mediaItem: MediaItemData,
        keys: DecryptInformation,
    ): PooledPlayer? {
        val bytes = downloadDecrypted(mediaItem.videoUri, keys) ?: return null
        val mimeType = keys.mimeType ?: mediaItem.mimeType
        return WebPlayerPool.obtain(mediaItem.videoUri, mimeType, isAudio(mediaItem, mimeType), objectUrlOf(bytes, mediaTypeOnly(mimeType)))
    }

    private fun isAudio(
        mediaItem: MediaItemData,
        mimeType: String?,
    ) = mediaItem.isAudio || mimeType?.startsWith("audio/") == true

    @Composable
    private fun HoldPlayer(
        entry: PooledPlayer,
        mediaItem: MediaItemData,
        muted: Boolean,
        play: Boolean,
        inner: @Composable (MediaControllerState) -> Unit,
    ) {
        val player = entry.player
        DisposableEffect(entry) {
            WebPlayerPool.hold(entry)
            onDispose { WebPlayerPool.release(entry) }
        }

        LaunchedEffect(entry) {
            // Feed videos loop (with the replay cap); a live stream has nothing to loop.
            player.repeatOne = mediaItem.keepPlaying && !mediaItem.isLiveStream
            // Something already playing in the background keeps the new one quiet.
            val quiet = muted || (BackgroundMedia.isPlaying() && !BackgroundMedia.isMutex(entry.state))
            player.volume = if (quiet) 0f else 1f
            if (play) player.play()
        }

        LaunchedEffect(entry, mediaItem.captions) {
            if (mediaItem.captions.isNotEmpty() && !player.hasCaptionFiles) player.setCaptionFiles(loadCaptions(mediaItem.captions))
        }

        inner(entry.state)
    }

    private suspend fun loadCaptions(tracks: List<CaptionTrack>): List<CaptionFile> =
        tracks.mapNotNull { track ->
            downloadOrNull(track.url)?.let { CaptionFile(track.language, track.type, CaptionFileParser.parse(it.decodeToString())) }
        }

    /** A recording not sent yet: the app's files live in the page's memory, so the element gets a copy. */
    @Composable
    override fun rememberLocalAudioPlayer(file: Path?): AmethystPlayer? {
        var player by remember(file) { mutableStateOf<WebAmethystPlayer?>(null) }
        DisposableEffect(file) {
            val bytes = file?.let(::readLocalFile)
            val objectUrl = bytes?.let { objectUrlOf(it, "") }
            val opened = if (objectUrl != null) WebAmethystPlayer(file.toString(), objectUrl, null, isAudio = true) else null
            player = opened
            onDispose {
                opened?.release()
                objectUrl?.let(::revokeObjectUrl)
            }
        }
        return player
    }

    private fun readLocalFile(file: Path): ByteArray? =
        try {
            platformFileSystem.read(file) { readByteArray() }
        } catch (e: IOException) {
            Log.w(TAG, "Could not read $file", e)
            null
        }

    @Composable
    override fun VideoSurface(
        controllerState: MediaControllerState,
        style: VideoSurfaceStyle,
        contentScale: ContentScale,
        modifier: Modifier,
    ) {
        val player = controllerState.controller as? WebAmethystPlayer ?: return
        WebVideoSurface(player, contentScale, modifier)
    }

    @Composable
    override fun KeepScreenOnWhilePlaying(player: AmethystPlayer) {
        var keepsOn by remember(player) { mutableStateOf(player.isPlaying) }
        DisposableEffect(player) {
            val listener =
                object : AmethystPlayer.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        keepsOn = isPlaying
                    }
                }
            player.addListener(listener)
            keepsOn = player.isPlaying
            onDispose { player.removeListener(listener) }
        }
        // Only the wake lock, here: a page can't change the brightness.
        if (keepsOn) KeepScreenBrightAndAwake()
    }

    @Composable
    override fun rememberAudioSpectrum(mediaId: String): Flow<Spectrum> = remember(mediaId) { BrowserAudioSpectrum.spectrumFor(mediaId) }

    // Picture in picture: the browser's window, with a picture only. It refuses audio.

    override val canPictureInPicture: Boolean get() = canUsePictureInPicture()

    @Composable
    override fun rememberEnterPictureInPicture(): (MediaItemData, IntRect?) -> Unit =
        remember {
            { item, _ ->
                WebPlayerPool.find(item.videoUri)?.let { entry ->
                    requestPictureInPicture(entry.player.element) { error ->
                        if (error == null) {
                            BackgroundMedia.switchKeepPlaying(entry.state)
                            // The button paused it for the change of window.
                            entry.player.play()
                        } else {
                            Log.w(TAG) { "No picture in picture for ${item.videoUri}: $error" }
                        }
                    }
                }
            }
        }

    // Saving and sharing

    override val canSaveMedia: Boolean get() = true

    @Composable
    override fun rememberSaveMediaAction(
        videoUri: String,
        mimeType: String?,
        accountViewModel: AccountViewModel,
    ): () -> Unit {
        // The app's scope, not the player's: scrolling the player away must not cancel a save.
        val scope = accountViewModel.viewModelScope
        return remember(videoUri, mimeType, accountViewModel) {
            {
                scope.launch {
                    val keys = keyCache.get(videoUri)
                    val type = keys?.mimeType ?: mimeType
                    val bytes = if (keys != null) downloadDecrypted(videoUri, keys) else downloadOrNull(videoUri)
                    when {
                        bytes != null -> saveAndRevoke(objectUrlOf(bytes, mediaTypeOnly(type)), downloadName(videoUri, type))

                        // A page can't read a file from a server without CORS headers, but the
                        // browser can show it, with its own way to save it.
                        keys == null && videoUri.startsWith("http") -> openInNewTab(videoUri)

                        else -> accountViewModel.toastManager.toast(Res.string.share_or_save, saveFailure(type))
                    }
                }
            }
        }
    }

    private fun saveFailure(mimeType: String?): StringResource =
        when {
            mimeType?.startsWith("audio/") == true -> Res.string.failed_to_save_the_audio
            mimeType?.startsWith("video/") == true -> Res.string.failed_to_save_the_video
            else -> Res.string.failed_to_save_the_file
        }

    override val canShareMedia: Boolean get() = true

    /** The browser's share sheet with the links, or the clipboard where it has none. */
    @Composable
    override fun ShareMediaAction(
        popupExpanded: MutableState<Boolean>,
        videoUri: String,
        postNostrUri: String?,
        blurhash: String?,
        dim: DimensionTag?,
        hash: String?,
        mimeType: String?,
        onDismiss: () -> Unit,
        content: BaseMediaContent,
        accountViewModel: AccountViewModel,
    ) {
        if (!popupExpanded.value) return
        val sharer = rememberTextSharer()
        val title = stringRes(Res.string.share_or_save)
        LaunchedEffect(videoUri) {
            val links = listOfNotNull(videoUri, postNostrUri?.let { "https://njump.me/" + it.removePrefix("nostr:") })
            sharer.share(links.joinToString("\n"), null, title)
            popupExpanded.value = false
            onDismiss()
        }
    }

    // Files

    private suspend fun downloadDecrypted(
        url: String,
        keys: DecryptInformation,
    ): ByteArray? {
        val bytes = downloadOrNull(url) ?: return null
        return keys.decryptBlob(bytes).also { if (it == null) Log.w(TAG) { "Could not decrypt $url" } }
    }

    private suspend fun downloadOrNull(url: String): ByteArray? =
        try {
            download(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not download $url", e)
            null
        }

    companion object {
        private const val TAG = "WebPlaybackPlatform"

        /**
         * The type a decrypted copy gets. Its sender chose the type, and the copy's address belongs
         * to this site: one that reads as a web page could run a script here if it were opened.
         */
        internal fun mediaTypeOnly(mimeType: String?): String {
            val type = mimeType?.substringBefore(';')?.trim()?.lowercase() ?: return ""
            return if (type.startsWith("video/") || type.startsWith("audio/")) type else ""
        }

        /** The last part of the URL, with an extension from [mimeType] when it has none. */
        internal fun downloadName(
            url: String,
            mimeType: String?,
        ): String {
            val name =
                url
                    .substringBefore('#')
                    .substringBefore('?')
                    .substringAfterLast('/')
                    .ifEmpty { "media" }
            if ('.' in name) return name
            val extension =
                when (mediaTypeOnly(mimeType)) {
                    "" -> return name
                    "audio/mpeg" -> "mp3"
                    "audio/mp4", "audio/x-m4a" -> "m4a"
                    "video/quicktime" -> "mov"
                    else -> mediaTypeOnly(mimeType).substringAfter('/').removePrefix("x-")
                }
            return "$name.$extension"
        }
    }
}
