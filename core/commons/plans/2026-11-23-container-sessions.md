# Coding agents in a container, like Claude Code on the web

**Date:** 2026-11-23 (revised 2026-11-30 to follow the web's environments; decisions taken
2026-12-01)
**Status:** built (steps 1–11 but a real agent turn); follow-ups listed under "Not yet"
**Owning modules:**
- `agentCore`: how a process is launched.
- `claudeCodeClient` and `codexClient`: they launch through it.
- `commons`: environments, containers, the proxies, workstreams and the git runner.
- `commonsUI`: screens.

## Goal

A workstream can run in a container on this computer that works like a Claude Code on the web
session. The user picks an **environment** under the message box, as on claude.ai/code. An
environment is a saved configuration: network access, environment variables and a setup script.
The workstream then runs in:

- an Ubuntu 24.04 image with the same toolchains as the web's;
- a container that holds its own clones of the repositories, as the web's VM does;
- the environment's setup script, run as root before the agent starts and cached as an image;
- the repository's own SessionStart hooks, which see `CLAUDE_CODE_REMOTE=true`;
- an egress proxy that enforces the environment's network level;
- a GitHub proxy that pushes with the user's credentials, which never enter the container.

The agent can do anything inside the container and nothing on the host. The container holds no
host folder except the one where the agent's history is written.

**The acceptance test.** Amethyst's own `.claude/hooks/session-start.sh` runs only when
`CLAUDE_CODE_REMOTE=true`, and is written for the web's proxy, its TLS inspection CA and its JDK
paths. It must run unchanged in a container workstream, and `./gradlew test` must then pass there.

## Decisions

| Question | Decision |
|---|---|
| Where the clones live | **In the container**, in a volume per workstream, as on the web. The host reads and runs git there through `docker exec` |
| What one container is | **One per workstream.** Its chats share the container and its clones, and setup runs once |
| GitHub | **A GitHub proxy on the host** attaches the user's `gh` token. It serves only the workstream's repositories, applies the push guard's rules and refuses GraphQL. No credential enters the container |
| Architecture on Apple Silicon | **Native arm64.** Each environment has an "x86_64 (like the web, slower here)" switch |
| Docker inside the container | **Not in v1** |
| New Session's default | **The last choice.** The first time it is "This computer" |
| Full network | **Everything, as on the web**, including the LAN and the host |
| Required in v1 | **Codex in containers** and **cached setup images** |
| Later | Network secrets; moving a session between this computer and a container |
| Runtimes | **Anything that answers the `docker` CLI**: Docker Desktop, OrbStack, Colima, Rancher, Podman's docker alias |
| Where environments are kept | **This computer only**, `~/.amethyst/agents/environments.json` |
| An idle container | **Stopped after 15 minutes** with no agent running. Its volume keeps the clones |
| Commit trailer | **None** |

## As built (2026-12-01)

- **Paths:** the volume is mounted at the **same path** as the workstream's folder on this computer
  (not `/workspace`). Agent paths, session `cwd`s, `--add-dir` and the app's lookups are then the
  same strings on both sides. `ContainerFolders` binds the folder to its container, and
  `GitWorkspace.run` sends `git` there through `docker exec`, so every git screen works unchanged.
  Other commands (`gh`) run on this computer from the workstream's folder.
- **Clones:** the host's `mirrors/` folder is mounted read-only at its own path, and clones are made
  inside from it by the existing `cloneInto`. Later fetches and pushes go through the GitHub proxy.
- **History:** the container's `/root/.claude/projects` is the workstream's
  `meta/<id>/claude-projects`, linked from `~/.claude/projects/amethyst-container-<id>`. The session
  list, resume and rename read it as they read any project. Codex's home is `meta/<id>/codex`.
- **User:** the agent runs as root with `IS_SANDBOX=1`, in bypass mode (labelled "No prompts"), as
  on the web.
