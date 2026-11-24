![Fieldnote](docs/fieldnote.svg)

![Android 14+](https://img.shields.io/badge/Android-14%2B-416451) ![Kotlin](https://img.shields.io/badge/Kotlin-Compose-7157a8) [![License](https://img.shields.io/badge/license-AGPL--3.0-416451)](LICENSE)

Fieldnote puts app sessions, movement, places and health readings on one Android timeline. Set a goal, then ask questions like “What usually happens after I open YouTube at my desk?” Open a result to see the events behind it.

## Features

- Record app sessions and unlocks alongside optional location, motion and Health Connect data.
- Replay a day, compare similar time windows and explore what happened after earlier choices.
- Get a check-in during a long session. Inspect its evidence, correct it or mute the app.
- Ask follow-up questions with a local model, or share selected sources with an MCP client.
- Try the built-in example before connecting any personal data.

## Run the app

Open this directory in Android Studio or build with JDK 17, Android SDK 37 and the included wrapper.

```powershell
.\gradlew.bat assembleDebug testDebugUnitTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Choose **Explore an example evening** for an isolated walkthrough. Exit the example to use your own timeline. Under **Connections**, save a goal and session length, grant usage access and start monitoring. Location is optional. Monitoring shows an ongoing Android notification. Android controls how frequently location fixes arrive. Open **Connect Health Connect** to read available heart rate, step and sleep records. Source apps must have written those records first. Health permissions and OS background-read limits can affect freshness.

The first live monitor checks ongoing app sessions. Its supported conditions include session duration, movement, fresh heart-rate comparisons, evening goals, persistent app mutes and previous session feedback. It records each eligible decision. You can inspect a decision, correct it, or mute an app. Phone-only nudges use elapsed app time. Historical alternatives are examples from recorded evenings. They do not estimate a causal effect.

## Local AI with Ollama

Install Ollama on the PC and download a local model that fits your GPU. With Ollama listening on its default loopback port, connect an authorized Android device and run:

```powershell
adb reverse tcp:11434 tcp:11434
```

Enter the exact installed model tag in **Connections → Local model**. The phone connects through the USB tunnel. The model can select a bounded sequence of timeline operations and stream an answer. With an empty model name, Chat uses built-in evidence summaries. The phone can keep monitoring while disconnected.

## MCP

Create a client grant in **Connections → External AI access**. Select data sources, maximum history and location precision. The app copies a per-client token. Keep Fieldnote open for the bridge, then forward its loopback socket:

```powershell
adb forward tcp:43827 tcp:43827
```

Configure a stdio-capable MCP client to run `python` with the absolute path of `desktop/mcp_server.py` as its argument and the copied token in the server environment variable `FIELDNOTE_TOKEN`. No Python package is required. Use a separate token per client. The phone checks it on every request. Revoking it takes effect on the next call. When multiple devices are connected, add `-s DEVICE_SERIAL` to adb commands.

For a client that uses an `mcpServers` configuration:

```json
{
  "mcpServers": {
    "fieldnote": {
      "command": "python",
      "args": ["/absolute/path/to/Fieldnote/desktop/mcp_server.py"],
      "env": { "FIELDNOTE_TOKEN": "paste-your-client-grant-here" }
    }
  }
}
```

## Google sources

Import a My Activity JSON export or Maps Timeline JSON using the Android file picker. The importer supports timestamped Google activity entries, semantic segments, legacy timeline objects and location history arrays. Re-importing identical entries skips them.

The experimental browser connector runs on the PC. Click **Pair Google activity scraper**, set `FIELDNOTE_IMPORT_TOKEN` in the script environment to the copied token, and use the same port forward. Install Playwright and use Microsoft Edge (the default) or pass `--browser chrome` for Google Chrome, then run:

```powershell
python -m pip install playwright
python desktop/scrape_activity.py
```

Sign in interactively in its dedicated browser profile. The connector periodically scans visible timestamped activity cards, reports counts, and sends each entry to the phone for deduplication. Google can change page markup. Zero recognized entries produces a visible diagnostic. The connector token grants ingestion only. Use **Disconnect Google scraper** to revoke it.

## Verification

`testDebugUnitTest` covers movement, stale readings, delayed corrections during replay, app-specific feedback, matched comparisons across days and historical alternatives. On a fresh emulator with the debug app installed and the welcome screen open, `python qa/smoke.py emulator-PORT` exercises onboarding, evidence navigation, timeline, local chat and isolation of sample data.




## Build and release

On Linux or macOS, run the same tasks as CI with:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

On Windows, use `gradlew.bat`. Branch builds and pull requests run unit tests, Android Lint and a debug build. The debug APK is available in the workflow artifacts.

A version tag such as `v0.1.0` runs the checks again, signs the release APK and publishes it to GitHub Releases with a SHA-256 checksum. The tag sets the version name and the release workflow run number sets the version code. Configure these GitHub Actions secrets before the first release:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64-encoded Android release keystore |
| `ANDROID_STORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Signing key alias |
| `ANDROID_KEY_PASSWORD` | Signing key password |

## License

Fieldnote is licensed under the [GNU Affero General Public License v3.0](LICENSE).
