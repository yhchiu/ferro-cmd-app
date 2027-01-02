English | [繁體中文](zh-TW/releasing.md)

# Release Process & GitHub Actions

Ferro Commander publishes signed release APKs automatically via [`.github/workflows/release.yml`](../.github/workflows/release.yml) whenever a version tag (`v*`) is pushed, or when triggered manually from the Actions tab.

## One-Time Setup

### 1. Generate a Release Keystore

Create a PKCS12 signing keystore on a secure local machine:

```sh
keytool -genkeypair -v \
  -keystore ferro-release.p12 \
  -storetype PKCS12 \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -alias ferro-commander
```

> **Important:** Back up `ferro-release.p12` and its password offline in a password manager or encrypted backup. Never commit the keystore to Git. Losing the signing key prevents existing users from upgrading future releases in place.

Encode the keystore as a single-line Base64 string:

```sh
# Linux
base64 -w 0 ferro-release.p12

# macOS
base64 -i ferro-release.p12 | tr -d '\n'
```

### 2. Configure GitHub Repository Secrets

In your GitHub repository, open **Settings → Secrets and variables → Actions → New repository secret** and add all four secrets:

| Secret Name | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Single-line Base64 string of your `.p12` / `.jks` keystore |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Key alias (for example, `ferro-commander`) |
| `ANDROID_KEY_PASSWORD` | Key password (identical to keystore password for PKCS12) |

## Publishing a Release

1. Update `versionCode` (strictly increasing integer) and `versionName` (semantic version, e.g., `"1.5.0"`) in [`app/build.gradle.kts`](../app/build.gradle.kts).
2. Commit and push the version bump to `master`.
3. Create and push an annotated Git tag matching `v<versionName>`:

```sh
git tag -a v1.5.0 -m "Release v1.5.0"
git push origin v1.5.0
```

### Pre-Releases & Manual Drafts

- **Pre-releases:** Any tag containing a hyphen (for example, `v1.6.0-rc.1` or `v1.6.0-beta.1`, matching `versionName = "1.6.0-rc.1"`) is automatically marked as a GitHub **Pre-release**.
- **Manual / Draft runs:** Open **Actions → Release → Run workflow**, specify an existing tag (such as `v1.5.0`), and optionally enable **draft** to review release notes before publishing. If a release for that tag already exists, assets are updated cleanly with `--clobber`.

## What the Workflow Verifies

Before creating the GitHub Release, the workflow automatically:

1. Tries the minified app on an Android 16 emulator with real servers (see [Testing](testing.md#minified-app)).
2. Confirms the Git tag matches `v<versionName>` in `app/build.gradle.kts` and all four signing secrets are present.
3. Validates `gradle/wrapper/gradle-wrapper.jar` checksums (`validate-wrappers: true`).
4. Runs `testReleaseUnitTest`, `lintRelease`, and R8-minified signed `assembleRelease` (APK Signature Scheme v2 & v3).
5. Verifies the APK signature with `apksigner verify --verbose` and confirms localized resources (`b+zh+Hant`, `b+zh+Hans`, and `localeConfig`) survive resource shrinking.
6. Generates `FerroCommander-<tag>.apk` and `FerroCommander-<tag>.apk.sha256`, removes the temporary keystore unconditionally (`if: always()`), and publishes the GitHub Release with installation details, SHA-256 checksum, and auto-generated changelog notes.

Tags before `v1.5.1` have no such test. To build one of them again, choose that tag under **Use workflow from** in the **Run workflow** dialog, so that its own version of the workflow runs.

## Signing Locally

To produce a signed release APK locally using the same configuration:

```sh
RELEASE_STORE_FILE=/path/to/ferro-release.p12 \
RELEASE_STORE_PASSWORD='...' \
RELEASE_KEY_ALIAS='ferro-commander' \
RELEASE_KEY_PASSWORD='...' \
  ./gradlew assembleRelease
```

Without these four environment variables, `./gradlew assembleRelease` falls back cleanly to producing `app-release-unsigned.apk`.

## Verifying a Downloaded APK

```sh
sha256sum -c FerroCommander-v1.5.0.apk.sha256
```

---

Back to [README](../README.md) · Related: [Building from Source](building.md) · [Testing & Verification](testing.md)
