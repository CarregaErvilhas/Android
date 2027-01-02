# O Carro Elétrico for Android

One monorepo, three apps for drivers and homes in Portugal, sharing the same plain-Kotlin engine and Material 3 Adaptive UI kit:

| App | Id | What |
| --- | --- | --- |
| **O Carro Elétrico** (`apps/carro`) | `com.ocarroeletrico.app` | The driver's mega app: Modo Simples (ELI5) and Modo Completo (Postos, Preços & OMIE, Guias & Lei, Comunidade). |
| **Cabo Solto** (`apps/cabosolto`) | `com.ocarroeletrico.cabosolto` | `#CaçaAosPostos` migration skeleton: same id and signing key as the current app. The silent trip radar, alerts and Android Auto come from the existing app and move here in a later PR (see [`apps/cabosolto/MIGRATION.md`](apps/cabosolto/MIGRATION.md)); this skeleton is not released. |
| **Renováveis** (`apps/renovaveis`) | `net.renovaveis.app` | Energy at home: solar, batteries, heat pumps, electricity and gas tariffs. No location, no LiteRT. |

**State:** v1 is distributed as a direct APK from <https://download.ocarroeletrico.com/ocarroeletrico.apk>. No Google Play Services.

## Layout

| Path | What |
| --- | --- |
| `brand/` | Submodule `CarregaErvilhas/Brand`: guides, mascots (`grupo/*.svg`), `group.json`, Nunito. |
| `voltaria/` | Submodule `CarregaErvilhas/voltaria` at the commit the bundle seeds are built from; Dependabot bumps both submodules weekly. |
| `core/common` | Plain Kotlin. `CacheJanitor` (cache TTLs), `UpdateSchedule` (check only on open: 8 h → 24 h → 7 days cap), `PowSolver` (SHA-256 micro-PoW), HTTP with ETag, `AgentPrompts` (AI apps and ELI5/Completo prompts). |
| `core/voltaria` | Plain Kotlin. Reads `voltaria-bundle-v1.json.gz`, accent-insensitive search, weekly ETag refresh refusing unknown `schema`. |
| `core/network` | Plain Kotlin. `chargers.json` (`SCHEMA` checked), AmpereArchive live status, FNV-1a 32 shards mod 256, `GridCell15km` (canonical `site_ids` batch per cell, never sorted by distance), `BaseMap` and `Streets` (PMTiles 15 km blocks). |
| `core/pricing` | Plain Kotlin. `Garage` (multi-vehicle, Voltaria catalogue + custom), `Wallet`, `OhmigoClient` (`/api/v1/session`, `/api/v1/quote`, separates `yours`), `CemeClient` (`/v1/session`, `/v1/simulate`, `/v1/omie/*`). |
| `core/oop` | Plain Kotlin. olh'o'posto station detail and comments loaded only on open, `#CaçaAosPostos` missions, photo cleaning (`PhotoFile`, `Mosaic`, `Sending`, `Answering`). |
| `ui-kit` | Compose Material 3 Adaptive: theme (system/light/dark + high contrast), Nunito, the 9 mascots as vectors 56–76 dp, swipeable vehicle chip, `NavigationSuiteScaffold` + `ListDetailPaneScaffold`, `KeystoreVault` (StrongBox → TEE), `AgentLauncherSheet`, `DirectUpdater`. |
| `apps/*` | The three apps. |
| `scripts/` | `build-voltaria-bundle.py` (builds the seed from `voltaria/`), `svg-to-vector.py`, `check-wrapper.sh`, `check-structure.py`, `release-version.sh`, `new-key.sh` (creates a per-app signing key and uploads it to GitHub). |

## Decisions

