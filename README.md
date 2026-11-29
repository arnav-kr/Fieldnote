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

### AI providers

Open **Connections → How Fieldnote answers**. Built-in summaries work offline. Choose **On this phone** to download the 614 MB Qwen model or import a compatible LiteRT-LM file. The download resumes after interruption and verifies the model checksum.

For Ollama or an OpenAI-compatible server, enter its reachable HTTPS address and model ID. Gemini and Claude accept their own model IDs and API keys. **Test and use this option** sends a short connection test before saving the provider. Remote providers receive the recent chat and selected evidence when you ask a question.

### External assistants

Choose data sources, history and location precision under **Share with another assistant**. Local MCP clients use `http://127.0.0.1:43828/mcp` and the grant as a bearer token. Remote clients can use the [self-hosted HTTPS gateway](gateway/README.md). Revoke a grant in Connections.

For existing desktop stdio clients, forward port 43827 with ADB and run `desktop/mcp_server.py` with the grant in `FIELDNOTE_TOKEN`.

### Google activity and places

**Connect Google activity** opens the phone connector. After sign-in, choose **Use activity from this account**. Android schedules periodic reads of recent visible entries. Connection status shows the latest successful check. Signed-in pages and background scheduling vary by account and device.

**Enable live places** records visits and journeys while monitoring runs. Use **Import Google or Maps JSON** to import historical exports. The desktop activity collector remains available under **Advanced connections**.

## Build and test

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Branch builds and pull requests run unit tests, lint and a debug build. Download the debug APK from the workflow artifacts. For a UI smoke test, open the welcome screen on a fresh emulator and run `python qa/smoke.py emulator-PORT` with its serial.

## License

[GNU Affero General Public License v3.0](LICENSE)

## Project layout

| Directory | Contents |
| --- | --- |
| [app](app/) | Kotlin Android client, collectors, local storage and inference |
| [design/onboarding](design/onboarding/) | Interactive screen prototypes and shared replay assets |
| [design system](DESIGN.md) | Typography, color, layout, motion and accessibility standards |
| [gateway](gateway/) | Self-hosted gateway for remote assistants |
| [desktop](desktop/) | Desktop integrations |
| [qa](qa/) | Device and emulator acceptance scripts |

See [Contributing](CONTRIBUTING.md) for development and verification.
