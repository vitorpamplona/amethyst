# App Store submission

Everything App Store Connect asks for when Amethyst goes to App Review, and where the app meets
each review guideline that tends to reject a Nostr client. The build itself comes from
[`scripts/ios-testflight.sh`](../../../scripts/ios-testflight.sh), run on a Mac (RELEASE_OPS.md,
"App Store (iOS)").

| Path | What it is |
|---|---|
| `metadata/` | The listing, in fastlane `deliver`'s layout (`fastlane deliver --metadata_path apps/iosApp/store/metadata` uploads it; pasting each file into App Store Connect works as well) |
| `metadata/en-US/` | Name, subtitle, description, keywords, promotional text, what's new, URLs |
| `metadata/review_information/` | The contact and the notes App Review reads |
| `screenshots.sh` | Takes the iPhone and iPad screenshots on the simulators and writes one folder per App Store Connect slot (macOS) |
| `screenshots/` | The screenshots and creative assets as uploaded: `iPhone_6.9/`, `iPhone_6.3/`, `iPhone_6.5/`, `iPad_13/`, `creative/` |
| `creative.py` | Renders the product page header and search results images from Apple's iPhone bezel and a screenshot |
| `../xcode/ExportOptions.plist` | How `scripts/ios-testflight.sh` signs and exports the archive |
| `../xcode/Amethyst/PrivacyInfo.xcprivacy` | The privacy manifest |

Limits App Store Connect enforces: name and subtitle 30 characters, keywords 100, promotional text
170, description 4,000. The listing must describe only what the iOS build does (guideline 2.3.1)
and name no other platform (2.3.10), so it is not a copy of the Play listing. My Fitness, calls,
audio rooms, git repositories and the in-app wallets are not in it.

## One-time setup

1. **Developer account.** The Apple Developer Program, as an individual or an organization. An
   individual account shows a person's name as the seller. The Cashu and on-chain wallets, which
   hold the user's funds, are allowed only from an organization (guideline 3.1.5(i)). The app
   ships from an individual account for now, so builds leave them out by default. Once the account
   is an organization, run `scripts/ios-testflight.sh` with `AMETHYST_IOS_IN_APP_WALLETS=true`
   (`-Pamethyst.ios.inAppWallets=true`, `IosBuildInfo.IN_APP_WALLETS`) and make that the script's
   default.
2. **App ID.** In Certificates, Identifiers & Profiles, register the explicit App ID
   `com.vitorpamplona.amethyst.ios`. It needs no capability: background audio is an Info.plist
   key, and the app has no push, iCloud, app groups or associated domains.
3. **App record.** In App Store Connect, add a new iOS app with that bundle ID, primary language
   English (U.S.) and an SKU such as `amethyst-ios`. Names are unique across the store: if
   `Amethyst: Nostr Client` (`metadata/en-US/name.txt`) is taken, edit the file to the name used.
4. **Agreements.** The Free Apps agreement is accepted with the program membership. Nothing is sold,
   so the Paid Apps agreement, tax and banking are not needed.
5. **EU trader status** (App Store Connect > Business). The Digital Services Act asks every account
   distributing in the EU whether it is a trader. A trader's address, phone and email are shown on
   the EU listing; a non-trader's are not. This is the account holder's decision.
6. **Signing and upload.** Create an App Store Connect API key with the Admin role (Users and
   Access > Integrations > Team Keys) and set up the Mac that uploads as RELEASE_OPS.md, "App Store
   (iOS)", describes: the `.p8` in `~/.appstoreconnect/private_keys/` and the team, key and issuer
   IDs in `~/.appstoreconnect/amethyst-ios.env`. Xcode's cloud-managed signing then creates the
   distribution certificate and the profile on the first run; none is kept in the repository.

## Each release

1. After the release tag is pushed, run `scripts/ios-testflight.sh v<version>` on a Mac. It builds
   the tag (the version is `app` from `gradle/libs.versions.toml`, the build number
   `appCode.<MMDDHHMM>`) and uploads it. App Store Connect processes it for 10 to 30 minutes, then
   emails.
2. Answer the export question on the build if App Store Connect asks (see Export compliance).
3. Try the build from TestFlight on an iPhone and an iPad before submitting: App Review uses both,
   on an IPv6-only network.
