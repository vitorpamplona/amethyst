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
package com.vitorpamplona.amethyst.ui.screen.loggedIn.video.hls

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.davotoula.lightcompressor.hls.HlsLadder
import com.davotoula.lightcompressor.utils.CompressorUtils
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.cancel
import com.vitorpamplona.amethyst.commons.resources.content_warning
import com.vitorpamplona.amethyst.commons.resources.file_server
import com.vitorpamplona.amethyst.commons.resources.hls_change_video
import com.vitorpamplona.amethyst.commons.resources.hls_codec_fallback_notice
import com.vitorpamplona.amethyst.commons.resources.hls_codec_h264
import com.vitorpamplona.amethyst.commons.resources.hls_codec_h265
import com.vitorpamplona.amethyst.commons.resources.hls_codec_label
import com.vitorpamplona.amethyst.commons.resources.hls_content_warning_reason_placeholder
import com.vitorpamplona.amethyst.commons.resources.hls_description_label
import com.vitorpamplona.amethyst.commons.resources.hls_description_placeholder
import com.vitorpamplona.amethyst.commons.resources.hls_done
import com.vitorpamplona.amethyst.commons.resources.hls_pick_video_helper
import com.vitorpamplona.amethyst.commons.resources.hls_pick_video_primary
import com.vitorpamplona.amethyst.commons.resources.hls_publish_button
import com.vitorpamplona.amethyst.commons.resources.hls_publishing_header_format
import com.vitorpamplona.amethyst.commons.resources.hls_renditions_label
import com.vitorpamplona.amethyst.commons.resources.hls_renditions_source_format
import com.vitorpamplona.amethyst.commons.resources.hls_state_failure_title
import com.vitorpamplona.amethyst.commons.resources.hls_state_publishing
import com.vitorpamplona.amethyst.commons.resources.hls_state_success_body
import com.vitorpamplona.amethyst.commons.resources.hls_state_success_title
import com.vitorpamplona.amethyst.commons.resources.hls_state_transcoding_format
import com.vitorpamplona.amethyst.commons.resources.hls_state_uploaded_format
import com.vitorpamplona.amethyst.commons.resources.hls_state_uploading_format
import com.vitorpamplona.amethyst.commons.resources.hls_state_uploading_idle
import com.vitorpamplona.amethyst.commons.resources.hls_state_uploading_with_label_format
import com.vitorpamplona.amethyst.commons.resources.hls_title_label
import com.vitorpamplona.amethyst.commons.resources.hls_title_placeholder
import com.vitorpamplona.amethyst.commons.resources.hls_try_again
import com.vitorpamplona.amethyst.commons.resources.share_hls_video
import com.vitorpamplona.amethyst.commons.service.upload.HlsPublishState
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormCardShape
import com.vitorpamplona.amethyst.commons.ui.components.FormCheckboxRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormRadioRow
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSpinnerField
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.TopBarWithBackButton
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewHlsVideoScreen(
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val vm: NewHlsVideoViewModel = viewModel()
    val context = LocalContext.current

    LaunchedEffect(accountViewModel) {
        vm.load(accountViewModel.account, context)
    }

    Scaffold(
        topBar = {
            TopBarWithBackButton(
                caption = stringRes(Res.string.share_hls_video),
                nav = nav,
            )
        },
    ) { padding ->
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePaddingSafe(),
        ) {
            NewHlsVideoBody(vm, nav)
        }
    }
}

@Composable
private fun NewHlsVideoBody(
    vm: NewHlsVideoViewModel,
    nav: INav,
) {
    val publishState by vm.state.collectAsState()

    when (val state = publishState) {
        is HlsPublishState.Idle -> IdleBody(vm)

        is HlsPublishState.Transcoding,
        is HlsPublishState.Uploading,
        is HlsPublishState.Publishing,
        -> ProgressBody(vm, state)

        is HlsPublishState.Success -> SuccessBody(vm, state, nav)

        is HlsPublishState.Failure -> FailureBody(vm, state)
    }
}

