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
# misses different words, so it reads two; prints "tsv:scale tsv:scale".
ocr() { # png
  local base="${1%.png}" k
  for k in 2 3; do
    if [[ ! -s "$base.x$k.tsv" ]]; then
      convert "$1" -colorspace Gray -resize "${k}00%" "$base.x$k.png"
      tesseract "$base.x$k.png" "$base.x$k" --psm 11 tsv >/dev/null 2>&1
      rm -f "$base.x$k.png"
    fi
  done
  printf '%s' "$base.x2.tsv:2 $base.x3.tsv:3"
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
    rm -f "$LAST_SHOT" "${LAST_SHOT%.png}".x?.tsv; SHOT_N=$((SHOT_N - 1))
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

step "driving the app on DISPLAY=$AMETHYST_DISPLAY"
D waitpaint 60000
snap signed-up

# 1. A fresh sign-up starts on "Import Follow List"; skip it, open Search, paste the invite link:
#    the search bar turns it into the app's invite screen.
step "invite link → search → invite screen"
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
D sleep 3000
click_text invite-tab "Buzz invite" 10 || true
D sleep 1200

# 3. Open the workspace and the chat channel: amy's messages are on screen.
step "Open my workspaces → $CHAT_NAME"
# White on the light purple button is the text OCR misses most; the line above it ("…then come
# back — your workspace will be waiting") reads reliably and the button sits ~90 px below it.
click_text open-workspace "Open my" 30 || click_text open-workspace-by-hint "come back" 5 1 0 89 || true
D sleep 2500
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
#    app says only owners and admins add people. (A group is not in the workspace's channel list:
#    Buzz serves groups only by id or #t:["group"].)
step "the admin-only-adds channel"
if click_text open-admin "$ADMIN_NAME" 30; then
  D sleep 3000
  app_shows admin-adds-announcement-in-app "announcement in the admin-only" "amy A's post in the admin-only-adds channel"
  app_shows admin-adds-notice-in-app "Only the owners and admins" "the app's admin-only-adds notice in place of Join and the composer" 10
fi
snap end
