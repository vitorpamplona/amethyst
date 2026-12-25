# Claude Code sessions in the desktop app

Status: second version (2026-11-13): redesigned screens and the NIP-34 workflow. Desktop only.

## Goal

Develop from inside Amethyst, Amethyst itself included: see every Claude Code session on the
computer, continue one or start one, approve its tool calls, and try the result.

## Shape

| Piece | Where | Notes |
|---|---|---|
| CLI client: process, stream-json protocol, permission prompts, session files | `clients/claudeCodeClient/` (new JVM module) | No Amethyst or Nostr deps, so it can move to its own repository. Unofficial: drives the user's `claude`, bundles nothing from Anthropic. |
| Chats that outlive their screen, the session list, git worktrees, running the app from a checkout | `core/commons/src/jvmMain/.../claudecode/` | `ClaudeCodeService.shared` holds the processes; `ClaudeChat` per session; ViewModels thin over it. |
| Screens | `core/commonsUI/src/jvmMain/.../screen/loggedIn/claudecode/` | Registered by `desktopOnlyDestinations()`, which only the desktop app calls; the drawer row (`NavBarItem.CLAUDE_CODE`) hides wherever the route has no screen. |
| Strings | `commonsUI` composeResources, `claude_code_*` | |

Why not the official Agent SDK: it is TypeScript/Python and proprietary ("All rights reserved",
Commercial Terms), so it can't ship in the MIT app. The CLI's stdin/stdout protocol is small; the
client was written from the CLI's flags, the SDK's public type definitions and recorded output, not
from the SDK's code. Someone should still read Anthropic's terms before this is published as its
own library.

Why desktop only: an Android app can't run the CLI. Reaching a computer's sessions from a phone
would go over Nostr (the Buzz agent channel, `apps/cli/plans/2026-07-25-buzz-agent-support-channel.md`).

## Behaviour

- The list merges the CLI's saved sessions with the chats open in the app, newest first, with a
  folder filter and search, and marks sessions another Claude Code has open
  (`~/.claude/sessions/<pid>.json`).
- A saved session shows its history from its file; its process starts on the first message, with
  `--resume`.
- Tool calls read as what they do, not as JSON (`ToolViews`): an edit or a write is a unified diff
  (`LineDiff`, placed at its line in the file) drawn by the git diff view; a command is
  `$ command` and its output; paths are relative to the session's folder. Edits keep their own
  rows; reads, searches and commands fold into one line per run.
- Tool calls that need the user show an approve/deny card with the change itself (the diff of an
  edit, measured against the file as it is; the command); Enter gives the default answer, Esc
  denies, and "don't ask again" sends the CLI's own suggestion back.
- A session another Claude Code holds is read-only here; "Fork into a new session" resumes it with
  `--fork-session`, so the copy gets a session of its own on its first message.
- A chat that waits on an approval or ends its turn while the window is in the background raises
  an OS notification (`ClaudeCodeService.attention`, `NotifKind.AGENT`, on the desktop
  notifications switch), and the drawer counts the chats waiting (`LocalDrawerBadges`).
- The footer shows how full the context is (the last reply's `usage` against the result's
  `contextWindow`), not the cost. Ctrl/Cmd+K jumps between sessions.
- The Changes screen shows what isn't committed (new files included), the whole branch, or one
  commit; a line can be asked about, and the question goes to the chat with the line quoted.
- The session reader keeps the results of calls made together in one turn: the CLI hangs an
  earlier call's result off its call, beside the chain the walk follows.
- A new session can start in a fresh git worktree (`<repo>-worktrees/claude-<time>` on a
  `claude/<time>` branch), so the running app's checkout is untouched.
- In an Amethyst checkout, the chat's play button runs `./gradlew :desktopApp:run` there, output
  in `build/claude-code-run.log`.

## Working through nostr (ngit / gitworkshop)

A session is tied to a NIP-34 repository and, once published, to its proposal, so the work goes
the way an ngit contributor's does and shows up on gitworkshop like any other proposal.

