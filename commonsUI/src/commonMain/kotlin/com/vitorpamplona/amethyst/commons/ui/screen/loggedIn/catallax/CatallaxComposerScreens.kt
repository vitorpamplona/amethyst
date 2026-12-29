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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.catallax

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vitorpamplona.amethyst.commons.catallax.create.CatallaxArbiterComposerViewModel
import com.vitorpamplona.amethyst.commons.catallax.create.CatallaxBidViewModel
import com.vitorpamplona.amethyst.commons.catallax.create.CatallaxConcludeViewModel
import com.vitorpamplona.amethyst.commons.catallax.create.CatallaxTaskComposerViewModel
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.cache.LocalCache
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteEvent
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.catallax_action_failed
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_fee
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_help
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_out_of_range
import com.vitorpamplona.amethyst.commons.resources.catallax_arbiter_policy
import com.vitorpamplona.amethyst.commons.resources.catallax_bid_amount
import com.vitorpamplona.amethyst.commons.resources.catallax_bid_eta
import com.vitorpamplona.amethyst.commons.resources.catallax_bid_message
import com.vitorpamplona.amethyst.commons.resources.catallax_conclude_details
import com.vitorpamplona.amethyst.commons.resources.catallax_conclude_receipts
import com.vitorpamplona.amethyst.commons.resources.catallax_conclude_receipts_help
import com.vitorpamplona.amethyst.commons.resources.catallax_fee_flat
import com.vitorpamplona.amethyst.commons.resources.catallax_fee_percentage
import com.vitorpamplona.amethyst.commons.resources.catallax_field_about
import com.vitorpamplona.amethyst.commons.resources.catallax_field_amount
import com.vitorpamplona.amethyst.commons.resources.catallax_field_deadline
import com.vitorpamplona.amethyst.commons.resources.catallax_field_fee_percent
import com.vitorpamplona.amethyst.commons.resources.catallax_field_fee_sats
import com.vitorpamplona.amethyst.commons.resources.catallax_field_max_amount
import com.vitorpamplona.amethyst.commons.resources.catallax_field_min_amount
import com.vitorpamplona.amethyst.commons.resources.catallax_field_name
import com.vitorpamplona.amethyst.commons.resources.catallax_field_no_arbiter
import com.vitorpamplona.amethyst.commons.resources.catallax_field_no_deadline
import com.vitorpamplona.amethyst.commons.resources.catallax_field_policy_url
import com.vitorpamplona.amethyst.commons.resources.catallax_field_title
import com.vitorpamplona.amethyst.commons.resources.catallax_field_topics_help
import com.vitorpamplona.amethyst.commons.resources.catallax_field_url
import com.vitorpamplona.amethyst.commons.resources.catallax_task_arbiter
import com.vitorpamplona.amethyst.commons.resources.catallax_task_requirements
import com.vitorpamplona.amethyst.commons.resources.description
import com.vitorpamplona.amethyst.commons.resources.publish
import com.vitorpamplona.amethyst.commons.resources.route_catallax_bid
import com.vitorpamplona.amethyst.commons.resources.route_catallax_conclude
import com.vitorpamplona.amethyst.commons.resources.route_edit_catallax_arbiter
import com.vitorpamplona.amethyst.commons.resources.route_edit_catallax_task
import com.vitorpamplona.amethyst.commons.resources.route_new_catallax_arbiter
import com.vitorpamplona.amethyst.commons.resources.route_new_catallax_task
import com.vitorpamplona.amethyst.commons.resources.save
import com.vitorpamplona.amethyst.commons.resources.topics
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.LabeledField
import com.vitorpamplona.amethyst.commons.ui.components.formFieldLabel
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.navigation.navs.INav
import com.vitorpamplona.amethyst.commons.ui.navigation.topbars.ActionTopBar
import com.vitorpamplona.amethyst.commons.ui.note.DateTimeStyle
import com.vitorpamplona.amethyst.commons.ui.note.LoadAddressableNote
import com.vitorpamplona.amethyst.commons.ui.note.creators.expiration.DateThenTimePickerDialogs
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerActionTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceRow
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerChoiceTile
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerHelpText
import com.vitorpamplona.amethyst.commons.ui.note.creators.kit.ComposerTextTile
import com.vitorpamplona.amethyst.commons.ui.note.formatDateTime
import com.vitorpamplona.amethyst.commons.ui.note.types.formatPercent
import com.vitorpamplona.amethyst.commons.ui.note.types.label
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.arbiter.tags.CatallaxFeeType
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

