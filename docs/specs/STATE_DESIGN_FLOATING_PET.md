# STATE_DESIGN_FLOATING_PET — Thiết kế Luồng Trạng thái, Concurrency & Hợp đồng State (ALAD-Mobile)

- **Tính năng**: Lượt 2 — Floating Pet (`docs/specs/FEAT_SPEC_FLOATING_PET.md`, Loại A: UI + WindowManager Overlay nhẹ + DataStore)
- **Kho mã nguồn**: `.` (nhánh `feat/editorial-quiet-ink-ui`, Kotlin / Jetpack Compose BOM `2024.02.00` / Material 3, `minSdk = 29`, `compileSdk = 34`, `targetSdk = 34`)
- **Phạm vi Bước 2**: Chỉ chốt thiết kế luồng trạng thái, concurrency và hợp đồng state làm chuẩn triển khai cho Bước 4A/4B. **Không sửa mã Kotlin/XML ở bước này.**

---

## 1. Bảng điểm chạm (Entry Points) & Khóa 5 bẫy code cũ

### 1.1. Điểm chạm thật trên 3 bề mặt + lớp dùng chung

| Bề mặt / Lớp | Tệp & dòng thật đã kiểm chứng | Quyền (Đọc / Ghi) | Vai trò với Floating Pet |
| :--- | :--- | :--- | :--- |
| **MainScreen** | `MainScreen.kt:102, 162, 258, 1624-1645` | **Chỉ đọc `isWidgetActive`** + Bật/tắt Service | Đọc `OverlayWidgetService.isWidgetActive.collectAsState()` để đổi màu nút nổi và gọi `startService` / `stopService`. Không đọc/ghi tọa độ pet. |
| **SettingsScreen** | *(Không sửa)* | **Không chạm (`Blast Radius = 0`)** | Đã loại bỏ toggle `overlay_idle_dim` thừa trong `FEAT_SPEC_FLOATING_PET.md:20, 25`; tự làm mờ sau `10s` (`alpha = 0.65f`) là hành vi mặc định cố định. |
| **Overlay** | `OverlayWidgetService.kt:92-357, 360-700`<br>*(Thêm mới ở B4A)*: `OverlayEdgeSnap.kt`, `AladFloatingPet.kt` | **Ghi duy nhất (Single-Writer)** cho `overlay_dock_side`, `overlay_dock_y_fraction` + Đọc `DubbingSessionRepository` & `UserPreferencesRepository` | Thay `FloatingControllerCapsule` (`360-604`) bằng **Cáo chibi pixel `16×16`** (`56×56dp`) + **Quick Action Pill** 4 nút (`>= 48×48dp`, tự thành lưới `2×2` nếu chiều rộng `< 320dp`). Thêm cửa sổ vòng tròn hủy `×` (`56×56dp`, `FLAG_NOT_TOUCHABLE`) khi kéo và hạ `FloatingCinemaSubtitles` (`607-700`) xuống `alpha = 0.25f`. |
| **Session, Motion & Data** | `DubbingSessionRepository.kt:35-49, 64-73, 142-144`<br>`Motion.kt:48-105, 247-250`<br>`AppConstants.kt`, `UserPreferencesRepository.kt:128` | **SSOT** | Đọc `isDubbingRunning`, `audioAmplitude` (ngưỡng `Speaking >= 0.15f`), `isDubbingMuted`, `isSubtitleOverlayVisible`. Bổ sung token `AladMotion` trượt hút cạnh `<= 260ms` và khóa DataStore `overlay_dock_side` / `overlay_dock_y_fraction`. |

### 1.2. 5 bẫy code cũ bắt buộc khóa khi sang Bước 4A

1. **Neo cứng góc trên-trái, chưa tính `WindowInsets` & `systemGestureExclusionRects` (`OverlayWidgetService.kt:156-158, 184-188`)**:
   - **Bẫy**: Code cũ đặt chết `x = 24, y = 220`, không trừ tai thỏ/thanh trạng thái/thanh điều hướng, không lưu vị trí và dễ đụng cử chỉ vuốt Back cạnh Android 10+.
   - **Khóa thiết kế**: Tính vùng an toàn `SafeArea` từ `WindowManager.currentWindowMetrics.windowInsets` (API `>= 30`; fallback `resources.displayMetrics` + `status_bar_height`/`navigation_bar_height` trên API `29`) cộng margin `8dp`. Gắn `View.setSystemGestureExclusionRects(listOf(Rect(0, 0, view.width, view.height)))` trong `doOnLayout`/`onGloballyPositioned` **chỉ khi pet đang thu gọn `56×56dp` và đậu cạnh** (trả về `emptyList()` khi mở Quick Action Pill hoặc đang kéo để không vượt trần `200dp`/cạnh của Android 10+).
