# iosApp

The iOS shim over the shared app: the same `AmethystApp` (from `commonsUI`) that Android and the
desktop run. Plan and status: [`commons/plans/2026-10-09-ios-app.md`](../commons/plans/2026-10-09-ios-app.md).
This is step B0, the walking skeleton: a read-only `npub` login and the feeds.

| Where | What |
|---|---|
| `src/iosMain/…/ios/` | The Kotlin shim: `MainViewController()` (the entry Swift calls), the service graph (`IosAppModules`), and the ports the shared UI asks for (`IosAppServices`, `IosAccountViewModelHost`, `IosAppRoot`) |
| `xcode/project.yml` | XcodeGen spec for the app target; the Xcode project is generated from it, not committed |
| `xcode/Amethyst/<language>.lproj/InfoPlist.strings` | The translated permission prompts; the English ones are in `project.yml` |
| `xcode/Amethyst/AmethystApp.swift` | The Swift `@main`, which only hosts `MainViewController()` |

## Build

Compiling the Kotlin works on any host, Linux included:

```bash
./gradlew :iosApp:compileKotlinIosSimulatorArm64
```

Linking the framework and running the app need a Mac with Xcode and XcodeGen:

```bash
brew install xcodegen
cd iosApp/xcode && xcodegen && open Amethyst.xcodeproj
```

Xcode's pre-build step runs `./gradlew :iosApp:embedAndSignAppleFrameworkForXcode`, so pick a
simulator (Apple silicon) and press Run. The app links Arti, the Tor client, from the archives
committed in `libs/arti/<triple>/libarti.a`, the way Android ships `jniLibs/`: no Rust toolchain
is needed to build the app. Only a change to `tools/arti-build` needs rustup, to rebuild and
commit those archives (`tools/arti-build/README.md`, "iOS"). CI's `build-ios-app` job links the
framework and builds the project unsigned on every pull request.

## Tor (Arti)

The Rust Tor client from `tools/arti-build` is bound through a cinterop
(`src/nativeInterop/cinterop/arti.def`, Kotlin side in `src/iosArtiMain/…/ios/tor/ArtiNative.kt`),
set up on macOS hosts only; elsewhere `src/iosNoArtiMain` stands in and Tor reports unavailable.
`IosAppModules` runs the shared `TorService`/`TorManager` over it, and every connection picks its
route from the shared Tor settings: relays by `TorRelayState`, HTTP roles (images, video, previews,
money, NIP-05, uploads) by `RoleBasedKtorClients`, through Tor's SOCKS port on `localhost` or
direct. A request that must go through Tor while Tor is down fails rather than going direct.
Plan: [`commons/plans/2026-11-25-ios-tor.md`](../commons/plans/2026-11-25-ios-tor.md) (B12d). The
simulator tests link the same committed archives (`tools/arti-build/README.md`, "iOS"):

```bash
./gradlew :iosApp:iosSimulatorArm64Test                          # Arti lifecycle, no network
xcrun simctl boot <udid>                                         # HTTPS needs a booted simulator
./gradlew :iosApp:iosSimulatorArm64Test -Pamethyst.arti.network=true -Pamethyst.ios.testSimulator=<udid>
```

## Calls (WebRTC, CallKit)

