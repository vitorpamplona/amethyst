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
package com.vitorpamplona.amethyst.commons.notices.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.vitorpamplona.amethyst.commons.actions.ConcordPinOutcome
import com.vitorpamplona.amethyst.commons.model.Bolt12ZapFailure
import com.vitorpamplona.amethyst.commons.model.nip47WalletConnect.NwcSignerState
import com.vitorpamplona.amethyst.commons.model.payments.PayerFailure
import com.vitorpamplona.amethyst.commons.notices.ActionFailed
import com.vitorpamplona.amethyst.commons.notices.Bolt12OfferNotice
import com.vitorpamplona.amethyst.commons.notices.CashuMeltNotice
import com.vitorpamplona.amethyst.commons.notices.CashuRedeemNotice
import com.vitorpamplona.amethyst.commons.notices.CashuUnsavedEcash
import com.vitorpamplona.amethyst.commons.notices.ClinkDebitFailed
import com.vitorpamplona.amethyst.commons.notices.ConcordNotice
import com.vitorpamplona.amethyst.commons.notices.EmojiListNotice
import com.vitorpamplona.amethyst.commons.notices.InvoiceNotice
import com.vitorpamplona.amethyst.commons.notices.InvoicePaymentNotice
import com.vitorpamplona.amethyst.commons.notices.LnurlFailureDetail
import com.vitorpamplona.amethyst.commons.notices.MarketNotice
import com.vitorpamplona.amethyst.commons.notices.MarmotNotice
import com.vitorpamplona.amethyst.commons.notices.MuteSetSubscriptionNotice
import com.vitorpamplona.amethyst.commons.notices.NoWalletFound
import com.vitorpamplona.amethyst.commons.notices.NoteActionNotice
import com.vitorpamplona.amethyst.commons.notices.NutzapNotice
import com.vitorpamplona.amethyst.commons.notices.NwcFailure
import com.vitorpamplona.amethyst.commons.notices.PeopleListNotice
import com.vitorpamplona.amethyst.commons.notices.PollNotice
import com.vitorpamplona.amethyst.commons.notices.PostNotSent
import com.vitorpamplona.amethyst.commons.notices.PowPublishFailed
import com.vitorpamplona.amethyst.commons.notices.RelayGroupCreateNotice
import com.vitorpamplona.amethyst.commons.notices.RelayGroupNotice
import com.vitorpamplona.amethyst.commons.notices.ResolvedNotice
import com.vitorpamplona.amethyst.commons.notices.SignerNotice
import com.vitorpamplona.amethyst.commons.notices.UploadNotice
import com.vitorpamplona.amethyst.commons.notices.UserNotice
import com.vitorpamplona.amethyst.commons.notices.UserNoticeResolver
import com.vitorpamplona.amethyst.commons.notices.V4VNotice
import com.vitorpamplona.amethyst.commons.notices.VanishRequestNotSent
import com.vitorpamplona.amethyst.commons.notices.ZapNotice
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.action_failed_description
import com.vitorpamplona.amethyst.commons.resources.action_failed_title
import com.vitorpamplona.amethyst.commons.resources.backup_keys_secret_label
import com.vitorpamplona.amethyst.commons.resources.bolt12_offers
import com.vitorpamplona.amethyst.commons.resources.bolt12_payment_failed
import com.vitorpamplona.amethyst.commons.resources.bolt12_payment_sent
import com.vitorpamplona.amethyst.commons.resources.bolt12_zap_error
import com.vitorpamplona.amethyst.commons.resources.bolt12_zap_invalid_receipt
import com.vitorpamplona.amethyst.commons.resources.bolt12_zap_paid_no_receipt
import com.vitorpamplona.amethyst.commons.resources.browser_extension_no_private_zaps
import com.vitorpamplona.amethyst.commons.resources.browser_extension_other_account
import com.vitorpamplona.amethyst.commons.resources.browser_extension_other_account_description
import com.vitorpamplona.amethyst.commons.resources.callback_url_not_found_in_the_user_s_lightning_address_server_configuration_with_user
import com.vitorpamplona.amethyst.commons.resources.cashu_failed_redemption
import com.vitorpamplona.amethyst.commons.resources.cashu_failed_redemption_explainer_error_msg
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_aborted
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_cannot_fund
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_fee_too_high
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_insufficient
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_no_quote
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_paid_unrecorded
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_refused
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_unconfirmed
import com.vitorpamplona.amethyst.commons.resources.cashu_melt_wrong_quote
import com.vitorpamplona.amethyst.commons.resources.cashu_recover_from_seed_hint
import com.vitorpamplona.amethyst.commons.resources.cashu_sats
import com.vitorpamplona.amethyst.commons.resources.cashu_sats_lost
import com.vitorpamplona.amethyst.commons.resources.cashu_sats_returned
import com.vitorpamplona.amethyst.commons.resources.cashu_settings_restore_title
import com.vitorpamplona.amethyst.commons.resources.cashu_successful_redemption
import com.vitorpamplona.amethyst.commons.resources.cashu_successful_redemption_explainer
import com.vitorpamplona.amethyst.commons.resources.cashu_unsafe_mint_url
import com.vitorpamplona.amethyst.commons.resources.cashu_unsafe_mint_url_explainer
import com.vitorpamplona.amethyst.commons.resources.clink_debit_no_response
import com.vitorpamplona.amethyst.commons.resources.concord_channel_rotate_key
import com.vitorpamplona.amethyst.commons.resources.concord_channel_rotate_key_done
import com.vitorpamplona.amethyst.commons.resources.concord_channel_rotate_key_failed
import com.vitorpamplona.amethyst.commons.resources.concord_direct_invites_title
import com.vitorpamplona.amethyst.commons.resources.concord_dissolve_community
import com.vitorpamplona.amethyst.commons.resources.concord_dissolve_failed
import com.vitorpamplona.amethyst.commons.resources.concord_invite_failed_not_saved
import com.vitorpamplona.amethyst.commons.resources.concord_invite_mint_failed
import com.vitorpamplona.amethyst.commons.resources.concord_invite_title
import com.vitorpamplona.amethyst.commons.resources.concord_join_not_saved_named
import com.vitorpamplona.amethyst.commons.resources.concord_kicked_message
import com.vitorpamplona.amethyst.commons.resources.concord_kicked_message_unnamed
import com.vitorpamplona.amethyst.commons.resources.concord_kicked_title
import com.vitorpamplona.amethyst.commons.resources.concord_members_kick_failed
import com.vitorpamplona.amethyst.commons.resources.concord_members_roles_failed
import com.vitorpamplona.amethyst.commons.resources.concord_members_roles_title
import com.vitorpamplona.amethyst.commons.resources.concord_members_timeout_failed
import com.vitorpamplona.amethyst.commons.resources.concord_members_title
import com.vitorpamplona.amethyst.commons.resources.concord_nickname_failed
import com.vitorpamplona.amethyst.commons.resources.concord_pin_failed_generic
import com.vitorpamplona.amethyst.commons.resources.concord_pin_failed_message
import com.vitorpamplona.amethyst.commons.resources.concord_pin_failed_title
import com.vitorpamplona.amethyst.commons.resources.concord_pin_failed_too_large
import com.vitorpamplona.amethyst.commons.resources.concord_pin_failed_too_many
import com.vitorpamplona.amethyst.commons.resources.concord_pin_failed_unavailable
import com.vitorpamplona.amethyst.commons.resources.concord_role_editor_bits_not_held
import com.vitorpamplona.amethyst.commons.resources.concord_role_editor_title
import com.vitorpamplona.amethyst.commons.resources.concord_roles_v2_grants_unsupported
import com.vitorpamplona.amethyst.commons.resources.concord_roles_v2_private_channel_unsupported
import com.vitorpamplona.amethyst.commons.resources.concord_roles_v2_roles_unsupported
import com.vitorpamplona.amethyst.commons.resources.concord_roles_v2_title
import com.vitorpamplona.amethyst.commons.resources.concord_timeout_cannot_react
import com.vitorpamplona.amethyst.commons.resources.concord_timeout_title
import com.vitorpamplona.amethyst.commons.resources.could_not_assemble_lnurl_from_lightning_address_check_the_user_s_setup
import com.vitorpamplona.amethyst.commons.resources.could_not_fetch_invoice_from_details
import com.vitorpamplona.amethyst.commons.resources.could_not_resolve_check_if_you_are_connected_if_the_server_is_up_and_if_the_lightning_address_is_correct_exception
import com.vitorpamplona.amethyst.commons.resources.draft_note
import com.vitorpamplona.amethyst.commons.resources.emoji_list_not_loaded_description
import com.vitorpamplona.amethyst.commons.resources.emoji_list_not_loaded_title
import com.vitorpamplona.amethyst.commons.resources.emoji_packs_title
import com.vitorpamplona.amethyst.commons.resources.error_dialog_pay_invoice_error
import com.vitorpamplona.amethyst.commons.resources.error_dialog_zap_error
import com.vitorpamplona.amethyst.commons.resources.error_parsing_error_message
import com.vitorpamplona.amethyst.commons.resources.error_parsing_json_from_lightning_address_check_the_user_s_lightning_setup_with_user
import com.vitorpamplona.amethyst.commons.resources.error_parsing_json_from_lightning_address_s_invoice_fetch_check_the_user_s_lightning_setup_with_user
import com.vitorpamplona.amethyst.commons.resources.error_unable_to_fetch_invoice
import com.vitorpamplona.amethyst.commons.resources.follow_sets
import com.vitorpamplona.amethyst.commons.resources.hidden_words_lists_title
import com.vitorpamplona.amethyst.commons.resources.incorrect_invoice_amount_sats_from_it_should_have_been
import com.vitorpamplona.amethyst.commons.resources.it_s_not_possible_to_quote_to_a_draft_note
import com.vitorpamplona.amethyst.commons.resources.kind_private_zaps
import com.vitorpamplona.amethyst.commons.resources.lightning_amount_above_receiver_maximum
import com.vitorpamplona.amethyst.commons.resources.lightning_amount_below_receiver_minimum
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_boost_posts
import com.vitorpamplona.amethyst.commons.resources.login_with_a_private_key_to_be_able_to_sign_events
import com.vitorpamplona.amethyst.commons.resources.marmot_emoji_upload_failed
import com.vitorpamplona.amethyst.commons.resources.marmot_group_composer_reinitialized
import com.vitorpamplona.amethyst.commons.resources.marmot_group_default_name
import com.vitorpamplona.amethyst.commons.resources.marmot_media_epoch_moved
import com.vitorpamplona.amethyst.commons.resources.missing_lud16
import com.vitorpamplona.amethyst.commons.resources.mute_set_subscriptions_not_loaded_description
import com.vitorpamplona.amethyst.commons.resources.no_lightning_address_set
import com.vitorpamplona.amethyst.commons.resources.no_wallet_found
import com.vitorpamplona.amethyst.commons.resources.nutzap_failed_no_event
import com.vitorpamplona.amethyst.commons.resources.nutzap_failed_no_recipient
import com.vitorpamplona.amethyst.commons.resources.nutzap_failed_private_note
import com.vitorpamplona.amethyst.commons.resources.nutzap_failed_title
import com.vitorpamplona.amethyst.commons.resources.nutzap_not_sent_denied
import com.vitorpamplona.amethyst.commons.resources.nutzap_sent_unrecorded
import com.vitorpamplona.amethyst.commons.resources.payment_not_confirmed
import com.vitorpamplona.amethyst.commons.resources.payment_paid_but_not_recorded
import com.vitorpamplona.amethyst.commons.resources.people_list_not_found_description
import com.vitorpamplona.amethyst.commons.resources.podcast_value_error_title
import com.vitorpamplona.amethyst.commons.resources.podcast_value_keysend_not_supported
import com.vitorpamplona.amethyst.commons.resources.podcast_value_keysend_requires_nwc
import com.vitorpamplona.amethyst.commons.resources.podcast_value_no_recipients
import com.vitorpamplona.amethyst.commons.resources.poll_withdraw_refused
import com.vitorpamplona.amethyst.commons.resources.poll_withdraw_vote
import com.vitorpamplona.amethyst.commons.resources.post_not_sent_signer_failed
import com.vitorpamplona.amethyst.commons.resources.post_not_sent_signer_refused
import com.vitorpamplona.amethyst.commons.resources.post_not_sent_signer_timed_out
import com.vitorpamplona.amethyst.commons.resources.post_not_sent_title
import com.vitorpamplona.amethyst.commons.resources.pow_publish_failed
import com.vitorpamplona.amethyst.commons.resources.pow_publish_failed_retry
import com.vitorpamplona.amethyst.commons.resources.pow_settings_title
import com.vitorpamplona.amethyst.commons.resources.private_note_cannot_send_privately
import com.vitorpamplona.amethyst.commons.resources.private_note_cited_publicly
import com.vitorpamplona.amethyst.commons.resources.private_rumor_info_title
import com.vitorpamplona.amethyst.commons.resources.read_only_user
import com.vitorpamplona.amethyst.commons.resources.relay_group_create_not_followed
import com.vitorpamplona.amethyst.commons.resources.relay_group_create_not_followed_title
import com.vitorpamplona.amethyst.commons.resources.relay_group_create_unconfirmed
import com.vitorpamplona.amethyst.commons.resources.relay_group_create_unconfirmed_title
import com.vitorpamplona.amethyst.commons.resources.relay_group_host_refuses_kind_description
import com.vitorpamplona.amethyst.commons.resources.relay_group_host_refuses_kind_title
import com.vitorpamplona.amethyst.commons.resources.relay_group_host_unknown_description
import com.vitorpamplona.amethyst.commons.resources.relay_group_host_unknown_title
import com.vitorpamplona.amethyst.commons.resources.relay_group_pin_refused_title
import com.vitorpamplona.amethyst.commons.resources.relay_group_unpin_refused_title
import com.vitorpamplona.amethyst.commons.resources.request_to_vanish
import com.vitorpamplona.amethyst.commons.resources.reset_marmot_failure
import com.vitorpamplona.amethyst.commons.resources.reset_marmot_state
import com.vitorpamplona.amethyst.commons.resources.reset_marmot_success
import com.vitorpamplona.amethyst.commons.resources.secret_key_in_text
import com.vitorpamplona.amethyst.commons.resources.signer_illegal_state_exception_description
import com.vitorpamplona.amethyst.commons.resources.signer_not_found_exception
import com.vitorpamplona.amethyst.commons.resources.signer_not_found_exception_description
import com.vitorpamplona.amethyst.commons.resources.the_receiver_s_lightning_service_at_is_not_available_it_was_calculated_from_the_lightning_address_error_check_if_the_server_is_up_and_if_the_lightning_address_is_correct
import com.vitorpamplona.amethyst.commons.resources.unable_to_create_a_lightning_invoice_before_sending_the_zap_element_pr_not_found_in_the_resulting_json_with_user
import com.vitorpamplona.amethyst.commons.resources.unable_to_create_a_lightning_invoice_before_sending_the_zap_the_receiver_s_lightning_wallet_sent_the_following_error
import com.vitorpamplona.amethyst.commons.resources.unable_to_create_a_lightning_invoice_before_sending_the_zap_the_receiver_s_lightning_wallet_sent_the_following_error_with_user
import com.vitorpamplona.amethyst.commons.resources.unauthorized_exception
import com.vitorpamplona.amethyst.commons.resources.unauthorized_exception_description
import com.vitorpamplona.amethyst.commons.resources.upload_other_server_message
import com.vitorpamplona.amethyst.commons.resources.upload_other_server_message_with_reason
import com.vitorpamplona.amethyst.commons.resources.upload_other_server_title
import com.vitorpamplona.amethyst.commons.resources.user_does_not_have_a_lightning_address_setup_to_receive_sats
import com.vitorpamplona.amethyst.commons.resources.user_x_does_not_have_a_lightning_address_setup_to_receive_sats
import com.vitorpamplona.amethyst.commons.resources.video_compression_failed_message
import com.vitorpamplona.amethyst.commons.resources.video_compression_failed_message_with_reason
import com.vitorpamplona.amethyst.commons.resources.video_compression_failed_title
import com.vitorpamplona.amethyst.commons.resources.video_compression_hdr_message
import com.vitorpamplona.amethyst.commons.resources.video_compression_hdr_title
import com.vitorpamplona.amethyst.commons.resources.video_compression_hevc_unavailable_message
import com.vitorpamplona.amethyst.commons.resources.video_compression_hevc_unavailable_title
import com.vitorpamplona.amethyst.commons.resources.video_compression_not_smaller_message
import com.vitorpamplona.amethyst.commons.resources.video_compression_not_smaller_title
import com.vitorpamplona.amethyst.commons.resources.wallet_connect_no_response_error
import com.vitorpamplona.amethyst.commons.resources.wallet_connect_pay_invoice_error_error
import com.vitorpamplona.amethyst.commons.resources.wallet_connect_unreadable_response_error
import com.vitorpamplona.amethyst.commons.resources.zap_cashu_melt_failed
import com.vitorpamplona.amethyst.commons.service.HttpStatusMessages
import com.vitorpamplona.amethyst.commons.service.pow.powKindLabelRes
import com.vitorpamplona.amethyst.commons.ui.components.InformationDialog
import com.vitorpamplona.amethyst.commons.ui.components.toasts.ToastSeverity
import com.vitorpamplona.amethyst.commons.ui.loadPluralStringRes
import com.vitorpamplona.amethyst.commons.ui.loadStringRes
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource

