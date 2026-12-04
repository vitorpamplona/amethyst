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
package com.vitorpamplona.amethyst.desktop.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.vitorpamplona.amethyst.commons.audio.MediaTrackProbeCache
import com.vitorpamplona.amethyst.commons.audio.MediaTracks
import com.vitorpamplona.amethyst.commons.audio.WaveformData
import com.vitorpamplona.amethyst.commons.audio.declaredAsAudio
import com.vitorpamplona.amethyst.commons.audio.mayHoldVideo
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.MediaAspectRatioCache
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.mediaRatioOrNull
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.richtext.BaseMediaContent
import com.vitorpamplona.amethyst.commons.richtext.MediaLocalImage
import com.vitorpamplona.amethyst.commons.richtext.MediaLocalVideo
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlContent
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlPdf
import com.vitorpamplona.amethyst.commons.richtext.MediaUrlVideo
import com.vitorpamplona.amethyst.commons.service.MediaLoadFailure
import com.vitorpamplona.amethyst.commons.ui.components.DisplayBlurHash
import com.vitorpamplona.amethyst.commons.ui.components.DisplayUrlWithLoadingSymbol
import com.vitorpamplona.amethyst.commons.ui.components.GenericLoadable
import com.vitorpamplona.amethyst.commons.ui.components.HeldImagePlaceholder
import com.vitorpamplona.amethyst.commons.ui.components.LocalMediaCapture
import com.vitorpamplona.amethyst.commons.ui.components.LocalZoomSourceGroup
import com.vitorpamplona.amethyst.commons.ui.components.MediaDownloadCard
import com.vitorpamplona.amethyst.commons.ui.components.MediaFailureCard
import com.vitorpamplona.amethyst.commons.ui.components.MediaKind
import com.vitorpamplona.amethyst.commons.ui.components.UrlCachedPreviewer
import com.vitorpamplona.amethyst.commons.ui.components.UrlPreviewState
import com.vitorpamplona.amethyst.commons.ui.components.VideoStillFrame
import com.vitorpamplona.amethyst.commons.ui.components.WaitAndDisplay
import com.vitorpamplona.amethyst.commons.ui.components.ZoomSourceAnchor
import com.vitorpamplona.amethyst.commons.ui.components.animated.AnimatedGifImage
import com.vitorpamplona.amethyst.commons.ui.components.animated.AnimatedImageProbe
import com.vitorpamplona.amethyst.commons.ui.components.mediaClip
import com.vitorpamplona.amethyst.commons.ui.components.mediaKindOf
import com.vitorpamplona.amethyst.commons.ui.components.mediaLoadFailureOf
import com.vitorpamplona.amethyst.commons.ui.components.pdf.PdfPreviewCard
import com.vitorpamplona.amethyst.commons.ui.components.pdf.PdfViewerContent
import com.vitorpamplona.amethyst.commons.ui.components.rememberCaptureLoadingTracker
import com.vitorpamplona.amethyst.commons.ui.components.rememberMediaSize
import com.vitorpamplona.amethyst.commons.ui.components.rememberZoomSourceAnchor
import com.vitorpamplona.amethyst.commons.ui.components.rememberZoomTransition
import com.vitorpamplona.amethyst.commons.ui.components.urlPreview
import com.vitorpamplona.amethyst.commons.ui.components.zoomSourceAnchor
import com.vitorpamplona.amethyst.commons.ui.components.zoomSourceFor
import com.vitorpamplona.amethyst.commons.ui.map.TileLocationPreviewMap
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.LocalMediaWaitsForTap
import com.vitorpamplona.amethyst.commons.ui.note.autoShowImages
import com.vitorpamplona.amethyst.commons.ui.note.autoStartVideoPlayback
import com.vitorpamplona.amethyst.commons.ui.note.elements.DisplayUncitedHashtags
import com.vitorpamplona.amethyst.commons.ui.note.platform.EpisodeControl
import com.vitorpamplona.amethyst.commons.ui.note.platform.EpisodePlayhead
import com.vitorpamplona.amethyst.commons.ui.note.platform.NotePlatform
import com.vitorpamplona.amethyst.commons.ui.note.types.EditState
import com.vitorpamplona.amethyst.commons.ui.note.types.rememberMediaTracks
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.Size20Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size5dp
import com.vitorpamplona.amethyst.commons.util.extractFilename
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.desktop.service.media.ChromiumVideoRoute
import com.vitorpamplona.amethyst.desktop.service.media.GlobalMediaPlayer
import com.vitorpamplona.amethyst.desktop.service.media.VideoThumbnailCache
import com.vitorpamplona.amethyst.desktop.ui.media.AudioPlayer
import com.vitorpamplona.amethyst.desktop.ui.media.DesktopTrimPreviewPlayer
import com.vitorpamplona.amethyst.desktop.ui.media.DesktopVideoPlayer
import com.vitorpamplona.amethyst.desktop.ui.media.LightboxOverlay
import com.vitorpamplona.amethyst.desktop.ui.media.PodcastEpisodePlayer
import com.vitorpamplona.amethyst.desktop.ui.media.SaveMediaAction
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hasHashtags
import com.vitorpamplona.quartz.nip94FileMetadata.tags.DimensionTag
import com.vitorpamplona.quartz.podcasts.PodcastAudio
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.vitorpamplona.amethyst.commons.ui.components.LoadUrlPreview as SharedLoadUrlPreview
import com.vitorpamplona.amethyst.commons.ui.components.rememberUrlPreviewState as sharedRememberUrlPreviewState
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitIssueEvent as SharedRenderGitIssueEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitPatchEvent as SharedRenderGitPatchEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitPullRequestEvent as SharedRenderGitPullRequestEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitPullRequestUpdateEvent as SharedRenderGitPullRequestUpdateEvent
import com.vitorpamplona.amethyst.commons.ui.note.types.RenderGitRepositoryEvent as SharedRenderGitRepositoryEvent
import com.vitorpamplona.amethyst.desktop.ui.media.EpisodeAudioPlayer as DesktopEpisodeAudioPlayer

