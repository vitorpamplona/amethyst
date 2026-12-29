# `amy mcp --app`: the in-app assistant's tools for any agent

_2026-12-29._

## Why

A coding agent in a quartz-only workstream probed relays with `nak`: the rule to use `amy` lived only
in Amethyst's `AGENTS.md`, and `amy mcp` had five read tools. The in-app assistant (`assistant/`)
already has about 200 typed tools, written over `commons` and the account. Serving those from `amy`
gives outside agents the app's own tools and lets `amy` drive the assistant's code headless, so one
tool set covers the in-app assistant, Android's App Functions and every MCP client.

## What is in

- `cli` depends on `:assistant` (headless: `commons` + `agentCore`, no Compose UI) and
  `androidx.lifecycle.viewmodel`.
- `commands/AppToolServers.kt` builds a `BaseAccountViewModel` on `ctx.account()` with
  `AmyAccountViewModelHost` (amy's sockets, OkHttp, relay stats and auth state; no uploader, Tor or
  notifications), as Android's `AssistantToolBridge` does, subscribes the account's
  `AccountFilterAssembler` as the apps' shell does, and binds the account, social, activities,
  config, posting, wallet, messages, reading, relay, Blossom and source servers.
- `commands/AppMcpTools.kt` serves them beside `NostrMcpTools` as one MCP server, tiered by the
  assistant's own specs: `readOnly` (`--app`), the new `AssistantToolSpec.privateReads`
  (`--allow-private`), everything else (`--allow-publish`). Names must not repeat (checked at
  start). An argument holding a private key is refused for every tool.
- `AmyMainDispatcherFactory.kt`: amy's `Dispatchers.Main`, one daemon thread, registered through
  `MainDispatcherFactory`. The view model launches on Main as it is built; Swing's dispatcher would
  start AWT.
- Tests: `McpCommandTest` (tiers, a post reaching the outbox relay, the private-key refusal).

## Checked by hand

Against `amy serve` with throwaway accounts, `AMY_LOCAL_ONLY=1`: reads (account, relay lists, own
notes, profile, thread, global feed, notifications, relay tests, `fetch_events`), writes (note,
follow, reaction, poll, status, relay write test; each found on the relay afterwards), a NIP-17 round
trip (`read_recent_messages`, `list_conversations` once the account subscription runs, `send_message`
read back by `amy dm list`), the tier gates and the private-key refusal.

## Uploads (2026-12-29)

`desktopApp`'s `DesktopMediaUploader` moved to `commons/jvmMain` as `JvmMediaUploader`, with the two
things that tied it to the UI as parameters: the decoder for what ImageIO can't read (the desktop
passes Skia's) and the failure text (the desktop passes its `Res` text), plus the NIP-96 client, which
lives in commonsUI. The desktop builds it with all three (`desktopMediaUploader`); amy with none, so it
uploads to Blossom only, and measures a WebP or AVIF with ffprobe (without ffmpeg, it goes up
with no `dim`). Its pipeline tests moved with it
(`JvmMediaUploaderVideoTest`, `JvmAudioUploadTest`, `JvmGifEditTest`). `McpCommandTest` sends a file
through `upload_file` to a stub Blossom server. This is step one of the uploader convergence: Android
keeps its own, and iOS and web keep `StillImageMediaUploader`.

## Gaps

| Gap | Why | Next step |
|---|---|---|
| NIP-96 uploads from amy, and WebP or AVIF sizes without ffmpeg | `HttpPortNip96` and the Skia decoder live in commonsUI | move `Nip96Client` to commons with typed notices instead of `Res` text |
| `schedule_post` and the scheduled list | `scheduledPostStore` is null in amy | a file store, and say that the server must keep running |
| Navigation, screen, settings screens, Observer, own server | need a screen, a printer or the platform's services | settings could come back as get/change without `open_settings_screen` |
| Approval cards and undo | the MCP client asks instead; `describe()` is not sent | send `describe()` as part of a call's text, if clients need it |
| Throwaway-key signing (NIP-46 probes) | the tools sign as the account | `amy event --sec` stays the way |
| Parity | nothing fails when an assistant tool is added that amy can't serve | a test listing every assistant tool as served or on a not-served list |
