# swayconnect Android Client

Kotlin + Jetpack Compose Android client for **swayconnect**.

## Modules

- `:protocol` — pure JVM Kotlin implementation of Protocol v1 and its additive extensions (`kotlinx.serialization`, `kotlinx.coroutines`), verified against [`protocol/vectors/v1/`](../../protocol/vectors/v1/README.md).
- `:app` — Jetpack Compose Material 3 Android app with pinned TLS 1.3 transport, AndroidKeyStore AES-256-GCM secret storage, workspace carousel, interactive layout mini-map, app icons, window controls, PipeWire audio, MPRIS media, app launcher, remote keyboard (`FLAG_SECURE`), keep-awake, and screen lock.

## Requirements

- JDK 21+ (Temurin)
- Android SDK with `platforms;android-37.0`
- Android 10+ (`minSdk = 29`, `targetSdk = 36`, `compileSdk = 37`)

## Build & Verify

From `clients/android`:

```sh
./gradlew :protocol:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

## Release Signing

Release builds read keystore details strictly from environment variables:

```sh
export SWAYCONNECT_KEYSTORE=/path/to/release.jks
export SWAYCONNECT_KEYSTORE_PASSWORD=...
export SWAYCONNECT_KEY_ALIAS=...
export SWAYCONNECT_KEY_PASSWORD=...
./gradlew :app:assembleRelease -PversionName=1.0.0 -PversionCode=1
```

Signed APKs and SHA-256 checksums are published automatically on [GitHub Releases](https://github.com/worxbend/swayconnect/releases) when a version tag (`vX.Y.Z`) is pushed.
