# LBR (Location-Based Reminder) — Master Concept & Product Blueprint (v2)

> [!NOTE]
> **Status:** v2 — Post-Review Revision (Synchronized with [lbr_ui_ux_spec.md](./lbr_ui_ux_spec.md), [lbr_technical_architecture.md](./lbr_technical_architecture.md), and [lbr_visual_mockups.md](./lbr_visual_mockups.md))  
> Incorporates critical Android 14/15 background reliability, audio playback lifecycle, multi-place cache correctness, privacy mode clarity, and M0–M7 phased delivery improvements.

---

## 1. Vision & Product Positioning

**LBR** solves the everyday *"I walked right past the store and completely forgot what I needed"* problem — and goes beyond shopping lists to act as a **personalized, location-aware AI companion** for errands, habits, and daily routines.

| Attribute | Decision |
| :--- | :--- |
| **Platform & Stack** | Native Android (**Kotlin + Jetpack Compose**) — chosen for adaptive location tracking, Bluetooth/TWS TTS playback, and actionable notification surfaces |
| **Storage Model** | **Offline-first, local on-device** (**Room SQLite**) — zero mandatory sign-in or third-party cloud backend |
| **Core Languages** | **English & Bahasa Indonesia** (plus natural code-switched Indo-English in Tier 3) |
| **Scope** | Highly customizable reminders for anything (errands, packing, work tasks, personal habits) — not restricted to shopping |
| **Companion Positioning** | Warm, personalized voice & message companion that knows its own name, your nickname, your routine, and past attempts |

---

## 2. Custom Companion Identity

Instead of feeling like a cold utility app, LBR lets users personalize *who* is reminding them.

- **Custom Companion Name** (e.g., *Nadia*, *Sora*, *Kak Maya*) — replaces `"LBR"` on reminder surfaces
- **Optional Avatar & Accent Color**
- **User Nickname** (how the companion addresses you — never `"Hey user"`)
- **Persona & Vibe Controls:**
  - Built-in presets (e.g., *Casual Sister-Like*, *Best Friend*, *Playful Nag*, *Polite Assistant*)
  - Free-form **Custom Persona Prompt** for tone, language mix, and style
  - No hardcoded catchphrases — the AI freely expresses itself in your language and vibe
- **Where Identity Appears:**
  - **Actionable Notification & Task Pop-Up Header:** Displays `<Companion Name> · <Place>` (never the app name)
  - **Care Nudges:** Android `MessagingStyle` with `<Companion Name>` and avatar
  - **AI Brain & Live Voice:** AI stays consistently in character across voice creation, geofence reminders, exit warnings, and routine care nudges
- **Tier Coverage:** Visual companion identity (name, avatar, notification/pop-up branding) works on **all tiers (Tiers 1–3)**; expressive voice personality comes alive in **Tier 3**.

---

## 3. 3-Tier Pluggable TTS & AI Voice Architecture

LBR abstracts AI and TTS behind **provider-agnostic interfaces** so the app works out-of-the-box for free, lets power users upgrade to offline neural or cloud AI voices, and avoids hardcoding provider assumptions across the codebase. Model identifiers listed below are **proposed defaults pending M0/M5 live feasibility verification** (see [lbr_technical_architecture.md](./lbr_technical_architecture.md)).

| Tier | Provider | EN + ID Support | Offline? | Size / Setup | Geofence Ring Mode |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **Tier 1 (Default)** | **Android System TTS** (`TextToSpeech` API) | Yes (device engine) | Yes | **0 MB** — ready immediately | **Single Ring** (default `500 m`, customizable) |
| **Tier 2 (Optional Download)** | **Supertonic 3 INT8** via **Sherpa-ONNX** *(candidate)* | Yes — 31 langs incl. EN & ID in one model | Yes | **~145 MB** optional in-app download (OpenRAIL-M; 10 preset voices `M1–M5`, `F1–F5`; pinned to 2 CPU threads) | **Single Ring** (default `500 m`, customizable) |
| **Tier 3 (Optional BYOK)** | **Gemini AI Companion** *(candidate 2-step LLM + TTS)* | Yes — 100–130+ langs, auto-detect & Indo-English mix | Hybrid (Live + cached Escape Plan) | **0 MB** — user provides Gemini API key in Settings | **Double Ring** (defaults: Outer `500 m`, Inner `150 m`, speed-aware lead) |