- **Processes:** each agent runs under `setsid -w` with its session id in `/tmp/amethyst-run-<id>`.
  When its `docker exec` client ends, `pkill -s` ends what it left running. Containers run with
  `--init`.
- **Network:** containers are on the internal `amethyst-agents` network. `amethyst-gateway` (a
  Python relay in the agent image) is its only way to the app's two proxies:
  - **EgressProxy** (`HTTPS_PROXY` with the workstream's credentials): None, Limited or Full per
    host name, read at each connection;
  - **GitHubProxy:** git's smart HTTP to github.com with the user's `gh` token, scoped to the
    workstream's repositories, with `PushRules` on every ref update. Forward-only checks index the
    pushed pack beside the mirror.

  Full also joins the runtime's own `bridge` network.
- **Environments:** kept in `environments.json` (`AgentEnvironments`), with the web's fields plus
  architecture and CPU and memory limits. They are picked in New Session and edited there or from
  the chat's Container chip.
- **Setup:** it runs as root after the clones, and its output streams into the chat. A run under 5
  minutes is committed as `amethyst-env:<env>-<hash>` and reused for 7 days. A failure shows its log
  with Run setup again and Go on without it.
- **Lifecycle:** a container stops after 15 idle minutes, and all of them stop when the app quits.
  The next message starts it again. New Session warns before memory is overcommitted. Storage has a
  Containers section: Rebuild image, Clear saved setups, Remove leftovers, and the token.
- **Inside the container:** the build gate runs there, and `install_app` copies the APK out.
  `run_app` explains to build in the container instead. Each chat gets its own `DISPLAY` and
  `AMETHYST_RUN_DIR`.
- **Login:** `CLAUDE_CODE_OAUTH_TOKEN`, `ANTHROPIC_API_KEY` or `OPENAI_API_KEY` come from the app's
  environment or `~/.amethyst/agents/container-credentials.env` (mode 600).
- **Image:** arm64 gets x86_64 libc and libstdc++, so the SDK's `adb` and `aapt2` run under Rosetta.
  It also has EGL and GStreamer, so a Compose desktop app and its video player run on Xvfb.
- **Checked:**
  - Amethyst's own `session-start.sh` ran unchanged in an arm64 container (JDK 25, SDK, K/N
    dependencies).
  - Its desktop app was built and run there with `tools/desktop-run`, and New Session, the
    environment editor and Storage were looked at on that screen.
  - Live tests (`AGENT_CONTAINER_LIVE=1`) cover the exec pipe and its cleanup, the image, git
    through `docker exec`, a whole workstream through the service, the proxy's pushes from a
    container, and the environments with their setup, cache and three levels.
- **Not yet:**
  - A real agent turn in a container: it needs a `claude setup-token` token.
  - Moving a session between this computer and a container.
  - Network secrets (TLS inspection).
  - Docker inside the container.
  - Windows.
  - The token in the OS keychain.
  - The proxy's push log on the Pull requests screen (it is in `meta/<id>/pushes.log`).
- **`gh` in containers (2026-12-01):**
  - **How:** `GH_TOKEN=proxy-injected`, as on the web. The egress proxy terminates TLS for
    `api.github.com` and `uploads.github.com` with a certificate from the installation's CA
    (`AgentCertificates`, `~/.amethyst/agents/ca/`, made with `okhttp-tls`, Apache-2.0). The CA is
    installed in every container (`update-ca-certificates`, plus `NODE_EXTRA_CA_CERTS`,
    `REQUESTS_CA_BUNDLE` and `SSL_CERT_FILE`), and the proxy adds the user's `gh` token.
  - **Rules (`GitHubApiRules`):** reads go anywhere the user can read. Writes are limited to pull
    requests and issues of the workstream's repositories, and GraphQL mutations to a list.
    Merging, deleting and everything else is the user's. It works at every network level, as
    GitHub does on the web.