Voice and video calls, one-to-one and group (NIP-AC), with the behaviour Android has: start one
from a DM (the chat's call buttons), ring, accept or decline, mute, speaker/Bluetooth, camera on and
off and switch, add a participant, hang up. Plan: [`commons/plans/2026-11-29-ios-calls.md`](../commons/plans/2026-11-29-ios-calls.md).

| Where | What |
|---|---|
| commons `nipACWebRtcCalls/` | The signaling state machine (`CallManager`) and, in `media/`, the media orchestration iOS runs (`MediaCallSession` over a `CallMediaEngine` port) |
| commonsUI `nipACWebRtcCalls/ui/` | The call screen Android and iOS both show (`CallScreen`), video drawn through `CallVideoSlots` |
| `src/iosMain/…/ios/call/` | `IosCallCoordinator` (opens a call's media, follows its state), `IosCallKit` (the CXProvider), `CallKitAvailability` (the China switch), the audio route, permissions, and `IosCallLayer` (the screen over the app) |
| `src/iosWebRtcMain/…/ios/call/` | The WebRTC binding: `RTCPeerConnection` per peer, camera capture, `RTCMTLVideoView` in Compose, `RTCAudioSession` under CallKit. Mac builds only; `src/iosNoWebRtcMain` stands in elsewhere and offers no calls |

**WebRTC** is Google's WebRTC prebuilt for iOS by [stasel/WebRTC](https://github.com/stasel/WebRTC)
(157.0.0, BSD-3-Clause), downloaded at build time and checked against its pinned SHA-256 by
`tools/webrtc-ios/fetch-webrtc-ios.sh` into `tools/webrtc-ios/out/` (git ignores it). Gradle's
cinterop task and XcodeGen's `preGenCommand` both run it, so `xcodegen` then Run is all it takes;
Xcode links and embeds `WebRTC.xcframework` (`xcode/project.yml`).

**CallKit** shows the system's ringing screen, the lock-screen call UI and the call pill; the app's
buttons go through it (answer, mute, end), it puts the call on hold for a phone call, and it owns
the audio session (`RTCAudioSession.useManualAudio`, enabled in `provider(_:didActivate:)`).
**CallKit is off in China**: on the China App Store storefront (`SKPaymentQueue.storefront`
country code `CHN`), `CallKitAvailability.isCallKitAllowed()` is false and no `CXProvider` is ever
made, because Apple removes apps using CallKit from that storefront. Calls there run on the app's
own call screen only, and an incoming call vibrates. The same fallback covers a call iOS refuses to
ring (Do Not Disturb, Focus).

**No PushKit**: there is no VoIP push server yet, so a call rings only while the app runs and its
relays are connected: in the foreground, or shortly after leaving it while iOS keeps the app
alive. An offer that arrives once the app is suspended is never seen, and the caller's call times
out after 60 seconds, as it does for an Android phone that is off. The `voip` background mode is
not declared.

## Audio rooms (nests)

NIP-53 audio rooms, as on Android: open one from the rooms list, the lobby, a room card or a live
bubble; hear the speakers, raise a hand, speak when promoted (the microphone permission is asked on
the first Talk), mute, chat, react and zap in the room, and leave. The room screen is the shared one
(commonsUI `nests/room/NestRoomScreen`); `nestsClient` runs moq-lite over quic-kmp's WebTransport
with AudioToolbox's Opus and AVAudioEngine.

| Where | What |
|---|---|
| `src/iosMain/…/ios/nests/IosNestRoomCoordinator.kt` | The shared `NestRoomCoordinator` (`commons` `nests/room/`: the room the user is in, one at a time, and its ViewModel store) with the play-and-record audio session, interruptions (a phone call, Siri) as audio-focus losses, the room's ViewModel over the iOS stack |
| `src/iosMain/…/ios/nests/IosNestRoomLayer.kt` | The shared `NestRoomLayer` (`commonsUI` `skikoMain`, the web's too) with the screen kept on: full screen in a window-filling dialog, or minimized to a card above the bottom bar (Android's Picture-in-Picture) with mute, open and leave |
| nestsClient `src/iosMain/…/audio/` | `AVAudioEngineCapture`/`AVAudioEnginePlayer` (restart themselves after an interruption or a route change), `AudioToolboxOpus*`, `RoomAudioSession` |

The `audio` background mode keeps a room playing with the screen off or the app in the background.
A network change (NWPathMonitor) recycles the room's QUIC session, as Android's foreground service
does. Not done yet: lock-screen controls (Now Playing), and a check on a device against nostrnests;
nothing of this has run on an iPhone yet.

## Browser (WKWebView)

The Browser tab, links in notes, pinned web apps and the omnibox open web pages in the app, as
`Route.WebPage` screens (a pinned app as `Route.WebApp`, with the bottom bar), drawn with the shared
browser chrome Android's browser windows use. Plan and the Android parity table:
[`commons/plans/2026-11-29-ios-browser.md`](../commons/plans/2026-11-29-ios-browser.md).

| Where | What |
|---|---|
| `src/iosMain/…/ios/browser/IosBrowserPage.kt` | One page: WKWebView and its delegates (navigation, errors, dialogs, camera/mic, downloads, popups, console, find), and the NIP-07 bridge per document (`browser:<origin>` through the shared routing and broker) |
| `src/iosMain/…/ios/browser/IosBrowserHost.kt` | The pages, the windows they open, favicons; the account's web storage, Tor route, broker and consent from `IosNappletHost` |
| `src/iosMain/…/ios/browser/IosWebPageScreen.kt` | The screen: `UIKitView` under the shared `BrowserPill`, find pill, console, error page, page cards and NIP-07 consent cards |
| `src/iosMain/…/ios/browser/IosWebLinks.kt` | The window's `UriHandler`: `http(s)` links to the in-app browser while someone is logged in |

Pages live in the account's `WKWebsiteDataStore` (the jar its nSites use) behind that store's SOCKS
router, so a page on Tor goes through Arti and, with Tor down, loads nothing (the proxy-down page);
WebRTC is taken away from a page on Tor. `NSAllowsArbitraryLoadsInWebContent` lets plain `http://`
sites load in the browser only.

A link the user follows inside a napplet or nSite opens here too (on Tor when the site is). A site's
location request goes through the shared site settings (the same per-site answers as the camera),
then Core Location; page info reads the certificate's issuer and expiry from its DER bytes; and a
leave the user starts (back, reload, an address, closing) asks the page's `beforeunload` first.

Napplets, nSites and webxdc apps open as `Route.NostrApp` screens under the same pull-down pill as
Android's (reload, the star, text size, Tor for a site, what it can access, site settings, Block /
Report, find in page and the console), and pinned to the bottom bar as tabs with the bar under them.
The console and find run in a content world of their own (`amethyst-napplet-tools`), never the
bridge's. What iOS can't do: add a page to the home screen, a Recents entry per site, and service
workers in nSites (WKWebView has them only for App-Bound Domains, which would take the bridges away).

## Assistant

The Amethyst assistant runs here as on Android: one conversation on the user's own AI key (NIP-FA,
Settings > AI agent), with the app's tools, from the side menu and, on an iPad wide enough for it,
the dock. `IosAppModules.assistant` keeps its conversation under Application Support. The shared
`agentCore`, `assistant` and `assistantUI` modules have iOS targets: paths are `AgentFile`, files go
through okio, and the HTTP calls (the completions, the Blossom tools' raw requests) use the
role-based Ktor clients. iOS has no screen tools (`what_is_on_screen`, screenshots), so the
assistant asks which note or person the user means.

## The Observer

The front page prints here as on the other platforms, on the same key and providers as the
assistant: `commons`' Ktor writer and the paper boundary they all share (`HtmlPaperBoundary`, on
Ksoup), wired in `IosAppModules.frontPagePrinters`. A print runs only while the app runs:
`IosFrontPagePrintHost` asks iOS for background time when one starts, so leaving the app mid-print
doesn't cut it off at once, but iOS ends that time after about 30 seconds. This install never takes
the morning edition (`installInfo = null`, so "Print from this device" stays off); a schedule set
here prints on a desktop or Android install that has the key. A debug run points the press at a
local relay with `AMETHYST_PRESS_RELAY` (`tools/desktop-run/README.md`).

