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

