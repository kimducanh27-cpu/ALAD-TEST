# FEAT_SPEC_FLOATING_PET — Linh vật nổi gọn (Floating Pet) thay thế Floating Capsule (ALAD-Mobile)

## 1. Thông tin nguồn & Quy tắc Clean-Room
- **Repo nguồn tham khảo**: `https://github.com/ccch1mneyyy/dsh-go`
- **Commit SHA**: `2fd1604`
- **Bằng chứng mã nguồn đã đọc**: `PetOverlay.kt:85-160, 760-835, 1480-1680`, `PetView.kt:41-420`, `EdgeSnap.kt:7-204`, `EdgePeek.kt:17-99`, `FrameClock.kt:6-183`, `OverlayPolicy.kt:150-520`, `PetFrames.kt:46-133`, `PetPack.kt:11-120`, `PetWheelGeometry.kt:16-205`, `PetOverlayService.kt:24-110`, `pet_prefs.dart:51-299`.
- **Pháp lý xác minh tại `2fd1604`**:
  - `LICENSE:1-4`: `AGPL-3.0`.
  - `ASSETS.md:3-14`: Toàn bộ thương hiệu DSH Go, mascot (`Deepy` tại `app/assets/pets/deepy-whale/`, `pink-fish`, `whale-girl`) và `docs/assets/` giữ bản quyền riêng (All Rights Reserved), không thuộc AGPL-3.0.
- **Quy tắc Clean-Room áp dụng**: Chỉ trích xuất đặc tả hành vi đầu vào/đầu ra, nguyên tắc hút cạnh, tự làm mờ khi rảnh (`DIM_AFTER_MS = 10_000L`, `TARGET_DP = 56f`) và quy tắc `FLAG_NOT_TOUCHABLE` trên Android 12+. Viết mới 100% bằng Kotlin / Jetpack Compose / Material 3 cho `ALAD-Mobile`; linh vật **Cáo chibi pixel đeo tai nghe mini** được vẽ thuần bằng lưới `16×16` Compose `Canvas`, tuyệt đối không sao chép mã hay tài sản đồ họa từ `dsh-go`.

## 2. Phạm vi triển khai (In-scope vs Out-of-scope)
- **In-scope (Lượt 2 — Routing: Loại A, UI + WindowManager Overlay nhẹ + DataStore -> Bước 2 -> 4A -> 4B -> 5 -> 6)**:
  1. **Thu gọn Floating Controller thành Floating Pet (`56×56dp`)**: Thay thanh ngang `FloatingControllerCapsule` mặc định bằng 1 linh vật duy nhất — **Cáo chibi pixel đeo tai nghe mini** vẽ trên lưới `16×16` Compose `Canvas` (`56×56dp`, vùng chạm `>= 48×48dp` ở mọi mật độ), đổi biểu cảm theo trạng thái thực từ `DubbingSessionRepository` (`Idle`, `Listening/Live`, `Speaking` kích hoạt khi `audioAmplitude >= 0.15f`, `Muted`, `Dragging`) và tự đồng bộ màu theo `ALADTheme` + màu ngữ nghĩa `liveEmerald`/`dangerStopCta`.
  2. **Tap mở/đóng Quick Action Pill (mở vào trong)**: Cửa sổ pet neo theo `Gravity.TOP or Gravity.START` (khi bám trái) hoặc `Gravity.TOP or Gravity.END` (khi bám phải) để khi tap 1 lần, dải 4 nút (`Start/Stop`, `Mute`, `Subtitles`, `Close`, mỗi nút `>= 48×48dp` đủ `contentDescription`/`stateDescription`) luôn mở hướng vào trong màn hình; tự chuyển sang lưới `2×2` nếu chiều rộng khả dụng `< 320dp`. Tap lại hoặc thực hiện hành động sẽ thu gọn về `56×56dp` mà không ngắt WebSocket (Zero-Interruption). Hỗ trợ đầy đủ TalkBack `customActions` (mở menu, đổi cạnh trái/phải, đóng pet) để không phụ thuộc kéo thả.
  3. **Kéo thả tự do + Hút cạnh (`EdgeSnap`) + Vùng hủy `×` + SafeArea**:
     - Tính vùng an toàn từ `WindowMetrics.windowInsets` (system bars + display cutout) cộng margin `8dp`; gắn `systemGestureExclusionRects` quanh khung pet để giảm xung đột cử chỉ vuốt Back cạnh Android 10+.
     - Đo vận tốc vẩy ngang bằng `VelocityTracker` thủ công với ngưỡng theo mật độ màn hình `450f * density` (px/s). Thả tay sẽ trượt mượt `<= 260ms` (`0ms` nếu `reducedMotion`) về cạnh gần hơn hoặc theo hướng vẩy; chỉ ghi `(side, yFraction)` vào DataStore **đúng 1 lần** tại `onDragEnd` (chặn `Float.NaN`/vô cực bằng `isFinite()`).
     - Khi đang kéo: hiện vòng tròn hủy `×` `56dp` ở giữa đáy màn hình (`FLAG_NOT_TOUCHABLE`) và làm mờ `FloatingCinemaSubtitles` xuống `0.25f` để không che tầm nhìn; thả vào vùng hủy sẽ đóng `OverlayWidgetService` ngay.
  4. **Tự làm mờ khi rảnh, Tạm dừng khi tắt màn hình & An toàn chạm Android 12+**: Khi `isDubbingRunning = false` quá `10s` không chạm, pet luôn hạ `alpha = 0.65f` (cố định, bỏ key cài đặt thừa `overlay_idle_dim`) và dừng vòng lặp animation (tuân thủ `AladMotion.shouldRunLoop` và `reducedMotion`). Lắng nghe `ACTION_SCREEN_OFF` / `ACTION_SCREEN_ON` kết hợp `PowerManager.isInteractive` để dừng hẳn animation/timer khi màn hình tắt. Giữ cửa sổ thu gọn sát `56×56dp` (`WRAP_CONTENT`) không tạo vùng chết trong suốt trên Android 12+; gắn `FLAG_NOT_TOUCHABLE` ngay khi bắt đầu đóng pet, khi ẩn phụ đề, và trên cửa sổ vùng hủy `×`.