2. **Ngược chiều kéo tay, nhảy tọa độ khi đổi `Gravity`, và rung/lệch `VelocityTracker` trên cửa sổ nổi (`OverlayWidgetService.kt:184-187`)**:
   - **Bẫy**: (a) Khi neo `Gravity.RIGHT`, `params.x` tính từ mép phải nên đổi `gravity` sang `Gravity.LEFT` mà không quy đổi `params.x` sẽ làm pet nhảy tức thì sang mép đối diện; (b) Dùng `detectDragGestures` local `dragAmount` trong cửa sổ `WindowManager` đang di chuyển mỗi frame sẽ gây rung giật và làm sai vận tốc `VelocityTracker`.
   - **Khóa thiết kế**:
     - **Kéo thả & vận tốc theo tọa độ màn hình (`rawX`/`rawY`)**: Đọc `MotionEvent.rawX`/`rawY` (qua `View.setOnTouchListener` hoặc `pointerInteropFilter`) cho cả dịch chuyển `(x, y)` lẫn `android.view.VelocityTracker` (ngưỡng vẩy `450f * density` px/s), tuyệt đối không dùng local `dragAmount` của cửa sổ đang dịch chuyển.
     - **Quy đổi tọa độ nguyên tử khi đổi `Gravity`**: Tại `onDragStart`, nếu đang neo `Gravity.RIGHT`, quy đổi nguyên tử `params.x = containerWidthPx - viewWidthPx - params.x` cùng lúc đổi sang `Gravity.TOP or Gravity.LEFT` trong **1 lệnh `updateViewLayout`** (0 nhảy vị trí). Sau khi trượt `EdgeSnap` xong, khóa nguyên tử `params.gravity = Gravity.TOP or (if (dockSide == "right") Gravity.RIGHT else Gravity.LEFT)` với `params.x = safeEdgeInsetPx` để khi tap mở rộng, Quick Action Pill luôn bung hướng **vào trong** màn hình *(dùng `LEFT`/`RIGHT` vật lý để không bị lật ngược ở locale RTL)*.
3. **Tắt màn hình mà animation/timer vẫn chạy ngầm & lỗi `unregisterReceiver` khi thoát sớm (`OverlayWidgetService.kt:92-357`, `Motion.kt:45, 248`)**:
   - **Bẫy**: `LifecycleService` không tự xuống `ON_STOP` khi khóa màn hình khiến `rememberMotionPolicy()` chạy loop ngầm; ngoài ra nếu `onCreate()` return sớm khi thiếu quyền Overlay hoặc lỗi `addView`, gọi `unregisterReceiver` ở `onDestroy()` sẽ crash `IllegalArgumentException`.
   - **Khóa thiết kế**: Khởi tạo `isScreenInteractiveState = MutableStateFlow(powerManager.isInteractive)` trong `onCreate()`, đăng ký `BroadcastReceiver` cho `ACTION_SCREEN_OFF` / `ACTION_SCREEN_ON` qua `ContextCompat.registerReceiver(..., ContextCompat.RECEIVER_NOT_EXPORTED)` sau khi `addView` thành công, giữ cờ `isScreenReceiverRegistered = true` và chỉ gọi `unregisterReceiver` trong `onDestroy()` khi cờ này là `true`. Override `onConfigurationChanged` để tính lại `(x, y)` từ `(dockSide, dockYFraction)` khi xoay màn hình.
