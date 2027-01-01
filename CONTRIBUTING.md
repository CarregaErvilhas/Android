# Contributing

Thanks for contributing. There is no CLA: you keep copyright to your work and sign off each commit under the Developer Certificate of Origin.

## Scope

This repository is the multi-app Android monorepo for **O Carro Elétrico**, **Cabo Solto** and **Renováveis** (`core/*`, `ui-kit/`, `apps/*`).

- Use English for `README.md`, `AGENTS.md`, `CONTRIBUTING.md`, code comments and commit messages.
- Use European Portuguese (`pt-PT`, AO90) and British English for app strings. The voice is in `brand/VOZ.md`.
- `core/*` is plain Kotlin (JVM 17), with no `android.*` imports, so the same code can serve an iOS app later.
- Never copy code from `ohmigo-mcp` (AGPL-3.0-only) into this MIT repository. Talk to it over HTTP.

## Sign-off (DCO)

Every commit must carry a `Signed-off-by` line (`git commit -s`), certifying the [Developer Certificate of Origin](DCO):

```sh
git commit -s -m "feat(core): add cache janitor"
```

The name and email must match the commit author. CI (`dco.yml`) rejects PRs with unsigned commits.

## Checks

Before opening a PR, run from this folder:

```sh
python3 scripts/check-structure.py        # no JDK needed: settings, modules, SPDX, locales
python3 scripts/build-voltaria-bundle.py --check
./gradlew --no-daemon :core:common:test :core:voltaria:test :core:network:test :core:pricing:test :core:oop:test
./gradlew --no-daemon :apps:carro:lintRelease :apps:carro:assembleRelease :apps:renovaveis:assembleRelease :apps:cabosolto:assembleRelease
```

## Review

All changes go through a PR reviewed by CODEOWNERS. Merges into `main` are squash or rebase only. Releases are tagged `carro-vX.Y.Z`, `cabosolto-vX.Y.Z` and `renovaveis-vX.Y.Z` by the maintainer when the app's `appVersion` rises.
