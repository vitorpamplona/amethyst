# WebRTC for iOS

The iOS app's calls (`apps/iosApp/src/iosWebRtcMain`) run on Google's WebRTC, prebuilt for iOS. It is
downloaded, not built and not committed: `fetch-webrtc-ios.sh` fetches the pinned release, checks
its SHA-256 and unpacks `WebRTC.xcframework` into `out/` (git ignores it).

| | |
|---|---|
| Distribution | [stasel/WebRTC](https://github.com/stasel/WebRTC): the official WebRTC sources built unmodified by a public GitHub Actions workflow (`scripts/build.sh`), VP8/VP9/AV1, H.264 through VideoToolbox, no FFmpeg |
| Version | 157.0.0 (Chromium M157), released 2026-11-05 |
| File | `WebRTC-M157.xcframework.zip`, SHA-256 `ffb1221be2138ecc6bc92300ae4f0157e18694d652db9921e4251992ea91a328` (the checksum the release's `Package.swift` pins) |
| License | BSD-3-Clause: the repository's `LICENSE.md` (its own BSD-3-Clause and the WebRTC project's) and `WebRTC.xcframework/LICENSE` in the zip (WebRTC's BSD-3-Clause). Permissive, so it may ship in the MIT app |
| Slices used | `ios-arm64` (devices), `ios-x86_64_arm64-simulator` |

GetStream's iOS build (`stream-video-swift-webrtc`, the iOS sibling of the `stream-webrtc-android`
library Android uses) was not taken: its repository carries a proprietary Stream.io source code
license agreement, not a permissive license.

Who runs the script: `:iosApp:fetchWebRtcIos` (the `webrtc` cinterop depends on it, Mac only),
XcodeGen's `preGenCommand` in `apps/iosApp/xcode/project.yml`, and CI's `build-ios-app` job.

To move to a newer release, change `VERSION`, `URL` and `SHA256` in the script together, taking
the checksum from that release's `Package.swift` and checking it against the downloaded file.