private fun editAddress(
    kind: Int?,
    pubKeyHex: String?,
    dTag: String?,
) = if (kind != null && pubKeyHex != null && dTag != null) Address(kind, pubKeyHex, dTag) else null

/** The scaffold every Catallax form shares: a Cancel / Publish bar over a scrolling column. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CatallaxForm(
    titleRes: StringResource,
    postRes: StringResource,
    isActive: () -> Boolean,
    nav: INav,
    accountViewModel: AccountViewModel,
    publish: suspend () -> Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scope = rememberCoroutineScope()
    Scaffold(
        topBar = {
            ActionTopBar(
                postRes = postRes,
                titleRes = titleRes,
                isActive = isActive,
                onCancel = { nav.popBack() },
                onPost = {
                    scope.launch {
                        if (publish()) {
                            nav.popBack()
                        } else {
                            accountViewModel.toastManager.toast(titleRes, Res.string.catallax_action_failed)
                        }
                    }
                },
            )
        },
    ) { pad ->
        Surface(Modifier.padding(pad).consumeWindowInsets(pad).imePaddingSafe()) {
            Column(
                modifier = Modifier.fillMaxSize().keyboardVerticalScroll(rememberScrollState()).padding(FormScreenPadding),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun TextField(
    label: StringResource,
    value: String,
    onValueChange: (String) -> Unit,
    lines: Int = 1,
    numeric: Boolean = false,
    helper: String? = null,
    capitalize: Boolean = lines > 1,
) {
    LabeledField(label, helper = helper) {
        ComposerTextTile(
            value = value,
            onValueChange = onValueChange,
            placeholder = "",
            minLines = lines,
            maxLines = if (lines > 1) lines + 6 else 1,
            prose = lines > 1,
            keyboardOptions =
                when {
                    numeric -> KeyboardOptions(keyboardType = KeyboardType.Number)
                    capitalize -> KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
                    else -> null
                },
            modifier = Modifier.formFieldLabel(),
        )
    }
}

/** A date tile that opens the date-then-time pickers, with a choice to clear it. */
@Composable
private fun DateField(
    label: StringResource,
    value: Long?,
    clearLabel: String?,
    onChange: (Long?) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    ComposerActionTile(
        label = stringRes(label),
        value = value?.let { formatDateTime(it * 1000, DateTimeStyle.MEDIUM, DateTimeStyle.SHORT) } ?: clearLabel,
        icon = MaterialSymbols.CalendarMonth,
        onClick = { picking = true },
    )
    if (value != null && clearLabel != null) {
        ComposerActionTile(label = clearLabel, icon = MaterialSymbols.Close, onClick = { onChange(null) })
    }
    if (picking) {
        DateThenTimePickerDialogs(
            initialSec = value ?: (TimeUtils.now() + TimeUtils.ONE_WEEK),
            timeTitle = stringRes(label),
            onDismiss = { picking = false },
            onPicked = {
                picking = false
                onChange(it)
            },
        )
    }
}

/** Creates a bounty (a Catallax task), or edits one at the given address. */
@Composable
fun NewCatallaxTaskScreen(
    nav: INav,
    accountViewModel: AccountViewModel,
    editKind: Int? = null,
    editPubKeyHex: String? = null,
    editDTag: String? = null,
) {
    val model: CatallaxTaskComposerViewModel = rememberViewModel { CatallaxTaskComposerViewModel() }
    remember(editKind, editPubKeyHex, editDTag) {
        model.init(accountViewModel.account)
        editAddress(editKind, editPubKeyHex, editDTag)?.let { model.loadForEdit(it) }
        true
    }

    CatallaxForm(
        titleRes = if (model.isEditing) Res.string.route_edit_catallax_task else Res.string.route_new_catallax_task,
        postRes = if (model.isEditing) Res.string.save else Res.string.publish,
        isActive = { model.isValid() && !model.isPublishing.value },
        nav = nav,
        accountViewModel = accountViewModel,
        publish = { model.publish() },
    ) {
        TextField(Res.string.catallax_field_title, model.title.value, { model.title.value = it }, capitalize = true)
        TextField(Res.string.description, model.description.value, { model.description.value = it }, lines = 3)
        TextField(Res.string.catallax_task_requirements, model.requirements.value, { model.requirements.value = it }, lines = 2)
        TextField(Res.string.catallax_field_amount, model.amount.value, { model.amount.value = it }, numeric = true)
        DateField(Res.string.catallax_field_deadline, model.deadline.value, stringRes(Res.string.catallax_field_no_deadline)) { model.deadline.value = it }

        LabeledField(Res.string.catallax_task_arbiter, helper = stringRes(Res.string.catallax_arbiter_help)) {
            ArbiterPicker(model)
        }

        TextField(Res.string.topics, model.topics.value, { model.topics.value = it }, helper = stringRes(Res.string.catallax_field_topics_help))
        TextField(Res.string.catallax_field_url, model.url.value, { model.url.value = it })
    }
}