> [!TIP]
> **Why Kokoro-82M & Qwen3-TTS were excluded for Tier 2:** Neither supports Bahasa Indonesia, and both are heavier or slower than real time on mobile CPUs (`Kokoro-82M` runs at ~1.5–2× RTF on phone CPUs; `Qwen3-TTS` starts at ~600M params). **Supertonic 3 INT8** covers both EN and ID in a single ~145 MB package and will be benchmarked on real hardware before committing permanently.

### Tier 3 Double-Ring Strategy & Multi-Place Cache Correctness

```mermaid
flowchart TD
    Save["Task Saved or Edited"] --> GenCache["Generate & Cache Escape Plan .wav per (task, place/neutral, trigger)"]
    GenCache --> OfflineQ{"Created Offline?"}
    OfflineQ -- "Yes" --> WM["Queue WorkManager Job to Generate Cache & Sync When Online"]
    OfflineQ -- "No" --> Ready["Ready: Adaptive Proximity + Geofence Fallback Armed"]
    WM --> Ready

    Ready --> Outer["Enter Effective Outer Ring (base 500 m + speed lead)"]
    Outer --> Live["Live Creative AI (Brain + Streaming TTS + Memory + Bundling)"]
    Live --> LiveDone{"Live Audio Delivered?"}
    LiveDone -- "Yes" --> FinishOuter["Outer Audio Finished Playing"]
    LiveDone -- "Slow / Offline" --> StillPending["Still Pending When Reaching Inner Ring"]

    FinishOuter --> Inner["Enter Inner Ring (default 150 m)"]
    StillPending --> Inner
    Inner --> Policy{"Intensity & Ack Rule"}
    Policy -- "Minimal or Already Acknowledged" --> Quiet["Stay Quiet (Visual Notification Already Shown)"]
    Policy -- "Unacknowledged / Persistent / Pending" --> Cancel["Cancel Pending Live Request if Active"]
    Cancel --> CacheCheck{"Valid Place or Neutral .wav Exists?"}
    CacheCheck -- "Yes" --> PlayCache["Play Cached Escape Plan .wav (< 50 ms)"]
    CacheCheck -- "No (Created Offline & Still Offline)" --> Fallback["Fallback: Tier 2 Offline -> Tier 1 System TTS"]
```

- **Place-Specific / Location-Neutral Caching (Bug Fix):** Cached clips are keyed by `(task_id, place_id_key, trigger_type)` — never `task_id` alone — so a *"You're near Superindo"* recording never plays when arriving at *Alfamart*. Tag-linked multi-place reminders use either per-place clips or a deliberately **location-neutral** Escape Plan clip.
- **On Save / Edit (Immediate):** Generates the **Escape Plan `.wav`** locally — brief, punchy, always containing actual checklist content (AI-summarized when `> 4` items while the notification/pop-up lists everything).
- **Outer Ring (`500 m` base + speed-aware lead):** Runs Live Creative AI (`gemini-3.5-flash-lite` or `gemini-helium` + `gemini-3.8-flash-lite-tts` or `gemini-3.8-flash-tts`, user-configurable) with a **3.5 s debounce Smart Bundling window** for nearby reminders and a **5 s timeout**.
- **Inner Ring (`150 m` default, `>= 100 m` floor):** Acts as the `< 50 ms` Escape Plan if Outer failed/timed out, and (under `Balanced` when unacknowledged or `Persistent`) delivers a quick brief arrival nudge with **zero overlapping audio**.
- **Offline Fallback Rule:** Tier 3 uses its own Escape Plan `.wav` directly. It falls back to **Tier 2 → Tier 1** only when no valid cache exists yet and the device is offline.

---

## 4. Adaptive Proximity Tracking & Reliable Triggering

Android documentation warns that passive background geofence transitions can lag **~2–3 minutes** under background limits. At `30 km/h` (motorbike), you travel from `500 m` to `150 m` in **42 seconds**; at `60 km/h` (car), only **21 seconds**.

To make reminders fire reliably *before* you pass the store, LBR combines **passive geofences (fallback)** with **tiered adaptive proximity tracking** (where Android permits foreground location tracking):

