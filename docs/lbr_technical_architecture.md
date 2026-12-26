# LBR (Location-Based Reminder) — Technical Architecture, Data Schema & Build Plan (v2)

> [!NOTE]
> **Status:** v2 — Post-Review Revision  
> Synchronized with [lbr_master_concept.md](./lbr_master_concept.md), [lbr_ui_ux_spec.md](./lbr_ui_ux_spec.md), and [lbr_visual_mockups.md](./lbr_visual_mockups.md).  
> All external AI model names and third-party offline runtimes are abstracted behind provider interfaces and treated as **proposed defaults requiring M0/M5 feasibility verification**.

---

## 1. System Architecture & Package Layout

LBR uses **Clean Android MVVM + Unidirectional Data Flow (`StateFlow`) + Domain UseCases + Hilt DI**, built with **Gradle Kotlin DSL + Version Catalog (`gradle/libs.versions.toml`)** under package `com.lbr.app`.

| Build Setting | Value | Notes |
| :--- | :--- | :--- |
| **`minSdk`** | `26` (Android 8.0+) | Notification channels, `AudioFocusRequest`, foreground services |
| **`compileSdk` / `targetSdk`** | `35` (Android 15) | Enforces API 34 FSI limits & API 35 audio-focus FGS rules from day one |
| **`buildToolsVersion`** | `"35.0.0"` | Verified present under `/opt/android-sdk/build-tools/35.0.0` |
| **JDK / Gradle** | OpenJDK `21` / Gradle `8.8` | Pre-installed; AGP `8.6.1`, Kotlin `2.0.21` |

```mermaid
flowchart TD
    UI["Compose UI (Calm Home, Reminder Health, Map, Memory, Settings)"] --> VM["ViewModels (StateFlow UDF)"]
    Notif["Actionable Notification Baseline + Optional Overlay / FSI"] --> UC["Domain UseCases & Policy Engine"]
    VM --> UC

    UC --> Prox["Adaptive Proximity Engine + Geofence Fallback"]
    UC --> PlaySvc["ReminderPlaybackService (mediaPlayback FGS + Voice Queue)"]
    UC --> Live["LiveVoiceProvider (Gemini Live Candidate)"]
    UC --> Mem["Routine Learning & Care Nudge Engine"]
    UC --> WM["WorkManager (Cache, Outbox Sync, Analysis, Purge)"]

    PlaySvc --> Audio["Audio Focus, BT Disconnect Abort & Call Guard"]
    Prox --> Notif
    Prox --> PlaySvc

    UC --> Room["Room SQLite (17 Tables)"]
    UC --> DS["Preferences DataStore"]
    PlaySvc --> Key["Tink + Android Keystore (API Keys)"]
    PlaySvc --> TtsAdapters["TtsAudioProvider (System / Supertonic 3 / Gemini)"]
    Live --> GemWS["External Live Voice WS (When Privacy Allows)"]
    TtsAdapters --> GemAPI["External AI/TTS REST (When Privacy Allows)"]
    WM --> GTasks["Google Tasks REST API (sync_outbox)"]
```

### Package Layout (`app/src/main/java/com/lbr/app/`)