/** A piece of notice text: a literal, or a (plural) string resource whose arguments are texts too. */
sealed interface NoticeTxt {
    class Raw(
        val text: String,
    ) : NoticeTxt

    class Str(
        val res: StringResource,
        val args: List<NoticeTxt> = emptyList(),
    ) : NoticeTxt

    class Plural(
        val res: PluralStringResource,
        val count: Int,
        val args: List<NoticeTxt> = emptyList(),
    ) : NoticeTxt

    /** Sentences joined with a space. */
    class Sentences(
        val parts: List<NoticeTxt>,
    ) : NoticeTxt
}

/** The localized parts of a [UserNotice]; [cause] is shown as expandable details. */
class NoticeText(
    val title: StringResource,
    val message: NoticeTxt,
    val cause: Throwable? = null,
)

private fun raw(text: String?) = NoticeTxt.Raw(text.orEmpty())

private fun str(
    res: StringResource,
    vararg args: NoticeTxt,
) = NoticeTxt.Str(res, args.toList())

private fun text(
    title: StringResource,
    message: StringResource,
) = NoticeText(title, str(message))

private fun LnurlFailureDetail.txt(): NoticeTxt =
    when (this) {
        is LnurlFailureDetail.ServerMessage -> {
            raw(text)
        }

        is LnurlFailureDetail.HttpStatus -> {
            HttpStatusMessages.resourceIdFor(code)?.let { str(it) }
                ?: raw(reason.ifBlank { null } ?: code.toString())
        }
    }

