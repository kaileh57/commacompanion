# Project Brief: **comma** Native Companion App (`DESIGN.md`)

**Platform:** Kotlin Multiplatform (KMP) shared core · Jetpack Compose (Android + Android Auto) · SwiftUI (iOS + CarPlay)

**Design Thesis:** *Ghost Car, Real Brain.* The vehicle is an ethereal, precision CAD wireframe; the **comma four** mounted on its windshield is the only solid, physically shaded object in the scene—immediately communicating what the product actually is without a single line of marketing copy.

---

## 1. Core Experience & Aesthetic Principles

The app borrows the calm, single-screen spatial clarity of the Tesla app while fixing the two biggest gaps in automotive companion apps: **opaque connectivity states** and **static, generic vehicle UI**. Every screen obeys three foundational laws:

* **Calm Precision Over Spectacle:** Driving is cognitive multitasking; visual weight, contrast, and motion speed guide attention without visual panic or clutter.
* **Context-Aware Density:** The interface automatically shifts density between **Parked** (full control over drives, models, SSH/params, and multi-comma fleet) and **Driving** (ultra-glanceable maneuver card, voice-first Bluetooth audio, and locked-out offroad controls) to respect NHTSA/Euro NCAP glance-time limits.
* **Hardware Honesty:** Nothing is faked or static. The 3D silhouette, quick-action ring, and **Car Access** capability rows adapt dynamically from the device's latest fingerprinted `platform` and `carParams` (e.g., showing **0 mph Steering**, **Smart DSU Longitudinal**, and **Tiny Chestnut eGPU** on your 2016 Prius, while omitting unsupported features like CAN BSM or factory Road Sign Assist).

---

## 2. The 3D Stage: Wireframe Chassis + Physical `comma four`

The hero viewport occupies the top ~42% of the Home screen on a seamless, borderless canvas—no card box, no drop shadow, no floor grid clutter.

### Visual & Shader Specification

* **The Vehicle (Technical Wireframe + Depth-Faded Fresnel):**
* Built as a clean quad-dominant CAD mesh (not raw triangulated decimation) for each supported vehicle body—starting with the **2016 Gen 4 Toyota Prius** hero asset (sharp wedge roofline, split rear hatch glass, recessed boomerang taillight contours, clean wheel-well arcs).
* Rendered with a custom **dual-pass Fresnel + crease-edge shader**: sharp architectural contour lines (`1.0–1.25 px` antialiased) trace silhouette edges and body creases, while back-facing interior geometry is dimmed to `12%` opacity via depth attenuation so the car reads instantly without becoming a tangled mesh hairball.
* Resting idle motion is restrained: subtle gyroscope-linked parallax (`±4°` yaw, `±2°` pitch) or user-initiated 360° horizontal turntable drag with inertial coasting and a gentle spring return to the default 3/4 hero angle.


* **The `comma four` (Solid PBR Anchor):**
* Positioned at the exact windshield mirror-mount coordinate inside the wireframe cabin.
* Rendered with **full Physically Based Rendering (PBR)**: matte dark anodized aluminum/polymer housing, subtle specular highlight on the camera lens, and a micro-emissive 1.9" OLED glow reflecting actual live state (off when parked/sleeping, crisp white when awake, comma green when engaged).
* **Chestnut eGPU Visual Cue:** When a **Tiny Chestnut** is detected via device telemetry, a faint, recessed translucent prism appears under the passenger seat connected to the windshield `comma four` by a single delicate signal spline—turning a hidden under-seat cable into an unmistakable visual flex.



### Native 3D Rendering & Asset Pipeline

Because Apple has deprecated `SceneKit` in favor of `RealityKit`, the cleanest cross-platform 3D architecture authors once in Blender and exports a dual-format bundle compiled into the app:

| Platform | 3D Engine | Asset Format | Shader Strategy |
| --- | --- | --- | --- |
| **iOS (SwiftUI)** | **RealityKit** (`RealityView` + Metal) | `.usdz` (mesh hierarchy: `chassis_wire`, `comma4_pbr`, `chestnut_node`) | Custom Metal `CustomMaterial` surface shader for Fresnel/edge-crease wireframe + standard `PhysicallyBasedMaterial` for the comma four. |
| **Android (Compose)** | **Google Filament** (Vulkan / OpenGL ES inside `AndroidView`) | `.glb` (identical Blender node names & pivot transforms) | Custom `.mat` Filament wireframe/Fresnel shader + PBR metallic-roughness material for the comma four. |
| **Fallback Cars** | Procedural / Class Silhouettes | 5 base archetypes (`sedan`, `hatchback`, `suv`, `truck`, `van`) | Automatically matched via `platform` string until a dedicated CAD wireframe ships for that make/model. |