## Notifications

There is no push yet, so iOS notifies only while the app's process runs: in the seconds between
leaving the app and iOS suspending it, and for as long as a room, call or video keeps it awake in the
background (the `audio` mode). Off by default; the switch in Settings > Notifications turns them on
and asks for the permission.

| Where | What |
|---|---|
| commonsUI `notifications/SystemNotificationAutoDispatcher` | What notifies and its text, the desktop's too: new events only (none from before the launch, none older than 30 s), nothing the account on screen shows already |
| commons `notifications/SystemNotificationRules`, `NotificationClickRules` | The Notifications tab's filter (mutes, Web of Trust, "Show Messages"), message requests, and what a tap opens |
| `src/iosMain/…/ios/notifications/IosSocialNotifications` | One dispatcher per loaded account, and the relay pool held connected in the background while notifications are on |
| `…/IosNotificationDispatcher`, `IosNotificationDeliverySettings` | `UNUserNotificationCenter`, and the settings section |
| `…/IosNotificationClicks` | The center's one delegate, for these and the calendar reminders. A notification's `userInfo` says what a tap opens and for which account |

A direct message or a private note says only "New encrypted message", never who or what, whatever the
privacy lock and the preview switch say. Not covered: accounts other than the one on screen (their
events are not subscribed), private group messages, badges, and inline reply. A notification goes away
once its post or chat is read in the app (`IosNotificationSubjects`).