4. **View thứ 3 (vòng hủy `×` `56×56dp`), hit-test tọa độ màn hình & làm mờ phụ đề (`OverlayWidgetService.kt:100-114, 214-236, 342-356`)**:
   - **Bẫy**: Quên `FLAG_NOT_TOUCHABLE` trên vòng hủy `×` sẽ chặn cảm ứng; ngược lại vì có `FLAG_NOT_TOUCHABLE`, vòng hủy không tự nhận touch event.
   - **Khóa thiết kế**: `dismissTargetComposeView` có kích thước **`56×56dp`** ở giữa đáy màn hình, cờ cứng `FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE`, mặc định `View.GONE`, chỉ `VISIBLE` khi `isDraggingState.value == true` và gỡ sạch trong `onDestroy()`. Hit-test thả vào vùng hủy tại `onDragEnd` so sánh `(rawX, rawY)` với hình chữ nhật màn hình của `dismissTargetComposeView` lấy từ `getLocationOnScreen()`. Truyền `isPetDragging` sang `FloatingCinemaSubtitles` để hạ `alpha = 0.25f` lúc kéo và trả `1.0f` khi thả.
5. **Nhảy vị trí lúc mới bật (DataStore load race) & Race condition với `snapJob` (`OverlayWidgetService.kt:241-254, 322-356`)**:
   - **Bẫy**: (a) Nếu gắn `controllerComposeView` ở trạng thái `VISIBLE` với mặc định `("right", 0.62f)` trước khi DataStore trả vị trí đã lưu, pet sẽ nhảy vị trí ở frame sau; (b) `snapJob` chạy sau khi đóng Service có thể gọi `updateViewLayout` lên view đã gỡ.
   - **Khóa thiết kế**: Gắn `controllerComposeView` ban đầu với `visibility = View.INVISIBLE` (hoặc đợi `preferencesRepository.snapshotFlow.first()` rồi kiểm tra `!isClosing` trước khi `addView`), đặt đúng tọa độ đã lưu rồi mới bật `View.VISIBLE` (0 nhảy vị trí, 0 crash). Mọi `requestCloseController()`, `onDragStart()`, `onConfigurationChanged()`, `onDestroy()` đều gọi `snapJob?.cancel()` ngay đầu hàm và mọi `updateViewLayout` đều kiểm tra `isControllerViewAttached && !isClosing`.

---

## 2. Sơ đồ luồng trạng thái (Mermaid)

Sơ đồ phủ đủ 4 nhánh bắt buộc: **Idle**, **LIVE (Zero-Interruption)**, **Persistence & Upgrade**, và **Error & Permission** (đồ thị liên thông duy nhất, không dùng `<br/>`).

