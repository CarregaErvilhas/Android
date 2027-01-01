# Cabo Solto → Android monorepo (migration)

This app is the skeleton of **Cabo Solto** (`#CaçaAosPostos`) inside the group's multi-app Android
repository. It is the dedicated companion to **O Carro Elétrico**: the mega app is for looking up
prices, guides and the community every day; Cabo Solto is the silent radar on a trip and on Android
Auto.

## What must not change

- **Application id:** `com.ocarroeletrico.cabosolto` (identical to the existing app).
- **Signing key:** the current Cabo Solto release key (`cabosolto.p12`). Phones only accept an update
  signed with the same key; a different key forces everyone to uninstall and lose their settings.
  The key never enters this repository; it stays in the release environment.
- **Version codes** keep rising: `X.Y.Z` becomes `major * 10000 + minor * 100 + patch`.

## What moves from `CaboSolto/android`

| Old (`CaboSolto/android`) | New (this repo) |
| --- | --- |
| `core/` plain Kotlin engine | `core/common`, `core/network`, `core/oop` (shared with the other apps) |
| `app/` Compose screens, trip service, alerts, Android Auto messages | `apps/cabosolto/` |
| Theme and strings | `ui-kit` theme and components; `values/` (en-GB) and `values-pt/` (pt-PT) here |
| Direct updater (`Updates.kt`) | `ui-kit`'s `DirectUpdater`, isolated for the future `play` flavor |
| Maps (`BaseMap.kt`, `Streets.kt`) | `core/network` |

## What comes next (separate PR)

1. Port `TripService` (the **only** foreground location service in the group), the silent alert
   channel, the trip planner (`Volta.kt`), the Android Auto message notifications and the photo/answer
   screens from `CaboSolto/android`.
2. Add the background location permission and `FOREGROUND_SERVICE_LOCATION` **here only**, with the
   same privacy text as the old app. O Carro Elétrico and Renováveis never request them.
3. Keep the trip link (`cabosolto.ocarroeletrico.com/#v1=…`) and the sign-in redirect
   (`${applicationId}://`) verified with the existing `assetlinks.json`.
4. Keep the model files under their own licences (`plates` is GPL-3.0, shown in `res/raw`); the code
   around them stays MIT.

## Privacy

For alerts, the maps and the trip, the position never leaves the phone. Streets are asked for in
whole blocks about 15 km wide, never smaller. The start of a trip lives only in memory.