- **Codex threads (2026-12-01):** `CodexBackend.otherHomes` adds each container workstream's
  `meta/<id>/codex`. Listing asks one `codex app-server` per home, which needs `codex` on this
  computer, and reading, renaming, archiving and deleting go to the thread's home. Not checked
  live: no `codex` here.

## Claude Code on the web, and what we copy

Read from code.claude.com/docs (`claude-code-on-the-web`, `cloud-environments`) on 2026-11-30.

| On the web | Here |
|---|---|
| An environment is per account: name, network access, environment variables, setup script, network secrets. **Default** has no variables and no script | The same fields, on this computer. A **Default** environment is created on first use. Secrets come later |
| Picked under the message box until the first message is sent; editable during a session | The same selector in New Session and in an empty chat. A chip on a running chat opens the editor |
| Network access: **None**, **Limited** (default allowlist while "Allow package managers" is checked, plus listed domains with `*.` wildcards), **Full** (any domain). New environments start at Limited | The same three levels, the same list and the same default. A change reaches running workstreams within seconds, because the proxy rereads it |
| GitHub, the Anthropic API and MCP connectors work even at None | GitHub (through our proxy) and the Anthropic API work at every level. The app's host tools run on the host anyway |
| Variables in `.env` format, readable by anyone using the environment, not set while the setup script runs | The same |
| Setup script: Bash, as root on Ubuntu 24.04, before Claude Code launches, on a new session only. It must exit 0. It is not run again when a paused VM resumes | The same, once per workstream |
| A successful setup under ~5 min is snapshotted and reused until the script or the allowed hosts change, or ~7 days pass. The snapshot keeps files and packages, not running processes | `docker commit` after setup. The image is keyed by the base image, the script, the network settings and the architecture, and is reused for 7 days. The clones' volume is not part of it |
| SessionStart hooks from the repo's `.claude/settings.json` run after launch on every session, including resumed ones. User-level hooks don't run | The same. The CLI inside reads the repository's settings, and the host's `~/.claude` is never mounted |
| `CLAUDE_CODE_REMOTE=true`, `CLAUDE_CODE_REMOTE_SESSION_ID` | Both set. The id is `amethyst_<workstream>` |
| Ubuntu 24.04 x86_64: Python, Node 20/21/22 in `/opt/node*` with 22 on PATH, Ruby, PHP, JDK 21 with Maven and Gradle, Go, Rust, GCC, Clang, Docker, PostgreSQL 16, Redis 7, Chrome for Testing with `CHROME_PATH`, git, gh, jq, yq, ripgrep, tmux, plus `check-tools` | The same list for the host's architecture, without Docker in v1, plus the Android SDK. Our own `check-tools` is included |
| About 4 vCPUs, 16 GB RAM, 30 GB disk | 4 CPUs and 16 GB per container by default, set in Settings |
| The VM pauses when idle, files kept; a reclaimed session is restored from its history | The container stops after 15 idle minutes and starts on the next message. Clones stay in the volume, history in the config folder |
| The repository is cloned into the VM | It is cloned into the container, through the GitHub proxy, from the host's mirror |
| GitHub through a proxy that holds the credential. It serves only the session's repositories, refuses deletions and tags, allows any branch update, and refuses GraphQL (`gh pr` fails, `gh api` REST works) | A GitHub proxy on the host with the same scope. It applies our push guard's rules, which are stricter than the web's: other branches only move forward and protected branches are refused |

## What carries over unchanged

The app talks to an agent only through the process's stdin and stdout. Claude uses stream-json
(`ClaudeCodeConnection`) and Codex uses JSON-RPC (`CodexConnection`), both carried by
`ProcessTransport`. Everything goes through that pipe:

- approvals and questions;
- PreToolUse hooks;
- the host tools: `amethyst-publish`, `amethyst-workstream`, `android-device`, screen and account;
- interrupts, and mode and model changes.

So `docker exec -i <container> claude --print …` behaves exactly like `claude --print …` to
everything above the transport. Host tools still run on the host. The work is in the parts of the
app that open the workstream's folder themselves, because that folder now lives in the container
("The host's view of a container workstream" below).