/** The sentence for a NIP-47 [NwcFailure], shared by every payment surface. */
fun NwcFailure.txt(): NoticeTxt =
    when (this) {
        NwcFailure.Unreadable -> {
            str(Res.string.wallet_connect_unreadable_response_error)
        }

        is NwcFailure.Refused -> {
            message?.let { raw(it) } ?: str(Res.string.error_parsing_error_message)
        }

        NwcFailure.TimedOut -> {
            NoticeTxt.Plural(
                Res.plurals.wallet_connect_no_response_error,
                NwcSignerState.NWC_RESPONSE_TIMEOUT_SECONDS,
                listOf(raw(NwcSignerState.NWC_RESPONSE_TIMEOUT_SECONDS.toString())),
            )
        }
    }

private fun PostNotSent.Reason.text(): StringResource =
    when (this) {
        PostNotSent.Reason.SignerTimedOut -> Res.string.post_not_sent_signer_timed_out
        PostNotSent.Reason.SignerRefused -> Res.string.post_not_sent_signer_refused
        PostNotSent.Reason.SignerFailed -> Res.string.post_not_sent_signer_failed
    }

/** The one place a [UserNotice] becomes words. Exhaustive: a new notice must be given its text here. */
fun UserNotice.text(): NoticeText =
    when (this) {
        SignerNotice.ReadOnly -> {
            text(Res.string.read_only_user, Res.string.login_with_a_private_key_to_be_able_to_sign_events)
        }

        SignerNotice.UnauthorizedDecryption -> {
            text(Res.string.unauthorized_exception, Res.string.unauthorized_exception_description)
        }

        SignerNotice.SignerNotFound -> {
            text(Res.string.signer_not_found_exception, Res.string.signer_not_found_exception_description)
        }

        SignerNotice.OtherExtensionAccount -> {
            text(Res.string.browser_extension_other_account, Res.string.browser_extension_other_account_description)
        }

        SignerNotice.NoPrivateZaps -> {
            text(Res.string.kind_private_zaps, Res.string.browser_extension_no_private_zaps)
        }

        is SignerNotice.Failed -> {
            NoticeText(Res.string.signer_not_found_exception, str(Res.string.signer_illegal_state_exception_description), cause)
        }

        is ActionFailed -> {
            NoticeText(Res.string.action_failed_title, str(Res.string.action_failed_description), cause)
        }

        is PostNotSent -> {
            NoticeText(Res.string.post_not_sent_title, str(reason.text()), cause)
        }

        is VanishRequestNotSent -> {
            NoticeText(Res.string.request_to_vanish, str(reason.text()), cause)
        }

        EmojiListNotice.NotLoaded -> {
            text(Res.string.emoji_list_not_loaded_title, Res.string.emoji_list_not_loaded_description)
        }

        MuteSetSubscriptionNotice.ListNotLoaded -> {
            text(Res.string.hidden_words_lists_title, Res.string.mute_set_subscriptions_not_loaded_description)
        }

        PeopleListNotice.NotFound -> {
            text(Res.string.follow_sets, Res.string.people_list_not_found_description)
        }

        NoteActionNotice.CannotQuoteDraft -> {
            text(Res.string.draft_note, Res.string.it_s_not_possible_to_quote_to_a_draft_note)
        }

        NoteActionNotice.ReadOnlyCannotBoost -> {
            text(Res.string.read_only_user, Res.string.login_with_a_private_key_to_be_able_to_boost_posts)
        }

        NoteActionNotice.CitesPrivateNote -> {
            text(Res.string.private_rumor_info_title, Res.string.private_note_cited_publicly)
        }

        NoteActionNotice.ContainsSecretKey -> {
            text(Res.string.backup_keys_secret_label, Res.string.secret_key_in_text)
        }

        PollNotice.WithdrawRefused -> {
            text(Res.string.poll_withdraw_vote, Res.string.poll_withdraw_refused)
        }

        NoteActionNotice.CannotSendPrivately -> {
            text(Res.string.private_rumor_info_title, Res.string.private_note_cannot_send_privately)
        }

        NoteActionNotice.GroupHostUnknown -> {
            text(Res.string.relay_group_host_unknown_title, Res.string.relay_group_host_unknown_description)
        }

        is NoteActionNotice.GroupHostRefusesKind -> {
            NoticeText(Res.string.relay_group_host_refuses_kind_title, str(Res.string.relay_group_host_refuses_kind_description, raw(kind.toString())))
        }

        is UploadNotice.VideoCompressionFailed -> {
            NoticeText(
                Res.string.video_compression_failed_title,
                reason?.let { str(Res.string.video_compression_failed_message_with_reason, raw(it)) } ?: str(Res.string.video_compression_failed_message),
            )
        }

        UploadNotice.HevcUnavailable -> {
            text(Res.string.video_compression_hevc_unavailable_title, Res.string.video_compression_hevc_unavailable_message)
        }

        UploadNotice.HdrSource -> {
            text(Res.string.video_compression_hdr_title, Res.string.video_compression_hdr_message)
        }

        UploadNotice.CompressionNotSmaller -> {
            text(Res.string.video_compression_not_smaller_title, Res.string.video_compression_not_smaller_message)
        }

        is UploadNotice.UploadedToAnotherServer -> {
            NoticeText(
                Res.string.upload_other_server_title,
                reason?.let { str(Res.string.upload_other_server_message_with_reason, raw(chosenServer), raw(usedServer), raw(it)) }
                    ?: str(Res.string.upload_other_server_message, raw(chosenServer), raw(usedServer)),
            )
        }

        is PowPublishFailed -> {
            val kindLabel = str(powKindLabelRes(kind))
            if (willRetryOnRestart) {
                NoticeText(Res.string.pow_settings_title, str(Res.string.pow_publish_failed_retry, kindLabel))
            } else {
                NoticeText(Res.string.pow_settings_title, str(Res.string.pow_publish_failed, kindLabel, raw(message)))
            }
        }

        is ConcordNotice.Kicked -> {
            val name = communityName?.takeIf { it.isNotBlank() }
            if (name != null) {
                NoticeText(Res.string.concord_kicked_title, str(Res.string.concord_kicked_message, raw(name)))
            } else {
                text(Res.string.concord_kicked_title, Res.string.concord_kicked_message_unnamed)
            }
        }

        is ConcordNotice.PinFailed -> {
            text(
                Res.string.concord_pin_failed_title,
                when (outcome) {
                    ConcordPinOutcome.LIST_UNAVAILABLE -> Res.string.concord_pin_failed_unavailable
                    ConcordPinOutcome.TOO_MANY_PINS -> Res.string.concord_pin_failed_too_many
                    ConcordPinOutcome.TOO_LARGE -> Res.string.concord_pin_failed_too_large
                    ConcordPinOutcome.MESSAGE_UNAVAILABLE, ConcordPinOutcome.UNVERIFIABLE -> Res.string.concord_pin_failed_message
                    else -> Res.string.concord_pin_failed_generic
                },
            )
        }

        is ConcordNotice.JoinNotSaved -> {
            val name = communityName?.takeIf { it.isNotBlank() }
            if (name != null) {
                NoticeText(Res.string.concord_direct_invites_title, str(Res.string.concord_join_not_saved_named, raw(name)))
            } else {
                text(Res.string.concord_direct_invites_title, Res.string.concord_invite_failed_not_saved)
            }
        }

        ConcordNotice.DissolveFailed -> {
            text(Res.string.concord_dissolve_community, Res.string.concord_dissolve_failed)
        }

        ConcordNotice.InviteNotMinted -> {
            text(Res.string.concord_invite_title, Res.string.concord_invite_mint_failed)
        }

        is RelayGroupNotice.PinRefused -> {
            NoticeText(if (unpin) Res.string.relay_group_unpin_refused_title else Res.string.relay_group_pin_refused_title, raw(reason))
        }

        RelayGroupCreateNotice.Unconfirmed -> {
            text(Res.string.relay_group_create_unconfirmed_title, Res.string.relay_group_create_unconfirmed)
        }

        RelayGroupCreateNotice.NotFollowed -> {
            text(Res.string.relay_group_create_not_followed_title, Res.string.relay_group_create_not_followed)
        }

        ConcordNotice.ChannelKeyRotated -> {
            text(Res.string.concord_channel_rotate_key, Res.string.concord_channel_rotate_key_done)
        }

        ConcordNotice.ChannelKeyRotationFailed -> {
            text(Res.string.concord_channel_rotate_key, Res.string.concord_channel_rotate_key_failed)
        }

        ConcordNotice.RolesUpdateFailed -> {
            text(Res.string.concord_members_roles_title, Res.string.concord_members_roles_failed)
        }

        ConcordNotice.RoleBitsNotHeld -> {
            text(Res.string.concord_role_editor_title, Res.string.concord_role_editor_bits_not_held)
        }

        ConcordNotice.KickFailed -> {
            text(Res.string.concord_members_title, Res.string.concord_members_kick_failed)
        }

        ConcordNotice.TimeoutFailed -> {
            text(Res.string.concord_members_title, Res.string.concord_members_timeout_failed)
        }

        ConcordNotice.NicknameFailed -> {
            text(Res.string.concord_members_title, Res.string.concord_nickname_failed)
        }

        ConcordNotice.TimedOutCannotReact -> {
            text(Res.string.concord_timeout_title, Res.string.concord_timeout_cannot_react)
        }

        is ConcordNotice.RolesV2Unsupported -> {
            text(
                Res.string.concord_roles_v2_title,
                when (editor) {
                    ConcordNotice.RolesV2Editor.ROLES -> Res.string.concord_roles_v2_roles_unsupported
                    ConcordNotice.RolesV2Editor.GRANTS -> Res.string.concord_roles_v2_grants_unsupported
                    ConcordNotice.RolesV2Editor.PRIVATE_CHANNEL -> Res.string.concord_roles_v2_private_channel_unsupported
                },
            )
        }

        Bolt12OfferNotice.PaymentSent -> {
            text(Res.string.bolt12_offers, Res.string.bolt12_payment_sent)
        }

        MarmotNotice.ResetDone -> {
            text(Res.string.reset_marmot_state, Res.string.reset_marmot_success)
        }

        is MarmotNotice.ResetFailed -> {
            NoticeText(Res.string.reset_marmot_state, str(Res.string.reset_marmot_failure, raw(message)))
        }

        MarmotNotice.EmojiNotAttached -> {
            text(Res.string.emoji_packs_title, Res.string.marmot_emoji_upload_failed)
        }

        MarmotNotice.MediaEpochMoved -> {
            text(Res.string.marmot_group_default_name, Res.string.marmot_media_epoch_moved)
        }

        MarmotNotice.GroupReInitialized -> {
            text(Res.string.marmot_group_default_name, Res.string.marmot_group_composer_reinitialized)
        }

        is Bolt12OfferNotice.PaymentFailed -> {
            NoticeText(Res.string.bolt12_offers, str(Res.string.bolt12_payment_failed, raw(detail)))
        }

        NutzapNotice.PrivateNote -> {
            text(Res.string.nutzap_failed_title, Res.string.nutzap_failed_private_note)
        }

        NutzapNotice.NoRecipient -> {
            text(Res.string.nutzap_failed_title, Res.string.nutzap_failed_no_recipient)
        }

        NutzapNotice.NoEvent -> {
            text(Res.string.nutzap_failed_title, Res.string.nutzap_failed_no_event)
        }

        is NutzapNotice.MintFailed -> {
            NoticeText(Res.string.nutzap_failed_title, raw(detail))
        }

        is NutzapNotice.SendAborted -> {
            NoticeText(if (sent) PAID_BUT_NOT_RECORDED else Res.string.nutzap_failed_title, txt())
        }

        is CashuRedeemNotice.Redeemed -> {
            NoticeText(
                Res.string.cashu_successful_redemption,
                str(Res.string.cashu_successful_redemption_explainer, raw(amountSats.toString()), raw(feeSats.toString())),
            )
        }

        is CashuRedeemNotice.Failed -> {
            NoticeText(Res.string.cashu_failed_redemption, str(Res.string.cashu_failed_redemption_explainer_error_msg, raw(detail)))
        }

        is CashuRedeemNotice.UnsafeMintUrl -> {
            NoticeText(Res.string.cashu_unsafe_mint_url, str(Res.string.cashu_unsafe_mint_url_explainer, raw(detail)))
        }

        is CashuRedeemNotice.NoLightningAddress -> {
            NoticeText(
                Res.string.no_lightning_address_set,
                str(Res.string.user_x_does_not_have_a_lightning_address_setup_to_receive_sats, raw(userName)),
            )
        }

        is InvoiceNotice -> {
            NoticeText(Res.string.error_unable_to_fetch_invoice, invoiceMessage())
        }

        is ClinkDebitFailed -> {
            NoticeText(Res.string.error_dialog_pay_invoice_error, detail?.let { raw(it) } ?: str(Res.string.clink_debit_no_response))
        }

        is CashuMeltNotice -> {
            NoticeText(failureTitle(Res.string.error_dialog_pay_invoice_error), txt())
        }

        is CashuUnsavedEcash -> {
            NoticeText(
                Res.string.cashu_settings_restore_title,
                NoticeTxt.Sentences(
                    listOfNotNull(recoverFromSeedHint(satsByMint.values.sum())) +
                        satsByMint.map { (mint, sats) -> raw("\n$mint: $sats") },
                ),
            )
        }

        NoWalletFound -> {
            text(Res.string.error_dialog_zap_error, Res.string.no_wallet_found)
        }

        is MarketNotice -> {
            marketText()
        }

        is InvoicePaymentNotice.NotPaid -> {
            NoticeText(Res.string.error_dialog_pay_invoice_error, failure?.txt() ?: str(Res.string.no_wallet_found))
        }

        is InvoicePaymentNotice.Unclear -> {
            NoticeText(Res.string.payment_not_confirmed, failure.txt())
        }

        is InvoicePaymentNotice.PaidWithNotice -> {
            NoticeText(PAID_BUT_NOT_RECORDED, failure.txt())
        }

        is ZapNotice.MissingLnAddress -> {
            NoticeText(
                Res.string.missing_lud16,
                if (userName != null) {
                    str(Res.string.user_x_does_not_have_a_lightning_address_setup_to_receive_sats, raw(userName))
                } else {
                    str(Res.string.user_does_not_have_a_lightning_address_setup_to_receive_sats)
                },
            )
        }

        is ZapNotice.PayInvoiceFailed -> {
            NoticeText(
                Res.string.error_dialog_pay_invoice_error,
                if (failure == NwcFailure.TimedOut) failure.txt() else str(Res.string.wallet_connect_pay_invoice_error_error, failure.txt()),
            )
        }

        is ZapNotice.Bolt12ReceiptFailed -> {
            text(
                Res.string.bolt12_zap_error,
                when (failure) {
                    Bolt12ZapFailure.PaidNoReceipt -> Res.string.bolt12_zap_paid_no_receipt
                    Bolt12ZapFailure.InvalidReceipt -> Res.string.bolt12_zap_invalid_receipt
                    Bolt12ZapFailure.Unconfirmed -> Res.string.wallet_connect_unreadable_response_error
                },
            )
        }

        is ZapNotice.Bolt12PaymentFailed -> {
            NoticeText(Res.string.bolt12_zap_error, str(Res.string.bolt12_payment_failed, raw(detail)))
        }

        ZapNotice.Bolt12PaymentTimedOut -> {
            NoticeText(Res.string.bolt12_zap_error, str(Res.string.bolt12_payment_failed, NwcFailure.TimedOut.txt()))
        }

        is ZapNotice.FallbackFailed -> {
            NoticeText(Res.string.error_dialog_zap_error, raw(message))
        }

        is ZapNotice.CashuMeltFailed -> {
            NoticeText(failure.failureTitle(Res.string.error_dialog_zap_error), failure.txt())
        }

        V4VNotice.NoRecipients -> {
            text(Res.string.podcast_value_error_title, Res.string.podcast_value_no_recipients)
        }

        V4VNotice.KeysendNotSupported -> {
            text(Res.string.podcast_value_error_title, Res.string.podcast_value_keysend_not_supported)
        }

        V4VNotice.KeysendRequiresNwc -> {
            text(Res.string.podcast_value_error_title, Res.string.podcast_value_keysend_requires_nwc)
        }

        is V4VNotice.PaymentFailed -> {
            NoticeText(Res.string.error_dialog_pay_invoice_error, failure.txt())
        }
    }