| Distance to Nearest Active Place | Tracking Tier | Behavior |
| :--- | :--- | :--- |
| **Beyond `3 km`** | `PASSIVE_FAR` | Ultra-low-power `GeofencingClient` only |
| **`1–3 km` (moving)** | `BALANCED_APPROACH` | Balanced-power `FusedLocationProvider` updates (`~30–60 s`) |
| **`500–1,000 m` (moving)** | `HIGH_ACCURACY_NEAR` | Higher-accuracy polling (`~10–15 s`) with **speed-aware outer lead expansion** |
| **Within effective Outer (`~500 m+`)** | `OUTER_RING` | Direct distance evaluation triggers Outer reminder cleanly |
| **Within Inner (`~150 m`)** | `INNER_RING` | Direct distance evaluation triggers arrival brief / Escape Plan |
| **Inside Home/Work or `STILL`** | Passive sleep | Immediate step-down to ultra-low-power passive mode (even with TWS connected) |

- **Speed-Aware Lead Distance:** Smoothly expands the effective outer trigger distance based on travel speed (e.g., walking `5 km/h` stays at `500 m`; motorbike/car speeds expand lead radius up to a configurable cap so users get ~30–45 seconds warning before passing).
- **Optional "Leaving Soon" Early-Exit Signals (Home / Work):** Because `150 m` on `On Exit` can already be too late if you drove away, users can opt into supporting signals for leaving reminders (*keys, wallet, tumbler*):
  - Home Wi-Fi disconnect
  - Connection to selected vehicle/helmet Bluetooth device
  - Movement after a long stationary period
  - Confirmed geofence exit (safeguarded by cooldowns to avoid false pings)

---

## 5. Reminder Intensity, Delivery Hierarchy & Quick Actions

### Configurable Reminder Intensity (Anti-Spam Control)

| Mode | Behavior per Visit |
| :--- | :--- |
| **Minimal** | One reminder per visit (Outer OR Inner, no exit warning) |
| **Balanced *(Default)*** | Outer reminder + conditional Inner follow-up **only if unacknowledged** (plus optional unfinished exit cue) |
| **Persistent** | Outer reminder + Inner brief arrival reminder + Unfinished Outer Exit warning |
| **Custom** | Per-task override right inside Task Details |

### Android 14/15-Resilient Delivery Hierarchy
Android 14 restricts default full-screen intents to calling/alarm apps, and Android 15 restricts background audio focus requests unless running in a foreground service or top activity.

1. **High-Importance Actionable Notification *(Dependable Baseline)*** — Always delivered with Companion avatar/name and lock-screen redaction support (`VISIBILITY_PRIVATE` hides sensitive checklist items when locked if enabled).
2. **Automatic Bluetooth Voice (`ReminderPlaybackService`)** — Foreground `mediaPlayback` service owning a **global serial voice queue**, navigation-priority audio focus, active call suppression, and **immediate playback abort if TWS disconnects mid-speech** (prevents private reminders leaking onto the phone speaker!).
3. **Optional Floating Overlay (`SYSTEM_ALERT_WINDOW`)** — Thumb-friendly bottom sheet over unlocked apps when explicitly enabled.
4. **Lock-Screen Full-Screen Pop-Up** — Only invoked when `canUseFullScreenIntent()` is explicitly granted by the user; otherwise falls back cleanly to the actionable notification.
5. **In-App Reminder Delivery History** — Records every delivery attempt, channel used, outcome, and failure reason (so users always know *why* a reminder fired or was suppressed).

### Expanded Quick Actions & Smart `Done` Carry-Over
- **Primary Actions (Pop-Up & Notification):** **`Done`**, **`Next Visit`**, **`Skip Today`**, **`Snooze (+15m)`**, **`Replay Voice`**
- **Secondary / Overflow Actions:** *Remind me on the way back*, *Mute this location*, *Navigate*
- **Smart `Done` Split (Partial Carry-Over):** Checking all items + `Done` completes the task across all linked places. Leaving `>= 1` item unchecked + `Done` opens **Save Remaining Items for Next Time**, pre-selecting the same place(s) with date-only options and a **per-place Anti-Re-Trigger Guard** (stays disarmed at the *current* place until exiting its Outer Ring, while remaining armed at other linked stores).

---

## 6. Hands-Free Voice Creation (`gemini-live-1` Candidate)

