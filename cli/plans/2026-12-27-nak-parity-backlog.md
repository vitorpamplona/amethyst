# nak parity backlog

_2026-12-27. Work items behind [2026-12-27-nak-parity.md](2026-12-27-nak-parity.md)._

215 items. P0: wrong or unsafe today. P1: common in nak use. P2: useful. P3: niche. Effort: S under a day, M a few days, L a week or more, XL several weeks (estimates).

✅ marks what is built. Efforts are estimates from reading the code.

## Index

### P0 (44)

| Item | What changes | Type | Effort | Where |
|---|---|---|---|---|
| `args/strict-parser` | No argument is ever dropped silently: extra words, bare flags, repeats and -x all fail ✅ | bug | L | cli |
| `args/repeatable-lists` | Repeat any list flag (--kind 1 --kind 7, --relay A --relay B) and every value counts ✅ | bug | M | cli |
| `args/tag-filter-values` | Tag filters accept values with commas, and a malformed --tag is an error ✅ | bug | S | cli |
| `args/positional-relays` | Relays can be plain arguments (`amy fetch --kind 1 wss://relay`) and are never ignored ✅ | bug | M | cli |
| `args/global-flags` | A flag's value or text after -- is never taken as --json, --account, -v or --help ✅ | bug | M | cli |
| `args/bad-numbers-and-times` | A garbage --created-at, --since, --kind, --limit or --timeout fails instead of using a default ✅ | bug | M | cli |
| `args/account-dir` | A typo in --account or a failed login no longer creates an empty account that blocks later runs ✅ | bug | S | cli |
| `pipes/text-from-stdin` | Post, reply, quote and file git issues with text piped in or read from a file ✅ | bug | S | cli |
| `pipes/encrypt-exact-text` | encrypt keeps the text exactly, including leading and trailing spaces ✅ | bug | S | cli |
| `pipes/filters-from-json` | Run fetch, subscribe, count and sync from filters piped in as JSON, merged with flags ✅ | bug | M | cli |
| `pipes/event-from-stdin` | Complete, change, re-sign and publish events piped in as JSON ✅ | bug | M | cli, commons |
| `keys-signers/raw-event-no-client-tag` | amy event signs exactly the tags you gave, without a silent client tag ✅ | bug | S | cli |
| `keys-signers/seal-no-client-tag` | Gift-wrap seals carry no client tag, and unwrapped events have an id matching their tags ✅ | bug | S | quartz, cli |
| `keys-signers/auth-opt-out` | Stop amy revealing your key to every relay: --no-auth per run, and saved policy is obeyed ✅ | bug | M | cli, commons |
| `bunker/switch-relays` | Clients of `amy bunker --relay` are no longer told to move to unrelated public relays ✅ | bug | S | commons |
| `query/strict-user-input` | A user argument that only contains an npub is refused, not resolved to the wrong person ✅ | bug | S | cli, quartz |
| `query/filter-values` | Filters accept npub, note, nevent, naddr and NIP-05 in --author, --id and --tag values ✅ | bug | M | commons, cli |
| `query/fetch-code-mode` | `amy fetch CODE...` honours --relay and filter flags, and takes many codes or stdin ✅ | bug | M | cli, commons |
| `query/subscribe-reliability` | `amy subscribe` prints each event once and says when relays refuse or cannot be reached ✅ | bug | M | cli |
| `query/count-failures` | `amy count` fails when no relay answered instead of reporting zero events ✅ | bug | S | cli, quartz |
| `query/encode-validation` | `amy encode` refuses bad authors, kinds, relays and naddr parts, and accepts npub or note codes ✅ | bug | S | cli |
| `serve-admin/relay-probe-named-only` | `amy relay probe URL...` dials only the named relays and needs no key or passphrase ✅ | bug | S | cli |
| `serve-admin/admin-validate-inputs` | admin accepts npub, nprofile, NIP-05, note and nevent, and refuses garbage before sending ✅ | bug | S | cli |
| `http/blossom-many-args` | Blossom upload, download, check and delete handle every argument instead of only the first ✅ | bug | M | cli |
| `http/nsite-publish-all-servers` | nsite publish really uploads the site to every --server it advertises ✅ | bug | M | commons, cli |
| `http/nsite-publish-preflight` | nsite publish shows a plan, refuses hidden files and never ignores a relay or argument ✅ | bug | S | commons, cli |
| `git-sync/state-merge` | `git state` changes only the refs you name instead of dropping every other branch and HEAD ✅ | bug | S | cli, commons |
| `git-sync/init-merge` | Re-running `git init` or `git announce` keeps description, servers, web and maintainers ✅ | bug | M | cli, commons |
| `git-sync/init-reaches-grasp` | `git init --grasp X` and `git announce --grasp X` actually deliver the announcement to X ✅ | bug | S | cli, commons |
| `git-sync/init-skip-bookkeeping-refs` | `git init` no longer publishes nak's private tracking branches as real branches ✅ | bug | S | cli |
| `git-sync/fresh-announcement` | Git verbs read the current announcement from relays, not a stale local copy ✅ | bug | S | cli |
| `git-collab/apply-safe-3way` | `git apply` survives a drifted target and never aborts a `git am` you already had running ✅ | bug | S | cli |
| `git-collab/thread-complete` | `git thread` shows replies to comments and a PR's current tip after updates ✅ | bug | M | cli, commons |
| `git-collab/list-filter-before-limit` | `git issues\|patches\|prs --open` finds older open items, with the same status as the app ✅ | bug | S | cli |
| `git-collab/comment-reply-delivery` | Replies to a comment reach the repository's relays instead of only your outbox ✅ | bug | S | cli |
| `git-collab/relay-flag-honoured` | `git pr`, `pr-update`, `edit` and `merge` publish only where `--relay` says ✅ | bug | S | cli |
| `software-group-social/group-edit-safe-merge` | Editing a group can no longer wipe its metadata after a failed read ✅ | bug | S | cli |
| `software-group-social/group-read-honesty` | Group reads say why they failed instead of reporting an empty or missing group ✅ | bug | M | commons, cli |
| `software-group-social/free-text-args` | Group messages, replies and quotes send every word; put-user keeps every role ✅ | bug | S | cli |
| `software-group-social/reply-emoji` | Custom emoji given to `notes reply --emoji` are written on the reply ✅ | bug | S | commons, cli |
| `software-group-social/listing-merge` | Republishing an app listing keeps co-publishers, zap splits and older platforms ✅ | bug | M | commons, cli |
| `mcp-fs-spell-pakrr/search-correct-results` | `amy search` finds the right person first, honours --limit and accepts a key ✅ | bug | M | cli, commons |
| `packaging/launcher-symlink-locale` | Release amy runs through a symlink and signs non-ASCII text correctly in any locale ✅ | bug | S | cli, geode, release |
| `packaging/release-smoke-and-winarm` | Every published amy build is run before release, and the Windows arm64 zip works ✅ | bug | S | release, cli, geode |

