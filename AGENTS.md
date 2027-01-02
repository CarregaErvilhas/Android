# AGENTS.md

Monorepo for the group's Android apps: **O Carro Elétrico** (`apps/carro`), **Cabo Solto** (`apps/cabosolto`) and **Renováveis** (`apps/renovaveis`).

## Layout

| Path | What |
| --- | --- |
| `brand/` | Submodule of `CarregaErvilhas/Brand`: guides (`VOZ.md`, `DESIGN.md`, `MASCOTES.md`, `NOMES.md`), mascots (`grupo/*.svg`), `group.json`, Nunito. Never edit here; move the submodule pointer. |
| `voltaria/` | Submodule of `CarregaErvilhas/voltaria` at the commit the bundle seeds are built from; Dependabot bumps it and `brand/` weekly. |
| `core/common/` | Plain Kotlin. `CacheJanitor` (TTLs), `UpdateSchedule`, `PowSolver`, HTTP with ETag, `AgentPrompts`. |
| `core/voltaria/` | Plain Kotlin. Reader, accent-insensitive search and weekly ETag update of `voltaria-bundle-v1.json.gz`. |
| `core/network/` | Plain Kotlin. `chargers.json`, AmpereArchive live status, FNV-1a shards, `GridCell15km`, `BaseMap`, `Streets`. |
| `core/pricing/` | Plain Kotlin. `Garage`, `Wallet`, `OhmigoClient`, `CemeClient`. |
| `core/oop/` | Plain Kotlin. olh'o'posto detail, comments, missions `#CaçaAosPostos`, photo cleaning. |
| `ui-kit/` | Android library. Compose Material 3 Adaptive theme, mascots, swipeable vehicle chip, `KeystoreVault`, `AgentLauncherSheet`, `DirectUpdater`. |
| `apps/carro/` | Mega app `com.ocarroeletrico.app`. |
| `apps/cabosolto/` | `#CaçaAosPostos` app `com.ocarroeletrico.cabosolto` (same id and signing key as the old app). |
| `apps/renovaveis/` | Energy at home `net.renovaveis.app`, no location, no LiteRT. |
| `scripts/` | `build-voltaria-bundle.py`, `svg-to-vector.py`, `check-wrapper.sh`, `check-structure.py`, `release-version.sh`, `new-key.sh`. |

## Rules

- English for README, AGENTS, code comments and commits. App strings: `pt-PT` (AO90) and `en-GB` in `values/` (en-GB default) and `values-pt/` (pt-PT), written in each language, not translated. Follow `brand/VOZ.md`: «tu», no emojis, names as `brand/NOMES.md` writes them (ohmigo lower case, olh'o'posto with both apostrophes, MOBI.E in capitals, NAP not PAN).
- `core/*` is plain Kotlin (JVM 17) with zero `android.*` imports. No Google Play Services anywhere.
- Zero duplicated pricing math: prices come from `ohmigo` `/api/v1/quote` and `CEME` `/v1/*`. The app never recomputes CEME/TAR/IEC/IVA.
- Privacy: GPS stays in RAM and never touches disk; never send coordinates to `ohmigo` (send a canonical 15 km cell batch of `site_ids`); never send vehicle nicknames; anonymous 24 h session with micro-PoW; no device identifiers.
- Permissions: `apps/carro` asks only foreground location when needed; zero `ACCESS_BACKGROUND_LOCATION`, zero `FOREGROUND_SERVICE_LOCATION`. `apps/renovaveis` asks no location at all.
- `allowBackup="false"`, `dataExtractionRules` blocking cloud and cable extraction. Secrets in `KeystoreVault` (AES-256-GCM, StrongBox with TEE fallback).
- DCO: `git commit -s`.
- Public repo: no IPs, resource IDs, personal emails, cloud account names or personal dates.
- `ohmigo-mcp` is AGPL-3.0-only: never copy its code here. This repository is MIT; mascots stay outside the licence.

## Checks

No JDK is needed for the Python checks:

```sh
python3 scripts/check-structure.py
python3 scripts/build-voltaria-bundle.py --check
```

With JDK 17 and the Android SDK (platform 37):

```sh
./gradlew --no-daemon :core:common:test :core:voltaria:test :core:network:test :core:pricing:test :core:oop:test
./gradlew --no-daemon :apps:carro:lintRelease :apps:carro:assembleRelease
```

CI runs the same in `.github/workflows/android.yml`.

## Releases

`.github/workflows/android-release.yml` builds and signs `carro` (`carro-vX.Y.Z`, `ocarroeletrico.apk`) and `renovaveis` (`renovaveis-vX.Y.Z`, `renovaveis.apk`) independently on `main` (via `apps/<app>/build.gradle.kts` push or `workflow_dispatch`):

- `scripts/release-version.sh <app>` validates `appVersion` (`X.Y.Z`, `Y`/`Z <= 99`) and refuses duplicates or downgrades against `<app>-v*` releases.
- Signing keys live only in `main`-only environments (`android-release-carro`, `android-release-renovaveis`, provisioned with `ANDROID_KEYSTORE`, `ANDROID_KEYSTORE_PASSWORD` and `ANDROID_CERT_SHA256`).
- The isolated `publish-carro` and `publish-renovaveis` jobs run zero Gradle or third-party code: they verify 16 KB alignment (`zipalign -c -P 16 4`), sign with `apksigner`, check `ANDROID_CERT_SHA256`, attest with `actions/attest` and publish the release.
- `apps/cabosolto` stays excluded until the trip service is ported and `appVersion` rises above `0.9.0`.
