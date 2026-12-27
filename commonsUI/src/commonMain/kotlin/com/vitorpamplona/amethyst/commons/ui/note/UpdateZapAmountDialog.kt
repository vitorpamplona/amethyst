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
package com.vitorpamplona.amethyst.commons.ui.note

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.vitorpamplona.amethyst.commons.icons.symbols.Icon
import com.vitorpamplona.amethyst.commons.icons.symbols.MaterialSymbols
import com.vitorpamplona.amethyst.commons.model.payments.PaymentOrder
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.add
import com.vitorpamplona.amethyst.commons.resources.new_amount_in_sats
import com.vitorpamplona.amethyst.commons.resources.quick_zap_amounts
import com.vitorpamplona.amethyst.commons.resources.remove
import com.vitorpamplona.amethyst.commons.resources.sats
import com.vitorpamplona.amethyst.commons.resources.zap_amounts_subtitle
import com.vitorpamplona.amethyst.commons.resources.zap_payto_section
import com.vitorpamplona.amethyst.commons.resources.zap_payto_subtitle
import com.vitorpamplona.amethyst.commons.resources.zap_payto_toggle
import com.vitorpamplona.amethyst.commons.resources.zap_privacy_section
import com.vitorpamplona.amethyst.commons.resources.zap_type_anonymous
import com.vitorpamplona.amethyst.commons.resources.zap_type_anonymous_explainer
import com.vitorpamplona.amethyst.commons.resources.zap_type_nonzap
import com.vitorpamplona.amethyst.commons.resources.zap_type_nonzap_explainer
import com.vitorpamplona.amethyst.commons.resources.zap_type_private
import com.vitorpamplona.amethyst.commons.resources.zap_type_private_explainer
import com.vitorpamplona.amethyst.commons.resources.zap_type_public
import com.vitorpamplona.amethyst.commons.resources.zap_type_public_explainer
import com.vitorpamplona.amethyst.commons.resources.zap_type_section_explainer
import com.vitorpamplona.amethyst.commons.ui.components.FormCard
import com.vitorpamplona.amethyst.commons.ui.components.FormFieldShape
import com.vitorpamplona.amethyst.commons.ui.components.FormScreenPadding
import com.vitorpamplona.amethyst.commons.ui.components.FormSection
import com.vitorpamplona.amethyst.commons.ui.components.FormSectionSpacing
import com.vitorpamplona.amethyst.commons.ui.components.FormSpinnerField
import com.vitorpamplona.amethyst.commons.ui.components.FormSwitchRow
import com.vitorpamplona.amethyst.commons.ui.components.IconButton
import com.vitorpamplona.amethyst.commons.ui.components.TitleExplainer
import com.vitorpamplona.amethyst.commons.ui.components.formFieldColors
import com.vitorpamplona.amethyst.commons.ui.components.keyboardVerticalScroll
import com.vitorpamplona.amethyst.commons.ui.components.rememberViewModel
import com.vitorpamplona.amethyst.commons.ui.insets.imePaddingSafe
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.ui.theme.ButtonBorder
import com.vitorpamplona.amethyst.commons.ui.theme.Size20Modifier
import com.vitorpamplona.amethyst.commons.ui.theme.ThemeComparisonRow
import com.vitorpamplona.amethyst.commons.ui.theme.placeholderText
import com.vitorpamplona.amethyst.commons.util.showAmount
import com.vitorpamplona.amethyst.commons.viewmodels.AccountViewModel
import com.vitorpamplona.amethyst.commons.viewmodels.mockAccountViewModel
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.utils.BigDecimal
import kotlinx.collections.immutable.toImmutableList

