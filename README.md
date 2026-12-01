<!-- This README is maintained by the wHACKiest README workflow (tools/whackiest). Wrap hand-written sections in whackiest:keep markers to keep them verbatim. -->
<!-- whackiest:keep header -->
<p align="center">
  <img src="docs/fieldnote.svg" width="96" height="96" alt="Fieldnote logo">
</p>
<p align="center">
  <img src="https://img.shields.io/badge/Android-14%2B-416451" alt="Android 14+">
  <img src="https://img.shields.io/badge/Kotlin-Compose-7157a8" alt="Kotlin and Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-AGPL--3.0-416451" alt="AGPL-3.0 license"></a>
</p>
<!-- /whackiest:keep -->

Fieldnote is a local-first Android app that combines app usage, movement, location and health records on one timeline. Just as a social feed uses past activity to choose what to show you next, Fieldnote uses your history to find patterns relevant to a goal you set. You can trace each finding back to the recorded events.

## Know Thyself

Fieldnote addresses **Problem Statement 3: Know Thyself** (*Your data. Your intelligence.*) for **wHACKiest 2026** at Ramaiah Institute of Technology, Bangalore. Phones, smartwatches and fitness trackers record personal activity but rarely synthesize it into insight. Fieldnote unifies this data into an on-device intelligence system with AI-driven insights, contextual nudges, and local-first data ownership.

## Key Features

- **Unified Timeline & Replay:** View app sessions, place visits, step counts and heart rate readings across your day on a scrubbable replay canvas.
- **Goal-Driven Pattern Discovery:** Correlate screen time, pre-session vs. in-session heart rate changes, and sleep duration against goals.
- **Contextual Nudges:** Evaluates active app sessions against movement and pulse data to deliver check-in prompts (**How is this session feeling?**).
- **Flexible AI Inference:** Query history using built-in offline summaries, on-device LiteRT-LM models, local Ollama endpoints, or remote cloud providers.
- **Assistant Sharing via MCP:** Expose scoped timeline queries to Model Context Protocol (MCP) clients locally or through a self-hosted HTTPS gateway.

## Mobile Architecture

### Requirements & Environment
- **Platform:** Android 14+ (`minSdk 34`, `targetSdk 36`, `compileSdk 37`).
- **Stack:** Kotlin, Jetpack Compose with Material Expressive theme, LiteRT-LM (`0.12.0`), JDK 17, Android SDK 37. Package: `dev.fieldnote.companion`.

### Application Architecture
- **Local Storage (`Journal`):** SQLite database (`fieldnote.db`) recording `event` entries (source, time interval, title, metric value, details) and chat history.
- **Background Collection (`Collector`):** Foreground service tracking foreground apps via `UsageStatsManager`, location fixes via `LocationManager`, and phone posture via `SensorManager`.
- **System Services:** `MapsVisitsService` accessibility service extracts timeline visits from Google Maps; `GoogleActivityJob` runs scheduled background imports of Google activity.
- **Local Query & MCP Servers:** `QueryServer` listens on TCP `127.0.0.1:43827` for structured queries; `McpServer` provides a JSON-RPC 2.0 endpoint on `127.0.0.1:43828/mcp`.

### Permissions Requested
- `android.permission.PACKAGE_USAGE_STATS`: Detect foreground app usage and session duration.
- `android.permission.ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION`: Record visits and journeys.
- `android.permission.FOREGROUND_SERVICE` (`location`, `dataSync`, `specialUse`): Continuous session monitoring, model downloads, and outbound assistant sharing.
- `android.permission.POST_NOTIFICATIONS`: Deliver session check-in notifications.
- `android.permission.health.READ_HEART_RATE`, `READ_SLEEP`, `READ_STEPS`, `READ_HEALTH_DATA_IN_BACKGROUND`: Read records from Health Connect.
- `android.permission.RECEIVE_BOOT_COMPLETED`, `INTERNET`, `ACCESS_NETWORK_STATE`: Background scheduling, network sync, and remote model requests.

### App Screens
- **Now:** Weekly metrics overview (Pickups, Sleep, Steps), 7-day history card, goal switcher, day replay launcher, and recent moments timeline.
- **Patterns:** Cross-source weekly findings, comparative averages, and matched app vs. heart rate comparisons.
- **Ask Momo (Chat):** Conversational assistant investigating timeline evidence, supporting file attachments and suggested prompts.
- **You:** Profile configuration, goal selection, and saved ideas.
- **Replay:** Interactive day replay visualizing routes, active apps, and pulse rates over time.
- **Connections:** Data source toggles, Health Connect authorization, AI provider settings, and assistant access grants.

## Health Signals, Insights & Privacy

### Signals Collected
- **Health Connect:** Heart rate samples (bpm), sleep sessions, and step counts.
- **Location & Places:** Location fixes, movement speeds, stationary visits, and imported Google Maps JSON timeline segments.
- **Phone Usage:** App foreground transitions, screen unlock events (pickups), and Google My Activity browser entries.