```mermaid
flowchart TD
    %% --- NHÁNH 1: PERSISTENCE, PERMISSION & UPGRADE ---
    A["Bật OverlayWidgetService từ MainScreen"] --> B{"Có quyền SYSTEM_ALERT_WINDOW?"}
    B -- "Không" --> C["isWidgetActive = false -> stopSelf() (0 crash, không unregisterReceiver)"]
    B -- "Có" --> D["Đọc DataStore alad_settings qua UserPreferencesRepository.snapshotFlow"]
    D --> E1{"File hỏng (CorruptionException)?"}
    E1 -- "Có" --> F1["ReplaceFileCorruptionHandler -> emptyPreferences()"]
    E1 -- "Không" --> E2{"Lỗi đọc I/O (IOException)?"}
    E2 -- "Có" --> F2["safeData.catch IOException -> emit emptyPreferences()"]
    E2 -- "Không" --> G["Đọc overlay_dock_side và overlay_dock_y_fraction"]
    F1 --> G
    F2 --> G
    G --> H["Chuẩn hóa: side hợp lệ, y.isFinite() -> coerceIn(0f, 1f)"]
    H --> I{"APK cũ thiếu khóa hoặc gặp NaN / Infinity?"}
    I -- "Có" --> J["Fallback an toàn: side = right, yFraction = 0.62f (không ghi đè)"]
    I -- "Không" --> K["Đặt tọa độ SafeArea (WindowMetrics + 8dp) rồi hiện Pet 56x56dp (0 nhảy vị trí)"]
    J --> K

    %% --- NHÁNH 2: IDLE vs NHÁNH 3: LIVE (ZERO-INTERRUPTION) ---
    K --> L{"isDubbingRunning (DubbingSessionRepository)?"}
    L -- "Idle (false)" --> M["Biểu cảm Idle; bắt đầu đếm idleDimJob 10s"]
    M --> N{"Không chạm quá 10s?"}
    N -- "Có" --> O["Hạ alpha = 0.65f và dừng loop animation"]
    N -- "Không (có chạm / kéo)" --> P["Sáng alpha = 1.0f và reset timer 10s"]
    L -- "LIVE (true)" --> Q["Sáng alpha = 1.0f, hủy idleDimJob"]
    Q --> R{"Trạng thái âm thanh LIVE?"}
    R -- "isDubbingMuted == true" --> S1["Biểu cảm Muted"]
    R -- "audioAmplitude >= 0.15f" --> S2["Biểu cảm Speaking (dừng loop nếu reducedMotion)"]
    R -- "Còn lại" --> S3["Biểu cảm Listening / Live"]

    %% --- TƯƠNG TÁC TAP & DRAG (ZERO-INTERRUPTION) ---
    P --> T["Tap Pet hoặc TalkBack customActions"]
    S1 --> T
    S2 --> T
    S3 --> T
    T --> U{"Chiều rộng khả dụng < 320dp?"}
    U -- "Có" --> V1["Mở Quick Action Pill lưới 2x2 vào trong (nút >= 48dp, bỏ exclusionRects)"]
    U -- "Không" --> V2["Mở Quick Action Pill ngang 4 nút vào trong (nút >= 48dp, bỏ exclusionRects)"]
    V1 --> W["Thực hiện Start/Stop, Mute, Subtitles, Close (không drop WS) -> thu gọn 56x56dp"]
    V2 --> W

    P --> X["Bắt đầu kéo Pet theo rawX/rawY (quy đổi nguyên tử RIGHT -> LEFT)"]
    Q --> X
    X --> Y["Thu gọn Pill, hiện vòng hủy X 56x56dp (FLAG_NOT_TOUCHABLE), hạ Subtitles alpha = 0.25f"]
    Y --> Z["Thả tay (onDragEnd): VelocityTracker từ rawX/rawY (>= 450f * density)"]
    Z --> AA{"(rawX, rawY) nằm trong getLocationOnScreen() của vòng hủy X?"}
    AA -- "Có" --> AB["Gắn FLAG_NOT_TOUCHABLE ngay, hủy snapJob -> stopSelf() (WS vẫn giữ nếu LIVE)"]
    AA -- "Không" --> AC["Trượt EdgeSnap <= 260ms (0ms nếu reducedMotion) + lưu DataStore 1 lần"]
    AC --> AD["Khóa nguyên tử Gravity cạnh đích, gắn lại exclusionRects, trả Subtitles alpha = 1.0f"]

    %% --- NHÁNH 4: SCREEN OFF, SCREEN ON & ROTATION (LIÊN THÔNG TỪ K) ---
    K -- "Sự kiện ACTION_SCREEN_OFF" --> AF["Dừng toàn bộ animation và idleDimJob (0 hao pin)"]
    AF -- "Sự kiện ACTION_SCREEN_ON" --> L
    K -- "Sự kiện onConfigurationChanged (xoay màn hình)" --> AJ["Hủy snapJob, tính lại SafeArea từ (dockSide, dockYFraction) hiện tại"]
    AJ --> L
```

---

## 3. Bảng sở hữu Concurrency & Quyền ghi duy nhất (Single-Writer Ownership)