@OptIn(ExperimentalLayoutApi::class)
@Composable
@Preview(device = "spec:width=1900px,height=2340px,dpi=440")
fun UpdateZapAmountContentPreview() {
    val accountViewModel = mockAccountViewModel()
    val vm: UpdateZapAmountViewModel = rememberViewModel { UpdateZapAmountViewModel() }
    vm.init(accountViewModel)

    ThemeComparisonRow {
        UpdateZapAmountContent(
            postViewModel = vm,
            onClose = {},
            accountViewModel = accountViewModel,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateZapAmountContent(
    postViewModel: UpdateZapAmountViewModel,
    onClose: () -> Unit,
    accountViewModel: AccountViewModel,
    trailingContent: @Composable ColumnScope.() -> Unit = {},
) {
    val zapTypes =
        listOf(
            Triple(
                ZapReceiptEvent.ZapType.PUBLIC,
                stringRes(id = Res.string.zap_type_public),
                stringRes(id = Res.string.zap_type_public_explainer),
            ),
            Triple(
                ZapReceiptEvent.ZapType.PRIVATE,
                stringRes(id = Res.string.zap_type_private),
                stringRes(id = Res.string.zap_type_private_explainer),
            ),
            Triple(
                ZapReceiptEvent.ZapType.ANONYMOUS,
                stringRes(id = Res.string.zap_type_anonymous),
                stringRes(id = Res.string.zap_type_anonymous_explainer),
            ),
            Triple(
                ZapReceiptEvent.ZapType.NONZAP,
                stringRes(id = Res.string.zap_type_nonzap),
                stringRes(id = Res.string.zap_type_nonzap_explainer),
            ),
        )

    val zapOptions =
        remember {
            zapTypes.map { TitleExplainer(it.second, it.third) }.toImmutableList()
        }

    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .imePaddingSafe()
                .keyboardVerticalScroll(rememberScrollState())
                .padding(FormScreenPadding),
        verticalArrangement = Arrangement.spacedBy(FormSectionSpacing),
    ) {
        // ── Section 1: Quick Zap Amounts ──────────────────────────────────────
        FormSection(
            title = stringRes(Res.string.quick_zap_amounts),
            subtitle = stringRes(Res.string.zap_amounts_subtitle),
        ) {
            QuickZapAmounts(postViewModel, accountViewModel)
        }

        // ── Section 2: Zap Privacy ────────────────────────────────────────────
        FormSection(
            title = stringRes(Res.string.zap_privacy_section),
            subtitle = stringRes(Res.string.zap_type_section_explainer),
        ) {
            FormSpinnerField(
                placeholder =
                    zapTypes
                        .firstOrNull { it.first == accountViewModel.defaultZapType() }
                        ?.second
                        ?: zapTypes.firstOrNull()?.second
                        ?: "",
                options = zapOptions,
                onSelect = { postViewModel.selectedZapType = zapTypes[it].first },
                leadingIcon = MaterialSymbols.Visibility,
            )
        }

        // ── Section 3: Pay-to hand-off ───────────────────────────────────────
        FormSection(title = stringRes(Res.string.zap_payto_section)) {
            FormCard {
                FormSwitchRow(
                    title = stringRes(Res.string.zap_payto_toggle),
                    subtitle = stringRes(Res.string.zap_payto_subtitle),
                    checked = postViewModel.showPayToChip,
                    onCheckedChange = { postViewModel.showPayToChip = it },
                )
            }
        }

        trailingContent()
    }
}

/**
 * The quick-zap presets as draggable chips, then the field that adds one. Long-press a chip to
 * drag it to a new position; its X removes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickZapAmounts(
    postViewModel: UpdateZapAmountViewModel,
    accountViewModel: AccountViewModel,
) {
    // Amount chips — long-press a chip to drag it to a new position; the X
    // removes it. animateContentSize smooths add/remove. Identity (and the
    // bounds map + drag target) is keyed by the amount value, not the slot
    // index, so reordering doesn't restart the in-flight drag gesture.
    var draggingAmount by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    val itemBounds = remember { mutableStateMapOf<Long, Rect>() }

    FlowRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // The preview starts on the rail the payment order picks, as the live chip does.
        val prefersNutzap = remember(accountViewModel) { PaymentOrder.prefersNutzap(accountViewModel.account.settings.paymentRoutes()) }
        postViewModel.amountSet.forEach { amountInSats ->
            key(amountInSats) {
                val dragging = draggingAmount == amountInSats
                ZapAmountPresetChip(
                    prefersNutzap = prefersNutzap,
                    amountInSats = amountInSats,
                    onRemove = { postViewModel.removeAmount(amountInSats) },
                    modifier =
                        Modifier
                            .onGloballyPositioned { itemBounds[amountInSats] = it.boundsInParent() }
                            // pointerInput must sit OUTSIDE the graphicsLayer
                            // translation below — otherwise the layer moving under
                            // the finger distorts the per-frame drag deltas and the
                            // drag runs away / never settles.
                            .pointerInput(amountInSats) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        draggingAmount = amountInSats
                                        dragOffset = Offset.Zero
                                    },
                                    onDragEnd = {
                                        draggingAmount = null
                                        dragOffset = Offset.Zero
                                    },
                                    onDragCancel = {
                                        draggingAmount = null
                                        dragOffset = Offset.Zero
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragOffset += amount
                                        val from = draggingAmount ?: return@detectDragGesturesAfterLongPress
                                        val fromBounds = itemBounds[from] ?: return@detectDragGesturesAfterLongPress
                                        val pointer = fromBounds.center + dragOffset
                                        val targetAmount =
                                            itemBounds.entries
                                                .firstOrNull { (amt, rect) -> amt != from && rect.contains(pointer) }
                                                ?.key
                                        if (targetAmount != null) {
                                            val targetBounds = itemBounds[targetAmount]
                                            postViewModel.moveAmount(
                                                postViewModel.amountSet.indexOf(from),
                                                postViewModel.amountSet.indexOf(targetAmount),
                                            )
                                            // Keep the chip under the finger across the slot swap.
                                            if (targetBounds != null) dragOffset = pointer - targetBounds.center
                                        }
                                    },
                                )
                            }.zIndex(if (dragging) 1f else 0f)
                            .graphicsLayer {
                                if (dragging) {
                                    translationX = dragOffset.x
                                    translationY = dragOffset.y
                                }
                            },
                )
            }
        }
    }

    ZapSatsField(
        value = postViewModel.nextAmount,
        onValueChange = { postViewModel.nextAmount = it },
        description = stringRes(Res.string.new_amount_in_sats),
        onDone = { if (postViewModel.nextAmount.text.isNotBlank()) postViewModel.addAmount() },
        trailingIcon = {
            IconButton(
                onClick = postViewModel::addAmount,
                shape = ButtonBorder,
                enabled = postViewModel.nextAmount.text.isNotBlank(),
            ) {
                Icon(
                    symbol = MaterialSymbols.AddCircle,
                    contentDescription = stringRes(Res.string.add),
                    modifier = Size20Modifier,
                )
            }
        },
    )
}

/**
 * A whole-sats amount in the form look for a [TextFieldValue] state: a bolt, the numeric keyboard
 * and a gray "sats" suffix. Placeholder-only, so [description] names it for screen readers.
 * [onDone] runs on the keyboard's Done key.
 */
@Composable
internal fun ZapSatsField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    placeholder: String = "21000",
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    onDone: (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = description },
        textStyle = textStyle,
        placeholder = { Text(text = placeholder, style = textStyle) },
        leadingIcon = { Icon(MaterialSymbols.Bolt, contentDescription = null, modifier = Size20Modifier) },
        trailingIcon = trailingIcon,
        suffix = { Text(text = stringRes(Res.string.sats), style = textStyle) },
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                keyboardType = KeyboardType.Number,
                imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default,
            ),
        keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
        singleLine = true,
        shape = FormFieldShape,
        colors = formFieldColors(),
    )
}

