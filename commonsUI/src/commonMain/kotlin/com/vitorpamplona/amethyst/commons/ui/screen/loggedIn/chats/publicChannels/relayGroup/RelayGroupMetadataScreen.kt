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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.publicChannels.relayGroup

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.model.navigation.Route
import com.vitorpamplona.amethyst.commons.model.nip29RelayGroups.RelayGroupChannel
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.buzz_channel_create_title
import com.vitorpamplona.amethyst.commons.resources.buzz_channel_field_topic
import com.vitorpamplona.amethyst.commons.resources.buzz_channel_flag_private
import com.vitorpamplona.amethyst.commons.resources.buzz_channel_flag_private_desc
import com.vitorpamplona.amethyst.commons.resources.buzz_channel_flag_unlisted_desc
import com.vitorpamplona.amethyst.commons.resources.buzz_forum_create_title
import com.vitorpamplona.amethyst.commons.resources.relay_group_add_photo
import com.vitorpamplona.amethyst.commons.resources.relay_group_change_photo
import com.vitorpamplona.amethyst.commons.resources.relay_group_create_title
import com.vitorpamplona.amethyst.commons.resources.relay_group_edit_title
import com.vitorpamplona.amethyst.commons.resources.relay_group_field_about
import com.vitorpamplona.amethyst.commons.resources.relay_group_field_banner
import com.vitorpamplona.amethyst.commons.resources.relay_group_field_name
import com.vitorpamplona.amethyst.commons.resources.relay_group_field_picture
import com.vitorpamplona.amethyst.commons.resources.relay_group_field_topics
import com.vitorpamplona.amethyst.commons.resources.relay_group_field_topics_hint
import com.vitorpamplona.amethyst.commons.resources.relay_group_flag_hidden
import com.vitorpamplona.amethyst.commons.resources.relay_group_flag_hidden_desc
import com.vitorpamplona.amethyst.commons.resources.relay_group_flag_invite_only
import com.vitorpamplona.amethyst.commons.resources.relay_group_flag_invite_only_desc
import com.vitorpamplona.amethyst.commons.resources.relay_group_flag_private
import com.vitorpamplona.amethyst.commons.resources.relay_group_flag_private_desc
import com.vitorpamplona.amethyst.commons.resources.relay_group_flag_restricted
import com.vitorpamplona.amethyst.commons.resources.relay_group_flag_restricted_desc
import com.vitorpamplona.amethyst.commons.resources.relay_group_location_add
import com.vitorpamplona.amethyst.commons.resources.relay_group_location_add_desc
import com.vitorpamplona.amethyst.commons.resources.relay_group_location_clear
import com.vitorpamplona.amethyst.commons.resources.relay_group_location_manual
import com.vitorpamplona.amethyst.commons.resources.relay_group_relay_no_nip29
import com.vitorpamplona.amethyst.commons.resources.relay_group_section_discovery
import com.vitorpamplona.amethyst.commons.resources.relay_group_section_discovery_desc
import com.vitorpamplona.amethyst.commons.resources.relay_group_section_permissions
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormCardShape
import com.vitorpamplona.amethyst.commons.ui.components.FormControlRow
import com.vitorpamplona.amethyst.commons.ui.components.FormDivider
import com.vitorpamplona.amethyst.commons.ui.components.FormDividerIconIndent
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldShape
import com.vitorpamplona.amethyst.commons.ui.components.FormProseField
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenColumn
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.FormTextField
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.CreatingTopBar
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.SavingTopBar
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.GallerySelectSingleCropped
import com.vitorpamplona.amethyst.commons.ui.note.creators.uploads.studio.ImageCropShape
import com.vitorpamplona.amethyst.commons.ui.note.platform.LoadCityName
import com.vitorpamplona.amethyst.commons.ui.note.platform.LocationPreviewMap
import com.vitorpamplona.amethyst.commons.ui.platform.GeohashLocationPickerDialog
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.publicChannels.relayGroup.LoadRelayGroupChannel
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.chats.publicChannels.relayGroup.datasource.RelayGroupCardWarmupSubscription
import com.vitorpamplona.amethyst.commons.ui.state.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHash
import com.vitorpamplona.quartz.nip29RelayGroups.GroupId

/**
 * Create a new NIP-29 group on [relayUrl]: publishes kind 9007 + 9002 with every
 * metadata field the user sets (name, description, picture, and the four status
 * flags), then opens the new group. The user becomes its first admin.
 */
