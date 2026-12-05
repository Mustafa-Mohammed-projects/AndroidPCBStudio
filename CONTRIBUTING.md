# Contributing to AndroidPCBStudio

Thanks for helping. This is a small project, so the rules are short.

## Layout

- `core/` is pure Kotlin (no Android): models, routing, DRC, Gerber, 3D meshes, SPICE. **Every change here needs a test.**
- `app/` is the Android module (Compose, Hilt, Room). It only draws and wires up what `core` computes.
- `docs/` explains the formats; `tools/` has helper scripts; `samples/` has example projects and parts.

## Running the checks

```
./gradlew :core:test :core:koverVerify      # engine tests and the coverage gate
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

`core` can also be built and tested without the Android SDK, which is how most development happens.

## Style

- Kotlin official style, 4 spaces, no wildcard surprises in public APIs.
- User-facing text goes in `values/strings.xml` **and** `values-ar/strings.xml`.
- Be careful with input from files: reject bad values with a clear `IllegalArgumentException` message, never crash.
- No network calls and no analytics. Links to suppliers are search URLs, never invented product pages.

## Pull requests

Keep them small, say what you tested, and add a screenshot for UI changes. Describe known limits honestly in `docs/ADVANCED.md`.

## Signed releases (maintainers)

Pushing a tag such as `v0.6.0` builds the release. To sign it with your own key add four repository secrets:

| Secret | Value |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `SIGNING_STORE_PASSWORD` | keystore password |
| `SIGNING_KEY_ALIAS` | key alias |
| `SIGNING_KEY_PASSWORD` | key password |

Without them the workflow publishes a debug-signed pre-release instead. Never commit the keystore.
