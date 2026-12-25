# Converge platform duplicates on commons

Status: plan, nothing started. Written 2026-11-29 after the iOS work on `claude/hopeful-wright-ouytzx`
(PR vitorpamplona/amethyst#4938) left several features implemented once per platform.

## Relation to the 2026-10-17 review

[2026-10-17-platform-code-sharing-review.md](2026-10-17-platform-code-sharing-review.md) compared
Android with the desktop before iOS existed. This plan adds the third platform and the duplicates
the iOS work created. Its open items carry over unchanged: its C8 (one commons builder for the
app's wiring graph) is section 4 here, now with three copies; its C1 (Tor) is done, since
`TorManager` is shared in `core/commons/tor` and only the Tor runtimes differ. Its other items weren't
re-audited for this plan.

## Goal

Every rule that a second platform would write the same way is written once, in `commons`
(headless) or `commonsUI` (Compose). Platform modules keep only what is the platform itself:
the HTTP engine, web-view engines, camera, audio I/O, CallKit / ConnectionService, key storage,
schedulers, and process / window entry points (AGENTS.md, "Share vs keep platform-native").

## Constraint: OkHttp stays on JVM and Android

The tempting fix for the HTTP duplicates is "use Ktor everywhere", running Ktor on JVM and
Android over its OkHttp engine. This plan does **not** do that. On JVM and Android, OkHttp
already gives us what we tuned for: HTTP/2 multiplexing, one connection pool and dispatcher
per role client (`IRoleBasedHttpClientBuilder`: images, video, uploads, previews, NIP-05,
money, each through Tor or direct), `maxRequestsPerHost` limits, and okio bodies read without
extra copies. Ktor's OkHttp engine would put a coroutine adapter and `ByteReadChannel` copying
between our code and those pools on every request. The protocol code gains nothing from it.

Instead, the protocol logic moves to `commonMain` and is written against a **small HTTP port**.
JVM and Android implement the port directly on OkHttp, the same `Call` and `executeAsync` they
use today. iOS implements it on Ktor over NSURLSession, as now. This is the pattern quartz
already uses for its git client (`GitHttpTransport`; OkHttp in `OkHttpGitTransport`, Ktor in
`KtorGitHttpTransport`), and the one `UrlPreviewTransport`, `TrustProviderHttp`, `RangeSource`
and the OTS explorer port already follow in commons.

### The port

One port for the request/response shapes the duplicated clients need. Its interface is the
same on every platform; its implementation is per platform:

```kotlin
// core/commons/commonMain/.../service/http/HttpPort.kt
interface HttpPort {
    /** One request on the role's client for [url] (Tor or direct, pooled as today). */
    suspend fun <T> execute(request: HttpRequest, read: suspend (HttpResponse) -> T): T
}

class HttpRequest(
    val method: String,
    val url: String,
    val headers: List<Pair<String, String>>,
    val body: HttpBody? = null,             // bytes, or a sized streaming source for uploads
)

class HttpResponse(
    val status: Int,
    val headers: (String) -> String?,
    val body: okio.BufferedSource,          // OkHttp hands its own source over, no copy
)
```

- `body` is an okio `BufferedSource`, because okio is OkHttp's native I/O and is already
  in commons (`EmojiArchive` uses it). On JVM/Android, `response.body.source()` is passed
  straight through. On iOS, Ktor's channel is adapted to okio once, in the iOS implementation.
- Uploads stream from an okio `Source` with a known length, so the 100 MB-class Blossom uploads
  stay streamed on OkHttp as they are now. A progress callback wraps the source.
- The port picks the role client by URL exactly as each caller does today. Tor routing, the
  "required Tor but Tor is down" refusal (`TorUnavailableClient`) and pooling don't move.
- The port does not swallow errors: a status is returned, and a transport failure throws, as
  `GitHttpTransport` does. Each client keeps its own status mapping in common code.

### Performance gate

The JVM/Android path after the move is: the same OkHttp client, the same `Call`, plus one
interface call and one lambda. To show it didn't get slower:

- A JVM benchmark in `core/commons/src/jvmTest/.../service/http/` (opt-in, like the existing
  benchmarks) against a local MockWebServer. It runs the Blossom `list` and `upload` paths and
  the napplet blob fetch, old client against new: p50, p95 and allocations at 1, 8 and 64
  concurrent requests.
- Gate: the new path within 2% of the old at p50 and p95, and no extra per-request allocation
  beyond the port's request object.
- The Android feed scroll macrobenchmark (`bench/benchmark/`) is run once before and once after the
  Blossom move, since image and video loading share the role clients.

## Inventory and target

Line counts are from 2026-11-29. "Twin" means the same protocol logic implemented on each side.

### 1. HTTP protocol logic duplicated across OkHttp and Ktor (highest payoff)

| Feature | JVM/Android (OkHttp) | iOS (Ktor) | Duplicated logic | Target |
|---|---|---|---|---|
| Blossom BUD-01/02/04/09 | `service/upload/BlossomClient.kt` (462) | `service/upload/KtorBlossomClient.kt` (235) | upload, mirror with fallback, list, delete, HEAD, report, the 409 "already have it" hash rule, auth headers | `BlossomClient` in commonMain on `HttpPort` |
| Napplet blob HTTP | `napplet/blobs/OkHttpNappletHttp.kt`, `NappletBlobHttp.kt`, `NappletInetAddresses.kt` (432) | `napplet/blobs/KtorNappletHttp.kt` (249) | gateway fetch, size caps, content-type rules, private-address refusal | common `NappletHttp` on `HttpPort`; address classification stays per platform (port helper) |
| NIP-86 relay management | `relayManagement/Nip86Retriever.kt` (96) | `relayManagement/KtorNip86Retriever.kt` (88) | NIP-98 auth, JSON-RPC envelope, error mapping | common `Nip86Retriever` on `HttpPort` |
| Cordn Blossom HTTP | `cordn/BlossomCordnHttp.kt` (43) | `cordn/KtorCordnHttp.kt` (38) | thin; disappears once Blossom is common | delete both, use the common `BlossomClient` |
| Napplet upload gateway | `napplet/gateways/AccountNappletUploadGateway.kt` (87) | `napplet/gateways/KtorNappletUploadGateway.kt` (55) | Blossom rail upload | common, on the common `BlossomClient` |
| Media probes | `audio/MediaTrackProbe.jvmAndroid.kt`, `podcasts/PreviewTextFetch.jvmAndroid.kt` | `audio/MediaTrackProbe.ios.kt`, `podcasts/PreviewTextFetch.ios.kt` | range request + header sniffing | common on `HttpPort`; only decoding stays per platform if it uses a platform codec |

Already right, no change: `UrlPreviewTransport`, `TrustProviderHttp`, `RangeSource` and the OTS
explorer and block-height ports each have a common interface with thin per-platform transports
(50-80 lines). They can later be reimplemented on `HttpPort` to delete the transports, but they
don't duplicate protocol rules.

Steps, one PR each, Blossom first because it is the largest and best tested:

1. Add `HttpPort`, `OkHttpPort` (jvmAndroid, built from `IRoleBasedHttpClientBuilder`), and
   `KtorHttpPort` (nonJvmMain, built from `RoleBasedKtorClients`), with a shared contract test
   suite in commonTest run against MockWebServer on JVM and Ktor's MockEngine on iOS.
2. Move `BlossomClient` to commonMain on the port, keeping its public API (`BlossomBlobClient`)
   unchanged; delete `KtorBlossomClient` and the cordn twins. Run the benchmark gate.
3. Napplet blob HTTP, then the upload gateway.
4. NIP-86, then the probes.
5. Optional: the four already-ported transports onto `HttpPort`.

Verification for each step: the moved client's existing JVM tests, unchanged, against the
common class; the contract suite on both engines; `:iosApp:compileKotlinIosSimulatorArm64`;
`:commons:compileTestKotlinIosSimulatorArm64`; the benchmark gate where a hot path moved.

### 2. Call orchestration (Android runs a second copy)

- Android: `apps/amethyst/.../ui/call/session/CallSession.kt` (~930) drives WebRTC calls.
- Shared: `core/commons/.../nipACWebRtcCalls/media/MediaCallSession.kt`, a port of it, drives iOS
  through `CallMediaEngine` / `RtcPeer` / `CallAudioRouter`. Same state machine twice: answer
  routing, ICE buffering, the group-call mesh, renegotiation glare, hang-up on ICE failure.
- Target: Android runs `MediaCallSession` over an `org.webrtc` implementation of the engine
  ports. Screen share, the foreground service, the proximity sensor and PiP become hooks on
  the Android host, as CallKit and the audio router are on iOS. Delete `CallSession`.
- Verification: `MediaCallSessionTest` plus the existing `CallManagerTest`/`PeerSessionManagerTest`,
  then calls between two Android devices and Android↔iOS by hand. Needs a device: this one
  can't be proven in CI alone.

### 3. Browser session logic (Android, desktop, and now iOS)

- Android: `nappletHost` (~10.8k; `NappletBrowserActivity`, `BrowserChromeHost`,
  `NappletBrowserService`, `BrowserWebTools`, `BrowserDownloads`).
- Desktop: `apps/desktopApp/.../desktop/napplet` (~7.3k; `CefBrowserSession`, `BrowserDownloads`
  with `PageDownloads`, `WebPageScreen`).
- iOS: being built on `claude/browser-wip`, asked to put new platform-neutral pieces in commons.
- The chrome (browser pill, sheets, `PageLoadError`) is already shared in commonsUI. What is
  per platform but needn't be:
  - Download handling: filename sanitising (`safeName` exists in both `BrowserDownloads.kt`),
    MIME by extension, `data:` URL decoding, the offer/progress/cancel state.
  - Console log buffering and its sheet model.
  - History and favicon capture rules (when a visit counts, which icon wins).
  - Site permission decisions (camera, microphone, location) and the NIP-07 per-site trust
    policy, as rules separate from each engine's prompt plumbing.
  - Navigation state (title, URL, progress, can-go-back/forward, secure/insecure) as one
    `BrowserPageState` the chrome reads, fed by each engine.
- Target: a `core/commons/browser` session core (state + rules) with an engine port
  (`BrowserEngine`: load, back, forward, reload, stop, evaluate script, find) implemented by
  Android WebView, CEF and WKWebView. Each platform keeps its engine and its process/window
  host (Android's `:napplet` process stays, per AGENTS.md "Android Runtime Processes").
- Order: take the iOS branch's shared pieces as the seed, then move Android, then desktop,
  each behind its existing tests and a headless desktop run.

### 4. The app's wiring graph, three times

- `apps/amethyst/.../AppModules.kt` (1,759), `apps/desktopApp/.../app/DesktopAppModules.kt` (1,012) and
  `apps/iosApp/.../ios/IosAppModules.kt` (675) each build the same object graph: relay client and
  connectors, the role-based HTTP builders, caches, stores, Tor routing, and the services the
  screens reach through `AppServices`. A new service is wired three times, and each copy drifts
  (the review's C8 found this with two).
- Target: a `commons` graph builder that takes the platform's factories (HTTP engine, key
  storage, file system, Tor runtime, schedulers, audio and media engines) as one
  `PlatformFactories` argument and returns the shared graph. Each `AppModules` shrinks to its
  factories plus the services that are genuinely platform-only.
- Do it after section 1, because the HTTP port is one of those factories.
- Verification: each platform's startup (Android instrumented smoke test, the headless desktop
  run, the iOS app link in `build-ios-app`), and the existing module tests.

### 5. Smaller candidates (audit first, move if they hold up)

| Area | Where | What to check |
|---|---|---|
| Crash reports | Android, desktop, `apps/iosApp/.../IosCrashReports.kt` | report format and headline trimming written per platform; only the hook and the file location are platform |
| Calendar reminders | `apps/amethyst/.../service/calendar/CalendarReminderStores.kt`, `apps/desktopApp/.../service/calendar/DesktopCalendarReminders.kt` | which events remind and when, versus the OS scheduler |
| Scheduled posts | `DesktopScheduledPostStore.kt` versus Android's store | the core is already in `core/commons/scheduledposts`; check the stores aren't two persistence formats |
| Front page printing | `DesktopFrontPage.kt`, Android `FrontPageWorker` | layout/selection rules versus the platform print and scheduling |
| Platform shims | `AndroidAppPlatform` (408), `DesktopAppPlatform` (430), `IosAppPlatform` (381); `DesktopNotePlatform` (947), `IosNotePlatform` (431) | helpers implemented the same way on two platforms (URL handling, toasts, share text) that could be default members of the port |
| Audio rooms | `NestActivity` (Android), `IosNestRoomLayer` (iOS) | already shared behind `NestRoomHost`; only the shells remain, nothing to do |

Not candidates: web-view and media engines, camera, audio I/O, CallKit/ConnectionService/
foreground services, key storage (Keystore, Keychain, keyring), OS schedulers, the Tor
runtimes (Arti on Android/iOS, the desktop's; their manager, `TorManager`, is already shared),
and window/process entry points.

## Order and size

1. HTTP port and Blossom (step 1.1-1.2): about a week with the benchmark gate. Unblocks the rest of 1.
2. The rest of section 1: a few days.
3. Browser core: after the iOS browser lands, in three parts (iOS seed, Android, desktop).
4. Calls: needs device time; schedule with the next Android device-testing round.
5. The wiring graph (section 4): after section 1; about a week, one platform at a time.
6. Section 5 audit: half a day, then small PRs for whatever holds up.

## Risks

- **The port's okio adapter on iOS** copies once from Ktor's channel. That's no worse than
  today's iOS clients, which read Ktor bodies whole.
- **Behaviour drift during moves.** Each move keeps the public API of the class it replaces
  and its existing tests, unchanged, run against the common version.
- **The Android `:napplet` process.** Browser code reachable from it must not touch
  `Amethyst.instance`. The shared browser core must stay free of account state and get it
  over the existing IPC.
