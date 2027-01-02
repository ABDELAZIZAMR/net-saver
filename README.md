# Shabakaty

Shabakaty is an Android home-internet control app. The owner app shows usage by day, week, and month; controls apps with daily limits, allowed internet time, speed caps, schedules, and blocking; manages family phones; and controls a supported Zyxel home router, including connected devices, blocking, Wi-Fi password changes, and guest networks when the router returns the required fields.

The separate family app is installed on family phones. It joins with the family code, waits for the owner to activate that device, and shows only that phone's usage, remaining limit and time, top apps, protection state, and its own notifications.

## Latest update

**Owner app v25 / 3.8 and Family app v2 / family-1.1** — reliability and security foundation: Android 7 (API 24/25) family/cloud crash fixed, owner-only family control with pinned owner device, summary replay defence, command-blocking fix, HTTPS-only cloud relay and update manifest with mandatory SHA-256, pre-install APK package/version/signer verification, stronger family-code minimum, and UDP stale-flow cleanup. Audit, change, and test reports are in `reports-v25/`.

## Build from a clean clone

### Prerequisites

- JDK 17
- Android SDK with platform `android-34` and build-tools `34.0.0`
- Kotlin compiler (`kotlinc`) on your `PATH`
- `curl`, `zip`, and standard Unix tools

Set the tool locations:

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
```

Clone the repository:

```bash
git clone -b main https://github.com/ABDELAZIZAMR/net-saver.git
cd net-saver
```

Binary assets (the IBM Plex Sans Arabic fonts and launcher icons) are stored in Git as `.b64` text files; the build scripts restore them byte-for-byte automatically before compiling. You can also restore them manually with `bash restore-assets.sh`.

The build scripts download the three unit-test jars (JUnit, Hamcrest, and org.json) from Maven Central into `tools/dl/` on first use. They compile the Kotlin source, run the unit tests, build the APK, zipalign it, sign it with a local debug keystore generated on your machine, and verify the signature.

### Build the owner app

```bash
bash build-manual.sh
```

Output:

```text
build/shabakaty-owner.apk
```

### Build the family app

```bash
bash build-family.sh
```

Output:

```text
build/shabakaty-family.apk
```

### Install on a phone

Connect the phone with USB debugging enabled, then install the owner app:

```bash
adb install -r build/shabakaty-owner.apk
```

Install the family app on each family phone:

```bash
adb install -r build/shabakaty-family.apk
```

You can also copy either APK to the phone and open it there; Android may ask you to allow installation from that source.

After installation:

1. Open the owner app and grant usage-access permission when prompted.
2. Create a family code in the owner app.
3. Open the family app on a family phone, enter the phone name and the family code, and grant usage-access permission.
4. Approve the local VPN prompt when protection is started. The VPN is local to the phone and is used only to enforce the selected limits and blocking.
5. Activate that family device from the owner app. Until activation, control commands are rejected.

## Signing note

A clean-clone build is signed with a debug keystore generated locally under `build/manual/`. It installs and runs, but it will not update an APK signed with a different key. For distribution, sign release builds with your own release keystore and keep that keystore and its password out of Git.

## Privacy

Usage data stays on the phone. Family sync is optional; local sync works on the home Wi-Fi, and optional cloud sync sends encrypted summaries and signed commands. Router credentials are stored encrypted in the Android Keystore and are never committed to this repository.