1. **Start from nostr.** "Work on this with Claude" on a repository (top bar), an issue or a
   proposal (thread root, `WorkWithClaudeButton`) opens `Route.ClaudeCodeStart`. It finds the
   user's checkout (remembered in `claude-code-checkouts.json` in the app data folder, or found by
   a `nostr://` remote or clone URL among the folders sessions ran in) or clones it, fetches the
   maintainers' main into `refs/remotes/nostr/<main>`, and makes a worktree on `pr/feat/<slug>`
   (or on the proposal's tip, fetched from `refs/nostr/*`, to continue a proposal). The issue or
   proposal becomes the first message.
2. **Links live in git.** `branch.<name>.nostr-repo`, `nostr-issue`, `nostr-proposal` and
   `amethyst-base` in the branch's config (`GitWorkspace`), so the next session on the branch, or
   any checkout of it, knows what it is.
3. **The agent pushes branches, never merges by command.** As on Claude Code on the web, a session on a
   nostr repository or in a workstream may push its branch and open a PR (or a proposal with
   `ngit send`) when asked. What it may push is fixed at the session's first start
   (`PushGuard.capture`) and kept by session id in the agent preferences, so a resume, crash or
   restart reuses it (`PushGuard.scopeFor`): the remotes' URLs, its own branches (the
   workstream's, or the branch it starts on when no remote has it yet; one a remote already had
   only moves forward) and the default branches. A session once guarded stays guarded. A
   pre-push guard passed as a git config hook, its whole script in the hook's command so there
   is no file to rewrite (`PushGuard.environment`; the git it was checked with goes first on the
   session's PATH), lets through only those URLs, never a `nostr://` remote (that push signs and
   publishes repository state), the session's branches (force included), and new
   `agent/…` / `claude/…` branches forward only; no tags, deletions or default branch. Each shell
   command is also checked before it runs (`SessionCommandGuard`, a PreToolUse hook for Claude
   Code in every permission mode, the approval path for Codex): merging, closing, approving or
   retargeting a PR or proposal, `gh api` writes, repository edits, releases, repository state,
   and turning the push guard off (`GIT_CONFIG_*`, `-c hook.…`, `--no-verify`) are refused, with
   the common prefixes also `--disallowedTools` (`ClaudeChat.NO_MERGING`): CONTRIBUTING-WITH-AI.md.
   `ngit send`, `amy git pr` and `amy post` stay allowed, and sign with the user's key.
   **Limit:** both run in the agent's own shell and read what it types, so they prevent
   accidents, not a determined agent: a script it writes, a program of its own or the user's
   token used directly gets past them. Claude Code also rebuilds PATH from the user's shell
   profile, so an older git (before 2.54, no config hooks) that the profile puts first would push
   unguarded. Pushes are not put to the user for approval: that would
   undo the point (pushing as on the web) and a script gets past a prompt just as well.
   **Merging on the user's yes** (`MergeToolServer`, every coding chat): asked to merge, the agent
   calls `merge_pull_request` with a GitHub link or a Nostr proposal's id. The app looks it up,
   shows a card in the chat (`ClaudeChat.confirm`) and merges only after the user allows it. The
   app asks, not the CLI, so it holds in every permission mode, a container's bypass included.
   GitHub merges go through the user's `gh`, pinned to the commit on the card
   (`GitHubMerger`). Nostr ones are the app's own `GitMerger`, with no `ngit` (`NostrMerger`):
   `GitMergeLoader` reads the proposal and its repository from the relays, and reads them again
   after the yes, so a tip or branch that moved meanwhile is refused instead of undone.
   **The other changes, the same way** (`RepositoryToolServer`): closing, reviewing or retargeting
   a pull request, running CI, releases, tags, deleting a branch, creating, forking or syncing a
   repository, and a Nostr repository's announcement and state. `GitHubActions` runs the user's
   `gh`; `NostrActions` signs with the account and moves refs with `GitRepositoryRefs` (a new
   state first, since a GRASP server takes a push only when the state agrees; signed back when no
   server took it). Each reads what its card shows and checks it again after the yes. Never
   offered: deleting or moving a default branch, secrets, and renaming, archiving or deleting a
   repository. `add_repository` asks with the same card. The refused commands name the tool.
   Codex in a container gets none of the app's tools.
4. **Changes** (`Route.ClaudeCodeChanges`): commits ahead of the base and the diff, uncommitted
   work included, through the git dashboard's `GitDiffView`.
5. **Propose** (`Route.ClaudeCodePropose`): title and description (from the commits, or drafted
   by a tool-less one-off `claude -p`), the repository's build gate
   (`PREPUSH_KMP_METADATA=1 .git-hooks/pre-push`, when it has one; cancellable, its whole output in
   `<git dir>/amethyst/claude-code-gate.log` so it never shows as a change), and two confirmations
   (read the diff, tried it by hand). Publishing signs with the account: `GitProposals.
   openPullRequestFromLocal` / `updatePullRequestFromLocal` push the objects read from the
   checkout (`LocalGitObjects`: `git rev-list --objects` + `git cat-file --batch`) to the GRASP
   servers under `refs/nostr/<event id>`, then publish the kind 1618, or a 1619 for a branch that
   already is a proposal. A repository without a GRASP server can't take local commits that way:
   the branch is first pushed to one of the checkout's remotes, with the user's own git login, and
   the proposal points at that clone URL.