@Composable
private fun IdleBody(vm: NewHlsVideoViewModel) {
    val context = LocalContext.current

    val pickLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            vm.onVideoPicked(uri, metadata = null)
        }

    // Probe source metadata in the background whenever pickedUri flips to a new Uri.
    LaunchedEffect(vm.pickedUri) {
        val uri = vm.pickedUri ?: return@LaunchedEffect
        if (vm.sourceMetadata != null) return@LaunchedEffect
        val probed = probeSourceMetadata(context, uri)
        if (probed != null) vm.onVideoPicked(uri, probed)
    }

    FormScreenColumn {
        val pickedUri = vm.pickedUri
        if (pickedUri == null) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                EmptyPickVideoCard(
                    onClick = {
                        pickLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                        )
                    },
                )
                Text(
                    text = stringRes(Res.string.hls_pick_video_helper),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        } else {
            PickedVideoCard(
                vm = vm,
                onChange = {
                    vm.clearPickedVideo()
                    pickLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                    )
                },
            )
            FormFields(vm)
            Button(
                onClick = { vm.publish(context) },
                enabled = vm.title.isNotBlank() && vm.selectedServer != null && vm.selectedRenditionLabels.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringRes(Res.string.hls_publish_button))
            }
        }
    }
}

@Composable
private fun EmptyPickVideoCard(onClick: () -> Unit) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(200.dp)
                .clip(FormCardShape)
                .clickable(onClick = onClick),
        shape = FormCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                symbol = MaterialSymbols.VideoLibrary,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringRes(Res.string.hls_pick_video_primary),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
private fun PickedVideoCard(
    vm: NewHlsVideoViewModel,
    onChange: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = FormCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                symbol = MaterialSymbols.VideoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = vm.pickedUri?.lastPathSegment ?: "Video",
                    style = MaterialTheme.typography.bodyLarge,
                )
                val meta = vm.sourceMetadata
                if (meta != null) {
                    val duration = "${meta.durationSeconds / 60}:${(meta.durationSeconds % 60).toString().padStart(2, '0')}"
                    Text(
                        text = "$duration · ${meta.width}×${meta.height} · ${formatSize(meta.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onChange) {
                Text(stringRes(Res.string.hls_change_video))
            }
        }
    }
}

