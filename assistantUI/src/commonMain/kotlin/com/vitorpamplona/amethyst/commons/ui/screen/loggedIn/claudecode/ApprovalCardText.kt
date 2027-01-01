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
package com.vitorpamplona.amethyst.commons.ui.screen.loggedIn.claudecode

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import com.vitorpamplona.amethyst.commons.claudecode.ApprovalCard
import com.vitorpamplona.amethyst.commons.claudecode.CardCountKey
import com.vitorpamplona.amethyst.commons.claudecode.CardKey
import com.vitorpamplona.amethyst.commons.claudecode.CardText
import com.vitorpamplona.amethyst.commons.claudecode.cardTidy
import com.vitorpamplona.amethyst.commons.claudecode.tidied
import com.vitorpamplona.amethyst.commons.model.Note
import com.vitorpamplona.amethyst.commons.model.User
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNote
import com.vitorpamplona.amethyst.commons.relayClient.event.observeNoteLocally
import com.vitorpamplona.amethyst.commons.relayClient.user.observeUserName
import com.vitorpamplona.amethyst.commons.resources.Res
import com.vitorpamplona.amethyst.commons.resources.assistant_card_a_community_not_in
import com.vitorpamplona.amethyst.commons.resources.assistant_card_a_concord_channel
import com.vitorpamplona.amethyst.commons.resources.assistant_card_a_cordn_group
import com.vitorpamplona.amethyst.commons.resources.assistant_card_a_file
import com.vitorpamplona.amethyst.commons.resources.assistant_card_a_live_chat
import com.vitorpamplona.amethyst.commons.resources.assistant_card_a_marmot_group
import com.vitorpamplona.amethyst.commons.resources.assistant_card_a_message
import com.vitorpamplona.amethyst.commons.resources.assistant_card_a_note
import com.vitorpamplona.amethyst.commons.resources.assistant_card_add_people
import com.vitorpamplona.amethyst.commons.resources.assistant_card_after
import com.vitorpamplona.amethyst.commons.resources.assistant_card_amount_unknown
import com.vitorpamplona.amethyst.commons.resources.assistant_card_an_unclear_time
import com.vitorpamplona.amethyst.commons.resources.assistant_card_any_amount
import com.vitorpamplona.amethyst.commons.resources.assistant_card_audience_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_audience_public
import com.vitorpamplona.amethyst.commons.resources.assistant_card_badge_accept
import com.vitorpamplona.amethyst.commons.resources.assistant_card_badge_remove
import com.vitorpamplona.amethyst.commons.resources.assistant_card_before
import com.vitorpamplona.amethyst.commons.resources.assistant_card_blossom_delete
import com.vitorpamplona.amethyst.commons.resources.assistant_card_blossom_mirror
import com.vitorpamplona.amethyst.commons.resources.assistant_card_blossom_request
import com.vitorpamplona.amethyst.commons.resources.assistant_card_blossom_request_signed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_bookmark_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_bookmark_public
import com.vitorpamplona.amethyst.commons.resources.assistant_card_calendar_create
import com.vitorpamplona.amethyst.commons.resources.assistant_card_calendar_ends
import com.vitorpamplona.amethyst.commons.resources.assistant_card_calendar_location
import com.vitorpamplona.amethyst.commons.resources.assistant_card_cancel_scheduled
import com.vitorpamplona.amethyst.commons.resources.assistant_card_cancel_scheduled_quoted
import com.vitorpamplona.amethyst.commons.resources.assistant_card_caption
import com.vitorpamplona.amethyst.commons.resources.assistant_card_cashu_pay
import com.vitorpamplona.amethyst.commons.resources.assistant_card_cashu_pay_at
import com.vitorpamplona.amethyst.commons.resources.assistant_card_cashu_receive_lightning
import com.vitorpamplona.amethyst.commons.resources.assistant_card_cashu_redeem_token
import com.vitorpamplona.amethyst.commons.resources.assistant_card_catch_up
import com.vitorpamplona.amethyst.commons.resources.assistant_card_clear_status
import com.vitorpamplona.amethyst.commons.resources.assistant_card_closes_in_hours
import com.vitorpamplona.amethyst.commons.resources.assistant_card_coding_session_agent
import com.vitorpamplona.amethyst.commons.resources.assistant_card_coding_session_brief
import com.vitorpamplona.amethyst.commons.resources.assistant_card_coding_session_push
import com.vitorpamplona.amethyst.commons.resources.assistant_card_coding_session_start
import com.vitorpamplona.amethyst.commons.resources.assistant_card_coding_session_unknown_repo
import com.vitorpamplona.amethyst.commons.resources.assistant_card_comment
import com.vitorpamplona.amethyst.commons.resources.assistant_card_comment_on
import com.vitorpamplona.amethyst.commons.resources.assistant_card_cover_image
import com.vitorpamplona.amethyst.commons.resources.assistant_card_decrypt_text
import com.vitorpamplona.amethyst.commons.resources.assistant_card_delete_draft
import com.vitorpamplona.amethyst.commons.resources.assistant_card_delete_draft_quoted
import com.vitorpamplona.amethyst.commons.resources.assistant_card_delete_note
import com.vitorpamplona.amethyst.commons.resources.assistant_card_device_clear_data
import com.vitorpamplona.amethyst.commons.resources.assistant_card_device_install
import com.vitorpamplona.amethyst.commons.resources.assistant_card_device_run_app
import com.vitorpamplona.amethyst.commons.resources.assistant_card_device_run_app_variant
import com.vitorpamplona.amethyst.commons.resources.assistant_card_device_stop
import com.vitorpamplona.amethyst.commons.resources.assistant_card_dm_with_subject
import com.vitorpamplona.amethyst.commons.resources.assistant_card_edit_note
import com.vitorpamplona.amethyst.commons.resources.assistant_card_edit_note_quoted
import com.vitorpamplona.amethyst.commons.resources.assistant_card_effort_deep
import com.vitorpamplona.amethyst.commons.resources.assistant_card_effort_standard
import com.vitorpamplona.amethyst.commons.resources.assistant_card_emoji_pack_add
import com.vitorpamplona.amethyst.commons.resources.assistant_card_emoji_pack_remove
import com.vitorpamplona.amethyst.commons.resources.assistant_card_encrypt_text
import com.vitorpamplona.amethyst.commons.resources.assistant_card_event_content
import com.vitorpamplona.amethyst.commons.resources.assistant_card_event_publish
import com.vitorpamplona.amethyst.commons.resources.assistant_card_event_replaces
import com.vitorpamplona.amethyst.commons.resources.assistant_card_event_send_signed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_event_sign_only
import com.vitorpamplona.amethyst.commons.resources.assistant_card_event_tags
import com.vitorpamplona.amethyst.commons.resources.assistant_card_expires_after_hours
import com.vitorpamplona.amethyst.commons.resources.assistant_card_feed_hashtag
import com.vitorpamplona.amethyst.commons.resources.assistant_card_feed_place
import com.vitorpamplona.amethyst.commons.resources.assistant_card_feed_relay
import com.vitorpamplona.amethyst.commons.resources.assistant_card_follow
import com.vitorpamplona.amethyst.commons.resources.assistant_card_follow_feed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_follow_pack
import com.vitorpamplona.amethyst.commons.resources.assistant_card_follow_pack_all
import com.vitorpamplona.amethyst.commons.resources.assistant_card_group_thread
import com.vitorpamplona.amethyst.commons.resources.assistant_card_highlight
import com.vitorpamplona.amethyst.commons.resources.assistant_card_invite
import com.vitorpamplona.amethyst.commons.resources.assistant_card_invite_concord
import com.vitorpamplona.amethyst.commons.resources.assistant_card_invite_cordn
import com.vitorpamplona.amethyst.commons.resources.assistant_card_invite_nowhere
import com.vitorpamplona.amethyst.commons.resources.assistant_card_invite_people
import com.vitorpamplona.amethyst.commons.resources.assistant_card_invite_relay_group
import com.vitorpamplona.amethyst.commons.resources.assistant_card_join
import com.vitorpamplona.amethyst.commons.resources.assistant_card_join_concord
import com.vitorpamplona.amethyst.commons.resources.assistant_card_join_cordn
import com.vitorpamplona.amethyst.commons.resources.assistant_card_join_geohash
import com.vitorpamplona.amethyst.commons.resources.assistant_card_join_invitation
import com.vitorpamplona.amethyst.commons.resources.assistant_card_join_link
import com.vitorpamplona.amethyst.commons.resources.assistant_card_join_marmot
import com.vitorpamplona.amethyst.commons.resources.assistant_card_join_nowhere
import com.vitorpamplona.amethyst.commons.resources.assistant_card_leave
import com.vitorpamplona.amethyst.commons.resources.assistant_card_leave_concord
import com.vitorpamplona.amethyst.commons.resources.assistant_card_list_add_pack
import com.vitorpamplona.amethyst.commons.resources.assistant_card_list_add_pack_private_refused
import com.vitorpamplona.amethyst.commons.resources.assistant_card_list_add_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_list_add_public
import com.vitorpamplona.amethyst.commons.resources.assistant_card_list_drafts
import com.vitorpamplona.amethyst.commons.resources.assistant_card_list_remove
import com.vitorpamplona.amethyst.commons.resources.assistant_card_make_invoice
import com.vitorpamplona.amethyst.commons.resources.assistant_card_make_invoice_for
import com.vitorpamplona.amethyst.commons.resources.assistant_card_marked_sensitive
import com.vitorpamplona.amethyst.commons.resources.assistant_card_marked_sensitive_because
import com.vitorpamplona.amethyst.commons.resources.assistant_card_media_default_server
import com.vitorpamplona.amethyst.commons.resources.assistant_card_media_servers_change
import com.vitorpamplona.amethyst.commons.resources.assistant_card_members_add
import com.vitorpamplona.amethyst.commons.resources.assistant_card_members_concord_invite
import com.vitorpamplona.amethyst.commons.resources.assistant_card_members_concord_kick
import com.vitorpamplona.amethyst.commons.resources.assistant_card_members_dm_add
import com.vitorpamplona.amethyst.commons.resources.assistant_card_members_dm_remove
import com.vitorpamplona.amethyst.commons.resources.assistant_card_members_nowhere
import com.vitorpamplona.amethyst.commons.resources.assistant_card_members_remove
import com.vitorpamplona.amethyst.commons.resources.assistant_card_merge_by
import com.vitorpamplona.amethyst.commons.resources.assistant_card_merge_changes_requested
import com.vitorpamplona.amethyst.commons.resources.assistant_card_merge_checks
import com.vitorpamplona.amethyst.commons.resources.assistant_card_merge_into
import com.vitorpamplona.amethyst.commons.resources.assistant_card_merge_method
import com.vitorpamplona.amethyst.commons.resources.assistant_card_merge_not_pushed_to
import com.vitorpamplona.amethyst.commons.resources.assistant_card_merge_resolves
import com.vitorpamplona.amethyst.commons.resources.assistant_card_merge_signed_as
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_may_not_arrive
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_read
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_read_any
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_read_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_read_recent
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_read_recent_with
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_search
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_search_with
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_send
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_send_nowhere
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_send_reply
import com.vitorpamplona.amethyst.commons.resources.assistant_card_messages_until
import com.vitorpamplona.amethyst.commons.resources.assistant_card_mute
import com.vitorpamplona.amethyst.commons.resources.assistant_card_mute_thread
import com.vitorpamplona.amethyst.commons.resources.assistant_card_mute_word
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nests_server
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nests_servers_change
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nip29_closed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nip29_open
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nip29_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nip29_public
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nobody_no_members
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nobody_no_valid_members
import com.vitorpamplona.amethyst.commons.resources.assistant_card_none
import com.vitorpamplona.amethyst.commons.resources.assistant_card_note_by
import com.vitorpamplona.amethyst.commons.resources.assistant_card_note_id
import com.vitorpamplona.amethyst.commons.resources.assistant_card_note_quoted
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nothing_given
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nutzap
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nutzap_for
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nutzap_from_mint
import com.vitorpamplona.amethyst.commons.resources.assistant_card_nutzap_is_public
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_at_device_time
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_cancel
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_estimate
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_goes_public
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_last_cost
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_model_deep
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_picked_model
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_print
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_publish
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_publish_turns_on
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_saved_in_schedule
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_schedule_change
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_schedule_off_at
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_schedule_on_at
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_schedule_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_set_effort
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_set_model
import com.vitorpamplona.amethyst.commons.resources.assistant_card_observer_today_exists
import com.vitorpamplona.amethyst.commons.resources.assistant_card_pay_invoice
import com.vitorpamplona.amethyst.commons.resources.assistant_card_pin
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_anonymous
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_article
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_picture
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_poll
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_poll_multiple
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_publicly
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_quoting
import com.vitorpamplona.amethyst.commons.resources.assistant_card_post_zap_poll
import com.vitorpamplona.amethyst.commons.resources.assistant_card_private_list
import com.vitorpamplona.amethyst.commons.resources.assistant_card_private_lists
import com.vitorpamplona.amethyst.commons.resources.assistant_card_private_mentions
import com.vitorpamplona.amethyst.commons.resources.assistant_card_private_nothing
import com.vitorpamplona.amethyst.commons.resources.assistant_card_private_zaps_received
import com.vitorpamplona.amethyst.commons.resources.assistant_card_private_zaps_sent
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_change
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_about
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_banner
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_change
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_display_name
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_lud16
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_name
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_nip05
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_picture
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_remove
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_set
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_field_website
import com.vitorpamplona.amethyst.commons.resources.assistant_card_profile_no_change
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_concord
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_cordn
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_ephemeral
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_geohash
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_live
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_marmot
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_nip04_dm
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_nip17_dm
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_nip28
import com.vitorpamplona.amethyst.commons.resources.assistant_card_protocol_nip29
import com.vitorpamplona.amethyst.commons.resources.assistant_card_public_chat_id
import com.vitorpamplona.amethyst.commons.resources.assistant_card_publish_open_pr
import com.vitorpamplona.amethyst.commons.resources.assistant_card_publish_request_pr
import com.vitorpamplona.amethyst.commons.resources.assistant_card_quote_publicly
import com.vitorpamplona.amethyst.commons.resources.assistant_card_quoted
import com.vitorpamplona.amethyst.commons.resources.assistant_card_react_default
import com.vitorpamplona.amethyst.commons.resources.assistant_card_react_with
import com.vitorpamplona.amethyst.commons.resources.assistant_card_reason
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_add
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_auth
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_blocked
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_broadcast
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_dm
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_inbox
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_indexer
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_kept_here
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_key_package
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_local
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_outbox
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_proxy
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_relay_feeds
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_search
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_list_trusted
import com.vitorpamplona.amethyst.commons.resources.assistant_card_relay_remove
import com.vitorpamplona.amethyst.commons.resources.assistant_card_reply_publicly
import com.vitorpamplona.amethyst.commons.resources.assistant_card_report_note
import com.vitorpamplona.amethyst.commons.resources.assistant_card_report_person
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_announce
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_announce_change
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_approve
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_change_base
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_ci_cancel
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_ci_rerun
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_ci_rerun_failed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_ci_start
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_close
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_comment
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_create_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_create_public
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_delete_branch
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_details
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_fork
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_release
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_release_draft
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_release_prerelease
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_request_changes
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_resolve
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_review_comment
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_signed_as
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_state
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_sync
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_tag
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repository_unmerged
import com.vitorpamplona.amethyst.commons.resources.assistant_card_repost
import com.vitorpamplona.amethyst.commons.resources.assistant_card_room_on_relay
import com.vitorpamplona.amethyst.commons.resources.assistant_card_rsvp_accepted
import com.vitorpamplona.amethyst.commons.resources.assistant_card_rsvp_declined
import com.vitorpamplona.amethyst.commons.resources.assistant_card_rsvp_tentative
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sats
import com.vitorpamplona.amethyst.commons.resources.assistant_card_save_draft
import com.vitorpamplona.amethyst.commons.resources.assistant_card_schedule_post
import com.vitorpamplona.amethyst.commons.resources.assistant_card_screen_screenshot
import com.vitorpamplona.amethyst.commons.resources.assistant_card_send_private_to_ai
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_add_to_lists
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_alert_cpu
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_alert_crashed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_alert_disk
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_alert_memory
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_alert_transfer
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_alert_unreachable
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_alert_update_failed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_delete_snapshot
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_delete_strangers
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_dismiss_alert
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_domain_remove
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_domain_set
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_domain_use
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_grow_storage
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_grow_storage_price
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_list_blossom
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_list_dm
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_list_home
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_list_inbox
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_list_private
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_resize
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_resize_price
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_restart
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_snapshot
import com.vitorpamplona.amethyst.commons.resources.assistant_card_server_update
import com.vitorpamplona.amethyst.commons.resources.assistant_card_set_status
import com.vitorpamplona.amethyst.commons.resources.assistant_card_setting_change
import com.vitorpamplona.amethyst.commons.resources.assistant_card_setting_choice
import com.vitorpamplona.amethyst.commons.resources.assistant_card_setting_empty
import com.vitorpamplona.amethyst.commons.resources.assistant_card_setting_off
import com.vitorpamplona.amethyst.commons.resources.assistant_card_setting_on
import com.vitorpamplona.amethyst.commons.resources.assistant_card_someone
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_chat
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_concord
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_concord_channel
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_concord_invite
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_concord_private_channel
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_cordn
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_cordn_coordinator_learns
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_dm
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_ephemeral
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_geohash
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_marmot
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_marmot_invite
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_marmot_relays
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_nip29
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_no_protocol
import com.vitorpamplona.amethyst.commons.resources.assistant_card_start_one_relay_only
import com.vitorpamplona.amethyst.commons.resources.assistant_card_summary
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sync_between
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sync_events
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sync_last_days
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sync_replaces
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sync_resume
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sync_since
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sync_stop
import com.vitorpamplona.amethyst.commons.resources.assistant_card_sync_until
import com.vitorpamplona.amethyst.commons.resources.assistant_card_tagged_place
import com.vitorpamplona.amethyst.commons.resources.assistant_card_test_write
import com.vitorpamplona.amethyst.commons.resources.assistant_card_test_write_ephemeral
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_app
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_apps_pick
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_best_coordinator
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_coordinator
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_device
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_hashtag
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_notes_author
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_place
import com.vitorpamplona.amethyst.commons.resources.assistant_card_the_web_page
import com.vitorpamplona.amethyst.commons.resources.assistant_card_title
import com.vitorpamplona.amethyst.commons.resources.assistant_card_topics
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_added
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_changed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_native
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_native_unknown
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_not_native
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_picture
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_pictures
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_propose
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_removed_regional
import com.vitorpamplona.amethyst.commons.resources.assistant_card_translation_unsure
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unbookmark
import com.vitorpamplona.amethyst.commons.resources.assistant_card_under_a_cent
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unfollow
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unfollow_feed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unmute
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unmute_thread
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unmute_word
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unnamed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unpin
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unreact
import com.vitorpamplona.amethyst.commons.resources.assistant_card_unreact_with
import com.vitorpamplona.amethyst.commons.resources.assistant_card_upload
import com.vitorpamplona.amethyst.commons.resources.assistant_card_upload_sized
import com.vitorpamplona.amethyst.commons.resources.assistant_card_vote_poll
import com.vitorpamplona.amethyst.commons.resources.assistant_card_vote_poll_room
import com.vitorpamplona.amethyst.commons.resources.assistant_card_vote_unknown_poll
import com.vitorpamplona.amethyst.commons.resources.assistant_card_vote_zap_poll
import com.vitorpamplona.amethyst.commons.resources.assistant_card_what_changed
import com.vitorpamplona.amethyst.commons.resources.assistant_card_workstream_add_repository
import com.vitorpamplona.amethyst.commons.resources.assistant_card_your_ai_key
import com.vitorpamplona.amethyst.commons.resources.assistant_card_your_cashu_mint
import com.vitorpamplona.amethyst.commons.resources.assistant_card_your_comment
import com.vitorpamplona.amethyst.commons.resources.assistant_card_your_lightning_wallet
import com.vitorpamplona.amethyst.commons.resources.assistant_card_your_outbox_relays
import com.vitorpamplona.amethyst.commons.resources.assistant_card_your_server
import com.vitorpamplona.amethyst.commons.resources.assistant_card_yourself
import com.vitorpamplona.amethyst.commons.resources.assistant_card_zap_note
import com.vitorpamplona.amethyst.commons.resources.assistant_card_zap_person
import com.vitorpamplona.amethyst.commons.resources.assistant_card_zap_person_at
import com.vitorpamplona.amethyst.commons.resources.assistant_card_zap_poll_consensus
import com.vitorpamplona.amethyst.commons.resources.assistant_card_zap_poll_range
import com.vitorpamplona.amethyst.commons.ui.pluralStringRes
import com.vitorpamplona.amethyst.commons.ui.stringRes
import com.vitorpamplona.amethyst.commons.util.formatGrouped
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource

