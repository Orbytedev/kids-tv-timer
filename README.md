<div align="center">

<img src="server/src/main/resources/web/icon-192.png" width="96" alt="">

# Kids TV Timer

**Daily screen-time limits for kids on Android TV / Google TV, controlled from a parent's phone on the same Wi-Fi.**

[![CI](https://github.com/Orbytedev/kids-tv-timer/actions/workflows/ci.yml/badge.svg)](https://github.com/Orbytedev/kids-tv-timer/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/Orbytedev/kids-tv-timer?label=release)](https://github.com/Orbytedev/kids-tv-timer/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Android 8.0+](https://img.shields.io/badge/Android%20TV-8.0%2B-3DDC84?logo=android&logoColor=white)

English · [Tiếng Việt](README.vi.md)

<img src="docs/screenshots/readme/tv-pick.png" width="800" alt="TV screen asking who is watching, with the time left for each child">

</div>

No account, no cloud service, no subscription. The TV runs a small web server and your phone talks to it over your home network.

> [!IMPORTANT]
> The app was built for one family. The interface is **Vietnamese only**, and it has **two children** with fixed names (Coca and Sóc). To use your own names, edit the code (see [Customizing](#customizing)).

## Features

- **A daily allowance per child**, with separate weekday and weekend limits.
- **"Who is watching?" screen** covering the TV until a child is picked, with optional parent approval.
- **Warnings at 5 minutes and 1 minute**, then the screen locks. Each child has their own "time is up" screen.
- **Bedtime lock** until 06:00 (off by default).
- **Settings, Google Play and the uninstall screen are blocked** outside parent mode.
- **Parent page on your phone:** add or remove time, lock or unlock, switch child, move time counted against the wrong child, see watch history by week, month or year and download it as CSV, sign out this phone or all of them. It can be added to the home screen.
- **Parent mode on the TV**, started from the phone or with a one-time code from an authenticator app. It ends when the TV is turned off or after 30 idle minutes. The PIN is never typed on the TV.
- **Self-update** from GitHub Releases, started from the phone and confirmed with the TV remote.

## Screenshots

Rendered from the app's own code with sample data.

| Five-minute warning | Locked by a parent |
|---|---|
| <img src="docs/screenshots/readme/tv-warning.png" width="400" alt="Five-minute warning banner over the running programme"> | <img src="docs/screenshots/readme/tv-locked.png" width="400" alt="Screen locked by a parent"> |

| Time is up (Coca) | Time is up (Sóc) |
|---|---|
| <img src="docs/screenshots/readme/tv-time-up.png" width="400" alt="Time-up screen with a sleeping rabbit"> | <img src="docs/screenshots/readme/tv-time-up-soc.png" width="400" alt="Time-up screen with a sleeping dinosaur"> |

| Updating |
|---|
| <img src="docs/screenshots/readme/tv-updating.png" width="400" alt="TV screen showing the download progress of an update"> |

| Today | Settings | History |
|---|---|---|
| <img src="docs/screenshots/readme/phone-today.png" width="260" alt="Parent page showing time left today"> | <img src="docs/screenshots/readme/phone-settings.png" width="260" alt="Parent page settings"> | <img src="docs/screenshots/readme/phone-history.png" width="260" alt="Watch history by week, month and year"> |

## Requirements

- An Android TV or Google TV on Android 8.0 or newer. Tested on a Sony BRAVIA with Android 9; other models are untested.
- A computer with [`adb`](https://developer.android.com/tools/releases/platform-tools) for the first install.
- A phone on the same network as the TV.

## Install

> [!WARNING]
> Connect the TV to the network **before** you turn the app on. Until a PIN exists the whole screen is covered, and without a network your phone cannot create one.

1. On the TV, turn on Developer options and USB (network) debugging.
2. Download `app.apk` from the [latest release](https://github.com/Orbytedev/kids-tv-timer/releases/latest).
3. Install it and turn it on:

```sh
adb connect <TV-IP>:5555
adb install -r app.apk
adb shell settings put secure enabled_accessibility_services com.orbytedev.tvtimer/com.orbytedev.tvtimer.app.TimerAccessibilityService
adb shell settings put secure accessibility_enabled 1
adb shell appops set com.orbytedev.tvtimer REQUEST_INSTALL_PACKAGES allow
```

The third command replaces the list of enabled accessibility services. If the TV already uses another one, append this service to it, separated by `:`.

4. Scan the QR code on the TV with your phone, enter the 6 digits and create a PIN.
5. Add the "TV code" to an authenticator app.

To turn the app off and keep its data:

```sh
adb shell settings delete secure enabled_accessibility_services   # also turns off other accessibility services
```

The full guide (Vietnamese), including a fixed IP, login lockout, a forgotten PIN and uninstalling, is in [docs/cai-dat-tren-tv.md](docs/cai-dat-tren-tv.md).

## Development

### Prerequisites

- JDK 17 or newer (CI uses 17).
- For `app` and `tvui`: Android SDK with `platforms;android-37.1`, found through `ANDROID_HOME` or `sdk.dir` in `local.properties`.

### Run the parent page without a TV

```sh
git clone https://github.com/Orbytedev/kids-tv-timer.git
cd kids-tv-timer
./gradlew :server:runDev                                # http://localhost:8080, fake data; the PIN is printed
./gradlew :server:runDev --args="setup clockBehind"     # first-run setup, or a TV clock that went back
```

### Build and test

```sh
./gradlew :app:assembleDebug                              # app/build/outputs/apk/debug/app-debug.apk
./gradlew test lint :app:assembleDebug                    # what the CI build job runs
./gradlew :core:test :server:test --configure-on-demand   # no Android SDK needed
# needs a device or an Android TV emulator; the bedtime test needs its clock to read 12:00 or later
./gradlew :app:connectedDebugAndroidTest
(cd web-tests && npm ci && npx playwright install chromium && npm test)
                                                          # the phone page in a browser, against a fake TV
scripts/tv-e2e.sh                                         # CI: the whole app on a TV emulator, never on a TV in use
```

If tests fail with `InvalidPathException` (some test names are Vietnamese), set `LC_ALL=C.UTF-8`.

### Project layout

| Module | What it holds |
|---|---|
| [`core`](core) | Pure Kotlin: time rules, state, PIN and one-time codes |
| [`server`](server) | Ktor server, JSON API and the phone page (plain HTML, CSS, JS) |
| [`tvui`](tvui) | Stateless Compose screens for the TV |
| [`app`](app) | Android app: accessibility service, overlay, storage, updates |

Stack: Kotlin, Jetpack Compose, Ktor, Gradle. Versions are in [`gradle/libs.versions.toml`](gradle/libs.versions.toml). Architecture notes and pitfalls (Vietnamese) are in [CLAUDE.md](CLAUDE.md), and the design is in [tv-giao-dien/](tv-giao-dien/2026-12-27-gioi-han-gio-tv-design.md).

### Customizing

- **Child names:** change them in every place listed in the table in [CLAUDE.md](CLAUDE.md#quy-ước-và-khi-sửa).
- **Your own releases from a fork:**
  1. Point `base` in [`GitHubReleases.kt`](app/src/main/kotlin/com/orbytedev/tvtimer/app/update/GitHubReleases.kt) to your repository. Otherwise your TV looks for updates here, and they cannot install over your build.
  2. Create a signing key and save it as the Actions secret `DEBUG_KEYSTORE_BASE64`:

```sh
openssl req -x509 -newkey rsa:2048 -nodes -days 10000 -subj "/CN=Kids TV Timer" -keyout key.pem -out cert.pem
openssl pkcs12 -export -inkey key.pem -in cert.pem -name androiddebugkey -passout pass:android -out ~/kids-tv-timer.keystore
rm key.pem cert.pem
base64 < ~/kids-tv-timer.keystore | tr -d '\n' | pbcopy   # Linux: replace pbcopy with xclip
```

Keep the keystore and never commit it. If you lose it, you have to uninstall the app before installing a new build.

With the secret set, every push to `main` that passes the build, emulator and web jobs publishes a release.

## Security and limitations

- It is meant to stop a child using the remote, **not** someone who knows `adb` or does a factory reset.
- The phone page is **plain HTTP** on your home network, so the PIN travels unencrypted over your Wi-Fi. Do not expose port 8080 to the internet.
- Releases are **debug builds**. Turn ADB debugging off after installing.
- The Power button still turns the TV off.
- On the tested Sony, the app takes about 10 to 15 seconds to cover the screen after power-on.
- YouTube is paused when the screen locks. Other apps and HDMI inputs are sent to the Home screen to stop the sound.
- Live TV and HDMI inputs have been tested on the Sony: the screen is covered and the sound stops, and after unlocking the TV is on the Home screen.
- **Netflix has not been tested** (the household this was built for does not use it). If your children watch Netflix, check that the lock screen covers it and stops the sound before relying on it.
- Wrong PINs lock out sign-in for a while.
- Updates come from this repository's releases when you tap update on the phone.

## Contributing

Issues and pull requests are welcome. Before opening a pull request, run `./gradlew test lint :app:assembleDebug`. Commit messages follow `feat(web): …`, `fix(web): …`, `docs: …`.

Found a security problem? Please do not post details in a public issue; open an issue asking for a private contact.

## License

[MIT](LICENSE) © 2026 Orbytedev. Free to use, change and share, including commercially, as long as the license notice stays. The bundled Baloo 2 font is under the [SIL Open Font License](server/src/main/resources/web/fonts/OFL.txt).
