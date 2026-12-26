# webApp

The browser shim over the shared app: the same `AmethystApp` (from `commonsUI`) that Android, iOS and
the desktop run, compiled to Kotlin/Wasm and drawn on a canvas. Plan and status:
[`commons/plans/2026-10-09-web-app.md`](../commons/plans/2026-10-09-web-app.md).

It needs a browser with WasmGC: Chrome or Edge 119, Firefox 120, Safari 18.2, or newer. The page must
be served over HTTPS or from `localhost`, since the encryption key needs Web Crypto.

| Where | What |
|---|---|
| `WebMain.kt` | `main()`: claims the tab, opens the stored files, then draws the app |
| `WebAppModules.kt` | The service graph |
| `WebAppServices`, `WebAppPlatform`, `WebAppRoot`, `WebAccountViewModelHost`, `WebNotePlatform` | The ports the shared UI asks for |
| `WebExtensionSigner.kt` | Login with a NIP-07 extension (`window.nostr`, signer in quartz) |
| `WebHistory.kt` | The address bar and the back button, over `RouteUrlCodec` and `BrowserHistoryMirror` in `commons` |
| `WebNotifications.kt`, `notifications-worker.js` | The browser's notifications while the tab is open, and the service worker that shows them |
| `playback/` | Video and audio, as media elements drawn into the canvas |
| `src/wasmJsMain/resources/` | `index.html`, the start page's style and the icon |

## Build

The module exists only with `-Pamethyst.web=true`, and needs checkouts of some libraries until they
are released for the web: see [`BUILDING.md`](../BUILDING.md#the-web-target) for the flags (`$WEB`
below).

```bash
./gradlew $WEB :webApp:compileKotlinWasmJs                  # compiles anywhere
./gradlew $WEB :webApp:wasmJsBrowserDevelopmentRun          # serves it on localhost
./gradlew $WEB :webApp:wasmJsBrowserDistribution            # the optimised site, in build/dist
```

Linking takes about 12 GB of Gradle heap. Open the page as `/?debug` to see every log line in the
browser's console.

## What to know before changing it

- **One thread.** There is no `runBlocking`: what must be known before the first frame is read by
  `WebAppModules.load()`, which suspends.
- **One tab.** `TabLock` lets a single tab run the app. A second one says so and waits: two tabs
  writing the same MLS state would fork the user's groups.
- **Files** live in memory and are written behind to IndexedDB (`PersistentFiles`, in `commons`).
  Code that must not go on before a file is stored calls `awaitFilesStored()`.
- **DataStore uses those files too**, never DataStore's own `WebLocalStorage`: with okio 3.19 it
  stores an empty value for anything of 4 KB or more.
- **Remove a preference with `removeIfPresent`**, not DataStore's `remove`: on Wasm that one throws
  when the key is absent.
- **Secrets** are encrypted with a data key that a non-exportable Web Crypto key wraps
  (`WebSecretKey`). That protects a copied database, not from script running in the page, so the page
  must never load third-party script. A login with a private key does not store it, so the app
  asks for the key on the next visit; an extension or a remote signer does not.
- **Resources arrive late.** A font or picture from `Res` is empty until downloaded, so key any
  `remember` on the resource itself.
- **CORS.** The page can read only servers that allow it. Relays, Blossom and NIP-05 do; most
  websites don't, so their links have no preview.
- **Fallback fonts** (emoji, CJK, other scripts) are downloaded by Compose from Google Fonts when a
  text needs them, so Google sees the reader's address. `fontFallbackUrl` in `ComposeViewport`'s
  configuration points it at another host.

- **Notifications stop with the tab.** There is no Web Push, and group messages raise none yet. An iPhone's browser has them only for a
  site added to the home screen, which needs a web app manifest this site doesn't have yet, so the
  switch is hidden there.
- **Voice messages** are recorded in the browser's own format: AAC where it can, else Opus in MP4,
  WebM or Ogg, which an older iPhone may not play.
- **QR codes** are read by `QrDecoder` (`commonsUI`, plain Kotlin), since most browsers have no
  `BarcodeDetector`.
- **The icon fonts and the texts** are read before the first frame (`preloadIconFonts`), or the app
  would open on empty boxes.

Not on the web: Tor, audio rooms, calls, scheduled posts and NIP-55.
