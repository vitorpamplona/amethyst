# Coding agents in a container

**Date:** 2026-11-23
**Status:** proposed, not started
**Owning modules:** `agentCore` (how a process is launched), `claudeCodeClient` and `codexClient`
(launch through it), `commons` (containers, environments, workstreams), `commonsUI` (screens)

## Goal

A new workstream can run its agent in a container instead of on this computer. The container
works like a Claude Code on the web environment: a Linux image with the usual toolchains, the
repository's own setup script run before the agent starts, full network access, and full
permissions inside. The agent can do anything in the container and nothing on the host.

Today the agent runs as the user on the host, kept in line by `SessionCommandGuard` (which says
of itself that it is "not a sandbox"), blocked commands and the push guard. Those checks keep an
agent that follows its instructions in line; they don't stop a determined one. A container does.

The host stays the default. The container is offered only when a container runtime is installed.

## What carries over unchanged

The app talks to an agent only through the process's stdin and stdout: Claude's stream-json
(`ClaudeCodeConnection`) and Codex's JSON-RPC (`CodexConnection`), carried by `ProcessTransport`.
There is no terminal emulator. Everything goes through that pipe: approvals (`can_use_tool`),
the PreToolUse hooks (`hook_callback`), the in-app tools (`mcp_message`, which is how
`amethyst-publish` / `request_publish` works), interrupts, mode and model changes.

So `docker exec -i <container> claude --print …` behaves exactly like `claude --print …` to
everything above the transport. The chat, transcript, approval card, publish tool and settings
stay as they are.

## Decisions

### One long-lived container per workstream

The container is created with the workstream (`docker run -d … sleep infinity`), and each chat,
resume or fork starts its agent with `docker exec -i`. Why:

- the setup script runs once per workstream, not once per chat;
- a resumed chat finds the packages, caches and services the last one left;
- several chats in one workstream share one environment, as they share one folder today.

The container is stopped when the app quits and started again when a chat opens. It is removed
with the workstream, when the user deletes it or auto-cleanup removes it in the storage dialog. Every container
carries the label `amethyst.workstream=<name>`, so containers left behind by a crash are found
and removed at start.

### The workstream folder is mounted at the same path

`~/.amethyst/agents/workstreams/<name>` is bind-mounted read-write at the same absolute path
inside the container, and the agent's working directory is that path. Much of the app assumes
the host path:

- sessions are listed and matched by their exact `cwd` (`ClaudeSessionStore`,
  `ClaudeCodeService.workspaceOf`, `AgentWorkspaces.of`);
- `--add-dir` passes host paths;
- the Changes, Propose and Pull requests screens run the host's `git` and `gh` in that folder;
- `request_publish` reads the clones from the host.

Mounting at the same path keeps all of that working. Nothing else of the host is mounted: no
home folder, no `~/.ssh`, no `~/.gitconfig`, no Docker socket.

Rejected: cloning into a container volume and running every git command through `docker exec`.
It isolates more, but every screen that reads the folder would have to change, and the session
history would have to be copied out.

### Claude's files live in a config folder per workstream

The CLI writes its history to `$CLAUDE_CONFIG_DIR/projects/…`. A container session gets
`CLAUDE_CONFIG_DIR=~/.amethyst/agents/meta/<name>/claude`, mounted at the same path. The host's
`~/.claude` is never mounted: it holds the user's login, global settings and hooks, and the
host's own `claude` runs those hooks. An agent writing there would get out of the container.

`ClaudeSessionStore` already takes a `configDir`. The backend gets one store for the host plus
one per container workstream, chosen by the session's folder. A session's folder is inside its
workstream, so the lookup has one answer.

Sharing one config folder across all container workstreams was rejected: one container could
then read and rewrite another's history.

The same applies to Codex with `CODEX_HOME`. The host's short-lived `codex app-server`, which
lists and reads threads, is started with that `CODEX_HOME`.

### Login by token, not by the host's keychain

On macOS the CLI keeps its login in the keychain, which a container can't reach. Container
sessions get `CLAUDE_CODE_OAUTH_TOKEN`, made once with `claude setup-token` and kept in the app's
secret store, or `ANTHROPIC_API_KEY` if the user has one. Settings shows which one is set and
offers to make the token. Codex gets `OPENAI_API_KEY` or its own login, copied into its
`CODEX_HOME` with the user's consent.

The token stays visible to anything running in the container. That is the cost of an agent that
calls the API from inside. The token can be revoked, and it never reaches the host's files.

### No git credentials in the container

The container has no SSH keys, no credential helper and no `gh` login, so the agent can commit
but not push. Publishing is the user's step and happens on the host: the agent calls
`request_publish`, and the user pushes from the Pull requests screen with their own `git` and
`gh`. In container sessions:

- the push guard's environment (`PushGuard.environment`) and the git it puts first on PATH are
  not passed; they would need git 2.54+ in the image and guard nothing;
- `SessionCommandGuard` and `NO_MERGING` stay on. They cost nothing and still give the agent clear
  reasons when it tries to push or merge.

