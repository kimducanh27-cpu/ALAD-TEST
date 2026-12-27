# Changelog

Mọi thay đổi đáng chú ý của ALAD-Mobile được ghi lại tại đây.

## [1.3.0] - 2026-12-27

### Added
- **Editorial Quiet Ink UI**: Bộ theme tokens mới (`Color.kt`, `Theme.kt`, `Type.kt`, `Motion.kt`), bố cục `MainScreen`, `SettingsScreen`, `PickerSheets`, `TodaySummarySheet`, `AdaptiveLayout` và biểu đồ sóng `EditorialDotWaveform`.
- **Theme Cards (L1)**: Thẻ chọn chế độ giao diện (`Dark` / `Light` / `System`), 6 bảng màu Accent (`Quiet Ink`, `Teal`, `Cobalt`, `Amber`, `Plum`, `Dynamic`) và 3 kiểu Icon (`Tonal`, `Outlined`, `Minimal`), lưu bền qua DataStore.
- **Floating Pet (L2)**: `AladFloatingPet`, `OverlayEdgeSnap`, `PetQuickActionPill` 4 nút (Play/Stop, Mute, Subtitles, Close), neo cạnh trái/phải theo safe-area, tự làm mờ khi nhàn rỗi và vùng kéo đóng `×`.
- **Magic Capsule (L3)**: `LiveCapsuleManager`, `HyperOsFocusAdapter`, kênh thông báo `alad_live_capsule` (`IMPORTANCE_DEFAULT`, im lặng, cờ `PROMOTED_ONGOING`, chronometer, nút `Mute Dubbing` & `Disconnect`), phím tắt cấp quyền Live Updates trong Settings.
- **Audio & Kiểm thử tự động**: Tích hợp mô hình lọc ồn `gtcrn_simple.onnx` (`GtcrnNoiseSuppressor`), bộ test `AudioBackgroundDuckingTest`, `GtcrnNoiseSuppressorTest`, `ThemeAppearanceContractTest`, `LiveCapsuleAndHyperOsTest`, `OverlayEdgeSnapTest`, `DataStorePersistenceTest`, `MotionPolicyTest`.
- **CI**: Cập nhật `.github/workflows/build.yml` chạy kèm `testDebugUnitTest`.

### Fixed
- **Floating Pet drag-and-drop (B5 QA)**: Bọc `controllerComposeView` trong `FrameLayout` (`createDragInterceptContainer`) dùng `onInterceptTouchEvent`/`onTouchEvent` trong `OverlayWidgetService.kt` để không bị `AndroidComposeView` nuốt `ACTION_MOVE` khi kéo-thả.
- **Subtitle overlay**: Đẩy vùng phụ đề nổi lên cách đáy `112dp` để không che nút Stop.

### Security
- Xác nhận `SECRET_HITS=0` (không lộ API key), `ABS_PATH_HITS=0` (đã thay đường dẫn máy cá nhân trong `docs/specs/` bằng `.`), `AudioDubbingForegroundService` giữ `exported="false"`.
