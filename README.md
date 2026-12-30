# FeurTok

**Intentional TikTok for Android — with a YouTube-style thumbnail FYP, explicit pagination (no infinite scrolling), and a non-swipe Watch view with "Up Next" recommendations.**

FeurTok is an open-source standalone Android client built in the same minimalist, monochrome, distraction-free family as FeurTube and FeurStagram. Instead of trapping you in TikTok's hypnotic vertical infinite-swipe feed, FeurTok transforms your real TikTok FYP into a calm, intentional YouTube-style browsing experience — with no root and no binary APK patching required.

## How FeurTok Changes TikTok

| Intentional YouTube-style FYP | Anti-doomscroll protections |
|---|---|
| **Thumbnail Grid FYP** (choose a video before watching) | Blocks infinite vertical swipe scrolling |
| **Explicit Pagination** (`← Sebelumnya` / `Muat Berikutnya`) | Gates background feed prefetches until you ask for the next batch |
| **Watch View + Rekomendasi Selanjutnya** (below in portrait, side in landscape) | Disables auto-advance & background feed autoplay |
| Duration filter chips (`All`, `< 30s`, `30s–2m`, `> 2m`) | Blocks TikTok LIVE, Shop, Explore, Ads & "Open App" upsells |
| Configurable layout (2–4 col grid or 1-col YouTube mobile) & batch size (8/12/16/20) | Optional hide FYP completely, hide Comments, hide Like/View counts |
| Playback speed (`0.75x–2x`), Loop toggle & background audio | Standard TikTok sign-in preserved cleanly |

## Key Features

- **YouTube-Style FYP & Pagination**: Browse your TikTok For You and Following feeds as clean monochrome thumbnail cards with duration badges, creator info, and titles. Pages stop cleanly after your chosen batch size (`8`, `12`, `16`, or `20` videos) until you explicitly tap **Muat Berikutnya**.
- **Dedicated Non-Swipe Watch View**: Tapping a card (or opening a shared TikTok link) opens a distraction-free single-video player with scrub bar, speed control, loop toggle, no auto-advance, and a finite **Rekomendasi Selanjutnya** (Up Next) list below (portrait) or beside (landscape) the player.
- **Individual Runtime Toggles**: Toggle Infinite Scroll protection, Auto-advance, LIVE, Shop/Explore, Ads, Strict FYP block, Up Next list, Comments, and Like/View counts from the monochrome Settings screen.
- **Permanent Lock**: Freeze your currently blocked surfaces per settings session. You can still tighten restrictions later, but frozen blocks cannot be turned back off without reinstalling.
- **Unlock Timer**: Set a daily (midnight refill) or weekly (Monday refill) time allowance for chosen blocked surfaces with a draggable monochrome countdown pill (**Pause** / **Skip**).
- **Custom Navigation Bar & Landing Page**: Choose which bottom tabs (`FYP`, `Following`, `Search`, `Profile`) are visible and set your cold-start landing tab.
- **Display, Playback & Privacy**: Hardware **Grayscale** mode, AMOLED `#0E0E0E` **Force pure dark**, **Background audio playback**, TikTok telemetry/analytics blocking, and automatic GitHub Releases update checks.

## Project Structure