/*
 * The approval cards' words: each [CardKey] and [CardCountKey] the tool servers in commons name,
 * mapped to its string resource, and a card put together from them in the user's language.
 */

/** [card] in words, one line per [ApprovalCard.lines] entry. */
@Composable
fun approvalCardText(card: ApprovalCard): String = card.lines.map { cardText(it, null) }.joinToString("\n")

/** A name or a note a card shows, and what it stands for, to link it. */
private class CardMark(
    val text: String,
    val target: Any,
)

/**
 * [card] in words, as [approvalCardText], with each person's name a link to their profile
 * ([onPerson]) and each note a link to it ([onNote]).
 */
@Composable
fun approvalCardAnnotated(
    card: ApprovalCard,
    onPerson: (User) -> Unit,
    onNote: (Note) -> Unit,
): AnnotatedString {
    val marks = ArrayList<CardMark>()
    val raw = card.lines.map { cardText(it, marks) }.joinToString("\n")
    val linkStyle = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))
    return buildAnnotatedString {
        var at = 0
        MARK.findAll(raw).forEach { found ->
            append(raw.substring(at, found.range.first))
            val mark = marks.getOrNull(found.groupValues[1].toInt())
            if (mark != null) {
                val onClick: () -> Unit =
                    when (val target = mark.target) {
                        is User -> {
                            { onPerson(target) }
                        }

                        is Note -> {
                            { onNote(target) }
                        }

                        else -> {
                            {}
                        }
                    }
                withLink(LinkAnnotation.Clickable("card-mark-${found.groupValues[1]}", linkStyle) { onClick() }) { append(mark.text) }
            }
            at = found.range.last + 1
        }
        append(raw.substring(at))
    }
}