```text
com.lbr.app/
├── data/
│   ├── local/db/                      # 17 Room entities (sync-ready memory tables), DAOs, LbrDatabase
│   ├── local/media/                   # AvatarImageStorage (Photo Picker -> EXIF 512x512 JPEG)
│   ├── local/prefs/                   # SettingsStore & CompanionSettingsRepository (DataStore)
│   ├── local/security/                # SecretStorage & TinkSecureKeyStore (AES-256-GCM + Keystore)
│   └── remote/                        # Provider-specific adapters (Gemini REST/SSE/WS, Places, Tasks)
├── di/                                # Hilt AppModule (DatabaseModule + BindingsModule)
├── domain/
│   ├── command/AppCommandExecutor.kt  # Typed settings/command layer shared by UI & future Gemini Live
│   ├── model/                         # Domain enums & data models (CompanionIdentity default "Yui", etc.)
│   ├── policy/ReminderPolicyEngine.kt # Privacy payload filtering, Intensity gating, Cache key resolver
│   ├── sync/MemorySyncAdapter.kt      # Plug-in boundary (NoOpLocalMemorySync -> future Firebase Hub)
│   └── usecase/                       # CompleteOrCarryOver, BundleTriggers, RebalanceGeofences
├── engine/
│   ├── geofence/
│   │   ├── AdaptiveProximityEngine.kt # Haversine, speed-aware lead radius, 5-band tiering
│   │   ├── AdaptiveProximityService.kt# FGS (location) + PendingIntent ProximityLocationReceiver
│   │   ├── LeavingSoonDetector.kt     # Optional Home Wi-Fi drop, vehicle BT, post-still movement
│   │   ├── GeofenceRegistryManager.kt # Passive GeofencingClient fallback + registration persistence
│   │   └── BootRestoreReceiver.kt     # Restores geofences & active visits after reboot/update
│   ├── audio/
│   │   ├── BluetoothAudioMonitor.kt   # A2DP / LE Audio / Wired output inspection + allow-list
│   │   ├── CallStateGuard.kt          # Suppresses/cancels voice during cellular or VoIP calls
│   │   ├── PcmStreamPlayer.kt         # AudioTrack MODE_STREAM (24 kHz PCM) & WAV with instant abort
│   │   └── ReminderPlaybackService.kt # FGS (mediaPlayback) owning serial queue, focus & BT abort
│   ├── delivery/
│   │   ├── ReminderDeliveryEngine.kt  # Android 14+ notification-first hierarchy + avatar + redaction
│   │   └── NotificationActionReceiver.kt # Done, Next Visit, Skip Today, Snooze, Replay
│   ├── tts/                           # TtsAudioProvider adapters (System, Sherpa-ONNX, Gemini)
│   └── memory/                        # RoutineLearningEngine, CareNudgeScheduler, RetentionPurge
├── workers/                           # EscapePlanCache, SyncOutbox, RoutineAnalysis, Rebalance, Purge
└── ui/                                # Theme, CompanionAvatar, Onboarding, Calm Home, Health, Map, Memory, Settings, M0 Lab
```

---

## 2. Core Dependencies & Android Permissions Matrix

| Category | Library / Version | Purpose |
| :--- | :--- | :--- |
| **Core & UI** | Kotlin `2.0.21`, Compose BOM `2024.10.01`, Material 3, Activity Compose `1.9.3` | Declarative OLED Dark / Light M3 UI |
| **Async & Serialization** | Coroutines `1.9.0`, `kotlinx-serialization-json:1.7.3` | Structured concurrency & typed API/cache payloads |
| **Networking** | OkHttp `4.12.0` + `mockwebserver:4.12.0` (test) | REST, SSE streaming PCM, WebSocket, tests |
| **Location** | `play-services-location:21.3.0` | `FusedLocationProviderClient`, `GeofencingClient`, `ActivityRecognitionClient` |
| **DI & Storage *(M1+)*** | Hilt, Room + KSP, DataStore, WorkManager, Tink + Keystore | Offline-first persistence & encrypted key storage |
| **Maps & Tasks *(M2/M6)*** | `maps-compose:8.x`, Places SDK `6.1+` (New API), `play-services-auth` (`AuthorizationClient`) | Map rings, one-time discovery, OAuth 2.0 Tasks |
| **Offline TTS *(M4)*** | Sherpa-ONNX Android AAR `v1.13.8+` *(candidate)* | On-device Supertonic 3 INT8 benchmarked in M0/M4 |