| Thành phần / Tác vụ | Luồng / Dispatcher | Quyền sở hữu (Owner) | Quy tắc đồng bộ & chống xung đột |
| :--- | :--- | :--- | :--- |
| **Ghi vị trí đậu (`overlay_dock_side`, `overlay_dock_y_fraction`)** | `lifecycleScope` (`Main.immediate`) -> `UserPreferencesRepository.updateOverlayDock(side, yFraction)` -> `DataStore.edit` (`Dispatchers.IO`) | **Single-Writer**: chỉ `OverlayWidgetService` ghi **đúng 1 lần** tại `onDragEnd` (khi không thả vào vùng hủy `×`) hoặc khi TalkBack kích hoạt `customAction` đổi cạnh. **Cấm ghi từng frame khi đang kéo.** | Ghi cả cặp `(side, yFraction)` trong **1 transaction `store.edit {}` nguyên tử**; kiểm tra `yFraction.isFinite()` và `coerceIn(0f, 1f)` trước khi ghi. Thả vào vòng hủy `×` không ghi DataStore. |
| **Đọc DataStore (`UserPreferencesRepository.snapshotFlow` — bọc `DataStore.data`)** | `Dispatchers.IO` -> `Main` (1 collector duy nhất trong `onCreate()`) | `OverlayWidgetService` (`LifecycleService`) | **Chống Duplicate Start & Nhảy vị trí khởi tạo**: Collector chỉ tạo **1 lần duy nhất trong `onCreate()`** (không đặt trong `onStartCommand()`). Emission đầu tiên đặt tọa độ đã lưu rồi mới chuyển `controllerComposeView` từ `View.INVISIBLE` -> `View.VISIBLE` (kèm guard `!isClosing`). Sau khi khởi tạo xong, vị trí runtime do `dockState` giữ; các emission tiếp theo từ cài đặt khác (đổi theme/model) không được kéo pet nhảy về vị trí cũ. |
| **Kéo thả theo `rawX`/`rawY`, `snapJob` & `idleDimJob`** | `Main` (`View.setOnTouchListener` / `pointerInteropFilter` + `lifecycleScope`) | `OverlayWidgetService` | - Mọi dịch chuyển khi kéo và `android.view.VelocityTracker` dùng `MotionEvent.rawX`/`rawY` (tọa độ màn hình cố định, không jitter).<br>- `snapJob`: trượt `<= 260ms` (`0ms` nếu `reducedMotion`); mọi `onDragStart`, `onConfigurationChanged`, `requestCloseController` đều `snapJob?.cancel()` trước.<br>- `idleDimJob`: chỉ chạy khi `!isDubbingRunning && !isDragging && !isMenuExpanded && isScreenInteractive`; hủy ngay khi vào LIVE, khi chạm/kéo, hoặc `ACTION_SCREEN_OFF`. |
| **An toàn chạm Android 12+ (`FLAG_NOT_TOUCHABLE` & `exclusionRects`)** | `Main` (`WindowManager.updateViewLayout` & `doOnLayout`) | `OverlayWidgetService` | - Cửa sổ pet mặc định luôn `WRAP_CONTENT` sát `56×56dp`.<br>- Vòng hủy `×` (`56×56dp`) luôn cố định `FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE`; hit-test bằng `getLocationOnScreen()` với `(rawX, rawY)` lúc `onDragEnd`.<br>- `systemGestureExclusionRects` chỉ bật khi pet thu gọn `56×56dp` và đậu cạnh; đặt `emptyList()` khi mở Quick Action Pill hoặc đang kéo.<br>- Gắn `FLAG_NOT_TOUCHABLE` ngay khi bắt đầu đóng pet và khi ẩn phụ đề. |
| **Dọn dẹp vòng đời (`onDestroy`)** | `Main` | `OverlayWidgetService.onDestroy()` | Đặt `isClosing = true`; hủy tường minh `snapJob`, `idleDimJob`, `subtitleHideJob`, `controllerCloseJob`; chỉ gọi `unregisterReceiver(screenStateReceiver)` khi `isScreenReceiverRegistered == true`; gỡ đủ **3 view** (`controllerComposeView`, `subtitleComposeView`, `dismissTargetComposeView`) nếu đang attached; `isWidgetActive.value = false`; `viewModelStoreOwner.viewModelStore.clear()`. |
| **Chu kỳ `Start -> Stop -> Start` & Zero-Interruption khi LIVE** | Độc lập với `AudioDubbingForegroundService` | `DubbingSessionRepository` (chỉ đọc) + `StartCoordinator` | Tap mở/đóng Quick Action Pill, kéo thả pet, trượt hút cạnh, hay thả pet vào vòng hủy `×` để đóng `OverlayWidgetService` **tuyệt đối không** dừng `AudioDubbingForegroundService` hay ngắt WebSocket đang chạy (chỉ nút `Stop` trong Quick Action Pill mới gọi `StartCoordinator.stopDubbingServiceSafely`). |

---

## 4. Hợp đồng State 4 tầng Android (Khớp 100% `FEAT_SPEC_FLOATING_PET.md`)

