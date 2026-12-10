# Life Counter

A two-player TCG life counter for Android, built with Kotlin and Jetpack Compose. 

| Portrait | Landscape |
|----------|-----------|
| ![Portrait mode](portrait-mode.png) | ![Landscape mode](landscape-mode.png) |

## Features

- **Two life totals at once**, one per screen half, opponent's side rotated 180°.
- **Tap / hold to adjust**: single tap ±1; press-and-hold jumps by 5 and keeps repeating while held.
- **Grouped history**: rapid changes accumulate into one entry (committed 1s after the last change). The pending delta shows in a smaller font above the total while uncommitted.
- **Round timer** that counts up, auto-starts on the first life change, and pauses/resumes on tap.
- **History log** timestamped with round-timer time (mm:ss).
- **Card search-as-you-type** against the GoAgain API, with card images.
- **Rules reference**: full-text search and browse of the official Flesh & Blood rules documents (Comprehensive Rules, Tournament Rules, Penalty Guidelines), with jump-to-rule, tappable cross-references, and keyword peeks. Ships bundled and self-updates from `rules.fabtcg.com` when a newer, still-valid version is available.
- **Reset** with a confirmation dialog offering 40 or 20 starting life.

## Build & Run

Uses the Gradle wrapper (no system Gradle needed); the build is pinned to JDK 21.

```bash
./gradlew assembleDebug     # build debug APK
./gradlew installDebug      # build + install on a connected device/emulator
./gradlew test              # JVM unit tests
```

## Architecture

Single-activity MVVM Compose app:

- `MainActivity` hosts the Compose UI.
- `GameViewModel` owns game state as a `StateFlow<GameState>`; all mutations (life changes, timer ticks, reset) flow through it so history logging happens in one place.
- `GameState` / `LifeChange` immutable data classes.
- `CardSearchViewModel` declarative Flow pipeline (`debounce` → `distinctUntilChanged` → `flatMapLatest`) for card search.
- Rules reference is offline-first: `CrRepository` serves cache → bundle and only adopts a network update that still parses to a valid document; `CrProvider` memoizes each parsed doc and refreshes once per launch. `CrDocument` parses the text into structured, searchable entries.

Press-and-hold repeat and the round timer are driven by coroutines in the ViewModel layer.

## Disclaimer

This is an unofficial fan project, not affiliated with, endorsed by, or sponsored by Legend Story Studios. Flesh and Blood™, its card images, game symbols and rules documents are trademarks and/or copyright of Legend Story Studios, and are used here for non-commercial fan purposes only. Card data and images are provided by the GoAgain API.