@Composable
fun RelayGroupCreateScreen(
    relayUrl: String,
    accountViewModel: AccountViewModel,
    nav: INav,
    // Buzz only: pre-select the `forum` channel type (the Forums section's "+" routes here with true).
    isForum: Boolean = false,
) {
    val relay = remember(relayUrl) { RelayUrlNormalizer.normalizeOrNull(relayUrl) } ?: return
    val viewModel: RelayGroupMetadataViewModel = rememberViewModel(key = "RelayGroupCreate:$relayUrl") { RelayGroupMetadataViewModel() }
    LaunchedEffect(relay) {
        viewModel.initCreate(accountViewModel, relay)
        if (isForum) viewModel.isForum = true
    }

    // A group only works if the relay actually runs NIP-29 (otherwise it stores our 9007/9002 as
    // ordinary events, never emits metadata/roster, and the "group" is a dead hex id). Gate creation
    // on the relay advertising NIP-29 in its NIP-11 `supported_nips`. Tri-state: null = still checking,
    // false = confirmed unsupported (or unreachable), true = advertised.
    val nip29Support by produceState<Boolean?>(initialValue = null, relay) {
        LocalCache.appHost.nip11Cache.loadRelayInfo(
            relay = relay,
            onInfo = { info -> value = info.supported_nips?.any { it == "29" } ?: false },
            onError = { _, _, _ -> value = false },
        )
    }

    RelayGroupMetadataScaffold(
        viewModel = viewModel,
        accountViewModel = accountViewModel,
        nav = nav,
        nip29Support = nip29Support,
        onSuccess = {
            // A new forum opens on its thread list, where its posts live — the same screen the
            // workspace list opens a forum on — not on the chat timeline a stream channel uses.
            val destination =
                if (viewModel.isForum) {
                    Route.RelayGroupThreads(viewModel.groupId, relay.url)
                } else {
                    Route.RelayGroup(viewModel.groupId, relay.url)
                }
            nav.popUpTo(destination, Route.RelayGroupCreate::class)
        },
    )
}

/**
 * Edit a group's relay-signed metadata (kind 9002, admin only). Pre-fills from the
 * group's current metadata reactively (so a late first load still populates), then
 * saves and returns.
 */
@Composable
fun RelayGroupEditScreen(
    id: String,
    relayUrl: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val relay = remember(relayUrl) { RelayUrlNormalizer.normalizeOrNull(relayUrl) } ?: return
    val groupId = remember(id, relay) { GroupId(id, relay) }
    val viewModel: RelayGroupMetadataViewModel = rememberViewModel(key = "RelayGroupEdit:${groupId.toKey()}") { RelayGroupMetadataViewModel() }

    LoadRelayGroupChannel(groupId) { channel ->
        // Keep the relay-signed metadata fresh while editing so a late load prefills.
        RelayGroupCardWarmupSubscription(channel, accountViewModel.dataSources().relayGroupCardWarmup, accountViewModel)

        val channelState by channel
            .flow()
            .metadata.stateFlow
            .collectAsStateWithLifecycle()
        val liveChannel = channelState.channel as? RelayGroupChannel ?: channel

        LaunchedEffect(liveChannel.groupId) { viewModel.initEdit(accountViewModel, liveChannel) }
        // Re-seed when the metadata event changes, unless the user has already edited.
        LaunchedEffect(liveChannel.event?.id) { viewModel.prefillFrom(liveChannel) }

        RelayGroupMetadataScaffold(
            viewModel = viewModel,
            accountViewModel = accountViewModel,
            nav = nav,
            onSuccess = { nav.popBack() },
        )
    }
}