- **Zero duplicated pricing math.** Prices come from `ohmigo` (`/api/v1/quote`, which runs the same `quote.js`/`charging.js` as `/mcp`) and `CEME` (`/v1/simulate`, `/v1/omie/*`). The app only shows what they answer.
- **GPS never leaves the phone and never touches disk.** Position lives in RAM. To price nearby stations the app sends the canonical batch of `site_ids` of a fixed ~15×15 km grid cell (`GridCell15km`), sorted by id, never by distance; distance sorting happens on the phone. Vehicle nicknames are never sent.
- **Anonymous 24 h session with micro-PoW.** `POST /api/v1/session` mints a random `sid` after a SHA-256 proof of work (~16 leading zero bits, about 20 ms once a day). Rate limits count per `sid`, not per carrier IP.
- **Cache expires.** Live status and quotes: 15 min. Visited station details: LRU 20, purged at 24 h on start. PMTiles street blocks not used for 14 days: purged. Unsent drafts: 48 h. Nothing is kept forever.
- **Updates only on open.** `versions.json` on our own CDN with ETag. Within 48 h of installing a version: every 8 h. Then 24 h until day 5. Then at most every 7 days. No background timers. GitHub is only contacted when the person accepts an update.
- **Permissions per app.** `apps/carro`: foreground location on request only, no background location, no location foreground service. `apps/cabosolto`: the only app with the trip service. `apps/renovaveis`: no location, no `core/oop`, no `core/network`, no LiteRT.
- **No Google Play Services.**
- **Two modes.** Modo Simples (ELI5: Carregar, Boa Hora?, Dúvidas) and Modo Completo (Postos, Preços & OMIE, Guias & Lei, Comunidade), chosen on first start and switchable without a two-line top bar.
- **Accessibility first.** Colour never alone (icon + shape + text), high contrast mode, 48 dp targets, `fontScale` up to 200%, TalkBack `customActions` on the vehicle chip, reduced motion respected.
- **Languages: `pt-PT` and `en-GB`,** written in each language, chosen per app with Android's per-app language (`locales_config.xml`).
- **Content ships inside the APK.** `assets/voltaria-bundle-v1.json.gz` is built by `scripts/build-voltaria-bundle.py` from the `voltaria/` submodule at the commit this repository pins (Dependabot bumps it weekly like `brand/`); CI checks the seeds against that commit. Weekly ETag refresh from `voltaria.ocarroeletrico.com/<app>/voltaria-bundle-v1.json.gz` (`carro` and `renovaveis` have separate selections and the app refuses a bundle for another app); a future `schema: 2` is ignored in safety.

## Build and test

With JDK 17 and the Android SDK (platform 37):

```sh
./gradlew :core:common:test :core:voltaria:test :core:network:test :core:pricing:test :core:oop:test
./gradlew :apps:carro:assembleRelease :apps:renovaveis:assembleRelease :apps:cabosolto:assembleRelease
```

Without a JDK:

```sh
python3 scripts/check-structure.py
python3 scripts/build-voltaria-bundle.py --check
```

## Signing and releases

Each app has its own release key, kept out of this repository (`*.p12`, `*.jks` and `*.keystore` are
git-ignored) and stored in its own `main`-only GitHub Actions environment (`android-release-<app>`):

| App | Key | Environment | Release tag & asset | Status |
| --- | --- | --- | --- | --- |
| O Carro Elétrico (`carro`) | `carro.p12` | `android-release-carro` | `carro-vX.Y.Z` (`ocarroeletrico.apk` + `.sha256`) | Environment provisioned; published by `.github/workflows/android-release.yml`. |
| Renováveis (`renovaveis`) | `renovaveis.p12` | `android-release-renovaveis` | `renovaveis-vX.Y.Z` (`renovaveis.apk` + `.sha256`) | Environment provisioned; published by `.github/workflows/android-release.yml`. |
| Cabo Solto (`cabosolto`) | `cabosolto.p12` | `android-release-cabosolto` | `cabosolto-vX.Y.Z` (future) | **Excluded until ported above `0.9.0`.** Must reuse the existing Cabo Solto key (`new-key.sh` refuses `cabosolto`). |

`.github/workflows/android-release.yml` runs on pushes to `main` touching
`apps/carro/build.gradle.kts` or `apps/renovaveis/build.gradle.kts`, and via `workflow_dispatch`
(`carro`, `renovaveis` or `both`). An unprivileged `build` job runs all checks, tests, lint and
`assembleRelease`, and uploads unsigned APKs for one day. Isolated per-app `publish-*` jobs
(zero checkout, zero Gradle, zero third-party code) verify 16 KB page alignment (`zipalign -c -P 16 4`),
sign with `apksigner`, verify `ANDROID_CERT_SHA256`, attest the APK with `actions/attest`, and publish
the GitHub release. When a key is lost, everyone has to uninstall and start again; keep a backup in a
password manager and one other place.

## Licences

The code in this repository is MIT. The mascots in `brand/grupo/` are brands, outside the licence. Nunito is under the SIL Open Font License 1.1. `ohmigo-mcp` is AGPL-3.0-only and is only ever called over HTTP, never copied here.