| Tầng State | Thành phần / Tệp | Kiểu dữ liệu, Hằng số & Khóa chính xác | Giá trị mặc định & Miền hợp lệ | Quy tắc Fallback & Bất biến (Invariants) |
| :--- | :--- | :--- | :--- | :--- |
| **Tầng 1: Persistent (DataStore `"alad_settings"`)** | `UserPreferencesRepository.kt` | - `stringPreferencesKey("overlay_dock_side")`<br>- `floatPreferencesKey("overlay_dock_y_fraction")` | - `overlay_dock_side`: mặc định `"right"`; hợp lệ: `"left"`, `"right"`<br>- `overlay_dock_y_fraction`: mặc định `0.62f`; hợp lệ: `0.0f..1.0f` | - Thiếu khóa (APK cũ), `null`, chuỗi lạ -> `"right"`.<br>- Thiếu khóa, `!isFinite()` (`NaN`, `±Infinity`) -> `0.62f`; giá trị hữu hạn ngoài biên -> `coerceIn(0f, 1f)`.<br>- `CorruptionException` -> `ReplaceFileCorruptionHandler`; `IOException` -> `safeData.catch`. **Không ghi đè ngược khi đọc.** |
| **Tầng 2: Process-wide / Repository & Constants** | `AppConstants.kt`<br>`UserPreferencesRepository.kt`<br>`DubbingSessionRepository.kt` | Hằng số mới trong `AppConstants`:<br>- `OVERLAY_DOCK_LEFT = "left"`, `OVERLAY_DOCK_RIGHT = "right"`<br>- `DEFAULT_OVERLAY_DOCK_SIDE = "right"`, `DEFAULT_OVERLAY_DOCK_Y_FRACTION = 0.62f`<br>Hàm chuẩn hóa:<br>- `resolveOverlayDockSide(raw: String?): String`<br>- `resolveOverlayDockYFraction(raw: Float?): Float`<br>Repository:<br>- `UserPreferencesSnapshot` bổ sung `overlayDockSide`, `overlayDockYFraction`<br>- `suspend fun updateOverlayDock(side: String, yFraction: Float)` (1 `store.edit` nguyên tử) | Đọc `DubbingSessionRepository` (RAM-only):<br>- `isDubbingRunning: StateFlow<Boolean>`<br>- `audioAmplitude: StateFlow<Float>` (`0f..1f`)<br>- `isDubbingMuted: StateFlow<Boolean>`<br>- `isSubtitleOverlayVisible: StateFlow<Boolean>` | - `OverlayWidgetService.isWidgetActive: MutableStateFlow<Boolean>` giữ nguyên làm cầu nối trạng thái duy nhất cho `MainScreen`.<br>- `Blast Radius = 0` với `AudioCaptureManager`, Dual Audio Mixer, `AudioDubbingForegroundService`, WebSocket, `AndroidManifest.xml`, `SettingsScreen`. |
| **Tầng 3: Service & Pure Helper State** | `OverlayWidgetService.kt`<br>`OverlayEdgeSnap.kt` *(mới)* | Trong `OverlayWidgetService`:<br>- `dockSideState: MutableStateFlow<String>`<br>- `dockYFractionState: MutableStateFlow<Float>`<br>- `isMenuExpandedState: MutableStateFlow<Boolean>`<br>- `isDraggingState: MutableStateFlow<Boolean>`<br>- `isIdleDimmedState: MutableStateFlow<Boolean>`<br>- `isScreenInteractiveState: MutableStateFlow<Boolean>`<br>Trong `OverlayEdgeSnap.kt` (thuần Kotlin, dễ unit test):<br>- `SafeAreaBounds(left, top, right, bottom)`<br>- `SnapTarget(side, xPx, yPx, yFraction)`<br>- `computeSnapTarget(currentX, currentY, velocityXPxPerSec, density, bounds, petSizePx)` | - Ngưỡng vẩy ngang: `FLING_VELOCITY_DP_PER_SEC = 450f` (`thresholdPx = 450f * density`).<br>- Margin vùng an toàn: `8dp`.<br>- Thời gian tự làm mờ khi rảnh: `IDLE_DIM_AFTER_MS = 10_000L` (`alpha = 0.65f`).<br>- Làm mờ phụ đề khi kéo: `SUBTITLE_DRAG_ALPHA = 0.25f`. | - `OverlayEdgeSnap` không phụ thuộc Android View/Context -> unit test chạy 100% trên JVM.<br>- Mọi phép chia chiều cao safeArea đều chặn mẫu số `<= 0` (trả `0.62f` an toàn, không bao giờ sinh `NaN`/`Infinity`).<br>- Khi đang kéo, tọa độ quy đổi nguyên tử sang `Gravity.TOP or Gravity.LEFT` và kéo theo `rawX`/`rawY`; khi đậu cạnh, khóa nguyên tử `Gravity.TOP or LEFT/RIGHT` để Quick Action Pill bung vào trong. |
| **Tầng 4: Ephemeral UI & Motion** | `AladFloatingPet.kt` *(mới)*<br>`OverlayWidgetService.kt`<br>`Motion.kt` | - Enum nội bộ `PetExpression`: `IDLE`, `LISTENING`, `SPEAKING` (`audioAmplitude >= 0.15f`), `MUTED`, `DRAGGING`<br>- `AladMotion.DURATION_EDGE_SNAP_MS = 260` (`<= 260ms`, `0ms` nếu `reducedMotion`)<br>- `AladFloatingPet`: vẽ **Cáo chibi pixel `16×16`** trên Compose `Canvas` (`56×56dp`), dùng `MaterialTheme.colorScheme` + `LocalEditorialColors.current` (`liveEmerald`, `dangerStopCta`). | - Nút thu gọn: `56×56dp` (vùng chạm `>= 48×48dp`).<br>- Quick Action Pill: 4 nút (`Start/Stop`, `Mute`, `Subtitles`, `Close`), mỗi nút `>= 48×48dp` đủ `contentDescription`/`stateDescription`; tự chuyển lưới `2×2` nếu chiều rộng khả dụng `< 320dp`.<br>- Vòng hủy `×`: **`56×56dp`** giữa đáy màn hình (`FLAG_NOT_TOUCHABLE`). | - TalkBack `customActions` bắt buộc trên pet: (1) Mở/đóng menu điều khiển, (2) Chuyển cạnh Trái/Phải (tự ghi DataStore 1 lần), (3) Đóng linh vật nổi.<br>- Mọi vòng lặp animation (nhịp thở/nói) gác bằng `AladMotion.shouldRunLoop(isActive, motionPolicy) && isScreenInteractive && !isIdleDimmed`.<br>- `systemGestureExclusionRects` chỉ bật ở trạng thái thu gọn `56×56dp` khi đậu cạnh (`emptyList()` khi mở Pill hoặc đang kéo). |