private fun InvoiceNotice.invoiceMessage(): NoticeTxt =
    when (this) {
        is InvoiceNotice.CannotAssembleLnurl -> {
            str(Res.string.could_not_assemble_lnurl_from_lightning_address_check_the_user_s_setup, raw(lnAddress))
        }

        is InvoiceNotice.ServiceUnavailable -> {
            str(
                Res.string.the_receiver_s_lightning_service_at_is_not_available_it_was_calculated_from_the_lightning_address_error_check_if_the_server_is_up_and_if_the_lightning_address_is_correct,
                raw(url),
                raw(lnAddress),
                detail.txt(),
            )
        }

        is InvoiceNotice.CannotResolve -> {
            str(
                Res.string.could_not_resolve_check_if_you_are_connected_if_the_server_is_up_and_if_the_lightning_address_is_correct_exception,
                raw(url),
                raw(lnAddress),
                raw(cause),
            )
        }

        is InvoiceNotice.CannotFetch -> {
            str(Res.string.could_not_fetch_invoice_from_details, raw(callback), detail.txt())
        }

        is InvoiceNotice.AddressJsonInvalid -> {
            str(Res.string.error_parsing_json_from_lightning_address_check_the_user_s_lightning_setup_with_user, raw(lnAddress))
        }

        is InvoiceNotice.CallbackNotFound -> {
            str(Res.string.callback_url_not_found_in_the_user_s_lightning_address_server_configuration_with_user, raw(lnAddress))
        }

        is InvoiceNotice.InvoiceJsonInvalid -> {
            str(Res.string.error_parsing_json_from_lightning_address_s_invoice_fetch_check_the_user_s_lightning_setup_with_user, raw(lnAddress))
        }

        is InvoiceNotice.WalletRefused -> {
            str(
                Res.string.unable_to_create_a_lightning_invoice_before_sending_the_zap_the_receiver_s_lightning_wallet_sent_the_following_error_with_user,
                raw(lnAddress),
                raw(reason),
            )
        }

        is InvoiceNotice.AmountBelowMinimum -> {
            satsPlural(Res.plurals.lightning_amount_below_receiver_minimum, lnAddress, minSats)
        }

        is InvoiceNotice.AmountAboveMaximum -> {
            satsPlural(Res.plurals.lightning_amount_above_receiver_maximum, lnAddress, maxSats)
        }

        is InvoiceNotice.InvoiceMissing -> {
            str(
                Res.string.unable_to_create_a_lightning_invoice_before_sending_the_zap_element_pr_not_found_in_the_resulting_json_with_user,
                raw(lnAddress),
            )
        }

        is InvoiceNotice.WrongAmount -> {
            str(
                Res.string.incorrect_invoice_amount_sats_from_it_should_have_been,
                raw(invoiceSats.toString()),
                raw(lnAddress),
                raw(expectedSats.toString()),
            )
        }

        is InvoiceNotice.ReceiverFailed -> {
            str(
                Res.string.unable_to_create_a_lightning_invoice_before_sending_the_zap_the_receiver_s_lightning_wallet_sent_the_following_error,
                raw(message),
            )
        }

        is InvoiceNotice.Unexpected -> {
            message?.let { raw(it) } ?: str(Res.string.error_parsing_error_message)
        }
    }