- **Out-of-scope (cố tình KHÔNG port từ `dsh-go`)**:
  - Bộ nạp gói pet `.zip` / `PetPack` / Workshop / bitmap sprite decoder (`PetSprites`).
  - Menu quạt bán nguyệt (`PetWheelGeometry`) — thay bằng Quick Action Pill M3 (tự chuyển `2×2` nếu `< 320dp`) dễ dùng 1 tay và chịu cỡ chữ 200%.
  - Chế độ nép nửa thân ra ngoài mép màn hình (`EdgePeek` + `FLAG_LAYOUT_NO_LIMITS`) để tránh thu hẹp vùng chạm `< 48dp` và xung đột cử chỉ vuốt Back cạnh Android 10+.
  - Tùy chọn tắt/bật tự làm mờ (`overlay_idle_dim`), Live2D `CompanionFloatView`, `AskBar`, `PetScreenshot`, `TYPE_ACCESSIBILITY_OVERLAY`, và `PetOverlayService` riêng.

## 3. Lớp kỹ thuật `ALAD-Mobile` bị ảnh hưởng
- **Overlay Service & Components**: `core/service/OverlayWidgetService.kt` (neo `Gravity.TOP or START/END`, `WindowMetrics.windowInsets` + margin `8dp`, `systemGestureExclusionRects`, `ACTION_SCREEN_OFF/ON` + `PowerManager.isInteractive`, làm mờ `FloatingCinemaSubtitles` xuống `0.25f` khi kéo, lưu 1 lần ở `onDragEnd`), bổ sung helper thuần Kotlin `core/service/OverlayEdgeSnap.kt` (`VelocityTracker` thủ công `450f * density`, kiểm tra `isFinite()`) và Composable `core/service/AladFloatingPet.kt` (Cáo chibi pixel `16×16` `Canvas`, TalkBack `customActions`, Quick Action Pill / `2×2` `< 320dp`).
- **Motion & Config**: `ui/theme/Motion.kt` (token trượt hút cạnh `<= 260ms` và nhịp thở/nói của pet gác bằng `MotionPolicy`), `core/config/AppConstants.kt`.
- **DataStore**: `data/repository/UserPreferencesRepository.kt` (lưu `overlay_dock_side` và `overlay_dock_y_fraction`).
- **Strings**: `res/values/strings.xml`, `res/values-vi/strings.xml`. **ESCALATE (không tự sửa)**: `app/src/main/res/values-fa/strings.xml`.
- **Không bị ảnh hưởng (Blast Radius = 0)**: `AudioCaptureManager`, Dual Audio Mixer, `AudioDubbingForegroundService`, WebSocket / Gemini Live API, `MediaProjection`, `AndroidManifest.xml` (không thêm quyền mới, dùng lại `SYSTEM_ALERT_WINDOW`).

