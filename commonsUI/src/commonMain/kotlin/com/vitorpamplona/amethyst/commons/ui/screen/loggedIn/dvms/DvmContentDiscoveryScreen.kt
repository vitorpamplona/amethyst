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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.dvms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Alignment.Companion.BottomStart
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vitorpamplona.amethyst.commons.dvms.DvmSentRequest
import com.vitorpamplona.amethyst.commons.dvms.dal.DvmContentDiscoveryFeedViewModel
import com.vitorpamplona.amethyst.commons.dvms.dvmContentDiscoveryResponseFilter
import com.vitorpamplona.amethyst.commons.dvms.dvmStatusFilter
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.relayClient.dvms.DvmReplyFilterAssemblerSubscription
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteAndMap
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.dvm_looking_for_app
import com.vitorpamplona.amethyst.commons.resources.dvm_pay_amount_to_dvm
import com.vitorpamplona.amethyst.commons.resources.dvm_pay_invoice_from_dvm
import com.vitorpamplona.amethyst.commons.resources.dvm_requesting_job
import com.vitorpamplona.amethyst.commons.resources.dvm_waiting_status
import com.vitorpamplona.amethyst.commons.resources.dvm_waiting_to_confirm_payment
import com.vitorpamplona.amethyst.commons.ui.components.LoadNote
import com.vitorpamplona.amethyst.commons.ui.components.MyAsyncImage
import com.vitorpamplona.amethyst.commons.ui.components.ReusableZapButton
import com.vitorpamplona.amethyst.commons.ui.components.ScopedViewModelStore
import com.vitorpamplona.amethyst.commons.ui.components.ZapButtonConfig
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.feeds.FeedEmpty
import com.vitorpamplona.amethyst.commons.ui.feeds.RefresheableBox
import com.vitorpamplona.amethyst.commons.ui.layouts.DisappearingScaffold
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.note.WatchNoteEvent
import com.vitorpamplona.amethyst.commons.ui.note.creators.invoice.InvoicePaymentDispatcher
import com.vitorpamplona.amethyst.commons.ui.note.elements.BannerImage
import com.vitorpamplona.amethyst.commons.ui.note.types.feedbackMessage
import com.vitorpamplona.amethyst.commons.ui.screen.RenderFeedState
import com.vitorpamplona.amethyst.commons.ui.screen.SaveableFeedState
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.discover.nip90DVMs.DVMCard
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.dvms.DvmOfflineBanner
import com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.dvms.rememberDvmHeartbeatFresh
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.DoubleVertSpacer
import com.vitorpamplona.amethyst.commons.ui.theme.SimpleImage75Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.Size35dp
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppMetadata
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent
import com.vitorpamplona.quartz.utils.toLongValue

@Composable
fun DvmContentDiscoveryScreen(
    appDefinitionEventId: String?,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    if (appDefinitionEventId == null) return

    DisappearingScaffold(
        isInvertedLayout = false,
        topBar = {
            DvmTopBar(appDefinitionEventId, accountViewModel, nav)
        },
        accountViewModel = accountViewModel,
    ) {
        LoadNote(baseNoteHex = appDefinitionEventId) { note ->
            note?.let { baseNote ->
                WatchNoteEvent(
                    baseNote,
                    onNoteEventFound = {
                        DvmContentDiscoveryScreen(baseNote, accountViewModel, nav)
                    },
                    onBlank = {
                        FeedEmptyWithStatus(baseNote, stringRes(Res.string.dvm_looking_for_app), accountViewModel, nav)
                    },
                    accountViewModel,
                )
            }
        }
    }
}