---

## 3. Signature Motion Choreography

Animations exist to explain **spatial continuity**—where you are, where the car is going, and what the hardware is doing. All transitions run at locked `120 Hz` (ProMotion / Pixel LTPO) using interruptible spring physics rather than rigid linear easing, paired with subtle tactile haptics to close the sensory loop.

### Animation 1: The "Drop-In" Start Drive Morph *(Signature Interaction)*

When the user taps **Start Drive** (or confirms a destination in **Drive To**), the home screen does **not** perform a generic modal slide-up. The 3D car literally launches out of the garage stage and lands onto the live map as the navigation puck.

* **Phase 1 — Ignition & Lift (`0–140 ms`):**
* Non-essential home rows (quick-action ring, list rows, header subtitle) fade and translate downward by `18 pt` (`opacity 1 → 0`) while a crisp light haptic tap fires (`UIImpactFeedbackGenerator(.light)` / `HapticFeedbackConstants.CONFIRM`).
* Simultaneously, the **MapLibre** canvas fades in underneath the transparent 3D viewport from pitch `0°` (flat dark vector map) centered on the car's GPS fix.


* **Phase 2 — Orbit, Pitch & Shrink (`100–480 ms`):**
* The 3D camera orbits smoothly from the 3/4 hero angle (`yaw: -38°, pitch: 12°`) to a high chase-cam top-down angle (`yaw: 0° aligned to vehicle heading, pitch: 62°`).
* The Prius wireframe spins briskly onto its true compass bearing while scaling from `1.0×` down to `0.18×` along a parabolic flight curve downward toward the lower-third navigation anchor point.
* Mid-flight (`260–420 ms`), the `comma four` PBR node and wireframe chassis cross-fade smoothly into a high-contrast, crisp **3D directional vehicle puck** (retaining a subtle mini Prius silhouette outline inside a glowing heading cone).


* **Phase 3 — Touchdown & Lock (`440–620 ms`):**
* The puck settles onto the blue/green route polyline with a tight, damped spring overshoot:
* **SwiftUI:** `.spring(response: 0.42, dampingFraction: 0.78)`
* **Compose:** `spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow)`


* On exact touchdown (`~480 ms`), a single soft concentric ripple expands `36 pt` across the map road surface and vanishes, accompanied by a subtle mechanical "thud" haptic (`UIImpactFeedbackGenerator(.soft)`).
* The top maneuver card slides cleanly from the top safe area (`120 ms` spring), and Bluetooth TTS announces the first turn.


* **Reverse Gesture (Ending / Minimizing a Drive):** Swiping down on the nav sheet smoothly reverses the flight—the map puck lifts off the road, expands, unfolds back into the wireframe Prius, and settles into the 3/4 parked view.

### Animation 2: The Garage Turntable *(Multi-Comma Switcher)*

* Tapping the top vehicle title (`2016 Prius ⌄`) reveals a minimal horizontal strip of paired commas (no giant full-screen modal).
* Switching vehicles rotates the outgoing wireframe `25°` off-stage while its opacity dissolves to `0`, and the incoming vehicle's wireframe glides in from the opposite side and settles into the 3/4 angle (`340 ms` spring).
* Below the stage, **Car Access** rows cross-fade in place only for capabilities that changed—keeping identical rows anchored so the screen feels rock-solid.

### Animation 3: Hardware & Connection State Telemetry

* **Local Wi-Fi / Hotspot Lock-On:** Instead of a distracting permanently blinking LED, when the app upgrades from Cloud LTE to direct local mDNS Wi-Fi, a **single clean luminance wave** sweeps once along the wireframe from nose to tail (`450 ms`), and the connection pill quietly snaps to `Local · 4ms`.
* **Chestnut Model Load / Swap:** When switching models (e.g., selecting `Fairy Tale v1.1` on `dev-chestnut`), a subtle single-pass scanline climbs from the under-seat Chestnut prism up the spline into the windshield `comma four`, terminating in a crisp green confirmation state once `modeld` reports ready.
* **Timeline Video Scrubbing:** Dragging the engagement timeline in **Drives** uses hardware-decoded `AVPlayer` / `Media3` frame-accurate seeking synced at 60–120 fps to a hairline playhead and live steering/speed readout—with light detent haptic ticks every time the scrubber crosses a **disengagement** or **user bookmark** marker.

---

## 4. Information Architecture & Full `comma connect` Parity

Every feature of `connect.comma.ai` is preserved, reorganized into a flat, two-level hierarchy so nothing is more than **two taps** from the Home screen.

