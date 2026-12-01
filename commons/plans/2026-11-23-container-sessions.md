# Coding agents in a container, like Claude Code on the web

**Date:** 2026-11-23 (revised 2026-11-30: modelled on Claude Code on the web's environments)
**Status:** proposed, not started
**Owning modules:** `agentCore` (how a process is launched), `claudeCodeClient` and `codexClient`
(launch through it), `commons` (environments, containers, the egress and GitHub proxies,
workstreams), `commonsUI` (screens)

## Goal

A workstream can run in a container on this computer that behaves like a Claude Code on the web
session. The user picks an **environment** under the message box, as on claude.ai/code. The
environment is a saved configuration: network access, environment variables and a setup script.
The session then runs in:

- an Ubuntu 24.04 image with the same toolchains as the web's;
- the setup script, run as root before the agent starts and cached afterwards;
- the repository's own SessionStart hooks, which see `CLAUDE_CODE_REMOTE=true` as on the web;
- an egress proxy that enforces the environment's network level;
- a GitHub proxy that pushes with the user's credentials, which never enter the container.

The agent can do anything inside the container and nothing on the host. The test of "like the
web" is Amethyst's own repository. Its `.claude/hooks/session-start.sh` only runs when
`CLAUDE_CODE_REMOTE=true`, and it is written for the web's proxy, TLS inspection CA and JDK paths.
It should run unchanged in a container session, and `./gradlew test` should pass afterwards.

The host stays the default. Containers are offered only when a container runtime is installed.

## What Claude Code on the web does, and what we copy

Read from code.claude.com/docs (`claude-code-on-the-web`, `cloud-environments`) on 2026-11-30.

| On the web | Here |
|---|---|
| An environment is per account: name, network access, environment variables, setup script, network secrets. **Default** has no variables and no script | The same fields, kept in `~/.amethyst/agents/environments.json`. A **Default** environment is created on first use. Secrets come in a later step |
| Picked under the message box until the first message is sent. Its settings can be edited during a session ("Edit cloud environment") | The same selector in New Session and in an empty chat. A chip on a running chat opens the editor |
| Network access: **None**, **Limited** (the default allowlist of package registries, GitHub and cloud SDKs while "Allow package managers" is checked, plus listed domains with `*.` wildcards), **Full**. A new environment starts at Limited | The same three levels, the same default list, the same default. A network change reaches a running session within seconds (the proxy rereads it) |
| GitHub, the Anthropic API and MCP connectors work even at None | GitHub (through our GitHub proxy) and the Anthropic API work at every level. MCP servers are the app's host tools, which run on the host anyway |
| Environment variables in `.env` format, readable by anyone using the environment | The same, passed to the container. Not set while the setup script runs, as on the web |
| Setup script: Bash, run as root on Ubuntu 24.04 before Claude Code launches, on a new session only. It must exit 0; non-zero fails the session. Not run again when a paused VM is restored | The same |
| After the first successful run under ~5 min, the filesystem is snapshotted and reused until the script or the allowed hosts change, or ~7 days pass | `docker commit` after setup gives an image per environment, keyed by the base image, the script and the network settings. It is reused for 7 days |
| SessionStart hooks in the repo's `.claude/settings.json` run after launch, on every session including resumed ones. User-level hooks don't run in the cloud | The same. The CLI inside reads the repo's settings, and the host's `~/.claude` is never mounted |
| `CLAUDE_CODE_REMOTE=true`, `CLAUDE_CODE_REMOTE_SESSION_ID` | Both set. The id is the workstream's (`amethyst_<name>`), not a claude.ai one |
| Ubuntu 24.04 x86_64 with Python, Node 20/21/22, Ruby, PHP, JDK 21 with Maven and Gradle, Go, Rust, GCC, Clang, Docker, PostgreSQL 16, Redis 7, Chrome, git, gh, jq, yq, ripgrep, tmux. A `check-tools` command lists versions | The same list in our Dockerfile, plus the Android SDK. We ship our own `check-tools`. The image is built for the host's architecture (see "Architecture") |
| About 4 vCPUs, 16 GB RAM, 30 GB disk | Defaults of 4 CPUs and 16 GB memory per container, changeable in Settings. Disk is the runtime's |
| The VM pauses after a few minutes idle with files kept. A reclaimed session is restored from its conversation history | The container stops after 15 idle minutes and starts again on the next message. Files stay in the bind mount, and the history stays in the config folder |
| GitHub through a proxy that attaches the credential server-side. It serves only the session's repositories, refuses branch deletion and tag pushes, and refuses GraphQL (so `gh pr` fails, `gh api` REST works) | A GitHub proxy on the host with the user's `gh` login. It serves only the workstream's repositories and applies the push guard's rules (below) |
| `--teleport` pulls a cloud session into the terminal, one way | "Continue on this computer" and "Move to a container", both ways (below). Easy here, because the files and the history are already on this computer |
| A self-hosted environment supplies its own git credentials | Not copied |

## What carries over unchanged

The app talks to an agent only through the process's stdin and stdout. Claude uses stream-json
(`ClaudeCodeConnection`) and Codex uses JSON-RPC (`CodexConnection`), both carried by
`ProcessTransport`. Everything goes through that pipe: approvals, questions, PreToolUse hooks, the
host tools, interrupts, mode and model changes. The host tools include `amethyst-publish`,
`android-device`, the screen tools and the account tools.

So `docker exec -i <container> claude --print …` behaves exactly like `claude --print …` to everything above
the transport. Host tools still run on the host. The device panel's tools drive the host's
emulator for an agent in a container, and `install_app` reads the APK the agent built from the
mounted folder.

## Decisions

### One container per workstream

On the web, a session is one VM with one clone. Here a workstream is the closest match: its
clones and every chat in it share one container. The container is created with the workstream
from the environment's cached image. The first chat starts it, and each chat, resume or fork runs
its agent with `docker exec -i`.

| Event | Container |
|---|---|
| New workstream | `docker run -d` from the environment's image (setup cached) or the base image (setup runs now) |
| 15 minutes with no agent running | Stopped. Files stay; processes such as dev servers end, as on the web |
| A message to a chat in it, or the app opens a chat | Started again. The setup script does **not** run again |
| App quits | Stopped |
| Workstream deleted (by the user or auto-cleanup) | Removed |
| App start | Containers labelled `amethyst.workstream=<name>` that have no workstream are removed |

### Files: the workstream folder, mounted at the same path

`~/.amethyst/agents/workstreams/<name>` is bind-mounted read-write at the same absolute path, and
the agent's working directory is that path. Much of the app assumes the host path:

- sessions are matched by their exact `cwd` (`ClaudeSessionStore`, `ClaudeCodeService.workspaceOf`,
  `AgentWorkspaces.of`);
- `--add-dir` passes host paths;
- the Changes, Pull requests and build gate screens run the host's `git` and `gh` there;
- `request_publish` and the device tools read the clones from the host.

Nothing else of the host is mounted: no home folder, no `~/.ssh`, no `~/.gitconfig`, no Docker
socket. On the web the repository is cloned into the VM. Here the clone stays on the host so the
app's git screens keep working, which brings in "The host still touches the agent's folder" below.

Containers are for workstreams only. Folders picked under Advanced (an existing checkout or a git
worktree) stay on the host. Mounting them would hand the agent the user's own `.git`.

### Claude's history: a config folder per workstream

`CLAUDE_CONFIG_DIR=~/.amethyst/agents/meta/<name>/claude`, mounted at the same path. The CLI writes
the history there, and the host's `ClaudeSessionStore(configDir)` reads it. The backend keeps one
store for the host plus one per container workstream, picked by the session's folder. The
host's `~/.claude` holds the login, user settings and user hooks. It is never mounted, which also
matches the web, where user-level hooks don't run. Codex gets the same with `CODEX_HOME`.

### Login

The web signs in with the user's claude.ai account. On macOS the CLI keeps its login in the
keychain, which a container can't reach. Container sessions get `CLAUDE_CODE_OAUTH_TOKEN`, made
once with `claude setup-token` from Settings and kept in the app's secret store, or
`ANTHROPIC_API_KEY`. The token is visible inside the container. That is the cost of an agent that
calls the API from inside, and it can be revoked.

### Network: an egress proxy with the web's three levels

Containers join an internal network (`docker network create --internal amethyst-agents`) that has
no route out. Their only exits are two proxies, run by the app on the host and reached through a
small forwarder on that network:

- **Egress proxy:** `HTTP_PROXY` / `HTTPS_PROXY`, credentials included in the URL as on the web, so
  hooks written for the web's authenticated proxy (Amethyst's included) configure Gradle and Maven
  as they do there. It reads the environment's level on every connection:
  - **None:** only the Anthropic API, the GitHub proxy, and hosts that secrets are attached to;
  - **Limited:** the default allowlist (copied from the web's list, kept in one file) while
    "Allow package managers" is checked, plus the environment's domains;
  - **Full:** any domain except private, loopback and link-local addresses, so the container can't
    reach the user's LAN or the host's other services.
- **The allowlist works on hostnames:** the `CONNECT` host for HTTPS, the `Host` header for HTTP.
  This needs no TLS interception. Traffic that ignores the proxy has nowhere to go.
- **TLS inspection (later, with secrets):** attaching a secret to requests needs the proxy to read
  HTTPS. That step adds a CA made per installation and installed in the image's trust store, as the
  web's TLS inspection CA is. Hooks written for the web already import system CAs into the JVM
  trust stores.

The proxy is written in Kotlin in `commons`, about 300 lines of `CONNECT` and forward handling. A
new dependency would need a licence check under the repo's rules.

### GitHub: a proxy that holds the credential

On the web, git goes through a GitHub proxy that attaches the credential server-side. Here the
**GitHub proxy** runs on the host:

- In the container, git's config rewrites `https://github.com/` to the proxy
  (`url.<proxy>/github/.insteadOf`). The proxy speaks git's smart HTTP and forwards to GitHub with
  the user's `gh auth token`. `GH_TOKEN` is set to a placeholder, as on the web, and `gh`'s host is
  pointed at the proxy for REST calls.
- It serves only the workstream's repositories (and the user's fork of them). Anything else gets
  403 "GitHub access to … is not enabled for this workstream", in the web's wording.