@Composable
fun DvmContentDiscoveryScreen(
    appDefinition: Note,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val noteAuthor = appDefinition.author ?: return

    val appDef = appDefinition.event as? AppDefinitionEvent
    val heartbeatFresh = if (appDef != null) rememberDvmHeartbeatFresh(appDef.address(), accountViewModel) else null

    var sentRequest by
        remember(appDefinition) {
            mutableStateOf<DvmSentRequest?>(null)
        }

    val onRefresh = {
        accountViewModel.requestDVMContentDiscovery(noteAuthor) {
            sentRequest = it
        }
    }

    LaunchedEffect(key1 = appDefinition) {
        val existingResult = accountViewModel.cachedDVMContentDiscovery(noteAuthor)
        if (existingResult == null) {
            onRefresh()
        } else {
            sentRequest = existingResult
        }
    }

    RefresheableBox(onRefresh = onRefresh) {
        Box(modifier = Modifier.fillMaxSize()) {
            val mySentRequest = sentRequest
            if (mySentRequest != null) {
                ObserverContentDiscoveryResponse(appDefinition, mySentRequest, onRefresh, accountViewModel, nav)
            } else {
                // TODO: Make a good splash screen with loading animation for this DVM.
                FeedEmptyWithStatus(appDefinition, stringRes(Res.string.dvm_requesting_job), accountViewModel, nav)
            }
            if (heartbeatFresh?.value == false) {
                DvmOfflineBanner(modifier = Modifier.align(Alignment.TopCenter))
            }
        }
    }
}

@Composable
fun ObserverContentDiscoveryResponse(
    appDefinition: Note,
    sentRequest: DvmSentRequest,
    onRefresh: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val noteAuthor = appDefinition.author ?: return
    val dvmRequestId = sentRequest.request

    // Its own small REQ on the relays the request went to: in the shared reply watcher it was one
    // filter among dozens, and strict relays refuse such a REQ whole.
    DvmReplyFilterAssemblerSubscription(sentRequest, noteAuthor.pubkeyHex, accountViewModel)

    val resultFlow =
        remember(dvmRequestId) {
            accountViewModel.account.cache
                .observeLatestEvent<DvmContentDiscoveryResponseEvent>(dvmContentDiscoveryResponseFilter(noteAuthor.pubkeyHex, dvmRequestId.idHex))
        }

    val latestResponse by resultFlow.collectAsStateWithLifecycle(null)
    val myResponse = latestResponse

    if (myResponse != null) {
        PrepareViewContentDiscoveryModels(
            noteAuthor,
            dvmRequestId.idHex,
            myResponse,
            onRefresh,
            accountViewModel,
            nav,
        )
    } else {
        ObserverDvmStatusResponse(
            appDefinition,
            dvmRequestId.idHex,
            accountViewModel,
            nav,
        )
    }
}

@Composable
fun ObserverDvmStatusResponse(
    appDefinition: Note,
    dvmRequestId: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    val dvmPubKey = appDefinition.author?.pubkeyHex ?: return
    val statusFlow =
        remember(dvmRequestId, dvmPubKey) {
            accountViewModel.account.cache
                .observeLatestEvent<DvmStatusEvent>(dvmStatusFilter(dvmPubKey, dvmRequestId))
        }

    val latestStatus by statusFlow.collectAsStateWithLifecycle(null)

    // TODO: Make a good splash screen with loading animation for this DVM.
    if (latestStatus != null) {
        // TODO: Make a good splash screen with loading animation for this DVM.
        latestStatus?.let {
            FeedDVM(appDefinition, it, accountViewModel, nav)
        }
    } else {
        // TODO: Make a good splash screen with loading animation for this DVM.
        FeedEmptyWithStatus(appDefinition, stringRes(Res.string.dvm_waiting_status), accountViewModel, nav)
    }
}

@Composable
fun PrepareViewContentDiscoveryModels(
    dvm: User,
    dvmRequestId: String,
    latestResponse: DvmContentDiscoveryResponseEvent,
    onRefresh: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    // Every refresh is a new request id: a store per request clears the previous request's feed
    // model, which the screen's own store would otherwise keep, still collecting, until it is popped.
    // The store outlives a screen pushed on top (RouteScopedViewModelsUiTest pins that).
    key(dvmRequestId) {
        ScopedViewModelStore {
            val resultFeedViewModel: DvmContentDiscoveryFeedViewModel =
                rememberViewModel(
                    key = "NostrNIP90ContentDiscoveryFeedViewModel${dvm.pubkeyHex}$dvmRequestId",
                    factory = DvmContentDiscoveryFeedViewModel.Factory(accountViewModel.account, dvmKey = dvm.pubkeyHex, requestId = dvmRequestId),
                )

            LaunchedEffect(key1 = dvmRequestId, latestResponse.id) {
                // The cache query above already found the response: hand it over rather than have
                // the feed walk the whole cache to find it again.
                val responseNote = accountViewModel.account.cache.getNoteIfExists(latestResponse.id)
                if (responseNote != null) resultFeedViewModel.showResponse(responseNote) else resultFeedViewModel.invalidateData()
            }

            RenderNostrDvmContentDiscoveryScreen(resultFeedViewModel, onRefresh, accountViewModel, nav)
        }
    }
}