4. In the version page, set "What's New" (`metadata/en-US/release_notes.txt`), pick the build, and
   submit for review. The first submission also needs the screenshots and the answers below.

## Screenshots

App Store Connect shows one slot per display size and checks the pixel size of every file. The
current sets, in `screenshots/`:

| Slot | Folder | Size | Notes |
|---|---|---|---|
| iPhone 6.9" | `iPhone_6.9/` | 1320 × 2868 | Taken on the iPhone 17 Pro Max simulator. Also accepts 1290 × 2796 and 1260 × 2736 |
| iPhone 6.1" / 6.3" | `iPhone_6.3/` | 1206 × 2622 | Scaled from 6.9 (same aspect ratio). Also accepts 1179 × 2556 |
| iPhone 6.5" | `iPhone_6.5/` | 1284 × 2778 | Scaled to 1284 wide, 12 px cropped off the bottom. Also accepts 1242 × 2688 |
| iPad 13" | `iPad_13/` | 2064 × 2752 | Taken on the iPad Pro 13-inch (M5) simulator. Also accepts 2048 × 2732 |

1 to 10 per slot, `.jpeg`, `.jpg` or `.png`. **No alpha channel**: the simulator saves PNGs with one,
and App Store Connect rejects them with "File dimensions are invalid" even at the right size, so
`screenshots.sh` writes JPEGs. They must show the app itself, signed in, without placeholder text.

```bash
apps/iosApp/store/screenshots.sh ~/Library/Developer/Xcode/DerivedData/Amethyst-*/Build/Products/Debug-iphonesimulator/Amethyst.app
```

