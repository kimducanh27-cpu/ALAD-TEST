# ALAD-Mobile Architecture (`v1.3.0`)

Tài liệu mô tả ngắn gọn cấu trúc chính và các module/service lõi trên nhánh `feat/editorial-quiet-ink-ui` (`versionCode = 5`, `versionName = "1.3.0"`, Kotlin, Jetpack Compose BOM `2024.02.00`, Material 3, `minSdk = 29`, `compileSdk = 34`, `targetSdk = 34`).

## Luồng tổng quan

```text
MainActivity / TransparentCaptureActivity
        │
        ├── Presentation (Compose + ViewModel)
        │     ├── MainScreen, PickerSheets, TodaySummarySheet
        │     ├── SettingsScreen (Theme Cards, API Key, Live Capsule, Audio)
        │     └── ThemeAppearance (Color.kt, Theme.kt, Motion.kt)
        │
        ├── Data Layer
        │     ├── UserPreferencesRepository (DataStore)
        │     ├── DubbingSessionRepository (StateFlow phiên LIVE)
        │     └── DailyStatsRepository
        │
        └── Core Services
              ├── AudioDubbingForegroundService (foregroundId=101, exported=false)
              │     ├── AudioCaptureManager / AudioPlayerManager / GtcrnNoiseSuppressor
              │     ├── ALADWebSocketManager / GeminiProtocol
              │     ├── LiveCapsuleManager (kênh alad_live_capsule, PROMOTED_ONGOING)
              │     └── HyperOsFocusAdapter (tương thích Xiaomi HyperOS Focus)
              └── OverlayWidgetService (SYSTEM_ALERT_WINDOW)
                    ├── FrameLayout drag-intercept container
                    ├── AladFloatingPet + PetQuickActionPill (4 nút)
                    └── OverlayEdgeSnap (safe-area, RIGHT/LEFT dock, DataStore)
```

## Các module mới / trọng yếu ở `v1.3.0`

- **`AladFloatingPet.kt`**: UI Compose của Floating Pet, badge trạng thái và `PetQuickActionPill` (1-tap mở 4 hành động Play/Stop, Mute, Subtitles, Close).
- **`OverlayWidgetService.kt`**: Quản lý cửa sổ overlay (`controllerContainer` dạng `FrameLayout` chặn `onInterceptTouchEvent` theo `touchSlop` để kéo-thả mượt mà không cản tap Compose), phụ đề nổi, vùng đóng `×`, và lắng nghe tắt/mở màn hình.
- **`OverlayEdgeSnap.kt`**: Thuật toán tính safe-area, chuyển đổi tọa độ `RIGHT <-> LEFT` không nhảy khung và snap theo vận tốc kéo.
- **`LiveCapsuleManager.kt`**: Quản lý thông báo foreground `alad_live_capsule` (`IMPORTANCE_DEFAULT`, không âm thanh/rung, `android.requestPromotedOngoing=true`, `android.showChronometer=true`, nút `Mute Dubbing` & `Disconnect`).
- **`HyperOsFocusAdapter.kt`**: Đóng gói payload Focus Notification cho thiết bị Xiaomi HyperOS (cần kiểm chứng trực tiếp trên máy Xiaomi thật).
- **`ThemeAppearance` (`ui/theme/Color.kt`, `Theme.kt`, `Motion.kt`)**: Contract chế độ tối/sáng/hệ thống, 6 accent palettes, 3 icon styles và motion tokens.
- **`DataStore` (`UserPreferencesRepository.kt`)**: Lưu bền `themeMode`, `accentPalette`, `iconStyle`, `overlayDockSide`, `overlayDockYFraction`, `live_capsule_enabled` và cấu hình âm thanh.

## Tài liệu liên quan

- `docs/specs/FEAT_SPEC_THEME_CARDS.md`, `docs/specs/STATE_DESIGN_THEME_CARDS.md`
- `docs/specs/FEAT_SPEC_FLOATING_PET.md`, `docs/specs/STATE_DESIGN_FLOATING_PET.md`
- `docs/specs/FEAT_SPEC_MAGIC_CAPSULE.md`, `docs/specs/STATE_DESIGN_MAGIC_CAPSULE.md`
