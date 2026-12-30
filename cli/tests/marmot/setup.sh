# shellcheck shell=bash
#
# setup.sh — preflight + daemon lifecycle + identity bootstrap.
# Sourced from marmot-interop-headless.sh.

# MDK #4310: post-quantum on by default in every build. A checkout that contains it runs 0x0020
# without a feature flag (see preflight).
MDK_PQ_DEFAULT_SHA=95e961d1059252aa61901ba801d110763f88a607

# --- preflight ---------------------------------------------------------------
preflight() {
  banner "Preflight"
  # cargo and protoc build wn/wnd; --no-build runs the binaries already there.
  local tools=(jq git curl)
  [[ "$NO_BUILD" -eq 1 ]] || tools+=(cargo protoc)
  for cmd in "${tools[@]}"; do
    if ! command -v "$cmd" >/dev/null 2>&1; then
      fail_msg "missing required tool: $cmd"
      case "$cmd" in
        protoc) info "hint: apt-get install protobuf-compiler   (or brew install protobuf on macOS)" ;;
      esac
      exit 1
    fi
    info "$cmd: $(command -v "$cmd")"
  done

  # Build `amy` via gradle.
  #
  # jitpack.io and dl.google.com both return transient 503s on a non-trivial
  # fraction of cold-cache fetches, and Gradle disables the entire repository
  # for the rest of the build the moment a single 503 lands — so one bad
  # roll aborts the whole harness. Retry a few times; each attempt resumes
  # from Gradle's cache so only the still-missing artifacts get re-fetched.
  #
  # Build even when the binary exists: an old install/amy from another branch
  # tests yesterday's code and fails in misleading ways (a stale amy produced
  # "UNIQUE constraint" publish rejections that looked like relay bugs). Gradle
  # makes an up-to-date install a no-op. --no-build keeps whatever is there.
  if [[ "$NO_BUILD" -eq 1 ]]; then
    [[ -x "$AMY_BIN" ]] || { fail_msg "amy not found at $AMY_BIN and --no-build set"; exit 1; }
    warn "--no-build: using the existing $AMY_BIN, which may be older than this checkout"
  else
    local attempt max_attempts=4 built=0
    for attempt in $(seq 1 $max_attempts); do
      step "building :cli:installDist (attempt $attempt/$max_attempts)"
      # AMY_GRADLE_ARGS builds against local library checkouts, e.g.
      # "-PmarmotKmpDir=../marmot-kmp -PmlsKmpDir=../mls-kmp" while a change
      # to them is not released yet.
      # shellcheck disable=SC2086
      ( cd "$REPO_ROOT" && ./gradlew ${AMY_GRADLE_ARGS:-} :cli:installDist ) 2>&1 | tee -a "$LOG_FILE"
      # gradle's status, not tee's: a failed build must not fall through to the old binary.
      if [[ "${PIPESTATUS[0]}" -eq 0 && -x "$AMY_BIN" ]]; then
        built=1; break
      fi
      [[ "$attempt" -lt "$max_attempts" ]] && warn "gradle build failed (likely transient jitpack/Google 503) — retrying"
    done
    # The binary may still exist from an earlier build; running the suite on it would test
    # code this checkout no longer has.
    [[ "$built" -eq 1 ]] || { fail_msg "amy build failed after $max_attempts attempts"; exit 1; }
  fi
  [[ -x "$AMY_BIN" ]] || { fail_msg "amy still missing after build"; exit 1; }
  info "amy: $AMY_BIN"

  # Clone/build the MDK reference client if needed (shared between both
  # harnesses).
  #
  # This used to point at marmot-protocol/whitenoise-rs. That repository was
  # archived on 2026-08-05 ("This repository is obsolete and is no longer
  # updated") pinned to mdk-core 0.8.0, and wn/wnd moved into
  # marmot-protocol/mdk as the `wn-cli` package. Pointing the harness at the
  # dead repo tested us against a frozen MIP-era client, which is exactly the
  # blind spot that let our implementation drift off the adopted spec.
  if [[ ! -e "$WN_REPO/.git" ]]; then  # a directory, or a file in a git worktree
    if [[ "$NO_BUILD" -eq 1 ]]; then
      fail_msg "mdk checkout missing at $WN_REPO and --no-build set"; exit 1
    fi
    step "cloning mdk into $WN_REPO"
    git clone --filter=blob:none https://github.com/marmot-protocol/mdk.git "$WN_REPO" \
      2>&1 | tee -a "$LOG_FILE"
  fi

  # Pin to the commit the SHIPPING apps embed, not whatever master is today.
  # Both White Noise clients vendor an immutable MarmotKit artifact and name
  # its `mdk-sha` in a lockfile — whitenoise-android's
  # `app/src/main/marmotkit/MARMOT_VERSION` and whitenoise-ios's
  # `Packages/MarmotKit/MARMOT_VERSION`. Testing against master answers "are we
  # compatible with tip"; testing against this answers "are we compatible with
  # what users are running", which is the question the harness exists to answer.
  #
  # As of 2026-12-21 this pins the MDK v0.24.0 release (marmotkit-v0.24.0,
  # `17ed8861`), and the lockfiles agree: whitenoise-android `v2026.12.21`
  # (build 32) and whitenoise-ios `v2026.12.18` both name `mdk-sha: 17ed8861`.
  #
  # What changed on the wire since v0.23.0 (`64d29df9`), 0.24:
  # - post-quantum on by default: KeyPackages in `0x0001` and `0x0020`, and new
  #   chats founded on `0x0020` when every invitee offers it (setup applies the
  #   local patch, which sets wn's ciphersuites, so tests 120-141 run);
  # - the v3 account proof `0x8011` in every KeyPackage and leaf, the account's
  #   post-quantum key moved between its devices (kind 478), and peers' keys
  #   pinned; classical chats still founded on `{0x8009}` while push v1 lives
  #   (`MarmotAppConfig::require_push_v2_only`, off in both apps);
  # - push v2 (`0xf2e3`) and `0x8013` on every leaf, so existing groups make one
  #   leaf-refresh SelfUpdate after the upgrade;
  # - the automatic ReInit upgrade to the strongest suite (kinds 462/463/461):
  #   it waits for `0x8010` on every leaf, which amy does not advertise, so it
  #   never starts in a group with amy.
  #
  # Before that, as of 2026-12-13, the MDK v0.23.0 release (marmotkit-v0.23.0,
  # `64d29df9`). The lockfiles disagreed: whitenoise-ios master (its 2026.12.09
  # release) names `mdk-sha: 64d29df9` (v0.23.0), whitenoise-android master (its
  # 2026.12.7 release) still names v0.22.0 (`6ef5a348`), and both apps' develop
  # branches name 0.23.0-rc.2 (`f30da894`), which v0.23.0 promotes unchanged (the
  # release commit only bumps versions and folds the changelog). The newer wins.
  #
  # What changed on the wire since the last pin, v0.21.0 (`abf100f1`):
  # - 0.22: every Welcome carries only its recipient's EncryptedGroupSecrets;
  #   large invites become a durable plan of sequential Add Commits; malformed
  #   group events fail per group instead of tearing the account down; OpenMLS
  #   now rejects an AppDataUpdate `remove` of a component the GroupContext does
  #   not hold; KeyPackages and own leaves list every supported ciphersuite
  #   (multi-suite slots and PQ suites stay behind a default-off feature, so a
  #   default build still speaks only 0x0001).
  # - 0.23: a kind 444 Welcome may carry its ratchet tree by reference
  #   (`0xf2e1`, a Blossom blob), but only when every invitee advertises
  #   `0xf2e1`, which Amethyst does not, so we still get inline trees;
  #   gift-wrapped Welcomes are mined to a relay's NIP-13 `min_pow_difficulty`
  #   (or after a `pow:` rejection); group ReInit (`0x8010`, kind 462/463
  #   KeyPackage request/offer) and kind 459 v2 / kind 460 hand-offs, for device
  #   groups and the PQ transition; Recovery Key v2; a re-added reaction moves
  #   its created_at past the retracted one; a replacement KeyPackage goes out
  #   between back-to-back invites. All 51 headless tests passed against it on
  #   2026-12-13 with no Amethyst change.
  #
  # Before that, v0.21.0 (`abf100f1`). 0.20 and 0.21 bind a linked
  # device's leaf key in the Add that links it (spec marmot#521): the new device
  # makes its own first Commit to tag its leaf, which is when the link counts as
  # made, and receivers refuse a Commit that changes or drops a bound key. They
  # also let admins turn account-devices on (marmot#528). Amethyst follows the key
  # binding from marmot-kmp 3.4.0; against 0.19.0 that amy fails test 46, because
  # 0.19 skips its first Commit when its key is already bound and writes its
  # history key late. Before that, 0.19.0 retired the agent text stream over QUIC
  # (marmot#513: no `0x8006`, no `send`/`fanout` roles, no kind 1200); 0.18 and
  # 0.19 carry the NIP-22 thread messages (mdk#3581) and device-group
  # maintenance; v0.15.0 changed the wire before that (account-devices `0x800d`
  # in KeyPackages, leaves and new groups).
  #
  # Bump it deliberately, by reading those lockfiles again — not by drifting.
  # If they agree, that is the value; if they disagree, take the newer and say
  # so here.
  MDK_PIN="${MDK_PIN:-17ed88612429cab69d16886fd2660a4572bbfd75}"
  if [[ "$(git -C "$WN_REPO" rev-parse HEAD 2>/dev/null)" != "$MDK_PIN" ]]; then
    # The PQ patch of an earlier WN_PQ_SUITES run would block the checkout: take it out first.
    if [[ "$NO_BUILD" -ne 1 ]] && git -C "$WN_REPO" apply --reverse --check "$WN_PQ_PATCH" 2>/dev/null; then
      git -C "$WN_REPO" apply --reverse "$WN_PQ_PATCH" 2>&1 | tee -a "$LOG_FILE"
    fi
    if [[ "$NO_BUILD" -eq 1 ]]; then
      info "mdk is not at the pinned $MDK_PIN and --no-build set — testing whatever is checked out"
    else
      step "checking out the pinned mdk $MDK_PIN"
      if ! git -C "$WN_REPO" cat-file -e "$MDK_PIN^{commit}" 2>/dev/null; then
        git -C "$WN_REPO" fetch --filter=blob:none origin "$MDK_PIN" 2>&1 | tee -a "$LOG_FILE"
      fi
      git -C "$WN_REPO" checkout --detach "$MDK_PIN" 2>&1 | tee -a "$LOG_FILE" || {
        fail_msg "could not check out the pinned mdk $MDK_PIN"; exit 1
      }
    fi
  fi

  # The one local patch, which lets wn/wnd read WN_SUPPORTED_CIPHERSUITES and
  # WN_REINIT_AUTO_UPGRADE (wn-cli has no switch for either), goes in whenever wn runs the
  # post-quantum suite 0x0020: always on an MDK from #4310 (95e961d1, PQ on by default in
  # every build), where it also keeps wn from upgrading groups by ReInit on its own, so the
  # classical chats other tests build stay classical; on an older MDK only with WN_PQ_SUITES=1,
  # which adds MDK's PQ feature too.
  # Otherwise a patch left from an earlier run is taken out again.
  local wn_features=() wn_flavor="" wn_pq=0 pq_default=0
  git -C "$WN_REPO" merge-base --is-ancestor "$MDK_PQ_DEFAULT_SHA" HEAD 2>/dev/null && pq_default=1
  if [[ "$pq_default" -eq 1 ]]; then
    wn_pq=1
  elif [[ "${WN_PQ_SUITES:-0}" == 1 ]]; then
    wn_pq=1
    wn_features=(--features marmot-app/pq-ciphersuites-experimental)
  fi
  local pq_patched=0
  git -C "$WN_REPO" apply --reverse --check "$WN_PQ_PATCH" 2>/dev/null && pq_patched=1
  if [[ "$wn_pq" -eq 1 ]]; then
    wn_flavor="+pq"
    if [[ "$pq_patched" -eq 0 ]]; then
      if [[ "$NO_BUILD" -eq 1 ]]; then
        warn "wn runs 0x0020 but $WN_REPO lacks the PQ patch — --no-build keeps the binaries as they are"
      else
        step "applying $(basename "$WN_PQ_PATCH") to mdk"
        git -C "$WN_REPO" apply "$WN_PQ_PATCH" 2>&1 | tee -a "$LOG_FILE"
        git -C "$WN_REPO" apply --reverse --check "$WN_PQ_PATCH" 2>/dev/null || {
          fail_msg "the PQ patch does not apply to mdk $(git -C "$WN_REPO" rev-parse --short HEAD)"; exit 1
        }
      fi
    fi
    # wn and amy both run 0x0020 beside 0x0001 (amy by default): tests 120-141 and ui_40-ui_46
    # run. wn starts no ReInit on its own here, so other tests' classical chats stay classical
    # (matrix cell H runs it as shipped, WN_REINIT_AUTO_UPGRADE=1: test 155).
    export WN_SUPPORTED_CIPHERSUITES="${WN_SUPPORTED_CIPHERSUITES:-0x0001,0x0020}"
    export WN_REINIT_AUTO_UPGRADE="${WN_REINIT_AUTO_UPGRADE:-0}"
    info "wn runs 0x0020 ($([[ "$pq_default" -eq 1 ]] && echo "MDK's default" || echo "WN_PQ_SUITES=1, PQ feature"))"
  elif [[ "$pq_patched" -eq 1 && "$NO_BUILD" -ne 1 ]]; then
    step "taking the PQ patch out of mdk"
    git -C "$WN_REPO" apply --reverse "$WN_PQ_PATCH" 2>&1 | tee -a "$LOG_FILE"
  fi

  # No other source patches. The harness used to carry two against whitenoise-rs:
  #
  #   1. mock-keyring, so wnd could run where the kernel keyring is blocked.
  #      MDK replaces this with a native flag: `--secret-store file` keeps
  #      account secrets in files under the data dir instead of the OS
  #      keychain. start_daemon passes it.
  #   2. skip-unprocessable-retry, which made terminal MLS errors stop
  #      retrying. That patched `src/whitenoise/event_processor/`, a path MDK
  #      does not have. If MDK's retry behaviour turns out to stall this
  #      harness the same way, that is a fresh diagnosis against MDK's own
  #      code, not a patch to port.
  #
  # cargo's transitive deps (rustup, crates.io) both return 503 on cold
  # caches often enough that a single attempt fails ~30% of the time.
  # Retry each cargo build until the binary actually exists or we've
  # exhausted the budget — the build is incremental so retries are cheap.
  # Rebuild when the checkout moved, not only when the binary is missing.
  # A pinned checkout beside a binary built from a different commit is worse
  # than no pin at all: the run would report a version it did not test.
  local built_marker="$WN_REPO/target/release/.harness-built-sha"
  local want_sha
  want_sha=$(git -C "$WN_REPO" rev-parse HEAD 2>/dev/null || echo "")
  [[ -n "$want_sha" ]] && want_sha="$want_sha$wn_flavor"
  local built_sha=""
  [[ -f "$built_marker" ]] && built_sha=$(cat "$built_marker" 2>/dev/null || echo "")
  if [[ -x "$WN_BIN" && -x "$WND_BIN" && -n "$want_sha" && "$built_sha" != "$want_sha" ]]; then
    if [[ "$NO_BUILD" -eq 1 ]]; then
      info "wn was built from ${built_sha:-an unrecorded commit}, not $want_sha — --no-build keeps it"
    else
      step "mdk moved to $want_sha — rebuilding wn + wnd"
      rm -f "$WN_BIN" "$WND_BIN"
    fi
  fi

  if [[ ! -x "$WN_BIN" || ! -x "$WND_BIN" ]]; then
    if [[ "$NO_BUILD" -eq 1 ]]; then
      fail_msg "wn/wnd not found and --no-build set"; exit 1
    fi
    local attempt max=4
    for attempt in $(seq 1 $max); do
      step "building wn + wnd (attempt $attempt/$max, ~5 min first run)"
      ( cd "$WN_REPO" && \
          cargo build --release -p wn-cli --bin wn --bin wnd "${wn_features[@]}" ) \
        2>&1 | tee -a "$LOG_FILE"
      [[ -x "$WN_BIN" && -x "$WND_BIN" ]] && break
      [[ "$attempt" -lt "$max" ]] && warn "wn/wnd build failed (likely transient 503 from rustup or crates.io) — retrying"
    done
    [[ -x "$WN_BIN" && -x "$WND_BIN" ]] || {
      fail_msg "wn/wnd still missing after $max build attempts"; exit 1
    }
    [[ -n "$want_sha" ]] && printf '%s\n' "$want_sha" >"$built_marker"
  fi
  info "wn:  $WN_BIN ($(git -C "$WN_REPO" rev-parse --short HEAD 2>/dev/null || echo unknown))"
  info "wnd: $WND_BIN"

  # The loopback relay is `amy serve` (geode) — see start_local_relay in
  # ../headless/helpers.sh. Nothing to clone or build beyond amy itself.
}