Build the app signed for the simulator (Xcode's default), not with `CODE_SIGNING_ALLOWED=NO`: an
unsigned build cannot read the Keychain and login fails with "Keychain read failed: OSStatus -34018".
The script uses dark mode (`--light` for light), sets the status bar to 9:41 with a full battery
that is not charging, and saves a shot each time you press Enter; navigate by hand or with idb.

What is on screen goes on the store page, so log in as a demo account, not a real person's:
Apple's marketing guidelines ask for fictional account information, and a live feed of real
follows changes by the minute and is not always all-ages. The current set uses four fictional
accounts with private DMs, a group chat and photo posts between them. Their pictures are public
domain or CC0 (NASA, the US National Park Service and Wikimedia Commons), with no faces of real
people and no brand names (a camera's maker logo and a branded cup were cropped out or replaced).
Shot list: the home feed, the inbox, a group chat, a profile, the Tor privacy settings and the
drawer. Leave out anything that shows a debug version string (the iPad drawer's footer) and the
browser tab's list of other Nostr clients.

## Header and search results (creative assets)

Optional art App Store Connect shows on iOS 27 and iPadOS 27 behind the product page header and in
search results. One Universal image covers both:

| Placement | Size | Art safe area | Format |
|---|---|---|---|
| Universal | 5244 × 2950 (16:9) | 1402 × 962 at (1921, 660) | PNG |
| Product page header | 3840 × 1646 (21:9) | 1646 × 661 at (1097, 493) | PNG |
| Search results | 3:2, 1920 × 1280 to 3840 × 2560 | 2168 × 1030 at (836, 765) at the max size | JPEG or PNG |

No alpha channel. Only the safe area is sure to show; everything that matters sits inside it.

The device must be Apple's own product bezel, used as the App Store marketing guidelines require:
the latest generation, unmodified (only scaled), upright, whole (never cropped, and so inside the
safe area), with no added shadows or reflections, copy beside it and not on it, and a status bar
with full signal, Wi-Fi and battery. A drawn or 3D-rendered iPhone is a "simulation of an Apple
product" and is not allowed. The bezel is not in this repository: the Apple Design Resources license
does not allow redistributing it, and limits its use to mock-ups of software for Apple platforms,
which the iOS app's own screens are. Download "iPhone 18" from
<https://developer.apple.com/design/resources/#product-bezels>, accept its license, then:

```bash
python3 apps/iosApp/store/creative.py \
  --bezel "/Volumes/Bezel-iPhone-18/PNG/iPhone 18 Pro Max/iPhone 18 Pro Max - Black - Portrait.png" \
  --screen apps/iosApp/store/screenshots/creative/screen.jpg --debug
```

It writes `screenshots/creative/appstore_{universal,header,search}.png` (and `*_debug.png` with the
safe area outlined, not for upload). `creative/screen.jpg` is the group chat the current images use, retaken
with a full battery. The layout is measured for that bezel's screen opening
(1320 × 2868 at 75, 66), so the screen must be a 1320 × 2868 shot; the script refuses other sizes.

## App Store Connect answers

### App Privacy: Data Not Collected

Apple counts data as collected when it leaves the device and the developer, or a partner of the
developer, can keep it beyond answering the request. The developer runs no server. The relays and
media servers Amethyst talks to are chosen by the user, are run by unrelated operators, and are
not the developer's partners, so what they receive is not collected data in Apple's sense. The
privacy manifest (`NSPrivacyCollectedDataTypes` empty, no tracking) says the same, and both must
agree.

Two cases to keep under review. A crash report goes to the developer only when the user chooses
to send it, each time. That fits Apple's exception for optional, infrequent data the user
provides. If a release adds a service the developer runs (a push proxy, a default relay or media
server the developer operates, analytics), this answer and the manifest change with it.

Privacy policy URL: `metadata/en-US/privacy_url.txt` (PRIVACY.md, which covers the App Store build).

### Age rating

Answer the questionnaire for what users can post, since the app shows content from anyone:

- User-generated content: **Yes**. Messaging and chat: **Yes**. Unrestricted web access: **Yes**
  (the in-app browser, where web links open, nSites and napplets). Advertising: **No**. Contests, gambling and loot boxes: **No**.
- For the content categories (profanity, mature or suggestive themes, violence, alcohol, tobacco,
  drugs, medical, horror), answer **Infrequent/Mild**. Nudity and sexual content: **Infrequent**.
  They are user posts, hidden behind a content warning when marked sensitive.
- The result should be **18+**, the rating PRIVACY.md states. If the form gives less, raise it to
  18+ with the option to choose a higher rating.

### Content rights

"Does your app contain, show, or access third-party content?" **Yes**. "Do you have the necessary
rights?" **Yes**: the app shows what users publish to relays, under the terms of use, and hosts
none of it.

### Availability

Every storefront, **China included**. Apple removes apps that use CallKit from the China App Store
(China's MIIT rules), so the app switches CallKit off there instead of leaving China out: when the
App Store storefront of the signed-in Apple ID is China (StoreKit's `SKPaymentQueue.storefront`
country code `CHN`), `CallKitAvailability.isCallKitAllowed()` is false, no `CXProvider` is made,
and voice and video calls run on the app's own call screen only (an incoming call vibrates
instead of showing the system ringing screen). Everywhere else calls use CallKit. The switch is
`apps/iosApp/src/iosMain/.../ios/call/CallKitAvailability.kt`; the call layer reads it each time a
call starts or rings. If the review notes for the China storefront are asked about calls, the
answer is that the build makes no CallKit calls there.

### Export compliance

`ITSAppUsesNonExemptEncryption` is `false` in the Info.plist (`xcode/project.yml`). The app
implements standard encryption (NIP-44 and NIP-04 for messages, MLS for groups) and includes a Tor
client, beyond the HTTPS iOS provides, and declares it exempt, as Damus, Nostur and White Noise
declare theirs. With the key set, builds reach App Store Connect already answered, so neither a
manual upload nor CI stops at "Missing Compliance". With `true`, App Store Connect rejects the
upload (error 90592) until Apple has reviewed the app's encryption documentation and issued a code
for `ITSEncryptionExportComplianceCode`.

`false` is a legal declaration, not a build setting: it holds only while one of the US export
exemptions applies and its filing is kept current. Which one is the account holder's call; this
file is not legal advice. The two that fit an app like this:

- Publicly available encryption source code (EAR 742.15(b)): the whole source is published under
  MIT, so a one-time email to BIS (crypt@bis.doc.gov) and the NSA (enc@nsa.gov) with the
  repository URL.
- Mass market (EAR 5D992.c, License Exception ENC): the annual self-classification report to BIS.

App Store Connect still asks about France for an app with encryption sold there (the ANSSI
declaration): file it, or leave France out of Availability until it is filed. Set the key back to
`true` if the classification changes, and file the app's encryption documentation first.

### Sign-in information

Not required: the reviewer creates an account on the first screen (`Sign Up`), with no email or
phone number. The notes say so. Leave "Sign-in required" unchecked.

### App Review notes

`metadata/review_information/notes.txt` covers how to sign in, where the report, block, filter and
account deletion controls are, why zaps are not in-app purchases, and what the Nostr apps are.
Contact: `metadata/review_information/` (add a phone number in App Store Connect; it is not
committed).

## Guidelines the app is built to pass

| Guideline | Where |
|---|---|
| 1.2 User-generated content: terms, filter, report, block, contact | `StoreTermsGate` shows the terms before the first sign-in (commonsUI `account/ui/legal/TermsGate.kt`); report and block on every post and profile; Security Filters; sensitive posts behind a warning by default (`showSensitiveContent = null`); contact in PRIVACY.md and the notes |
| 2.1 Completeness | Screens iOS lacks are left out of menus (`canOpen`); a link to one opens the note it is about (`UnavailableScreen`) |
| 2.5.6 Browsing the web | The in-app browser (the Browser tab, links in notes, pinned web apps) is `WKWebView` (`ios/browser/IosBrowserPage.kt`); no other engine is bundled |
| ATS (2.5.1 / App Store Connect's ATS question) | `NSAllowsArbitraryLoadsInWebContent` only: the browser opens any address the user types or taps, and plain `http://` sites are part of the web (shown "Not secure" in the pill). The app's own connections stay under ATS; the `.onion` exception covers Tor relays and sites. Justification for review: "Amethyst includes a general web browser; this key applies only to WKWebView content the user navigates to." |
| 2.3.10 No other platforms | Neither the listing nor the iOS screens mention Android: the fallback notice and the camera-permission text have iOS wording |
| 3.1.1 In-app purchase | Nothing is sold and nothing is unlocked. Zaps are gifts between users, paid from the user's own wallet (3.2.1(vii)); the developer donation card is off on iOS (`releaseNotesId` is null) |
| 3.1.5(i) Wallets | The Cashu and on-chain wallets hold funds, which the App Store allows only from an organization account; the app ships from an individual account, so the build leaves them out (`offersInAppWallets`). NWC and external wallet apps stay |
| 3.2.2(i) No store of other apps | The NIP-82 software catalogue ("App Store" in the menu) is withdrawn on iOS (`IosAppRoot.registerDestinations`); a software app note opens as a note |
| 4.7 Mini apps and games | Napplets and nSites run as HTML5 in WKWebView, listed with names and descriptions, with every signing request confirmed by the user; carts run in a sandboxed interpreter |
| 5.1.1(i) Privacy policy | Linked in the listing and in Settings > Legal (`storeLegalSettingsCategory`) |
| 5.1.1(v) Account deletion | Settings > Danger Zone > Request to Vanish (NIP-62); a settings search for "delete account" finds it |
| 5.1.2 Data use | Data Not Collected; privacy manifest with the required-reason APIs |
| Permissions | Each usage string in `xcode/project.yml` says when the app asks, websites in the in-app browser included (camera, microphone, location, each per site and asked first); location is approximate and while in use |
| 2.5.4 Background modes | `audio` only, for playback on the lock screen and in picture in picture, and for a call's audio while the app is in the background. No `voip` mode and no PushKit: calls ring only while the app runs |
| 5 China (CallKit) | CallKit is off on the China storefront (`CallKitAvailability`): calls there use the in-app call screen only. See "Availability" |

## What may still come back from review

- **Zaps (3.1.1).** Apple has asked Nostr clients before to remove zaps on posts, treating a tip
  attached to a post as payment for digital content. The notes argue they are person-to-person
  gifts paid by the user's own wallet. If a reviewer disagrees, the fallback is to keep zaps on
  profiles and hide them on posts in the iOS build, behind a platform flag like
  `offersInAppWallets`.
- **Moderation response (1.2).** Reviewers sometimes ask how the developer removes reported
  content within 24 hours. The app cannot delete from relays it does not run. The answer in the
  notes is that reports are read and forwarded within 24 hours, and that the reporting user stops
  seeing the content at once. A developer-maintained mute list applied by default would be the
  next step if that is not enough.
- **IPv6-only networks.** App Review tests on NAT64. Relays and media go through NSURLSession,
  which handles it. Tor, the relay connections it carries, and audio rooms (not in this build) are
  the paths to watch on a TestFlight build on such a network.
- **iPad.** Review runs the iPhone layout and the wide layout. Check both on TestFlight.