/** "[lnAddress] … 1,234 sats": the count picks the plural form, capped to what a plural takes. */
private fun satsPlural(
    res: PluralStringResource,
    lnAddress: String,
    sats: Long,
) = NoticeTxt.Plural(res, sats.coerceIn(0, Int.MAX_VALUE.toLong()).toInt(), listOf(raw(lnAddress), raw(formatGrouped(sats))))

suspend fun NoticeTxt.loadText(): String =
    when (this) {
        is NoticeTxt.Raw -> text
        is NoticeTxt.Str -> if (args.isEmpty()) loadStringRes(res) else loadStringRes(res, *args.map { it.loadText() }.toTypedArray())
        is NoticeTxt.Plural -> loadPluralStringRes(res, count, *args.map { it.loadText() }.toTypedArray())
        is NoticeTxt.Sentences -> parts.map { it.loadText() }.joinToString(" ")
    }

@Composable
fun NoticeTxt.renderText(): String =
    when (this) {
        is NoticeTxt.Raw -> text
        is NoticeTxt.Str -> if (args.isEmpty()) stringRes(res) else stringRes(res, *args.map { it.renderText() }.toTypedArray())
        is NoticeTxt.Plural -> pluralStringRes(res, count, *args.map { it.renderText() }.toTypedArray())
        is NoticeTxt.Sentences -> parts.map { it.renderText() }.joinToString(" ")
    }