```text
FeurTok/
├── .github/
│   ├── release.yml                       # GitHub Release Notes category configuration
│   ├── scripts/
│   │   ├── resolve_release.py            # Merged PR detector & SemVer tag resolver
│   │   └── generate_changelog.py         # Structured Markdown changelog generator
│   └── workflows/
│       ├── build.yml                     # Static tests, unit tests & debug APK artifact
│       └── release.yml                   # Tag, PR-merge & manual APK release workflow
├── tests/
│   └── test_devops_contracts.py          # Static contract test suite (Python unittest)
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/java/com/feurtok/app/
│       │   ├── MainActivity.kt           # Monochrome shell, WebView host, fullscreen player
│       │   ├── core/
│       │   │   ├── FeurConfig.kt         # Preferences, pagination config & Permanent Lock
│       │   │   ├── UnlockTimerManager.kt # Daily/weekly allowance & countdown logic
│       │   │   ├── RequestFilter.kt      # Network ad/telemetry blocker & URL router
│       │   │   └── TikTokScriptBuilder.kt # YouTube-style FYP grid, pagination & Watch view engine
│       │   ├── ui/
│       │   │   ├── MonochromeTokens.kt   # Material 3 Expressive monochrome design tokens
│       │   │   ├── ExpressiveSwitch.kt   # Custom canvas-drawn monochrome switch
│       │   │   ├── SettingsDialog.kt     # Full-screen overview + subpage settings UI
│       │   │   └── FloatingTimerPill.kt  # Draggable session countdown pill
│       │   ├── update/
│       │   │   └── UpdateChecker.kt      # GitHub Releases version check
│       │   └── web/
│       │       └── FeurWebView.kt        # Background-capable WebView & JS bridge
│       └── test/java/com/feurtok/app/core/
│           ├── FeurConfigTest.kt
│           ├── UnlockTimerManagerTest.kt
│           └── RequestFilterAndScriptTest.kt
└── docs/
    ├── DESIGN.md
    └── PRIVACY.md
```

## Building the APK

### Option 1: Automatic Build on GitHub Actions (Recommended from a phone)
1. Push this repository to GitHub.
2. Open the **Actions** tab -> **Build & Test FeurTok**.
3. Download the compiled `FeurTok-debug-apk` artifact directly to your phone and install it.
4. To publish a signed release APK, push a version tag such as `v0.1.0` (optionally configuring `FEURTOK_KEYSTORE_BASE64`, `FEURTOK_KEYSTORE_PASS`, `FEURTOK_KEY_ALIAS`, and `FEURTOK_KEY_PASS` in GitHub Repository Secrets).

### Option 2: Local Build (JDK 17/21 + Android SDK)
```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug -Pfeurtok.repo=<your-username>/FeurTok
```

## Release Automation (GitHub Actions)

FeurTok includes an automated release workflow (`.github/workflows/release.yml`) that runs static contract tests, executes Android unit tests (`./gradlew testDebugUnitTest`), builds the Release APK + SHA-256 checksum, generates a structured changelog, and publishes a GitHub Release compatible with the in-app `UpdateChecker`.

### Supported Release Triggers
1. **Version Tag Push (`v*`):**
   ```bash
   git tag -a v0.2.0 -m "Release v0.2.0"
   git push origin v0.2.0
   ```
   Builds `FeurTok-v0.2.0.apk` and `FeurTok-v0.2.0.apk.sha256` and publishes the release with a categorized changelog.
2. **Automatic Pull Request Merge (`main` / `master`):**
   Whenever a Pull Request (from the same repository or a fork) is merged into `main` or `master`, the workflow verifies the merged PR via GitHub's API, resolves the next SemVer tag (`vX.Y.Z` based on `app/build.gradle.kts` `versionName` and existing tags — automatically bumping the patch version if `v<versionName>` already exists), builds and tests the Release APK, creates & pushes the annotated tag, and publishes the GitHub Release with full changelog and PR reference. Unmerged closed PRs and non-PR direct commits do not trigger automatic PR releases.
3. **Manual Dispatch (`workflow_dispatch`):**
   Trigger **Release FeurTok APK** manually from the **Actions** tab with optional `tag` (e.g. `v0.2.0-rc.1`) and `prerelease` inputs.

### Optional Signing Secrets
Configure these in **Settings → Secrets and variables → Actions** to sign release APKs with your production keystore:
- `FEURTOK_KEYSTORE_BASE64` — Base64-encoded `.jks`/`.keystore` file
- `FEURTOK_KEYSTORE_PASS` — Keystore password
- `FEURTOK_KEY_ALIAS` — Key alias (defaults to `feurtok` if omitted)
- `FEURTOK_KEY_PASS` — Key password (defaults to `FEURTOK_KEYSTORE_PASS` if omitted)

If `FEURTOK_KEYSTORE_BASE64` is not set, the workflow safely falls back to debug signing and notes this status in the generated release changelog.

## Disclaimer

FeurTok is an independent, unofficial open-source project and is not affiliated with TikTok or ByteDance.