/** Where a mark stands in the card's words while they are put together: its index between two private-use characters. */
private const val MARK_OPEN = '\uE000'
private const val MARK_CLOSE = '\uE001'
private val MARK = Regex("$MARK_OPEN(\\d+)$MARK_CLOSE")

/** Data can't pass for a mark. */
private fun unmarked(text: String) = text.filter { it != MARK_OPEN && it != MARK_CLOSE }

/** [text] in words. With [marks], a name or a note is left as a mark and its words go there, to link. */
@Composable
private fun cardText(
    text: CardText,
    marks: MutableList<CardMark>?,
): String =
    when (text) {
        is CardText.Verbatim -> {
            unmarked(text.text)
        }

        is CardText.Text -> {
            val args = text.args.map { cardText(it, marks) }
            stringRes(text.key.resource(), *args.toTypedArray())
        }

        is CardText.Count -> {
            val args = text.args.map { cardText(it, marks) }
            // The plural form follows the count; a count past Int's range takes the form of the largest.
            pluralStringRes(text.key.resource(), text.count.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), formatGrouped(text.count), *args.toTypedArray())
        }

        is CardText.Person -> {
            // Watched and asked of the relays, so the name replaces the npub once it is known.
            // A profile's name is its owner's to write: one line, nothing invisible (cardTidy).
            val name = unmarked(cardTidy(observeUserName(text.user).value, keepLines = false))
            val shown = if (text.withNpub) "$name (${text.user.pubkeyNpub()})" else name
            marked(shown, text.user, marks)
        }

        is CardText.Post -> {
            // Read, so it words the note again once it lands; a private message is never asked of a
            // relay by id (observeNoteLocally).
            if (text.note.isPrivateRumor()) observeNoteLocally(text.note).value else observeNote(text.note).value
            // The note links as a whole, its author's name in it too.
            marked(cardText(text.resolved().tidied(), null), text.note, marks)
        }

        is CardText.Items -> {
            if (text.items.isEmpty()) {
                stringRes(CardKey.NONE.resource())
            } else {
                text.items.map { cardText(it, marks) }.joinToString(", ")
            }
        }
    }