@Composable
private fun RelayGroupMetadataScaffold(
    viewModel: RelayGroupMetadataViewModel,
    accountViewModel: AccountViewModel,
    nav: INav,
    onSuccess: () -> Unit,
    // Whether the target relay advertises NIP-29. null = still checking, false = confirmed
    // unsupported (block + warn), true = supported. Only meaningful when creating; editing an
    // existing group already implies a working relay, so callers pass true.
    nip29Support: Boolean? = true,
) {
    // NIP-29 §Subgroups relay support detection: `"nip29": { "subgroups": true }` in the NIP-11.
    val subgroupsSupported by produceState(initialValue = false, viewModel.relay) {
        val relay = viewModel.relay ?: return@produceState
        LocalCache.appHost.nip11Cache.loadRelayInfo(
            relay = relay,
            onInfo = { info -> value = info.nip29?.subgroups == true },
            onError = { _, _, _ -> value = false },
        )
    }

    var wantsToPickImage by remember { mutableStateOf(false) }
    if (wantsToPickImage) {
        GallerySelectSingleCropped(
            shape = ImageCropShape.Icon,
            uploader = accountViewModel.mediaUploader,
            onImage = { media ->
                wantsToPickImage = false
                if (media != null) viewModel.pickMedia(media)
            },
        )
    }

    val onSubmit: () -> Unit = {
        viewModel.submit(
            uploader = accountViewModel.mediaUploader,
            onSuccess = onSuccess,
            onError = accountViewModel.toastManager::toast,
        )
    }

    Scaffold(
        topBar = {
            if (viewModel.isNewGroup) {
                // The type is fixed by the caller (the community's per-section "+"), so the title names
                // it — "New forum" vs "New channel" on Buzz — rather than offering a toggle to change it.
                CreatingTopBar(
                    titleRes =
                        when {
                            !viewModel.isBuzzRelay -> Res.string.relay_group_create_title
                            viewModel.isForum -> Res.string.buzz_forum_create_title
                            else -> Res.string.buzz_channel_create_title
                        },
                    isActive = { viewModel.canPost && (nip29Support == true || viewModel.isBuzzRelay) },
                    onCancel = nav::popBack,
                    onPost = onSubmit,
                )
            } else {
                SavingTopBar(
                    titleRes = Res.string.relay_group_edit_title,
                    isActive = viewModel::canPost,
                    onCancel = nav::popBack,
                    onPost = onSubmit,
                )
            }
        },
    ) { pad ->
        Surface(
            modifier =
                Modifier
                    .padding(pad)
                    .consumeWindowInsets(pad)
                    .imePaddingSafe(),
        ) {
            FormScreenColumn {
                // The create waits for the relay's answer before it sends the rest: show it working.
                if (viewModel.isWorking) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (nip29Support == false && !viewModel.isBuzzRelay) {
                    NoNip29Warning()
                }

                FormSection {
                    if (!viewModel.isBuzzRelay) {
                        GroupImagePicker(viewModel) { wantsToPickImage = true }
                    }
                    GroupAboutFields(viewModel)
                }

                // Everything below is NIP-29 vocabulary. A Buzz relay stores only `name`, `about` and a
                // two-valued `visibility` (its 9002 handler accepts nothing else), so offering a banner, hashtags,
                // a geohash, or the invite-only/restricted/hidden flags there would be controls that look like
                // they configure the channel and are silently dropped by the relay.
                if (!viewModel.isBuzzRelay) {
                    FormSection(Res.string.relay_group_section_discovery) {
                        GroupDiscoveryFields(viewModel)
                    }
                }

                FormSection(Res.string.relay_group_section_permissions) {
                    GroupPermissionSwitches(viewModel)
                }

                // Sub-groups are a NIP-29 relation; Buzz has no parent channel. Offer the parent picker
                // only when the relay advertises `nip29: { subgroups: true }` in its NIP-11 (otherwise
                // it'd reject the `parent` tag), or when this group already has a parent so an admin
                // can still detach it.
                if (!viewModel.isBuzzRelay && (subgroupsSupported || viewModel.parentGroupId != null)) {
                    ParentGroupSection(viewModel, accountViewModel)
                }
            }
        }
    }
}

