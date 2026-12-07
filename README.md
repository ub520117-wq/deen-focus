# Deen Focus

An Android launcher that helps you stay focused on prayer and away from distracting apps.

- **Salah Focus** — during prayer windows, all apps are blocked except a productive whitelist. Unlock by marking the prayer done (Honor Mode) or by scanning a QR code placed at your prayer spot (Proof Mode).
- **Brick Mode** — lock chosen apps by rule (all day, night schedule, daily limit, Tahajjud / Jummah / Taraweeh presets). Unlock by dhikr, a Quran ayah, a quiz, a reflection, or a du'a.
- **Offline prayer times** — calculated on-device (MWL convention, Shafi/Hanafi Asr switch), with preset cities and a custom latitude/longitude option. No location permission, no network calls in app code.
- **Guardian Mode** — optional PIN lock on Settings so the lock cannot be switched off in the moment.
- **Privacy** — no personal data leaves the phone. See the in-app privacy policy screen.

## Build

Manual build, no Gradle: `aapt2 + javac + d8 + zipalign + apksigner` via `build.sh` (needs JDK 17 and Android SDK build-tools 34.0.0). Requires the dependencies in `deps/` (ZXing core for QR scanning, AdMob/Play Services AARs) — these are not in this repository.

The build uses **Google TEST AdMob IDs only** — it earns nothing. Replace them with real AdMob IDs before any public release.

## Note on assets

The generated binary art assets (`res/drawable/hero_bg.jpg` and the `res/mipmap-*/ic_launcher.png` launcher icons) are **not** in this repository. The installable build is the APK attached to a GitHub release.
