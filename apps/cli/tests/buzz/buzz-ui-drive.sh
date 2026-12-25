# shellcheck shell=bash
#
# buzz-ui-drive.sh — the click-through of buzz-ui.sh (sourced by its `drive` and `run`; not run
# alone). It finds what to click by reading the screen with tesseract OCR, so it does not depend
# on fixed coordinates, and it asserts amy → app the same way: a message amy posted must be
# readable on the app's screenshot. Every step leaves a screenshot in $SHOTS.
#
# Needs: tesseract (apt install tesseract-ocr), java (Drive.java), and what buzz-ui.sh loads.

command -v tesseract >/dev/null || { fail_msg "tesseract is required for the drive (apt install tesseract-ocr)"; return 1; }
command -v convert >/dev/null || { fail_msg "ImageMagick convert is required for the drive (apt install imagemagick)"; return 1; }

OCR_PY='
import sys, csv, re
png_tsv, phrase, nth = sys.argv[1], sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 1
norm = lambda w: re.sub(r"[^0-9a-z]", "", w.lower())
want = [norm(w) for w in phrase.split() if norm(w)]
lines = {}
for spec in png_tsv.split():
    path, scale = spec.rsplit(":", 1)
    for r in csv.DictReader(open(path), delimiter="\t", quoting=csv.QUOTE_NONE):
        if r.get("level") != "5" or not norm(r.get("text") or ""):
            continue
        for k in ("left", "top", "width", "height"):
            r[k] = int(r[k]) // int(scale)
        lines.setdefault((path, r["block_num"], r["par_num"], r["line_num"]), []).append(r)