/**
 * The desktop halves of the shared note renderer: images and GIFs through Coil, video and audio
 * through the desktop media player, the lightbox for the full-size viewer, and the shared link
 * previews. Note types that need a platform engine Android has (maps, chess boards, git views)
 * keep [NotePlatform]'s defaults until they are ported.
 */
object DesktopNotePlatform : NotePlatform {
    private val MaxInlineMediaHeight = 600.dp

    override val maxInlineMediaHeight: Dp get() = MaxInlineMediaHeight

    private fun BaseMediaContent.mediaUrl(): String? =
        when (this) {
            is MediaUrlContent -> url
            is MediaLocalImage -> localFile?.toString() ?: uri
            is MediaLocalVideo -> localFile?.toString() ?: uri
            else -> null
        }

    /**
     * Shows [url] in the window's OS full-screen overlay, starting it at [position] (0..1) unless
     * it is already the playing video: that one carries on where it is, with no seek to stutter it.
     * The overlay grows out of [source], where the video sits in the window.
     */
    private fun playFullscreen(
        url: String,
        position: Float,
        source: ZoomSourceAnchor?,
        cornerRadius: Dp,
    ) {
        val current = GlobalMediaPlayer.videoState.value
        if (current.url != url || current.errorReason != null) GlobalMediaPlayer.playVideo(url, position)
        if (!GlobalMediaPlayer.isFullscreen.value) GlobalMediaPlayer.enterFullscreen(source, cornerRadius)
    }

    /**
     * What a video shows while its note is captured as an image, where the player's surface
     * can't be recorded: the poster when the post names one, else the frame
     * [VideoThumbnailCache] extracts. None for a live stream, and none unless the user lets videos
     * load on this connection ([AccountViewModel]'s startVideoPlayback), as on Android.
     */
    @Composable
    private fun CapturedVideoStill(
        url: String,
        artworkUri: String?,
        isLive: Boolean,
        accountViewModel: AccountViewModel,
        ratio: Float?,
        blurhash: String?,
        thumbhash: String?,
        shape: Shape,
        description: String?,
    ) {
        val border = Modifier.mediaClip(shape)
        if (artworkUri != null) {
            VideoStillFrame(model = artworkUri, ratio = ratio, blurhash = blurhash, thumbhash = thumbhash, borderModifier = border, contentDescription = description)
        } else {
            val autoStart = accountViewModel.autoStartVideoPlayback()
            VideoStillFrame(
                key = url,
                loadFrame = { if (isLive || !autoStart) null else VideoThumbnailCache.getThumbnail(url) },
                ratio = ratio,
                blurhash = blurhash,
                thumbhash = thumbhash,
                borderModifier = border,
                contentDescription = description,
            )
        }
    }