- For pushes it parses the ref updates in the receive-pack request and applies `PushGuard`'s rules,
  taken out of the shell script into Kotlin: no deletions, no tags, nothing to a protected branch.
  The session's own branches can be updated at will, other branches only forward, and new
  `agent/…` or `claude/…` branches can be made. These are the rules the host's push guard applies
  today, so pushing behaves the same on the host and in a container.
- It refuses GraphQL (`gh pr` fails) and allows REST, as on the web. Pull requests stay the
  user's step: `request_publish`, then the Pull requests screen.
- The proxy logs every push to the workstream's meta, and the Pull requests screen shows it.

The host's push guard environment and its git-first PATH are not passed to container sessions.
The GitHub proxy guards pushes there instead, and the container never holds a credential.

### The image

The web's image is not published, so we build our own match:

- **Base:** Ubuntu 24.04 with the web's toolchain list above. Node lives in `/opt/node20`, `/opt/node21`
  and `/opt/node22` with 22 on PATH, and Chrome for Testing is at `/usr/bin/google-chrome` with
  `CHROME_PATH` set.
- **Additions:** the Android command-line tools and SDK, `claude`, `codex` and our `check-tools`.
- **Users:** setup runs as root. The agent runs as `agent` with passwordless `sudo`, using the host
  user's uid on Linux so the files it writes are the user's.