/**
 * Title for a payment that went through but could not be recorded. Never a "failed" title:
 * over a body that says the invoice was paid, it invites paying a second time.
 */
private val PAID_BUT_NOT_RECORDED: StringResource = Res.string.payment_paid_but_not_recorded

/**
 * [failedTitle], unless the melt did pay the invoice — then [PAID_BUT_NOT_RECORDED] — or may
 * still pay it, which a "failed" title would invite paying again as well.
 */
private fun CashuMeltNotice.failureTitle(failedTitle: StringResource): StringResource =
    when (this) {
        is CashuMeltNotice.PaidUnrecorded -> PAID_BUT_NOT_RECORDED
        is CashuMeltNotice.Unconfirmed -> Res.string.payment_not_confirmed
        else -> failedTitle
    }

/** An amount of sats. A plural, so the noun agrees with its number in every language. */
private fun sats(amount: Long): NoticeTxt = amount.txt(Res.plurals.cashu_sats)

private fun Long.txt(plural: PluralStringResource): NoticeTxt = NoticeTxt.Plural(plural, coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), listOf(raw(toString())))

private fun returnedSats(amount: Long): NoticeTxt? = amount.takeIf { it > 0L }?.txt(Res.plurals.cashu_sats_returned)

private fun lostSats(amount: Long): NoticeTxt? = amount.takeIf { it > 0L }?.txt(Res.plurals.cashu_sats_lost)