    @Composable
    override fun ZoomableContentView(
        content: BaseMediaContent,
        images: ImmutableList<BaseMediaContent>,
        roundedCorner: Boolean,
        contentScale: ContentScale,
        accountViewModel: AccountViewModel,
    ) {
        var showViewer by remember { mutableStateOf(false) }
        // Keyed by the media, so a viewer opened from a sibling thumbnail can close into this one.
        val source = rememberZoomSourceAnchor(content)
        val cornerRadius = if (roundedCorner) 12.dp else 0.dp
        val shape = RoundedCornerShape(cornerRadius)
        val url = content.mediaUrl() ?: return

        when (content) {
            is MediaUrlVideo, is MediaLocalVideo -> {
                val video = content as? MediaUrlVideo
                val isLive = video?.isLiveStream == true
                // Audio links share this content type. A declared audio file plays in the audio card;
                // an MP4-family one that doesn't say (`.mp4`, `video/mp4`) has its track list read,
                // because Blossom serves AAC uploads that way and the video engine can't open them
                // ("Failed to retrieve video size").
                // A WebM the note declares goes to Chromium, whatever its URL looks like.
                ChromiumVideoRoute.declare(url, video?.mimeType)
                // In a stranger's post (media only from follows) the track list can't be read
                // before a tap, and without it an audio-only `.mp4` would open in the video
                // engine and fail. Such a file waits behind a card; the tap reads it and loads.
                val waits = LocalMediaWaitsForTap.current
                var tapped by remember(url) { mutableStateOf(false) }
                val mayProbe = !waits || tapped
                if (video != null && !isLive && !mayProbe && mayHoldVideo(video.mimeType, url) && MediaTrackProbeCache.get(url) == null) {
                    val heldRatio = MediaAspectRatioCache.videoRatio(url, content.dim.ratioOrNull()) ?: 16f / 9f
                    MediaDownloadCard(
                        url = url,
                        kind = mediaKindOf(video.mimeType, url),
                        sizeBytes = rememberMediaSize(video, accountViewModel),
                        ratio = heldRatio,
                        modifier = Modifier.fillMaxWidth().heightIn(max = MaxInlineMediaHeight).mediaClip(shape),
                    ) { tapped = true }
                    return
                }
                val tracks = if (video != null && !isLive) rememberMediaTracks(url, video.mimeType, accountViewModel, mayProbe) else MediaTracks.UNKNOWN
                val isAudio =
                    video != null && !isLive &&
                        (tracks == MediaTracks.AUDIO_ONLY || (tracks != MediaTracks.HAS_VIDEO && declaredAsAudio(video.mimeType, url) == true))
                if (isAudio) {
                    AudioPlayer(
                        url = url,
                        modifier = Modifier.fillMaxWidth(),
                        title = video.description,
                        artist = video.authorName,
                        mimeType = if (tracks == MediaTracks.AUDIO_ONLY && video.mimeType?.startsWith("audio/") != true) "audio/mp4" else video.mimeType,
                        waveform = video.waveform?.let { WaveformData(it) },
                        artworkUrl = video.artworkUri,
                        // Ask the host only while media is held back, as on Android.
                        sizeBytes = rememberMediaSize(video, accountViewModel, held = !accountViewModel.autoStartVideoPlayback()),
                    )
                    return
                }
                if (LocalMediaCapture.current != null) {
                    val ratio = MediaAspectRatioCache.videoRatio(url, content.dim.ratioOrNull())
                    CapturedVideoStill(url, video?.artworkUri, isLive, accountViewModel, ratio, content.blurhash, content.thumbhash, shape, content.description)
                    return
                }
                DesktopVideoPlayer(
                    url = url,
                    modifier = Modifier.fillMaxWidth().heightIn(max = MaxInlineMediaHeight),
                    shape = shape,
                    pictureSource = source,
                    declaredRatio = content.dim.ratioOrNull(),
                    // The poster is an image on the sender's server: it waits whenever images do.
                    posterUrl = (content as? MediaUrlVideo)?.artworkUri?.takeIf { accountViewModel.autoShowImages() },
                    blurhash = content.blurhash,
                    thumbhash = content.thumbhash,
                    isLive = (content as? MediaUrlVideo)?.isLiveStream == true,
                    onFullscreen = { position -> playFullscreen(url, position, source, cornerRadius) },
                    autoPlayWhenVisible = accountViewModel.settings.autoPlayVideos(),
                    pauseWhenHidden = true,
                    // A file the user just tapped to load ([tapped]) doesn't ask for a second tap.
                    loadOnDemand = !accountViewModel.autoStartVideoPlayback() && !tapped,
                    sizeBytes = video?.let { rememberMediaSize(it, accountViewModel, held = !accountViewModel.autoStartVideoPlayback()) },
                )
            }

            is MediaUrlPdf -> {
                PdfPreviewCard(content = content, accountViewModel = accountViewModel, onOpen = { showViewer = true })
                if (showViewer) {
                    DesktopPdfViewer(content, accountViewModel) { showViewer = false }
                }
                return
            }

            else -> {
                // The declared size, else the one this image had last time (or that the feed's
                // prefetch read), so the card keeps its shape while it loads instead of jumping.
                val ratio = content.dim.ratioOrNull() ?: MediaAspectRatioCache.get(url)
                // Crop asks the image to cover the cell its caller sized (a gallery's), not to keep its shape.
                val size = if (contentScale == ContentScale.Crop) Modifier.croppedImageSize(ratio, MaxInlineMediaHeight) else Modifier.inlineImageSize(ratio, MaxInlineMediaHeight)
                // A remote image the user hasn't let load (the data saver, or a stranger's post with
                // media only from follows) waits for a tap, so its server isn't asked for it until then.
                val autoShow = accountViewModel.autoShowImages() || LocalMediaCapture.current != null
                var tapped by remember(url) { mutableStateOf(false) }
                if (content is MediaUrlContent && !autoShow && !tapped) {
                    HeldImagePlaceholder(content, ratio, contentScale, size.mediaClip(shape), accountViewModel) { tapped = true }
                    return
                }
                val modifier =
                    size
                        // Where the viewer grows the image out of, and shrinks it back into.
                        .zoomSourceAnchor(source)
                        .mediaClip(shape)
                        .clickable { showViewer = true }
                // The note's blurhash/thumbhash sits under the image from the first frame, so the card
                // is never a blank box while the image (or a GIF's frames) loads, nor when it fails.
                // Once a still image has drawn it covers the slot, and the blurhash under it goes: a
                // tiny bitmap stretched over the slot costs as much to draw in software as the photo.
                var shown by remember(url) { mutableStateOf(false) }
                Box(modifier) {
                    if ((content.blurhash != null || content.thumbhash != null) && !shown) {
                        DisplayBlurHash(content.blurhash, null, ContentScale.Crop, Modifier.matchParentSize(), thumbhash = content.thumbhash)
                    }
                    // With no known shape the image itself sizes the card, so it must not just match it.
                    MediaImage(
                        url,
                        content.description,
                        contentScale,
                        // Capped like its box, so the image decodes at the height the box draws it.
                        if (ratio != null) Modifier.matchParentSize() else Modifier.fillMaxWidth().heightIn(max = MaxInlineMediaHeight),
                        shapeUnknown = ratio == null,
                        onShown = { shown = it },
                        blurhash = content.blurhash,
                        thumbhash = content.thumbhash,
                        // A gallery cell fixes its size but gives children no minimum height, so
                        // the card must fill it or it reads the slot as shapeless and draws a row.
                        failureModifier =
                            when {
                                ratio != null -> Modifier.matchParentSize()
                                contentScale == ContentScale.Crop -> Modifier.fillMaxSize()
                                else -> Modifier.fillMaxWidth()
                            },
                    )
                }
            }
        }

        if (showViewer) {
            MediaViewerDialog(content, images, source, cornerRadius) { showViewer = false }
        }
    }

