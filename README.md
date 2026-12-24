# Manga Reader for Android

Manga Reader **0.1.0** (Android version code **40**) is a local preview fork of [Mihon](https://github.com/mihonapp/mihon) at `e432937`, based on upstream version 0.21.3. The application ID is `app.mangareader` (`app.mangareader.dev` for debug). The internal Kotlin namespaces, extension ABI, reader, downloads, library, backup, tracking and in-app WebView are inherited. There is no bundled catalogue of books.

## Build on Windows

Use JDK 21, Git, Android SDK command-line tools, and the checked-in wrapper. Keep the `.git` checkout: version metadata uses Git. Reserve at least 10 GB free for a cold build. The wrapper downloads Gradle and needs access to Google Maven, Maven Central, the Gradle plugin portal and JitPack.

```powershell
# Run from app-android. Adjust locations for another workstation.
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-21.0.11.10-hotspot'
$env:ANDROID_HOME = 'C:\Android\sdk'
$env:GRADLE_USER_HOME = 'C:\Android\gradle'
$manager = 'C:\Android\cmdline-tools\bin\sdkmanager.bat'
& $manager "--sdk_root=$env:ANDROID_HOME" --licenses
& $manager "--sdk_root=$env:ANDROID_HOME" 'platforms;android-37.2' 'build-tools;37.0.0' 'platform-tools'
.\gradlew.bat :app:assembleDebug
Get-ChildItem app\build\outputs\apk\debug\*.apk
.\gradlew.bat :app:testDebugUnitTest :domain:testDebugUnitTest
.\gradlew.bat check
```

`gradlew.bat assembleDebug` also builds debug targets across modules. Use the universal APK or the split for the device ABI. Minimum Android 8.0 (API 26), target 36. SDK versions are in `gradle/mihon.versions.toml`; if requested by the Android Gradle plugin, install its matching build tools and `ndk;29.0.14206865` with the same SDK manager.

## What changed and where to configure it

Edit `android.defaultConfig` in **`app/build.gradle.kts`** for all external identifiers. Use public client identifiers only.

| Setting | Preview value / behavior |
| --- | --- |
| `extensionIndex` → `BuildConfig.EXTENSION_INDEX` | `https://raw.githubusercontent.com/c15058512-ui/manga-repo/repo/index.json`. Use the modern JSON index, not `index.min.json` or a stale protobuf snapshot. |
| `manifestPlaceholders["adMobAppId"]`, `BANNER_UNIT`, `INTERSTITIAL_UNIT` | Google's official Android sample app and fixed-banner / interstitial test units. Keep test IDs in debug when adding production overrides. |
| `REVENUECAT_KEY` | `test_REPLACE_ME` deliberately disables billing and selects the free tier. Use a real RevenueCat test-store public key for development or the Google Play app's public `goog_…` key with a Play test track. Configure a current offering with subscription packages granting **`member`**. |

Paths below are relative to `app/src/main/java/`.

- `eu/kanade/tachiyomi/extension/DefaultExtensionStore.kt` seeds a removable store offline before extension discovery. New installs use the Manga Reader mirror. Upgrades keep a retained preview store. Keiyoushi supplies listings only if the mirror returns none, without adding another store on fresh installs. Removing the mirror respects the remaining store list. The seed uses the current upstream APK signer. A separately signed patch needs its own trust decision. Android also requires matching signatures to upgrade installed packages.
- `eu/kanade/domain/source/service/SourcePreferences.kt` defaults to Safe + Mixed, with NSFW disabled and a separate Teen rating limit. The Browse settings control these filters. `LocaleHelper.kt` enables English, French, multilingual and device-language sources. Android chooses the UI locale. App-specific compact labels and membership resources are in `app/src/main/res/values{,-fr}/`. French Android overrides in `i18n/src/androidMain/res/values-fr/strings.xml` fill gaps in the upstream translations.
- `mihon/feature/ads/ReaderAds.kt` owns the SDK calls. Banners are limited to Library and Browse; enabling adult content, disabling installed-extension filtering, or showing a library with mature or unverified sources suppresses them. Chapter ads require a known safe source and no mature rating. `ChapterBreaks.kt` requires three forward transitions in the reader and at least ten minutes since the last display across sessions. No initial-open, reload, reverse or skipped-chapter ad. A late load never triggers display. There are no placements in the WebView or challenge flow.
- `mihon/feature/membership/Membership.kt` checks the entitlement at foregrounding and on customer updates, purchase and restore. A pending entitlement check suppresses ads. **More → Go Premium** uses the existing support route (`mihon/feature/support/SupportUsScreen.kt`) for localized store pricing, purchases and restoration. Members get a badge and no ads. Cloud sync is marked coming soon.
- New book icon, label and About credits. Upstream donation prompts, app update feed and telemetry are disabled. Existing help links and tracker integrations refer to upstream services. The public fork omits upstream Firebase configuration and OAuth secrets. Sign-in to Bangumi, Hikka, Kitsu and Shikimori requires separate integration work.

## Before distribution

This preview has no cloud backend, shared account login, direct-payment service, production consent flow, privacy policy, custom update feed or automatic captcha sheet. It retains the upstream in-app WebView. Validate store-specific extension installation, permissions, OAuth redirects, billing, ad consent and signed APK upgrades on devices before distribution. The inherited `foss` build type includes the new SDKs too.

Debug uses the standard debug key. Release is unsigned unless an untracked root `keystore.properties` supplies `storeFile` (absolute or relative to `app/`), `storePassword`, `keyAlias` and `keyPassword`. Choose the Play upload and direct APK signing strategy before release. Do not use upstream publishing workflows for this fork.

## License

Copyright © 2015 Javier Tomás. Copyright © 2024 Mihon Open Source Project. Fork changes include branding, default sources, advertising and membership. Distributed under the [Apache License, Version 2.0](LICENSE). Third-party SDKs retain their respective licenses.