private fun recoverFromSeedHint(amount: Long): NoticeTxt? = amount.takeIf { it > 0L }?.let { str(Res.string.cashu_recover_from_seed_hint, sats(it)) }

/**
 * A melt that did not go through, or did and could not be recorded. Only [CashuMeltNotice.PaidUnrecorded]
 * took sats out of the wallet; every other case says so and what came back.
 */
fun CashuMeltNotice.txt(): NoticeTxt =
    NoticeTxt.Sentences(
        listOfNotNull(
            when (this) {
                is CashuMeltNotice.CannotFund -> {
                    val held = heldSats
                    if (held == null) {
                        str(Res.string.cashu_melt_cannot_fund)
                    } else {
                        str(Res.string.cashu_melt_insufficient, sats(held), sats(neededSats))
                    }
                }

                is CashuMeltNotice.NoQuote -> {
                    str(Res.string.cashu_melt_no_quote, raw(detail))
                }

                is CashuMeltNotice.WrongQuote -> {
                    str(Res.string.cashu_melt_wrong_quote, sats(quotedSats), sats(invoiceSats))
                }

                is CashuMeltNotice.FeeTooHigh -> {
                    str(Res.string.cashu_melt_fee_too_high, sats(feeSats), sats(invoiceSats), sats(maxFeeSats))
                }

                is CashuMeltNotice.Refused -> {
                    str(Res.string.cashu_melt_refused, raw(detail))
                }

                is CashuMeltNotice.Refunded -> {
                    str(Res.string.cashu_melt_refused, raw(detail))
                }

                is CashuMeltNotice.Aborted -> {
                    str(Res.string.cashu_melt_aborted)
                }

                is CashuMeltNotice.PaidUnrecorded -> {
                    str(Res.string.cashu_melt_paid_unrecorded, sats(paidSats))
                }

                is CashuMeltNotice.Unconfirmed -> {
                    str(Res.string.cashu_melt_unconfirmed, raw(detail))
                }

                is CashuMeltNotice.Failed -> {
                    str(Res.string.zap_cashu_melt_failed, raw(detail))
                }
            },
            when (this) {
                is CashuMeltNotice.Refunded -> returnedSats(returnedSats)
                is CashuMeltNotice.Aborted -> returnedSats(returnedSats)
                else -> null
            },
            when (this) {
                is CashuMeltNotice.Aborted -> recoverFromSeedHint(recoverableFromSeedSats)
                is CashuMeltNotice.PaidUnrecorded -> recoverFromSeedHint(recoverableFromSeedSats)
                is CashuMeltNotice.Unconfirmed -> recoverFromSeedHint(unrecordedSats)
                else -> null
            },
        ),
    )