    /**
     * An inline image, animated when it is a GIF, filling [modifier]. With [shapeUnknown] nothing
     * sizes the slot until the image decodes, so it would be zero pixels tall while loading: the URL
     * with a loading symbol holds the place, as on Android. When the load fails, a
     * [MediaFailureCard] takes the slot (a compact row when the shape is unknown) and says why.
     */
    @Composable
    private fun MediaImage(
        url: String,
        description: String?,
        contentScale: ContentScale,
        modifier: Modifier,
        shapeUnknown: Boolean = false,
        onShown: (Boolean) -> Unit = {},
        blurhash: String? = null,
        thumbhash: String? = null,
        failureModifier: Modifier = modifier,
    ) {
        // A `.gif`, or an image whose file turned out to hold frames (an animated WebP): played by
        // the GIF player, since Coil here draws only the first frame.
        var animated by remember(url) { mutableStateOf(AnimatedImageProbe.isAnimated(url)) }
        val scope = rememberCoroutineScope()
        // Bumped by Retry: a new key starts the load over.
        var attempt by remember(url) { mutableIntStateOf(0) }
        var failure by remember(url) { mutableStateOf<MediaLoadFailure?>(null) }

        key(attempt) {
            if (animated) {
                AnimatedGifImage(
                    url = url,
                    contentDescription = description,
                    // The blurhash stays under it until its first frame is in.
                    onShown = onShown,
                    modifier = modifier,
                    contentScale = contentScale,
                    onFailure = { failure = mediaLoadFailureOf(it) },
                )
            } else {
                // Null outside a share-as-image capture.
                val captureTracker = rememberCaptureLoadingTracker(url)
                var loadState by remember(url) { mutableStateOf<AsyncImagePainter.State?>(null) }
                AsyncImage(
                    model = url,
                    contentDescription = description,
                    modifier = modifier,
                    contentScale = contentScale,
                    onState = { state ->
                        onShown(state is AsyncImagePainter.State.Success)
                        when (state) {
                            is AsyncImagePainter.State.Success -> {
                                val image = state.result.image
                                MediaAspectRatioCache.add(url, image.width, image.height)
                                if (AnimatedImageProbe.needsProbe(url)) {
                                    val diskCacheKey = state.result.diskCacheKey
                                    scope.launch { if (AnimatedImageProbe.probe(url, diskCacheKey)) animated = true }
                                }
                            }
                            is AsyncImagePainter.State.Error -> failure = mediaLoadFailureOf(state.result.throwable)
                            else -> {}
                        }
                        loadState = state
                        captureTracker?.invoke(state)
                    },
                )
                if (shapeUnknown && loadState !is AsyncImagePainter.State.Success && loadState !is AsyncImagePainter.State.Error) {
                    WaitAndDisplay { DisplayUrlWithLoadingSymbol(url) }
                }
            }
        }

        failure?.let {
            MediaFailureCard(
                url = url,
                failure = it,
                modifier = failureModifier,
                animated = animated,
                blurhash = blurhash,
                thumbhash = thumbhash,
                onRetry = {
                    failure = null
                    attempt++
                },
            )
        }
    }