- Optional conversational task creation over WebSocket using the shared Gemini API key (`Strict Offline` disables it cleanly).
- Shares the unified Companion Name, Nickname, Persona, and allowed Memory context.
- Function calls (`search_saved_places`, `search_nearby_places_once`, `draft_reminder`, `update_draft_reminder`, `confirm_save`) build an editable draft card + mini-map preview.
- **One-Time Smart Area Discovery:** Queries Google Places **once** at creation time (zero ongoing background Places API billing) with **manual map override** to drag/swap pins before saving.

---

## 7. Places, Triggers, Date-Only Sync & Routine Care

- **Many-to-Many Task ↔ Places + Reusable `#Tags`** (`#Minimarket`, `#Pharmacy`, etc.)
- **One-Time & Recurring Place Reminders:** Recurring tasks preserve **completion history per occurrence** (`task_occurrences`) rather than overwriting past records when checklists reset.
- **Trigger Types:** `On Enter`, `On Exit` (`Inner Ring` + optional *Leaving Soon* signals), `On Dwell` (stay X min), plus optional **Active Time Window** and **Day-of-Week** filters.
- **Date-Only Geofences + Google Tasks 1-Way Outbox Sync:** Geofences activate by Date (anytime or specific date); optional Due Date + time note pushed via a persistent **`sync_outbox`** queue to Google Tasks (OAuth 2.0). Completion syncs back one-way from LBR → Google Tasks.
- **Home & Work Anchor Zones:** Used for normal reminders AND for the `AND`-gated Precision Boost + optional routine learning.
- **Proactive Care Nudges:** Natural transition nudges (leaving Home, arriving Work, overtime, hydration/meals) gated by frequency dial (`Off` / `Rare` / `Balanced` / `Chatty`), bundled into real task reminders when coinciding, and delivered strictly as lightweight `MessagingStyle` pings — never full-screen hijacks.

---

## 8. Privacy Modes & Data Governance

**Local storage** and **external AI processing** are explicitly separated so users always know what leaves the device.

| Privacy Mode | What Happens | What Leaves the Device |
| :--- | :--- | :--- |
| **`Strict Offline`** | Local Room DB + Tier 1 System TTS / Tier 2 Offline Voice only | **Nothing** — zero AI/TTS network calls |
| **`AI Minimal`** *(Default when Tier 3 enabled)* | Tier 3 Gemini generates reminder voice using only essential facts | Current task title/unchecked items, place name, trigger type, chosen language/voice |
| **`Personalized AI`** | Full companion experience with memory & routine awareness | Above + **user-approved** routine categories (time patterns, pass/carry-over counts, recent spoken lines, habit notes) |

**Additional Privacy Controls:**
- Per-category toggles for sharing routine patterns, habit notes, and spoken history
- Independent toggle to **disable routine learning** completely while keeping location reminders active
- **Sensitive checklist redaction** on lock-screen notifications (`"2 items at Superindo"` instead of item text)
- Configurable **history retention & automatic purge** of old spoken logs and delivery events
- Full **local JSON export** and one-tap **delete all data**

---

## 9. Development Roadmap (M0–M7)

> [!IMPORTANT]
> **Minimum First Usable Version (Core MVP — M0 to M4):**  
> 1) Create a reminder manually · 2) Link it to multiple places · 3) Trigger on arrival/departure · 4) Speak through Bluetooth earbuds safely · 5) Display an actionable notification · 6) Carry unfinished items forward · 7) Continue working offline and after reboot.

| Milestone | Deliverable | Priority |
| :--- | :--- | :--- |
| **M0** | Physical-device geofence, adaptive proximity, background audio, notification & AI feasibility harness + unit tests *(Current)* | Critical |
| **M1** | Android foundation, 17-table Room DB, DataStore, Tink Keystore, settings & permissions onboarding | Critical |
| **M2** | Manual tasks, places, `#Tags`, checklist & per-place smart carry-over | Critical |
| **M3** | Reliable adaptive geofencing, persisted visit tracking, Reminder Health & delivery history | Critical |
| **M4** | `ReminderPlaybackService` BT playback, disconnect abort, System TTS & offline neural voices | High |
| **M5** | Gemini companion abstraction, multi-place cached Escape Plan WAV & conversational creation | High |
| **M6** | Routine learning, proactive care nudges & persistent `sync_outbox` Google Tasks integration | Medium |
| **M7** | Battery profiling, OEM killer testing, field QA & release preparation | Critical |