@Composable
private fun ArbiterPicker(model: CatallaxTaskComposerViewModel) {
    val services = remember { model.knownArbiterServices() }
    val chosen = model.arbiterService.value
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ComposerChoiceTile(
            title = stringRes(Res.string.catallax_field_no_arbiter),
            selected = chosen == null && model.keptArbiter.value == null,
            onClick = { model.chooseArbiterService(null) },
            modifier = Modifier.fillMaxWidth(),
        )
        model.keptArbiter.value?.let { kept ->
            ComposerChoiceTile(
                title = stringRes(Res.string.catallax_task_arbiter),
                detail = remember(kept) { LocalCache.getOrCreateUser(kept).toBestDisplayName() },
                selected = true,
                onClick = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // The one being edited may not be among the cached services; keep it visible.
        (listOfNotNull(chosen) + services).distinctBy { it.address() }.forEach { service ->
            ComposerChoiceTile(
                title = service.name() ?: service.dTag(),
                detail = feeSummary(service),
                subDetail = if (model.accepts(service)) service.about() else stringRes(Res.string.catallax_arbiter_out_of_range),
                selected = chosen?.address() == service.address(),
                enabled = model.accepts(service),
                onClick = { model.chooseArbiterService(service) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun feeSummary(service: CatallaxArbiterEvent): String? {
    val fee =
        when (service.feeType()) {
            CatallaxFeeType.PERCENTAGE -> service.feeFraction()?.let { formatPercent(it) }
            CatallaxFeeType.FLAT -> service.flatFeeInSats()?.let { "$it sats" }
            null -> null
        } ?: return null
    return stringRes(Res.string.catallax_arbiter_fee, fee)
}

/** Announces an arbiter service (kind 33400), or edits the user's own. */
@Composable
fun NewCatallaxArbiterScreen(
    nav: INav,
    accountViewModel: AccountViewModel,
    editKind: Int? = null,
    editPubKeyHex: String? = null,
    editDTag: String? = null,
) {
    val model: CatallaxArbiterComposerViewModel = rememberViewModel { CatallaxArbiterComposerViewModel() }
    remember(editKind, editPubKeyHex, editDTag) {
        model.init(accountViewModel.account)
        editAddress(editKind, editPubKeyHex, editDTag)?.let { model.loadForEdit(it) }
        true
    }

    CatallaxForm(
        titleRes = if (model.isEditing) Res.string.route_edit_catallax_arbiter else Res.string.route_new_catallax_arbiter,
        postRes = if (model.isEditing) Res.string.save else Res.string.publish,
        isActive = { model.isValid() && !model.isPublishing.value },
        nav = nav,
        accountViewModel = accountViewModel,
        publish = { model.publish() },
    ) {
        TextField(Res.string.catallax_field_name, model.name.value, { model.name.value = it }, capitalize = true)
        TextField(Res.string.catallax_field_about, model.about.value, { model.about.value = it }, lines = 3)
        ComposerChoiceRow {
            ComposerChoiceTile(
                title = stringRes(Res.string.catallax_fee_percentage),
                selected = model.feeType.value == CatallaxFeeType.PERCENTAGE,
                onClick = { model.feeType.value = CatallaxFeeType.PERCENTAGE },
                modifier = Modifier.weight(1f),
            )
            ComposerChoiceTile(
                title = stringRes(Res.string.catallax_fee_flat),
                selected = model.feeType.value == CatallaxFeeType.FLAT,
                onClick = { model.feeType.value = CatallaxFeeType.FLAT },
                modifier = Modifier.weight(1f),
            )
        }
        TextField(
            if (model.feeType.value == CatallaxFeeType.FLAT) Res.string.catallax_field_fee_sats else Res.string.catallax_field_fee_percent,
            model.fee.value,
            { model.fee.value = it },
            numeric = true,
        )
        TextField(Res.string.catallax_field_min_amount, model.minAmount.value, { model.minAmount.value = it }, numeric = true)
        TextField(Res.string.catallax_field_max_amount, model.maxAmount.value, { model.maxAmount.value = it }, numeric = true)
        TextField(Res.string.catallax_arbiter_policy, model.policyText.value, { model.policyText.value = it }, lines = 3)
        TextField(Res.string.catallax_field_policy_url, model.policyUrl.value, { model.policyUrl.value = it })
        TextField(Res.string.topics, model.topics.value, { model.topics.value = it }, helper = stringRes(Res.string.catallax_field_topics_help))
        TextField(Res.string.catallax_field_url, model.url.value, { model.url.value = it })
    }
}

/** Loads the task at the address and hands it to [content] once it is here. */
@Composable
private fun WithTask(
    kind: Int,
    pubKeyHex: String,
    dTag: String,
    content: @Composable (CatallaxTaskEvent?) -> Unit,
) {
    LoadAddressableNote(Address(kind, pubKeyHex, dTag)) { note ->
        if (note == null) {
            content(null)
        } else {
            val task by observeNoteEvent<CatallaxTaskEvent>(note)
            content(task)
        }
    }
}

/** A worker's bid on a bounty: their price, when they deliver, and their pitch. */
@Composable
fun CatallaxBidScreen(
    nav: INav,
    accountViewModel: AccountViewModel,
    kind: Int,
    pubKeyHex: String,
    dTag: String,
) {
    WithTask(kind, pubKeyHex, dTag) { task ->
        val model: CatallaxBidViewModel = rememberViewModel { CatallaxBidViewModel() }
        if (task != null) remember(task.id) { model.init(accountViewModel.account, task) }

        CatallaxForm(
            titleRes = Res.string.route_catallax_bid,
            postRes = Res.string.publish,
            isActive = { task != null && model.isValid() && !model.isPublishing.value },
            nav = nav,
            accountViewModel = accountViewModel,
            publish = { task != null && model.publish(task) },
        ) {
            task?.title()?.let { ComposerHelpText(it) }
            TextField(Res.string.catallax_bid_amount, model.amount.value, { model.amount.value = it }, numeric = true)
            DateField(Res.string.catallax_bid_eta, model.eta.value, null) { model.eta.value = it }
            TextField(Res.string.catallax_bid_message, model.message.value, { model.message.value = it }, lines = 4)
        }
    }
}

/** The arbiter's ruling on a bounty they hold in escrow. */
@Composable
fun CatallaxConcludeScreen(
    nav: INav,
    accountViewModel: AccountViewModel,
    kind: Int,
    pubKeyHex: String,
    dTag: String,
) {
    WithTask(kind, pubKeyHex, dTag) { task ->
        val model: CatallaxConcludeViewModel = rememberViewModel { CatallaxConcludeViewModel() }
        remember { model.init(accountViewModel.account) }

        CatallaxForm(
            titleRes = Res.string.route_catallax_conclude,
            postRes = Res.string.publish,
            isActive = { task != null && !model.isPublishing.value },
            nav = nav,
            accountViewModel = accountViewModel,
            publish = { task != null && model.publish(task) },
        ) {
            task?.title()?.let { ComposerHelpText(it) }
            CatallaxResolution.entries.chunked(2).forEach { row ->
                ComposerChoiceRow {
                    row.forEach { resolution ->
                        ComposerChoiceTile(
                            title = stringRes(resolution.label()),
                            selected = model.resolution.value == resolution,
                            onClick = { model.resolution.value = resolution },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            TextField(Res.string.catallax_conclude_details, model.details.value, { model.details.value = it }, lines = 3)
            TextField(
                Res.string.catallax_conclude_receipts,
                model.receipts.value,
                { model.receipts.value = it },
                lines = 2,
                helper = stringRes(Res.string.catallax_conclude_receipts_help),
                capitalize = false,
            )
        }
    }
}
