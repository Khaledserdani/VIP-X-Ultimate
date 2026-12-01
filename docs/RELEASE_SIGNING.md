# VIP X — Signed release build

This project is prepared for a locally signed Android release APK. The signing key belongs to the app owner and must remain private.

## 1. Create one permanent signing key

Run once in a trusted environment with Java `keytool`:

```bash
keytool -genkeypair -v -keystore vipx-release.jks -keyalg RSA -keysize 3072 -validity 10000 -alias vipx-release
```

Choose a strong keystore password and key password. Back up `vipx-release.jks` and both passwords in a secure place. Do not regenerate the key for later updates: Android will reject an update signed with a different key.

## 2. Keep credentials outside the repository

Add the following entries to your user-level Gradle properties file (normally `~/.gradle/gradle.properties`), replacing the example values:

```properties
VIPX_RELEASE_STORE_FILE=/absolute/path/to/vipx-release.jks
VIPX_RELEASE_STORE_PASSWORD=YOUR_KEYSTORE_PASSWORD
VIPX_RELEASE_KEY_ALIAS=vipx-release
VIPX_RELEASE_KEY_PASSWORD=YOUR_KEY_PASSWORD
```

Do not put these values in this repository, source code, screenshots, or public issues. Do not upload the keystore to GitHub.

## 3. Build and verify

Use Java 17 and Android SDK 36:

```bash
./gradlew --no-daemon testDebugUnitTest
./gradlew --no-daemon assembleRelease
```

Expected APK:

```
app/build/outputs/apk/release/app-release.apk
```

Verify its signature with Android Build Tools:

```bash
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
```

The release variant reads the four `VIPX_RELEASE_*` values from Gradle properties first, then environment variables. If they are absent, the release build cannot be signed; debug builds remain independent of release credentials.

## 4. Before calling it the final phone build

- Install the signed APK on the target phone.
- Confirm package `com.vipx.ultimate`, version `2.6.0` / versionCode `13`, permissions, launch and restart.
- Test user-authorized HTTPS/HLS/DASH sources, first one stream, then two, then four; confirm a failed tile does not stop the others.
- Test selected audio, stop-all, floating overlay, PiP, background/foreground transitions, and Android screen-capture consent.
- Test body/screen analysis while confirming the original displayed stream remains unchanged.
- Measure heat, memory, battery, and network use on the actual phone.
- Keep the same signing key for every future update and increment versionCode before publishing a newer APK.

## Scope and privacy

VIP X plays sources the user is authorized to access. This release preparation does not add DRM circumvention, stream extraction from other apps, or credential harvesting. No hosted build or paid service is required by these instructions.
