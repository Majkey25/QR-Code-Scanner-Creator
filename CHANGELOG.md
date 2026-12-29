# Changelog

## 1.2.2 - 2026-12-29

- Updated the camera, user interface and advertising libraries.

## 1.2.1 - 2026-12-28

- Read gallery images in strips to use less memory when scanning large pictures.

## 1.2.0 - 2026-12-27

- Choose a code type and check the decoded contents before sharing. The full-screen preview stays bright. Go back to edit the same draft without entering it again.

## 1.1.12 - 2026-12-26

- Copy camera brightness data in bulk before scanning. Keep the existing QR decoder and handle row padding and interleaved pixels.
- Reject incomplete camera frames before copying any pixels into the reusable buffer.

## 1.1.11 - 2026-12-12

- Preserve hidden network and WPA3 settings when passing scanned Wi-Fi codes to Android.
- Pause camera scanning during manual entry and image selection. Check camera access again on return.
- Keep drafts and pending contact and logo selections when the screen rotates.
- Generate QR codes and load contacts and logos in the background. Ignore repeated taps while generating or sharing.
- Keep rectangular logos in proportion in previews and shared PNGs.

## 1.1.10 - 2026-10-24

- Remove external coffee contributions from the Google Play edition while keeping them in GitHub APKs.
- Link the Play edition to a separate privacy, terms, refund and cookie policy page.
- Keep Premium purchases, purchase restoration and ad privacy controls unchanged.

## 1.1.8 - 2026-10-05

- Prepare shared PNG files off the UI thread while preserving 2048 × 2048 output.
- Cancel pending shares when the app pauses, the QR changes, or the Create screen closes.
- Give each share a separate temporary file so later shares do not replace earlier content.
- Limit shared-file cache to eight entries and clean files older than 24 hours on the next share.
- Show preparation failures beside Share and allow retry.

## 1.1.7 - 2026-10-05

- Show decoded QR results immediately without a full-screen ad gate.
- Remove unused interstitial preloading and scan/ad-frequency tracking.
- Keep consent-gated banner ads, Premium, and purchase restoration.
- Update privacy disclosures for current and older installed versions.

## 1.1.6 - 2026-10-03

- Generate and share QR codes as native 2048 × 2048 PNG files instead of 1024 × 1024.
- Keep QR preview edges sharp without image smoothing.

## 1.1.5 - 2026-09-08

- Fixed monthly and lifetime Premium restoration when one Google Play product query fails.
- Ignore outdated purchase queries and preserve existing Premium while another purchase is pending.
- Block another purchase until Google Play confirms ownership, including while a purchase is pending or Premium is already active.
- Added subscription management and cancellation in About, including when Premium is active.
- Explain optional monthly renewal and one-time lifetime billing before purchase.
- Stop ad preloading after Premium activation and invalidate cached ads when privacy choices change.
- Keep late ad callbacks from restoring a dismissed banner.
- Added a private privacy-contact address and clarified SDK storage and subscription management.
- Added linked terms, refund and cookie policies, keyboard navigation and light/dark contrast checks for the website.
- Clarified that coffee contributions do not activate Premium and that QR recognition does not verify a destination's safety.

## 1.1.4 - 2026-08-25

- Made the floating navigation controls fully opaque for consistent readability.
- Moved banner ads below completed content so they no longer interrupt Scan or Create workflows.

## 1.1.3 - 2026-08-25

- Removed the reserved app-bar regions so content scrolls naturally beneath the translucent controls.

## 1.1.2 - 2026-08-25

- Replaced the shared bottom navigation panel with two translucent Scan and Create controls.
- Improved the active-tab contrast and added a matching glass treatment to the top bar.

## 1.1.1 - 2026-08-25

- Fixed a release-only startup crash caused by WorkManager database initialization after R8 optimization.

## 1.1.0 - 2026-08-24

### Added

- QR scanning from images selected with Android Photo Picker.
- Unobtrusive adaptive banner ads and scan-completion interstitials capped at one every five minutes.
- Monthly and lifetime QR Premium purchase options with restore through the user's Google Play account.
- Google UMP consent and in-app ad privacy controls.

### Fixed

- Made the Create screen's content-type label readable in dark mode.
- Added a monochrome launcher icon for themed Android icons.

## 1.0.1 - 2026-08-24

### Changed

- Refined the interface with contextual Material You gradients, compact floating navigation, clearer surfaces, responsive QR preview, and improved scanner controls.

### Fixed

- Improved contrast and touch targets across phone, tablet, light, and dark layouts.

## 1.0.0 - 2026-08-24

### Added

- Local QR scanning with CameraX and ZXing.
- Native Android actions for web, Wi-Fi, contacts, phone, email, SMS, maps, and calendar content.
- QR creation for nine standard content types.
- Custom module, finder, and background colors; shape controls and optional logo.
- Permissionless contact and photo pickers, PNG sharing, English and Czech UI.
- Privacy policy, GitHub Pages site, CI, signed releases, and Google Play metadata.