**Key Android 14/15 Platform Permissions:**
- `ACCESS_FINE_LOCATION` + `ACCESS_BACKGROUND_LOCATION` + `FOREGROUND_SERVICE_LOCATION` (adaptive tracking)
- `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (Android 15 audio focus compliance in `ReminderPlaybackService`)
- `BLUETOOTH_CONNECT` (API 31+ headset detection & disconnect guard)
- `ACTIVITY_RECOGNITION` (moving vs `STILL` gating)
- `POST_NOTIFICATIONS` (dependable baseline alert)
- `USE_FULL_SCREEN_INTENT` (checked at runtime via `NotificationManager.canUseFullScreenIntent()`)
- `SYSTEM_ALERT_WINDOW` (opt-in floating overlay over unlocked apps)
- `RECORD_AUDIO` (on-demand for conversational voice creation)
- `RECEIVE_BOOT_COMPLETED`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (OEM killer mitigation)

---

## 3. Room SQLite Data Schema (17 Tables + DataStore)

Fixes all v1 gaps: **multi-place cache collision**, **missing `snoozed_until`**, **unpersisted visit state**, **global-only disarm**, **missing delivery history**, **missing persistent sync queue**, **overwritten recurring history**, and **untracked geofence registrations**.

```mermaid
erDiagram
    places ||--o{ place_tag_cross_ref : tagged
    place_tags ||--o{ place_tag_cross_ref : has
    tasks ||--o{ checklist_items : contains
    tasks ||--o{ task_place_cross_ref : linked_to
    places ||--o{ task_place_cross_ref : triggers
    tasks ||--o{ task_place_state : per_place_state
    places ||--o{ task_place_state : tracks
    tasks ||--o{ tts_audio_cache : caches
    places ||--o{ tts_audio_cache : cache_scope
    tasks ||--o{ task_occurrences : history
    tasks ||--o{ reminder_visits : visits
    places ||--o{ reminder_visits : visit_place
    reminder_visits ||--o{ reminder_deliveries : deliveries
    places ||--o{ geofence_registrations : registered
    tasks ||--o{ sync_outbox : queues

    places {
        text id PK
        text name
        real lat
        real lng
        integer outer_radius_m
        integer inner_radius_m
        integer is_muted
    }
    tasks {
        text id PK
        text title
        text trigger_type
        text status
        integer snoozed_until
        text intensity_override
        text google_task_id
    }
    task_place_state {
        text task_id PK
        text place_id PK
        text arm_state
        integer last_triggered_at
    }
    tts_audio_cache {
        text task_id PK
        text place_id_key PK
        text trigger_type PK
        text content_hash
        text file_path
    }
    reminder_visits {
        text id PK
        text task_id FK
        text place_id FK
        text state
        integer acknowledged
    }
    reminder_deliveries {
        text id PK
        text visit_id FK
        text channel
        text outcome
        text failure_reason
    }
    task_occurrences {
        text id PK
        text task_id FK
        text place_id FK
        text outcome
        integer completed_count
    }
    sync_outbox {
        text id PK
        text entity_type
        text op_type
        text status
        integer retry_count
    }
    geofence_registrations {
        text fence_id PK
        text place_id FK
        text reg_status
        text error_message
    }
```

### Complete 17-Table Inventory

| # | Table | Key Columns & Purpose |
| :--- | :--- | :--- |
| 1 | `places` | `id PK`, `name`, `lat`, `lng`, `address`, `is_home_anchor`, `is_work_anchor`, `outer_radius_m` (500), `inner_radius_m` (150), `is_muted` (0), `created_at` |
| 2 | `place_tags` | `id PK`, `name UNIQUE`, `color_hex` |
| 3 | `place_tag_cross_ref` | PK `(place_id, tag_id)` FK cascade |
| 4 | `tasks` | `id PK`, `title`, `notes`, `trigger_type` (`ENTER\|EXIT\|DWELL`), `dwell_minutes`, `is_recurring`, `active_date`, `due_date`, `due_time_note`, `window_start_min`, `window_end_min`, `days_of_week_mask`, `status` (`ACTIVE\|SKIPPED_TODAY\|COMPLETED\|ARCHIVED`), **`snoozed_until`**, **`intensity_override`** (`MINIMAL\|BALANCED\|PERSISTENT\|NULL`), `cooldown_minutes`, `pass_count`, `snooze_count`, `carryover_count`, `parent_task_id`, `google_task_id`, `speaker_override`, `created_at`, `updated_at` |
| 5 | `checklist_items` | `id PK`, `task_id FK cascade`, `text`, `is_checked`, `sort_order` |
| 6 | `task_place_cross_ref` | PK `(task_id, place_id)` FK cascade |
| 7 | `task_tag_cross_ref` | PK `(task_id, tag_id)` FK cascade |
| 8 | **`task_place_state`** | PK `(task_id, place_id)` — **`arm_state`** (`ARMED\|DISARMED_UNTIL_EXIT\|MUTED`), `last_triggered_at`, `last_exited_at` *(fixes global disarm bug!)* |
| 9 | **`tts_audio_cache`** | Composite PK **`(task_id, place_id_key, trigger_type)`** where `place_id_key` is a specific `place_id` or `"__NEUTRAL__"` for multi-place/tag location-neutral clips; `content_hash` (SHA-256), `file_path`, `spoken_summary_text`, `provider_tier`, `generated_at` *(fixes Superindo-at-Alfamart bug!)* |
| 10 | **`reminder_visits`** | `id PK`, `task_id FK`, `place_id FK`, `state` (`IDLE\|OUTER_DEBOUNCE\|OUTER_GENERATING\|OUTER_SPEAKING\|OUTER_FINISHED\|WAIT_FOR_OUTER\|INNER_PLAYING\|EXITED`), `outer_entered_at`, `inner_entered_at`, `exited_at`, `acknowledged` (`0\|1`), `effective_outer_m` *(survives process death!)* |
| 11 | **`reminder_deliveries`** | `id PK`, `visit_id FK`, `task_id FK`, `place_id FK`, `channel` (`NOTIFICATION\|VOICE_TWS\|OVERLAY\|FULLSCREEN`), `outcome` (`DELIVERED\|SUPPRESSED_CALL\|SUPPRESSED_NO_BT\|FOCUS_DENIED\|BT_DISCONNECTED_MID_PLAY\|TIMEOUT_FALLBACK\|FAILED`), `failure_reason`, `latency_ms`, `provider_tier`, `delivered_at` *(powers Reminder Health!)* |
| 12 | **`task_occurrences`** | `id PK`, `task_id FK`, `place_id FK`, `outcome` (`COMPLETED\|CARRIED_OVER\|SKIPPED_TODAY\|EXPIRED`), `checked_items_json`, `unchecked_items_json`, `completed_at` *(preserves recurring history!)* |
| 13 | **`sync_outbox`** | `id PK`, `entity_type` (`TASK\|OCCURRENCE`), `entity_id`, `op_type` (`CREATE\|UPDATE\|COMPLETE`), `payload_json`, `status` (`PENDING\|IN_FLIGHT\|DONE\|FAILED`), `retry_count`, `next_retry_at`, `last_error`, `created_at` *(reliable offline Google Tasks queue!)* |
| 14 | **`geofence_registrations`** | `fence_id PK`, `place_id FK`, `ring_type` (`OUTER\|INNER\|SINGLE\|ANCHOR`), `radius_m`, `reg_status` (`REGISTERED\|PENDING\|FAILED`), `error_message`, `registered_at` *(powers Reminder Health geofence count!)* |
| 15 | `trigger_memory_logs` | `id PK`, `task_id FK set null`, `place_id FK set null`, `event_type`, `spoken_text`, `style_used`, `triggered_at`, **`source_app`**, **`updated_at`**, **`deleted_at`**, **`sync_dirty`** *(sync-ready)* |
| 16 | `routine_events` | `id PK`, `anchor_type` (`HOME\|WORK`), `transition` (`ENTER\|EXIT`), `day_of_week`, `minute_of_day`, `recorded_at`, **`source_app`**, **`updated_at`**, **`deleted_at`**, **`sync_dirty`** *(sync-ready)* |
| 17 | `habit_notes` | `id PK`, `content`, `source` (`LEARNED\|USER`), **`memory_type`** (`FACT\|PREFERENCE\|ROUTINE\|HABIT`), **`source_app`**, `created_at`, **`updated_at`**, **`deleted_at`**, **`sync_dirty`** *(sync-ready for Firebase Memory Hub)* |

**Future Unified Personal Firebase Memory Hub Boundary:**
- `MemorySyncAdapter` (`isConfigured`, `providerName`, `suspend fun syncNow(): Result<Int>`) decouples local Room storage from future cross-AI cloud sync (LBR, ChatGPT Custom GPT Actions/MCP, other AI clients).
- M1 binds **`NoOpLocalMemorySync`** so LBR stays 100% offline-first until the user opts in and configures a private Firebase project.

---

## 4. Adaptive Proximity Tracking & Persisted Visit State Machine

### Adaptive Proximity Bands (`AdaptiveProximityEngine`)
- **Speed-Aware Outer Lead:** `effectiveOuter = max(baseOuter, clamp(speedMps * 35s, baseOuter, maxLeadCap))` (e.g., `5 km/h` → `500 m`, `30 km/h` → `~500 m`, `60 km/h` → `~583 m`, `90 km/h` → `~875 m`, capped at `1,200 m` by default).
- **Tiered Distance Bands:**
  - `> 3,000 m` → `PASSIVE_FAR` (passive `GeofencingClient` only)
  - `1,000..3,000 m` (moving) → `BALANCED_APPROACH` (`30–60 s` balanced updates)
  - `effectiveOuter..1,000 m` (moving) → `HIGH_ACCURACY_NEAR` (`10–15 s` high-accuracy updates)
  - `<= effectiveOuter` → `OUTER_RING`
  - `<= inner` → `INNER_RING`
- **Screen-Off Delivery:** Uses `PendingIntent`-based `ProximityLocationReceiver` (`FLAG_MUTABLE`, `setMaxUpdateDelayMillis(0L)`, `setWaitForAccurateLocation(false)`, `Granularity.GRANULARITY_FINE`) so Android 16 Doze does not batch fixes. Verified on `INFINIX Infinix X6873` (`fixAge=0s`, `batch=1`).
- **`AND`-Gate:** `shouldRunAdaptiveTracking = !insideAnchor && isMoving && hasActiveTasksToday && nearestDistanceMeters <= 3_000`.
- **Passive Fallback:** Always registers up to 100 geofences in `geofence_registrations`, recording errors visibly in Reminder Health.

### Persisted `reminder_visits` State Machine

```mermaid
stateDiagram-v2
    [*] --> IDLE
    IDLE --> OUTER_DEBOUNCE: Enter Effective Outer Ring
    IDLE --> INNER_PLAYING: Direct Inner Jump (Escape Plan)
    OUTER_DEBOUNCE --> OUTER_GENERATING: 3.5s bundle ready
    OUTER_GENERATING --> OUTER_SPEAKING: First PCM chunk (< 5s)
    OUTER_GENERATING --> INNER_PLAYING: Inner entered (cancel Live -> Escape Plan)
    OUTER_SPEAKING --> OUTER_FINISHED: Playback ended
    OUTER_SPEAKING --> WAIT_FOR_OUTER: Inner entered mid-speech
    WAIT_FOR_OUTER --> INNER_PLAYING: Outer ended (if policy permits)
    OUTER_FINISHED --> INNER_PLAYING: Inner entered & unacked / Persistent
    OUTER_FINISHED --> EXITED: Exit Outer (warning if Persistent)
    INNER_PLAYING --> EXITED: Exit Outer
    EXITED --> IDLE: Cooldown elapsed & task_place_state re-armed
```

---

## 5. Audio Playback Service (`ReminderPlaybackService`) & Disconnect Guard

Solves Android 15 background audio focus restrictions and private-reminder speaker leakage:

- **Foreground Service Type:** `foregroundServiceType="mediaPlayback"` with low-noise ongoing notification shown only during active speech playback (stops self cleanly when queue empties).
- **Global Serial Voice Queue:** Coroutine `Channel<SpeechJob>` + `AtomicInteger` pending counter prevents overlapping reminders even if two geofences fire simultaneously.
- **Audio Focus Handling:** Requests `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` with `USAGE_ASSISTANCE_NAVIGATION_GUIDANCE` + `CONTENT_TYPE_SPEECH`, `setWillPauseWhenDucked(false)`. If focus is denied → logs `FOCUS_DENIED` to `reminder_deliveries` and ensures actionable notification is visible.
- **Bluetooth Disconnect Abort (Zero Speaker Leak):** Registers both `AudioManager.ACTION_AUDIO_BECOMING_NOISY` AND `AudioDeviceCallback.onAudioDevicesRemoved()`. If TWS earbuds disconnect mid-sentence during a private reminder, `PcmStreamPlayer.abort()` / `TextToSpeech.stop()` fires **immediately** and logs `BT_DISCONNECTED_MID_PLAY` instead of spilling onto the phone speaker.
- **Active Call Guard:** Checks `AudioManager.mode` (`MODE_IN_CALL`, `MODE_IN_COMMUNICATION`, `MODE_RINGTONE`) before starting and on focus loss; cancels voice cleanly and logs `SUPPRESSED_CALL`.

---

## 6. Provider-Agnostic AI / TTS Interfaces, Verified Contracts & `AppCommandExecutor`

To avoid coupling LBR to external API churn, domain logic talks strictly to three interfaces:
- `AiBrainProvider`: `generateReminderScript(payload: PromptPayload, config: ProviderConfig): Result<BrainScript>`
- `TtsAudioProvider`: `synthesizeToWav(...)`, `streamPcm(...)`, `isAvailableOffline()`
- `LiveVoiceProvider`: `probeHandshake(...)`, `openSession(...)`

**Live-Verified Gemini `v1beta` Contracts (M0 Real Device — `INFINIX Infinix X6873 · Android 16`):**
- **Brain LLM (`gemini-3.5-flash-lite`):** REST `POST /v1beta/interactions` — **`897 ms`** (natural mixed ID-EN output)
- **Streaming TTS (`gemini-3.8-flash-lite-tts`):** REST SSE `audio/l16` — **TTFA `657 ms`** (`67` chunks, `256800` bytes, `5737 ms` total)
- **Escape Plan WAV (`gemini-3.8-flash-lite-tts`):** REST unary `audio/wav` — **`3112 ms`** (`237680` bytes saved; cached playback `4936 ms` via `MOMENTUM TW 4`)
- **Live Voice (`gemini-live-1`, voice `Fola`):** Raw `BidiGenerateContent` `v1beta` WS (`wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent`, `x-goog-api-key` header, `models/` prefix, UPPERCASE `"MINIMAL"` `thinkingLevel`, binary `ByteString` JSON frames) — `setupComplete` in **`1091 ms`** (cold) / **`642 ms`** (warm)
- **Offline Candidate (M4):** `Supertonic 3 INT8` via Sherpa-ONNX `v1.13.8+` (benchmark pending M4).

**Shared Command Layer (`AppCommandExecutor` — M1):**
- Sealed `AppCommand` operations: `SetRadius` (clamps `outer 150..2000 m`, `inner 100..500 m`, enforces `>= 50 m` ring gap), `SetCompanionIdentity`, `SetFeatureToggle` (13 allowlisted keys), `SetReminderIntensity`, `SetPrivacyMode`, `SetTtsTier`, `GetSettingsSnapshot`.
- Confirmation gating required when disabling `adaptive_tracking` / `routine_learning` or switching to `STRICT_OFFLINE`.
- **Zero API-key access** — secrets stay isolated inside `TinkSecureKeyStore` (AES-256-GCM + Android Keystore).

**Privacy Enforcement (`ReminderPolicyEngine.buildPromptPayload`):**
- `STRICT_OFFLINE`: Returns `null` (external AI adapters never called).
- `AI_MINIMAL`: Strips routine context, habit notes, pass/carry-over counts, and recent spoken lines.
- `PERSONALIZED_AI`: Includes only user-approved routine/memory categories.
- Lock-screen notifications apply `NotificationCompat.VISIBILITY_PRIVATE` with redacted public text when enabled.
- Diagnostic logs omit exact GPS coordinates (`Geofence Register` logs `"at current location"`) and API keys.
- Daily `RetentionPurgeWorker` auto-deletes expired `trigger_memory_logs` and `reminder_deliveries`.

---

## 7. Delivery Hierarchy (Android 14+ Compliant)

1. `NotificationCompat.MessagingStyle` (`Person` = `<Companion Name>` [default `Yui`] + optional `IconCompat.createWithAdaptiveBitmap` from `companion_avatar.jpg`, actionable buttons: `Done`, `Next Visit`, `Skip Today`, `Snooze +15m`) — **always posted**.
2. `ReminderPlaybackService` — speaks over connected TWS/BT audio (or speaker opt-in), silent notification channel while speaking.
3. `TaskOverlayService` — only when `Settings.canDrawOverlays(context)` is true and device is unlocked.
4. `TaskPopupActivity` (`FullScreenIntent`) — only when `NotificationManager.canUseFullScreenIntent()` is true on API 34+ and screen is locked.
5. `reminder_deliveries` row written on every attempt with outcome & failure reason.

---

## 8. Revised Roadmap (M0–M7)

| Phase | Deliverable | Priority | Status |
| :--- | :--- | :--- | :--- |
| **M0** | **Feasibility Test Harness & Reminder Health Lab:** `PendingIntent` adaptive proximity (`fixAge=0s`), `ReminderPlaybackService` (BT abort + ducking OK), Android 14+ notification baseline, Gemini `v1beta` REST/SSE/WS verified live (`897ms` LLM / `657ms` TTFA / `642ms` WS), R8 share APK | **Critical** | **Verified Complete** |
| **M1** | Android foundation, `Yui` default + `AvatarImageStorage` (Photo Picker 512×512 JPEG), 17-table sync-ready Room DB + `MemorySyncAdapter`, DataStore, Tink Keystore, `AppCommandExecutor`, 4-step Onboarding, Calm Home 4-tab UI, Settings & Health | Critical | **Implemented** |
| **M2** | Manual tasks, places, `#Tags`, checklist & per-place smart carry-over | Critical | Pending |
| **M3** | Production adaptive geofencing, persisted `reminder_visits`, Reminder Health & `reminder_deliveries` | Critical | Pending |
| **M4** | Production `ReminderPlaybackService`, System TTS & offline neural voice integration (benchmarked) | High | Pending |
| **M5** | Verified AI companion provider, `(task, place, trigger)` Escape Plan WAV cache & Live voice creator + `AppCommandExecutor` WS function calling | High | Pending |
| **M6** | Routine learning, proactive care nudges, persistent `sync_outbox` Google Tasks & optional Firebase Memory Hub adapter | Medium | Pending |
| **M7** | Battery profiling, OEM background tests, field QA & release preparation | Critical | Pending |