hits = []
for words in lines.values():
    toks = [norm(w["text"]) for w in words]
    for i in range(len(toks) - len(want) + 1):
        if all(toks[i + k] == want[k] or (k == len(want) - 1 and toks[i + k].startswith(want[k])) for k in range(len(want))):
            ws = words[i:i + len(want)]
            x0 = min(int(w["left"]) for w in ws); y0 = min(int(w["top"]) for w in ws)
            x1 = max(int(w["left"]) + int(w["width"]) for w in ws); y1 = max(int(w["top"]) + int(w["height"]) for w in ws)
            hits.append((y0, x0, (x0 + x1) // 2, (y0 + y1) // 2))
hits = sorted(set(hits))
# nth counts from the top; a negative nth from the bottom (-1 = the lowest match).
if hits and (1 <= nth <= len(hits) or -len(hits) <= nth <= -1):
    h = hits[nth - 1] if nth > 0 else hits[nth]
    print(h[2], h[3])
'

# OCR of a screenshot, cached next to it (TSVs of words with boxes). Tesseract reads light text on
# the app's dark and purple surfaces far better from a grayscale image scaled up, and each scale
# misses different words, so it reads two; a third, contrast-stretched and inverted, reads the
# light-on-grey text of cards and outlined buttons. Prints "tsv:scale tsv:scale tsv:scale".
ocr() { # png
  local base="${1%.png}" k
  for k in 2 3; do
    if [[ ! -s "$base.x$k.tsv" ]]; then
      convert "$1" -colorspace Gray -resize "${k}00%" "$base.x$k.png"
      tesseract "$base.x$k.png" "$base.x$k" --psm 11 tsv >/dev/null 2>&1
      rm -f "$base.x$k.png"
    fi
  done
  if [[ ! -s "$base.n2.tsv" ]]; then
    convert "$1" -colorspace Gray -resize 200% -level 20%,60% -negate "$base.n2.png"
    tesseract "$base.n2.png" "$base.n2" --psm 11 tsv >/dev/null 2>&1
    rm -f "$base.n2.png"
  fi
  printf '%s' "$base.x2.tsv:2 $base.x3.tsv:3 $base.n2.tsv:2"
}
# Centre "x y" of the nth occurrence (top to bottom) of PHRASE on the screenshot, or nothing.
ocr_find() { # png phrase [nth]
  python3 -I -c "$OCR_PY" "$(ocr "$1")" "$2" "${3:-1}"
}
ocr_text() { # png → the words, one line
  ocr "$1" >/dev/null
  awk -F'\t' 'NR>1 && $1==5 && $12!="" {printf "%s ", $12}' "${1%.png}.x2.tsv"
}

SHOT_N=0
# A fresh numbered screenshot in LAST_SHOT (not printed: a $(…) subshell would lose the count).
snap() { # name
  SHOT_N=$((SHOT_N + 1))
  LAST_SHOT=$(printf '%s/%02d-%s.png' "$SHOTS" "$SHOT_N" "$1")
  D shot "$LAST_SHOT"
}

# Wait (up to SECS) until PHRASE is on screen; LAST_SHOT holds the screenshot that showed it.
LAST_SHOT=""
wait_text() { # name phrase [secs]
  local end=$((SECONDS + ${3:-30}))
  while :; do
    snap "$1"
    [[ -n "$(ocr_find "$LAST_SHOT" "$2")" ]] && return 0
    [[ $SECONDS -ge $end ]] && return 1
    rm -f "$LAST_SHOT" "${LAST_SHOT%.png}".[xn]?.tsv; SHOT_N=$((SHOT_N - 1))
    sleep 2
  done
}

# Click PHRASE once it is on screen (nth occurrence, default the first). Fails if it never shows.
click_text() { # name phrase [secs] [nth] [dx] [dy]
  wait_text "$1" "$2" "${3:-30}" || { info "'$2' not on screen (last: $LAST_SHOT)"; return 1; }
  local xy; xy=$(ocr_find "$LAST_SHOT" "$2" "${4:-1}")
  [[ -n "$xy" ]] || xy=$(ocr_find "$LAST_SHOT" "$2")
  read -r X Y <<<"$xy"
  D click $((X + ${5:-0})) $((Y + ${6:-0}))
  info "clicked '$2' at $X,$Y ($LAST_SHOT)"
}

# Did amy's message reach the app's screen? (amy → app, read off the screenshot.)
app_shows() { # id phrase what [secs]
  if wait_text "$1" "$2" "${4:-45}"; then
    pass "$1" "$3 — readable on the app's screen ($LAST_SHOT)"
  else
    fail "$1" "$3 — not on the app's screen; it read: $(ocr_text "$LAST_SHOT" | cut -c1-300) ($LAST_SHOT)"
  fi
}

# Is HEX a member of the relay (the invite claim's effect: a relay_members row)?
relay_member() { # hex
  [[ "$(psql "$PG_URL" -qtA -c "SELECT count(*) FROM relay_members WHERE lower(pubkey) = lower('$1')" 2>>"$LOG_FILE")" -ge 1 ]] 2>/dev/null
}
# Does the relay's 39002 roster of CHANNEL list HEX?
in_roster() { # channel hex
  amy_as A relaygroup info "$RELAY" "$1"
  [[ "$(j "[.members[]?, .admins[]?.pubkey] | index(\"$2\") != null")" == true ]]
}

# Wait (up to SECS) until PHRASE is gone from the screen.
wait_gone() { # name phrase [secs]
  local end=$((SECONDS + ${3:-30}))
  while :; do
    snap "$1"
    [[ -z "$(ocr_find "$LAST_SHOT" "$2")" ]] && return 0
    [[ $SECONDS -ge $end ]] && return 1
    rm -f "$LAST_SHOT" "${LAST_SHOT%.png}".[xn]?.tsv; SHOT_N=$((SHOT_N - 1))
    sleep 2
  done
}
psql_q() { psql "$PG_URL" -qtA -c "$1" 2>>"$LOG_FILE"; }
# Mint an invite as A and claim it as WHO (amy buzz join): WHO becomes a relay member.
claim_as() { # who
  local body='{}' mint url
  mint=$(curl -s -X POST "$HTTP/api/invites" -H 'Content-Type: application/json' \
    -H "Authorization: Nostr $(nip98 A POST "$HTTP/api/invites" "$body")" -d "$body")
  url=$(jq -r '.url // empty' <<<"$mint" 2>/dev/null)
  [[ -n "$url" ]] && amy_as "$1" buzz join "$url"
}
amy_reason() { tail -n 5 "$LOG_DIR/amy.err" 2>/dev/null | grep '^{' | tail -n1 | jq -r '.rejected_by[0].reason // .detail // .error // empty' 2>/dev/null; }

step "driving the app on DISPLAY=$AMETHYST_DISPLAY"
D waitpaint 60000
snap signed-up

# 0. Members-only workspace (Buzz's communities.require_relay_membership): until the app claims
#    its invite, the relay refuses the app's key at AUTH; the claim is what lets it in. A and B
#    are made relay members first (B claims an invite), so only the app is a stranger.
MEMBERS_ONLY=0
if [[ "$(psql_q "SELECT count(*) FROM information_schema.columns WHERE table_name = 'communities' AND column_name = 'require_relay_membership'")" == 1 ]]; then
  step "members-only workspace"
  relay_member "$HEX_A" || claim_as A
  relay_member "$HEX_B" || claim_as B
  psql_q "UPDATE communities SET require_relay_membership = true" >/dev/null
  sleep 2   # the relay leases the policy for a second
  MEMBERS_ONLY=1
  amy_as APP buzz post "$RELAY" "$UNL" "the app's key before its invite"
  # The relay refuses the AUTH ("restricted: not a relay member"), so the post is answered
  # auth-required; on an open workspace the same post (the app is in $UNL_NAME) goes through.
  if [[ $RC -ne 0 && "$(amy_reason)$OUT" =~ "not a relay member"|"auth-required" ]]; then
    pass app-members-only-refused "before its invite the relay refuses the app's key: '$(amy_reason)'"
  else
    fail app-members-only-refused "rc=$RC '$(amy_reason)' $(printf '%s' "$OUT" | head -c 200)"
  fi
else
  info "this relay has no per-community members-only setting: the drive runs on an open workspace"
fi

# 1. A fresh sign-up starts on "Import Follow List"; skip it, open Search, paste the invite link:
#    the search bar turns it into the app's invite screen.
step "invite link → search → invite screen"
# With no OS keyring the app keeps the new account's post-quantum seed in the NIP-49 password
# file and first asks for a password ("Set a password for your key", Password focused); the
# dialog covers the Import screen, so answer it first (marmot-ui.sh answers the same one).
if wait_text key-password "Set a password" 20; then
  D type "buzz-ui-key-password"; D sleep 300
  if click_text key-password-confirm "Confirm password" 20; then
    D type "buzz-ui-key-password"; D sleep 300
    # OCR does not read "Save key" (dark on light purple); the button sits 69 px under the field.
    D click "$X" $((Y + 69)); D sleep 1500
  fi
fi
click_text skip-import "Skip for now" 15 || true
D sleep 800
click_text nav-search "Search" 15 || true
D sleep 1200
click_text search-field "npub, username, text" 15 || true
D type "$INVITE"; D sleep 2000
if wait_text invite-screen "Join this workspace" 30; then
  pass app-invite-screen "the pasted invite link opens the app's invite screen ($LAST_SHOT)"
else
  fail app-invite-screen "no invite screen after pasting the link: $(ocr_text "$LAST_SHOT" | cut -c1-300)"
fi

# 2. Continue: the app's own claim step. It opens the link in the app's browser (Chromium); where
#    that engine cannot start (as here, headless) the page offers "open in your browser", the
#    toolbar's last icon, which goes to the system browser: the xdg-open shim.
step "Continue in browser → claim"
click_text continue "Continue in" 20
D sleep 4000
snap after-continue
if [[ -n "$(ocr_find "$LAST_SHOT" "did not start")" ]]; then
  read -r ZX ZY <<<"$(ocr_find "$LAST_SHOT" "100%")"
  if [[ -n "${ZX:-}" ]]; then
    D click $((ZX + 162)) "$ZY"
    info "in-app browser engine unavailable: opened the page in the system browser ($LAST_SHOT)"
  fi
elif [[ -n "$(ocr_find "$LAST_SHOT" "Join in browser")" ]]; then
  info "Buzz's invite page opened inside the app"
  click_text join-in-browser "Join in browser" 20
  D sleep 4000; snap in-app-joined
fi
CLAIMED=0
for _ in $(seq 1 40); do relay_member "$APP_HEX" && { CLAIMED=1; break; }; sleep 2; done
if [[ $CLAIMED -eq 1 ]]; then
  pass app-invite-claimed "after the app's Continue, the relay holds the app's account as a member (opened: $(tr '\n' ' ' <"$STATE_DIR/opened-urls.txt" 2>/dev/null || echo in-app))"
else
  fail app-invite-claimed "the app's account never joined (opened: $(cat "$STATE_DIR/opened-urls.txt" 2>/dev/null || echo nothing); see $LOG_DIR/claim.log)"
fi
if [[ $MEMBERS_ONLY -eq 1 ]]; then
  sleep 2
  amy_as APP buzz post "$RELAY" "$UNL" "the app's key after its invite"
  [[ $RC -eq 0 ]] && pass app-members-only-unlocked "after the claim the relay takes the app's key (post $(j .event_id))" \
    || fail app-members-only-unlocked "rc=$RC '$(amy_reason)'"
fi
D sleep 3000
click_text invite-tab "Buzz invite" 10 || true
D sleep 1200

# 3. Open the workspace and the chat channel: amy's messages are on screen.
step "Open my workspaces → $CHAT_NAME"
# White on the light purple button is the text OCR misses most; the line above it ("…then come
# back — your workspace will be waiting") reads reliably and the button sits ~90 px below it.
click_text open-workspace "Open my" 30 || click_text open-workspace-by-hint "come back" 5 1 0 89 || true
D sleep 2500
# 3a. The channel list: groups in their own section, the unlisted channel with its marker.
if [[ -n "${GROUP:-}" ]]; then
  app_shows groups-section-in-app "Groups" "the workspace's Groups section" 30
  app_shows group-in-app "$GROUP_NAME" "amy A's group in the Groups section" 10
fi
if [[ -n "${UNL:-}" ]]; then
  app_shows unlisted-in-app "$UNL_NAME" "the unlisted channel the app is in" 20
  app_shows unlisted-marker-in-app "Unlisted" "the channel row's Unlisted marker" 10
fi
# 3b. Live membership: amy A adds the app to a private channel while the list is open (a 44100
#     to the app); it shows without a reload, then goes when A removes it (a 44101).
if [[ -n "${LIVE:-}" ]]; then
  step "live membership: A adds the app to $LIVE_NAME, then removes it"
  amy_as A relaygroup put-user "$RELAY" "$LIVE" "$APP_HEX"
  app_shows live-added-in-app "$LIVE_NAME" "the private channel amy A just added the app to" 45
  amy_as A relaygroup remove-user "$RELAY" "$LIVE" "$APP_HEX"
  if wait_gone live-removed "$LIVE_NAME" 45; then
    pass live-removed-in-app "the channel left the list after A removed the app ($LAST_SHOT)"
  else
    fail live-removed-in-app "$LIVE_NAME still listed after the removal ($LAST_SHOT)"
  fi
fi
click_text open-chat "$CHAT_NAME" 45 || true
D sleep 2500
app_shows amy-post-reaches-app "hello from amy A" "amy A's message in $CHAT_NAME"
app_shows amy-member-post-reaches-app "and hello from amy B" "amy B's message in $CHAT_NAME" 10
if [[ -n "${CLI_BIN:-}" ]]; then
  # The picture itself is checked by eye on this screenshot (an image loaded through Buzz's
  # Blossom read auth, or a broken-image placeholder).
  app_shows cli-picture-in-app "a picture from buzz-cli" "buzz-cli's picture post (look at the image)" 15
fi

# 4. Join (Buzz channels take a 9021 self-join), post; amy reads it, answers, the app shows it.
step "join $CHAT_NAME and post from the app"
if in_roster "$CHAT" "$APP_HEX"; then
  info "the app's account is already in $CHAT_NAME (auto-joined by the claim)"
elif click_text join "Join" 15; then
  D sleep 3000
  for _ in $(seq 1 10); do in_roster "$CHAT" "$APP_HEX" && break; sleep 2; done
fi
if in_roster "$CHAT" "$APP_HEX"; then
  pass app-joins-channel "the app's Join: the relay's 39002 roster of $CHAT_NAME lists the app's account"
else
  fail app-joins-channel "the app's account is not in $CHAT_NAME's roster"
fi
# The composer is the lowest "Message" on screen (the sidebar's "Messages" is above it); Enter
# adds a line on the desktop, so send with the button at the composer's right end.
if click_text composer "Message" 10 -1; then
  CX=$X; CY=$Y
  D type "hi from the Amethyst app"; D sleep 400
  D click $((CX + 255)) "$CY"; D sleep 3000
fi
snap app-posted
do_check
app_shows amy-reply-reaches-app "amy B answers the app" "amy B's answer to the app"

# 5. The admin-only-adds channel: amy's post shows, and instead of a Join button and composer the
#    app says only owners and admins add people.
step "the admin-only-adds channel"
if click_text open-admin "$ADMIN_NAME" 30; then
  D sleep 3000
  app_shows admin-adds-announcement-in-app "announcement in the admin-only" "amy A's post in the admin-only-adds channel"
  app_shows admin-adds-notice-in-app "Only the owners and admins" "the app's admin-only-adds notice in place of Join and the composer" 10
fi
# 6. A live mention (NIP-LM): amy B mentions the app in a channel the app has never opened (no
#    channel tail reads it); it is in the app's Notifications.
step "a mention of the app in Notifications"
amy_as B buzz post "$RELAY" "${MENT:-$CHAT}" "amy B mentions the app here" --mention "$APP_HEX"
click_text nav-notifications "Notifications" 15 || true
D sleep 2500
app_shows mention-in-notifications "mentions the app here" "amy B's mention of the app in Notifications" 45

# 7. The reports queue: the app's account is made a community admin (relay_members role: it may
#    read the queue) and an admin of the chat channel (Buzz's 9005 takes only the author or a
#    channel owner/admin, not a community admin), B reports a message and a person; the app opens
#    the workspace menu's Reports, deletes the message and dismisses the other; amy reads the
#    queue and the channel.
step "the reports screen"
psql_q "UPDATE relay_members SET role = 'admin' WHERE lower(pubkey) = lower('$APP_HEX')" >/dev/null
amy_as A relaygroup put-user "$RELAY" "$CHAT" "$APP_HEX" --buzz-role admin
amy_as A buzz post "$RELAY" "$CHAT" "a message amy B will report"
REPORTED=$(j '.event_id // empty')
amy_as B event --kind 1984 --content "ui report on a message" --relay "$RELAY" \
  --tags "[[\"e\",\"$REPORTED\",\"spam\"],[\"p\",\"$HEX_A\"],[\"h\",\"$CHAT\"]]"
R_MSG=$(j '.event.id // empty')
amy_as B event --kind 1984 --content "ui report on a person" --relay "$RELAY" --tags "[[\"p\",\"$HEX_A\",\"spam\"]]"
R_PER=$(j '.event.id // empty')
# The workspace's channel list is the deck's first "Relay group" tab (the chat opened from the
# notification is another one).
click_text back-to-workspace "Relay" 10 || true
D sleep 2500
snap workspace-for-menu
# The workspace menu (three dots) sits at the right end of the list's header row, 183 px right of
# and 59 px above its "Channels" section title; REPORTS_MENU_XY overrides it.
if [[ -n "${REPORTS_MENU_XY:-}" ]]; then
  read -r MX MY <<<"$REPORTS_MENU_XY"; D click "$MX" "$MY"
else
  read -r MX MY <<<"$(ocr_find "$LAST_SHOT" "Channels")"
  [[ -n "${MX:-}" ]] && D click $((MX + 183)) $((MY - 59))
fi
D sleep 1200
if click_text open-reports "Reports" 10; then
  app_shows reports-screen-in-app "ui report on a message" "B's report on a message in the app's Reports screen" 30
  if click_text report-delete "Delete message" 10; then
    D sleep 3000
    amy_as A buzz report list "$RELAY" --status resolved
    [[ "$(j "[.reports[]? | select(.report_event_id == \"$R_MSG\")] | length")" == 1 ]] \
      && pass report-deleted-from-app "the app's Delete message resolved B's report (amy reads it resolved)" \
      || fail report-deleted-from-app "not resolved: $(printf '%s' "$OUT" | head -c 200)"
    amy_as A buzz read "$RELAY" "$CHAT" --limit 50
    [[ "$(j "[.messages[]?.id] | index(\"$REPORTED\") == null")" == true ]] \
      && pass report-delete-effect-from-app "the reported message is gone from $CHAT_NAME" \
      || fail report-delete-effect-from-app "$REPORTED still served"
  fi
  if click_text report-dismiss "Dismiss" 15; then
    D sleep 3000
    amy_as A buzz report list "$RELAY" --status dismissed
    [[ "$(j "[.reports[]? | select(.report_event_id == \"$R_PER\")] | length")" == 1 ]] \
      && pass report-dismissed-from-app "the app's Dismiss closed B's report on a person (amy reads it dismissed)" \
      || fail report-dismissed-from-app "not dismissed: $(printf '%s' "$OUT" | head -c 200)"
  fi
  snap reports-after
else
  fail reports-screen-in-app "no Reports item in the workspace menu ($LAST_SHOT)"
fi

# 8. Community maintainers (kind 9034, buzz-community-maintainers): A makes B a maintainer; the
#    app, a community admin since step 7, opens the workspace menu's Members (the relay-signed
#    13534 roster), sees B's grant and revokes it with Remove maintainer; amy reads the roster
#    without the grant.
UI_EXT=$(curl -s -H 'Accept: application/nostr+json' "$HTTP/" | jq -r '(.supported_extensions // []) | join(" ")' 2>/dev/null)
if [[ " $UI_EXT " == *" buzz-community-maintainers "* ]]; then
  step "the members screen: maintainers"
  amy_as A buzz community add "$RELAY" "$HEX_B"
  amy_as A buzz community grant "$RELAY" "$HEX_B" maintainer
  [[ $RC -eq 0 ]] || fail maintainer-setup "A's 9034 for B: rc=$RC $(amy_reason)"
  click_text back-to-workspace-2 "Relay" 10 || true
  D sleep 2500
  snap workspace-for-members
  if [[ -n "${REPORTS_MENU_XY:-}" ]]; then
    read -r MX MY <<<"$REPORTS_MENU_XY"; D click "$MX" "$MY"
  else
    read -r MX MY <<<"$(ocr_find "$LAST_SHOT" "Channels")"
    [[ -n "${MX:-}" ]] && D click $((MX + 183)) $((MY - 59))
  fi
  D sleep 1200
  if click_text open-members "Members" 10; then
    # "Remove maintainer" shows only on a member the app read a maintainer grant for (the chip's
    # word alone also matches the buttons).
    app_shows maintainer-read-in-app "Remove maintainer" "B's maintainer grant on the app's Members screen" 30
    if click_text remove-maintainer "Remove maintainer" 15; then
      D sleep 3000
      amy_as A buzz community members "$RELAY" --timeout 6
      [[ "$(jq -r --arg p "$HEX_B" '[.members[]? | select(.pubkey == $p)][0].grants | length' <<<"$OUT" 2>/dev/null)" == 0 ]] \
        && pass maintainer-revoked-from-app "the app's Remove maintainer revoked B's grant (amy reads the roster)" \
        || fail maintainer-revoked-from-app "B on the roster: $(jq -c --arg p "$HEX_B" '.members[]? | select(.pubkey == $p)' <<<"$OUT" 2>/dev/null)"
      app_shows maintainer-toggle-in-app "Make maintainer" "the app then offers Make maintainer" 20
    else
      fail maintainer-revoked-from-app "no Remove maintainer on the app's Members screen ($LAST_SHOT)"
    fi
  else
    fail maintainer-read-in-app "no Members item in the workspace menu ($LAST_SHOT)"
  fi
fi
[[ $MEMBERS_ONLY -eq 1 ]] && psql_q "UPDATE communities SET require_relay_membership = false" >/dev/null
snap end