/** The same message for a screen that shows it under a title of its own. */
suspend fun CashuMeltNotice.loadText(): String = txt().loadText()

/** Why a payer of the payment order did not pay. */
fun PayerFailure.txt(): NoticeTxt =
    when (this) {
        is PayerFailure.Nwc -> failure.txt()
        is PayerFailure.ClinkDebit -> detail?.let { raw(it) } ?: str(Res.string.clink_debit_no_response)
        is PayerFailure.CashuMelt -> notice.txt()
        is PayerFailure.Nutzap -> notice.text().message
        is PayerFailure.Unexpected -> raw(detail)
    }

/** [txt], in words. */
suspend fun PayerFailure.loadText(): String = txt().loadText()

/** A nutzap the mint paid for but Nostr never carried, or carried without the wallet recording it. */
private fun NutzapNotice.SendAborted.txt(): NoticeTxt =
    NoticeTxt.Sentences(
        listOfNotNull(
            if (sent) str(Res.string.nutzap_sent_unrecorded, sats(amountSats)) else str(Res.string.nutzap_not_sent_denied),
            returnedSats(returnedSats),
            lostSats(unrecoverableSats),
            recoverFromSeedHint(recoverableFromSeedSats),
        ),
    )

/** Resolves notices for headless code that hands plain text to its callers. */
object ResUserNoticeResolver : UserNoticeResolver {
    override suspend fun resolve(notice: UserNotice): ResolvedNotice {
        val text = notice.text()
        return ResolvedNotice(loadStringRes(text.title), text.message.loadText())
    }
}

/** Shows a [UserNotice] the way the toast dialogs show any other message. */
@Composable
fun NoticeDialog(
    notice: UserNotice,
    severity: ToastSeverity = ToastSeverity.WARNING,
    onDismiss: () -> Unit,
) {
    val text = remember(notice) { notice.text() }
    val moreInfo = remember(text) { text.cause?.let { "\n" + it.stackTraceToString() } }
    InformationDialog(
        title = stringRes(text.title),
        textContent = text.message.renderText(),
        moreInfo = moreInfo,
        severity = severity,
        onDismiss = onDismiss,
    )
}
