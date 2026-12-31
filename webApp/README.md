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

The module exists only with `-Pamethyst.web=true` (`$WEB` below): see
[`BUILDING.md`](../BUILDING.md#the-web-target).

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
- **Links** are written by strangers. `guardOpenedLinks` (`Browser.kt`) stands in front of every
  `window.open`, Compose's own included: it opens only the schemes of `BrowserLinkSchemes` (`commons`)
  and gives the new tab no `opener`, or its page could swap this tab for a copy that asks for the key.
  A link of a new scheme does nothing until it is added there.
- **npm packages** run in the page beside the keys, so `kotlin-js-store/wasm/yarn.lock` pins them, the
  indirect ones too, and the build stops when it no longer matches. After changing an `npm(…)` line,
  run `./gradlew $WEB kotlinWasmUpgradeYarnLock`, read the diff and commit it.
- **Private keys** are kept as on a desktop without a keyring: each a NIP-49 `ncryptsec` under a
  password the user chooses and types once per visit (`PasswordKeys` in `commons`, `WebKeyStorage`
  here). "Don't save", or the login's switch off, keeps none, and the app asks for the key itself.
- **The post-quantum seed** for Marmot is kept beside them, by the same rules (`PasswordPqSeedStore`):
  no key saved, no seed, and Marmot then runs on the Nostr key alone. An extension or bunker account
  has no password here, so it gets a seed only from Settings › Post-quantum identity › Create key.
- **Resources arrive late.** A font or picture from `Res` is empty until downloaded, so key any
  `remember` on the resource itself.
- **CORS.** The page can read only servers that allow it. Relays, NIP-05 and most Blossom servers do
  (`blossom.primal.net` doesn't); most websites don't, so their links have no preview. A failed
  `fetch` looks like a dead server: `answersButHidesFromPages` tells the two apart, so say which it is.
- **The assistant** runs on the user's own AI key, called straight from the page. Every provider the
  app lists answers web pages (checked 2026-12-26, Routstr's node aside); Anthropic only with a header
  `browserHttpClient` adds. OpenAI and Cerebras refuse a wrong key without CORS headers, which a page
  sees as no answer. Ollama and LM Studio must be told to let the page's origin in, and Safari lets
  no https page call `http://localhost`. "Connect with OpenRouter" comes back through
  `openrouter.html`, which hands the answer to the app's tab.
- **The Observer** (the front page) prints here on the same key and providers as the assistant,
  through `commons`' Ktor writer and the paper boundary every platform shares (`HtmlPaperBoundary`,
  on Ksoup). A print, and the morning edition when "Print from this device" is on, runs only while
  the tab is open (`InAppFrontPageScheduler`, as on desktop): closing the tab stops it.
- **The browser limits the relays.** Brave stops a site at 30 WebSockets while its Shields block
  fingerprinting (a user can turn that off for the site), Firefox at 200 (`network.websocket.max-connections`),
  Chromium at 255. It never says so: a refused socket fails like one to a dead relay. `RelaySocketBudget`
  (`commons`) finds out by opening a second socket to a relay that is connected, then gives most places to
  the user's own relays and those that reach the most follows, and lets the others take turns.
  `WebConnectionLimit` counts the page's sockets for it and holds what the banner and the relay screens say.
  Dial relays through `WebAppModules.websocketBuilder`, never a bare `KtorWebSocket.Builder`. WebKit on
  Linux stops at 199 without any event, which is not detected.
- **HLS** (`.m3u8`) plays through hls.js (Apache-2.0, `HlsStream.kt`), a file of its own that loads with
  the first stream. It reads the playlist and segments itself, so it needs a server with CORS headers;
  without them the browser's own HLS has a try where there is one (Chrome). Safari always plays HLS
  itself, without a choice of quality.
- **Mobile data.** Only Chromium says something about the connection. Elsewhere the trust network's
  first download (tens of MB) asks (`asksBeforeLargeDownloads`); its small updates don't.
- **Fallback fonts** (emoji, CJK, other scripts) are the site's own files. Compose's default is
  Google's servers, which would see every reader's address. `:webApp:downloadFallbackFonts` fetches
  them at build time and checks them against `fallback-fonts.sha256`; when a Compose upgrade changes
  its list the build stops, and `:webApp:updateFallbackFonts` writes the new one.
- **Notifications stop with the tab.** There is no Web Push. Private groups notify as on Android (`GroupMessageNotifier`, shared with the desktop); one conversation is one notification. An iPhone's browser has them only for a
  site added to the home screen; elsewhere on an iPhone the switch is hidden.
- **Shares from other apps** reach the installed app only (`share_target`, Chromium on Android and
  ChromeOS or Windows). `service-worker.js` keeps them in IndexedDB until the user picks what to do in
  `WebIncomingShares.kt`; any site can post there, so nothing may happen to one before that. The
  manifest also takes `web+nostr:` links; browsers don't let a page claim `nostr:`.
- **Videos** are compressed, trimmed and stripped of their metadata in `workers/video-worker.js`, which
  webpack builds as `amethyst-video-worker.js` (`webpack.config.d/video-worker.js`), with mediabunny on
  the browser's WebCodecs. A picked video is never copied into memory, only the result is. A browser
  that can't encode H.264 still trims and strips; one that can't encode AAC (Firefox, Linux) keeps
  the video's own sound, or writes Opus.
- **Uploads** go out on `XMLHttpRequest` (`BrowserUploadPort`), not on Ktor, whose browser engine copies a
  body byte by byte: that froze the page, and failed past 128 MB. Send a file with `uploadHttpPort`.
- **Voice messages** are recorded in the browser's own format: AAC where it can, else Opus in MP4,
  WebM or Ogg, which an older iPhone may not play.
- **Voice disguise** (`BrowserVoiceDisguise`, `commonsUI`) writes an MP4 with WebCodecs, or records the
  new voice in real time where the browser has no encoder for sound.
- **Reading aloud** uses only the voices on the device. Chrome's "Google" voices send the text to
  Google, so a computer with no others has none.
- **City names and the place search** come from `places.bin`, a list of towns made from GeoNames
  (CC BY 4.0) by `tools/place-names/generate.py`. No server is asked where the user is.
- **QR codes** are read by `QrDecoder` (`commons`, plain Kotlin), since most browsers have no
  `BarcodeDetector`.
- **The icon fonts and the texts** are read before the first frame (`preloadIconFonts`), or the app
  would open on empty boxes.

**Calls** (`call/`) run the shared `MediaCallSession` on the browser's `RTCPeerConnection`; the pictures
are `<video>` elements under the canvas, as in `playback/`. They ring while the page is open and its
relays connected: in a hidden tab that takes notifications on. A page needs HTTPS or localhost for the
microphone and camera.

**Audio rooms** (`WebNestRoom.kt`) run the shared room screen on `nestsClient`'s browser stack
(`nestsClient/src/wasmJsMain/`): the browser's `WebTransport`, or the same streams over a WebSocket
(`@moq/qmux`, loaded on first use) where it is missing, too old or blocked, and on Firefox; Opus by
WebCodecs; sound and microphone through `nest-audio-worklet.js`. The room plays on in a hidden tab
and keeps the relays connected. The menu entry is there only in a browser that has WebCodecs audio and
audio worklets; one that can decode but not encode Opus listens only.

Not on the web: Tor, scheduled posts and NIP-55.

## Tests

`smoke/` opens the built site in Chromium and uses it, against relays answered from memory: a login
with an `npub`, the feed, the fonts, a start without a network, and a private key kept under a
password across visits. It fails on anything the Content-Security-Policy refuses.

```bash
cd webApp/smoke && npm ci && npx playwright install chromium
npm run smoke -- ../build/dist/wasmJs/productionExecutable
npm run limits -- ../build/dist/wasmJs/productionExecutable   # many relays; BROWSER_PATH=… for Brave
npm run sandbox   # apps that try to get out of their frames; needs no build
```

The `Web` workflow compiles the web app on every pull request that can reach it. On `main` it also
builds the site, runs this test, checks the download size and keeps the site as an artifact.

## Napplets, nSites and webxdc apps

`napplet/` runs them on the shared `NappletSessionCore`, with the same broker, grants and consent cards
as the other apps. The user's keys are in this page, so **nothing of an app may ever run in it**:

- An app runs in `sandbox.html`, an `<iframe sandbox="allow-scripts allow-forms">`. Never add
  `allow-same-origin`, `allow-popups` or `allow-top-navigation`. Its origin is opaque: no storage,
  cookies or DOM of this page. The page's own policy only gained `frame-src 'self'`, to load it.
- `sandbox.html` is a file, not a `srcdoc` or blob, because those inherit this page's policy, which
  forbids `eval` and inline scripts. Its own policy lets a site run and reach https; a napplet's and a
  webxdc app's frame add a second one that lets nothing out but the shell.
- The shell (the frame) is ours, the app is the one frame inside it. Messages are taken by
  `event.source`, since every sandboxed page has the origin "null": the bridge only from the shell,
  files, storage and links only from the app.
- A frame without an origin has no address, storage or modules of its own, so `sandbox/site.js` gives a
  site its files (from this page, checked against their hashes), `location`, history and
  `localStorage` (`SandboxStorage`, one file per account and app), and rewrites the paths in its HTML,
  CSS and scripts.
- WebRTC ignores policies, so `sandbox/guard.js` takes it away from an offline app, and every frame it
  could be had back from. One thing is left: an app that sends itself to another address is stopped,
  but Chrome may already have opened a connection to that host, which carries nothing but its name.
- **Placement** (`SandboxSurface`): the frame is over the canvas while nothing of the app is drawn there,
  and under it, seen through a hole, while something is (a dialog, the open menu, the feed's bars).

What would need an origin of its own (a wildcard subdomain per app) and doesn't run: IndexedDB, caches,
service workers, `SharedArrayBuffer`, an app's own frames and embeds, synchronous requests for its own
files, servers that refuse the origin "null". There are no `alert`, `confirm` or `prompt`, no downloads
but NAP-FS's, no Tor, and no console or find in the app's menu. Fetching the files needs a Blossom
server with CORS headers. `smoke/sandbox.mjs` tries to get out of the frames and checks it can't.

## Hosting

The site is <https://app.amethyst.social>, on GitHub Pages: `web.yml` publishes every push to `main`
that passes the browser tests. Pages is set up in the repository's settings (Source: GitHub Actions,
custom domain `app.amethyst.social`, enforce HTTPS); the domain's DNS has a `CNAME` record from `app` to
`vitorpamplona.github.io`. No `CNAME` file is needed.

`webApp/build/dist/wasmJs/productionExecutable` is the whole site: static files, no server code. It
can live at any path of any host that gives it:

- **https.** Without it a browser gives the page no key storage, service worker or notifications.
- **An origin of its own**, not one shared with other pages: any page of the same origin can read
  what the app stored. So it is not `amethyst.social/app`.
- **Files of up to 60 MB** (the app's `.wasm`). Cloudflare Pages takes at most 25 MiB.
- **Compression** (gzip or Brotli) of `.wasm`, `.js` and `.cvr` (the texts): 60 MB becomes 18 MB.

Pages sends no headers of ours, and tells browsers to keep every file for ten minutes, so the site
doesn't count on `_headers` (which Netlify reads by itself):

- `service-worker.js` asks for each file's newest version, so an update never mixes with old files, and
  takes the `.wasm` files and fonts, named after their contents or version, from the browser's cache at
  any age, so the app opens without a network.
- `start.js` doesn't start the app inside another site's frame, and `sandbox.html` does nothing when
  opened by itself.

`smoke/site.mjs` serves the site the same way.

Keep the address once people use it: their logins and keys belong to that origin and don't move.
