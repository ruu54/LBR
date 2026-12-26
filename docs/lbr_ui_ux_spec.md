# LBR (Location-Based Reminder) — UI/UX & App Flow Specification (v2)

> [!NOTE]
> **Status:** v2 — Post-Review Revision  
> Related docs: [lbr_master_concept.md](./lbr_master_concept.md) · [lbr_technical_architecture.md](./lbr_technical_architecture.md) · [lbr_visual_mockups.md](./lbr_visual_mockups.md) · [lbr_interactive_prototype.html](./lbr_interactive_prototype.html)

---

## 1. Visual Design System (Sleek Dark-First Material 3)

LBR is built around **OLED dark-first clarity**, high outdoor readability, one-handed ergonomics, and dynamic **Companion Accent tinting** — keeping the default Home calm and uncluttered while placing diagnostics one tap away.

### Surface & Semantic Color Tokens

| Token Role | OLED Dark (Default) | Light Material 3 | Usage |
| :--- | :--- | :--- | :--- |
| **App Canvas** | `#090B10` | `#F6F7FB` | Screen background, OLED battery-saving base |
| **Elevated Surface** | `#121620` | `#FFFFFF` | Top status strip, bottom navigation bar, section headers |
| **Card / Bottom Sheet** | `#1B2130` | `#EEF1F7` | Task cards, Task Pop-Up sheet, Carry-Over & Live sheets |
| **Subtle Border / Divider** | `#2A3246` | `#D7DFEE` | Hairline separators, chip outlines, input borders |
| **Primary Text** | `#F3F5FA` | `#111622` | Titles, task names, checklist items, active labels |
| **Secondary / Muted Text** | `#9BA6BC` | `#536079` | Distances, timestamps, helper hints, metadata |
| **Healthy / Success** | `#10B981` | `#059669` | Ready pills, completed items, healthy checks |
| **Warning / Action Needed** | `#F59E0B` | `#D97706` | Exit warnings, battery killer alert, missing permission dot |
| **Care Nudge / Warm** | `#FB7185` | `#E11D48` | Lightweight companion care pings & routine cues |

### Customizable Companion Accent Swatches
- **Electric Violet** *(Default)* `#8B5CF6` · **Cyan Mint** `#06B6D4` · **Warm Rose** `#F43F5E` · **Amber Gold** `#F59E0B`

### Typography & Ergonomics
- `>= 12sp` minimum label size everywhere (including map labels and badges).
- `>= 48dp` touch targets on checklist rows, `Done` CTA (`52dp`), quick action pills, and mic FAB (`56dp`).
- Calm visual hierarchy: **no crowded badges on Home cards** unless something requires user attention (e.g., offline cache pending or permission warning).

---

## 2. First-Run Onboarding Flow (4 Steps)

1. **Step 1 — Companion Identity:** Companion Name (default **`Yui`**), Profile Picture (Android Photo Picker → EXIF-corrected `512×512` JPEG), Accent swatch, User Nickname, Vibe Preset, and starting **Reminder Intensity** (`Balanced` pre-selected).
2. **Step 2 — Pin Home & Work Anchors:** Drop Home & Work pins on map (plus optional Home Wi-Fi / vehicle BT for *Leaving Soon*).
3. **Step 3 — Guided Permissions (Graceful Degradation):**
   - `Location` & `Background Location` (required for background triggers)
   - `Notifications` (guaranteed baseline alert surface)
   - `Bluetooth Connect` (TWS detection & disconnect protection)
   - `Activity Recognition` (smart moving vs `STILL` gating)
   - `Battery Optimization Exemption` (strongly recommended on Xiaomi/Oppo/Vivo/Samsung)
   - `Full-Screen Intent` & `Display Over Other Apps` (**clearly marked optional enhancements**)
4. **Step 4 — Privacy Mode & Voice Tier:** Pick `Strict Offline`, `AI Minimal`, or `Personalized AI`, and choose Tier 1 (0 MB ready), Tier 2 (Supertonic 3 download), or Tier 3 (Gemini API key).

---

## 3. Navigation Architecture & App Flow