## 4. Bảng dữ liệu mới (`alad_settings` DataStore)

| Khóa DataStore | Kiểu | Giá trị mặc định | Miền hợp lệ | Fallback an toàn cho APK cũ / giá trị lạ |
| :--- | :--- | :--- | :--- | :--- |
| `overlay_dock_side` *(mới)* | `String` | `"right"` | `"left"`, `"right"` | Thiếu khóa / lạ -> `"right"` |
| `overlay_dock_y_fraction` *(mới)* | `Float` | `0.62f` | `0.0f..1.0f` | Thiếu khóa / `!isFinite()` (`NaN`, `Infinity`) -> `0.62f`; ngoài biên hữu hạn -> `coerceIn(0f, 1f)` |

## 5. Tiêu chí nghiệm thu & Đối chiếu hành vi (Behavior Parity)
1. **Hút cạnh, SafeArea & Nhớ vị trí (Edge Snap)**: Kéo Cáo pixel ra giữa màn hình rồi thả (hoặc vẩy ngang bằng `VelocityTracker` thủ công đạt `|vx| >= 450f * density`) -> pet trượt mượt `<= 260ms` (`0ms` nếu `reducedMotion`) vào mép tương ứng trong vùng `WindowMetrics.windowInsets` + margin `8dp`, có `systemGestureExclusionRects`, và chỉ ghi `(overlay_dock_side, overlay_dock_y_fraction)` 1 lần tại `onDragEnd`; tắt/bật lại overlay hoặc xoay màn hình vẫn giữ đúng cạnh và tỉ lệ chiều cao. *(Khác `dsh-go`: không dùng `EdgePeek` nép nửa thân; ngưỡng vẩy theo mật độ `450f * density` thay vì hằng số `1200 px/s`.)*
2. **Thu gọn / Mở Quick Action Pill vào trong & TalkBack**: Mặc định cửa sổ pet gọn đúng `56×56dp` neo `Gravity.TOP or START/END`. Tap 1 lần -> Quick Action Pill 4 nút `48×48dp` (`Start/Stop`, `Mute`, `Subtitles`, `Close`) mở hướng vào trong màn hình (tự thành lưới `2×2` nếu chiều rộng `< 320dp`); người dùng TalkBack có thể kích hoạt qua `customActions`. Thực thi hành động hoặc tap lại sẽ thu gọn về `56×56dp` mà không ngắt WebSocket. *(Khác `dsh-go`: dùng Quick Action Pill M3 thay cho menu quạt bán nguyệt `PetWheelGeometry`.)*
3. **Kéo thả vào vùng hủy `×`, Làm mờ phụ đề & An toàn chạm**: Bắt đầu kéo pet -> hiện vòng tròn `×` `56dp` ở giữa đáy (`FLAG_NOT_TOUCHABLE`) và hạ `FloatingCinemaSubtitles` xuống `alpha = 0.25f` (trả lại `1.0f` khi thả). Thả pet trong vùng hủy -> gắn `FLAG_NOT_TOUCHABLE` ngay cho cửa sổ pet, dừng `OverlayWidgetService` (`isWidgetActive = false`), chạm ứng dụng bên dưới không bị chặn.
4. **Biểu cảm Cáo `16×16`, Tự làm mờ, Tắt màn hình & Nâng cấp an toàn**: Khi `isDubbingRunning = false` quá `10s` không chạm -> pet hạ `alpha = 0.65f` và dừng loop; khi tắt màn hình (`ACTION_SCREEN_OFF` / `!PowerManager.isInteractive`) -> dừng toàn bộ animation/timer và tự khôi phục khi `ACTION_SCREEN_ON`. Khi `isDubbingRunning = true` -> sáng `1.0f`, chuyển biểu cảm `Speaking` khi `audioAmplitude >= 0.15f` (tắt animation lặp khi `reducedMotion = true`). Khởi chạy trên DataStore cũ thiếu khóa hoặc gặp `Float.NaN` -> tự rơi về `("right", 0.62f)` nhờ `isFinite()`, 0 crash.
