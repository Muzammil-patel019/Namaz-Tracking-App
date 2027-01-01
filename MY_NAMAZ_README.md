# My Namaz — development preview

Based on meypod/al-azan-compose commit 8a18a07 (2026-11-03), AGPL-3.0; upstream source and notices are preserved. The new source is also under AGPL-3.0. No code from other applications was copied. Application ID changed to `com.mynamaz.tracker` to avoid replacing the original installation.

## Simple workflow
- **Today:** five Farz prayers, quick checkbox for individual completion; tap the row for Jamaat, Late, Missed, Qaza, Excused or clear. Date selection and optional Sunnah (per prayer), Witr, Nafl, Tahajjud and fasting logs.
- **Qaza:** dated missed prayers plus manually entered older balances; paying one updates the oldest dated missed prayer before the older balance. A daily Qaza goal (1–100) shows an estimated number of days remaining, assuming no new missed prayers. Do not enter already logged missed prayers into the older balance.
- **Progress:** 7/30/365-day summaries, Jamaat and missed counts, streak and recent editable history, CSV export. Unrecorded days remain unknown rather than missed.
- **Times:** original Al-Azan prayer time screen and navigation, offline location, calculation settings, Qibla, widgets and reminders. Existing onboarding is unchanged.

Room stores prayer logs and older balances on-device. The original settings storage remains separate. Base app includes no internet permission. CSV contains private prayer history, so choose its destination carefully. Original settings backup does not include the new Room database; restore, encrypted backups, fingerprint lock, and automated lifetime calculator are not included in this preview. New tracker UI is English-only except the inherited localized prayer names. Qaza status is manually determined by the user, not inferred from timing.

## Build status
Debug assembly succeeded with Gradle 9.6.1, AGP 9.5.0, JDK 21 (Temurin), Android SDK platform 37 and build tools 36.0.0. For this executor only, Maven dependencies were cached locally and the daemon JVM vendor restriction was temporarily bypassed; original portable repository and JVM settings have been restored in this source archive. APK signature (v2), archive integrity, package ID, launch activity and Android API metadata verified. Room generated its schema and implementation. Minimum Android API 26 (Android 8.0); target API 36. This is a debug-signed private testing build. No phone/emulator or unit test execution was performed. Some inherited deprecated Android APIs emitted compiler warnings.

To verify on a suitable Android development machine, install a supported JDK 21 (the upstream toolchain specifies JetBrains), Android SDK platform 37, and use Android Studio compatible with AGP 9.5.0. Ensure Gradle and Maven repositories are reachable. Run:

```
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Then install `app/build/outputs/apk/debug/app-debug.apk` on a test device. Check Room schema generation, app launch, database persistence after restart, date rollover, Qaza counter, CSV, navigation, notification/Adhan scheduling, widgets, and Qibla. Review the upstream license and attribution obligations before distribution.