```mermaid
flowchart TD
    Home["Tasks Tab (Calm Home Entry)"] --> Health["Reminder Health Diagnostics"]
    Home --> Detail["Task Detail (Cache, Sync, Intensity, History)"]
    Home --> MapTab["Map & Places Tab"]
    Home --> MemTab["Memory & Routine Tab"]
    Home --> SetTab["Settings Tab"]
    Home --> LiveFAB["Floating Gemini Live Mic FAB"]
    Home --> ManualAdd["+ Manual Add Sheet"]

    LiveFAB --> LiveSheet["Gemini Live Voice Creator (When AI Allowed)"]
    LiveSheet --> SaveTask["Save Task + Place/Neutral Cache + Outbox Sync"]
    ManualAdd --> SaveTask
    SaveTask --> Home

    BgTrigger["Adaptive Proximity / Geofence / Leaving Soon"] --> Baseline["High-Importance Actionable Notification (Baseline)"]
    BgTrigger --> Voice["ReminderPlaybackService (TWS Serial Queue + Disconnect Abort)"]
    Baseline --> Surface{"Granted Enhancement"}
    Surface -- "Overlay Opt-In (Unlocked)" --> PopupSheet["Bottom Sheet Pop-Up"]
    Surface -- "Full-Screen Granted (Locked)" --> PopupSheet
    Surface -- "Baseline Only" --> NotifSheet["Tap Notification -> In-App Bottom Sheet"]

    PopupSheet --> DoneTap["Done / Next Visit / Skip Today / Snooze"]
    DoneTap --> AllCheck{"All Checked?"}
    AllCheck -- "Yes" --> Complete["Complete Occurrence + Sync Outbox"]
    AllCheck -- "No" --> CarrySheet["Carry-Over Sheet (Per-Place Disarm Guard)"]
```

---

## 4. Core Screens Specification

### 4.1 Tasks Home Tab (Simplified, Calm Default View)

```text
┌──────────────────────────────────────┐
│ (Y) Good morning, Ruu             ⚙  │
│     Yui is watching 5 places      ●  │  ← Tap opens Reminder Health
│                                      │
│  [ Active ]   Recurring    Done      │  ← Single clean filter strip
│                                      │
│ ┌──────────────────────────────────┐ │
│ │ Grocery shopping                 │ │
│ │ Superindo · +2 places            │ │
│ │ 4 items remaining                │ │
│ │ On arrival · 500 m               │ │
│ └──────────────────────────────────┘ │
│                                      │
│ ┌──────────────────────────────────┐ │
│ │ Before leaving home              │ │
│ │ Keys, wallet, tumbler            │ │
│ │ On departure · Recurring         │ │
│ └──────────────────────────────────┘ │
│                                      │
│                             🎙   ＋  │
│  Tasks    Map    Memory    Settings  │
└──────────────────────────────────────┘
```

- **Top Greeting, Avatar & Health Dot:** Shows circular `CompanionAvatar` (custom photo or initial fallback `"Y"`), `<Greeting>, <Nickname>`, and `<Companion Name> is watching N places ●` (green dot = healthy, amber dot = action needed like battery restriction or revoked background permission). Tapping opens **Reminder Health**.
- **Single Lifecycle Filter Strip:** `Active` | `Recurring` | `Done` (secondary `#Tag` filter collapses inside a compact filter icon when needed).
- **Calm Task Card:** Title, Place summary (`Superindo · +2 places`), item count (`4 items remaining`), and trigger type (`On arrival · 500 m` or `On departure · Recurring`).
- **Moved to Task Detail (Unless Error Needs Attention):** `Cached` audio status per place, `Google Tasks` outbox sync status, per-task `Reminder Intensity` override, `Active Date` / `Due Date` / `Time Window` / `Day Mask`, and past occurrence history.
- **Floating Action Cluster:** Compact **`+`** manual add + pulsing **`🎙️`** Gemini Live mic (hidden/dimmed if `Strict Offline` is active).

### 4.2 Reminder Health Diagnostics Screen *(New in v2)*
Reachable from the Home status dot **and** `Settings → Reminder Health`, answering *"Why did or didn't my reminder fire?"*

- **Live Checklist Cards:**
  - `✓ Location permission`
  - `✓ Background location`
  - `✓ Notifications`
  - `✓ Full-screen pop-up (optional)` / `Overlay (optional)`
  - `✓ Bluetooth audio connected` *(shows active TWS name or "None — speaker muted")*
  - `✓ Offline voice available` *(System TTS / Supertonic 3 status)*
  - `✓ N geofences registered` *(shows any failed registrations from `geofence_registrations`)*
  - `✓ Network connectivity`
  - `⚠ Battery optimization enabled` *(one-tap button to exempt)*
- **Action Bar:** `[ Test Reminder ]` · `[ Test Voice ]` · `[ Copy Log ]` · `[ Open M0 Lab ]`
- **Delivery History Sub-View:** Shows `reminder_deliveries` timeline with timestamp, task, place, channel (`Notification`, `TWS Voice`, `Overlay`, `Full-Screen`), outcome (`Delivered`, `BT Disconnected — Aborted`, `Call Active — Muted`, `Focus Denied`, `Timeout Fallback`), and latency. Shareable reports omit raw GPS coordinates and API keys.