| Surface | Core Responsibility | Key Capabilities & Native Upgrades |
| --- | --- | --- |
| **1. Home (Garage)** | At-a-glance state + fastest launchpad | Multi-comma dropdown; live connection badge (`Local` / `LTE` / `Offline`); 3D Prius + `comma four` stage; **Start Drive** primary action; 4-button quick-action ring (Snapshot, Lock/Prime, Wake/Local, Chestnut/Model); inline Firehose/Update progress strip; clean 5-row list (**Car Access**, **Drives**, **Location & Nav**, **Device & Connect**, **Theme & App**). |
| **2. Drive Mode (Nav)** | Single-source-of-truth navigation | Triggered by the Drop-In morph; MapLibre vector map synced to `navRoute` / `navInstruction`; Bluetooth audio turn-by-turn with music ducking; one-tap OS Share Sheet ingestion from Google/Apple Maps; seamless headless handoff to **Android Auto (`NavigationTemplate`)** & **CarPlay (`CPMapTemplate`)**. |
| **3. Drives (Connect Parity)** | Route history & video review | Searchable route list with distance/engagement bar; hardware HEVC multi-camera player (Road, Wide, Driver); color-coded timeline (Engaged, Override, Disengaged, Alert); preserve route toggle, share public link, download `qcamera`/`fcamera`/`qlog`/`rlog` files, and native Photos MP4 export. |
| **4. Car Access** | Dynamic capability transparency | Auto-populated from `platform` + `carParams`: lateral control type & min steer speed, longitudinal source (e.g., Smart DSU), radar/BSM status, EPS torque profile, and active hardware add-ons (Chestnut eGPU). Tapping a row reveals raw signal health—zero fluff. |
| **5. Device & Connect** | Fleet, models, telemetry & Prime | Device metadata (`dongle_id`, serial, AGNOS/branch, storage, 12V battery, thermals); Firehose upload queue & metered-network lock; eSIM / APN status; `sunnypilot` / `openpilot` offroad toggles (Big/Small model selector, NNLC, DEC) synced via local socket or Sunnylink; SSH keys, pair new comma (QR/BLE), Prime subscription management. |

---

## 5. Anti-Bloat & Zero-Text-Spam Constitution

Automotive and developer tools die when screens turn into walls of explanatory prose. Every view in this app must pass these hard quantitative limits:

1. **The 2-Line Ceiling:** No list row may exceed **1 title line (1–3 words)** + **1 terse metadata subtitle** (e.g., `Fairy Tale v1.1 · 12.6V`). Paragraph descriptions are **banned** on primary and secondary screens.
2. **Data Over Sentences:** Never write *"Your comma four is currently connected directly to your phone's hotspot."* Write **`Local · 4ms`**. Never write *"Firehose uploads are paused until you connect to Wi-Fi."* Write **`Firehose · Wi-Fi wait`**.
3. **Action Labels = 1–2 Words:** Buttons and quick-action labels are strictly 1–2 words (`Start Drive`, `Snapshot`, `Preserve`, `Export`, `Reboot`). Input placeholders are concise 1–3 word nouns (`Search destination`, `Filter routes`).
4. **One Metric Per Slot:** Never stack three badges, two icons, and a pill inside a single row. Each row gets **one leading icon**, **one title/value pair**, and **one trailing control or chevron**.
5. **No Nested Cards-in-Cards:** Lists sit directly on the primary background separated by hairline dividers (`0.5 pt` at `8%` opacity) or generous vertical rhythm—never rounded boxes inside rounded boxes.
6. **Tabular Numerals Everywhere:** All speeds, voltages, latencies, timestamps, and percentages must use monospaced/tabular figures (`fontFeatureSettings = "tnum"` in Compose / `.monospacedDigit()` in SwiftUI) so live numbers never jitter horizontally.
7. **Progressive Disclosure for Power Data:** Raw `carParams`, CAN fingerprints, and `qlog` diagnostics exist for power users, but live behind an intentional tap—never cluttering the Home screen.

---

## 6. Theme System & Semantic Token Architecture

Themes are not cosmetic color swaps; they are **driving-environment calibrated token palettes** bound strictly to semantic roles (using W3C Design Token naming so Compose `CompositionLocal` and SwiftUI `EnvironmentValues` stay 1:1).