@Composable
private fun FormFields(vm: NewHlsVideoViewModel) {
    FormSection {
        LabeledField(Res.string.hls_title_label) {
            FormProseField(
                value = vm.title,
                onValueChange = { vm.title = it },
                placeholder = stringRes(Res.string.hls_title_placeholder),
                minLines = 1,
                maxLines = 1,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
        }

        LabeledField(Res.string.hls_description_label) {
            FormProseField(
                value = vm.description,
                onValueChange = { vm.description = it },
                placeholder = stringRes(Res.string.hls_description_placeholder),
                minLines = 3,
            )
        }

        // Content warning: a switch, and the optional reason right under it while it is on.
        FormCard {
            FormSwitchRow(
                title = stringRes(Res.string.content_warning),
                checked = vm.sensitiveContent,
                onCheckedChange = { vm.sensitiveContent = it },
                icon = MaterialSymbols.Warning,
            )
            if (vm.sensitiveContent) {
                Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    FormTextField(
                        value = vm.contentWarningReason,
                        onValueChange = { vm.contentWarningReason = it },
                        placeholder = stringRes(Res.string.hls_content_warning_reason_placeholder),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                }
            }
        }
    }

    // Server picker — reads the user's configured Blossom servers from the account
    FormSection {
        val servers by vm.availableServers.collectAsState()
        val serverOptions =
            remember(servers) {
                servers.map { TitleExplainer(it.name, it.baseUrl) }.toImmutableList()
            }
        LabeledField(Res.string.file_server) {
            FormSpinnerField(
                placeholder = vm.selectedServer?.name ?: servers.firstOrNull()?.name ?: "",
                options = serverOptions,
                onSelect = { index -> servers.getOrNull(index)?.let { vm.selectedServer = it } },
                leadingIcon = MaterialSymbols.Storage,
            )
        }
    }

    CodecToggle(
        useH265 = vm.useH265,
        onChange = { vm.useH265 = it },
    )

    // Renditions — user can toggle which rungs to upload
    RenditionsCheckboxes(vm)
}

@Composable
private fun CodecToggle(
    useH265: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val hevcSupported = remember { CompressorUtils.isHevcEncodingSupported() }

    FormSection(
        title = stringRes(Res.string.hls_codec_label),
        subtitle = if (!hevcSupported) stringRes(Res.string.hls_codec_fallback_notice) else null,
    ) {
        FormCard {
            Column(Modifier.selectableGroup()) {
                FormRadioRow(
                    title = stringRes(Res.string.hls_codec_h265),
                    selected = useH265 && hevcSupported,
                    onClick = { onChange(true) },
                    enabled = hevcSupported,
                )
                FormDivider()
                FormRadioRow(
                    title = stringRes(Res.string.hls_codec_h264),
                    selected = !useH265 || !hevcSupported,
                    onClick = { onChange(false) },
                )
            }
        }
    }
}

@Composable
private fun RenditionsCheckboxes(vm: NewHlsVideoViewModel) {
    val metadata = vm.sourceMetadata
    val sourceShortSide = metadata?.let { minOf(it.width, it.height) }

    FormSection(
        title = stringRes(Res.string.hls_renditions_label),
        subtitle = metadata?.let { stringRes(Res.string.hls_renditions_source_format, it.width, it.height) },
    ) {
        FormCard {
            HlsLadder.default().renditions.forEachIndexed { index, rendition ->
                val label = rendition.resolution.label
                val aboveSource = sourceShortSide != null && rendition.resolution.shortSide > sourceShortSide
                val enabled = !aboveSource
                val checked = label in vm.selectedRenditionLabels && !aboveSource

                if (index > 0) FormDivider()
                FormCheckboxRow(
                    title = label,
                    checked = checked,
                    enabled = enabled,
                    onCheckedChange = {
                        vm.selectedRenditionLabels =
                            if (it) vm.selectedRenditionLabels + label else vm.selectedRenditionLabels - label
                    },
                )
            }
        }
    }
}

@Composable
private fun ProgressBody(
    vm: NewHlsVideoViewModel,
    state: HlsPublishState,
) {
    // Keep the screen awake while transcoding/uploading/publishing. An HLS publish can take
    // many minutes; if the default lock timer fires mid-flow, the app backgrounds, and
    // MediaCodec + the OkHttp upload get throttled by the OS. Scoped to this composable so
    // the flag clears automatically when publish completes or the user navigates away.
    // Keyed on the view instance so that a configuration change (rotation, theme switch)
    // that remounts the activity with a new view re-applies the flag to the fresh view.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 24.dp),
    ) {
        Text(
            text = stringRes(Res.string.hls_publishing_header_format, vm.title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(24.dp))

        PhaseRow(
            label = stringRes(Res.string.hls_state_transcoding_format, (state as? HlsPublishState.Transcoding)?.currentLabel?.ifBlank { "…" } ?: "…"),
            active = state is HlsPublishState.Transcoding,
            done = state is HlsPublishState.Uploading || state is HlsPublishState.Publishing,
            progressFraction = (state as? HlsPublishState.Transcoding)?.percent?.let { it / 100f },
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

        // Persist the last-observed upload count across transitions so the Uploading row
        // doesn't flicker back to "0 of 0" whenever state flips to Transcoding (between
        // renditions) or Publishing (after the last upload). The counter should read
        // monotonically: 1 of N → 2 of N → … → N of N as uploads actually complete.
        var lastDone by remember { mutableIntStateOf(0) }
        var lastTotal by remember { mutableIntStateOf(0) }
        var lastFileFraction by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(state) {
            if (state is HlsPublishState.Uploading) {
                lastDone = state.done
                lastTotal = state.total
                lastFileFraction = state.currentFileFraction
            }
        }

        // Per-file bar: each upload fills the whole 0→100% width, then the next upload
        // starts fresh. Overall progress is carried by the "Uploaded X of N" counter text,
        // so the bar can focus on showing strong visible motion for the currently in-flight
        // file. The row is only active during actual uploads (PhaseRow hides the bar
        // otherwise), so there's no transcoding-gap lingering to worry about.
        val uploadingFraction =
            if (lastTotal > 0) lastFileFraction.coerceIn(0f, 1f) else null
        val uploadingLabel =
            when {
                // Currently in flight: present-tense, file label in the line.
                state is HlsPublishState.Uploading && state.currentLabel.isNotBlank() -> {
                    stringRes(
                        Res.string.hls_state_uploading_with_label_format,
                        state.currentLabel,
                        state.done,
                        state.total,
                    )
                }

                // Currently in flight, no file label (unreachable in practice — orchestrator
                // always sets a label — but kept for completeness).
                state is HlsPublishState.Uploading -> {
                    stringRes(Res.string.hls_state_uploading_format, state.done, state.total)
                }

                // Between uploads or after all uploads finish: past-tense, monotonic count.
                // The last uploaded file's index sticks on screen while the transcoder
                // works on the next rendition, and lands on "Uploaded N of N" when the row
                // flips to its checkmark/done state.
                lastTotal > 0 -> {
                    stringRes(Res.string.hls_state_uploaded_format, lastDone, lastTotal)
                }

                // Nothing has started uploading yet (very beginning of publish flow).
                else -> {
                    stringRes(Res.string.hls_state_uploading_idle)
                }
            }
        PhaseRow(
            label = uploadingLabel,
            active = state is HlsPublishState.Uploading,
            done = state is HlsPublishState.Publishing,
            progressFraction = uploadingFraction,
        )

        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

        PhaseRow(
            label = stringRes(Res.string.hls_state_publishing),
            active = state is HlsPublishState.Publishing,
            done = false,
            progressFraction = null,
        )

        Spacer(Modifier.height(32.dp))

        OutlinedButton(
            onClick = { vm.cancel() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringRes(Res.string.cancel))
        }
    }
}

@Composable
private fun PhaseRow(
    label: String,
    active: Boolean,
    done: Boolean,
    progressFraction: Float?,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            done -> {
                Icon(
                    symbol = MaterialSymbols.CheckCircle,
                    contentDescription = null,
                    tint = Color(0xFF22C55E),
                    modifier = Modifier.size(20.dp),
                )
            }

            active -> {
                Spacer(
                    Modifier
                        .size(20.dp)
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(10.dp)),
                )
            }

            else -> {
                Spacer(Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (active && progressFraction != null) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { progressFraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SuccessBody(
    vm: NewHlsVideoViewModel,
    state: HlsPublishState.Success,
    nav: INav,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            symbol = MaterialSymbols.CheckCircle,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = Color(0xFF22C55E),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringRes(Res.string.hls_state_success_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringRes(Res.string.hls_state_success_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Text(
            text = state.masterUrl,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        Button(
            onClick = {
                vm.reset()
                nav.popBack()
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringRes(Res.string.hls_done))
        }
    }
}

@Composable
private fun FailureBody(
    vm: NewHlsVideoViewModel,
    state: HlsPublishState.Failure,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            symbol = MaterialSymbols.Error,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.error,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringRes(Res.string.hls_state_failure_title),
            style = MaterialTheme.typography.headlineSmall,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = { vm.reset() },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringRes(Res.string.hls_try_again))
        }
    }
}

private suspend fun probeSourceMetadata(
    context: android.content.Context,
    uri: Uri,
): HlsSourceMetadata? =
    withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return@withContext null
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return@withContext null
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val (w, h) = if (rotation == 90 || rotation == 270) height to width else width to height
            val size =
                context.contentResolver
                    .openFileDescriptor(uri, "r")
                    ?.use { it.statSize } ?: 0L
            HlsSourceMetadata(
                width = w,
                height = h,
                durationSeconds = (durationMs / 1000).toInt(),
                sizeBytes = size,
            )
        } catch (_: Exception) {
            null
        } finally {
            val _ = runCatching { retriever.release() }
        }
    }

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "—"
    val mb = bytes.toDouble() / (1024 * 1024)
    return if (mb >= 1) {
        String.format(Locale.getDefault(), "%.1f MB", mb)
    } else {
        String.format(Locale.getDefault(), "%.0f KB", bytes / 1024.0)
    }
}
