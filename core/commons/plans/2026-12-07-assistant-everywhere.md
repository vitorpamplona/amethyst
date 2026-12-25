# The Amethyst assistant on every platform

**Date:** 2026-12-07
**Follows:** `2026-11-24-amethyst-assistant.md`, `2026-12-06-coding-agents-module.md`

## The rule

The assistant runs on the best agent the device has:

1. **Claude Code or Codex**, where either CLI is installed (the desktop).
2. **The user's own AI key** (NIP-FA kind 12000, `Account.agentKeys.preferred()`) otherwise: the
   same key and the same `postChatCompletion` the Observer uses. On Android and iOS this is the
   only option, and it must be enough.

Coding sessions and pull requests stay with the CLIs. Whether a key alone could drive them on a
phone is a separate question, not part of this plan.

## Where it stands (survey)

| Piece | Where | Android-ready? |
|---|---|---|
| The ten tool servers (Account, Config, Messages, Navigation, Observer, Posting, Reading, Settings, Social, Wallet), `AssistantTools`, `AssistantToolSupport` | `codingAgents` (desktop JVM) | Yes: they only use `commons`, quartz, the bindings, `java.time`, `java.io`, jsoup |
| `ApprovalCard`, `ApprovalCardKeys` (what a card says) | `codingAgents` | Yes |
| `OnlineAgentBackend` + `OnlineSessionStore` (the key's tool-calling loop, sessions as JSON files) | `codingAgents` | Yes: already calls `core/commons/jvmAndroid`'s `postChatCompletion` |
| `HostToolServer`, `AgentBackend`, `AgentEvent`, `PermissionRequest`, `TranscriptEntry`, `ContentBlock` | `agentCore` (Kotlin/JVM) | Almost: `ImageInput` uses `java.awt`; `LineTransport`, `ContainerExec`, `FileTrees` are processes and NIO |
| `ClaudeChat` (a session's state) | `codingAgents` | No: git, worktrees, push guards, containers, forks. Not worth porting for a chat with no files |
| `ClaudeCodeService` (sessions, CLI discovery, `settingsAssistant()`) | `codingAgents` | No |
| `ClaudeCodeChatScreen` (2,300 lines) | `codingAgentsUI` | No: bound to `ClaudeCodeService` and the coding features |
| `ScreenToolServer` (`screenshot`, `what_is_on_screen`) | `codingAgents` | No: Skia window captures. Stays a desktop extra |
| Settings card / "Ask the assistant" | `commonsUI` `AllSettingsScreen` | Shown only where `Route.ClaudeCodeSettingsAssistant` is registered (desktop) |
| `SdkMcpDispatcher` (MCP JSON-RPC over `HostToolServer`) | `claudeCodeClient` | Yes, pure JSON |

Bugs found on the way:

- **Phone-sized windows:** both Settings buttons call `DockController.ask`, which sets the panel to
  show over the screen, but only the rail and drawer shells draw `DockOverlayLayer`. The tap does
  nothing.
- **Codex never runs the assistant:** `CodexBackend.capabilities.hostTools = false`, so
  `ClaudeCodeService.assistantAgent()` skips it, and with no Claude Code and no key the assistant
  falls back to Claude Code anyway and fails.

## Design

### Modules

```
agentCore        KMP: jvm + android      agent protocol types, MCP dispatcher; JVM-only bits in jvmMain
  ↑
assistant        KMP: jvm + android      headless: tool servers, cards, transcript, key backend, AssistantChat
  ↑                     ↑
assistantUI      codingAgents            (desktop: Claude Code, Codex, workstreams, devices)
  ↑                     ↑
amethyst         codingAgentsUI → desktopApp
```

- **`agentCore` becomes multiplatform** (jvm + android). Everything stays in `commonMain` except
  what only a desktop does: `LineTransport`, `ContainerExec`, `FileTrees`, and `ImageInput`'s
  `java.awt` resizing (`jvmMain`). `SdkMcpDispatcher` moves here as `McpDispatcher` so the Codex
  bridge can use it too; `claudeCodeClient` keeps a thin alias.
- **New `:features:assistant`** takes the files above out of `codingAgents` with `git mv`, packages
  unchanged (as the 2026-12-06 move did), plus a new **`AssistantChat`**: one conversation's state
  (`ChatTranscript` rows, the reply being written, pending approvals with their `ApprovalCard`s,
  status, error), driven by any `AgentBackend`. It is a small `ClaudeChat` without the files: it
  starts or resumes the newest session in the assistant's folder, loads its history, sends, answers
  approvals, interrupts, starts over. `codingAgents` depends on `:features:assistant`.
- **New `:features:assistantUI`** holds the lean **`AssistantScreen`**: markdown replies, tool rows,
  approval cards (`ApprovalCardText` moves here), a composer, starter questions, "New conversation".
  It is registered for `Route.ClaudeCodeSettingsAssistant` and offered as the `ASSISTANT` dock panel
  by `AndroidAppRoot`. Strings stay in `commonsUI`'s `Res`.
- Why new modules and not `commons`: the 2026-12-06 split took the agent code out of `commons` to
  cut its compile; putting 10k lines back reverses that. The modules are leaves, like `codingAgents`.

### Picking the agent

An `AssistantAgents` list, ordered by the platform:

- Desktop: `ClaudeBackend`, `CodexBackend`, then `OnlineAgentBackend`; the first that is installed
  and can run host tools, else the key. With none, the screen says to add an AI key (Brainstorm ›
  AI) or install Claude Code or Codex, instead of failing to start a program.
- Android (and iOS later): `OnlineAgentBackend` only.

### The desktop in this change

The desktop keeps its assistant as it is (`ClaudeChat` in `ClaudeCodeChatScreen`, with image
attachments, model choice and the screen tools). Two fixes reach it: the Settings buttons on a
phone-sized window, and Codex as an agent. Moving the desktop onto `AssistantScreen` is the next
step once the lean screen has what the desktop one has (images, model choice); until then the two
share the tools, cards and backends, not the screen.

### Codex as an agent for the assistant

Claude Code gets the host tools in-process through its SDK MCP channel. Codex has no such channel,
so:

- `McpHttpServer` (agentCore `jvmMain`, the JDK's `HttpServer`): the host tools as a Streamable HTTP
  MCP server on `127.0.0.1`, a random port, behind a random bearer token, one per Codex connection,
  closed with it. JSON responses, no SSE: the tools return whole results.
- `CodexConnection.open` passes it in `thread/start`'s `config`, a map of dotted-path overrides
  (codex-rs `config/src/overrides.rs`): one `mcp_servers.<name>` entry per server with `url`,
  `http_headers.Authorization`, `default_tools_approval_mode = "approve"` (codex-rs
  `config/src/mcp_types.rs`, `AppToolApproval`) and a one-hour `tool_timeout_sec` so a call can
  wait on the user. The assistant's instructions go as `developerInstructions`.
- A Codex in a container gets no host tools: it can't reach the host's loopback.
- **The approval gate is on our side.** Before a tool that is not pre-approved runs, the bridge asks
  the chat through the connection's own `AgentEvent.ApprovalRequested` and waits for `respond`, so
  every post and payment shows its card whatever Codex's own approval settings are.
- With `onlyHostTools`, the connection declines Codex's command and file-change approvals and starts
  the thread read-only, so the assistant can't touch files.
  Codex has no setting we found that removes its shell and patch tools outright; read-only plus
  declining keeps them from changing anything.
- `CodexBackend.capabilities.hostTools = true`.

## Steps

1. This plan.
2. `agentCore` multiplatform; `:features:assistant` and `:features:assistantUI`; `AssistantChat` and
   `AssistantScreen`; Android registers the screen and the dock panel; the Settings buttons open
   the screen when the dock can't show the panel. Checked: `./gradlew test` for the touched
   modules, the desktop app at phone and wide sizes, Android on an emulator with an AI key.
3. Codex: `McpDispatcher` in agentCore, `McpHttpServer`, the gate, `hostTools = true`, and the
   no-agent message. Checked with tests that drive the HTTP server as an MCP client and a fake
   Codex; a live Codex run needs a machine with `codex` installed.

## Later

- **iOS.** `agentCore` and `:features:assistant` target jvm + android here. iOS needs their `commonMain`
  free of `java.io.File` (the session store, `AgentStartOptions.cwd`), `java.time` (Posting,
  Observer, Reading), `ConcurrentHashMap`/atomics and jsoup (the Observer's article text), and
  `postChatCompletion` moved out of `jvmAndroid` (it is OkHttp). Each has a KMP replacement
  (okio paths, kotlinx-datetime, `atomicfu`/a `Mutex`, Ktor), so it is a port, not a redesign.
- The desktop on `AssistantScreen`.
- Streaming replies and model choice on the key backend.