private fun marked(
    shown: String,
    target: Any,
    marks: MutableList<CardMark>?,
): String {
    if (marks == null) return shown
    marks.add(CardMark(shown, target))
    return "$MARK_OPEN${marks.size - 1}$MARK_CLOSE"
}

/** The string resource of each card sentence. Exhaustive: a new [CardKey] without one doesn't build. */
fun CardKey.resource(): StringResource =
    when (this) {
        CardKey.A_COMMUNITY_NOT_IN -> Res.string.assistant_card_a_community_not_in
        CardKey.A_CONCORD_CHANNEL -> Res.string.assistant_card_a_concord_channel
        CardKey.A_CORDN_GROUP -> Res.string.assistant_card_a_cordn_group
        CardKey.A_FILE -> Res.string.assistant_card_a_file
        CardKey.A_LIVE_CHAT -> Res.string.assistant_card_a_live_chat
        CardKey.A_MARMOT_GROUP -> Res.string.assistant_card_a_marmot_group
        CardKey.A_MESSAGE -> Res.string.assistant_card_a_message
        CardKey.A_NOTE -> Res.string.assistant_card_a_note
        CardKey.ADD_PEOPLE -> Res.string.assistant_card_add_people
        CardKey.AFTER -> Res.string.assistant_card_after
        CardKey.AMOUNT_UNKNOWN -> Res.string.assistant_card_amount_unknown
        CardKey.AN_UNCLEAR_TIME -> Res.string.assistant_card_an_unclear_time
        CardKey.ANY_AMOUNT -> Res.string.assistant_card_any_amount
        CardKey.AUDIENCE_PRIVATE -> Res.string.assistant_card_audience_private
        CardKey.AUDIENCE_PUBLIC -> Res.string.assistant_card_audience_public
        CardKey.BEFORE -> Res.string.assistant_card_before
        CardKey.BLOSSOM_DELETE -> Res.string.assistant_card_blossom_delete
        CardKey.SERVER_ADD_TO_LISTS -> Res.string.assistant_card_server_add_to_lists
        CardKey.SERVER_DELETE_SNAPSHOT -> Res.string.assistant_card_server_delete_snapshot
        CardKey.SERVER_LIST_BLOSSOM -> Res.string.assistant_card_server_list_blossom
        CardKey.SERVER_LIST_DM -> Res.string.assistant_card_server_list_dm
        CardKey.SERVER_LIST_HOME -> Res.string.assistant_card_server_list_home
        CardKey.SERVER_LIST_INBOX -> Res.string.assistant_card_server_list_inbox
        CardKey.SERVER_LIST_PRIVATE -> Res.string.assistant_card_server_list_private
        CardKey.SERVER_RESIZE -> Res.string.assistant_card_server_resize
        CardKey.SERVER_RESIZE_PRICE -> Res.string.assistant_card_server_resize_price
        CardKey.SERVER_RESTART -> Res.string.assistant_card_server_restart
        CardKey.SERVER_SNAPSHOT -> Res.string.assistant_card_server_snapshot
        CardKey.SERVER_UPDATE -> Res.string.assistant_card_server_update
        CardKey.SERVER_GROW_STORAGE -> Res.string.assistant_card_server_grow_storage
        CardKey.SERVER_GROW_STORAGE_PRICE -> Res.string.assistant_card_server_grow_storage_price
        CardKey.SERVER_DOMAIN_SET -> Res.string.assistant_card_server_domain_set
        CardKey.SERVER_DOMAIN_USE -> Res.string.assistant_card_server_domain_use
        CardKey.SERVER_DOMAIN_REMOVE -> Res.string.assistant_card_server_domain_remove
        CardKey.SERVER_DISMISS_ALERT -> Res.string.assistant_card_server_dismiss_alert
        CardKey.SERVER_ALERT_MEMORY -> Res.string.assistant_card_server_alert_memory
        CardKey.SERVER_ALERT_CPU -> Res.string.assistant_card_server_alert_cpu
        CardKey.SERVER_ALERT_CRASHED -> Res.string.assistant_card_server_alert_crashed
        CardKey.SERVER_ALERT_DISK -> Res.string.assistant_card_server_alert_disk
        CardKey.SERVER_ALERT_UNREACHABLE -> Res.string.assistant_card_server_alert_unreachable
        CardKey.SERVER_ALERT_UPDATE_FAILED -> Res.string.assistant_card_server_alert_update_failed
        CardKey.SERVER_ALERT_TRANSFER -> Res.string.assistant_card_server_alert_transfer
        CardKey.YOUR_SERVER -> Res.string.assistant_card_your_server
        CardKey.BLOSSOM_MIRROR -> Res.string.assistant_card_blossom_mirror
        CardKey.BLOSSOM_REQUEST -> Res.string.assistant_card_blossom_request
        CardKey.BLOSSOM_REQUEST_SIGNED -> Res.string.assistant_card_blossom_request_signed
        CardKey.BOOKMARK_PRIVATE -> Res.string.assistant_card_bookmark_private
        CardKey.BOOKMARK_PUBLIC -> Res.string.assistant_card_bookmark_public
        CardKey.CANCEL_SCHEDULED -> Res.string.assistant_card_cancel_scheduled
        CardKey.CANCEL_SCHEDULED_QUOTED -> Res.string.assistant_card_cancel_scheduled_quoted
        CardKey.CAPTION -> Res.string.assistant_card_caption
        CardKey.CASHU_PAY -> Res.string.assistant_card_cashu_pay
        CardKey.CASHU_PAY_AT -> Res.string.assistant_card_cashu_pay_at
        CardKey.CASHU_RECEIVE_LIGHTNING -> Res.string.assistant_card_cashu_receive_lightning
        CardKey.CASHU_REDEEM_TOKEN -> Res.string.assistant_card_cashu_redeem_token
        CardKey.CLEAR_STATUS -> Res.string.assistant_card_clear_status
        CardKey.CODING_SESSION_AGENT -> Res.string.assistant_card_coding_session_agent
        CardKey.CODING_SESSION_BRIEF -> Res.string.assistant_card_coding_session_brief
        CardKey.CODING_SESSION_PUSH -> Res.string.assistant_card_coding_session_push
        CardKey.CODING_SESSION_START -> Res.string.assistant_card_coding_session_start
        CardKey.CODING_SESSION_UNKNOWN_REPO -> Res.string.assistant_card_coding_session_unknown_repo
        CardKey.COMMENT -> Res.string.assistant_card_comment
        CardKey.COMMENT_ON -> Res.string.assistant_card_comment_on
        CardKey.COVER_IMAGE -> Res.string.assistant_card_cover_image
        CardKey.DECRYPT_TEXT -> Res.string.assistant_card_decrypt_text
        CardKey.BADGE_ACCEPT -> Res.string.assistant_card_badge_accept
        CardKey.BADGE_REMOVE -> Res.string.assistant_card_badge_remove
        CardKey.CALENDAR_CREATE -> Res.string.assistant_card_calendar_create
        CardKey.CALENDAR_ENDS -> Res.string.assistant_card_calendar_ends
        CardKey.CALENDAR_LOCATION -> Res.string.assistant_card_calendar_location
        CardKey.EMOJI_PACK_ADD -> Res.string.assistant_card_emoji_pack_add
        CardKey.EMOJI_PACK_REMOVE -> Res.string.assistant_card_emoji_pack_remove
        CardKey.FOLLOW_PACK_ALL -> Res.string.assistant_card_follow_pack_all
        CardKey.RSVP_ACCEPTED -> Res.string.assistant_card_rsvp_accepted
        CardKey.RSVP_DECLINED -> Res.string.assistant_card_rsvp_declined
        CardKey.RSVP_TENTATIVE -> Res.string.assistant_card_rsvp_tentative
        CardKey.DELETE_DRAFT -> Res.string.assistant_card_delete_draft
        CardKey.DELETE_DRAFT_QUOTED -> Res.string.assistant_card_delete_draft_quoted
        CardKey.DELETE_NOTE -> Res.string.assistant_card_delete_note
        CardKey.DEVICE_CLEAR_DATA -> Res.string.assistant_card_device_clear_data
        CardKey.DEVICE_INSTALL -> Res.string.assistant_card_device_install
        CardKey.DEVICE_RUN_APP -> Res.string.assistant_card_device_run_app
        CardKey.DEVICE_RUN_APP_VARIANT -> Res.string.assistant_card_device_run_app_variant
        CardKey.DEVICE_STOP -> Res.string.assistant_card_device_stop
        CardKey.DM_WITH_SUBJECT -> Res.string.assistant_card_dm_with_subject
        CardKey.EDIT_NOTE -> Res.string.assistant_card_edit_note
        CardKey.EDIT_NOTE_QUOTED -> Res.string.assistant_card_edit_note_quoted
        CardKey.EFFORT_DEEP -> Res.string.assistant_card_effort_deep
        CardKey.EFFORT_STANDARD -> Res.string.assistant_card_effort_standard
        CardKey.ENCRYPT_TEXT -> Res.string.assistant_card_encrypt_text
        CardKey.EVENT_CONTENT -> Res.string.assistant_card_event_content
        CardKey.EVENT_PUBLISH -> Res.string.assistant_card_event_publish
        CardKey.EVENT_REPLACES -> Res.string.assistant_card_event_replaces
        CardKey.EVENT_SEND_SIGNED -> Res.string.assistant_card_event_send_signed
        CardKey.EVENT_SIGN_ONLY -> Res.string.assistant_card_event_sign_only
        CardKey.EVENT_TAGS -> Res.string.assistant_card_event_tags
        CardKey.FEED_HASHTAG -> Res.string.assistant_card_feed_hashtag
        CardKey.FEED_PLACE -> Res.string.assistant_card_feed_place
        CardKey.FEED_RELAY -> Res.string.assistant_card_feed_relay
        CardKey.FOLLOW -> Res.string.assistant_card_follow
        CardKey.FOLLOW_FEED -> Res.string.assistant_card_follow_feed
        CardKey.GROUP_THREAD -> Res.string.assistant_card_group_thread
        CardKey.HIGHLIGHT -> Res.string.assistant_card_highlight
        CardKey.INVITE -> Res.string.assistant_card_invite
        CardKey.INVITE_CONCORD -> Res.string.assistant_card_invite_concord
        CardKey.INVITE_CORDN -> Res.string.assistant_card_invite_cordn
        CardKey.INVITE_NOWHERE -> Res.string.assistant_card_invite_nowhere
        CardKey.INVITE_PEOPLE -> Res.string.assistant_card_invite_people
        CardKey.INVITE_RELAY_GROUP -> Res.string.assistant_card_invite_relay_group
        CardKey.JOIN -> Res.string.assistant_card_join
        CardKey.JOIN_CONCORD -> Res.string.assistant_card_join_concord
        CardKey.JOIN_CORDN -> Res.string.assistant_card_join_cordn
        CardKey.JOIN_GEOHASH -> Res.string.assistant_card_join_geohash
        CardKey.JOIN_INVITATION -> Res.string.assistant_card_join_invitation
        CardKey.JOIN_LINK -> Res.string.assistant_card_join_link
        CardKey.JOIN_MARMOT -> Res.string.assistant_card_join_marmot
        CardKey.JOIN_NOWHERE -> Res.string.assistant_card_join_nowhere
        CardKey.LEAVE -> Res.string.assistant_card_leave
        CardKey.LEAVE_CONCORD -> Res.string.assistant_card_leave_concord
        CardKey.LIST_ADD_PACK -> Res.string.assistant_card_list_add_pack
        CardKey.LIST_ADD_PACK_PRIVATE_REFUSED -> Res.string.assistant_card_list_add_pack_private_refused
        CardKey.LIST_ADD_PRIVATE -> Res.string.assistant_card_list_add_private
        CardKey.LIST_ADD_PUBLIC -> Res.string.assistant_card_list_add_public
        CardKey.LIST_REMOVE -> Res.string.assistant_card_list_remove
        CardKey.MAKE_INVOICE -> Res.string.assistant_card_make_invoice
        CardKey.MAKE_INVOICE_FOR -> Res.string.assistant_card_make_invoice_for
        CardKey.MARKED_SENSITIVE -> Res.string.assistant_card_marked_sensitive
        CardKey.MARKED_SENSITIVE_BECAUSE -> Res.string.assistant_card_marked_sensitive_because
        CardKey.MEDIA_DEFAULT_SERVER -> Res.string.assistant_card_media_default_server
        CardKey.MEDIA_SERVERS_CHANGE -> Res.string.assistant_card_media_servers_change
        CardKey.MEMBERS_ADD -> Res.string.assistant_card_members_add
        CardKey.MEMBERS_CONCORD_INVITE -> Res.string.assistant_card_members_concord_invite
        CardKey.MEMBERS_CONCORD_KICK -> Res.string.assistant_card_members_concord_kick
        CardKey.MEMBERS_DM_ADD -> Res.string.assistant_card_members_dm_add
        CardKey.MEMBERS_DM_REMOVE -> Res.string.assistant_card_members_dm_remove
        CardKey.MEMBERS_NOWHERE -> Res.string.assistant_card_members_nowhere
        CardKey.MEMBERS_REMOVE -> Res.string.assistant_card_members_remove
        CardKey.MERGE_BY -> Res.string.assistant_card_merge_by
        CardKey.MERGE_CHANGES_REQUESTED -> Res.string.assistant_card_merge_changes_requested
        CardKey.MERGE_CHECKS -> Res.string.assistant_card_merge_checks
        CardKey.MERGE_INTO -> Res.string.assistant_card_merge_into
        CardKey.MERGE_METHOD -> Res.string.assistant_card_merge_method
        CardKey.MERGE_NOT_PUSHED_TO -> Res.string.assistant_card_merge_not_pushed_to
        CardKey.MERGE_RESOLVES -> Res.string.assistant_card_merge_resolves
        CardKey.MERGE_SIGNED_AS -> Res.string.assistant_card_merge_signed_as
        CardKey.REPOSITORY_ANNOUNCE -> Res.string.assistant_card_repository_announce
        CardKey.REPOSITORY_ANNOUNCE_CHANGE -> Res.string.assistant_card_repository_announce_change
        CardKey.REPOSITORY_APPROVE -> Res.string.assistant_card_repository_approve
        CardKey.REPOSITORY_CHANGE_BASE -> Res.string.assistant_card_repository_change_base
        CardKey.REPOSITORY_CI_CANCEL -> Res.string.assistant_card_repository_ci_cancel
        CardKey.REPOSITORY_CI_RERUN -> Res.string.assistant_card_repository_ci_rerun
        CardKey.REPOSITORY_CI_RERUN_FAILED -> Res.string.assistant_card_repository_ci_rerun_failed
        CardKey.REPOSITORY_CI_START -> Res.string.assistant_card_repository_ci_start
        CardKey.REPOSITORY_CLOSE -> Res.string.assistant_card_repository_close
        CardKey.REPOSITORY_COMMENT -> Res.string.assistant_card_repository_comment
        CardKey.REPOSITORY_CREATE_PRIVATE -> Res.string.assistant_card_repository_create_private
        CardKey.REPOSITORY_CREATE_PUBLIC -> Res.string.assistant_card_repository_create_public
        CardKey.REPOSITORY_DELETE_BRANCH -> Res.string.assistant_card_repository_delete_branch
        CardKey.REPOSITORY_DETAILS -> Res.string.assistant_card_repository_details
        CardKey.REPOSITORY_FORK -> Res.string.assistant_card_repository_fork
        CardKey.REPOSITORY_RELEASE -> Res.string.assistant_card_repository_release
        CardKey.REPOSITORY_RELEASE_DRAFT -> Res.string.assistant_card_repository_release_draft
        CardKey.REPOSITORY_RELEASE_PRERELEASE -> Res.string.assistant_card_repository_release_prerelease
        CardKey.REPOSITORY_REQUEST_CHANGES -> Res.string.assistant_card_repository_request_changes
        CardKey.REPOSITORY_RESOLVE -> Res.string.assistant_card_repository_resolve
        CardKey.REPOSITORY_REVIEW_COMMENT -> Res.string.assistant_card_repository_review_comment
        CardKey.REPOSITORY_SIGNED_AS -> Res.string.assistant_card_repository_signed_as
        CardKey.REPOSITORY_STATE -> Res.string.assistant_card_repository_state
        CardKey.REPOSITORY_SYNC -> Res.string.assistant_card_repository_sync
        CardKey.REPOSITORY_TAG -> Res.string.assistant_card_repository_tag
        CardKey.REPOSITORY_UNMERGED -> Res.string.assistant_card_repository_unmerged
        CardKey.MESSAGES_READ_ANY -> Res.string.assistant_card_messages_read_any
        CardKey.MESSAGES_SEARCH -> Res.string.assistant_card_messages_search
        CardKey.MESSAGES_SEARCH_WITH -> Res.string.assistant_card_messages_search_with
        CardKey.MESSAGES_UNTIL -> Res.string.assistant_card_messages_until
        CardKey.MESSAGES_SEND -> Res.string.assistant_card_messages_send
        CardKey.MESSAGES_SEND_NOWHERE -> Res.string.assistant_card_messages_send_nowhere
        CardKey.MESSAGES_MAY_NOT_ARRIVE -> Res.string.assistant_card_messages_may_not_arrive
        CardKey.MESSAGES_SEND_REPLY -> Res.string.assistant_card_messages_send_reply
        CardKey.MUTE -> Res.string.assistant_card_mute
        CardKey.MUTE_THREAD -> Res.string.assistant_card_mute_thread
        CardKey.MUTE_WORD -> Res.string.assistant_card_mute_word
        CardKey.NESTS_SERVER -> Res.string.assistant_card_nests_server
        CardKey.NESTS_SERVERS_CHANGE -> Res.string.assistant_card_nests_servers_change
        CardKey.NIP29_CLOSED -> Res.string.assistant_card_nip29_closed
        CardKey.NIP29_OPEN -> Res.string.assistant_card_nip29_open
        CardKey.NIP29_PRIVATE -> Res.string.assistant_card_nip29_private
        CardKey.NIP29_PUBLIC -> Res.string.assistant_card_nip29_public
        CardKey.NOBODY_NO_MEMBERS -> Res.string.assistant_card_nobody_no_members
        CardKey.NOBODY_NO_VALID_MEMBERS -> Res.string.assistant_card_nobody_no_valid_members
        CardKey.NONE -> Res.string.assistant_card_none
        CardKey.NOTE_BY -> Res.string.assistant_card_note_by
        CardKey.NOTE_ID -> Res.string.assistant_card_note_id
        CardKey.NOTE_QUOTED -> Res.string.assistant_card_note_quoted
        CardKey.NOTHING_GIVEN -> Res.string.assistant_card_nothing_given
        CardKey.NUTZAP -> Res.string.assistant_card_nutzap
        CardKey.NUTZAP_FOR -> Res.string.assistant_card_nutzap_for
        CardKey.NUTZAP_FROM_MINT -> Res.string.assistant_card_nutzap_from_mint
        CardKey.NUTZAP_IS_PUBLIC -> Res.string.assistant_card_nutzap_is_public
        CardKey.OBSERVER_AT_DEVICE_TIME -> Res.string.assistant_card_observer_at_device_time
        CardKey.OBSERVER_CANCEL -> Res.string.assistant_card_observer_cancel
        CardKey.OBSERVER_ESTIMATE -> Res.string.assistant_card_observer_estimate
        CardKey.OBSERVER_GOES_PUBLIC -> Res.string.assistant_card_observer_goes_public
        CardKey.OBSERVER_LAST_COST -> Res.string.assistant_card_observer_last_cost
        CardKey.OBSERVER_MODEL_DEEP -> Res.string.assistant_card_observer_model_deep
        CardKey.OBSERVER_PICKED_MODEL -> Res.string.assistant_card_observer_picked_model
        CardKey.OBSERVER_PRINT -> Res.string.assistant_card_observer_print
        CardKey.OBSERVER_PUBLISH_TURNS_ON -> Res.string.assistant_card_observer_publish_turns_on
        CardKey.OBSERVER_SAVED_IN_SCHEDULE -> Res.string.assistant_card_observer_saved_in_schedule
        CardKey.OBSERVER_SCHEDULE_CHANGE -> Res.string.assistant_card_observer_schedule_change
        CardKey.OBSERVER_SCHEDULE_OFF_AT -> Res.string.assistant_card_observer_schedule_off_at
        CardKey.OBSERVER_SCHEDULE_ON_AT -> Res.string.assistant_card_observer_schedule_on_at
        CardKey.OBSERVER_SCHEDULE_PRIVATE -> Res.string.assistant_card_observer_schedule_private
        CardKey.OBSERVER_SET_EFFORT -> Res.string.assistant_card_observer_set_effort
        CardKey.OBSERVER_SET_MODEL -> Res.string.assistant_card_observer_set_model
        CardKey.OBSERVER_TODAY_EXISTS -> Res.string.assistant_card_observer_today_exists
        CardKey.PAY_INVOICE -> Res.string.assistant_card_pay_invoice
        CardKey.PIN -> Res.string.assistant_card_pin
        CardKey.POST_ANONYMOUS -> Res.string.assistant_card_post_anonymous
        CardKey.POST_ARTICLE -> Res.string.assistant_card_post_article
        CardKey.POST_PICTURE -> Res.string.assistant_card_post_picture
        CardKey.POST_POLL -> Res.string.assistant_card_post_poll
        CardKey.POST_POLL_MULTIPLE -> Res.string.assistant_card_post_poll_multiple
        CardKey.POST_PRIVATE -> Res.string.assistant_card_post_private
        CardKey.POST_PUBLICLY -> Res.string.assistant_card_post_publicly
        CardKey.POST_QUOTING -> Res.string.assistant_card_post_quoting
        CardKey.POST_ZAP_POLL -> Res.string.assistant_card_post_zap_poll
        CardKey.PRIVATE_LIST -> Res.string.assistant_card_private_list
        CardKey.PRIVATE_LISTS -> Res.string.assistant_card_private_lists
        CardKey.PRIVATE_MENTIONS -> Res.string.assistant_card_private_mentions
        CardKey.PRIVATE_NOTHING -> Res.string.assistant_card_private_nothing
        CardKey.PRIVATE_ZAPS_RECEIVED -> Res.string.assistant_card_private_zaps_received
        CardKey.PRIVATE_ZAPS_SENT -> Res.string.assistant_card_private_zaps_sent
        CardKey.PROFILE_CHANGE -> Res.string.assistant_card_profile_change
        CardKey.PROFILE_FIELD_ABOUT -> Res.string.assistant_card_profile_field_about
        CardKey.PROFILE_FIELD_BANNER -> Res.string.assistant_card_profile_field_banner
        CardKey.PROFILE_FIELD_CHANGE -> Res.string.assistant_card_profile_field_change
        CardKey.PROFILE_FIELD_DISPLAY_NAME -> Res.string.assistant_card_profile_field_display_name
        CardKey.PROFILE_FIELD_LUD16 -> Res.string.assistant_card_profile_field_lud16
        CardKey.PROFILE_FIELD_NAME -> Res.string.assistant_card_profile_field_name
        CardKey.PROFILE_FIELD_NIP05 -> Res.string.assistant_card_profile_field_nip05
        CardKey.PROFILE_FIELD_PICTURE -> Res.string.assistant_card_profile_field_picture
        CardKey.PROFILE_FIELD_REMOVE -> Res.string.assistant_card_profile_field_remove
        CardKey.PROFILE_FIELD_SET -> Res.string.assistant_card_profile_field_set
        CardKey.PROFILE_FIELD_WEBSITE -> Res.string.assistant_card_profile_field_website
        CardKey.PROFILE_NO_CHANGE -> Res.string.assistant_card_profile_no_change
        CardKey.PROTOCOL_CONCORD -> Res.string.assistant_card_protocol_concord
        CardKey.PROTOCOL_CORDN -> Res.string.assistant_card_protocol_cordn
        CardKey.PROTOCOL_EPHEMERAL -> Res.string.assistant_card_protocol_ephemeral
        CardKey.PROTOCOL_GEOHASH -> Res.string.assistant_card_protocol_geohash
        CardKey.PROTOCOL_LIVE -> Res.string.assistant_card_protocol_live
        CardKey.PROTOCOL_MARMOT -> Res.string.assistant_card_protocol_marmot
        CardKey.PROTOCOL_NIP04_DM -> Res.string.assistant_card_protocol_nip04_dm
        CardKey.PROTOCOL_NIP17_DM -> Res.string.assistant_card_protocol_nip17_dm
        CardKey.PROTOCOL_NIP28 -> Res.string.assistant_card_protocol_nip28
        CardKey.PROTOCOL_NIP29 -> Res.string.assistant_card_protocol_nip29
        CardKey.PUBLIC_CHAT_ID -> Res.string.assistant_card_public_chat_id
        CardKey.PUBLISH_OPEN_PR -> Res.string.assistant_card_publish_open_pr
        CardKey.PUBLISH_REQUEST_PR -> Res.string.assistant_card_publish_request_pr
        CardKey.QUOTE_PUBLICLY -> Res.string.assistant_card_quote_publicly
        CardKey.QUOTED -> Res.string.assistant_card_quoted
        CardKey.REACT_DEFAULT -> Res.string.assistant_card_react_default
        CardKey.REACT_WITH -> Res.string.assistant_card_react_with
        CardKey.REASON -> Res.string.assistant_card_reason
        CardKey.RELAY_ADD -> Res.string.assistant_card_relay_add
        CardKey.RELAY_AUTH -> Res.string.assistant_card_relay_auth
        CardKey.RELAY_LIST_BLOCKED -> Res.string.assistant_card_relay_list_blocked
        CardKey.RELAY_LIST_BROADCAST -> Res.string.assistant_card_relay_list_broadcast
        CardKey.RELAY_LIST_DM -> Res.string.assistant_card_relay_list_dm
        CardKey.RELAY_LIST_INBOX -> Res.string.assistant_card_relay_list_inbox
        CardKey.RELAY_LIST_INDEXER -> Res.string.assistant_card_relay_list_indexer
        CardKey.RELAY_LIST_KEPT_HERE -> Res.string.assistant_card_relay_list_kept_here
        CardKey.RELAY_LIST_KEY_PACKAGE -> Res.string.assistant_card_relay_list_key_package
        CardKey.RELAY_LIST_LOCAL -> Res.string.assistant_card_relay_list_local
        CardKey.RELAY_LIST_OUTBOX -> Res.string.assistant_card_relay_list_outbox
        CardKey.RELAY_LIST_PRIVATE -> Res.string.assistant_card_relay_list_private
        CardKey.RELAY_LIST_PROXY -> Res.string.assistant_card_relay_list_proxy
        CardKey.RELAY_LIST_RELAY_FEEDS -> Res.string.assistant_card_relay_list_relay_feeds
        CardKey.RELAY_LIST_SEARCH -> Res.string.assistant_card_relay_list_search
        CardKey.RELAY_LIST_TRUSTED -> Res.string.assistant_card_relay_list_trusted
        CardKey.RELAY_REMOVE -> Res.string.assistant_card_relay_remove
        CardKey.REPLY_PUBLICLY -> Res.string.assistant_card_reply_publicly
        CardKey.REPORT_NOTE -> Res.string.assistant_card_report_note
        CardKey.REPORT_PERSON -> Res.string.assistant_card_report_person
        CardKey.REPOST -> Res.string.assistant_card_repost
        CardKey.ROOM_ON_RELAY -> Res.string.assistant_card_room_on_relay
        CardKey.SAVE_DRAFT -> Res.string.assistant_card_save_draft
        CardKey.SCHEDULE_POST -> Res.string.assistant_card_schedule_post
        CardKey.SCREEN_SCREENSHOT -> Res.string.assistant_card_screen_screenshot
        CardKey.SEND_PRIVATE_TO_AI -> Res.string.assistant_card_send_private_to_ai
        CardKey.SET_STATUS -> Res.string.assistant_card_set_status
        CardKey.SETTING_CHANGE -> Res.string.assistant_card_setting_change
        CardKey.SETTING_CHOICE -> Res.string.assistant_card_setting_choice
        CardKey.SETTING_EMPTY -> Res.string.assistant_card_setting_empty
        CardKey.SETTING_OFF -> Res.string.assistant_card_setting_off
        CardKey.SETTING_ON -> Res.string.assistant_card_setting_on
        CardKey.SOMEONE -> Res.string.assistant_card_someone
        CardKey.START_CHAT -> Res.string.assistant_card_start_chat
        CardKey.START_CONCORD -> Res.string.assistant_card_start_concord
        CardKey.START_CONCORD_CHANNEL -> Res.string.assistant_card_start_concord_channel
        CardKey.START_CONCORD_INVITE -> Res.string.assistant_card_start_concord_invite
        CardKey.START_CONCORD_PRIVATE_CHANNEL -> Res.string.assistant_card_start_concord_private_channel
        CardKey.START_CORDN -> Res.string.assistant_card_start_cordn
        CardKey.START_CORDN_COORDINATOR_LEARNS -> Res.string.assistant_card_start_cordn_coordinator_learns
        CardKey.START_DM -> Res.string.assistant_card_start_dm
        CardKey.START_EPHEMERAL -> Res.string.assistant_card_start_ephemeral
        CardKey.START_GEOHASH -> Res.string.assistant_card_start_geohash
        CardKey.START_MARMOT -> Res.string.assistant_card_start_marmot
        CardKey.START_MARMOT_INVITE -> Res.string.assistant_card_start_marmot_invite
        CardKey.START_MARMOT_RELAYS -> Res.string.assistant_card_start_marmot_relays
        CardKey.START_NIP29 -> Res.string.assistant_card_start_nip29
        CardKey.START_NO_PROTOCOL -> Res.string.assistant_card_start_no_protocol
        CardKey.SUMMARY -> Res.string.assistant_card_summary
        CardKey.SYNC_BETWEEN -> Res.string.assistant_card_sync_between
        CardKey.SYNC_EVENTS -> Res.string.assistant_card_sync_events
        CardKey.SYNC_REPLACES -> Res.string.assistant_card_sync_replaces
        CardKey.SYNC_RESUME -> Res.string.assistant_card_sync_resume
        CardKey.SYNC_SINCE -> Res.string.assistant_card_sync_since
        CardKey.SYNC_STOP -> Res.string.assistant_card_sync_stop
        CardKey.SYNC_UNTIL -> Res.string.assistant_card_sync_until
        CardKey.TAGGED_PLACE -> Res.string.assistant_card_tagged_place
        CardKey.THE_APP -> Res.string.assistant_card_the_app
        CardKey.THE_APPS_PICK -> Res.string.assistant_card_the_apps_pick
        CardKey.THE_BEST_COORDINATOR -> Res.string.assistant_card_the_best_coordinator
        CardKey.THE_COORDINATOR -> Res.string.assistant_card_the_coordinator
        CardKey.THE_DEVICE -> Res.string.assistant_card_the_device
        CardKey.THE_HASHTAG -> Res.string.assistant_card_the_hashtag
        CardKey.THE_NOTES_AUTHOR -> Res.string.assistant_card_the_notes_author
        CardKey.THE_PLACE -> Res.string.assistant_card_the_place
        CardKey.THE_WEB_PAGE -> Res.string.assistant_card_the_web_page
        CardKey.TITLE -> Res.string.assistant_card_title
        CardKey.TOPICS -> Res.string.assistant_card_topics
        CardKey.TRANSLATION_ADDED -> Res.string.assistant_card_translation_added
        CardKey.TRANSLATION_CHANGED -> Res.string.assistant_card_translation_changed
        CardKey.TRANSLATION_NATIVE -> Res.string.assistant_card_translation_native
        CardKey.TRANSLATION_NATIVE_UNKNOWN -> Res.string.assistant_card_translation_native_unknown
        CardKey.TRANSLATION_NOT_NATIVE -> Res.string.assistant_card_translation_not_native
        CardKey.TRANSLATION_PICTURE -> Res.string.assistant_card_translation_picture
        CardKey.TRANSLATION_PICTURES -> Res.string.assistant_card_translation_pictures
        CardKey.TRANSLATION_REMOVED_REGIONAL -> Res.string.assistant_card_translation_removed_regional
        CardKey.TRANSLATION_UNSURE -> Res.string.assistant_card_translation_unsure
        CardKey.UNBOOKMARK -> Res.string.assistant_card_unbookmark
        CardKey.UNDER_A_CENT -> Res.string.assistant_card_under_a_cent
        CardKey.UNFOLLOW -> Res.string.assistant_card_unfollow
        CardKey.UNFOLLOW_FEED -> Res.string.assistant_card_unfollow_feed
        CardKey.UNMUTE -> Res.string.assistant_card_unmute
        CardKey.UNMUTE_THREAD -> Res.string.assistant_card_unmute_thread
        CardKey.UNMUTE_WORD -> Res.string.assistant_card_unmute_word
        CardKey.UNNAMED -> Res.string.assistant_card_unnamed
        CardKey.UNPIN -> Res.string.assistant_card_unpin
        CardKey.UNREACT -> Res.string.assistant_card_unreact
        CardKey.UNREACT_WITH -> Res.string.assistant_card_unreact_with
        CardKey.UPLOAD -> Res.string.assistant_card_upload
        CardKey.VOTE_POLL -> Res.string.assistant_card_vote_poll
        CardKey.VOTE_POLL_ROOM -> Res.string.assistant_card_vote_poll_room
        CardKey.VOTE_UNKNOWN_POLL -> Res.string.assistant_card_vote_unknown_poll
        CardKey.VOTE_ZAP_POLL -> Res.string.assistant_card_vote_zap_poll
        CardKey.WHAT_CHANGED -> Res.string.assistant_card_what_changed
        CardKey.WORKSTREAM_ADD_REPOSITORY -> Res.string.assistant_card_workstream_add_repository
        CardKey.YOUR_AI_KEY -> Res.string.assistant_card_your_ai_key
        CardKey.YOUR_CASHU_MINT -> Res.string.assistant_card_your_cashu_mint
        CardKey.YOUR_COMMENT -> Res.string.assistant_card_your_comment
        CardKey.YOUR_LIGHTNING_WALLET -> Res.string.assistant_card_your_lightning_wallet
        CardKey.YOUR_OUTBOX_RELAYS -> Res.string.assistant_card_your_outbox_relays
        CardKey.YOURSELF -> Res.string.assistant_card_yourself
        CardKey.ZAP_NOTE -> Res.string.assistant_card_zap_note
        CardKey.ZAP_PERSON -> Res.string.assistant_card_zap_person
        CardKey.ZAP_PERSON_AT -> Res.string.assistant_card_zap_person_at
        CardKey.ZAP_POLL_CONSENSUS -> Res.string.assistant_card_zap_poll_consensus
        CardKey.ZAP_POLL_RANGE -> Res.string.assistant_card_zap_poll_range
    }

