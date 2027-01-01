---
title: "iOS vs Android: parity review"
type: review
status: findings; #1, #2, #3, #4, #5, #9, #10, #11 and #12 fixed 2026-12-04
date: 2026-12-04
owner: commons
consumers: iosApp, commons, commonsUI
parent: 2026-10-09-ios-app.md
---

# iOS vs Android: parity review (2026-12-04, `main` @ `031b7dad`)

A read of the whole iOS shim (`iosApp/`, the `iosMain`/`skikoMain`/`nonJvmMain` source sets of
`commons` and `commonsUI`, the Xcode spec) against the Android app, port by port, screen by
screen and service by service. It was a code read, not a device run. CI's `build-ios-app`,
`test-commons-ios` and `test-commonsui-ios` jobs are green on `main`.

**Verified** marks findings I reproduced by reading the code path end to end. The rest come from
the audit and cite where they were seen. Paths are shortened as:

- `IOS/` = `iosApp/src/iosMain/kotlin/com/vitorpamplona/amethyst/ios/`
- `CUI/` = `commonsUI/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/`
- `CUI-ios/` = `commonsUI/src/iosMain/kotlin/com/vitorpamplona/amethyst/commons/`
- `C/` = `commons/src/commonMain/kotlin/com/vitorpamplona/amethyst/commons/`
- `AND/` = `amethyst/src/main/java/com/vitorpamplona/amethyst/`

## Verdict

The shared UI carries iOS a long way. Of 310 routes, 293 are shared, and iOS registers every one
of them except five Android-only screens and the NIP-82 catalogue. The hard native pieces are
built: Keychain, Tor (Arti), WKWebView napplets and browser with NIP-07, WebRTC calls with
CallKit, audio rooms on QUIC, AVPlayer playback with PiP, AirPlay and Now Playing, camera, QR,
location and TTS.

What keeps it from "the same app as Android" falls into three groups:

1. **iOS-only defects in the wiring.** `IosAppModules` builds the graph by hand, so it misses
   pieces Android and desktop set: the zap receipt resolver, the cache host (NIP-11), the Cashu
   counter hook, the privacy lock, memory trimming and the scheduled-post store. Several of
   these lose data or weaken a security check (§1). Every one is the cost of A3b (one service
   graph) not being done: a shared `AppGraph` would have carried them over.
2. **The app stops existing when it leaves the screen.** iOS has no notifications, no URL
   schemes, no share extension, no background task and no share sheet. Android users meet these
   every day (§2.1–2.3).
3. **Media and platform extras.** These are video processing, NIP-96, PDF, translation and AI,
   the voice anonymizer, health and calendar (§2.4–2.8).

Nothing has been measured on a device: the B0 numbers and the B3 performance gate are still
open. The maintainer has run the app on a simulator since 2026-12-01 (`adbfc465`), so the iOS
plan's "nobody has seen the app on a simulator" is out of date.

## 1. Defects to fix first (iOS-only, found in code)