### 4.3 Map & Places Tab
- Dark-styled Google Map (`#090B10` OLED style) with concentric **Outer Ring (dashed, base `500 m`)** & **Inner Ring (solid, `150 m`)** for Double-Ring errand places, emerald Home/Work anchor pins, and tag filters.
- Sliding **Place & Ring Editor Sheet:** Name, `#Tags`, Outer/Inner radius sliders (`Inner >= 100 m`, minimum `50 m` command gap / `100 m` recommended), speed-aware lead preview, per-place `Mute this location` toggle, and `X / 50 Double-Ring capacity` meter.

### 4.4 Memory & Routine Tab
- **Learned Routine Profile:** 2×2 editable cards (`Leave Home`, `Arrive Work`, `Overtime Cue`, `Commute`) + **master toggle to disable routine learning**.
- **Firebase Memory Hub Roadmap Card:** Displays current `NoOpLocalMemorySync` local-only state and prepares for future shared private Firebase storage across LBR, ChatGPT, and other AIs.
- **Habit Notes (Sync-Ready):** Editable/removable pill chips with soft-delete tombstones (`deleted_at`, `memory_type`, `source_app`, `sync_dirty`) + `+ Add memory note`.
- **Recent Spoken Lines & Retention:** Color-coded timeline (`Outer Live AI`, `Inner Escape`, `Exit Warning`, `Care Nudge`) with visible retention policy (*e.g., auto-delete after 30 days*).

### 4.5 Settings Tab (6 Clean Groups)
1. **`Reminder Health & Diagnostics`** — Direct shortcut + live status badge.
2. **`API & Sync`** — Encrypted Gemini API Key, Google Maps/Places Key (Tink AES-256-GCM Keystore), Google Tasks OAuth & persistent outbox status.
3. **`AI, Voice & Companion`** — **Profile Picture Picker + Remove**, Companion Name (default `Yui`), Accent swatch, Dark/Light theme, Nickname, TTS Tier 1/2/3 + Supertonic 3 download manager, Brain & TTS model pickers, Vibe & Custom Persona Prompt, Language (`EN / ID / Mixed Auto`), Care Nudge Frequency dial.
4. **`Trigger Behavior`** — **Reminder Intensity (`Minimal` / `Balanced` [Default] / `Persistent`)**, Default Outer/Inner Radius (routed through `AppCommandExecutor` for future Live Voice parity), Speed-Aware Lead toggle, **Leaving Soon early-exit signals**.
5. **`Delivery & Audio`** — TWS playback queue info, BT device allow-list, Disconnect-Abort protection (always ON for private reminders), Optional Overlay & Full-Screen Intent settings, **Lock-Screen Redaction** toggle, Phone Speaker opt-in.
6. **`Privacy & Data`** — **Privacy Mode (`Strict Offline` / `AI Minimal` / `Personalized AI`)**, per-category routine sharing toggles, History Retention (`7d / 30d / 90d`), **Export Local JSON**, **Re-run Onboarding**, **Delete All Data** (confirmation dialog).

---

## 5. Actionable Notification, Pop-Up & Carry-Over Flows

- **Baseline Notification (`MessagingStyle`):** Displays `<Companion Name> · near Superindo` (never `"LBR"`). Respects **Lock-Screen Redaction** (`VISIBILITY_PRIVATE`: shows `"2 items waiting at Superindo"` on lock screen when enabled).
- **Primary Actions (Thumb-Friendly Sheet & Notification):**
  - **`Done` / `Complete Task`** (dynamic count: `Done · 2 left`)
  - **`Next Visit`** (dismisses this visit cleanly without counting as completed)
  - **`Skip Today`** (suppresses until tomorrow's date rollover)
  - **`Snooze (+15m)`** (`snoozed_until` persisted in Room)
  - **`Replay Voice`** (safe no-op during active call or disconnected TWS)
  - **Overflow:** `Remind me on the way back`, `Mute this location`, `Navigate`
- **Smart Partial-Done Carry-Over Sheet:** Unchecked items only, pre-selected same place(s), date-only scheduling (`Next Visit`, `Tomorrow`, `Weekend`, `Pick Date`), and **per-place Anti-Re-Trigger Guard** callout (*"Stays quiet at Superindo until you leave the Outer Ring; other linked stores stay armed."*).
- **Exit Warning vs. Care Nudge:** Outer-Ring Exit Warning only fires under `Persistent` (or `Balanced` if task enables it); Care Nudges remain lightweight non-hijacking `MessagingStyle` banners.