Later, as an opt-in: a token scoped to the workstream's repositories, so the agent can push its
own `agent/…` branch the way the host's push guard allows today.

### Full permissions and full network inside

Container sessions start in `bypassPermissions` for Claude and with Codex's sandbox off
(`danger-full-access`, never asking). The agent runs as a non-root user (`agent`, with the host
user's uid on Linux so the files it writes are the user's), because the CLI refuses
`bypassPermissions` as root unless `IS_SANDBOX=1` is set. It has `sudo` inside, as on the web.
The mode can still be changed from the chat.

The network is the runtime's default bridge, with full outbound access. On Docker Desktop that
includes the LAN and `host.docker.internal`. This plan accepts that, and the New Session dialog
says it in one line.

### The image

As far as we know, Anthropic does not publish the web environment's image, so we build our own
close match:

- Ubuntu 24.04;
- git, gh, ripgrep, jq, curl, build-essential;
- JDK 21, Gradle's wrapper prerequisites, Node LTS, Python 3, Go, Rust;
- the Android command-line tools and SDK (the host's macOS SDK can't be used);
- `claude` (native installer) and `codex`.

The Dockerfile ships in the app's resources and is built on this computer the first time it is
used, tagged `amethyst-agent:<hash of the Dockerfile>`. Nothing has to be published to a
registry. A "Rebuild image" button picks up new CLI versions. Publishing a prebuilt image to
GHCR can come later, to skip the first build.

A repository can name its own image or Dockerfile in its environment (below). When it does,
`claude` must be on that image's PATH; the app checks this at container start and says so if it
isn't.

### Repository environments, like the web's

An **environment** belongs to a repository (keyed by its `owner/name`, as `RepoCatalog` names
it) and is kept in `~/.amethyst/agents/environments.json`. It is the app's, not the
repository's, the same as the web:

- **Setup script:** bash, run as root in the clone's folder after the clone and before the first
  agent starts, once per workstream. A workstream with several repositories runs each one's
  script in its folder, in the picker's order. Output streams into the chat where the cloning note
  is today, and is saved to `meta/<name>/setup.log`. A failing script stops the workstream before
  the agent starts, and offers to retry, edit the script, or start anyway.
- **Environment variables:** passed to the container, `KEY=value` lines.
- **Image:** the default, an image name, or a Dockerfile path in the repository.

The repository's own `.claude/settings.json` SessionStart hooks need nothing from us: the CLI runs
inside the container and runs them there.

Later: save the container after setup as a per-repository image (`docker commit`), so the next
workstream on that repository starts without running setup.

### Caches in volumes

On macOS a bind mount crosses into the runtime's Linux VM and is slow for builds. Gradle, Maven,
npm, cargo and pip caches go in named volumes (`amethyst-agent-gradle`, …), shared by every
container workstream. The clones stay on the bind mount, because the host must see them.

## The host still touches the agent's folder

The container can't reach the host, but the host still works in the folder the agent writes. Each
of these needs closing for container workstreams:

1. **Git hooks and config.** The agent can write `.git/hooks/*` and `.git/config` (for example
   `core.fsmonitor`, `core.sshCommand` or a `diff.external`). The host's `git` would then run them
   the next time the Changes or Pull requests screen reads the clone. Fix: every host git command
   on a container workstream goes through one `GitWorkspace` entry point that adds
   `-c core.hooksPath=/dev/null -c core.fsmonitor=false`. That entry point also gives the push its own remote
   URL and refuses one the agent changed: the push uses the URL `AgentWorkspaces` recorded at
   clone time, not `remote.origin.url`. `gh` gets the repository with `--repo`, not from the
   clone's config.
2. **Repository scripts run on the host.** The Propose screen's gate (`.git-hooks/pre-push`,
   `runGate`) and `AmethystCheckout.runDesktopApp` (`./gradlew :desktopApp:run`) run code from the
   clone on the host. For container workstreams the gate runs inside the container (`docker
   exec`). Running the desktop app needs a display, so it stays on the host, and its button says
   "Runs on this computer".
3. **Hardlinks to the mirror.** A clone from the mirror hardlinks its packs. Through the bind
   mount, the agent could rewrite a pack file that other workstreams share. Git's checksums
   would catch the change, but those workstreams would break. Fix: container workstreams clone
   with `--no-hardlinks`, which costs disk and a few seconds.
4. **Symlinks out of the folder.** The agent can leave a symlink (`notes.txt →
   ~/.ssh/id_ed25519`). The host's own reads of the clone must not follow links out of the
   workstream. Today that means `PublishToolServer` and the Changes screen's file views, which
   read files through git and diffs, not by opening paths. Check each one and keep them that way.

## Shape

