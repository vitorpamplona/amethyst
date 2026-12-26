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
| `WebNotifications.kt`, `service-worker.js` | The browser's notifications while the tab is open, and the service worker that shows them |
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
  must never load third-party script: `index.html`'s Content-Security-Policy refuses it.
- **Private keys** are kept as on a desktop without a keyring: each a NIP-49 `ncryptsec` under a
  password the user chooses and types once per visit (`PasswordKeys` in `commons`, `WebKeyStorage`
  here). "Don't save", or the login's switch off, keeps none, and the app asks for the key itself.
- **Resources arrive late.** A font or picture from `Res` is empty until downloaded, so key any
  `remember` on the resource itself.
- **CORS.** The page can read only servers that allow it. Relays, Blossom and NIP-05 do; most
  websites don't, so their links have no preview.
- **Fallback fonts** (emoji, CJK, other scripts) are the site's own files. Compose's default is
  Google's servers, which would see every reader's address. `:webApp:downloadFallbackFonts` fetches
  them at build time and checks them against `fallback-fonts.sha256`; when a Compose upgrade changes
  its list the build stops, and `:webApp:updateFallbackFonts` writes the new one.
- **Notifications stop with the tab.** There is no Web Push, and group messages raise none yet. An iPhone's browser has them only for a
  site added to the home screen; elsewhere on an iPhone the switch is hidden.
- **Voice messages** are recorded in the browser's own format: AAC where it can, else Opus in MP4,
  WebM or Ogg, which an older iPhone may not play.
- **QR codes** are read by `QrDecoder` (`commonsUI`, plain Kotlin), since most browsers have no
  `BarcodeDetector`.
- **The icon fonts and the texts** are read before the first frame (`preloadIconFonts`), or the app
  would open on empty boxes.

Not on the web: Tor, audio rooms, calls, scheduled posts and NIP-55.

## Tests

`smoke/` opens the built site in Chromium and uses it, against relays answered from memory: a login
with an `npub`, the feed, the fonts, a start without a network, and a private key kept under a
password across visits. It fails on anything the Content-Security-Policy refuses.

```bash
cd webApp/smoke && npm ci && npx playwright install chromium
npm run smoke -- ../build/dist/wasmJs/productionExecutable
```

The `Web` workflow compiles the web app on every pull request that can reach it. On `main` it also
builds the site, runs this test, checks the download size and keeps the site as an artifact.

## Hosting

`webApp/build/dist/wasmJs/productionExecutable` is the whole site: static files, no server code. It
can live at any path, and needs:

- **https.** Without it a browser gives the page no key storage, service worker or notifications.
- **An origin of its own**, not one shared with other pages: any page of the same origin can read
  what the app stored.
- **Files of up to 60 MB** (the app's `.wasm`). Cloudflare Pages takes at most 25 MiB.
- **The headers in `_headers`**, which Netlify reads by itself. The `.wasm`
  files and `fallback-fonts/` are named after their contents or version, so they can be cached for
  good; everything else must be checked at each visit (`Cache-Control: no-cache`), or a visitor gets
  the old app after an update.
- **Compression** (gzip or Brotli) of `.wasm`, `.js` and `.cvr` (the texts): 60 MB becomes 14 MB.

Keep the address once people use it: their logins and keys belong to that origin and don't move.