### P1 (87)

| Item | What changes | Type | Effort | Where |
|---|---|---|---|---|
| `args/comma-safe-urls` | Media URLs that contain a comma are no longer cut in two and published broken ✅ | bug | S | cli |
| `args/short-flags` | nak's short flags work on the raw verbs: -k -a -i -t -s -u -l -e -p -d -h -c -r ✅ | bug | M | cli |
| `args/natural-dates` | Every time flag takes '2 days ago', yesterday, 2h, 2024-03-01 or 'December 31 2023' ✅ | missing | M | cli, commons |
| `args/help-stdout` | --help works everywhere, with no account and beside other flags, and prints to stdout ✅ | bug | S | cli |
| `args/verb-table` | Every subcommand has its own --help page with its flags, defaults and short names | partial | L | cli |
| `pipes/input-reader` | Any list verb reads many inputs, from arguments or stdin, with one batch rule ✅ | missing | M | cli |
| `pipes/jsonl-output` | Print bare events, one per line, so amy commands chain into each other ✅ | partial | S | cli |
| `pipes/fetch-incremental` | fetch streams each event as it arrives, for any limit, to stdout or a file ✅ | partial | M | cli |
| `pipes/filter-match` | Filter a file or pipe of events locally and print the ones that match ✅ | missing | S | cli |
| `pipes/publish-many` | Publish a stream of events to many relays, live, as each one arrives ✅ | partial | M | cli |
| `pipes/verify-stream` | Check a whole file of events in one run and fail when any is invalid ✅ | partial | S | cli |
| `pipes/decode-encode-many` | decode and encode take many values as arguments or stdin lines ✅ | missing | S | cli |
| `pipes/encode-from-json` | encode turns an event or pointer JSON into the right nevent, naddr or nprofile ✅ | missing | M | quartz, cli |
| `pipes/sigpipe` | Streaming commands stop when the reader of their output goes away ✅ | bug | S | cli |
| `keys-signers/per-call-key` | Sign any command with a one-off key: --sec or an environment variable, nothing saved ✅ | missing | M | cli |
| `keys-signers/secret-prompts` | Type keys and passwords at a hidden prompt, or read them from a file, even in a pipe ✅ | partial | S | cli |
| `keys-signers/pre-auth` | Log in to a relay before the first query with --pre-auth, so results are not cut short ✅ | partial | M | quartz, cli |
| `keys-signers/negentropy-auth-retry` | amy sync works against relays that require login | bug | M | quartz, geode |
| `keys-signers/key-tools` | Fix key validate and add key expand, --logn, compressed keys, key export and batch input ✅ | partial | M | quartz, cli |
| `keys-signers/gift-input-and-verify` | Gift wrap any unsigned event as yourself; unwrap fails on a forged seal; encrypt keeps spaces ✅ | partial | M | quartz, cli |
| `bunker/relays-exclusive` | `amy bunker RELAY...` listens on and advertises exactly the relays you give it ✅ | bug | S | commons, cli |
| `bunker/state-saved-before-uri` | The bunker address and secret survive a Ctrl-C right after they are printed ✅ | bug | S | cli |
| `bunker/relay-readiness` | `amy bunker` reports each relay's connection and fails when none can be reached ✅ | partial | S | cli |
| `bunker/offer-race` | `amy login --nostrconnect` no longer misses a signer that answers immediately ✅ | bug | S | commons, cli |
| `bunker/control-socket` | `amy bunker connect URI` hands the offer to the bunker already running and returns at once ✅ | partial | M | cli |
| `bunker/clients` | List the apps paired with your bunker and revoke one ✅ | missing | S | commons, cli |
| `bunker/one-time-secret` | Single-use pairing secrets, and a verb to change the bunker's secret or address ✅ | missing | M | commons, cli |
| `bunker/authorized-clients` | Pre-authorize client keys and accept several secrets at once ✅ | missing | S | commons, cli |
| `bunker/auth-relay` | Use a bunker whose relay requires login, instead of timing out or hanging ✅ | missing | M | commons, cli |
| `bunker/per-call-and-ephemeral` | Sign through a bunker URL, or host a bunker for any key, without saving an account ✅ | missing | M | cli, commons |
| `query/relay-to-relay-sync` | `amy sync RELAY_A RELAY_B [filter]` copies what each relay lacks, storing nothing locally | partial | L | quartz, cli |
| `query/outbox-routing` | `--outbox` reads each author from their own write relays, or tagged people from their inboxes | missing | L | commons, cli |
| `query/refresh-relay-lists` | An old cached relay list is refreshed, and `amy fetch --refresh` forces it ✅ | partial | S | commons, cli |
| `query/profile-finds-outbox` | `amy profile show` finds people who publish only to their own relays ✅ | bug | S | commons, cli |
| `query/resolve-with-relays` | A bare domain works as a user everywhere, and relays from nostr.json are used ✅ | partial | S | quartz, cli |
| `serve-admin/serve-no-account` | `amy serve` starts on a fresh machine with no account or passphrase ✅ | partial | S | cli |
| `serve-admin/serve-addresses` | AUTH and admin work whichever local address the client dials, including --port 0 ✅ | bug | M | cli, geode, quartz |
| `serve-admin/serve-auth-challenge` | Protected (NIP-70) events can be published to `amy serve`, which now sends an AUTH challenge ✅ | bug | S | cli, geode |
| `serve-admin/serve-auth-flag` | `amy serve --auth` refuses reads and writes until any key authenticates ✅ | partial | S | cli, geode |
| `serve-admin/serve-preload-events` | `amy serve --events FILE\|-` starts the relay with events already loaded ✅ | partial | S | cli |
| `serve-admin/serve-blossom` | `amy serve --blossom` runs a Blossom media server beside the relay | missing | L | cli, geode |
| `serve-admin/admin-wire-compat` | Role edits, unblock reasons and relay replies work correctly with khatru relays ✅ | bug | S | quartz, commons, cli |
| `serve-admin/relay-info-raw-many` | `relay info` prints the relay's full document, for many relays, from arguments or stdin ✅ | bug | S | cli |
| `http/blossom-list-json` | blossom list prints its blobs as JSON instead of failing when the list is not empty ✅ | bug | S | cli |
| `http/server-url` | Give a Blossom server as a bare hostname, and get an error for an invalid one | partial | S | quartz, commons, cli |
| `http/blossom-stdio` | Pipe a blob into blossom upload and out of blossom download ✅ | missing | S | cli |
| `http/blossom-mirror-pipe` | Copy a whole account between Blossom servers with list \| mirror ✅ | missing | M | commons, cli |
| `http/blossom-multi-server-upload` | Upload a file to several named Blossom servers in one command ✅ | partial | S | commons, cli |
| `http/blossom-status-and-auth` | Blossom verbs say why a server refused, sign reads when asked to, and list needs no key ✅ | partial | M | commons, cli |
| `http/upload-false-failure` | An upload to a server with private reads is no longer reported as failed ✅ | bug | M | commons, cli |
| `http/nsite-download` | Save every file of a published nsite into a directory ✅ | missing | M | commons, cli |
| `http/nsite-discovery` | nsite fetch, serve and list find sites on the author's own relays and Blossom servers ✅ | partial | S | cli |
| `http/curl` | Run curl with a NIP-98 signature, or just print the header ✅ | missing | M | cli |
| `http/proxy-env` | amy honours HTTPS_PROXY, HTTP_PROXY, ALL_PROXY and NO_PROXY, including SOCKS ✅ | missing | M | cli |
| `http/system-ca` | amy trusts the system's certificate store and SSL_CERT_FILE / SSL_CERT_DIR ✅ | missing | M | cli, release |
| `git-sync/local-git-runner` | Shared, safe helper to run local git, for every working-copy verb ✅ | missing | M | commons, cli |
| `git-sync/repo-address` | Name a repo by nostr:// URL, npub/id or name@domain/id, and find it on its own relays ✅ | partial | M | quartz, cli |
| `git-sync/checkout-context` | Run git verbs inside a checkout without naming the repository ✅ | missing | M | cli, commons |
| `git-sync/fetch` | `amy git fetch` updates a checkout from every GRASP server and records the signed branch tips ✅ | missing | M | cli, commons |
| `git-sync/clone` | `amy git clone REPO [DIR]` clones a Nostr repo and checks it against the maintainers' signature ✅ | missing | M | cli, commons |
| `git-sync/push` | `amy git push` signs the new branch tip and pushes it to every GRASP server | missing | L | quartz, commons, cli |
| `git-sync/pull` | `amy git pull` merges or rebases onto the commit the maintainers signed ✅ | missing | S | cli, commons |
| `git-sync/read-refs` | Browse, cat and log accept short tag names, annotated tags and commit hashes in --ref | bug | S | quartz, cli |
| `git-sync/cat-raw-download` | Pipe a repo file's exact bytes to stdout, or download it under its own name ✅ | partial | S | cli |
| `git-collab/pr-from-checkout` | Open or update a pull request straight from an unpushed local branch | missing | L | cli, commons |
| `git-collab/pr-checkout` | Fetch a pull request's current tip into your checkout, as a ref or a branch | missing | M | cli, commons |
| `git-collab/id-prefix` | Name an issue, patch or PR by a short id prefix ✅ | missing | M | cli |
| `software-group-social/release-event-fixes` | Release events carry correct repository, platforms, SDK tags, image URLs and dry-run URLs ✅ | bug | S | commons, cli |
| `software-group-social/group-info-fields` | Group info works with no account and shows all settings and people's names ✅ | partial | M | cli |
| `software-group-social/group-addresses` | Use one address (wisp.chat/rootstock, naddr or relay'id) with every group command ✅ | partial | M | quartz, cli |
| `software-group-social/thread-title` | `notes thread` and `notes show` display a forum topic's title ✅ | bug | S | commons |
| `software-group-social/podcast-read-fixes` | `podcast list` always shows the show title and reads the show's own relays ✅ | bug | S | commons, cli |
| `mcp-fs-spell-pakrr/mcp-server` | Run `amy mcp` so Claude, Goose, Codex and other MCP clients can use Nostr ✅ | missing | M | cli, commons |
| `mcp-fs-spell-pakrr/kind-names` | Look up kinds by their spec names, including the 52 kinds amy does not know | partial | M | quartz, cli |
| `mcp-fs-spell-pakrr/kind-names-in-flags` | Use kind names in every --kind flag: `amy fetch --kind reaction` ✅ | missing | S | cli |
| `mcp-fs-spell-pakrr/validate` | Check events against the registry of kinds with `amy validate` | missing | L | quartz, commons, cli |
| `mcp-fs-spell-pakrr/nip-verb` | `amy nip` rejects bad numbers, lists NIPs as data and opens one in the browser ✅ | bug | S | cli |
| `packaging/clean-jvm-stderr` | stderr holds only amy's own messages, without JVM warnings ✅ | bug | S | cli, release |
| `packaging/fs-store-fallback` | amy works on macOS Intel and other machines that have no bundled SQLite library ✅ | partial | M | cli, release |
| `packaging/linux-package-path` | `amy` is on PATH after installing the .deb or .rpm ✅ | bug | S | cli, release |
| `packaging/startup-aot-cache` | Signing commands start in about 0.4 s instead of 0.9 s in the Linux release builds ✅ | partial | M | cli, geode, release |
| `packaging/install-script` | Install the latest amy with one curl command on Linux and macOS ✅ | missing | S | cli, release |
| `packaging/docs-refresh` | README, ROADMAP and packaging docs say what amy really ships and what nak really has ✅ | bug | S | cli, release |
| `event/pow` | `amy event --pow BITS` mines, signs and publishes an event of any kind in one call ✅ | partial | S | cli |
| `event/tag-flags` | Add tags to `amy event` with --tag, -e, -p, -d, -h and -a, decoding npub, nevent and naddr ✅ | partial | M | cli, commons |
| `event/publish-to-inboxes` | `--outbox` on event and publish also reaches the author's and tagged people's own relays ✅ | partial | M | cli, commons |
| `event/dead-relay-fails-fast` | Publishing no longer waits 21 seconds for a relay that is down, and says why it failed | bug | M | quartz, cli, release |

### P2 (60)

| Item | What changes | Type | Effort | Where |
|---|---|---|---|---|
| `args/suggestions` | A mistyped command or flag suggests the closest one ✅ | partial | S | cli |
| `args/completion-man-version` | `amy completion bash\|zsh\|fish`, a man page and `amy --version` | missing | M | cli, release |
| `pipes/jq` | Filter and reshape events with built-in --jq and --jq-raw, no jq installed | missing | M | cli, new-dependency |
| `pipes/bare-field` | Print one result field bare, ready for $(...) or the next command ✅ | partial | S | cli |
| `pipes/event-references` | Get nevent or naddr codes, with the relay each event came from ✅ | missing | S | cli |
| `pipes/only-missing-ids-only` | Compare relays with a JSONL file and print only the missing events, or only ids ✅ | partial | M | cli |
| `keys-signers/throwaway-and-machine-key` | Use amy with no setup: opt-in ephemeral or per-machine key, and AUTH without an account ✅ | missing | S | cli |
| `keys-signers/gift-decoupled` | Send and open gift wraps that use separate encryption keys (NIP-4E) | missing | L | quartz, commons, cli |
| `keys-signers/confirm-or-dry-run` | See the signed event and target relays before anything is published ✅ | missing | S | cli |
| `bunker/client-relay-fallback` | A bunker account keeps working when the signer moves it to relays it cannot reach ✅ | bug | S | quartz, cli, commons |
| `bunker/login-secret-not-burned` | A failed key save no longer uses up a single-use bunker address ✅ | bug | S | cli |
| `bunker/qrcode` | Show the bunker address or login offer as a QR code in the terminal ✅ | missing | S | commons, cli |
| `bunker/request-log` | See which app asked the bunker for what, and whether it was signed ✅ | partial | M | cli, commons, quartz |
| `bunker/no-unsupported-warnings` | The bunker's log is no longer buried under '[Event Not Supported]' dumps ✅ | bug | S | commons |
| `bunker/client-key` | Choose, reuse and see the client key amy uses towards a bunker ✅ | missing | S | cli |
| `query/relay-hints-db` | amy remembers where an author's events were seen and uses it when their relay list is missing | partial | L | commons, cli |
| `query/profile-outbox-batch` | `amy profile show` and `amy outbox` take many users and give a full summary ✅ | partial | M | commons, cli |
| `query/petnames` | Name people by follow-list paths such as ~erin/david wherever a user is accepted ✅ | missing | M | quartz, commons, cli |
| `query/count-hll` | `amy count` gives one deduplicated estimate across relays when they support it ✅ | missing | S | cli |
| `query/encode-outbox-hints` | `amy encode ... --outbox` adds the author's write relays as hints ✅ | missing | S | cli |
| `query/decode-nip05` | `amy decode name@domain` prints the pubkey and relays ✅ | missing | S | cli |
| `query/connection-diagnostics` | See every relay message with --trace-relays, and set the connect timeout ✅ | missing | S | cli |
| `serve-admin/serve-request-log` | `amy serve --log` shows each request, event, sign-in and live counters ✅ | missing | M | cli, geode |
| `serve-admin/serve-grasp-conformance` | `amy serve --grasp` advertises itself, works from browsers and checks pull-request refs ✅ | partial | M | cli, geode |
| `serve-admin/admin-new-methods` | admin gains stats, grant-admin, revoke-admin, assign-method, unassign-method and a raw `call` ✅ | missing | S | cli, quartz |
| `serve-admin/admin-multi-relay-dry-run` | admin applies one call to several relays, and --dry-run prints the request without a key ✅ | missing | S | cli |
| `serve-admin/nip11-lenient-numbers` | One oversized number no longer makes amy and the app lose a relay's whole NIP-11 document | bug | S | quartz |
| `serve-admin/relay-nip66-event` | `relay probe URL --checks open,read,write,nip11\|all` prints an unsigned NIP-66 event per relay ✅ | partial | M | quartz, cli |
| `http/nsite-publish-options` | nsite publish: default servers, extra tags, outbox plus relays, and the site's address ✅ | missing | S | cli |
| `http/nsite-site-pointers` | Open an nsite by naddr, nevent, base36 label or gateway URL | partial | M | quartz, commons, cli |
| `git-sync/status` | `amy git status` shows, per server, whether the announcement and pushed branches are current ✅ | missing | M | commons, cli |
| `git-sync/sync` | `amy git sync` repairs GRASP servers that hold an old or missing announcement or state ✅ | missing | M | cli, commons |
| `git-sync/read-signed-head` | Browse, cat and log follow the signed default branch and can read your private repos ✅ | partial | S | cli |
| `git-sync/init-default-grasp` | `git init` picks your GRASP servers when you name none, and says which it used ✅ | partial | S | cli |
| `git-sync/e2e-and-docs` | Working-copy verbs are tested end to end, and the docs stop saying push is out of scope ✅ | missing | M | cli |
| `git-collab/merge-local` | Merge a pull request into your local branch, with or without a key | partial | M | cli, commons |
| `git-collab/apply-and-mark` | `git apply` reports the new commits and can mark the patch applied ✅ | missing | S | cli |
| `git-collab/patch-from-commit` | Send commits as patches from the checkout, checked first and sent byte for byte | partial | M | cli, commons |
| `git-collab/status-authority` | `git close\|open\|draft\|applied` refuse when nobody would honour the status ✅ | partial | S | cli |
| `git-collab/list-details` | Lists show author names, current titles and the commit that applied each item ✅ | partial | S | cli, commons |
| `git-collab/dry-run` | `--dry-run` shows the event and target relays before any git write | partial | M | cli, commons |
| `software-group-social/software-publish` | Publish any Android app's release from a zapstore.yaml, an APK path or URL, and flags | missing | L | commons, cli |
| `software-group-social/software-list` | List an author's or relay's apps, and an app's releases with their download files ✅ | missing | M | commons, cli |
| `software-group-social/group-edit-flags` | Change a group's restricted, hidden, livekit, supported kinds and children settings ✅ | missing | M | commons, cli |
| `software-group-social/group-chosen-id` | Create a group with an id you choose ✅ | missing | S | cli |
| `software-group-social/group-forum` | List, read, create and comment on group forum topics ✅ | missing | M | commons, cli |
| `software-group-social/group-chat-follow` | Follow a group's chat live, in order, with author names ✅ | partial | M | cli |
| `software-group-social/podcast-discovery` | Find shows by their human author, for several people at once, with roles and show notes ✅ | partial | M | commons, cli |
| `software-group-social/note-composer-flags` | Add extra tags, a date, a mentioned user, or force comment/reply when posting a note ✅ | missing | M | commons, cli |
| `software-group-social/note-output-preview` | Posting returns the full signed event and nevent, and can be previewed first ✅ | partial | S | cli |
| `software-group-social/reference-linking` | Codes next to punctuation, like (npub1...), become real mentions ✅ | partial | M | commons |
| `mcp-fs-spell-pakrr/search-author-relays` | Search one author's posts on that author's own searchable relays ✅ | partial | S | cli, commons |
| `mcp-fs-spell-pakrr/kind-schema` | See what tags and content a kind needs with `amy kind N` | partial | S | cli |
| `mcp-fs-spell-pakrr/spell-run` | Run a saved query published on Nostr with `amy spell run` | missing | L | quartz, commons, cli |
| `mcp-fs-spell-pakrr/spell-create` | Turn any filter into a shareable spell | missing | S | quartz, commons, cli |
| `mcp-fs-spell-pakrr/pakrr-gateways` | Read and announce write relays through pakrr gateways: `amy pakrr resolve\|publish` | missing | L | quartz, commons, cli |
| `packaging/native-missing-error` | An unsupported platform gives one clear error line instead of a Java stack trace ✅ | bug | S | cli |
| `packaging/pure-kotlin-crypto-fallback` | The jvm tarball signs on Termux, Alpine, FreeBSD and riscv64 | missing | L | quartz, cli, release |
| `config/data-dir` | Keep all of amy's state in a folder you choose with --data-dir or AMY_HOME ✅ | partial | S | cli |
| `config/run-without-writable-home` | Relay reads and publishes work when the home folder is read-only or missing ✅ | missing | S | cli |

### P3 (24)

| Item | What changes | Type | Effort | Where |
|---|---|---|---|---|
| `pipes/wire-envelopes` | Print ready-to-paste EVENT, REQ and COUNT websocket messages ✅ | missing | S | cli |
| `pipes/quiet` | Silence notices with --quiet, or all output with --quiet twice ✅ | missing | S | cli |
| `keys-signers/musig2` | Co-sign one event with several people (MuSig2), and combine public keys | missing | L | quartz, cli |
| `keys-signers/dekey` | Create, rotate and share a separate encryption key between devices with amy dekey | missing | L | commons, cli |
| `keys-signers/nip07` | Sign with a browser extension (NIP-07) from the command line ✅ | missing | M | commons, cli |
| `query/web-address` | `amy fetch example.com/post` opens Nostr web addresses | missing | M | quartz, cli |
| `query/fetch-options` | fetch gains a pause between pages, a per-relay limit and unverified output | missing | S | quartz, cli |
| `serve-admin/serve-ephemeral-listeners` | The relay tells a sender whether anyone received an ephemeral event | missing | M | quartz, geode, cli |
| `http/stream-large-blobs` | Download blobs of any size without holding them in memory ✅ | partial | S | commons, cli |
| `git-sync/log-all` | `git log --all` prints the whole history, and the default says when it was cut ✅ | partial | S | cli |
| `git-collab/patch-to-ref` | Save an applied patch as a ref without touching your branch or files | missing | S | cli, commons |
| `git-collab/editor` | Write issues, PRs, patches and replies in your $EDITOR with `--edit` | missing | M | cli, commons |
| `software-group-social/apk-label` | An app without a name in the yaml is listed under its own APK label | missing | M | commons |
| `software-group-social/software-init` | Create or update a zapstore.yaml from an APK, the published listing and flags | missing | M | commons, cli |
| `software-group-social/group-livekit` | Get a group's LiveKit audio/video server, token and join link ✅ | missing | S | commons, cli |
| `software-group-social/podcast-play` | Play a podcast's latest episode, or a chosen one, in mpv, vlc or ffplay ✅ | missing | M | commons, cli |
| `software-group-social/editor-compose` | Write a forum topic, comment or note in your own editor with --edit ✅ | missing | M | commons, cli |
| `mcp-fs-spell-pakrr/spell-history` | List recent spells and re-run one by name | missing | S | cli |
| `mcp-fs-spell-pakrr/nip-render` | Read NIPs formatted for the terminal ✅ | partial | S | cli |
| `mcp-fs-spell-pakrr/pakrr-dht` | Use pakrr without a gateway, directly over its DHT | missing | L | quartz, cli |
| `mcp-fs-spell-pakrr/fs-read` | Browse Nostr as files by mounting it with `amy fs` | missing | XL | cli, commons, new-dependency |
| `mcp-fs-spell-pakrr/fs-write` | Post notes and edit articles or wiki pages by saving files in the mount | missing | L | cli, commons |
| `packaging/docker-and-channels` | Install amy from Docker, AUR, Nix and Scoop | missing | M | cli, release |
| `social/thread-parent-ids-once` | `notes thread` lists each parent of a comment once instead of repeating it ✅ | bug | S | commons |

## Decisions for the maintainer

- **What does a bare date mean in --until (for example --until 2024-03-01)?** Options: A: end of that local day, inclusive, as amy search and the app's search already do. B: 00:00 of that day, as nak does (checked by running nak). Recommended: A. It matches what `amy search note until:` and the app do and what most people mean. Document the one-day difference from nak; a date-time gives the exact instant.
- **On the raw query verbs and event, should `-h VALUE` mean the h (group) tag, as in nak?** Options: A: `-h VALUE` is the h tag and `-h` alone is help, on those verbs only. B: -h is always help, and the group tag needs --tag h=ID. Recommended: A. nak commands for groups then paste unchanged, and `amy fetch -h` still prints help.
- **Should silently ignored input become exit 2 in one release for all verbs, or start as a warning?** Options: A: fail everywhere at once, listed in the release notes. B: print a stderr warning for one release, then fail. Recommended: A. Each affected call already does something other than what was typed (publishes truncated text, queries every author, signs with the wrong date), and exit 2 for bad arguments is the documented contract. Run every cli/tests harness first, since they are the largest known callers.
- **Which engine should back the built-in --jq?** Options: (a) jackson-jq 1.3.0 in cli only: near-complete jq language, permissive licences, about 4.7 MB of jars, but it brings Jackson back into amy's runtime. (b) An in-house jq evaluator on kotlinx JsonElement in commons: no dependency, but it is more work and stays a subset we maintain. (c) No built-in: call an installed jq and document nak's helper functions as a recipe. Recommended: (a), confined to one file and loaded only when --jq is used. It is the only option close to nak's full jq without writing an interpreter. If Jackson must stay out of the repo, take (b). Do not take java-jq: it bundles native libraries and needs JNA and Guava.
- **When should amy read stdin without being told to?** Options: (a) Like nak: whenever stdin is not a terminal. This hangs under agents and CI that keep stdin open, and inside `while read x; do amy ...; done < list` it eats the loop's own list. (b) Only with an explicit `-`. (c) Automatically only when the verb was given nothing else to work on, and `-` otherwise. Recommended: (c). `cat ids \| amy decode` and `echo FILTER \| amy fetch` work as in nak, while calls with arguments never touch stdin. When a verb with other flags leaves piped data unread, print one warning on stderr suggesting `-`.
- **Should amy also read NOSTR_SECRET_KEY, the variable nak uses?** Options: (a) Read only AMY_SECRET_KEY. (b) Read both, always overriding the saved account. (c) AMY_SECRET_KEY overrides the saved account; NOSTR_SECRET_KEY is used only when no account is resolved. Recommended: (c). nak scripts work on a clean machine, and someone who exports the variable for nak does not suddenly publish from a different identity in amy. Print the pubkey used on stderr.
- **With no key and no account, should signing verbs fall back to a machine-derived key as nak does?** Options: (a) Automatic, like nak. (b) Only on request: --sec machine or --sec ephemeral. Recommended: (b). amy has accounts, so a silent fallback could publish under the wrong identity, and a machine-id key is guessable by other local users.
- **Should amy keep answering relay login requests automatically, or require --auth like nak?** Options: (a) Keep automatic, obey the saved policy, add --no-auth. (b) Opt-in per run like nak. (c) Automatic only after the relay refuses a request. Recommended: (a). It matches the apps and keeps existing scripts working. (c) reveals less, but it silently returns fewer results on relays that serve a reduced set before login.
- **May amy create a NIP-4E encryption key (kind 10044) before the Amethyst apps can read messages sent to one?** Options: (a) Hold `dekey create` until the apps read decoupled wraps. (b) Ship it behind --yes with a warning. (c) Ship it freely like nak. Recommended: (a), with read support and `dekey request/status` first. nak addresses wraps to the decoupled key, so the user's DMs from such senders would not appear in the apps. NIP-4E is also still a draft.
- **Can the per-call key be used with commands that keep long-lived local state (Marmot, cordn, Cashu, Concord)?** Options: (a) Refuse with a clear error. (b) Allow with temporary state that is thrown away. (c) Keep state per pubkey. Recommended: (a). Throwing away MLS state or ecash proofs loses groups or money; a saved account is the right path there.
- **Is an opt-in y/N prompt (--confirm) acceptable, given amy's non-interactive contract?** Options: (a) Only --dry-run. (b) --dry-run plus opt-in --confirm. Recommended: (a) first. It gives the same safety to people and scripts, and --confirm can be added later on the same code.
- **Should `amy bunker --relay X` listen only on X, as nak does, although the README documents it as adding to the inbox relays?** Options: A: `--relay` and positional relays replace the inbox relays, with `--with-inbox` for the old behaviour. B: keep `--relay` additive and add `--only-relay`. Recommended: A. Someone who names a private or local relay does not expect the address to be served on public ones, and it matches nak. It changes documented behaviour, so it needs a release note.
- **Should the secret in amy's bunker address be single-use by default, as in nak?** Options: A: keep the reusable stored secret and add `--one-time`. B: single-use by default, with `--secret`/`--authorized-secrets` for reusable ones. Recommended: A for now: scripts that pair two clients with one address, and the same stored secret in the app's signer, would break under B. Reconsider B once `bunker clients`, `forget` and `rotate` exist.
- **When `amy fetch` or `subscribe` gets --author but no --relay, should it ask those authors' own write relays by default? Today it asks the caller's outbox, so people who publish elsewhere come back empty.** Options: A: keep the default and require --outbox, as nak does. B: when authors are given and --relay is not, route to the authors' relays and also ask today's relays. C: keep the default, but print a stderr hint when an author query comes back empty. Recommended: C now, together with --outbox. B gives better answers but changes the results, relays contacted and running time of existing scripts, so make it a separate, announced change once the router has proved itself.
- **Should quartz implement NIP-AD web addresses? AD.md is not in the merged nostr-protocol/nips repo (404 today, and the README does not list it), but nak ships it for fetch and group addresses.** Options: A: implement it now in quartz, following nak's behaviour. B: wait until the NIP is merged. C: put it in commons for now and move it to quartz after the merge. Recommended: C. It gives amy parity without fixing a public quartz API to a draft, and a NIP interpretation needs your approval anyway.
- **Should the standalone geode relay also send an AUTH challenge by default? Its default setup has the same fault as amy serve: it rejects protected (NIP-70) events with auth-required but never sends a challenge.** Options: A) Default optional_auth to true in geode, with a changelog note and a way to turn it off. B) Change only amy serve and leave geode opt-in through --optional-auth. C) Add a lazy challenge in quartz, sent only when a request is refused with auth-required, as nak does. Recommended: A. It is a small change with code that exists today, and without it protected events cannot be published to a default geode relay. C is quieter on the wire but adds a hook to IRelayPolicy, so it can follow later.
- **Should `amy serve --git-root/--grasp` refuse repository announcements that do not list this server, as GRASP-01 requires?** Options: A) Refuse by default, with a flag to accept any repository. B) Accept everything as today and advertise GRASP-01 anyway. C) Accept everything and do not advertise GRASP support. Recommended: A. Advertising GRASP-01 while skipping one of its MUST rules would let clients pass against amy and then fail on real servers. The flag covers ad hoc tests.
- **What should `amy nsite publish` do when the directory contains hidden files such as .env or .git? Today it uploads them to a public server without a word (confirmed by running it). nak uploads them too, but lists every file and asks first.** Options: A: refuse with a hidden_files error listing them, unless --include-hidden is given (/.well-known is always allowed). B: skip them silently or with a warning. C: keep uploading and only warn on stderr. Recommended: A. A leaked secret on a content-addressed public server cannot be taken back, and a refusal keeps amy non-interactive. The cost is that scripts publishing dotfiles on purpose must add one flag.
- **May `git state`, `git init` and `git announce` change their default from replacing the published event to merging into it?** Options: A) Merge by default, with `--replace` for the old result. B) Keep replacing by default and add an opt-in `--merge`. C) Refuse when an event already exists unless --merge or --replace is given. Recommended: A. The current default silently deletes branches, HEAD, maintainers and GRASP servers from a signed event. The JSON keys stay the same, but scripts that relied on full replacement must add --replace, so note it in the release notes.
- **When `git init` names no server and the user has no GRASP list, may amy announce the repository on third-party servers by default?** Options: A) Use relay.ngit.dev and gitnostr.com, say so in the output, and offer --no-grasp (nak also defaults to these two). B) Use only the user's own kind 10317 list; otherwise announce without a server and print a hint. Recommended: A. It matches nak and the app's DEFAULT_GRASP_SERVERS, and without a server the next `git push` has nowhere to go. Choose B if publishing to a host the user never named is not acceptable. **Decided:** neither silently. The user's own list is used by default; without one `git init` stops and offers `--default-grasp`, `--grasp` and `--no-grasp`.
- **May amy open $EDITOR at all? Its contract is non-interactive except for passphrases, while nak composes every issue, PR and reply in an editor.** Options: A: opt-in `--edit` flag only, refused under --json or without a terminal. B: open it automatically when no body is given on a terminal, as nak does. C: never; stdin, --body-file and arguments cover the need. Recommended: A. It gives the same feature without changing any existing call, and the same helper serves the group forum verbs. Amend the contract sentence in the cli docs.
- **Should `git close|open|draft|applied` fail when the signer is neither the item's author nor a confirmed member?** Options: A: fail with `not_authorized` before signing, with --force to publish anyway. B: publish as today, adding `authorized: false` and a stderr warning. Recommended: A. Every client ignores such a status, so today's exit 0 is misleading. It does change an exit code scripts may see, hence the question.
- **After a local merge or apply, should amy publish the 'applied' status automatically, as nak does?** Options: A: only with `--mark-applied`, and print the command to run after pushing. B: automatically, with a flag to skip it. Recommended: A. The status would name commits that nobody can fetch until the branch is pushed, and it lets the merge run without a key.
- **May amy ask questions when the user explicitly passes a flag for it? It is documented as non-interactive, but nak has --confirm on publish, $EDITOR for forum posts and an --interactive software publish.** Options: (a) Allow opt-in only: --confirm, --edit and software publish --interactive, reading /dev/tty, refused under --json or without a terminal. (b) Stay prompt-free: offer --dry-run, stdin/--file and `software init` instead, and record the prompts as a deliberate difference. Recommended: (a). No existing call changes, scripts and agents never see a prompt, and it is the only way to match nak fully. Build --dry-run and stdin first, since they cover scripts either way.
- **Should posting turn a bare domain such as olas.app into https://olas.app, as nak does? The text path is shared with the app's composer.** Options: (a) amy only, behind a builder option the app leaves off. (b) Both amy and the app. (c) Neither: keep the text exactly as typed. Recommended: (a) with an off switch (--raw-text). It matches nak without editing what app users type; words like README.md, whose ending is a real TLD, make a silent rewrite in the app risky.
- **Which library may `amy fs` use for the mount?** Options: (a) jfuse 0.8.1: LGPL-3.0-or-later, Linux x64/arm64, macOS, Windows, needs JDK 25. (b) jnr-fuse 0.5.8: MIT, but no arm64 listed, last release in 2024, and it pulls jnr-posix under EPL/GPL/LGPL. (c) Our own Linux-only FUSE protocol client over JNA (Apache-2.0): no LGPL, more code, no macOS or Windows. (d) A WebDAV loopback server: no new native code and mounts with the macOS and Windows built-in clients, but no symlinks and awkward on Linux. (e) Do not ship fs. Recommended: (a). LGPL is allowed by the repo rule with a call-out, it is the only maintained option on all platforms, and it stays isolated in one verb. If you would rather have no LGPL in the bundle, choose (c) for Linux only.
- **Should notes written into the mount publish by themselves?** Options: nak's default of 30 seconds after the last write, or off until `touch notes/publish` or an explicit --auto-publish-notes. Recommended: Off by default. An editor's autosave can otherwise publish a half-written note, and publishing cannot be undone.
- **May we bundle the registry-of-kinds schema.yaml in amy or quartz?** Options: (a) Download it on first use and cache it. (b) Bundle a copy so validate works offline from the start; the repo has no licence file today, so this needs its owners to add one. Recommended: (a) now, and ask the registry owners to add a licence. Do not commit a copy or generate quartz labels from it until then.
- **Do pakrr (NIP-0A) and spells (kind 777) go into quartz as public API now?** Options: (a) Yes, as ordinary public packages. (b) Yes, but marked experimental with neutral package names. (c) Wait for the specs to merge. NIP-0A.md and A7.md both return 404 on the nips master branch; nak and the registry (for 777) are the only references I found. Recommended: (b). nak parity needs them, but quartz cannot break public API between majors and both formats could still change.
- **May amy sign with the pure-Kotlin secp256k1 code where the native library does not exist? That code is variable-time, so timing could leak a secret key.** Options: (a) Fall back automatically in amy, with a stderr notice. (b) Fall back only when the user sets an environment variable. (c) Never sign with it; support only reading and verifying there. Recommended: (a) for amy only, through a quartz opt-in that is off by default, so Amethyst never falls back silently. amy is a short-lived local process, and the affected platforms cannot run it at all today.
- **Should macOS Intel get its own release build, using the slower file-based event store?** Options: (a) Add the signed x64 build and the file-store fallback. (b) Only add the fallback, so Homebrew's version works on Intel. (c) Drop Intel and say so in the docs. Recommended: (b) first, since it is small and fixes the current crash for Homebrew users. Add (a) if Intel users ask for a direct download.
- **Which package channels will the project own? AUR, Scoop and Nix each need an account, and AUR and Nix also need someone to handle reviews.** Options: (a) Docker and AUR only. (b) Docker, AUR, Scoop and Nix. (c) Keep the recipes in the repo and leave publishing to the community. Recommended: (a). Docker reuses geode's workflow, and AUR matches nak's most-used Linux channel. Keep Scoop and Nix recipes in the repo until someone volunteers to maintain them.


## Licences that need a decision

- `jfuse` 0.8.1 (for `amy fs`): LGPL-3.0-or-later. Allowed by the repo rule with a call-out.
- `jackson-jq` 1.3.0 (for `--jq`): Apache-2.0, but it brings Jackson back into amy.
- `registry-of-kinds` `schema.yaml` (for `amy validate`): the repo has no licence file. Download it at
  run time; do not commit a copy.