```
agentCore
  ProcessLauncher      how a command starts: Host (today's ProcessBuilder) or
                       Container(runtime, container, user); takes exe, args, cwd, env
                       and returns the Process ProcessTransport already wraps
  AgentStartOptions    + launcher (default Host)

commons/claudecode
  ContainerRuntime     find docker / podman (`docker info`, `podman info`), its version,
                       whether it is running; build, run, exec, stop, rm, ls by label
  AgentContainers      one container per workstream: image, mounts, volumes, env, uid,
                       start/stop with the app, removal with the workstream, orphan sweep
  AgentEnvironments    per-repository setup script, env vars, image (environments.json)
  WorkstreamSetup      runs the setup scripts once, streams output, records success
```

- `ClaudeCodeLauncher.launch` (`ClaudeCodeLauncher.kt:161`) and `CodexBackend`'s
  `ProcessBuilder` (`CodexBackend.kt:106`) build their command, then hand it to the launcher.
  Container passes environment as `docker exec -e` flags, not as the process's env. `pathFirst`
  doesn't apply. `kill()` already ends the `docker exec` process and its descendants. A leftover
  agent inside the container is ended with `docker exec pkill` on interrupt or close, or with
  the container's own stop.
- `ClaudeExecutable` is not used for container sessions; the agent is `claude` in the image.
- `AgentWorkspaces` records each workstream's place (host or container) in its meta, with its
  config folder. `ClaudeChat.ensureStarted` (`ClaudeChat.kt:611`) picks the launcher, mode and
  environment from it.
- `ClaudeSessionStore.liveSessions()` checks pids with `ProcessHandle` on the host, which means
  nothing for container pids. For container stores, a session counts as live while its chat's
  `docker exec` is running.

## Screens

- **New Session:** "Run on: This computer / Container" beside the repositories, not under
  Advanced. It remembers the last choice per repository group. Container is disabled, with a hint
  ("Install Docker Desktop, OrbStack or Podman"), when no runtime answers, and shows "Starting
  Docker…" while the runtime is starting up. One line under it says: "Full network and
  permissions inside the container. It can't reach your files."
- **Repository environment:** from the repository's row in the picker and from Settings: setup
  script editor, environment variables, image. Saved per repository.
- **Chat:** a chip showing where the session runs ("Container" or "This computer"), and setup
  output while it runs. A setup failure shows as a card with Retry, Edit script and Start anyway.
- **Storage dialog:** container workstreams show their container and volumes. Deleting the
  workstream removes the container. A separate action prunes the shared caches and old images.
- **Settings:** the container runtime found, the image and its build time, Rebuild image, and the
  token for container sessions.

## Steps

1. `ProcessLauncher` in `agentCore`; `ClaudeCodeLauncher` and `CodexBackend` launch through it.
   Host only; all tests pass and the app is unchanged.
2. `ContainerRuntime` and the default Dockerfile. Build the image, run a container, and run
   `claude --version` in it.
3. `AgentContainers` and container workstreams: mounts at the same path, a config folder per
   workstream, token login, no git credentials, `bypassPermissions`. One chat runs end to end:
   the agent edits and commits, `request_publish` reaches the Pull requests screen, and the user
   pushes from the host.
4. Host hardening for container workstreams: the git entry point, the recorded push URL, clones
   with `--no-hardlinks`, the gate run in the container, and a review of how the host reads files
   from the clone.
5. `AgentEnvironments` and `WorkstreamSetup`: setup script, environment variables and image per
   repository, with output and failure handling in the chat.
6. Screens: the Run on choice, the environment editor, the chip, storage and settings.
7. Codex in containers (`CODEX_HOME`, sandbox off, listing threads with that home).
8. Later: per-repository images after setup, a prebuilt image on GHCR, an opt-in push token.

## Testing

- **Unit:** a fake `ContainerRuntime` records the commands it is given. Tests cover the
  `docker run` and `docker exec` lines (mounts, labels, env, user), the store chosen by folder,
  the orphan sweep, and setup ordering and failure.
- **Host hardening:** a clone with a planted `.git/hooks/post-checkout`, a `core.fsmonitor`
  setting, a changed `remote.origin.url` and an outward symlink. The Changes, Pull requests and
  publish paths must run none of them and push to the recorded URL.
- **Live:** gated by `AGENT_CONTAINER_LIVE=1`; needs a runtime and a token. Build the image,
  start a workstream on a local bare repository, run the setup script, send one message, commit,
  publish, and delete the workstream. Then check that the container is gone.
- **By hand:** Docker Desktop and OrbStack on macOS, Podman on Linux.

## Open questions

- **`CLAUDE_CODE_REMOTE=true`:** set it in the container? Repositories use it in SessionStart hooks
  to run web-only setup, which would then run here too. But it may change the CLI's own behaviour
  in ways meant for the web.
- **Apple's `container` CLI (macOS 26):** worth supporting next to Docker and Podman? It runs one
  lightweight VM per container, which isolates more, but its CLI differs.
- **Resource limits:** what default CPU and memory per container (`--cpus`, `--memory`)? With 15+
  workstreams, a runaway build in one shouldn't slow the rest.
- **Repositories on the host:** should the Advanced path (an existing folder or a worktree) offer
  containers at all? Mounting a user's own checkout gives the agent the user's real `.git`. The
  proposal is no: containers are for workstreams only.
