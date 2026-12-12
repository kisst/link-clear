# Link Clear

[![F-Droid](https://img.shields.io/f-droid/v/app.linkclear)](https://f-droid.org/packages/app.linkclear/)
[![Latest release](https://img.shields.io/github/v/release/kisst/link-clear?sort=semver)](https://github.com/kisst/link-clear/releases/latest)
[![CI](https://github.com/kisst/link-clear/actions/workflows/ci.yml/badge.svg)](https://github.com/kisst/link-clear/actions/workflows/ci.yml)
[![License: GPL v3](https://img.shields.io/badge/license-GPL--3.0-blue.svg)](LICENSE)

Link Clear is an Android app that strips tracking parameters from URLs using
the bundled [Link Clear rules](https://github.com/kisst/link-clear-rules), a
maintained fork of the [ClearURLs](https://gitlab.com/ClearURLs/rules) ruleset.
It works entirely offline by default: paste or share a link, get back the same
link with tracking noise removed.

**[Get it on F-Droid](https://f-droid.org/packages/app.linkclear/)** — or
**[download the latest APK](https://github.com/kisst/link-clear/releases/latest)**
directly (Android 8.0+). See [installation options](docs/INSTALL.md) for
Obtainium and sideloading.

## Surfaces

- **Share target** — share a link to Link Clear from any app. You land on a
  confirmation screen showing the cleaned URL with **Copy**, **Share**, and
  **Open** actions. If the "Automatic action" setting is enabled, the chosen
  action runs immediately instead of showing the confirmation screen.
- **Quick Settings tile** — add the "Clean clipboard" tile to your Quick
  Settings panel. Tapping it cleans the current clipboard contents in place.
- **In-app editor** — open the app directly for a **Paste Clean** /
  **Paste Raw** editor with a live before/after diff of what was removed.

## Settings

- **Resolve shortened links** — opt-in, network-based unshortening of
  redirect/shortener links (e.g. `t.co`, `bit.ly`) before cleaning. **Off by
  default.**
- **Automatic action** — when enabled, the share flow skips the confirmation
  screen and automatically performs a chosen action: re-share, copy, or open
  the cleaned link. **Off by default.**
- **Rules** — the default ruleset plus optional extensions, merged top to
  bottom. The default is Link Clear rules, bundled with the app. You can
  switch it off or point it at another location, such as a self-hosted
  mirror, and "Reset to default" restores the built-in location. Extensions
  are community rulesets added from https URLs, or rules you paste in
  ClearURLs JSON format. An extension can replace a default provider by using
  the same name. See [Rule extensions](docs/rule-extensions.md) for examples
  and [ADR 0008](docs/adr/0008-own-rules-fork-with-extensions.md) for the design.
- **Update rules now** — manually trigger a WorkManager job that refreshes
  every URL-backed source over an unmetered connection: the default rules
  from `https://kisst.github.io/link-clear-rules/` (or your chosen location)
  and any URL extensions. Optional; the app works fully offline with its
  bundled rules and never runs this on its own.

## Privacy

Link Clear is offline by default and requires no runtime permissions. The
`INTERNET` permission is declared in the manifest but is only exercised by
two opt-in paths: the shortened-link resolver and user-triggered rule
downloads. Neither runs unless you turn on the corresponding setting, change
a rules location or add a rules URL, or explicitly tap "Update rules now."

## Architecture

The project is split into three Gradle modules:

- **`:core`** — pure Kotlin/JVM cleaning engine (rule loading, rule
  application, URL extraction). No Android dependencies; fully unit-tested.
- **`:unshorten`** — opt-in OkHttp-based resolver for shortened/redirect
  links, used only when "Resolve shortened links" is enabled.
- **`:app`** — the Android application: Jetpack Compose UI, share receiver,
  Quick Settings tile service, settings storage (DataStore), and the
  WorkManager-based rule updater.

Target platform: minSdk 26, compileSdk/targetSdk 35. Kotlin throughout, UI
built with Jetpack Compose and Material 3.

## Install & build

Link Clear targets Android 8.0+ (minSdk 26). Install it from
[F-Droid](https://f-droid.org/packages/app.linkclear/), sideload an APK, or
build from source (JDK 17 + Android SDK 35, using the committed Gradle
wrapper):

```bash
./gradlew :app:assembleDebug          # debug APK
./gradlew :core:test :unshorten:test :app:testDebugUnitTest   # unit tests
```

Full instructions — prerequisites, release builds, instrumented tests, and
troubleshooting — are in [`docs/INSTALL.md`](docs/INSTALL.md).

F-Droid builds Link Clear from source and verifies the result is byte-for-byte
reproducible against the APK published on GitHub Releases, then publishes it
under the **developer signature** rather than its own key
([reproducible builds, "Path 2"](docs/fdroid-metadata/README.md)). F-Droid,
Obtainium, and manually sideloaded builds therefore share one signing key, so
you can switch between them without uninstalling and reinstalling.

## Contributing

Contributions are welcome. See [`CONTRIBUTING.md`](CONTRIBUTING.md) for the
workflow, quality gates, and project conventions.

## Design decisions

The [`docs/adr/`](docs/adr/) directory records the architectural decisions
behind Link Clear — why there's no background clipboard monitor, why it
maintains its own fork of the ClearURLs ruleset, why unshortening is opt-in, and
more.

## License & credits

Link Clear is licensed under the **GNU General Public License v3.0** — see
[`LICENSE`](LICENSE).

URL-cleaning rules come from
[Link Clear rules](https://github.com/kisst/link-clear-rules), a fork of the
[ClearURLs project](https://gitlab.com/ClearURLs/rules) rules, licensed under
LGPL-3.0. A snapshot is bundled in `:core` so the app works offline out of the
box (refresh it with `scripts/update-bundled-rules.sh`; its source commit is
recorded in `core/src/main/resources/linkclear/SOURCE`). The app can also
refresh it from `https://kisst.github.io/link-clear-rules/` via "Update rules
now".

Downloaded rulesets are validated before use. The response must be HTTPS,
under a size cap, and valid JSON. The default ruleset must also look complete
(a minimum number of providers, well-known providers present), and every
extension pattern must compile. Downloads are **not cryptographically
signed**. This is a known limitation; see `RuleUpdateWorker` for details.