- **Build:** the Dockerfile ships in the app's resources and is built on this computer on first use,
  tagged `amethyst-agent:<hash>`. Settings has a "Rebuild image" button that picks up new CLI
  versions. Nothing needs a registry; a prebuilt GHCR image can come later. On the web the base
  image can't be replaced. We don't offer that either at first.

**Architecture.** The web is x86_64. On Apple Silicon an amd64 image runs under emulation, slowly
enough to make Gradle painful. The image is built for the host's architecture, and the
environment editor has an "x86_64 (like the web, slower here)" switch. Hooks that hardcode amd64
paths need a look. For example, Amethyst's `session-start.sh` lists
`/usr/lib/jvm/java-21-openjdk-amd64`. A symlink under that name in the arm64 image keeps such
hooks working.

**Windows.** The app now supports Windows (`BuildGate.bash`). A `C:\…` path can't be mounted at the
same path in a Linux container. Container sessions are macOS and Linux only at first.

### Setup script, caching and failure

- **What runs, and where:** a new workstream with an environment that has a script and no valid
  cached image starts the base image and runs the script as root. It runs in the first
  repository's folder with `bash -e`; the environment's variables are not set, and the network is
  the environment's, as on the web.
- **Output:** it streams into the chat where the cloning note is today, and is saved to
  `meta/<name>/setup.log`.
- **Success:** the container is committed as `amethyst-env:<env id>-<key>`, unless setup took over
  5 minutes, as on the web. The key hashes the base image id, the script, the network level and
  the allowed domains. A cached image is used for 7 days.