/** The plural resource of each counted card sentence. Exhaustive, like [CardKey.resource]. */
fun CardCountKey.resource(): PluralStringResource =
    when (this) {
        CardCountKey.CLOSES_IN_HOURS -> Res.plurals.assistant_card_closes_in_hours
        CardCountKey.EXPIRES_AFTER_HOURS -> Res.plurals.assistant_card_expires_after_hours
        CardCountKey.LIST_DRAFTS -> Res.plurals.assistant_card_list_drafts
        CardCountKey.MESSAGES_READ -> Res.plurals.assistant_card_messages_read
        CardCountKey.MESSAGES_READ_PRIVATE -> Res.plurals.assistant_card_messages_read_private
        CardCountKey.MESSAGES_READ_RECENT -> Res.plurals.assistant_card_messages_read_recent
        CardCountKey.MESSAGES_READ_RECENT_WITH -> Res.plurals.assistant_card_messages_read_recent_with
        CardCountKey.OBSERVER_PUBLISH -> Res.plurals.assistant_card_observer_publish
        CardCountKey.SATS -> Res.plurals.assistant_card_sats
        CardCountKey.SERVER_DELETE_STRANGERS -> Res.plurals.assistant_card_server_delete_strangers
        CardCountKey.CATCH_UP -> Res.plurals.assistant_card_catch_up
        CardCountKey.FOLLOW_PACK -> Res.plurals.assistant_card_follow_pack
        CardCountKey.START_ONE_RELAY_ONLY -> Res.plurals.assistant_card_start_one_relay_only
        CardCountKey.SYNC_LAST_DAYS -> Res.plurals.assistant_card_sync_last_days
        CardCountKey.TEST_WRITE -> Res.plurals.assistant_card_test_write
        CardCountKey.TEST_WRITE_EPHEMERAL -> Res.plurals.assistant_card_test_write_ephemeral
        CardCountKey.UPLOAD_SIZED -> Res.plurals.assistant_card_upload_sized
        CardCountKey.TRANSLATION_PROPOSE -> Res.plurals.assistant_card_translation_propose
    }
