<p align="center">
  <img src="docs/fieldnote.svg" width="96" height="96" alt="Fieldnote logo">
</p>
<p align="center">
  <img src="https://img.shields.io/badge/Android-14%2B-416451" alt="Android 14+">
  <img src="https://img.shields.io/badge/Kotlin-Compose-7157a8" alt="Kotlin and Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-AGPL--3.0-416451" alt="AGPL-3.0 license"></a>
</p>

Fieldnote is a local-first Android app that combines app usage, movement, location and health records on one timeline. Just as a social feed uses past activity to choose what to show you next, Fieldnote uses your history to find patterns relevant to a goal you set. You can trace each finding back to the recorded events.

## Running Locally

Open the project in Android Studio with JDK 17 and Android SDK 37. Connect an Android 14+ device and run the app, or install the debug build from the terminal.

```sh
./gradlew :app:installDebug
```

On Windows, use `gradlew.bat`. Open **Connections**, set a goal, grant usage access and start monitoring.

## Integrations

### Health Connect

In **Connections**, select **Connect Health Connect** and grant read access to the records you want to include. Fieldnote reads sleep, steps and heart rate recorded by compatible apps and wearables.

### Local AI with Ollama

Run Ollama on your PC with a model installed. Connect the phone over USB, enable USB debugging and run:

```sh
adb reverse tcp:11434 tcp:11434
```

Enter the installed model tag in **Connections → Local model**. Leave it blank to use built-in timeline summaries.

### MCP client setup

In **Connections → External AI access**, create a grant for the client. Choose its sources, history window and location precision. Keep Fieldnote open and forward the bridge port:

```sh
adb forward tcp:43827 tcp:43827
```

Set the script path and grant token in your client's configuration:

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

Revoke a client's grant in **Connections** to end its access.

### Google My Activity and Maps Timeline

Import either JSON export through the Android file picker. Fieldnote skips duplicate entries.

For periodic My Activity imports, choose **Pair Google activity scraper** and set the copied token as `FIELDNOTE_IMPORT_TOKEN` on your PC. Keep Fieldnote open, then run:

```sh
adb forward tcp:43827 tcp:43827
python -m pip install playwright
python desktop/scrape_activity.py
```

Sign in when Edge opens, or pass `--browser chrome` to use Chrome. Choose **Disconnect Google scraper** to revoke access.

## Build and test

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Branch builds and pull requests run unit tests, lint and a debug build. Download the debug APK from the workflow artifacts. For a UI smoke test, open the welcome screen on a fresh emulator and run `python qa/smoke.py emulator-PORT` with its serial.

## License

[GNU Affero General Public License v3.0](LICENSE)
