# Git and agentic coding: design review, and one model for both

**Date:** 2026-12-13
**Status:** phases 1 to 3 built, and phase 4's AI-key review; F (cross-device) and the open questions wait on the maintainers
**Owning modules:** `commonsUI` (git screens, the port), `codingAgents` / `codingAgentsUI` (sessions,
reviews), `commons` (the item ↔ session index's interface)

## Goal

Make issues, pull requests and agents feel like one product: every issue can have an agent working
on it, every PR can have an agent review, and each side shows the other's state without the user
having to remember which session belongs to which item.

## What is there today

**Git (all three platforms, `commonsUI`):** the dashboard (an inbox of items that need the reader,
plus their repositories), the repository screen (home, code, issues, PRs), and thread cards for
issues and PRs. The cards carry status, triage, CI badges (9842/39842), the review panel (7321
verdicts with inline comments), merge, and checkout helpers.

**Agents (desktop only, `codingAgentsUI`):** Agentic Coding, which holds the sessions list
(Workstreams, then one section per project, then Archived), the New workstream page, the chat (its
PR side panel on wide windows, Changes, Pull requests, Propose), Devices, and the Assistant.

**Bridges that already exist:**

| From → to | How |
|---|---|
| Issue / PR → agent | `WorkWithClaudeButton` on the thread root and `WorkWithClaudeAction` in the repository's top bar open `Route.ClaudeCodeStart` |
| Branch ↔ item | `branch.<name>.nostr-repo`, `nostr-issue`, `nostr-proposal` and `nostr-reviewed` in git config (`GitWorkspace`) |
| PR thread → chat | `ProposalActivity`: reviewers' comments show as an "Address it" banner, filtered to maintainers and follows; merged and closed proposals get banners |
| Chat → PR | Propose publishes a 1618 or 1619 signed by the user, after the build gate and two confirmations |
| NIP-34 repo → workstream | The workstream picker lists cached announcements through an `https` clone URL; their cards offer "Send proposal" |

The pieces for a joined-up flow are mostly built. What is missing is a shared model and the places
in the UI that show it.

## Findings

### 1. "Work on this" opens the old start flow

`WorkWithClaudeButton` goes to `ClaudeCodeStartScreen`. That screen asks for a checkout folder (use
or clone), a branch name, the agent, a permission mode and an editable prompt, and then works in a
worktree of the user's checkout. The workstream redesign (`2026-11-15-coding-agents.md`,
"Workstreams") removed exactly those choices because "starting work had too many choices". So
starting from inside Agentic Coding takes a name and Enter, but starting from an issue takes a
form. The two paths also land in different places: a worktree under `<repo>-worktrees/`, or a
clone under `~/.amethyst/agents/workstreams/`.