- **Failure:** a non-zero exit stops the workstream before the agent starts. A card offers Retry,
  Edit environment and Start without setup.
- **A changed script:** reaches new workstreams only. Running ones keep what they have, as on the
  web.

### Moving a session between this computer and a container

The files are in the same folder either way, and the history is a file the app can copy, so the
web's one-way `--teleport` becomes two-way:

- **Continue on this computer:** stop the container's agent, copy the session file from the
  workstream's config folder into `~/.claude/projects/<folder>/`, and resume on the host with the
  host's guards.
- **Move to a container:** the reverse, for a workstream. A container is made from the chosen
  environment, and the next message runs there.

## The host still touches the agent's folder

The container can't reach the host, but the host still works in the folder the agent writes.
For container workstreams:

1. **Git hooks and config.** The agent can write `.git/hooks/*` and `.git/config` (`core.fsmonitor`,
   `core.sshCommand`, `diff.external`, `remote.*.url`). The host's `git` would then run them when
   the Changes, Pull requests or build gate screens read the clone. Fix: every host git command on
   a container workstream goes through one `GitWorkspace` entry point. It adds
   `-c core.hooksPath=/dev/null -c core.fsmonitor=false`, uses no external diff, and pushes to the URL that
   `AgentWorkspaces` recorded at clone time. `gh` is given `--repo`.
