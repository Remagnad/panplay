# APK signing and in-place updates

Every CI APK must use the same private signing key. Android checks both the package ID and signing identity before accepting an in-place update.

GitHub-hosted runners are disposable. The automatic Gradle debug keystore is created on a fresh runner and is not shared between runs. The workflow now accepts one persistent keystore from GitHub Actions secrets; the key is never stored in the repository.

## Create the key once

Run this on a trusted machine and back up the resulting `.p12` file and its passwords securely:

`keytool -genkeypair -v -storetype PKCS12 -keystore panplay-debug.p12 -alias panplay -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=PanPlay Debug"`

Use the same password for the PKCS12 keystore and key when prompted. Do not commit or publicly share the `.p12` file. Gradle is configured with `storeType = "PKCS12"` so the format does not depend on the host JDK default.

Convert it to Base64:

`base64 -w0 panplay-debug.p12`

## Add GitHub Actions secrets

In **Remagnad/panplay → Settings → Secrets and variables → Actions**, add all four repository secrets:

| Secret | Value |
|---|---|
| `PANPLAY_DEBUG_KEYSTORE_BASE64` | Entire Base64 output above |
| `PANPLAY_DEBUG_KEYSTORE_PASSWORD` | PKCS12 password |
| `PANPLAY_DEBUG_KEY_ALIAS` | `panplay` |
| `PANPLAY_DEBUG_KEY_PASSWORD` | PKCS12 key password (same as store password) |

All four must be set together. Without them, CI still compiles and runs unit tests, but deliberately skips publishing the APK. Once configured, each CI run uses the same key and publishes an installable artifact.

## Moving from an older/temporary key

An installed app cannot change its signing identity during an update. If the installed APK was signed by a temporary runner key or a different distributor key, Android rejects the new APK as an update. The private key cannot be reconstructed from the APK itself.

Unless the exact old keystore is available, changing to the persistent key requires a one-time uninstall and reinstall. **Uninstalling clears PanPlay private app data**, including Wine containers and game prefixes. Back up the containers and verify that backup before uninstalling; keep using the current working build until then.

After the first APK signed with the persistent key is installed, later APKs from this workflow can update it normally.

The application ID remains `dev.zenithblue.panvklauncher`. Changing it would install a separate app and would not fix update compatibility.