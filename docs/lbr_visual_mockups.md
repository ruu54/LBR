# LBR — Visual UI Illustration Gallery (Phase 2)

> [!NOTE]
> These **OLED Dark Material 3** mockups showcase **Nadia** (example Companion Name) + **Electric Violet** accent (`#8B5CF6`). Users can customize the Companion Name, nickname, accent color, and switch to **Light M3** anytime.  
> Related docs: [lbr_ui_ux_spec.md](./lbr_ui_ux_spec.md) · [lbr_interactive_prototype.html](./lbr_interactive_prototype.html)

---

## 1. Tasks Home Tab

![LBR Tasks Home Screen](./assets/lbr_tasks_home_1798248725246.jpg)

- **Companion Status Strip:** Shows **Nadia**'s avatar, active task count/TTS tier, and the live **AND-gated** tracking pill (`Precision Boost · TWS`).
- **Compact Dual Filter Row:** Quick lifecycle pills (`Active`, `Recurring`, `Done`) plus `#Tag` chips (`#Minimarket`, `#Pharmacy`, `Anchor`).
- **Rich Task Cards & FAB Cluster:** Multi-place pills (`Superindo +1`), trigger badges (`Enter`, `Exit 150m`, `Dwell 5m`), `Cached` & `G-Tasks` status chips, and the pulsing **Gemini Live** mic FAB paired with `+` manual add.

---

## 2. Map & Double-Ring Editor Tab

![LBR Map & Geofence Rings Screen](./assets/lbr_map_rings_1798248728741.jpg)

- **Concentric Double-Ring Visualization:** Dashed **Outer Ring (`500 m`)** for Live AI + unfinished exit warning, and solid glowing **Inner Ring (`150 m`)** for the instant Escape Plan / quick arrival nudge.
- **Distinct Anchor Pins:** Emerald-green `Home` and `Work` anchor pins stand apart from violet errand pins (`Superindo`, `Alfamart`, `Apotek K-24`).
- **Inline Ring Editor Sheet:** Live sliders adjust Outer and Inner radii with automatic floor/gap guardrails and the `5 / 50 places` geofence capacity counter.

---

## 3. Always-On Task Pop-Up Bottom Sheet

![LBR Task Pop-Up Bottom Sheet](./assets/lbr_task_popup_1798248727668.jpg)

- **Personalized Header (Never `"LBR"`):** Rising thumb-friendly bottom sheet over the lock screen showing **`Nadia · near Superindo`** and the triggering ring (`Outer 500 m · Live AI`).
- **Navigation-Priority Audio Pill & Quote Card:** Confirms TWS media ducking without notification interrupts, alongside the spoken casual Indo-English line for loud-traffic reading.
- **One-Handed Checklist & Dynamic `Done`:** Tall `>= 48dp` checklist rows paired with a dynamic **`Done · 2 left`** button (turns into `Complete Task` once all items are checked), `Snooze +15m`, and `Replay Voice`.

---

## 4. Smart Partial-Done Carry-Over Sheet

![LBR Partial-Done Carry-Over Sheet](./assets/lbr_carryover_sheet_1798248726363.jpg)

- **Unchecked Items Only:** Automatically isolates remaining items (`Sabun mandi`, `Sikat gigi baru`) when tapping `Done` before finishing the whole list.
- **Same Place Pre-Selected:** Recommends the linked pin (`Superindo · #Minimarket` · `Same pin`) with date-only scheduling pills (`Next Visit`, `Tomorrow`, `Weekend`) and Google Tasks sync note.
- **Anti-Re-Trigger Guard:** Amber callout clarifies the carried-over task stays quiet until you exit Superindo's Outer Ring.

---

## 5. Gemini Live Voice Creator Sheet (`gemini-live-1`)

![LBR Gemini Live Voice Creator Sheet](./assets/lbr_gemini_live_1798248749180.jpg)

- **Conversational Voice UI:** Animated waveform visualizer and rolling captions in natural mixed Indo-English with **Nadia** staying in character.
- **Live Draft Card + Mini-Map:** Extracts title, checklist items, `#Pharmacy` tag, and date (`Tomorrow`) automatically as you speak.
- **Manual Map Override:** Embedded **`Swap Branch`** button lets you fix the pinned branch (`Apotek K-24 (500m / 150m)`) before tapping **`Save Reminder`**.

---

## 6. Companion Memory & Routine Tab

![LBR Companion Memory & Routine Screen](./assets/lbr_memory_routine_1798248752096.jpg)

- **100% Private On-Device Profile:** 2×2 learned routine grid (`Leave Home`, `Arrive Work`, `Overtime Cue`, `Commute`) stored locally in Room SQLite.
- **Transparent Editable Habit Notes:** Users can inspect, remove, or manually add habit tags directly.
- **Recent Spoken Lines Log:** Color-coded history (`Outer Live AI`, `Inner Escape`, `Care Nudge`) powering anti-repetition and natural tone escalation.

---

## 7. Settings Tab (3-Tier TTS, Vibe & API)

![LBR Settings Screen](./assets/lbr_settings_tiers_1798248754111.jpg)

- **Unified 3-Tier Voice Switcher:** Side-by-side selection between **Tier 1 (System TTS)**, **Tier 2 (Supertonic 3 INT8 · Ready offline)**, and **Tier 3 (Gemini AI Companion · Active)**.
- **Models, Vibe & Care Controls:** Pickers for Brain LLM (`gemini-3.5-flash-lite`) and TTS (`gemini-3.8-flash-lite-tts`), persona chips (`Casual Sister`, etc.), and the 4-step Care Nudge dial (`Off | Rare | Balanced | Chatty`).
- **Centralized API & Sync Card:** Encrypted **Gemini API Key** & **Google Maps Key** status pills paired with the **Google Tasks 1-Way Sync** toggle.