# --- blossom blob store ------------------------------------------------------
# A loopback Blossom server for the encrypted-media tests. Both implementations
# upload ciphertext to it and fetch each other's back; it never sees a key.
start_blossom() {
  if ! command -v python3 >/dev/null 2>&1; then
    info "python3 not found — encrypted-media tests will skip"
    return 1
  fi
  step "starting blossom blob store on $BLOSSOM_URL"
  mkdir -p "$STATE_DIR/blossom/blobs"
  nohup python3 "$SCRIPT_DIR/blossom-server.py" \
    --host "$BLOSSOM_HOST" --port "$BLOSSOM_PORT" --dir "$STATE_DIR/blossom/blobs" \
    >"$STATE_DIR/blossom/stdout.log" 2>"$STATE_DIR/blossom/stderr.log" &
  BLOSSOM_PID=$!
  local deadline=$(( $(date +%s) + 15 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    if grep -q '"ready"' "$STATE_DIR/blossom/stdout.log" 2>/dev/null; then
      info "blossom pid $BLOSSOM_PID ready"
      return 0
    fi
    if ! kill -0 "$BLOSSOM_PID" 2>/dev/null; then break; fi
    sleep 1
  done
  fail_msg "blossom never came up (see $STATE_DIR/blossom/stderr.log)"
  tail -n 20 "$STATE_DIR/blossom/stderr.log" 2>/dev/null | sed 's/^/  /' >&2 || true
  BLOSSOM_PID=""
  return 1
}

stop_blossom() {
  [[ -n "${BLOSSOM_PID:-}" ]] || return 0
  step "stopping blossom pid $BLOSSOM_PID"
  kill "$BLOSSOM_PID" 2>/dev/null || true
  BLOSSOM_PID=""
}

# --- local relay -------------------------------------------------------------
# start_local_relay / stop_local_relay live in ../headless/helpers.sh: the
# relay is the embedded `amy serve` (geode), shared by every harness.

# --- daemons -----------------------------------------------------------------
start_daemon() {
  local name="$1" data_dir="$2" socket="$3"
  step "starting $name daemon"
  if [[ -S "$socket" ]] && "$WN_BIN" --socket "$socket" whoami >/dev/null 2>&1; then
    info "$name daemon already running"; return 0
  fi
  rm -f "$socket"
  # Start every daemon from a cold data dir. A stale SQLite database whose
  # matching secret is gone leaves wnd unable to open its store, and it then
  # bails before it can even create the socket. The identities here are
  # disposable, so wiping is always the right move. Logs and the pid file are
  # preserved for post-mortem.
  # WN_KEEP_DATA=1 restarts a daemon on the state it had (an app coming back
  # online), which the offline catch-up test needs.
  if [[ -d "$data_dir" && "${WN_KEEP_DATA:-0}" != 1 ]]; then
    find "$data_dir" -mindepth 1 -maxdepth 1 \
      ! -name 'logs' ! -name 'pid' \
      -exec rm -rf {} + 2>/dev/null || true
  fi
  mkdir -p "$data_dir/logs"
  # MDK refuses to create its socket if the socket's parent directory is
  # group-writable or world-accessible ("unsafe on-disk permissions"). A default
  # umask gives 0755, so tighten it explicitly rather than depending on whatever
  # umask the caller's shell happens to have.
  chmod 700 "$data_dir"
  # --discovery-relays / --default-account-relays are native wnd flags that
  # force both the discovery plane and freshly-created accounts' NIP-65 / inbox
  # / key-package lists onto our loopback relay (kills the "can't reach nos.lol"
  # exit path and stops accounts from carrying unreachable public relays).
  #
  # --socket pins the listen path instead of letting wnd derive it. MDK derives
  # it as {home}/dev/wnd.sock, whitenoise-rs used {data_dir}/{profile}/wnd.sock;
  # passing it explicitly makes the harness independent of that choice.
  #
  # --secret-store file replaces the old mock-keyring source patch: account
  # secrets live in files under the data dir, so the daemon comes up in
  # containers and CI where the kernel keyring is unavailable.
  #
  nohup "$WND_BIN" --data-dir "$data_dir" --logs-dir "$data_dir/logs" \
      --socket "$socket" --secret-store file \
      --discovery-relays "$RELAY_URL" --default-account-relays "$RELAY_URL" \
      >"$data_dir/logs/stdout.log" 2>"$data_dir/logs/stderr.log" &
  local pid=$!
  echo "$pid" > "$data_dir/pid"
  info "$name pid $pid; waiting for socket at $socket …"
  local deadline=$(( $(date +%s) + 30 ))
  while [[ $(date +%s) -lt $deadline ]]; do
    if [[ -S "$socket" ]] && "$WN_BIN" --socket "$socket" whoami >/dev/null 2>&1; then
      info "$name ready"; return 0
    fi
    # Exit early if wnd already crashed — no point waiting the full 30s.
    if ! kill -0 "$pid" 2>/dev/null; then
      break
    fi
    sleep 1
  done
  # Dump the actual failure so the operator doesn't have to chase a path.
  if kill -0 "$pid" 2>/dev/null; then
    fail_msg "$name daemon still running (pid $pid) but socket $socket never appeared within 30s"
    kill "$pid" 2>/dev/null || true
  else
    fail_msg "$name daemon (pid $pid) exited before creating socket $socket"
  fi
  if [[ -s "$data_dir/logs/stderr.log" ]]; then
    printf '  --- last 40 lines of %s ---\n' "$data_dir/logs/stderr.log" >&2
    tail -n 40 "$data_dir/logs/stderr.log" | sed 's/^/  /' >&2
    printf '  --- end stderr ---\n' >&2
  else
    info "stderr log is empty at $data_dir/logs/stderr.log"
  fi
  if [[ -s "$data_dir/logs/stdout.log" ]]; then
    printf '  --- last 20 lines of %s ---\n' "$data_dir/logs/stdout.log" >&2
    tail -n 20 "$data_dir/logs/stdout.log" | sed 's/^/  /' >&2
    printf '  --- end stdout ---\n' >&2
  fi
  exit 1
}

stop_daemons() {
  for d in "$B_DIR" "$C_DIR"; do
    if [[ -f "$d/pid" ]]; then
      local pid; pid=$(cat "$d/pid" 2>/dev/null || echo "")
      if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
        info "stopping daemon pid $pid"
        kill "$pid" 2>/dev/null || true
        sleep 1
        kill -9 "$pid" 2>/dev/null || true
      fi
      rm -f "$d/pid"
    fi
  done
}

# --- identities --------------------------------------------------------------
ensure_identity_a() {
  step "initialising Identity A (amy)"
  local out
  out=$(amy_a init) || { fail_msg "amy init failed: $out"; exit 1; }
  A_NPUB=$(printf '%s' "$out" | jq -r '.npub')
  A_HEX=$(printf '%s' "$out" | jq -r '.hex')
  info "A npub: $A_NPUB"
  info "A hex:  $A_HEX"
}

ensure_identity() {
  local who="$1" cmd npub=""
  if [[ "$who" == "B" ]]; then cmd=wn_b; else cmd=wn_c; fi
  step "ensuring Identity $who (wn)"

  local raw
  raw=$("$cmd" --json whoami 2>/dev/null || true)
  npub=$(extract_pubkey "$raw")
  if [[ -z "${npub:-}" ]]; then
    # create-identity sometimes exits non-zero (e.g. transient "failed to
    # connect to any relays") even though the account was created. Probe
    # --json whoami afterwards before giving up.
    "$cmd" create-identity 2>&1 | tee -a "$LOG_FILE" || true
    raw=$("$cmd" --json whoami 2>/dev/null || true)
    npub=$(extract_pubkey "$raw")
  fi
  [[ -n "$npub" ]] || { fail_msg "could not determine $who npub"; exit 1; }

  local hex; hex=$(npub_to_hex "$npub")
  if [[ "$who" == "B" ]]; then B_NPUB="$npub"; B_HEX="$hex"
  else                         C_NPUB="$npub"; C_HEX="$hex"; fi
  info "$who npub: $npub"
  [[ "$hex" != "$npub" ]] && info "$who hex:  $hex"
}

# --- relays ------------------------------------------------------------------
# Point all three identities at the loopback relay. We never publish any
# test traffic off-box — public relays reject kind:445 anyway and the
# goal here is tight, deterministic iteration.
configure_relays() {
  banner "Configuring relays → $RELAY_URL"
  amy_a relay add "$RELAY_URL" >/dev/null
  for t in nip65 inbox key_package; do
    wn_b relays add --type "$t" "$RELAY_URL" 2>/dev/null || true
    wn_c relays add --type "$t" "$RELAY_URL" 2>/dev/null || true
  done

  # A advertises its NIP-65 + DM inbox lists so B/C can discover where to
  # deliver gift wraps. With a single shared relay the lookup is trivial
  # but we still publish so we catch regressions in the advertise path.
  step "publishing A's NIP-65 + kind:10050 lists"
  amy_a relay publish-lists >>"$LOG_FILE" 2>&1 || warn "amy relay publish-lists failed"

  step "publishing A's KeyPackage"
  amy_a marmot key-package publish >>"$LOG_FILE" 2>&1 || warn "amy marmot key-package publish failed"
  # Give the relay a breath to ingest the kind:10002 / 10050 / 30443
  # writes and push them out on the discovery subscription so that the
  # first `wn keys check` that follows actually sees them instead of
  # racing the relay's ingest queue.
  sleep 2
}