| Theme | Intended Context | Canvas (`bg.primary`) | Wireframe (`mesh.primary`) | Accent (`accent.active`) | Character |
| --- | --- | --- | --- | --- | --- |
| **Obsidian** *(Default)* | Night driving & OLED minimalism | `#08090B` (true black hero `#000000`) | `#E6EAF0` (`72%` edge, `10%` back) | `#17D47A` (comma green) | Stealthy, zero windshield glare, razor-sharp focus on the PBR `comma four`. |
| **Daylight** | Bright daytime cabin / glare | `#F5F5F2` (warm matte alabaster) | `#1B1E24` (`80%` architectural ink) | `#0E9F57` (deep forest green) | High-contrast paper schematic look; feels like a printed Braun/Polestar manual. |
| **Blueprint** | Garage / CAD enthusiast mode | `#09131F` (deep technical navy) | `#7CC8FF` (crisp cyan-white draft line) | `#38BDF8` (ice cyan) | Engineering CAD aesthetic highlighting vehicle geometry and Chestnut signal routing. |
| **Amber Mono** | Night vision preservation / CLI feel | `#0A0806` (warm obsidian) | `#E5A952` (soft instrument amber) | `#F59E0B` (warm amber) | Preserves dark-adapted night vision like BMW/aviation cockpit gauges. |

**Dynamic Theme Rules:**

* Support **Auto Daylight/Obsidian** switching tied to OS appearance or local sunset/sunrise so the app never blinds you at night on I-90 or washes out in summer sun.
* Only **semantic tokens** (`bg.primary`, `bg.elevated`, `text.primary`, `text.muted`, `border.hairline`, `accent.active`, `status.warn`, `status.error`) are allowed in UI code—zero hardcoded hex literals in views.

---

## 7. AI Coding Agent Guardrails (`CLAUDE.md` / Agent Spec)

When handing this brief to AI coding agents (Claude Code, `agy`, Cursor, etc.), vague prompts like *"make it sleek and modern"* cause agents to converge on generic, bloated "AI slop" UI. Drop the following deterministic rules verbatim into the repo's `CLAUDE.md` and enforce them during code review:

### Hard Bans (Immediate Rejections / P0 Tells)

* **Zero Background Gradients by Default:** Never put purple, cyan, or glossy multi-stop gradients on cards, headers, or buttons. Surfaces are flat semantic tones (`bg.primary` / `bg.elevated`) unless specifically writing the 3D viewport vignette or map scrim.
* **No Uppercase Letter-Spaced Eyebrows:** Ban `TRACKING-WIDEST` all-caps micro-headers above titles (e.g., `SYSTEM OVERVIEW`, `VEHICLE TELEMETRY`). Use clean **sentence-case** labels with standard tracking (`tracking-normal` / tight on hero numbers).
* **No Decorative Pulsing Dots or Fake Glows:** Never add animated breathing dots, neon borders, or glowing halos onto static text labels or offline rows. Motion is reserved strictly for real state transitions (active driving, active upload, live connection upgrade).
* **No "Bot Copy" or Filler Subtitles:** Ban explanatory onboarding sentences, friendly filler (*"Ready for your next adventure!"*, *"Tap below to manage your vehicle settings"*), and artificial step numbers (`01`, `02`, `Step 1`).
* **No Magic Numbers or Arbitrary Spacing:** Every spacing, corner radius, and font size must reference the design system scale (`4, 8, 12, 16, 24, 32 dp/pt`). Reject arbitrary values like `13.dp`, `23.pt`, or custom inline colors.
* **No Unrequested Feature Creep:** Agents must not invent fake controls the car doesn't support (e.g., Climate, Frunk, Honk, Horn, Lock Doors) just because Tesla's app has them. Every interactive control must map to a real openpilot, Athena, local socket, or `comma connect` capability.

### Structural & Quality Workflow for Agents

* **Reference-First Prompting:** Never ask an agent to *"polish"* or *"make it look nicer."* Feed it exact visual specs and target components: *"Remove the card border, tighten row height to 56pt, align numeric readouts with `.monospacedDigit()`, and cut subtitle text to 2 words"*.
* **Keep UI Files Small & Composable:** Cap screen and component files under ~200 lines of code by isolating state models in KMP (`commonMain`) and keeping Compose/SwiftUI files purely declarative.
* **Mandatory Visual & Silhouette Audit:** Never let an agent self-certify UI purely from reading its own code. Render screenshots from the iOS Simulator and Android Emulator (plus the Android Auto DHU) on your MacBook Pro and run the **silhouette test**: squint at the screen in monochrome—the 3D Prius + `comma four` hero and **Start Drive** action must dominate immediately, with clear negative space and zero cluttered card grids.
* **Automated Lint Checks:** Wire a lightweight post-edit check (e.g., a Claude Code `PostToolUse` hook or Gradle/SwiftLint rule) that flags raw hex literals, hardcoded font sizes, long string literals (>45 chars in UI rows), and banned gradient modifiers right as the agent writes code.
