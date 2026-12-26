# LBR (Location-Based Reminder) — Android Project

Native Android (**Kotlin + Jetpack Compose**) offline-first location reminder and personalized AI companion.

## Documentation Bundle (Self-Contained, Relative Paths)
- [Master Concept Blueprint (v2)](./docs/lbr_master_concept.md)
- [UI/UX & App Flow Specification (v2)](./docs/lbr_ui_ux_spec.md)
- [Technical Architecture & 17-Table Schema (v2)](./docs/lbr_technical_architecture.md)
- [Visual Mockups Gallery](./docs/lbr_visual_mockups.md) (assets in `./docs/assets/`)
- [Interactive Clickable Prototype](./docs/lbr_interactive_prototype.html)

## Milestone M0 — Feasibility Lab & Reminder Health Harness
This build implements the **M0 Feasibility Phase**:
- **Adaptive Proximity Engine** (`AdaptiveProximityEngine` + `AdaptiveProximityService`): 5-band distance tiers, speed-aware outer lead expansion, and `AND`-gated foreground tracking.
- **Android 15 Audio Lifecycle** (`ReminderPlaybackService`): `mediaPlayback` foreground service, global serial voice queue, `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` audio focus ducking, active call guard, and **immediate playback abort on Bluetooth disconnect** (`ACTION_AUDIO_BECOMING_NOISY` + `AudioDeviceCallback`).
- **Android 14+ Delivery Hierarchy** (`ReminderDeliveryEngine`): actionable `MessagingStyle` notification baseline (`Done`, `Next Visit`, `Skip Today`, `Snooze +15m`), lock-screen redaction support (`VISIBILITY_PRIVATE`), runtime `canUseFullScreenIntent()` check, and delivery outcome logging.
- **Provider-Agnostic AI Feasibility Client** (`AiProviderContracts` + `GeminiV1BetaFeasibilityClient`): configurable `v1beta` Brain LLM, unary cached WAV synthesis, SSE streaming 24 kHz PCM (`TTFA` latency probe), and Live WebSocket handshake probe.
- **Reminder Policy Engine** (`ReminderPolicyEngine`): 3 Privacy Modes (`STRICT_OFFLINE`, `AI_MINIMAL`, `PERSONALIZED_AI`), Reminder Intensity gating (`MINIMAL`, `BALANCED`, `PERSISTENT`), and multi-place / location-neutral audio cache key resolution.

## Build & Verify
```bash
gradle testDebugUnitTest assembleDebug
```
Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## M0 Physical-Device Field Checklist
1. Install `app-debug.apk` on Android 14/15 device.
2. Open **Reminder Health** and check Location, Background Location, Notifications, Battery Optimization, Bluetooth TWS, and Optional Full-Screen Intent / Overlay.
3. Tap **Test Actionable Notification** with screen locked — confirm `Done / Next Visit / Skip Today / Snooze` actions log to Delivery History.
4. Pair TWS earbuds, play music, and tap **Test TWS Voice + Ducking** — confirm music ducks cleanly and **mid-sentence earbud disconnect immediately stops playback (zero speaker leak)**.
5. Tap **Register 500m Test Geofence Here** & **Start Adaptive Proximity Probe**, walk/ride past a test point, and compare passive geofence delay vs adaptive proximity distance evaluation.
6. Enter a Gemini API key (memory-only for M0) and test **EN**, **ID**, and **Mixed ID/EN** for Brain + Streaming TTS (`TTFA`), Cached WAV, and Live WS handshake latency.