/** A warning shown when the target relay doesn't advertise NIP-29, blocking creation. */
@Composable
private fun NoNip29Warning() {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(FormFieldShape)
                .background(MaterialTheme.colorScheme.errorContainer)
                .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            symbol = MaterialSymbols.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = stringRes(Res.string.relay_group_relay_no_nip29),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

/** The tap-to-upload group avatar hero at the top of the form. */
@Composable
private fun GroupImagePicker(
    viewModel: RelayGroupMetadataViewModel,
    onPick: () -> Unit,
) {
    val picked = viewModel.pickedMedia
    val currentUrl = viewModel.picture.value.text
    val model: Any? = picked?.uri ?: currentUrl.ifBlank { null }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = stringRes(Res.string.relay_group_field_picture),
                contentScale = ContentScale.Crop,
                modifier =
                    Modifier
                        .size(112.dp)
                        .clip(CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                        .clickable(onClick = onPick),
            )
        } else {
            Box(
                modifier =
                    Modifier
                        .size(112.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onPick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    symbol = MaterialSymbols.AddPhotoAlternate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp),
                )
            }
        }
        TextButton(onClick = onPick) {
            Text(
                text =
                    if (model != null) {
                        stringRes(Res.string.relay_group_change_photo)
                    } else {
                        stringRes(Res.string.relay_group_add_photo)
                    },
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

/** Name and description: the two fields every relay (NIP-29 or Buzz) stores. */
@Composable
private fun GroupAboutFields(viewModel: RelayGroupMetadataViewModel) {
    LabeledField(Res.string.relay_group_field_name) {
        FormTextField(
            value = viewModel.name.value.text,
            onValueChange = {
                viewModel.name.value = TextFieldValue(it)
                viewModel.markTouched()
            },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
        )
    }

    LabeledField(Res.string.relay_group_field_about) {
        FormProseField(
            value = viewModel.about.value,
            onValueChange = {
                viewModel.about.value = it
                viewModel.markTouched()
            },
            minLines = 2,
            maxLines = 6,
        )
    }

    // Buzz's channel topic: any posting member may set it on an existing channel (a 9002 `topic`).
    if (viewModel.isBuzzRelay && !viewModel.isNewGroup) {
        LabeledField(Res.string.buzz_channel_field_topic) {
            FormTextField(
                value = viewModel.buzzTopic.value.text,
                onValueChange = {
                    viewModel.buzzTopic.value = TextFieldValue(it)
                    viewModel.markTouched()
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
        }
    }

    // Everything below is NIP-29 vocabulary. A Buzz relay stores only `name`, `about` and a
    // two-valued `visibility` (its 9002 handler accepts nothing else), so offering a banner, hashtags,
    // a geohash, or the invite-only/restricted/hidden flags there would be controls that look like
    // they configure the channel and are silently dropped by the relay.
    if (!viewModel.isBuzzRelay) {
        LabeledField(Res.string.relay_group_field_banner) {
            FormTextField(
                value = viewModel.banner.value.text,
                onValueChange = {
                    viewModel.banner.value = TextFieldValue(it)
                    viewModel.markTouched()
                },
                leadingIcon = MaterialSymbols.Image,
                placeholder = "https://…",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            )
        }
    }
}

/** Topics and a map location: how people find this group (NIP-29 relays only). */
@Composable
private fun GroupDiscoveryFields(viewModel: RelayGroupMetadataViewModel) {
    LabeledField(
        label = Res.string.relay_group_field_topics,
        info = stringRes(Res.string.relay_group_section_discovery_desc),
    ) {
        FormTextField(
            value = viewModel.topics.value.text,
            onValueChange = {
                viewModel.topics.value = TextFieldValue(it)
                viewModel.markTouched()
            },
            leadingIcon = MaterialSymbols.Tag,
            placeholder = stringRes(Res.string.relay_group_field_topics_hint),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
        )
    }
    GroupLocationField(viewModel)
}

/** The group's flags, as switch rows in one card. */
@Composable
private fun GroupPermissionSwitches(viewModel: RelayGroupMetadataViewModel) {
    FormCard {
        // Buzz's `visibility`: open = searchable and anyone may join, private = hidden and invite-only.
        // One switch covers both, so it keeps NIP-29's private flag but says what Buzz actually does.
        FormSwitchRow(
            title = stringRes(if (viewModel.isBuzzRelay) Res.string.buzz_channel_flag_private else Res.string.relay_group_flag_private),
            subtitle = stringRes(if (viewModel.isBuzzRelay) Res.string.buzz_channel_flag_private_desc else Res.string.relay_group_flag_private_desc),
            icon = MaterialSymbols.Lock,
            checked = viewModel.isPrivate,
            onCheckedChange = {
                viewModel.isPrivate = it
                viewModel.markTouched()
            },
        )

        if (viewModel.isBuzzRelay) {
            // Buzz's unlisted: an open channel left out of non-members' lists, still joinable by its link. A
            // private channel is never listed, so the switch only shows for an open one.
            if (!viewModel.isPrivate) {
                FormDivider(FormDividerIconIndent)
                FormSwitchRow(
                    title = stringRes(Res.string.relay_group_flag_hidden),
                    subtitle = stringRes(Res.string.buzz_channel_flag_unlisted_desc),
                    icon = MaterialSymbols.VisibilityOff,
                    checked = viewModel.isBuzzUnlisted,
                    onCheckedChange = {
                        viewModel.isBuzzUnlisted = it
                        viewModel.markTouched()
                    },
                )
            }
            // A Buzz channel's type (chat vs forum) is fixed by the caller — the community's per-section "+" —
            // and isn't editable (the relay's 9002 has no `channel_type` key), so there's no toggle here. The
            // remaining vanilla NIP-29 flags (invite-only / restricted below) don't apply to Buzz either.
        } else {
            FormDivider(FormDividerIconIndent)
            FormSwitchRow(
                title = stringRes(Res.string.relay_group_flag_invite_only),
                subtitle = stringRes(Res.string.relay_group_flag_invite_only_desc),
                icon = MaterialSymbols.PersonAdd,
                checked = viewModel.isClosed,
                onCheckedChange = {
                    viewModel.isClosed = it
                    viewModel.markTouched()
                },
            )
            FormDivider(FormDividerIconIndent)
            FormSwitchRow(
                title = stringRes(Res.string.relay_group_flag_restricted),
                subtitle = stringRes(Res.string.relay_group_flag_restricted_desc),
                icon = MaterialSymbols.EditNote,
                checked = viewModel.isRestricted,
                onCheckedChange = {
                    viewModel.isRestricted = it
                    viewModel.markTouched()
                },
            )
            FormDivider(FormDividerIconIndent)
            FormSwitchRow(
                title = stringRes(Res.string.relay_group_flag_hidden),
                subtitle = stringRes(Res.string.relay_group_flag_hidden_desc),
                icon = MaterialSymbols.VisibilityOff,
                checked = viewModel.isHidden,
                onCheckedChange = {
                    viewModel.isHidden = it
                    viewModel.markTouched()
                },
            )
        }
    }
}

/**
 * The group's discovery location. Map-first: an inviting card opens a full-screen
 * map picker ([GeohashLocationPickerDialog]) that turns a tapped/searched place
 * into the geohash the ViewModel already stores. A collapsed "enter manually"
 * field keeps the paste-a-known-geohash path for power users. The geohash text in
 * [RelayGroupMetadataViewModel.geohash] stays the single source of truth.
 */
@Composable
private fun GroupLocationField(viewModel: RelayGroupMetadataViewModel) {
    var showPicker by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }

    val geohash =
        viewModel.geohash.value.text
            .trim()

    Column {
        if (geohash.isNotBlank()) {
            SelectedLocationCard(
                geohash = geohash,
                onEdit = { showPicker = true },
                onClear = {
                    viewModel.geohash.value = TextFieldValue("")
                    viewModel.markTouched()
                },
            )
        } else {
            AddLocationCard(onClick = { showPicker = true })
        }

        TextButton(onClick = { showManual = !showManual }) {
            Icon(
                symbol = MaterialSymbols.Edit,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringRes(Res.string.relay_group_location_manual),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        if (showManual) {
            FormTextField(
                value = viewModel.geohash.value.text,
                onValueChange = {
                    viewModel.geohash.value = TextFieldValue(it)
                    viewModel.markTouched()
                },
                leadingIcon = MaterialSymbols.MyLocation,
                placeholder = "u4pruyd",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
            )
        }
    }

    if (showPicker) {
        GeohashLocationPickerDialog(
            initialGeohash = geohash.ifBlank { null },
            onDismiss = { showPicker = false },
            onConfirm = { cell ->
                viewModel.geohash.value = TextFieldValue(cell)
                viewModel.markTouched()
                showPicker = false
            },
        )
    }
}

/** Empty-state call to action inviting the user to pin the group on a map. */
@Composable
private fun AddLocationCard(onClick: () -> Unit) {
    FormCard {
        FormControlRow(
            title = stringRes(Res.string.relay_group_location_add),
            subtitle = stringRes(Res.string.relay_group_location_add_desc),
            icon = MaterialSymbols.LocationOn,
            modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        ) {
            Icon(
                symbol = MaterialSymbols.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** Filled-state card: a themed map thumbnail + the resolved place name and geohash. */
@Composable
private fun SelectedLocationCard(
    geohash: String,
    onEdit: () -> Unit,
    onClear: () -> Unit,
) {
    val decoded = remember(geohash) { GeoHash.decode(geohash) }

    Card(
        onClick = onEdit,
        modifier = Modifier.fillMaxWidth(),
        shape = FormCardShape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        if (decoded != null) {
            LocationPreviewMap(
                latitude = decoded.centerLat,
                longitude = decoded.centerLon,
                zoom = 12.0,
                aspectRatio = 2.4f,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                symbol = MaterialSymbols.LocationOn,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(Modifier.weight(1f)) {
                LoadCityName(geohashStr = geohash) { cityName ->
                    Text(
                        text = cityName,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "#$geohash",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onClear) {
                Icon(
                    symbol = MaterialSymbols.Close,
                    contentDescription = stringRes(Res.string.relay_group_location_clear),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
