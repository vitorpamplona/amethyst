# iOS in-app browser

**Goal (maintainer):** "Make sure the browser experience is first-class in our app" — on iOS (the App
Store build), with the experience Android gives.

Before this, iOS had no in-app browser: `Route.WebPage` / `Route.WebApp` were not registered, so
`UnavailableScreen` sent them to Safari (a Tor page got a notice), the Browser tab's launcher did
nothing at all for a typed address (`IosAppLauncher.launchUrl` was empty), and links in notes went to
Safari. The browser history and favicon registries were never hydrated on iOS (no `init()`), so the
Browser tab's recents were lost at every start.

## Design

| Piece | Where | Status |
|---|---|---|
| Chrome: `BrowserPill`, `FindInPagePill`, `ConsoleSheet`, `PageLoadError`, `PageDialogCard`, `PermissionPromptCard`, `DownloadPromptCard`, `PageInfoSheet` | commonsUI `core/commons/browser/ui/**` | reused as-is |
| Which controls show (`BrowserChrome`) | commons | reused; added `State.hasAddToHomeScreen` (iOS can't pin a page) |
| Navigation rule (load / system / refuse) | commons `BrowserNavigation` | **moved** from the desktop's `CefBrowserSession` (desktop now delegates) |
| WebKit error → `PageLoadFailure` | commons `PageLoadFailure.fromUrlError` | new (NSURLError codes, pure Kotlin, tested) |
| Per-origin camera / mic answers | commons `BrowserSitePermissionRegistry` | **extracted** from Android's `WebSitePermissionRegistry` (which now delegates); iOS keeps its own copy in the same file name |
| NIP-07 bridge per document | commons `NappletPageBridge` + `NappletSessionRouting` as `browser:<origin>` | reused (the same routing the desktop's browser and every in-process napplet run) |
| Web storage + Tor route | iOS `IosNappletStores` (per-account `WKWebsiteDataStore` behind its SOCKS router) | reused: the browser shares the account's jar and route with its nSites, as Android's browser shares the `:napplet` profile and proxy (Tor always wins) |
| Broker, consent queue, per-host Tor choice (`web:<host>`) | iOS `IosNappletHost` | reused |
| The page | iOS `ios/browser/IosBrowserPage` | new: WKWebView + navigation / UI / download / script-message delegates |
| The pages, popups, favicons | iOS `ios/browser/IosBrowserHost` (owned by `IosNappletHost.browser`) | new |
| The screen | iOS `ios/browser/IosWebPageScreen` | new; registered for `Route.WebPage` (full screen) and `Route.WebApp` (embedded, with the bottom bar) |
| Links anywhere in the app | iOS `IosWebLinks` + `IosUriHandler` (window `LocalUriHandler`) | new: `http(s)` links open as `Route.WebPage` while logged in |
| Favicon capture (in-page fetch, magic-byte checks, SVG trim) | commons `BrowserFaviconCapture` | **moved** from Android's `NappletFaviconSniffer` (which now drives it); iOS runs the same scripts |
| Camera / mic / location decision (remembered, asked, blocked) | commons `BrowserSitePermissionPolicy` | new, used by iOS |
| History rule (clean web loads, replaced-in-place visits) | commons `BrowserVisitTracker` | new, used by iOS |
| "Block this page's dialogs" | commons `PageDialogGate` | new, used by iOS |
| Download offer (safe name, risky, size, source) and the download row's state | commons `BrowserDownloadOffer`, `BrowserDownloadItem` | new, used by iOS (on `BrowserDownloadRules`) |
| Tor-switch offer on an error page | commons `PageLoadFailure.offersTorSwitch` | **moved** from Android's window (which now calls it); iOS uses it |
| NIP-07 identity and refusal messages | commons `BrowserOriginPolicy.identityOf`, `BROWSER_AUTHOR`, `NOT_SIGNED_IN`, `INSECURE_PAGE` | **moved**: Android's broker and windows, the desktop's `CefBrowserSession` and iOS use them |
| Console line copy format and its 500-line cap | commonsUI `ConsoleLine.formatted()`, `ConsoleLine.append`, `MAX_LINES` | **moved** from Android's `BrowserChromeHost` (which now uses them); iOS uses them |

The page screen stays in `iosApp`: it hosts a `UIKitView` and calls WebKit; everything it draws is the
shared commonsUI chrome.

## Parity (Android `NappletBrowserActivity` → iOS)

| Android | iOS after this work |
|---|---|
| Pull-down pill: grabber, HTTP warning colour, load progress, console error dot | Same `BrowserPill`; progress from `estimatedProgress` (polled while loading) |
| Back / forward / reload / stop | Yes, plus WebKit's edge-swipe back/forward gestures |
| Edit address, suggestions (favorites + history), paste and go, search engine | Yes (`OmniboxInput`, `OmniboxSuggestions`, the account's search engine) |
| Find in page with match count | Shared `FindInPagePill`; `WKWebView.findString` selects and scrolls, the count is a text count in the page |
| Text size | Yes, as `pageZoom` (scales the page, not only the text) |
| Desktop site | Yes, `WKWebpagePreferences.preferredContentMode` |
| Pin to the bar (star) | Yes (`FavoriteAppsRegistry`) |
| Share / copy link / open in other browser | Share sheet, pasteboard, the default browser |
| Add to home screen | Hidden: iOS has no API for it |
| Open full screen (from the pinned tab) | Yes, opens a `Route.WebPage` |
| Back to app (out-of-scope banner) | Yes |
| Tor per host, onion forces Tor, "forced" note, proxy-down fails closed | Yes: per-host choice in `NsiteNetworkChoices` (`web:<host>`), the store's router, the shared proxy-down page |
| WebRTC guard on Tor | Yes: `NappletWebContract.WEBRTC_GUARD_JS` in every frame while the page is on Tor |
| Page errors (not found, offline, timeout, TLS, cleartext, onion needs Tor, proxy down, redirect loop) | Yes, from NSURLError codes |
| Renderer crash → reload | Yes (web content process terminated) |
| JS alert / confirm / prompt, "block this page's dialogs" | Yes, shared `PageDialogCard` |
| `beforeunload` ("Leave page?") | For what the user starts from the chrome (back, forward, reload, an address, back to app, close): WebKit has no delegate, so `confirmLeave` dispatches a synthetic `beforeunload` (`BEFORE_UNLOAD_JS`, after sticky activation) and shows the shared card when the page asks to stay. A navigation the page starts itself is not asked. The page's handlers run once: the probe (or the confirmation) arms `UNLOAD_GUARD_JS`, the top document's first `beforeunload` listener, which stops the leave's real event from reaching them again (2 s window, so a leave that unloads nothing lets it go). Checked in Chromium: once on a confirmed leave, once on an unasked one, again after the window, not asked before any interaction |
| Camera / microphone per site (remembered) | Yes, `requestMediaCapturePermission` + shared site settings; iOS asks for the device permission itself |
| Location per site | Yes: `GEOLOCATION_JS` stands in for `navigator.geolocation` in every frame (on the prototype), so the requesting frame's origin goes through the shared site settings and `PermissionPromptCard` like the camera, then `IosBrowserGeolocation` (Core Location, when in use, approximate unless the user picks precise; stopped while the page is out of sight). `maximumAge`, `timeout` and watches work; `enableHighAccuracy` is not honoured beyond what iOS gives |
| Motion sensors | WebKit's own prompt |
| File chooser (`<input type=file>`) | WebKit's own picker (photos, camera, files) |
| Downloads with consent, risky-name warning, cooldown | Yes: `WKDownload` (blob: and data: too), shared `DownloadPromptCard`, then Save to Files; progress row under the page |
| Popups (`window.open`, `target=_blank`) on a click, `window.close()` | Yes: each a `Route.WebPage` screen on the opener's route, at most 8 per page |
| External schemes (lightning:, mailto:, tel:, …) | To the app iOS has for it, on a click (or once per few seconds from an attended, loaded page); `nostr:` opens in the app; `intent:` is Android-only |
| NIP-07 `window.nostr`, per-origin grants, https/onion/localhost only, held while away, per-document isolation | Yes, the shared shim, broker, consent cards and routing as `browser:<origin>` |
| Site settings → Connected Apps detail | Yes (`Route.ConnectedAppDetail("browser:<origin>")`), which now also lists the camera/mic answers on iOS |
| Clear site data / all site data | Yes, `WKWebsiteDataStore` records of the site, or all of the account's store |
| Page info: connection, route, permissions, certificate | Yes. The certificate's issued-to, issuer and expiry are read from the leaf's DER bytes (`SecTrustCopyCertificateChain`, `SecCertificateCopyData`) by the shared `X509Summary`, since iOS 17 has no issuer or expiry call |
| Console | Yes, an injected hook (console.*, uncaught errors, unhandled rejections) plus load and HTTP errors |
| History, favicons | Yes: `BrowserHistoryRegistry` through `BrowserVisitTracker`, and the shared in-page favicon capture (the page fetches its own icon, on its route, without cookies), stored as a small PNG (SVG as is) |
| Theme colour tints the system bars | Yes: `WKWebView.themeColor` under the status bar |
| Dark mode | WebKit follows the window style, which follows the app theme |
| User agent | Safari's exact tokens (`Version/<iOS> Mobile/15E148 Safari/604.1`) |
| Context menu on links and images | WebKit's own |
| Per-account storage jar | Yes, the account's `WKWebsiteDataStore(forIdentifier:)`, shared with its nSites |
| Links in notes, napplets and nSites | Open in the in-app browser (Android hands them to the default browser, which can be Amethyst); a link from a site on Tor opens on Tor |
| Each site its own task in Recents | No equivalent: pages are screens in the navigation layout (as on the desktop) |

## App Store

- Guideline 2.5.6: the browser is WebKit (`WKWebView`).
- `NSAllowsArbitraryLoadsInWebContent`: plain `http://` sites load in the browser (with the "Not secure"
  pill), as Android and Safari load them; the app's own connections stay under ATS. Review notes say why.
- Camera, microphone and location usage strings mention websites in the in-app browser.
- Age rating: "Unrestricted web access: Yes" (already answered).

## Not run

Nothing here has run on iOS: the Kotlin compiles for the simulator on Linux, but linking and running
need a Mac. A device or simulator test should cover:

1. Browser tab: type an address, a search, an `.onion` (Tor on); open a recent and a favorite.
2. A link in a note opens in the app; Open in Safari from the pill.
3. Pull the pill: back, forward (and edge swipes), reload/stop, progress, edit address, star, share, copy, desktop site, text size.
4. Find in page: count, next, previous, close.
5. `alert`/`confirm`/`prompt`; camera/mic on a WebRTC test page (allow once, allow, block; then site settings).
6. A download (a file link, an `<a download>` blob): consent card, progress, Save to Files.
7. `window.open` from a click opens a new screen; `window.close()` closes it.
8. A NIP-07 site (log in, sign, nip44): the consent cards, an http site is refused.
9. Tor: per-site switch, a site on Tor while Tor is stopped shows the proxy-down page and loads nothing; WebRTC absent on Tor (a WebRTC leak test page).
10. Errors: airplane mode, a bad host, an expired certificate, a redirect loop.
11. Pin a site to the bottom bar: it opens as a tab with the bar; Open full screen.
12. History and favicons in the Browser tab after visits, kept across restarts.
13. Location (added 2026-11-30): a page calling `getCurrentPosition` and `watchPosition` (a top page and
    a cross-origin frame): the shared card names the requesting site; allow once, allow, block; the
    answer shows in page info and Connected Apps; iOS's own question the first time; a watch stops
    while another screen covers the page; `timeout` and `maximumAge`.
14. `beforeunload`: a page with an unsaved form (a handler that sets `returnValue`), after typing in
    it: back, reload, an address and the close button each ask "Leave page?"; Stay keeps the page;
    a page that was never tapped is not asked.
15. Page info on an https site: issued to, issued by and the expiry date, in the device's language.
16. A link inside an nSite opens a browser screen (on Tor for a site on Tor); a napplet's pill:
    reload, star (then the app in the bottom bar, as a tab with the bar), text size, Tor for a site,
    access info, site settings, Report or block.
17. A napplet's and an nSite's find (the count across the app's frames, next and previous; whether
    WebKit's find selects inside the app's cross-origin frame is the open question) and console
    (`console.*`, an uncaught error, a CSP refusal, a missing file's 404), and that the bridge handler
    is still `undefined` in every page world (`IosNappletWebEngineTest`).

## Duplication left (each front end still has its own copy)

Only behaviour-preserving swaps that compile and that the existing tests cover were made on Android
and the desktop. These stay separate:

- **Site-permission decisions**: Android's `NappletBrowserActivity.resolveSitePermissions` and
  `WebAppScreen.EmbeddedPageUi` split the answers inline, as `BrowserSitePermissionPolicy` does.
- **History "replaces" rule**: Android's `NappletBrowserActivity.recordHistory` and the embedded tab
  keep their own `(WebView, index)` bookkeeping; `BrowserVisitTracker` is the same rule.
- **JS dialog block**: Android's window and `EmbeddedWebAppController` count dialogs inline, as
  `PageDialogGate` does.
- **Downloads**: Android's `BrowserDownloads` (Downloads collection, `DownloadManager`) and the
  desktop's `PageDownloads` (`File`s, CEF callbacks) each keep their own offer and row state; both
  already share `BrowserDownloadRules` (names, risky types, data: URLs, the cooldown).
- **Onion guard**: each browser switches a page to Tor before an `.onion` loads in its own code.

## Remaining

What iOS gives apps no way to do:

- **Add to home screen.** No API puts a web clip on the home screen from an app; the row stays hidden.
  The nearest thing, a quick action on the app icon (`UIApplicationShortcutItem`), is a different
  feature and needs Swift scene-delegate code.
- **A Recents entry per site.** iOS has no per-task Recents; pages are screens, as on the desktop.
- **`beforeunload` for page-started navigations.** Covered only for leaves the chrome starts (above).
- **Service workers in nSites** (`2026-11-26-ios-napplets.md`, O4).