## The container

### Layout

| Inside | What | From |
|---|---|---|
| `/workspace/<repo>` | The clones; the agent's working directory is `/workspace/<first repo>` | Volume `amethyst-ws-<name>`, one per workstream |
| `$CLAUDE_CONFIG_DIR` = `/home/agent/.claude` | The CLI's history, which the host's session list reads | Bind mount of `~/.amethyst/agents/meta/<name>/claude` |
| `$CODEX_HOME` = `/home/agent/.codex` | Codex's threads | Bind mount of `~/.amethyst/agents/meta/<name>/codex` |
| `~/.gradle`, `~/.m2`, `~/.npm`, `~/.cargo`, `~/.cache/pip` | Build caches, one set per workstream | Inside the workstream's volume |
| `$GRADLE_RO_DEP_CACHE` = `/caches/gradle-ro` | Dependencies every workstream has downloaded before, read-only | Volume `amethyst-gradle-ro`, mounted read-only |
| everything else | The environment's image | Image |

The two meta folders are the only host folders mounted. They hold files the agent's CLI writes.
The host reads them as data (`ClaudeSessionStore` parses leniently and executes nothing), and
never runs anything from them. The host's `~/.claude` and `~/.codex` are never mounted. They hold
the login, user settings and user hooks, and the web doesn't run user hooks either.

**Why not one shared `~/.gradle`.** Gradle guards its user home with file locks. When a lock is
busy, it asks the holder to release it over a localhost UDP message. Each container has its own
network, so that message never arrives and builds stall until "Timeout waiting to lock … in use by
another Gradle instance". The daemon registry in the same folder would also list daemons that other
containers can't reach. Each workstream keeps its own Gradle home. What they share is Gradle's
read-only dependency cache (`GRADLE_RO_DEP_CACHE`), which Gradle reads without locks. The app
refreshes it now and then from the Gradle home of a stopped workstream (`modules-2` copied in), never
while a container is writing it.

### Lifecycle

| Event | Container |
|---|---|
| New workstream | Run from the environment's cached image, or from the base image with setup run now. Then clone (below) |
| A message, or the app opens one of its chats | Started if stopped. Setup does **not** run again |
| 15 minutes with no agent running | Stopped. The volume keeps the clones; dev servers and background processes end, as on the web |
| App quits | Stopped |
| Workstream deleted (by the user or auto-cleanup) | Container and volume removed, after a warning when a branch has commits that are not on any remote |
| App start | Containers and volumes labelled `amethyst.workstream=<name>` with no workstream are listed in the storage dialog, never removed silently |

Containers run with `--init`, so processes that end are reaped. Without an init, killed processes stay
behind as zombies. Each chat, resume or fork runs its agent with `docker exec -i`. The agent runs under `setsid -w` in a process session of its own, with the
session id written to `/tmp/amethyst-run-<id>`. Ending the docker client only closes the agent's
stdin: the agent stops, but what it started that doesn't read stdin, such as a build or a dev server,
would keep running. So when the client ends, the app runs `pkill -s <session>` in the container
(`ContainerExec`, checked against Docker 29). `-w` matters: without it `setsid` forks, and the agent
loses its pipe. The agent runs as `agent` with
passwordless `sudo`. The CLI refuses `bypassPermissions` as root unless `IS_SANDBOX=1` is set.
Container sessions start in `bypassPermissions`, and Codex runs with its sandbox off and never
asks. The mode can be changed in the chat. `SessionCommandGuard` and `NO_MERGING` stay on: they
cost nothing and give the agent clear reasons.

### Cloning

The host keeps its bare mirrors (`AgentWorkspaces`, `~/.amethyst/agents/mirrors/`). For a
container workstream:

1. The host fetches the mirror as it does today.
2. Inside the container: `git clone http://<github proxy>/<owner>/<name>.git /workspace/<repo>`.
   The proxy serves fetches from the host's mirror (`git upload-pack` on the bare repository), so
   the clone takes seconds and costs GitHub nothing.