## What is not wired yet

Each of these stays off on iOS, and names the plan step that fills it:

- **Push notifications** (B6): no APNs registration, Notification Service Extension or background
  catch-up, so nothing arrives once iOS suspends the app (see "Notifications" above for what does).
  Needs the push server's APNs work, outside this repo.
- **Links and sharing** (B7): the `nostr:` URL scheme, a share extension, and the share sheet
  (`ImageSharer`/`FileSharer`; sharing text copies it).
- **Calls without the app running**: there is no PushKit (no VoIP push server yet), so a call
  rings only while the app runs (see "Calls" above), and screen sharing in a call needs a
  broadcast extension the app does not have (its button is hidden).
- **Screens still in `jvmAndroid`** (A4): scan QR from a shared image, My Fitness, Now Playing settings, Resource usage, the HLS composer.
- **On-device AI and media extras** (B13): translation, the writing assistant, alt-text
  suggestions, the voice anonymizer, the trim preview, Cast, Routstr.
- **Git repositories** run on iOS (browse, issues, pull requests, merge), cloning over the Ktor
  client (`KtorGitHttpTransport`), which reads each response whole instead of streaming it; the
  "Check out locally" IDE links are hidden. They are not yet in the App Store listing.
- **Namecoin** (`.bit`) lookups: need an ElectrumX client over raw TLS sockets.
- **In-app wallets** (Cashu, on-chain) are off unless the build turns them on
  (`-Pamethyst.ios.inAppWallets=true`): App Store guideline 3.1.5(i) allows them only from an
  organization account, and the app ships from an individual one for now. NWC and wallet apps stay.
- **The NIP-82 software catalogue** ("App Store" in the menu) is left out on purpose: App Review
  rejects an app that offers a store of other apps (guideline 3.2.2(i)). Software app notes still
  render, and open as notes.
- A link to a screen iOS lacks opens the note it is about (a software app) or a notice that names
  no other platform (`UnavailableScreen`).
- A video that must go through Tor but would play off the video cache (HLS, a live stream) is
  refused with a message (B12e).

## App Store packaging

`xcode/Amethyst/PrivacyInfo.xcprivacy` is the privacy manifest (no tracking, no collected data,
the required-reason APIs with where each is called). `ITSAppUsesNonExemptEncryption` is false: the
app implements standard end-to-end encryption and Tor, declared exempt under an export exemption
whose filing has to stay current (`store/README.md`, "Export compliance"). The
first login accepts the terms of use, as on the Play build.

Release builds go to TestFlight from a maintainer's Mac with `scripts/ios-testflight.sh <tag>`: it
links, archives, signs with Xcode's cloud-managed signing and an App Store Connect API key, and
uploads. Not from CI: the release link needs more memory than GitHub's macOS runners have
(RELEASE_OPS.md, "App Store (iOS)"). The listing, the review notes, the answers App Store Connect asks for and the
guideline-by-guideline checklist are in [`store/README.md`](store/README.md).