| # | Defect | Effect | Evidence | Fix |
|---|---|---|---|---|
| 1 | ~~**Scheduled posts are signed and dropped**~~ **Fixed 2026-12-04** (verified) | The composer shows Schedule (`CUI/ui/screen/loggedIn/home/ShortNotePostScreen.kt:863-865`). `storeScheduledPost` returns at `host.scheduledPostStore ?: return` (`ShortNotePostViewModel.kt:1446`) because `IosAccountViewModelHost` does not override it (default `null`, `C/viewmodels/AccountViewModelHost.kt:93`). The callback then deletes the draft (`:1399-1400`). The post is lost with no message. | `IOS/IosAppModules.kt:516-517` builds a store that the host never exposes, and nothing on iOS publishes from it | Hide `ScheduleAtButton` when `host.scheduledPostStore == null`, as the B13 decision said (`AppPlatform.supportsScheduledPosts`). Make `storeScheduledPost` fail loudly rather than return. Later, publish due posts on launch, on resume and from a `BGAppRefreshTask`. **Done, as B13 decided:** the composer offers Schedule only when the host has a store (`ShortNotePostViewModel.canSchedulePosts`), and a scheduled send that reaches a host without one signs nothing and keeps the draft. iOS withdraws `Route.ScheduledPosts`, which takes the drawer row and a pinned bar slot with it. Publishing on iOS stays a later decision |
| 2 | ~~**Zap receipts credited without validation**~~ **Fixed 2026-12-04** (verified) | `cache.lnurlEndpointResolver` is never set on iOS, so `EventCache` takes its "legacy" branch and credits every receipt on its signature alone (`C/model/cache/EventCache.kt:3214-3221`). Anyone can forge zap totals on iOS. | Android `AND/AppModules.kt:759`, desktop `DesktopAppModules.kt:394`, iOS has no counterpart. There is no Ktor `LnurlEndpointResolver` | A Ktor `LnurlEndpointResolver` in `commons/nonJvmMain` (the Ktor LNURL transport exists), set in `IosAppModules` on the money role. **Done:** the resolver is now shared, `HttpLnurlEndpointResolver` (`C/service/lnurl/`) over the existing `LnurlHttpTransport` (OkHttp on Android and desktop, Ktor on iOS); all three apps pass it to `attachShell`, which will not compile without it |
| 3 | ~~**No cache host, so no NIP-11 at all**~~ **Fixed 2026-12-04** (verified) | `cache.appHost` is never set on iOS. The default host fetches nothing (`OfflineNip11Cache`, `C/model/cache/LocalCacheHost.kt:74,120`), so: `relaySelfPubKey` is always null and **every user-signed NIP-29 39000-series event is accepted as relay-signed** (`EventCache.kt:2597`). Relay info screens and relay limits are empty. NIP-95 blobs stay in RAM. No duplicate-event stats feed the anti-spam filter. | Android `AND/AppModules.kt:721` (`AmethystLocalCacheHost`); nothing on iOS | A shared `LocalCacheHost` in `commons` over a Ktor `Nip11Fetcher`, an okio NIP-95 store and `RelayStats`. Set it in `IosAppModules`. **Done:** one `AppLocalCacheHost` (`C/model/cache/`) replaces `AmethystLocalCacheHost` and `DesktopLocalCacheHost`. NIP-11 is fetched by the shared `HttpNip11Fetcher` over a per-relay transport (`OkHttpNip11Transport`; `KtorNip11Transport` on iOS, routed through Tor per relay) |
| 4 | ~~**Cashu fails after a fresh login or sign-up**~~ **Fixed 2026-12-04** (verified) | The iOS `SessionHooks` does not override `cashuCountersFor`, so new accounts get `UnavailableCashuKeysetCounterStore`. The KDoc at `C/account/AccountSessionManager.kt:414-418` says what that does: "the default refuses to mint", so every receive fails until the app restarts. The in-app wallets are on by default since `2a1cb94c`. | `IOS/IosAppModules.kt:617-625` vs `AND/AppModules.kt:1116`, `DesktopAppModules.kt:840` | Override the hook with the store `StoreAccountSessionStore` uses for saved accounts. **Done**, and `AccountSessionHooks.cashuCountersFor` no longer has a default, so an app's hooks do not compile without it (tests use `AccountSessionHooks.None`) |
| 5 | ~~**Privacy lock missing** (verified)~~ **Fixed 2026-12-04** | `IosAppRoot` does not override `privacyLockSettings` (default null), so `PrivacyLockHost` skips the gate (`CUI/ui/privacylock/PrivacyLockGate.kt:70`). The settings row opens "not available". Face ID itself (`DeviceAuthenticator.ios.kt`) is real but unused for the lock. | `CUI/ui/app/AppRoot.kt:153`; Android `AndroidAppRoot.kt:130` | A `DataStorePrivacyLockSettings` (desktop has one, `DesktopAppModules.kt:272`) passed through `IosAppRoot`. **Done:** `IosAppModules.privacyLockSettings`, read before the first frame, through `IosAppRoot`. A shared `PrivacyLockState.onReturnToForeground()`, run by `PrivacyLockHost` on ON_START, locks at once when the idle time ran out while the app was suspended and its timer did not run |
| 6 | **Secrets visible in screenshots and the app switcher** (verified) | `HideFromScreenshots` is a no-op on skiko (`commonsUI/src/skikoMain/.../ui/components/HideFromScreenshots.skiko.kt:27`). The nsec reveal and DMs show in screenshots, recordings and the app-switcher snapshot. Plan B2 called for the secure-text-field layer. | — | The `UITextField.isSecureTextEntry` layer trick under the Compose view while a `HideFromScreenshots` is composed, and a blur cover on `willResignActive` |
| 7 | **LocalCache is never pruned** (verified) | iOS builds no `MemoryTrimmingService`. Memory warnings trim only the ViewModel feeds. Android (`AND/AppModules.kt:1265`) and desktop (`DesktopAppModules.kt:873`) prune `LocalCache`. On iOS a long session grows until jetsam kills the app. | `IOS/IosMemoryWarnings.kt`, `IOS/IosAccountViewModelHost.kt:55` | Build `MemoryTrimmingService(cache)` and drive it from memory warnings and background entry. Trim Coil's memory cache on the same signal |
| 8 | **Nothing is flushed or finished on background** (verified: no `beginBackgroundTask` anywhere) | Android flushes Marmot receive state in `MainActivity.onStop` (`Account.kt:1370-1382`); iOS never does (`IOS/IosAppLifecycle.kt:66-70`). A post, upload, PoW job or publish in flight when the user swipes away is suspended within seconds and may be lost. PoW has no checkpoint store or restorer on iOS (`IOS/IosAppModules.kt:519-521`). | — | On `didEnterBackground`: flush Marmot state, wrap in-flight publishes, uploads and PoW in `UIApplication.beginBackgroundTask`, and checkpoint PoW jobs as desktop does (`PowJobRestorer`) |
| 9 | ~~**Image crop tool offered and always fails**~~ **Fixed 2026-12-04** (verified) | `canCrop` defaults to true, but `cropImage` defaults to null (`C/service/uploads/MediaUploader.kt:100-104,159`), so the Studio's Crop ends in `CROP_FAILED`. The avatar/banner crop instead hands over the uncropped picture (`ImageCropDialog.kt:146-150`). | `IOS/IosMediaUploader.kt` overrides neither | Implement `cropImage` with `CGImageCreateWithImageInRect` + ImageIO (the transcoder already decodes), or return `canCrop = false`. **Done:** `IosImageTranscoder.crop` draws the oriented picture into a crop-sized UIKit canvas (orientation applied, no metadata, PNG kept, else JPEG 92, at most 16 MP as on Android) |
| 10 | ~~**Settings that do nothing on iOS**~~ **Fixed 2026-12-04** | "Mirror to all servers" and BUD-05 "optimize" show in media-server settings (`CUI/ui/actions/mediaServers/AllMediaServersLIstView.kt:217,373`), but `IosMediaUploader` has no mirroring (verified). The calendar-reminder toggle schedules nothing (`setCalendarRemindersScheduled` no-op). The "Translations" row shows with no translator behind it. | — | Implement or hide behind the platform flag, so App Review's 2.1 (completeness) does not find a dead control. **Done:** mirroring is shared (`C/service/upload/blossom/BlossomUploadMirror.kt`; Android and the desktop run it too); "optimize" sends to BUD-05 `/media` on the chosen server, never an encrypted blob, and hashes what the server serves; reminders are booked ahead as local notifications (`IOS/calendar/IosCalendarReminders.kt`) and a tap opens the appointment; the Translations screen is withdrawn until a translator lands |
| 11 | ~~**Dead share buttons**~~ **Fixed 2026-12-04** | `FileSharer.ios.kt:42` is a no-op, which kills the calendar `.ics` export, "add to phone calendar" (it falls back to the `.ics` share, `PhoneCalendar.ios.kt:29`) and the relay ZIP export. Audio "save" goes through the video-only Photos call (`IOS/playback/IosPlaybackPlatform.kt:514`), so it likely fails. | `CUI-ios/ui/components/FileSharer.ios.kt` | `UIActivityViewController` for files (see §2.2). **Done:** `CUI-ios/ui/components/IosShareSheet.kt` shares a file from a temp folder it removes when the sheet closes; the relay ZIP is a stored zip built in common code (`C/util/StoredZip.kt`); audio goes to Files through the document picker |
| 12 | ~~**Uploads to NIP-96 servers fail** with "Blossom only"~~ **Fixed 2026-12-04** | A user whose server list holds a NIP-96 server (the default lists may) gets an error. AES-GCM is the only cipher; any other gets the same misleading text (`IOS/IosMediaUploader.kt:176,195`). | — | NIP-96 over Ktor in `commons/nonJvmMain` (the converge plan's `HttpPort` would share Android's). **Done:** the NIP-96 logic is common (`CUI/service/uploads/nip96/Nip96Client.kt`) over a transport (OkHttp, or `IOS/KtorNip96Transport.kt`); iOS verifies what the server serves as the desktop does. Any cipher encrypts, as on Android |

