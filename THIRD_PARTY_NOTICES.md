# Third-Party Notices

This repository is a modified open-source build of **ALAD-Mobile** distributed under the [MIT License](LICENSE).

## Upstream Project
- **ALAD-Mobile** — `https://github.com/navidseyedain/ALAD-Mobile` (MIT License, Copyright (c) 2026 ALAD-Mobile Project(Navid Seyedain))

## Core Libraries & Dependencies
- **sherpa-onnx** (`2.0.4`, static-link ONNX Runtime AAR) — `https://github.com/k2-fsa/sherpa-onnx` (Apache-2.0 License). Downloaded during Gradle configuration with SHA-256 verification: `0A8A733AEEC4DA28F0A22375606EE1C7D8B9C7125BABD707A9A0D4E3A3975087`.
- **AndroidX & Jetpack Compose** (BOM `2024.02.00`, Material 3, Core KTX, AppCompat, Lifecycle, Activity Compose, DataStore Preferences) — Apache-2.0 License.
- **Material Components for Android** (`1.12.0`) — Apache-2.0 License.
- **Kotlin Coroutines** (`1.7.3`) — Apache-2.0 License.
- **OkHttp** (`4.12.0`) — Apache-2.0 License.
- **Testing:** JUnit (`4.13.2`, EPL-1.0), `org.json` (`20240303`, Public Domain / JSON License), Espresso / AndroidX Test (Apache-2.0).

## Clean-Room Design References
- Motion feel for the **Smooth Pastel UI** adaptation (interruptible spring curves, non-bouncy Calm option, press/hop feedback) was specified clean-room without copying source code or identifiers. Reference: `https://github.com/fursonek/smooth` (note: main repo is GPL-3.0; `crates/motion`, `crates/shapes`, and `crates/compose` are dual-licensed MIT/Apache-2.0).