### AI Insights & Timely Nudges
While monitoring runs and a goal is set, Fieldnote reviews the current app session and either posts **How is this session feeling?** or records **Check-in held** with the reason:
- Check-ins are held when the app is muted, movement was recorded in the last three minutes, the heart rate is falling from before the session, or the last two similar sessions were marked **Absorbed**.
- Goals that mention heart rate or pulse need fresh readings before and during the session that show a rise. Evening goals only prompt after 17:00, and optional quiet hours pause prompts.
- Users can log feedback (**Tense**, **Absorbed**, **Moving**), snooze check-ins for two hours, or mute prompts for that app.

### Privacy & Data Ownership
- All event collection and analysis remain stored in the local SQLite database.
- External assistant access is gated by token grants with configurable source scopes, day limits, and location precision toggles.
- Remote assistant sharing uses an outbound HTTPS long poll to a self-hosted gateway, avoiding inbound open ports on the phone.

### Medical Disclaimer
*Not Medical Advice:* Fieldnote provides observational data summaries and pattern recognition for personal self-reflection. It is not a medical device and does not provide clinical diagnosis, treatment, or medical advice.

## AI & Inference Pipeline

### Models & Providers
- **Built-in summaries:** Offline algorithmic summaries and SQLite timeline queries without external models.
- **On this phone:** LiteRT-LM Android SDK running on CPU. Offers Qwen3 0.6B (614 MB) or Qwen2.5 1.5B Instruct downloads via `ModelTransferService`, or user-imported `.litertlm` files.
- **Remote Providers:** Configurable endpoints for **Ollama server**, **OpenAI / compatible API**, **Google Gemini**, and **Anthropic Claude**. API keys are encrypted locally using the Android Keystore.

### Investigation & Inference Pipeline
1. **Planning:** Questions are classified into investigation operations (`find_episodes`, `compare_windows`, `trace_sequence`, `trend`, `replay_as_of`, `explore_branch`).
2. **Local Investigation:** The operation executes against `fieldnote.db` to pull matching events, calculate baseline metrics, and filter evidence.
3. **Synthesis:** Calculated results and formatted event timelines are passed to the selected model with strict system instructions to distinguish observations from interpretations and avoid JSON in final replies.

### Limitations
- On-device models need storage for the download and free memory to run. When Android reports low memory, the on-device answer stops and suggests closing another app or using built-in summaries.
- Heart rate and app usage correlations reflect observational history and cannot establish direct causality or account for unrecorded physical exertion.
- The repository does not include model training datasets or benchmark evaluation metrics.

## Running Locally

Open the project in Android Studio with JDK 17 and Android SDK 37. Connect an Android 14+ device and run the app, or install the debug build from the terminal:

```sh
./gradlew :app:installDebug
```

On Windows, use `gradlew.bat`. Open **Connections**, set a goal, grant usage access and start monitoring.

## Integrations

### Health Connect
In **Connections**, select **Connect Health Connect** and grant read access to the records you want to include. Fieldnote reads sleep, steps and heart rate recorded by compatible apps and wearables.

### AI Providers
Open **Connections → How Fieldnote answers**. Built-in summaries work offline. Choose **On this phone** to download the 614 MB Qwen model or import a compatible LiteRT-LM file. The download resumes after interruption and verifies the model checksum.

For Ollama or an OpenAI-compatible server, enter its reachable HTTPS address and model ID. Gemini and Claude accept their own model IDs and API keys. **Test and use this option** sends a short connection test before saving the provider. Remote providers receive the recent chat and selected evidence when you ask a question.

### External Assistants
Choose data sources, history and location precision under **Share with another assistant**. Local MCP clients use `http://127.0.0.1:43828/mcp` and the grant as a bearer token. Remote clients can use the [self-hosted HTTPS gateway](gateway/README.md). Revoke a grant in Connections.

For existing desktop stdio clients, forward port 43827 with ADB and run `desktop/mcp_server.py` with the grant in `FIELDNOTE_TOKEN`.

### Google Activity and Places
**Connect Google activity** opens the phone connector. After sign-in, choose **Use activity from this account**. Android schedules periodic reads of recent visible entries. Connection status shows the latest successful check. Signed-in pages and background scheduling vary by account and device.

**Enable live places** records visits and journeys while monitoring runs. Use **Import Google or Maps JSON** to import historical exports. The desktop activity collector remains available under **Advanced connections**.

## Build and Test

```sh
# Unit tests, lint, and debug assembly
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug

# Connected Android integration tests
./gradlew :app:connectedDebugAndroidTest

# Remote gateway test suite
node --test gateway/server.test.mjs

# UI smoke test on emulator
python qa/smoke.py emulator-PORT
```

## Project Layout

| Directory | Contents |
| --- | --- |
| [app](app/) | Kotlin Android client, collectors, local storage and inference |
| [design/onboarding](design/onboarding/) | Interactive screen prototypes and shared replay assets |
| [DESIGN.md](DESIGN.md) | Typography, color, layout, motion and accessibility standards |
| [gateway](gateway/) | Self-hosted gateway for remote assistants |
| [desktop](desktop/) | Desktop integrations |
| [qa](qa/) | Device and emulator acceptance scripts |

See [CONTRIBUTING.md](CONTRIBUTING.md) for development workflows and verification steps.

<!-- whackiest:keep license -->
## License

[GNU Affero General Public License v3.0](LICENSE)
<!-- /whackiest:keep -->