3. Inside: check out `agent/<name>`. The `origin` URL is `https://github.com/<owner>/<name>.git`,
   and git's config in the image rewrites it to the proxy (`url.<proxy>/.insteadOf
   https://github.com/`). The agent sees the real URL.
4. Repositories added during the session with the `add_repository` tool
   (`WorkstreamToolServer`) are cloned the same way.

Repositories that are not on GitHub (a NIP-34 repository with only a `nostr://` or another host's
URL) are cloned from the mirror the same way. In v1 they can't be pushed from inside; the user
publishes them from the host (below).

### The image

- **Base:** Ubuntu 24.04 with the web's toolchain list (above), without Docker, plus:
  - the Android command-line tools and SDK;
  - `claude` and `codex`;
  - our `check-tools`.
- **Build:** the Dockerfile ships in the app's resources and is built on this computer on first
  use, tagged `amethyst-agent:<hash>-<arch>`. "Rebuild image" in Settings picks up new CLI
  versions.
- **Architecture:** native by default; the environment's x86_64 switch builds and runs the amd64
  image. Amethyst's `session-start.sh` names `/usr/lib/jvm/java-21-openjdk-amd64`, so the arm64
  image adds that name as a symlink to the arm64 JDK. Other paths hooks expect get the same
  treatment as we find them.
- **Platforms:** Windows is not supported at first. Paths, volumes and `docker exec` work there,
  but the test matrix waits.

### Setup and its cache

- **When it runs:** a new workstream whose environment has a script and no valid cached image
  starts from the base image. After the clone, it runs the script as root with `bash -e` in
  `/workspace/<first repo>`. Variables are not set, and the network is the environment's, as on
  the web.
- **Output:** it streams into the chat where the cloning note is today, and is saved to
  `meta/<name>/setup.log`.
- **Success:** the container is committed as `amethyst-env:<env id>-<key>`, unless setup took
  over 5 minutes. A cached image is used for 7 days. Volumes are not committed, so the cache holds
  the system (packages, tools, files outside `/workspace` and the cache volumes), not the
  repository. As on the web, project installs such as `npm install` belong in a SessionStart
  hook, which runs on every session.
- **Failure:** a non-zero exit stops the workstream before the agent starts. A card offers
  Retry, Edit environment and Start without setup.
- **A changed script:** reaches new workstreams only.

### Several chats and several workstreams

- **Workstreams** are separate containers. Each has its own files, processes, Gradle daemon, virtual
  display and network, so tests and servers on fixed ports don't collide.
- **Chats in one workstream** share the container. Each chat's agent gets a display and a run folder
  of its own (`DISPLAY` and `AMETHYST_DISPLAY` = `:<100 + n>`, `AMETHYST_RUN_DIR`), so
  `tools/desktop-run` in two chats draws on two virtual screens. They still share the clones, so two
  Gradle builds in one checkout wait for each other, as they do on the host.
- **Memory:** the CPU and memory limits are caps, not reservations. New Session compares what
  running workstreams may use with what the runtime has (`docker info`'s memory) and warns before
  going over. Three Amethyst test runs at once need about 8 GB each.
- **Emulators** live on the host. With several workstreams using the device panel at once, each needs
  its own emulator (the panel's per-workstream copies), at a few GB each on the host.

## Network

Containers join an internal network (`docker network create --internal amethyst-agents`) with no
route out. Their only exits are the two proxies, which the app runs on the host and reaches
through a small forwarder container on that network.

- **Egress proxy:** reached through `HTTP_PROXY` / `HTTPS_PROXY`. The proxy URL carries
  credentials, as on the web, so hooks written for the web's authenticated proxy (Amethyst's
  included) configure Gradle and Maven the same way. It reads the environment's level on every
  connection:
  - **None:** the Anthropic API and OpenAI's (the agent's own), and the GitHub proxy;
  - **Limited:** those, plus the default allowlist while "Allow package managers" is checked,
    plus the environment's domains;
  - **Full:** any destination, LAN and host included, as on the web.