---

## 5. Danh mục kiểm thử tối thiểu khóa cho Bước 4A/4B & Bước 5

1. **Unit Tests (JVM — Bước 4A)**:
   - `AppConstantsTest`: kiểm chứng `resolveOverlayDockSide` (`"left"`, `"right"`, `null`, `"center"` -> `"right"`) và `resolveOverlayDockYFraction` (`0.5f`, `-1f -> 0f`, `2f -> 1f`, `Float.NaN -> 0.62f`, `Float.POSITIVE_INFINITY -> 0.62f`).
   - `OverlayEdgeSnapTest`: kiểm chứng hút về cạnh gần nhất khi thả chậm, hút theo hướng vẩy khi `|vx| >= 450f * density`, giữ đúng giới hạn `SafeAreaBounds` + margin `8dp`, và không sinh `NaN` khi `bounds.height <= petSizePx`.
2. **Runtime & UI Verification (Thiết bị / AVD — Bước 4B & Bước 5)**:
   - Kéo Cáo pixel từ cạnh phải sang giữa (xác nhận không nhảy tọa độ lúc chạm, không rung giật) rồi thả / vẩy ngang -> trượt mượt `<= 260ms` (`0ms` khi bật Remove animations), tắt/bật lại overlay không nhảy vị trí và xoay màn hình giữ nguyên cạnh + tỷ lệ chiều cao.
   - Tap Cáo ở cả cạnh trái và cạnh phải -> Quick Action Pill mở hướng vào trong màn hình (chuyển `2×2` ở chiều rộng `< 320dp`); tap thao tác trong lúc LIVE không làm đứt WebSocket (`adb logcat`).
   - Kéo Cáo xuống vòng hủy `×` (`56×56dp`) -> phụ đề mờ còn `0.25f` lúc kéo; thả vào `×` -> đóng overlay (`isWidgetActive = false`), chạm ứng dụng bên dưới mượt không bị chặn.
   - Đứng yên Idle quá `10s` -> hạ `alpha = 0.65f`; tắt/bật màn hình -> dừng hoàn toàn loop/timer khi tắt và khôi phục khi bật.