    @Composable
    override fun PdfViewerDialog(
        content: MediaUrlPdf,
        onDismiss: () -> Unit,
        accountViewModel: AccountViewModel,
    ) = DesktopPdfViewer(content, accountViewModel, onDismiss)

    @Composable
    override fun ZoomableImageDialog(
        imageUrl: BaseMediaContent,
        allImages: ImmutableList<BaseMediaContent>,
        source: ZoomSourceAnchor?,
        onDismiss: () -> Unit,
        accountViewModel: AccountViewModel,
    ) = MediaViewerDialog(imageUrl, allImages, source, 0.dp, onDismiss)

    /**
     * The full-size viewer over the window. The media grows out of [source] (window
     * coordinates, with [sourceCornerRadius]) and shrinks back into it on close, as on the phone.
     * The dialog's own scrim, open animation and insets are off: the viewer fades its backdrop with
     * the transition, and must sit exactly over the window for the bounds to line up.
     */
    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun MediaViewerDialog(
        imageUrl: BaseMediaContent,
        allImages: ImmutableList<BaseMediaContent>,
        source: ZoomSourceAnchor?,
        sourceCornerRadius: Dp,
        onDismiss: () -> Unit,
    ) {
        val viewable = remember(allImages) { allImages.filter { it.mediaUrl() != null } }
        val urls = remember(viewable) { viewable.mapNotNull { it.mediaUrl() } }
        val start = remember(urls, imageUrl) { urls.indexOf(imageUrl.mediaUrl()).coerceAtLeast(0) }
        if (urls.isEmpty()) return

        // Closes into the thumbnail of the media on screen, not the one clicked: after paging to
        // another image, that one's own thumbnail, or a fade when the note doesn't show it.
        var shown by remember { mutableIntStateOf(start) }
        val group = LocalZoomSourceGroup.current
        val transition =
            rememberZoomTransition(
                source = { zoomSourceFor(viewable.getOrNull(shown), viewable.getOrNull(start), source, group) },
                sourceCornerRadius = sourceCornerRadius,
                onDismissed = onDismiss,
            )

        Dialog(
            onDismissRequest = transition::dismiss,
            properties =
                DialogProperties(
                    usePlatformDefaultWidth = false,
                    usePlatformInsets = false,
                    scrimColor = Color.Transparent,
                    animateTransition = false,
                ),
        ) {
            Box(Modifier.fillMaxSize()) {
                LightboxOverlay(urls = urls, initialIndex = start, onDismiss = transition::dismiss, transition = transition, onIndexChanged = { shown = it })
            }
        }
    }

    /**
     * A GIF (or AVIF) in an image slot, such as a profile banner: drawn as an image, looping, with no
     * player controls and no sound. With [ContentScale.Crop] it fills the slot the caller sized;
     * otherwise it takes the inline image size.
     */
    @Composable
    override fun GifVideoView(
        videoUri: String,
        contentDescription: String?,
        dimensions: DimensionTag?,
        blurhash: String?,
        roundedCorner: Boolean,
        contentScale: ContentScale,
        onDialog: (() -> Unit)?,
        accountViewModel: AccountViewModel,
        thumbhash: String?,
    ) {
        val shape = if (roundedCorner) RoundedCornerShape(12.dp) else RoundedCornerShape(0.dp)
        val ratio = MediaAspectRatioCache.videoRatio(videoUri, dimensions.ratioOrNull())
        val fillsSlot = contentScale == ContentScale.Crop
        val modifier =
            (if (fillsSlot) Modifier.fillMaxSize() else Modifier.inlineImageSize(ratio, MaxInlineMediaHeight))
                .mediaClip(shape)
                .let { if (onDialog != null) it.clickable { onDialog() } else it }
        Box(modifier) {
            if (blurhash != null || thumbhash != null) {
                DisplayBlurHash(blurhash, null, ContentScale.Crop, Modifier.matchParentSize(), thumbhash = thumbhash)
            }
            // With no known shape the image itself sizes the box, so it must not just match it.
            MediaImage(
                videoUri,
                contentDescription,
                contentScale,
                if (fillsSlot || ratio != null) Modifier.matchParentSize() else Modifier.fillMaxWidth().heightIn(max = MaxInlineMediaHeight),
                shapeUnknown = !fillsSlot && ratio == null,
                blurhash = blurhash,
                thumbhash = thumbhash,
            )
        }
    }

    @Composable
    override fun AnimatedImage(
        url: String,
        contentDescription: String?,
        contentScale: ContentScale,
        modifier: Modifier,
        onError: () -> Unit,
        local: Boolean,
    ) = AnimatedGifImage(url = url, contentDescription = contentDescription, modifier = modifier, contentScale = contentScale, onError = onError, local = local)