2. **Repository scripts.** The build gate (`BuildGate`, the repo's `.git-hooks/pre-push`) runs inside
   the container (`docker exec`), not on the host. Running the desktop app needs a display, so it
   stays on the host, and its button says "Runs on this computer".
3. **Hardlinks to the mirror.** A clone from the mirror hardlinks its packs. Through the bind mount,
   the agent could rewrite a pack file that other workstreams share. Container workstreams clone
   with `--no-hardlinks`.
4. **Symlinks.** The agent can leave links out of the folder. The host's own reads of the clone
   must not follow them: `PublishToolServer`, the Changes views, and `install_app`'s APK path,
   which must resolve inside the workstream.

## Shape

```
agentCore
  ProcessLauncher       Host (today's ProcessBuilder) or Container(runtime, container, user);
                        takes exe, args, cwd, env; returns the Process ProcessTransport wraps
  AgentStartOptions     + launcher (default Host)

commons/claudecode/containers/
  ContainerRuntime      find docker / podman (`docker info`), start-up state; build, run, exec,
                        commit, stop, rm, ls by label, networks
  AgentEnvironments     the environments (environments.json): name, network level, package
                        managers, domains, variables, script, architecture; Default
  EnvironmentImages     base image build, per-environment cached images, keys, 7-day expiry
  AgentContainers       one container per workstream: mounts, config folder, user, limits,
                        idle stop, start on demand, removal, orphan sweep
  WorkstreamSetup       runs the script, streams output, commits, reports failure
  EgressProxy           the three levels; credentials in the proxy URL; private ranges refused
  GitHubProxy           smart-HTTP and REST forwarding with the user's token; repository
                        scope; PushGuard's rules on ref updates; GraphQL refused
```

- `ClaudeCodeLauncher.launch` and `CodexBackend`'s `ProcessBuilder` build their command and hand it
  to the launcher. The container launcher passes environment as `docker exec -e` flags. `kill()`
  already ends the `docker exec` process; a leftover agent inside is ended with `docker exec pkill`
  or the container's stop.
- `AgentWorkspaces` records each workstream's place (host, or container with its environment id)
  and its config folder. `ClaudeChat.ensureStarted` picks the launcher, mode and environment from
  them.
- **Permission mode:** container sessions start in `bypassPermissions`, and Codex runs with its
  sandbox off. The agent is not root, because the CLI refuses that mode as root unless
  `IS_SANDBOX=1` is set. The mode can still be changed in the chat.
- **Guards:** `SessionCommandGuard` and `NO_MERGING` stay on in containers. They cost nothing and give
  the agent clear reasons.
- **Live sessions:** `ClaudeSessionStore.liveSessions()` checks host pids. For container stores, a
  session is live while its chat's `docker exec` runs.
- **Reuse:** `PushGuard`'s rules move into a Kotlin `PushRules` that both the shell hook and
  `GitHubProxy` use, so they can't drift.

## Screens

- **Environment selector:** under the message box in New Session and in a chat before its first
  message. It lists "This computer", then the environments with a gear on each row to edit, and
  "New environment". It is disabled with "Install Docker Desktop, OrbStack or Podman" when no
  runtime answers, and shows "Starting Docker…" while one starts. The last choice is remembered.
- **Environment editor**, the web's dialog:
  - name;
  - network access (None, Limited, Full), with "Allow package managers" and allowed domains under
    Limited;
  - environment variables (`.env`);
  - setup script;
  - architecture;
  - Archive.

  It is also in Settings › Agentic Coding › Environments.
- **Chat:**
  - a chip with the environment's name, which opens "Edit environment";
  - setup output while it runs;
  - the setup failure card;
  - "Continue on this computer" or "Move to a container" in the chat's menu.
- **Storage dialog:** each container workstream's container and cached images. Deleting a
  workstream removes its container. "Clear environment caches" removes the cached images.
- **Settings:** the runtime found, the base image and its build time, Rebuild image, the token for
  container sessions, and CPU and memory limits.

## Steps

1. `ProcessLauncher` in `agentCore`; the Claude and Codex launchers go through it. Host only, all
   tests pass, no visible change.
2. `ContainerRuntime` and the base Dockerfile with `check-tools`. Build it, run it, and run
   `claude --version` in it on macOS (Docker Desktop, OrbStack) and Linux (Podman).
3. Container workstreams on the Default environment at Full network:
   - mounts at the same path and a config folder per workstream;
   - token login and `bypassPermissions`;
   - `CLAUDE_CODE_REMOTE=true`.

   One chat runs end to end: the agent edits and commits, and `request_publish` reaches the Pull
   requests screen.
4. Host hardening: the git entry point, the recorded push URL, `--no-hardlinks`, the build gate in
   the container, and a review of symlink handling.
5. `GitHubProxy` with `PushRules`: the agent pushes its branch from inside without a credential;
   a tag, a deletion and another repository are refused.
6. `EgressProxy` and the internal network: None, Limited and Full, with private ranges refused.
7. `AgentEnvironments`, `WorkstreamSetup` and `EnvironmentImages`: the editor, setup with caching,
   failure handling.
8. Acceptance: a workstream on Amethyst with Limited network. Its `session-start.sh` runs unchanged
   (proxy, JDK 25, CA import, Android SDK), and `./gradlew test` passes in the container.
9. Moving a session both ways; idle stop and start; resource limits.
10. Codex in containers (`CODEX_HOME`, sandbox off).
11. Later: network secrets with TLS inspection, a prebuilt image on GHCR, per-environment custom
    images, Windows through WSL.

## Testing

- **Unit:** a fake `ContainerRuntime` records commands. Tests cover the `docker run` and
  `docker exec` lines, the store picked by folder, the orphan sweep, setup ordering and failure,
  and the cache key and its expiry.
- **Proxies:**
  - `EgressProxy` per level, against hostnames and private addresses.
  - `GitHubProxy` against a local smart-HTTP git server standing in for GitHub: ref-update parsing,
    each `PushRules` case, repository scope and GraphQL refusal.
  - The same `PushRules` cases run against the shell hook, so the two agree.
- **Host hardening:** a clone with a planted `post-checkout` hook, a `core.fsmonitor` setting, a
  changed `remote.origin.url` and an outward symlink. The Changes, Pull requests, gate and publish
  paths run none of them and push to the recorded URL.
- **Live:** gated by `AGENT_CONTAINER_LIVE=1`; needs a runtime and a token. Build the image,
  create an environment with a setup script, start a workstream on a local repository, send one
  message, commit, push through the proxy, and delete it. Then check that the container is gone
  and the cached image is reused the next time.
- **By hand:** step 8's Amethyst workstream on Docker Desktop and OrbStack on macOS, and Podman
  on Linux.

## Open questions

- **Apple's `container` CLI (macOS 26):** worth supporting next to Docker and Podman? It runs one VM
  per container, which isolates more, but its CLI differs.
- **Docker inside the container:** the web's image has Docker and docker compose. Do we run Docker
  inside (privileged, or a rootless daemon), or leave it out? Mounting the host's socket is ruled
  out.
- **Organization environments:** shared environments, like the web's admin page. Would they be a
  Nostr event the user's team follows, or out of scope?
- **Session URL in commits:** the web adds a `Claude-Session:` trailer to commits. Add a workstream
  link here, or nothing?