- **How the allowlist matches:** by hostname, from the `CONNECT` host for HTTPS and the `Host`
  header for HTTP. That needs no TLS interception. Traffic that ignores the proxy has nowhere to
  go.
- **The allowlist:** the web's list, copied into one resource file with the date it was read.
- **Implementation:** the proxy is Kotlin in `commons`, a few hundred lines of `CONNECT` and
  forwarding. A new dependency would need the repo's licence check.
- **Network secrets (later):** they need TLS inspection, meaning a CA made per installation and
  added to the image's trust stores. Hooks written for the web already import system CAs into the
  JVM's.

## GitHub

The **GitHub proxy** on the host:

- **Git:** speaks git's smart HTTP.
  - Fetches are served from the host's mirror, which is fetched from GitHub first when it is
    older than a minute.
  - Pushes are forwarded to GitHub with the user's `gh auth token`, then the mirror is fetched.
- **`gh`:** `GH_TOKEN` is a placeholder in the container, as on the web, and `gh`'s requests are
  routed to the proxy. REST calls are forwarded with the token; GraphQL is refused with the web's
  wording ("GitHub GraphQL is not available from Amethyst containers"), so `gh pr` fails.
- **Scope:** only the workstream's repositories and the user's forks of them. Anything else gets
  403 "GitHub access to … is not enabled for this workstream".
- **Pushes:** the proxy parses the ref updates in each receive-pack request and applies the push
  guard's rules:
  - no deletions and no tags;
  - nothing to a protected branch;
  - the session's own branches move freely;
  - other branches only move forward;
  - new `agent/…` or `claude/…` branches are allowed.

  These rules move out of `PushGuard`'s shell script into a Kotlin `PushRules` that the host hook
  and the proxy both use, so the two can't drift.
- **Record:** every push is written to the workstream's meta, and the Pull requests screen shows
  it.

Pull requests stay the user's step: the agent calls `request_publish`, and the user opens the pull
request on the Pull requests screen. The screen runs `gh pr create --repo <owner/name> --head
<branch>` on the host, which needs no local clone.

## The host's view of a container workstream

Every part of the app that opens the workstream's folder goes through one interface,
`WorkstreamFiles`, with two implementations: the host folder (today) and the container
(`docker exec`, `docker cp`).