    @Composable
    override fun VideoView(
        videoUri: String,
        mimeType: String?,
        title: String?,
        artworkUri: String?,
        authorName: String?,
        roundedCorner: Boolean,
        contentScale: ContentScale,
        nostrUriCallback: String?,
        isLiveStream: Boolean,
        accountViewModel: AccountViewModel,
    ) {
        val cornerRadius = if (roundedCorner) 12.dp else 0.dp
        val shape = RoundedCornerShape(cornerRadius)
        // Audio keeps its player: there is no frame to show.
        if (LocalMediaCapture.current != null && declaredAsAudio(mimeType, videoUri) != true) {
            CapturedVideoStill(videoUri, artworkUri, isLiveStream, accountViewModel, MediaAspectRatioCache.get(videoUri), null, null, shape, title)
            return
        }
        val source = rememberZoomSourceAnchor()
        DesktopVideoPlayer(
            url = videoUri,
            modifier = Modifier.fillMaxWidth().heightIn(max = MaxInlineMediaHeight),
            shape = shape,
            pictureSource = source,
            posterUrl = artworkUri,
            isLive = isLiveStream,
            onFullscreen = { position -> playFullscreen(videoUri, position, source, cornerRadius) },
            autoPlayWhenVisible = accountViewModel.settings.autoPlayVideos(),
            pauseWhenHidden = true,
            loadOnDemand = !accountViewModel.autoStartVideoPlayback(),
            sizeBytes = rememberMediaSize(videoUri, mediaKindOf(mimeType, videoUri), accountViewModel, mimeType, held = !accountViewModel.autoStartVideoPlayback()),
        )
    }

    // The shared video engine plays the picked file (see DesktopTrimPreviewPlayer).
    override val canPlayTrimPreview: Boolean get() = true

    @Composable
    override fun TrimPreviewPlayer(
        videoUri: String,
        startMs: Long,
        endMs: Long,
        durationMs: Long,
        onPositionMs: (Long) -> Unit,
        modifier: Modifier,
    ) = DesktopTrimPreviewPlayer(videoUri, startMs, endMs, durationMs, onPositionMs, modifier)

    @Composable
    override fun FullscreenVideoView(
        videoUri: String,
        mimeType: String?,
        contentScale: ContentScale,
        modifier: Modifier,
        controllerVisible: MutableState<Boolean>,
        accountViewModel: AccountViewModel,
    ) {
        DesktopVideoPlayer(url = videoUri, modifier = modifier, autoPlay = true)
    }

    @Composable
    override fun UrlPreview(
        url: String,
        urlText: String,
        callbackUri: String?,
        accountViewModel: AccountViewModel,
        nav: INav?,
    ) = SharedLoadUrlPreview(url, urlText, callbackUri, accountViewModel, nav)

    override fun loadUrlPreview(
        url: String,
        accountViewModel: AccountViewModel,
        onResult: suspend (UrlPreviewState) -> Unit,
    ) = accountViewModel.urlPreview(url, onResult)

    @Composable
    override fun rememberUrlPreviewState(
        url: String,
        accountViewModel: AccountViewModel,
    ): UrlPreviewState = sharedRememberUrlPreviewState(url, accountViewModel)

    override fun warmUrlPreview(
        url: String,
        accountViewModel: AccountViewModel,
    ) {
        if (UrlCachedPreviewer.cache[url] == null) accountViewModel.urlPreview(url) {}
    }

    /**
     * The desktop plays every video on one engine, which opens a video only once its card is the
     * one in the middle of the window, so each started downloading only then. These open ahead,
     * paused, unless videos load only on a click.
     */
    override fun warmVideos(
        owner: Any,
        urls: List<String>,
        accountViewModel: AccountViewModel,
    ) {
        GlobalMediaPlayer.warmVideos(owner, if (accountViewModel.settings.startVideoPlayback()) urls else emptyList())
    }

    @Composable
    override fun LocationPreviewMap(
        latitude: Double,
        longitude: Double,
        aspectRatio: Float,
        pinColor: Color?,
        pinEmoji: String?,
        pinAlpha: Float,
        modifier: Modifier,
        zoom: Double?,
    ) = TileLocationPreviewMap(
        latitude = latitude,
        longitude = longitude,
        modifier = modifier,
        zoom = zoom,
        aspectRatio = aspectRatio,
        pinColor = pinColor,
        pinEmoji = pinEmoji,
        pinAlpha = pinAlpha,
    )

    @Composable
    override fun RenderAudioPlayer(
        mediaUrl: String,
        title: String?,
        mimeType: String?,
        waveform: WaveformData?,
        accountViewModel: AccountViewModel,
    ) = AudioPlayer(url = mediaUrl, modifier = Modifier.fillMaxWidth(), title = title, mimeType = mimeType, waveform = waveform)