Seen in the desktop app (1600×1000, a maintainer's npub, read-only): on someone else's PR, the card
ends with View changes and a lone outlined "Work on this with Claude". It opens a separate tab,
"Agentic Coding start", headed "Start a Claude Code session", whose text promises "a new branch made
from the repository's current main" and "publish them as a proposal". Neither is true for reviewing
another person's PR. The form shows Folder, Use this checkout / Clone here, Branch, four permission
segments and a long editable first message. New workstream in Agentic Coding is a single composer
("What should Claude work on?") with three chips (Add repository, This computer, Auto).

### 2. On a PR, the button is a review that isn't called one

On a PR, `claude_code_prompt_proposal` says: "Read its changes first … then tell me what you think
and wait for me." That is a review. But the button reads "Work on this with Claude", sits between
"Update branch" and the triage bar, and the agent's opinion stays in the chat. Nothing carries it
into the review panel next to it, even though `GitReviewPanel` / `ReviewDialog` already publish a
verdict with inline comments.

### 3. The link only goes one way

- **Git → agent:** the issue or PR does not know that a session exists, so its thread never says
  "an agent is on this" or "it waits for you". `ClaudeCodeService.startFromNostr` always makes a
  new worktree and chat; nothing looks for a session already linked to the item.
  `GitWorkInfo.issueId` is read from the branch config but shown nowhere.
- **Agent → git:** the chat shows its proposal only once it is merged or closed, and never its
  issue. Session rows show the branch or the workstream's GitHub repositories, not the nostr item.
  The workstream PR badge counts GitHub PRs only, so a nostr proposal from a workstream shows
  nothing there.

### 4. Two inboxes and two attention systems

The git dashboard's inbox (unread, involvement, age sections) and the sessions list's "needs you"
marks (spinner, hourglass, check, plus the drawer badge) are two unconnected lists of "things
waiting on me". In the drawer, Git Repositories sits in Feeds and Agentic Coding sits in the
personal section, with different icons (`Code`, `Assistant`). The Assistant uses a third icon
(`AutoAwesome`).

### 5. Two forges in one chat

A workstream chat proposes to GitHub: the side panel, `gh`, "Create PR". A worktree chat on a nostr
repository proposes to NIP-34: the top bar's tonal "Create a PR" / "Update PR", then the Propose
screen. Both say "PR", but the steps behind them (confirmations, build gate, signing) are different.
The panel, which is the better design, exists only for workstreams.

### 6. Wording still says Claude

"Work on this with Claude", "Start a Claude Code session" and "Claude works in its own folder" are
shown even when Codex is the picked or only installed agent. The plan's rule is that strings say
"the agent" or the agent's name.

### 7. Smaller issues

- The issue prompt says "Don't push or publish anything", but the push policy (`PushGuard`, the
  sessions plan's step 3) lets a session push its own branch. Either the prompt or the policy is
  wrong for nostr sessions.
- The PR card's actions come in a mixed order: clone, checkout, changes, update branch, work-on-this,
  triage, review, status/merge. The triage, review and status rows are maintainer actions. The
  agent action belongs either with "Update branch" (if you're the author) or with Review (if you're
  a reviewer), not between them.
- On Android and iOS every agent element hides (`canOpen` returns false), and nothing says an agent
  is working on the item on the user's computer.

## Proposal: the agent is a participant on the item

One idea runs through everything below: **an agent attaches to an item** (an issue or PR) the same
way CI and reviewers do. It has a state, the item shows that state, and the agent's output comes
back as the item's own kinds of output: a proposal for an issue, a review for a PR.

### A. The item ↔ session index

- `AgentItemLinks` in `codingAgents` maps an item id to its sessions and each session's role
  (`WORK` for an issue or your own PR, `REVIEW` for someone else's PR) and live state (working,
  needs you, done, failed). It is built from the branch config keys that already exist, plus a
  `nostr-review` key for review sessions (or the workspace record, for workstreams).
- `commonsUI` reads it through a port, the way `canOpen` works today: a `LocalAgentActivity`
  CompositionLocal with `observe(itemId): StateFlow<AgentItemState?>`. The desktop provides it.
  Android and iOS provide null and draw nothing, until phase 4 below.

### B. The item side (git screens)

- **An "Agent" strip on the thread card**, under the description, in the same visual family as the
  CI badge row. It shows a status mark matching the sessions list, a short line ("Working · 3
  commits", "Waits for you", "Proposed as v2"), and **Open chat**. With no session, it shows one
  primary action:
  - on an issue: **Start agent**;
  - on your own PR: **Continue with agent**;
  - on someone else's PR: **Review with agent**.
- **A list mark:** issue and PR rows (`GitItemListRow`, the dashboard's `InboxRow`) get a small
  agent mark next to the unread dot when a session is linked. The dashboard gets an **Agents** view
  next to its existing three: items with a live session, "needs you" first.
- **The repository top bar:** the `Assistant` icon becomes "Agents (N)", a menu of this
  repository's sessions plus New workstream, replacing a button that always starts a new one.

### C. The agent side (Agentic Coding)

- **Start from an item goes to a workstream.** `Route.ClaudeCodeStart` opens `NewWorkstreamPage`
  inside Agentic Coding with its chips filled in. The repository chip holds the item's repository.
  A new item chip ("⇄ PR: feat(namecoin): …") names what the work is about, and a role chip
  (Work / Review) picks the prompt and the mode (Review is plan mode, with no push). The composer
  starts with the prompt in it. It is one Enter away, and the name comes from the item's title.
  The old worktree start moves into the Where chip ("Use my checkout").
- **An item chip in the chat header** ("◉ Issue: Fix relay reconnect", "⇄ PR: …"), which opens the
  thread. The same chip goes on the session row, in place of the branch.
- **The PR side panel for every chat**, with nostr proposals as rows next to GitHub PRs: a
  proposal's title, its version, its status pill and its CI badge. "Create PR" opens Propose for a
  nostr repository and the existing form for GitHub. The top bar's tonal button goes away.
- **Sections by repository:** sessions linked to an item group under their repository, so a
  repository's work reads as one list of items.

### D. Agent review of PRs

- **A review session** runs read-only: plan mode, no edits, no push (`PushGuard` scope empty).
  It runs in a fresh clone at the PR's tip, or with no clone at all on the in-app diff
  (`GitPullRequestChanges` already loads it from the clone URLs). Its prompt asks for a structured
  answer: a verdict, a summary, and inline comments as `path:line` plus text.
- **Its output is a draft, never a publication:** "Use as my review" opens `ReviewDialog` prefilled
  with the verdict and summary. The inline comments become the reviewer's draft inline comments
  (`GitInlineReview`), which the user edits, removes or keeps. Publishing stays the user's click
  and the user's signature (CONTRIBUTING-WITH-AI.md).
- **Updates:** a 1619 on a reviewed PR marks the review stale, with a "Review the new version"
  button that sends the same session the range between the two revisions (`observePreviousRevision`).
- **Without a computer** (Android and iOS, phase 4), the same review prompt runs on the Assistant's
  `OnlineAgentBackend` over the in-app diff. It's weaker (no build, no tests) but useful, and every
  platform gets it.

### E. Automation: "every issue has an agent"

Starting one on every item by itself costs plan usage and turns anyone's issue text into a prompt.
So it's a per-repository policy, off by default, in the repository's settings (local, not
published):

| Policy | Runs | For whom |
|---|---|---|
| Review new PRs and updates | a review session (D) | PRs to repositories the user maintains, from maintainers, follows, or anyone (choice) |
| Triage new issues | a plan-only session: reproduce, find the code, propose an approach; no commits | issues from maintainers or follows (the `ProposalActivity` trust filter) |
| Work on labeled issues | a full workstream | issues a maintainer labels `agent` (NIP-32, the triage bar already writes labels) |

A small queue in `ClaudeCodeService` runs these with a concurrency cap and the plan-usage meter
(`PlanUsage`) as a budget. Queued and running items show in the dashboard's Agents view. A label
added by a maintainer is a better trigger than "every issue": it's an explicit, signed decision,
and it works from a phone today.

### F. Cross-device (later)

Phone visibility of a desktop agent needs a published state. There are two options, and both need
the maintainer's call on NIP interpretation:

1. **Reuse NIP-34 CI kinds:** a review run as a 39842 progress marker and a 9842 result rooted at the
   PR (`E`), so `GitCiStatusBadge` shows it everywhere at no cost. It stretches what "workflow run"
   means.
2. **Private:** a NIP-44 self-addressed status (or the Buzz channel from
   `cli/plans/2026-07-25-buzz-agent-support-channel.md`), visible only on the user's devices, which
   also allows "Start agent on my computer" from a phone.

Option 2 keeps agent use private by default. Option 1 makes it a public signal.

## Phasing

1. **Connect what exists** (UI only, no new protocol): `AgentItemLinks` plus the port; the Agent strip
   and list marks; the chat header and row chips; the agent-neutral strings in every locale;
   start-from-item becomes a pre-filled workstream; drawer icons and placement unified.
2. **Agent review:** the review role and prompt, the structured output, prefilled `ReviewDialog` and
   inline drafts, and the stale-after-update state.
3. **Policies and queue:** the per-repository settings, the label trigger, the concurrency and
   budget caps, and the dashboard's Agents view with the queue.
4. **Other devices:** the online-backend review on Android and iOS, plus option F1 or F2 once
   decided.

## What was built

- **The index** is `GitAgentActivity` (`commons/…/nip34Git/agents/`), whose desktop actual is
  `GitAgents` (`codingAgents`). It reads the item off each workspace record
  (`AgentWorkspace.item`), so there is no separate `AgentItemLinks` file. Folder sessions from the
  old start screen are not indexed. Other platforms have no activity, and the strip falls back to
  the AI key.
- **Git side:** `GitAgentStrip` on issues, PRs and patches; `GitAgentMark` on list and inbox rows;
  `GitAgentsPanel` on the dashboard (sessions, reviews to sign, the queue); `GitAgentsAction` in the
  repository's top bar, which opens `GitAgentPolicyDialog`. The old "Work on this" button is gone.
- **Agent side:** `Route.ClaudeCodeStart` now opens the new-workstream page, prefilled from the item
  with a role (`role`) whose first message follows a role switch. The chat header shows
  `GitItemChip` and session rows show `GitItemMark`. The old checkout-and-worktree start screen and
  its strings are gone.
- **Review:** a review session gets `ReviewToolServer` (`submit_review`), which stores a draft in
  `GitAgentReviews` and publishes nothing. `GitReviewPanel` shows the draft (stale after a PR
  update) and opens `ReviewDialog` prefilled, with its inline comments to tick. `publishGitReview`
  signs the inline NIP-22 comments and the 7321 together.
- **Policies:** `GitAgentPolicies.decide` is pure and tested. `GitAgents` applies it, runs at most two
  sessions at once, and stops above 80 % of the plan's usage. An automated review or triage runs in
  `DONT_ASK`. Policies live in `AgentPreferences.gitPolicies`, on this computer only.
- **Phones:** "Review with AI" sends the diff to the account's AI key (`GitAiKeyReviewer`) and
  lands a draft the same way. It is diff-only, so the first open question is answered for phones
  only.

## Decisions (2026-12-24)

- **Agent-assisted reviews are not labelled.** A published 7321 says nothing about the agent, until
  a NIP asks for it.
- **No cross-device status for now** (F waits).
- **Both kinds of review stay**, and the app says which is which: an agent here checks the change
  out, builds it and runs its tests; the AI key reads only the diff. The line shows under each
  review button and on the draft it makes.
- **Triage fixes or posts.** A small, plainly right fix is made and committed on the session's
  branch; otherwise nothing changes, and the findings (what is wrong, how big a fix, a plan) go to
  the issue as a draft comment (`submit_triage`) the user edits and posts. A fix goes out as a pull
  request from the session's Propose screen.
- **A review fixes small problems too.** Its fixes are listed on the draft review. The user sends
  them from the session: as a new version of the pull request when they may publish one (its author
  or a maintainer: `GitWorkItem.canUpdate` ties the branch to the pull request), or else as a
  follow-up pull request. Automated reviews and triages run in the workstream's hands-off mode for
  this, like automated work: the branch is the session's own, and nothing leaves it unasked.