## 2. Parity gaps by area

Status: **done** · **partial** · **missing** · **hidden** (behind a flag on purpose) · **impossible** (iOS gives apps no way; design alternative named).

### 2.1 Notifications and background work (the largest gap)

| Android | iOS | Evidence | To close |
|---|---|---|---|
| Push (FCM / UnifiedPush), decrypt gift wraps, enrich, render | **missing** | No APNs, no entitlements file, no Notification Service Extension. `project.yml` has one target and `UIBackgroundModes: [audio]` | B6: the push server's APNs path (outside this repo), `remote-notification` mode, an NSE target sharing a Keychain group, and `PushWrapDecryptor`/`NotificationEnricher`/renderers moved to `commons` first |
| Always-on relay listener (`NotificationRelayService`), boot/watchdog receivers, QS tile | **impossible** | — | APNs + NSE |
| **Local notifications while the app runs** | **works** (2026-12-27; not yet run on a device) | `IOS/notifications/IosSocialNotifications.kt`, on the desktop's dispatcher, now shared (`CUI/notifications/SystemNotificationAutoDispatcher.kt`) | Mentions, replies, zaps and direct messages (never their text or sender) while the process is alive, off until turned on in Settings > Notifications. The relay pool stays connected in the background while they are on. Left: other accounts than the one on screen, the NWC payment watcher and `MarmotGroupNotifier` (still `None`) |
| Catch-up worker (`NotificationCatchUpWorker`) | **missing** | No `BGTaskScheduler` | `BGAppRefreshTask` running the catch-up, then local notifications. Best effort, but it needs no push server. This and the row above give iOS useful notifications before B6 lands |
| Inline reply, conversation shortcuts, channels | missing | — | `UNTextInputNotificationAction`, `INSendMessageIntent` donation (communication notifications), thread identifiers |
| Dismiss notifications when read | no-op | `IOS/IosAccountViewModelHost.kt:96-97` | `removeDeliveredNotifications` once notifications exist |
| Notification settings (delivery, categories, provider prompt) | partial (on/off and preview) | `IOS/notifications/IosNotificationDeliverySettings.kt` | Categories and the provider prompt come with push |
| Scheduled posts | **broken** (§1 #1), then hidden | — | Hide; later publish on launch or resume and from `BGAppRefreshTask` |
| PoW mining in background | partial (foreground only) | — | `beginBackgroundTask` (~30 s) + `BGProcessingTask`, checkpoints (§1 #8) |
| Blossom sync / upload services | partial (foreground only) | — | Background `URLSession` upload tasks for large files |
| Calendar reminders worker | missing | `setCalendarRemindersScheduled` no-op | `UNCalendarNotificationTrigger`s: exact-time local notifications iOS fires itself, no background run needed |
| Trust-network daily sync | missing | `syncIfStale` never called on iOS (Android `AppModules.kt:1074`, desktop `DesktopAppModules.kt:973`) | Call it on foreground, as desktop does, and from `BGAppRefreshTask` |
| Front page printer | **done** (foreground; no morning edition) | `IOS/IosAppModules.kt` `frontPagePrinters`, `IOS/IosFrontPagePrintHost.kt` | Printed on the Ktor writer and the common `HtmlPaperBoundary` (Ksoup). A morning edition from this device would need a `BGProcessingTask` |
| Routstr | missing | `RoutstrApi.ios.kt` throws `UNSUPPORTED` | Ktor port of the OkHttp calls |

### 2.2 Links, sharing, clipboard

| Android | iOS | Evidence | To close |
|---|---|---|---|
| `nostr:`, `amethyst:`, `nostrconnect:`, `nostr+walletconnect:` links | **missing** | No `CFBundleURLTypes`; `AmethystApp.swift` has no `onOpenURL` | URL types in `project.yml` + `onOpenURL` → `MainViewController` → the shared intent router Android's `AndroidAppRoot` uses (move its parsing to `commons`). **Small and high value**: wallet-connect and signer hand-offs from other apps need it |
| https App Links (njump, iris, primal, yakihonne, …) | mostly impossible | — | Universal links need an AASA file on the domain, so only `amethyst.social` is feasible |
| Share targets (post, DM, picture, short, video, highlight, scan QR) | **missing** | `CUI-ios/actions/uploads/SharedMediaResolver.ios.kt:41-44` | Share Extension + App Group, handing off by URL scheme (needs the row above) |
| Share out: text | partial (copies to clipboard) | `TextSharer.ios.kt` | `UIActivityViewController` |
| Share out: image, file, note as image | files **done** (§1 #11); image and note as image still missing | `ImageSharer.ios.kt:30-49`, `FileSharer.ios.kt:42` | The same `UIActivityViewController`; one presenter already exists in `IOS/browser/IosBrowserFiles.kt:42` and `IosPlaybackPlatform.kt:429` |
| Save image to gallery | missing (videos only) | `IosPlaybackPlatform.kt:389-409` | `creationRequestForAssetFromImage` in the image viewer |
| Keyboard / paste image into composer | missing | `ImageContentReceiver.ios.kt:26` | Paste action reading `UIPasteboard.image` |
| Sensitive clipboard (nsec) | partial (plain copy) | `ClipboardExt.ios.kt:41` | `UIPasteboard.setItems(…, options = [.localOnly: true, .expirationDate: …])` |
| Open/save document (Cordn backup, Studio) | missing | `FileBytesAccess.ios.kt:27` (`None`) | `UIDocumentPickerViewController` in export and open modes |
| Launcher shortcut "Scan QR" | missing | — | `UIApplicationShortcutItems` + the URL handler |
| NFC `nostr:` tags | missing | — | Core NFC NDEF reader (entitlement + usage string) |
| Pinned web-app home-screen shortcuts | impossible | — | Hidden (`hasAddToHomeScreen = false`) |

### 2.3 Signers and identity

| Android | iOS | Evidence | To close |
|---|---|---|---|
| NIP-55 external signer login | impossible | `externalSignerFactory` null | NIP-46 login works (`IOS/IosAppPlatform.kt:116-131`) |
| Amethyst as NIP-46 bunker (connected apps, consent) | partial (while in the foreground) | `Nip46ConsentDialogs` in `IOS/IosAppRoot.kt` | Local notifications for consent while alive. Push wake needs server work |
| Signer-app picker for `nostrconnect:` | partial (opens a scheme, no list) | `nostrConnectApps` empty | List known iOS signer apps by `canOpenURL` |
| Incoming login keys via intent | no-op | `IncomingLoginKeys` | Comes with URL schemes |
| Namecoin `.bit` NIP-05 | **missing** | `IOS/IosAppServices.kt:94-105` (stub, "A2") | ElectrumX over Network.framework TLS, or Ktor raw sockets |

### 2.4 Media capture and upload

| Android | iOS | Evidence | To close |
|---|---|---|---|
| Pickers, camera, documents | done | `CUI-ios/actions/uploads/*` | — |
| Voice messages (AAC m4a) | done | `IOS/playback/IosVoiceRecorder.kt` | — |
| Image compression, EXIF/GPS strip, blurhash, dims | done | `IOS/IosImageTranscoder.kt` | Compression preview missing |
| **Video compression, H.265, GIF→MP4** | **missing** | `MediaUploader.kt:187` default `Unsupported`; flags ignored | `AVAssetExportSession` presets (HEVC available). This is the biggest upload gap: a raw iPhone 4K video goes up as is |
| Video metadata stripping | partial (asks the user) | `IosMediaUploader.kt:129-130` | A passthrough export drops location metadata |
| Video thumbnail, dimensions, blurhash | missing | `VideoThumbnail.ios.kt:29`; `IosMediaUploader.kt:131` | `AVAssetImageGenerator` frame + the existing image hash code |
| Video trim, GIF crop/trim, trim preview | hidden | `MediaUploader` flags false; `canPlayTrimPreview` false | `AVAssetExportSession.timeRange`; AVPlayer for the preview |
| Image crop | **broken** (§1 #9) | — | — |
| HLS composer (`NewHlsVideo`) | hidden | Android-only screen (783 lines) | Screen to `commonsUI` behind a `MediaTranscoder` port; `AVAssetWriter` segmenting |
| NIP-96 upload | **done** (§1 #12) | — | — |
| Mirror to all servers, BUD-05 optimize | **done** (§1 #10) | `IosMediaUploader.kt` | — |
| Voice anonymizer | hidden | `canAnonymizeVoice` false | The `PitchShifter` is common; add `AVAudioFile` decode and AAC encode around it |
| Audio tag probe (music/podcast composer) | missing | `probeAudioFile` null | `AVAsset.commonMetadata` |
| Saved drawing backgrounds | missing | `drawingBackgroundsDir` null | Pass `filesPath / "drawing_backgrounds"` |

### 2.5 Playback and viewing

| Android | iOS | Evidence | To close |
|---|---|---|---|
| Feed video, HLS, live, audio, speed, tracks, spectrum, cache, AirPlay, Now Playing | done | `IOS/playback/*` | — |
| Player pool decoder ceiling | partial | `IosPlayerPool.kt:60` (warm limit only); `pauseAllButAudible` (`:126`) never called | Cap simultaneous playing players as `SimultaneousPlaybackCalculator` does |
| PiP on leaving the app | partial (button only) | `PictureInPictureAndAirPlay.kt` | `canStartPictureInPictureAutomaticallyFromInline = true` |
| Encrypted DM video/audio | partial (decrypt whole file first) | `DecryptedMediaFiles.kt:54` | Stream through the existing `AVAssetResourceLoaderDelegate` |
| Animated avatars | missing | `AnimatedImageAutoPlay.ios.kt` | Reuse `IosAnimatedMedia` |
| PDF preview and reader | **missing** (opens externally) | `NotePlatform.kt:95-105`; PDF composables in `commonsUI/jvmAndroid` | A4's `PdfRenderer` port on PDFKit; move `PdfViewerContent`/`PdfPreviewCard` to `commonMain` |
| NIP-95 inline files | done 2026-12-04 | `AppLocalCacheHost` spills blobs to `filesPath/nip95` | — |
| `blossom:` URIs (BUD-10), auth-gated Blossom (Buzz) | missing | `blossomServerFinder` None; `IOS/IosImageLoaderSetup.kt:49` | Ktor `BlossomServerFinder` + the read-auth interceptor as a Coil/Ktor plugin |
| Encrypted CORD-02 community images | missing | `rememberConcordImageModel` default | Reuse `EncryptedBlobFetcher` |
| LaTeX equations | shows raw LaTeX | `IOS/IosRichTextPlatform.kt:47` | Port `LatexEquation` to `commonMain` (or a skiko renderer) |
| Media volume swipe | impossible | iOS forbids setting volume | `MPVolumeView` slider if wanted |
| Google Cast | hidden (AirPlay instead) | `isCastingAvailable` false | Optional: Google Cast iOS SDK (B13) |
| Cart player keep-awake/immersive | no-op | `CartPlayerPlatform.skiko.kt:28` | `isIdleTimerDisabled` (already used by keep-awake) |

### 2.6 Calls and audio rooms

| Android | iOS | Evidence | To close |
|---|---|---|---|
| Calls while app runs, CallKit, China fallback | done (not run on a device against Android) | `IOS/call/*` | The device test in `2026-11-29-ios-calls.md` |
| Incoming calls when suspended | **missing** | No PushKit, no `voip` mode | B10 + the push server |
| Screen share | missing (hidden) | `IOS/call/IosCallLayer.kt:82` | Broadcast Upload Extension + App Group |
| Ringback / ringtone on the no-CallKit path; ICE restart on network change | missing | calls plan "Remaining" 3–4 | `NWPathMonitor` → `restartIceOnAllPeers`; bundled tones |
| Audio rooms | done (not run on a device) | `IOS/nests/*` | Lock-screen controls (hook `NowPlaying.kt`); a nostrnests run; an IPv6/NAT64 check of quic-kmp's POSIX UDP sockets (App Review tests on NAT64) |

### 2.7 Screens and settings

Routes iOS lacks (they show `UnavailableScreen` and are hidden by `canOpen`):

| Route | Android source | Lines | To close |
|---|---|---|---|
| `MyFitness` (+ `FitnessDashboard`, goals, detected-workout carousel) | `AND/ui/screen/loggedIn/workouts/…`, `commonsUI/src/jvmAndroid/…/fitness/` | 299 + 762 + 171 + 313 | Move to `commonMain` behind a health port; HealthKit on iOS |
| `NewHlsVideo` | `AND/ui/screen/loggedIn/video/hls/NewHlsVideoScreen.kt` | 783 | §2.4 |
| `ScanQrImage` | `AND/ui/screen/loggedIn/qrcode/ScanQrImageScreen.kt` | 211 | Live scanner already imports from Photos (`IosQrScannerDialog.kt:335`); needed only for the share target |
| `NowPlayingSettings` | shared screen, Android-only access port | — | Impossible as designed (other apps' notifications). Apple Music only via `MPMusicPlayerController` |
| `ResourceUsage` | `AND/ui/screen/loggedIn/settings/ResourceUsageScreen.kt` | 734 + 176 | Memory and network counters only; MetricKit |
| `SoftwareApps`, `SoftwareAppDetail` | shared | — | Withdrawn on purpose (guideline 3.2.2(i)) |

Shown but weaker: `FrontPage` and `RoutstrSetup` show "unsupported". `PrivacyLockSettings` shows "not available" (§1 #5). `NotificationSettings` shows the on/off switch and the preview, no categories. `NamecoinSettings` actions go to `None`. Relay info has no health or latency (`relayHealth` null, no `RelayLatencyMonitor`), and relay NOTIFY messages are never shown (no `NotifyCoordinator`; desktop has one, `DesktopAppModules.kt:430`).

Hidden entry points with no iOS replacement yet: translate note and "copy translated", the writing assistant, alt-text suggestions, the voice anonymizer, the deck layout, the in-app language picker (iOS uses the system per-app language), and "check out locally".

### 2.8 On-device AI and translation

| Android (play) | iOS | To close |
|---|---|---|
| ML Kit translation + language ID | missing (`TranslationPlatform.None`, `IOS/MainViewController.kt:91-97`) | `NLLanguageRecognizer` (Kotlin cinterop) for language ID. Apple's Translation framework is Swift-only (`TranslationSession`, iOS 17.4+/18), so it needs a Swift bridge object handed to Kotlin at startup |
| ML Kit GenAI proofread/rewrite | missing | Foundation Models (iOS 26, Apple Intelligence devices), Swift bridge, hidden elsewhere |
| ML Kit image labels (alt text) | missing | Vision `VNClassifyImageRequest` (cinterop) |
| AppFunctions (agent) | missing | App Intents (Swift) |

### 2.9 Networking and money

| Android | iOS | Evidence |
|---|---|---|
| Per-role Tor routing | done; fails closed when Tor is down (stricter than Android) | `RoleBasedKtorClients.kt` |
| Onion-Location rewrite, SurgeDns, pool tuning | missing | — |
| Buzz invite minting | missing (`BuzzInviteMint.ios.kt` throws; its "no HTTP client" comment is stale) | `C/actions/BuzzInviteMint.ios.kt:27-32` |
| Marmot history blobs, Marmot emoji media | missing (null; "no Blossom client" comments are stale: `KtorBlossomClient` is wired) | `MarmotHistoryBlobs.ios.kt:27`, `MarmotEmojiMediaPort.ios.kt:27` |
| Pay-to app probe (bitcoin:, monero:, payto:) | partial (lightning only) | `payToApps` None; `LSApplicationQueriesSchemes` lists `lightning`, `nostrconnect` |
| Relay-group deletion and admin caches across restarts | missing | `AND/AppModules.kt:426-431` |
| Geohash live relay loader | missing (built-in list only) | `AND/AppModules.kt:724` |

## 3. Platform packaging

- **Xcode spec** (`iosApp/xcode/project.yml`): one target, no extensions, no entitlements file, no
  `CFBundleURLTypes`, no `BGTaskSchedulerPermittedIdentifiers`. Notifications, links, sharing,
  screen share and push all need these first. Adding an App Group and a Keychain access group now
  costs nothing and unblocks every extension later.
- **Permission prompts are English only.** The usage strings live in `project.yml`, with no
  `InfoPlist.strings` per language, while the app itself is localized
  (`CFBundleLocalizations`). B15 lists this; it is not done.
- **iPad:** `rememberEnterSendsMessage` is always false (`EnterSendsMessage.ios.kt:27`), so a
  hardware keyboard's Enter never sends. The shared keyboard shortcuts (submit, dock, menus)
  exist in `commonMain`; whether Compose iOS delivers them from an iPad keyboard is unchecked.
  Pointer hover and Stage Manager sizes are unchecked too. The deck is off.
- **`ScopedViewModelStore` is a pass-through on iOS** (`ScopedViewModelStore.ios.kt:25-29`), so a
  screen's ViewModels live only as long as its composition. Check on a device whether going back
  rebuilds a screen's state (feed position, loaded threads) where Android keeps it.
- **Crash reports** catch Kotlin exceptions only (`IOS/IosCrashReports.kt`). Native and Swift
  crashes (WebRTC, Arti, UIKit) need MetricKit's `MXCrashDiagnostic`.
- **Backups:** `BackupExclusion` covers some files. The rest of Application Support (account
  stores, napplet data) goes to iCloud backups. Android sets `allowBackup=false`. Decide.
- **Stale text:** `IOS/IosNotePlatform.kt:80-86` (link previews "still links", they are real),
  `IOS/IosAppPlatform.kt:85-89` (sharing "until B4, B5 and B7"), `iosApp/store/README.md` "What
  may still come back" (audio rooms "not in this build"), and the iOS plan's status line (wallets
  are now on by default; the simulator has been run).

## 4. Not measured (the plan's gates)

- **B0 / B3 numbers**: framework link time and size, cold start, feed scroll frame time, memory
  after 10 minutes, GC pauses, ingest throughput, against a recorded corpus. With §1 #7 (no
  pruning) open, the memory number would mislead; fix that first.
- **Compose iOS feel**: text selection, IME (Japanese and Chinese input in the composer), scroll
  physics, VoiceOver labels and focus order, Dynamic Type. Nothing in the code reads the iOS
  content-size category.
- **Device runs**: calls against Android, audio rooms against nostrnests, Tor on real hardware
  and Arti's memory, the browser test list (`2026-11-29-ios-browser.md` "Not run"), App Review
  on NAT64.

## 5. Why the wiring keeps drifting, and the structural fix

Six of the twelve defects in §1 (#2, #3, #4, #5, #7, and the missing WoT sync, NOTIFY and relay
health) are pieces `AppModules` or `DesktopAppModules` set and `IosAppModules` never learned
about. The converge plan (`2026-11-29-converge-platform-duplicates.md`) is not started: there is
no `PlatformFactories`, and the three graphs grew since it was written (desktop 1,012 → 1,039
lines, iOS 675 → 688). Each new shared service is now wired three times, and iOS is the copy
nobody runs daily.

Until A3b lands, a cheap guard: a `commonTest` that builds each graph's `LocalCache` and asserts
the invariants a shim must set (`lnurlEndpointResolver != null`, `appHost !== LocalCacheHost.Default`,
the session hooks give a working Cashu store, a privacy-lock store exists). An iOS simulator test
can run the same check against `IosAppModules`.

The fix for #2 and #3 (2026-12-04) took the compile-time route for those two: the logic moved to
`commonMain` behind thin HTTP transports, the three hosts became one `AppLocalCacheHost`, and the
apps install both through `EventCache.attachShell(host, lnurlEndpointResolver)`, whose arguments
are required. A shim that forgets either no longer compiles.

## 6. Recommended order

**Phase 0: defects (days).** §1 #1–#12. #1, #2, #4 and #9 are a few lines each; #3, #5, #7 and #8
are a day or two each, and mostly shared code.

**Phase 1: before TestFlight for daily use (2–3 weeks).**
- URL schemes + `onOpenURL` through the shared router.
- `UIActivityViewController` behind the text, image and file sharers; image save; paste image.
- ~~Local notifications while the app runs~~ (done, §2.1), plus `BGAppRefreshTask` catch-up. This gives useful
  notifications without the push server.
- `beginBackgroundTask` around publishes, uploads and PoW. Screenshot/app-switcher protection.
- Localized `InfoPlist.strings`. App Group + Keychain access group in the spec.
- The B0/B3 measurements on a device.

**Phase 2: parity of daily features (4–6 weeks).**
- Share Extension.
- The video pipeline: compress, strip, thumbnail, dimensions, trim.
- BUD-10 (NIP-96 and mirroring landed 2026-12-04).
- PDFKit viewer.
- Relay health and NOTIFY (the cache host's NIP-11/NIP-95 landed 2026-12-04).
- WoT sync.
- Translation (NaturalLanguage + a Swift Translation bridge).
- The voice anonymizer.
- Namecoin.
- The bunker (B8, foreground).
- iPad keyboard (Enter sends).

**Phase 3: needs server or extension work.**
- APNs + Notification Service Extension (B6).
- PushKit calls (B10).
- Screen-share broadcast extension.
- HealthKit / My Fitness, EventKit "add to calendar".
- On-device AI, Cast, Routstr.

**Structural, in parallel:** A3b, one service graph (§5). It prevents the next round of §1.
