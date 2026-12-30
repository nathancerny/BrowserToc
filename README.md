# BrowserToc

**BrowserToc** is a store-safe, vertical-swipe **RSS Reader, Classic Web Games & Live Web Deck Browser** for Android and iOS/iPadOS.

Flip through curated RSS feeds in native **Reader Mode** (Dark / Light / Sepia), play classic web games inside a clean sandboxed browser, and share or import custom decks using the open `browsertoc-deck-v1` JSON format or standard OPML files.

## Key Design Principles

- **Store-safe by design:** No third-party JavaScript injection, no clipboard/DOM scraping, no hidden remote config flags, and no trademarked third-party defaults.
- **Native RSS Reader Mode:** Parses RSS 2.0, Atom, and JSON Feed natively with offline caching, hero images, Dark/Light/Sepia themes, S/M/L text sizing, and 1-tap switching to the live webpage.
- **Non-blocking floating controls:** Starts as a tiny draggable **B** bubble with 100% touch pass-through when collapsed, plus optional **Side Rail** and **Gestures** modes.
- **Two-finger swipe anywhere:** Navigate between cards without conflicting with scrolling, pinch-to-zoom, or drag gestures inside web games.
- **Open & portable decks:** Export/import decks as `browsertoc-deck-v1` JSON or import existing OPML RSS subscriptions.
- **Shared cookie logins:** Sites stay signed in natively via WebView / WKWebView cookies with per-domain cookie clearing inside the Hub (`Saved → Logins`).

## Starter Decks

| Deck | Kind | Sources |
| --- | --- | --- |
| **Games & Puzzles Feed** | RSS Reader | Puzzling SE, Futility Closet, Lichess, BoardGameGeek, Rock Paper Shotgun, Eurogamer, Polygon, Kotaku |
| **Classic Web Games** | Web Games | 2048, Minesweeper, Nonograms, Star Battle, Slitherlink, Daily Sudoku, Guardian Quick Crossword |
| **Top News** | RSS Reader | NPR News, BBC World, The Guardian, PBS NewsHour |
| **Tech & Maker** | RSS Reader | Hacker News, Ars Technica, The Verge, Lobsters |
| **Science & Curiosity** | RSS Reader | NASA News, Quanta Magazine, ScienceDaily |
| **Webcomics** | RSS Reader | xkcd, SMBC |

## Shareable Deck Format (`browsertoc-deck-v1`)

See [`schemas/deck-v1.schema.json`](schemas/deck-v1.schema.json) for the full schema.

```json
{
  "schema": "browsertoc-deck-v1",
  "title": "Weekend Puzzle Feeds",
  "kind": "rss",
  "category": "Games",
  "items": [
    {
      "title": "Puzzling Stack Exchange",
      "url": "https://puzzling.stackexchange.com/feeds",
      "tags": "puzzles riddles"
    }
  ]
}
```

## Building & Downloads

### Android
- **Latest APK (direct download):** https://github.com/nathancerny/BrowserToc/releases/latest/download/BrowserToc.apk
- **All releases:** https://github.com/nathancerny/BrowserToc/releases

```bash
cd android
gradle assembleDebug
```
Output: `android/app/build/outputs/apk/debug/app-debug.apk`

Install on Android via Chromebook Linux terminal:
```bash
adb install -r /mnt/chromeos/MyFiles/Downloads/BrowserToc.apk
```

### iOS / iPadOS (GitHub Actions)
This repo includes `.github/workflows/build-ios.yml`, which generates the Xcode project with **XcodeGen**, builds an unsigned universal Release app (iPhone + iPad, iOS 16+), and uploads `BrowserToc-iOS-IPA`.

To install on an iPhone or iPad:
- Download `BrowserToc-iOS-IPA` from the Actions tab and sideload with **SideStore** (or AltStore / Sideloadly).
- For TestFlight distribution, open the generated project in Xcode with an Apple Developer account and Archive → Upload.

## Repository Structure

```text
BrowserToc/
├── android/                  # Kotlin Android app (com.browsertoc.app)
├── ios/                      # SwiftUI iOS/iPadOS app (XcodeGen project.yml)
├── schemas/                  # JSON schema for browsertoc-deck-v1
└── .github/workflows/        # GitHub Actions macOS iOS IPA build
```