6. **Review loop.** While a linked proposal's chat is open its thread loads; reviewers' comments
   show as a banner whose "Address it" sends them to Claude (`ReviewPrompt`: an inline comment
   quotes its lines, ±2, from the commit it names or the merge base for a removed line). The ids
   sent are kept in the branch's config (`nostr-reviewed`). A merged (1631) proposal offers to
   remove the worktree; one with uncommitted files is kept unless the user removes it anyway.
7. **Names.** A session started from an issue or proposal is named after its subject
   (`rename_session` once the CLI reports the session), not after the long first message.

Tested end to end on this machine with `apps/cli/tests/git/git-grasp-e2e.sh --keep` and
`run-headless.sh --local-only`: started from a proposal, cloned, Claude committed, the 1619 named
the commit, merge base and GRASP server, and a comment from another account reached the session.
Then: the gate run, cancelled, read in full and passed; an inline comment sent with its lines; a
new version published, merged in the app, the worktree removed; "Draft with Claude"; "Run this
checkout" on a stand-in checkout; and a proposal to a repository with no GRASP server, its branch
pushed to a plain remote first.

## Images in the chat

The composer's left edge attaches images (the system file chooser); pasting a screenshot or image
files attaches them too, and a text paste goes on as usual. They go as base64 `image` blocks before
the text, the way the Messages API takes them. `ImageInput.fromFile` (claudeCodeClient) checks the
format by its bytes (PNG, JPEG, GIF, WebP) and shrinks one the API would refuse (over ~3.75 MB, or a
side over 8,000 px) to 1,568 px on its longest side, which is what the API scales to anyway. The
user's bubble shows the pictures while their files exist; a saved history only records that an
image was sent, and shows a placeholder.

## Settings assistant

A Claude Code chat whose only tools are Amethyst's settings (Settings › "Settings assistant", or
"Ask the assistant" when a settings search finds nothing; desktop only).

- `core/commons/settings/registry`: `SettingsRegistry` describes each setting once (id, plain
  description for the model, type and options, app or account, its screen, careful or not) with a
  reader and a writer that goes through the same flows and setters the screens use.
  `AmethystSettings` lists them. Keys, the signer, wallets, payment targets and relay lists are left
  out on purpose.
- The tools run inside the app: the CLI's stream-json mode carries MCP over the session's own pipe
  (`sdkMcpServers` in `initialize`, `mcp_message` control requests answered with `mcp_response`), the
  way the Agent SDK runs in-process tools. `clients/claudeCodeClient/mcp` holds `SdkMcpServer` and the
  JSON-RPC dispatcher; `SettingsToolServer` offers `search_settings`, `get_setting`,
  `open_settings_screen` (allowed without asking) and `change_setting` (approved one at a time; the
  approval card shows the setting's before and after, and offers no "always allow").
- The session starts with no built-in tools (`--tools ""`), none of the user's MCP servers
  (`--strict-mcp-config`) and a system prompt for the role, in a folder of its own.
- Verified with a live CLI (`LiveClaudeCodeTest`) and in the desktop app: "everything is too small
  to read" → Text size NORMAL → LARGE, approved with Enter, applied at once.

## Composer, models, editing, subagents

- Slash commands: typing `/` lists the commands the CLI offers in the folder (built-ins, skills,
  plugins), from its `initialize` answer; arrows, Tab or Enter pick one. A new chat learns them
  before its first message by starting the CLI and sending only `initialize` (no session is saved),
  once per folder.
- The model chip under the composer lists the CLI's own models and switches with `set_model`; a
  new process starts with `--model`.
- Edit and ask again: a pencil beside each of the user's messages opens a copy of the session cut
  just before it, with the message in the composer. The copy is `--resume --resume-session-at
  <the message's parent> --fork-session`; the original stays whole. The message is found in the
  saved file by its text (and which repeat of it), not by ids from the live stream: a local
  command's output is saved as a `system` line no live message names.
- Subagents: an Agent call's row counts its steps and opens to what the subagent did, live (by
  `parent_tool_use_id`) and from history (`<session>/subagents/`). A subagent still running in the
  background spins on its row, and the turn the CLI starts on its own when it reports back shows
  as working.
- Images can also be dropped on the chat. Pasted ones go to `amethyst-claude-images` in the temp
  folder; the first paste in a run removes those a day old.
- Publishing through the user's own ngit: when `ngit` is installed and logged in, the Propose
  screen also offers "Publish with ngit as …": `ngit --repo <naddr> --json --defaults send
  <merge-base>..HEAD` (or `--in-reply-to` the branch's proposal for a new version), signed by the
  ngit account. Verified against a local geode relay with a throwaway key.

## Not done

- Claude.ai cloud sessions: the CLI can create one or attach to one by id or URL (`--cloud`), but
  offers no way to list them or read their history, and `--cloud` doesn't take stream-json.
- Dropping files on the chat is untested: this container's X server passes no drag between
  programs at all.