/**
 * A quick-zap preset chip that mirrors the live feed chip: the amount with the
 * rails it could pay on — the amount-tier default rail in colour on the left,
 * the alternatives in monochrome — plus an X to remove it. No recipient context
 * here, so the rails are the ones a preset of this size could use (cashu,
 * Lightning, and on-chain at/above the minimum).
 */
@Composable
private fun ZapAmountPresetChip(
    amountInSats: Long,
    prefersNutzap: Boolean,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rails = remember(amountInSats, prefersNutzap) { previewRailsFor(amountInSats, prefersNutzap) }
    // Mirrors the popup: one outlined track, the default rail + amount grouped in a
    // highlighted "thumb", the alternatives as quiet mono icons, then the remove X.
    Surface(
        shape = ButtonBorder,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(start = 4.dp, end = 2.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ZapRailIcon(rails.first(), colored = true)
                Spacer(Modifier.width(5.dp))
                Text(
                    text = showAmount(BigDecimal(amountInSats)),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            rails.drop(1).forEach { rail ->
                Spacer(Modifier.width(8.dp))
                ZapRailIcon(rail, colored = false, size = 14.dp)
            }
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                Icon(
                    symbol = MaterialSymbols.Close,
                    contentDescription = stringRes(Res.string.remove),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.placeholderText,
                )
            }
        }
    }
}