    @Composable
    override fun RenderAudioWithWaveform(
        mediaUrl: String,
        title: String?,
        mimeType: String?,
        waveform: WaveformData?,
        note: Note,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) {
        val event = note.event
        val callbackUri = remember(note) { note.toNostrUri() }
        val hasHashtags = remember(event) { event?.hasHashtags() == true }
        Column(Modifier.fillMaxWidth()) {
            AudioPlayer(
                url = mediaUrl,
                modifier = Modifier.fillMaxWidth(),
                title = title,
                artist = note.author?.toBestDisplayName(),
                mimeType = mimeType,
                waveform = waveform,
            )
            if (event != null && hasHashtags) DisplayUncitedHashtags(event, callbackUri, accountViewModel, nav)
        }
    }

    @Composable
    override fun MusicTrackAudioPlayer(
        audioUrl: String,
        mimeType: String?,
        title: String?,
        note: Note,
        borderModifier: Modifier,
        accountViewModel: AccountViewModel,
    ) = AudioPlayer(
        url = audioUrl,
        modifier = borderModifier.fillMaxWidth(),
        title = title,
        mimeType = mimeType,
        // Kind 36787 carries no waveform: the same synthetic bars Android draws, keyed by the track.
        seed = note.idHex,
        // borderModifier shapes the strip to join the cover above it.
        shape = RectangleShape,
    )

    /**
     * Audio has no picture for the video frame to show, so it plays in the audio card: its cover
     * with the waveform scrubber over its foot, or just the waveform when it has no cover.
     * Anything else is a video.
     */
    @Composable
    override fun NoteMediaView(
        mediaUri: String,
        isAudio: Boolean?,
        title: String?,
        coverUri: String?,
        waveform: WaveformData?,
        contentScale: ContentScale,
        note: Note,
        accountViewModel: AccountViewModel,
    ) {
        // The URL decides when it can (an audio kind may still carry a video file); HLS and a bare
        // Blossom hash can't say, so the event kind does. An `.mp4` is read first: it may be audio only.
        val tracks = rememberMediaTracks(mediaUri, null, accountViewModel)
        val audio =
            when (tracks) {
                MediaTracks.AUDIO_ONLY -> true
                MediaTracks.HAS_VIDEO -> false
                else -> declaredAsAudio(null, mediaUri) ?: isAudio ?: false
            }
        if (audio) {
            AudioPlayer(
                url = mediaUri,
                modifier = Modifier.fillMaxWidth(),
                title = title,
                artist = note.author?.toBestDisplayName(),
                waveform = waveform,
                artworkUrl = coverUri,
                sizeBytes = rememberMediaSize(mediaUri, MediaKind.AUDIO, accountViewModel, held = !accountViewModel.autoStartVideoPlayback()),
            )
        } else {
            VideoView(
                videoUri = mediaUri,
                mimeType = null,
                title = title,
                artworkUri = coverUri,
                authorName = note.author?.toBestDisplayName(),
                roundedCorner = true,
                contentScale = contentScale,
                nostrUriCallback = note.toNostrUri(),
                isLiveStream = false,
                accountViewModel = accountViewModel,
            )
        }
    }

    @Composable
    override fun PodcastEpisodeAudioPlayer(
        audio: PodcastAudio,
        note: Note,
        title: String?,
        image: String?,
        borderModifier: Modifier,
        accountViewModel: AccountViewModel,
    ) = PodcastEpisodePlayer(
        audio = audio,
        note = note,
        title = title,
        borderModifier = borderModifier,
        accountViewModel = accountViewModel,
    )

    @Composable
    override fun EpisodeAudioPlayer(
        audioUrl: String,
        mimeType: String?,
        title: String?,
        image: String?,
        note: Note,
        startAtSeconds: Long?,
        speed: Float,
        control: EpisodeControl,
        onPlayhead: (EpisodePlayhead) -> Unit,
        accountViewModel: AccountViewModel,
    ) = DesktopEpisodeAudioPlayer(audioUrl, mimeType, title, image, note, startAtSeconds, speed, control, onPlayhead)

    // Git events: the same renderers Android uses (shared, JVM-only for the repository browser).