@Composable
fun RenderNostrDvmContentDiscoveryScreen(
    resultFeedViewModel: DvmContentDiscoveryFeedViewModel,
    onRefresh: () -> Unit,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    SaveableFeedState(resultFeedViewModel.feedState, null) { listState ->
        // TODO (Optional) Instead of a like reaction, do a Kind 31989 NIP89 App recommendation
        RenderFeedState(
            resultFeedViewModel,
            accountViewModel,
            listState,
            nav,
            null,
            onEmpty = {
                FeedEmpty {
                    onRefresh()
                }
            },
        )
    }
}

@Composable
fun FeedDVM(
    appDefinitionNote: Note,
    latestStatus: DvmStatusEvent,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    // NIP-90: the human-readable line is the `status` tag's extra info; the content is a sample of
    // the results (or ciphertext), shown only when it is text.
    var currentStatus by remember(latestStatus) {
        mutableStateOf(latestStatus.feedbackMessage() ?: "")
    }

    // Above the status checks: the DVM's next status (it says "processing" once it sees the
    // payment) must not take the confirm dialog, or the wallet's answer, with it.
    var payingInvoice by remember { mutableStateOf<String?>(null) }
    val thankYou = stringRes(id = Res.string.dvm_waiting_to_confirm_payment)
    InvoicePaymentDispatcher(
        bolt11 = payingInvoice,
        accountViewModel = accountViewModel,
        onClear = { payingInvoice = null },
        onError = { currentStatus = it },
        onSuccess = { currentStatus = thankYou },
    )

    if (latestStatus.status() == null) return

    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val card = observeAppDefinition(appDefinitionNote, accountViewModel)

        card.cover?.let {
            Box(contentAlignment = BottomStart) {
                MyAsyncImage(
                    imageUrl = it,
                    contentDescription = card.name,
                    contentScale = ContentScale.Crop,
                    mainImageModifier = Modifier,
                    loadedImageModifier = SimpleImage75Modifier,
                    accountViewModel = accountViewModel,
                    onLoadingBackground = {
                        appDefinitionNote.author?.let { author ->
                            BannerImage(author, SimpleImage75Modifier, accountViewModel)
                        }
                    },
                    onError = {
                        appDefinitionNote.author?.let { author ->
                            BannerImage(author, SimpleImage75Modifier, accountViewModel)
                        }
                    },
                )
            }
        } ?: run {
            appDefinitionNote.author?.let { author ->
                Box(contentAlignment = BottomStart) {
                    BannerImage(author, SimpleImage75Modifier, accountViewModel)
                }
            }
        }

        Spacer(modifier = DoubleVertSpacer)

        Text(
            text = card.name,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = DoubleVertSpacer)
        Text(currentStatus, textAlign = TextAlign.Center)

        DvmPaymentActions(
            latestStatus = latestStatus,
            accountViewModel = accountViewModel,
            nav = nav,
            onPay = { payingInvoice = it },
        )
    }
}

/**
 * The pay button of a DVM's `payment-required` status. [onPay] hands the invoice to the caller's
 * [InvoicePaymentDispatcher], which the caller keeps above its status checks: the next status
 * replaces this button, and must not cancel a payment in flight.
 */
