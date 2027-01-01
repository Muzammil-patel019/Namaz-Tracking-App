# My Namaz — development preview

Based on meypod/al-azan-compose commit 8a18a07 (2026-11-03), AGPL-3.0; upstream source and notices are preserved. The new source is also under AGPL-3.0. No code from other applications was copied. Application ID changed to `com.mynamaz.tracker` to avoid replacing the original installation.

## Simple workflow
- **Today:** five Farz prayers, quick checkbox for individual completion; tap the row for Jamaat, Late, Missed, Qaza, Excused or clear. Date selection and optional Sunnah (per prayer), Witr, Nafl, Tahajjud and fasting logs.
- **Qaza:** dated missed prayers plus manually entered older balances; paying one updates the oldest dated missed prayer before the older balance. A daily Qaza goal (1–100) shows an estimated number of days remaining, assuming no new missed prayers. Do not enter already logged missed prayers into the older balance.
- **Progress:** 7/30/365-day summaries, Jamaat and missed counts, streak and recent editable history, CSV export. Unrecorded days remain unknown rather than missed.
- **Times:** original Al-Azan prayer time screen and navigation, offline location, calculation settings, Qibla, widgets and reminders. Existing onboarding is unchanged.

Room stores prayer logs and older balances on-device. The original settings storage remains separate. Base app includes no internet permission. CSV contains private prayer history, so choose its destination carefully. Original settings backup does not include the new Room database; restore, encrypted backups, fingerprint lock, and automated lifetime calculator are not included in this preview. New tracker UI is English-only except the inherited localized prayer names. Qaza status is manually determined by the user, not inferred from timing.

## Glass preview (2.4.3)

The daily tracker, Qaza, progress and navigation use translucent surfaces, edge highlights and a layered gradient that shifts between tabs. The background uses additional blur on Android 12 and later. The Times screen retains the original layout. This debug preview installs as My Namaz Glass (com.mynamaz.tracker.glass) alongside previous builds. Each installation keeps independent local records.

## UI refresh (2.4.2)

An original Compose adaptation of the owner's 1percent and Earshot-Air7Pro projects: editorial serif headings, generous rounded panels, quiet tonal glow, spring press feedback, animated numeric transitions, progress rings/bars, staggered status segment transitions, feedback after saving a prayer, animated optional worship disclosure, and clearer status labels. System light/dark colors, accessibility, the offline Room database, settings, and the original Al-Azan time screen are retained. The daily tracker now follows midnight when viewing the current day, without moving a historical selection.

The 2.4.2 preview uses a separate debug application ID (com.mynamaz.tracker.preview) so it can be tested alongside the earlier debug app without replacing its prayer history. The preview starts with empty records. The original app retains its own data. Check GitHub Actions for the build and test results. Device testing is pending.

## Previous build status (2.4.1)
Debug assembly succeeded with Gradle 9.6.1, AGP 9.5.0, JDK 21 (Temurin), Android SDK platform 37 and build tools 36.0.0. For this executor only, Maven dependencies were cached locally and the daemon JVM vendor restriction was temporarily bypassed; original portable repository and JVM settings have been restored in this source archive. APK signature (v2), archive integrity, package ID, launch activity and Android API metadata verified. Room generated its schema and implementation. Minimum Android API 26 (Android 8.0); target API 36. This is a debug-signed private testing build. No phone/emulator or unit test execution was performed. Some inherited deprecated Android APIs emitted compiler warnings.

To verify on a suitable Android development machine, install a supported JDK 21 (the upstream toolchain specifies JetBrains), Android SDK platform 37, and use Android Studio compatible with AGP 9.5.0. Ensure Gradle and Maven repositories are reachable. Run:

```
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Then install `app/build/outputs/apk/debug/app-debug.apk` on a test device. Check Room schema generation, app launch, database persistence after restart, date rollover, Qaza counter, CSV, navigation, notification/Adhan scheduling, widgets, and Qibla. Review the upstream license and attribution obligations before distribution.