    @Composable
    override fun RenderGitRepositoryEvent(
        baseNote: Note,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = SharedRenderGitRepositoryEvent(baseNote, accountViewModel, nav)

    @Composable
    override fun RenderGitPatchEvent(
        baseNote: Note,
        makeItShort: Boolean,
        canPreview: Boolean,
        quotesLeft: Int,
        backgroundColor: MutableState<Color>,
        editState: State<GenericLoadable<EditState>>,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = SharedRenderGitPatchEvent(baseNote, makeItShort, canPreview, quotesLeft, backgroundColor, editState, accountViewModel, nav)

    @Composable
    override fun RenderGitIssueEvent(
        baseNote: Note,
        makeItShort: Boolean,
        canPreview: Boolean,
        quotesLeft: Int,
        backgroundColor: MutableState<Color>,
        editState: State<GenericLoadable<EditState>>,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = SharedRenderGitIssueEvent(baseNote, makeItShort, canPreview, quotesLeft, backgroundColor, editState, accountViewModel, nav)

    @Composable
    override fun RenderGitPullRequestEvent(
        baseNote: Note,
        makeItShort: Boolean,
        canPreview: Boolean,
        quotesLeft: Int,
        backgroundColor: MutableState<Color>,
        editState: State<GenericLoadable<EditState>>,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = SharedRenderGitPullRequestEvent(baseNote, makeItShort, canPreview, quotesLeft, backgroundColor, editState, accountViewModel, nav)

    @Composable
    override fun RenderGitPullRequestUpdateEvent(
        baseNote: Note,
        makeItShort: Boolean,
        canPreview: Boolean,
        quotesLeft: Int,
        backgroundColor: MutableState<Color>,
        accountViewModel: AccountViewModel,
        nav: INav,
    ) = SharedRenderGitPullRequestUpdateEvent(baseNote, makeItShort, canPreview, quotesLeft, backgroundColor, accountViewModel, nav)
}

/**
 * The shared PDF reader in a full-window dialog, with page buttons for the mouse (it can't drag the
 * pager) and a button that saves the file. Escape closes it; the arrow and page keys turn pages.
 */
@Composable
private fun DesktopPdfViewer(
    content: MediaUrlPdf,
    accountViewModel: AccountViewModel,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            PdfViewerContent(content = content, accountViewModel = accountViewModel, onDismiss = onDismiss, showPageButtons = true) {
                OutlinedButton(
                    // The view model's scope, not the dialog's: closing the viewer must not cancel a
                    // download the user started.
                    onClick = {
                        accountViewModel.viewModelScope.launch {
                            SaveMediaAction.saveMedia(content.url, extractFilename(content.url))
                        }
                    },
                    contentPadding = PaddingValues(horizontal = Size5dp),
                    colors = ButtonDefaults.outlinedButtonColors().copy(containerColor = MaterialTheme.colorScheme.background),
                ) {
                    Icon(
                        symbol = MaterialSymbols.Download,
                        modifier = Size20Modifier,
                        contentDescription = stringRes(Res.string.save),
                    )
                }
            }
        }
    }
}

/**
 * The size of an image shown in a note: as wide as the column and at most [maxHeight] tall, at the
 * ratio [dim] declares. A photo too tall for the column's width at that height narrows instead,
 * centered: forcing the full width left aspectRatio no size that fit, so it measured past the height
 * cap and the slot centered the overflow over the text above and the reactions below.
 */
internal fun Modifier.inlineImageSize(
    dim: DimensionTag?,
    maxHeight: Dp,
): Modifier = inlineImageSize(dim.ratioOrNull(), maxHeight)

/**
 * The size of a [ContentScale.Crop] image: the whole cell its caller sized, when the cell has a
 * height (a gallery cell, a grid tile), so the picture covers it whatever its own shape. A gallery
 * gives both of its cells the first picture's shape; sized by its own ratio, a second picture of
 * another shape left part of its cell empty. With no height to fill it sizes like [inlineImageSize].
 */
internal fun Modifier.croppedImageSize(
    ratio: Float?,
    maxHeight: Dp,
): Modifier =
    layout { measurable, constraints ->
        if (constraints.hasBoundedHeight && constraints.hasBoundedWidth) {
            val placeable = measurable.measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
            layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
        } else if (constraints.hasBoundedWidth) {
            val width = constraints.maxWidth
            val cap = maxHeight.roundToPx()
            val known = ratio?.takeIf { it > 0f && it.isFinite() }
            if (known != null) {
                // As inlineImageSize: full width at the ratio, narrowed and centered past the height cap.
                val fullWidthHeight = (width / known).roundToInt()
                val height = minOf(fullWidthHeight, cap)
                val imageWidth = if (fullWidthHeight > cap) (cap * known).roundToInt().coerceAtMost(width) else width
                val placeable = measurable.measure(Constraints.fixed(imageWidth, height))
                layout(width, height) { placeable.placeRelative((width - imageWidth) / 2, 0) }
            } else {
                val placeable = measurable.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = cap))
                layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
            }
        } else {
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
        }
    }

/** [inlineImageSize] for a width-to-height [ratio], or null when the shape is unknown. */
internal fun Modifier.inlineImageSize(
    ratio: Float?,
    maxHeight: Dp,
): Modifier {
    val known = ratio?.takeIf { it > 0f && it.isFinite() }
    return if (known != null) {
        fillMaxWidth()
            .wrapContentWidth(Alignment.CenterHorizontally)
            .heightIn(max = maxHeight)
            .aspectRatio(known, matchHeightConstraintsFirst = false)
    } else {
        fillMaxWidth().heightIn(max = maxHeight)
    }
}

private fun DimensionTag?.ratioOrNull(): Float? = this?.mediaRatioOrNull()