| Part | Container workstream |
|---|---|
| `GitWorkspace.run` (Changes, Propose, Pull requests, `request_publish`'s status checks, `LocalGitObjects`) | `docker exec -w /workspace/<repo> <c> git …`. Any hook or setting the agent planted then runs only in the container |
| User's "Push" on the Pull requests screen | `git push` inside the container, through the GitHub proxy. The user's push is the same request the agent could make, so the same rules apply |
| Pull request creation | `gh pr create --repo … --head …` on the host |
| Non-GitHub repositories (NIP-34) | The host fetches the branch out of the container into its mirror (`git fetch` over `docker exec git-upload-pack`, with `protocol.ext.allow` set for that one command). It then publishes from the mirror with the host's own tools. Fetching runs no hooks from the source |
| Build gate (`BuildGate`) | Runs inside the container |
| Changes file views, publish checks | Read through `git show` / `git diff` inside, never by opening a host path |
| Device tools: `run_app`, `install_app` | The APK is copied out with `docker cp` into a temporary folder, then installed. An APK is data to the host, and the emulator is its own sandbox |
| Session list, history, rename, resume | The workstream's config folder (bind-mounted), through a `ClaudeSessionStore` per container workstream. Its sessions belong to that workstream whatever their `cwd` (`/workspace/…`) |
| Live sessions | A session is live while its chat's `docker exec` runs; host pids mean nothing for container sessions |
| Codex threads | The host's short-lived `codex app-server`, started with that workstream's `CODEX_HOME` |
| "Run the desktop app" | Not offered for container workstreams in v1 |
| Folder links ("Open in Finder", the terminal) | "Open a shell in the container" instead (`docker exec -it … bash` in the user's terminal) |

Nothing on the host runs a file from the container, except `install_app` installing an APK on the
emulator.

## Shape

```
agentCore
  ContainerExec         docker exec -i in a session of its own, variables by name, cleanup of
                        the session when the client ends
  AgentStartOptions     + container (null: this machine)

core/commons/claudecode/containers/
  ContainerRuntime      the docker CLI: info, build, run, exec, cp, commit, stop, rm, volumes,
                        networks, ls by label; start-up state for the UI
  AgentEnvironments     environments.json: name, level, package managers, domains, variables,
                        script, architecture, archived; Default
  EnvironmentImages     base image build per architecture; cached images, keys, 7-day expiry
  AgentContainers       one per workstream: volume, mounts, user, limits, network, idle stop,
                        start on demand, removal with the workstream, orphan listing
  WorkstreamSetup       clone, script, commit, output and failure
  EgressProxy           the three levels; credentials in the proxy URL
  GitHubProxy           smart HTTP from the mirror and to GitHub, REST forwarding, repository
                        scope, PushRules on ref updates, GraphQL refused, push log
  WorkstreamFiles       host folder or container: git, read a file, copy a file out

core/commons/claudecode/
  PushRules             the push guard's rules in Kotlin, shared by the hook and GitHubProxy
```

- **Launching:** `ClaudeCodeLauncher.launch` and `CodexBackend`'s `ProcessBuilder` build their
  command and hand it to the launcher. The container launcher passes the environment as
  `docker exec -e`. A leftover agent is ended with `docker exec pkill` or the container's stop.
- **Workstream record:** `AgentWorkspaces` records each workstream's place (host, or container
  with its environment id and container name), its config folders and its repositories' paths
  inside. `ClaudeChat.ensureStarted` picks the launcher, mode, environment and stores from it.
- **Not passed to containers:** the host's push-guard environment, its git-first PATH and
  `AndroidSdk.environment()`. The image has its own SDK.

## Screens

- **Environment selector**, under the message box in New Session and in a chat before its first
  message:
  - "This computer", then each environment with a gear to edit it, then "New environment";
  - it remembers the last choice, and the first time it is "This computer";
  - with no runtime, the container rows are disabled with "Install Docker Desktop, OrbStack or
    Podman";
  - "Starting Docker…" shows while a runtime is starting.
- **Environment editor**, the web's dialog:
  - name;
  - network access (None, Limited, Full), with "Allow package managers" and allowed domains under
    Limited;
  - variables (`.env`), setup script and architecture;
  - Archive.

  It is also in Settings › Agentic Coding › Environments.
- **Chat:**
  - a chip with the environment's name, which opens "Edit environment";
  - setup output, then the failure card if setup fails;
  - "Open a shell in the container" in the chat's menu.
- **Pull requests:** the GitHub proxy's push log beside each repository.
- **Storage dialog:** each container workstream's volume size; cached images with "Clear
  environment caches"; containers and volumes left without a workstream, with Remove.
- **Settings:** the runtime found, the base images and their build times, Rebuild image, the token
  for container sessions (from `claude setup-token`, or an API key; Codex's key), CPU and memory
  limits.

## Login

On macOS the CLI keeps its login in the keychain, which a container can't reach. Container
sessions get:

- **Claude:** `CLAUDE_CODE_OAUTH_TOKEN`, made once from Settings with `claude setup-token` and
  kept in the app's secret store, or `ANTHROPIC_API_KEY`;
- **Codex:** `OPENAI_API_KEY`, or its login copied into the workstream's `CODEX_HOME` with the
  user's consent.

The token is visible inside the container. That is the cost of an agent that calls the API from
inside, and the token can be revoked.

## Steps

1. **Launcher (done 2026-12-01):** `ContainerExec` in `agentCore` (`AgentStartOptions.container`).
   When it is set, the Claude and Codex launchers run the image's agent through `docker exec -i`,
   in its own session, cleaned up when the client ends. Variables are passed by name, never on the
   command line. Live test: `AGENT_CONTAINER_LIVE=1 ./gradlew :agentCore:test`.
2. **Runtime and image:** `ContainerRuntime` and the Dockerfile with `check-tools`, for arm64 and
   amd64. Build both, run `claude --version` and `codex --version` in them on Docker Desktop and
   OrbStack.
3. **Read and write without the folder:** `WorkstreamFiles` and the git runner behind it. Every
   host reader of a workstream goes through it, host implementation only. All tests pass.
4. **Push rules and the GitHub proxy:** `PushRules`, then `GitHubProxy` serving from the mirror,
   pushing with the token, scoped, with GraphQL refused. The host's push guard hook uses
   `PushRules` too.
5. **First container workstream:** Default environment, Full network.
   - Volume clone through the proxy, config folders, token login, `bypassPermissions`,
     `CLAUDE_CODE_REMOTE=true`.
   - The container implementation of `WorkstreamFiles`.
   - One chat runs end to end: the agent edits, commits and pushes its branch; `request_publish`
     reaches the Pull requests screen; the pull request opens from the host.
6. **Egress proxy:** the internal network, the forwarder, and the None, Limited and Full levels.
7. **Environments:** `AgentEnvironments`, `WorkstreamSetup` and `EnvironmentImages` with the
   7-day cache; the selector and the editor; setup output and failure.
8. **Lifecycle:** idle stop and start on demand, removal with the workstream, the orphan list,
   resource limits, the storage dialog.
9. **Codex in containers:** `CODEX_HOME`, sandbox off, threads listed from the workstream's home.
10. **Device tools and the rest:** `install_app` and `run_app` through `docker cp`; the build gate
    inside; non-GitHub repositories published by fetching out.
11. **Acceptance:** an Amethyst workstream with Limited network. Its `session-start.sh` runs
    unchanged, `./gradlew test` passes, the agent installs a debug APK on the host's emulator
    through `install_app`, and the next workstream starts from the cached image.
12. **Later:** network secrets with TLS inspection; moving a session between this computer and a
    container; Docker inside; Windows; a prebuilt image on GHCR.

## Testing

- **Unit:** a fake `ContainerRuntime` records commands. Tests cover:
  - the `run`, `exec`, `cp` and `commit` lines (mounts, labels, env, user, network);
  - setup ordering and failure;
  - the cache key and its expiry;
  - the store picked per workstream;
  - the orphan list.
- **PushRules:** one table of cases, run against both the Kotlin rules and the shell hook, so
  the two agree.
- **GitHubProxy**, against a local smart-HTTP git server standing in for GitHub:
  - fetch served from the mirror;
  - each push rule;
  - repository scope;
  - GraphQL refused and REST forwarded.
- **EgressProxy:** each level, against hostnames, wildcards and the default list.
- **WorkstreamFiles:** the same git, read and copy tests run against both implementations. The
  container one is gated by `AGENT_CONTAINER_LIVE=1`.
- **Live:** gated by `AGENT_CONTAINER_LIVE=1`; needs a runtime and a token. Create an
  environment with a setup script, start a workstream on a local repository, send one message,
  commit, push through the proxy, and delete it. Then check that the container and volume are
  gone and that the next workstream uses the cached image.
- **By hand:** step 11 on Docker Desktop and OrbStack on macOS, and Podman on Linux.

## Open questions

- **Disk:** a volume per workstream holds full clones. With 15+ workstreams on a large repository,
  is a warning in the storage dialog enough, or should idle workstreams' volumes be pruned (their
  branches pushed first)?
- **Where the clone sits:** should it be at `/workspace/<repo>`, or `/home/user/<repo>` in case
  hooks written for the web assume the web's path? This needs checking against a web session's
  `pwd`.