@Composable
fun DvmPaymentActions(
    latestStatus: DvmStatusEvent,
    accountViewModel: AccountViewModel,
    nav: INav,
    onPay: (bolt11: String) -> Unit,
) {
    val status = latestStatus.status() ?: return

    if (status.code != "payment-required") return

    val amountTag = latestStatus.firstAmount()
    val amount = amountTag?.amount
    val invoice = amountTag?.lnInvoice

    if (invoice != null) {
        val amountInInvoice =
            remember(invoice) {
                try {
                    LnInvoiceUtil.getAmountInSats(invoice).toLongValue()
                } catch (_: Exception) {
                    null
                }
            }

        Button(onClick = { onPay(invoice) }) {
            if (amountInInvoice != null) {
                Text(text = stringRes(Res.string.dvm_pay_amount_to_dvm, amountInInvoice.toString()))
            } else {
                Text(text = stringRes(Res.string.dvm_pay_invoice_from_dvm))
            }
        }
    } else if (amount != null) {
        LoadNote(baseNoteHex = latestStatus.id) { stateNote ->
            stateNote?.let {
                ZapDVMButton(
                    baseNote = it,
                    amount = amount,
                    grayTint = MaterialTheme.colorScheme.onPrimary,
                    accountViewModel = accountViewModel,
                    nav = nav,
                )
            }
        }
    }
}

@Composable
fun ZapDVMButton(
    baseNote: Note,
    amount: Long,
    grayTint: Color,
    accountViewModel: AccountViewModel,
    iconSize: Dp = Size35dp,
    nav: INav,
) {
    val config =
        remember(grayTint, iconSize, amount) {
            ZapButtonConfig(
                grayTint = grayTint,
                iconSize = iconSize,
                showUserFinderSubscription = true,
                zapAmountChoices = listOf(amount / 1000),
                buttonText = "Zap ${(amount / 1000)} sats to the DVM",
            )
        }

    ReusableZapButton(
        baseNote = baseNote,
        accountViewModel = accountViewModel,
        nav = nav,
        config = config,
    )
}

@Composable
fun FeedEmptyWithStatus(
    appDefinitionNote: Note,
    status: String,
    accountViewModel: AccountViewModel,
    nav: INav,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val card = observeAppDefinition(appDefinitionNote, accountViewModel)

        card.cover?.let {
            Box(contentAlignment = BottomStart) {
                MyAsyncImage(
                    imageUrl = it,
                    contentDescription = card.name,
                    contentScale = ContentScale.Crop,
                    mainImageModifier = Modifier,
                    loadedImageModifier = SimpleImage75Modifier,
                    accountViewModel = accountViewModel,
                    onLoadingBackground = {
                        appDefinitionNote.author?.let { author ->
                            BannerImage(author, SimpleImage75Modifier, accountViewModel)
                        }
                    },
                    onError = {
                        appDefinitionNote.author?.let { author ->
                            BannerImage(author, SimpleImage75Modifier, accountViewModel)
                        }
                    },
                )
            }
        } ?: run {
            appDefinitionNote.author?.let { author ->
                Box(contentAlignment = BottomStart) {
                    BannerImage(author, SimpleImage75Modifier, accountViewModel)
                }
            }
        }

        Spacer(modifier = DoubleVertSpacer)

        Text(
            text = card.name,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(modifier = DoubleVertSpacer)

        Text(status)
    }
}

fun convertAppMetadataToCard(metadata: AppMetadata?): DVMCard {
    if (metadata == null) {
        return DVMCard(
            name = "",
            description = "",
            cover = null,
            amount = "",
            personalized = false,
        )
    }

    return with(metadata) {
        DVMCard(
            name = this.name ?: "",
            description = this.about ?: "",
            cover = this.profilePicture()?.ifBlank { null },
            amount = this.amount ?: "",
            personalized = this.personalized ?: false,
        )
    }
}

@Composable
fun observeAppDefinition(
    appDefinitionNote: Note,
    accountViewModel: AccountViewModel,
): DVMCard {
    val card by observeNoteAndMap(appDefinitionNote, accountViewModel) {
        convertAppMetadataToCard((it.event as? AppDefinitionEvent)?.appMetaData())
    }
    return card
}
