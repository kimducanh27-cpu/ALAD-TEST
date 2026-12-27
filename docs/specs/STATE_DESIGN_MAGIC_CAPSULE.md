# STATE_DESIGN_MAGIC_CAPSULE — Thiết kế Luồng Trạng thái, Concurrency & Hợp đồng State (ALAD-Mobile)

- **Tính năng**: Lượt 3 — Magic Capsule (`docs/specs/FEAT_SPEC_MAGIC_CAPSULE.md`, Loại B: Android Notification / Foreground Service nhẹ + DataStore)
- **Kho mã nguồn**: `.` (nhánh `feat/editorial-quiet-ink-ui`, Kotlin / Jetpack Compose BOM `2024.02.00` / Material 3, `minSdk = 29`, `compileSdk = 34`, `targetSdk = 34`)
- **Phạm vi Bước 2**: Chỉ chốt thiết kế luồng trạng thái, concurrency và hợp đồng state làm chuẩn triển khai cho Bước 4A/4B. **Không sửa mã Kotlin/XML ở bước này.**

---

## 1. Bảng điểm chạm (Entry Points) & Khóa 6 bẫy code cũ

### 1.1. Điểm chạm thật trên các bề mặt

| Bề mặt / Lớp | Tệp & dòng thật đã kiểm chứng | Quyền (Đọc / Ghi) | Vai trò với Magic Capsule |
| :--- | :--- | :--- | :--- |
| **ForegroundService & Notification** | `AudioDubbingForegroundService.kt:55-63, 120-125, 164-315, 327-441, 444-499, 646-669, 763-865`<br>`StartCoordinator.kt:66-76`<br>`AndroidManifest.xml:5-11`<br>*(Thêm mới ở B4A)*: `LiveCapsuleManager.kt`, `HyperOsFocusAdapter.kt` | **Chỉ đọc `live_capsule_enabled`** + Đảo `DubbingSessionRepository.isDubbingMuted` (RAM-only) + Xuất thông báo `NOTIFICATION_ID = 101` | Thêm quyền `<uses-permission android:name="android.permission.POST_PROMOTED_NOTIFICATIONS" />` trong `AndroidManifest.xml`. Duy trì song song 2 kênh (`alad_dubbing_channel` và `alad_live_capsule` im lặng), thêm `ACTION_TOGGLE_MUTE` (`requestCode = 2`), giữ `sessionStartTimeMs`, gộp nhịp `600ms`, nghe `ACTION_SCREEN_OFF`/`ACTION_SCREEN_ON`/`ACTION_USER_PRESENT` cho HyperOS Focus. |
| **SettingsScreen** | `SettingsViewModel.kt`, `SettingsScreen.kt`<br>`UserPreferencesRepository.kt` | **Ghi duy nhất (Single-Writer UI)** cho `live_capsule_enabled` + Gọi `invalidateFocusCache()` khi `ON_RESUME` | Thêm công tắc bật/tắt **Viên thuốc trực tiếp (Magic Capsule)** + nút mở trang cấp quyền `"android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS"` (ẩn nếu `resolveActivity == null`, bọc `ActivityNotFoundException` rơi về cài đặt kênh/app). Dùng `DisposableEffect(lifecycleOwner)` + `LifecycleEventObserver` (tương thích 100% Compose BOM `2024.02.00`). |
| **MainScreen & Overlay** | `DubbingSessionRepository.kt:71-72, 193-199` *(không sửa UI)* | **Không chạm (`Blast Radius = 0`)** | Đã cùng đọc `DubbingSessionRepository.isDubbingMuted`; bấm nút **Tắt tiếng** trên viên thuốc sẽ tự đồng bộ trạng thái loa lên cả `MainScreen` và `OverlayWidgetService`. |

### 1.2. 6 bẫy code cũ bắt buộc khóa khi sang Bước 4A

1. **`NotificationCompat.Builder`, lỗi `setSilent(true)` & đổi kênh trên `NOTIFICATION_ID = 101` (`AudioDubbingForegroundService.kt:55, 815-864`)**:
   - **Bẫy**: (a) `android.app.Notification.Builder` **không có** hàm công khai `.setSilent(true)` (chỉ có trên `NotificationCompat.Builder`), gọi trực tiếp sẽ lỗi biên dịch trên `compileSdk = 34`; (b) Đổi `channelId` giữa `alad_dubbing_channel` và `alad_live_capsule` trên FGS đang chạy chỉ bằng `notify(101)` có thể khiến một số ROM OEM không cập nhật trạng thái thăng hạng chip.
   - **Khóa thiết kế**: Dựng thông báo trực tiếp bằng `android.app.Notification.Builder(ctx, channelId)` trong `LiveCapsuleManager`, tạo trước cả 2 kênh (`alad_dubbing_channel` `IMPORTANCE_LOW` và `alad_live_capsule` `IMPORTANCE_DEFAULT` tắt tiếng ở tầng kênh: `setSound(null, null)`, `enableVibration(false)`, `enableLights(false)`, `setShowBadge(false)` + trên builder chỉ gọi `.setOnlyAlertOnce(true)`, **không gọi `.setSilent(true)`**). Theo dõi `lastPostedChannelId`: mỗi khi **đổi `channelId`** phải gọi `startForeground(101, notification, serviceType)` (chỉ gọi `notify(101, notification)` khi giữ nguyên kênh). Bọc mọi reflection `Build.VERSION.SDK_INT >= 36` (`canPostPromotedNotifications`, `setShortCriticalText`, `hasPromotableCharacteristics`) trong `runCatching`.
2. **Thiếu `ACTION_TOGGLE_MUTE` & bẫy `latestDeliveredStartId` (`AudioDubbingForegroundService.kt:110-114, 164-173, 302-312, 646-669`)**:
   - **Bẫy**: `PendingIntent.getForegroundService` cho nút Tắt tiếng dễ gây `ForegroundServiceDidNotStartInTimeException` nếu phiên vừa tắt; ngoài ra nếu `latestDeliveredStartId` không cập nhật `maxOf(latestDeliveredStartId, startId)` trên mọi `onStartCommand`, `stopSelfResult()` sau này có thể trả `false` gây rò rỉ Service.
   - **Khóa thiết kế**: `ACTION_TOGGLE_MUTE` bắt buộc dùng `PendingIntent.getService(this, REQUEST_CODE_TOGGLE_MUTE = 2, explicitIntent, FLAG_IMMUTABLE or FLAG_UPDATE_CURRENT)`. Đầu `onStartCommand` luôn cập nhật `latestDeliveredStartId = maxOf(latestDeliveredStartId, startId)`. Trong `when (intent.action)`: nếu `!isStartPendingOrActiveOnMain && !DubbingSessionRepository.isDubbingRunning.value` thì gọi `stopSelfResult(latestDeliveredStartId)` rồi trả `START_NOT_STICKY`; nếu đang chạy thì chỉ đảo `DubbingSessionRepository.toggleDubbingMute()`, gọi `liveCapsuleManager.update(..., immediate = true)` và trả `START_NOT_STICKY` (giữ nguyên `activeSessionStartId` và `sessionStartTimeMs`).
3. **Thiếu `sessionStartTimeMs`, thiếu bộ gộp nhịp `600ms` & race `Mutex` + `trailingJob` (`AudioDubbingForegroundService.kt:431-438, 448, 496-498, 802-813`)**:
   - **Bẫy**: Gọi thẳng `notify(101, ...)` khi burst trạng thái dễ bị rate-limit; tạo lại timestamp sẽ reset đồng hồ `00:00`; và nếu `trailingJob` vừa hết `delay` đang chờ vào `mutex.withLock` trong lúc `immediate = true` hủy nó, nó vẫn có thể chạy dữ liệu cũ nếu không kiểm tra lại bên trong lock.
   - **Khóa thiết kế**: Gán `sessionStartTimeMs = System.currentTimeMillis()` **đúng 1 lần** khi phiên mới bắt đầu trong `ACTION_START` (không reset khi duplicate `ACTION_START`, `ACTION_TOGGLE_MUTE`, hot-toggle `live_capsule_enabled`, hay đổi `app_locale`). Mọi cập nhật đi qua `LiveCapsuleManager.update(state, immediate)` dùng `Mutex`: burst tự động áp dụng **leading + trailing coalesce `MIN_GAP_MS = 600L`** kèm `CapsuleRenderKey`; tương tác tức thì dùng `immediate = true`. Bên trong `mutex.withLock`, `trailingJob` bắt buộc gọi `ensureActive()`, kiểm tra lại `sessionGeneration` + `isSessionAlive && !isDestroyed`, và đọc bản `pendingState` mới nhất thay vì tham số cũ.
4. **Hồi sinh thông báo ("Zombie Notification") sau `ACTION_STOP` / `onDestroy()` (`AudioDubbingForegroundService.kt:302-305, 657, 763-796`)**:
   - **Bẫy**: Job chờ trailing `600ms` hoặc truy vấn `HyperOsFocusAdapter.canShowFocus` trên `Dispatchers.IO` hoàn tất muộn sau `stopForeground(STOP_FOREGROUND_REMOVE)` sẽ làm thông báo bật lại dù dịch vụ đã dừng.
   - **Khóa thiết kế**: Dùng `sessionGeneration: AtomicLong` (tăng khi bắt đầu phiên mới và khi dừng/hủy) + gọi đồng bộ `liveCapsuleManager.cancelSession(newGeneration)` tại `ACTION_STOP`, `requestServiceStop` và `onDestroy()`. Trước mọi lệnh `startForeground`/`notify(101)`, kiểm tra nguyên tử `capturedGeneration == sessionGeneration.get() && isSessionAlive && !isDestroyed`.
5. **Độ trễ khóa màn hình (`ACTION_SCREEN_OFF` vs `isKeyguardLocked`) & cờ `BroadcastReceiver` trên Android 14 (`AudioDubbingForegroundService.kt:120-162, 763-796`)**:
   - **Bẫy**: (a) Ngay lúc `ACTION_SCREEN_OFF` vừa bắn, `KeyguardManager.isKeyguardLocked` có thể vẫn là `false` trong vài giây (lock timeout / chế độ Swipe), vô tình để lộ `miui.focus.actions`; (b) Dùng `RECEIVER_NOT_EXPORTED` cho protected system broadcast trên một số ROM Android 14 có thể làm rơi `ACTION_USER_PRESENT`.
   - **Khóa thiết kế**: Đăng ký động `BroadcastReceiver` cho bộ lọc hệ thống (`ACTION_SCREEN_OFF`, `ACTION_SCREEN_ON`, `ACTION_USER_PRESENT`) với `ContextCompat.RECEIVER_EXPORTED` (protected system broadcasts không thể bị app thường giả mạo) kèm cờ `isLockReceiverRegistered`, gỡ an toàn trong `onDestroy()`. Định nghĩa chặt `isLocked = isScreenOff || keyguardManager.isKeyguardLocked`: gán `isScreenOff = true` khi `ACTION_SCREEN_OFF`, xóa `isScreenOff = false` khi `ACTION_USER_PRESENT` (hoặc `ACTION_SCREEN_ON` khi `!keyguardManager.isKeyguardLocked`).
6. **Chưa nối ngược `isDubbingMuted` & `liveCapsuleEnabledFlow` trong `startSettingsObservers()` (`AudioDubbingForegroundService.kt:336-343, 430-438`)**:
   - **Bẫy**: Bấm Tắt tiếng từ `MainScreen`/`Overlay` hay gạt công tắc `live_capsule_enabled` trong `SettingsScreen` chưa cập nhật nóng viên thuốc.
   - **Khóa thiết kế**: Bổ sung 2 collector trong `startSettingsObservers()`: (a) `DubbingSessionRepository.isDubbingMuted` đổi -> `liveCapsuleManager.update(..., immediate = true)` (`CapsuleRenderKey` chặn double-notify nếu xuất phát từ `ACTION_TOGGLE_MUTE`), (b) `preferencesRepository.liveCapsuleEnabledFlow.distinctUntilChanged()` đổi -> hủy job chờ và cập nhật nóng (gọi `startForeground(101, ...)` khi đổi kênh), giữ nguyên `sessionStartTimeMs`, không restart FGS hay WebSocket.

---

## 2. Sơ đồ luồng trạng thái (Mermaid)

Sơ đồ phủ đủ 4 nhánh bắt buộc: **Idle**, **LIVE (Zero-Interruption)**, **Persistence & Upgrade**, và **Error & Permission** (đồ thị liên thông duy nhất, không dùng `<br/>`).

```mermaid
flowchart TD
    %% --- NHÁNH 1: PERSISTENCE & UPGRADE ---
    A["Khởi động phiên lồng tiếng (ACTION_START)"] --> B["Main Thread: gán sessionStartTimeMs, tăng sessionGeneration"]
    B --> C["startForeground(101, fastFallback) trên alad_dubbing_channel (0 ANR)"]
    C --> D["Dispatchers.IO: đọc DataStore alad_settings (live_capsule_enabled)"]
    D --> E1{"File hỏng (CorruptionException) hoặc IOException?"}
    E1 -- "Có" --> F1["Fallback emptyPreferences() -> live_capsule_enabled = true"]
    E1 -- "Không" --> E2{"APK cũ thiếu khóa live_capsule_enabled?"}
    E2 -- "Có" --> F1
    E2 -- "Không" --> G{"live_capsule_enabled == true?"}
    F1 --> G

    %% --- PHÂN NHÁNH NỀN TẢNG & QUYỀN ---
    G -- "Không (tắt)" --> H["Kênh alad_dubbing_channel chuẩn (bỏ toàn bộ extra thăng hạng)"]
    G -- "Có (bật)" --> I{"SDK_INT >= 36 và canPostPromotedNotifications()?"}
    I -- "Có (Android 16+)" --> J["Kênh alad_live_capsule (DEFAULT im lặng) + android.requestPromotedOngoing + shortCriticalText <= 6"]
    I -- "Không (API 29..35 hoặc chưa cấp quyền)" --> K["Dispatchers.IO: HyperOsFocusAdapter.canShowFocus (cache 60s, catch Throwable)"]
    K -- "canShowFocus == true" --> L["Kênh alad_live_capsule + 3 extra miui.focus (param <= 3072B, pics, actions nếu !isLocked)"]
    K -- "false / lỗi / ROM thường" --> H

    %% --- NHÁNH 2: LIVE ZERO-INTERRUPTION & THROTTLE ---
    H --> M["LiveCapsuleManager (Mutex): kiểm tra CapsuleRenderKey và sessionGeneration"]
    J --> M
    L --> M
    M --> N{"immediate == true (Mute / Lock-Unlock / Hot-toggle)?"}
    N -- "Có" --> O["Hủy trailingJob -> đổi kênh dùng startForeground(101), cùng kênh dùng notify(101)"]
    N -- "Không (burst ConnectionState)" --> P{"elapsed >= 600ms?"}
    P -- "Có (Leading)" --> O
    P -- "Không (Trailing)" --> Q["Lên lịch 1 trailingJob đợi phần còn lại của 600ms"]
    Q --> R{"Trong Mutex: ensureActive() + sessionGeneration khớp + đọc pendingState mới nhất?"}
    R -- "Có" --> O
    R -- "Không (đã dừng / đã hủy)" --> S["Bỏ qua notify (0 zombie notification)"]

    %% --- TƯƠNG TÁC TRONG PHIÊN LIVE ---
    O -- "Tap Tắt tiếng trên viên thuốc (ACTION_TOGGLE_MUTE)" --> T["Đảo DubbingSessionRepository.isDubbingMuted -> LIVE / MUTE + đổi icon (0 drop WS)"]
    T --> M
    O -- "Gạt công tắc trong SettingsScreen (Single-Writer)" --> U["DataStore.edit(live_capsule_enabled) -> liveCapsuleEnabledFlow"]
    U --> G
    O -- "ACTION_SCREEN_OFF / ACTION_SCREEN_ON / ACTION_USER_PRESENT" --> V["Cập nhật isLocked = isScreenOff || isKeyguardLocked (ẩn/hiện actions)"]
    V --> M

    %% --- NHÁNH 3: IDLE / DỪNG PHIÊN & MỞ QUYỀN ---
    O -- "ACTION_STOP hoặc onDestroy()" --> W["Tăng sessionGeneration, hủy trailingJob, gỡ Receiver, stopForeground(REMOVE)"]
    W --> X["Trạng thái Idle (không còn thông báo 101)"]
    X -- "ACTION_TOGGLE_MUTE đến trễ khi đã Idle" --> Y["stopSelfResult(latestDeliveredStartId) ngay, không bật FGS (0 crash)"]
    X -- "Mở quyền từ SettingsScreen (EXTRA_APP_PACKAGE)" --> Z{"resolveActivity tồn tại?"}
    O -- "Mở quyền từ SettingsScreen khi đang LIVE" --> Z
    Z -- "Có" --> ZA["Mở APP_NOTIFICATION_PROMOTION_SETTINGS (catch ActivityNotFound -> kênh/app)"]
    Z -- "Không" --> ZB["Ẩn nút cấp quyền promotion; dùng cài đặt thông báo thường"]
```

---

## 3. Bảng sở hữu Concurrency & Quyền ghi duy nhất (Single-Writer Ownership)

| Thành phần / Tác vụ | Luồng / Dispatcher | Quyền sở hữu (Owner) | Quy tắc đồng bộ & chống xung đột |
| :--- | :--- | :--- | :--- |
| **Ghi `live_capsule_enabled`** | `viewModelScope` (`Main.immediate`) -> `UserPreferencesRepository.updateLiveCapsuleEnabled(Boolean)` -> `DataStore.edit` (`Dispatchers.IO`) | **Single-Writer UI**: chỉ `SettingsViewModel` ghi. `AudioDubbingForegroundService`, `MainScreen`, `OverlayWidgetService` **cấm ghi**. | `DataStore.edit {}` tuần tự, nguyên tử. `AudioDubbingForegroundService` chỉ đọc qua `liveCapsuleEnabledFlow.distinctUntilChanged()` trong `startSettingsObservers()`. |
| **Đảo trạng thái Tắt tiếng (`ACTION_TOGGLE_MUTE`)** | `Main` (`onStartCommand`) -> `DubbingSessionRepository.toggleDubbingMute()` (RAM `MutableStateFlow`) | `DubbingSessionRepository` (cùng 1 nguồn với `MainScreen` & `OverlayWidgetService`) | Không ghi DataStore khi bấm nút trên viên thuốc. Cập nhật `latestDeliveredStartId = maxOf(latestDeliveredStartId, startId)`, giữ nguyên `activeSessionStartId` và `sessionStartTimeMs`. Nếu phiên không chạy -> `stopSelfResult(latestDeliveredStartId)` ngay. |
| **Khởi động `startForeground` không ANR & Đổi kênh an toàn** | `Main` (đồng bộ) -> nâng cấp nền trên `serviceScope` (`Dispatchers.IO`) | `AudioDubbingForegroundService` | `ACTION_START` gọi `startForeground(101, fastFallback, serviceType)` ngay trên Main bằng kênh `alad_dubbing_channel` (0 I/O, 0 reflection). Sau đó `loadStartConfig()` đọc DataStore + `HyperOsFocusAdapter.canShowFocus` trên `Dispatchers.IO`. Khi `channelId` thay đổi (`alad_dubbing_channel` <-> `alad_live_capsule`), gọi `startForeground(101, upgraded, serviceType)`; khi giữ nguyên kênh thì gọi `notify(101, upgraded)`. |
| **Điều tiết cập nhật `LiveCapsuleManager` (`600ms` + `RenderKey` + `Mutex`)** | Đồng bộ hóa bằng `Mutex` trên `serviceScope` | `LiveCapsuleManager` (thuộc sở hữu `AudioDubbingForegroundService`) | **Leading + Trailing coalesce `MIN_GAP_MS = 600L`**: không rớt trạng thái cuối của burst; `immediate = true` bỏ qua nhịp chờ cho `ACTION_TOGGLE_MUTE`, khóa/mở máy, hot-toggle `live_capsule_enabled`. Trong `mutex.withLock`, `trailingJob` bắt buộc gọi `ensureActive()`, kiểm tra lại `sessionGeneration` và đọc `pendingState` mới nhất. |
| **Truy vấn & Cache `HyperOsFocusAdapter`** | Bắt buộc chạy trên `Dispatchers.IO` (cấm gọi trên Main) | `HyperOsFocusAdapter` | Kiểm tra `notification_focus_protocol >= 1` và `ContentResolver.call("content://miui.statusbar.notification.public", "canShowFocus", ...)` bọc `catch (Throwable)`. Cache `CHECK_TTL_MS = 60_000L` theo `SystemClock.elapsedRealtime()` (cache `false` khi lỗi). `SettingsScreen` dùng `DisposableEffect(lifecycleOwner)` + `LifecycleEventObserver` (`ON_RESUME`) gọi `invalidateFocusCache()`. |
| **Khóa/mở máy & Chống Zombie Notification (`ACTION_STOP` / `onDestroy`)** | `Main` + `AtomicLong` (`sessionGeneration`) | `AudioDubbingForegroundService` | Đăng ký `lockStateReceiver` (`ACTION_SCREEN_OFF`, `ACTION_SCREEN_ON`, `ACTION_USER_PRESENT`) với `ContextCompat.RECEIVER_EXPORTED` + cờ `isLockReceiverRegistered`. Tính `isLocked = isScreenOff || keyguardManager.isKeyguardLocked`. Khi `ACTION_STOP` / `requestServiceStop` / `onDestroy()`: tăng `sessionGeneration`, gọi `liveCapsuleManager.cancelPending()`, hủy `settingsObservationRef`, gỡ receiver nếu `isLockReceiverRegistered == true`, gọi `stopForeground(STOP_FOREGROUND_REMOVE)`. |
| **Chu kỳ `Start -> Stop -> Start` & `Duplicate Start` (Zero-Interruption)** | `Main` (`onStartCommand`) + `SessionCommandActor` | `AudioDubbingForegroundService` | - `Duplicate Start`: giữ nguyên `sessionStartTimeMs` và `sessionGeneration`, không reset đồng hồ `00:00`.<br>- `Start -> Stop -> Start`: phiên mới tăng `sessionGeneration`, cấp `sessionStartTimeMs` mới, hủy sạch `trailingJob` cũ.<br>- **Zero-Interruption**: đổi `live_capsule_enabled`, bấm `ACTION_TOGGLE_MUTE`, hay khóa/mở máy tuyệt đối không restart FGS hay ngắt WebSocket. |

---

## 4. Hợp đồng State 4 tầng Android (Khớp 100% `FEAT_SPEC_MAGIC_CAPSULE.md`)

| Tầng State | Thành phần / Tệp | Kiểu dữ liệu, Hằng số & Khóa chính xác | Giá trị mặc định & Miền hợp lệ | Quy tắc Fallback & Bất biến (Invariants) |
| :--- | :--- | :--- | :--- | :--- |
| **Tầng 1: Persistent (DataStore `"alad_settings"`)** | `UserPreferencesRepository.kt` | - `booleanPreferencesKey("live_capsule_enabled")` | - Mặc định: `true`<br>- Miền hợp lệ: `true`, `false` | - APK cũ thiếu khóa / `CorruptionException` / `IOException` -> fallback `true` (tự rơi về `alad_dubbing_channel` nếu máy không hỗ trợ viên thuốc, 0 crash). **Không ghi đè ngược khi đọc.** |
| **Tầng 2: Process-wide / Manifest, Constants & Repository** | `AndroidManifest.xml`<br>`AppConstants.kt`<br>`UserPreferencesRepository.kt`<br>`DubbingSessionRepository.kt`<br>`HyperOsFocusAdapter.kt` | Quyền Manifest:<br>- `android.permission.POST_PROMOTED_NOTIFICATIONS`<br>Hằng số trong `AppConstants`:<br>- `CHANNEL_ID_DUBBING = "alad_dubbing_channel"`<br>- `CHANNEL_ID_LIVE_CAPSULE = "alad_live_capsule"`<br>- `LIVE_CAPSULE_MIN_GAP_MS = 600L`<br>- `HYPEROS_PARAM_MAX_BYTES = 3072`<br>- `LIVE_CAPSULE_ISLAND_CHARS = 6`<br>- `HYPEROS_FOCUS_CHECK_TTL_MS = 60_000L`<br>- `EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"`<br>- `ACTION_PROMOTION_SETTINGS = "android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS"`<br>- `EXTRA_MIUI_FOCUS_PARAM = "miui.focus.param"`, `EXTRA_MIUI_FOCUS_PICS = "miui.focus.pics"`, `EXTRA_MIUI_FOCUS_ACTIONS = "miui.focus.actions"`<br>Repository:<br>- `UserPreferencesSnapshot.liveCapsuleEnabled: Boolean = true`<br>- `liveCapsuleEnabledFlow`, `updateLiveCapsuleEnabled(Boolean)` | `PendingIntent` request codes tách biệt:<br>- `REQUEST_CODE_CONTENT = 0`<br>- `REQUEST_CODE_STOP = 1`<br>- `REQUEST_CODE_TOGGLE_MUTE = 2`<br>Mọi `PendingIntent` dùng `FLAG_IMMUTABLE or FLAG_UPDATE_CURRENT` + explicit `Intent`. | - `HyperOsFocusAdapter` cache `canShowFocus` `60_000L` ms theo monotonic clock, có `invalidateFocusCache()`.<br>- `Blast Radius = 0` với `AudioCaptureManager`, Dual Audio Mixer, `MediaProjection`, `ALADWebSocketManager`, `GeminiProtocol`, `OverlayWidgetService`. |
| **Tầng 3: Service & Manager State** | `AudioDubbingForegroundService.kt`<br>`LiveCapsuleManager.kt` *(mới)*<br>`HyperOsFocusAdapter.kt` *(mới)* | Trong `AudioDubbingForegroundService`:<br>- `ACTION_TOGGLE_MUTE = "ACTION_TOGGLE_MUTE"`<br>- `@Volatile sessionStartTimeMs: Long`<br>- `sessionGeneration: AtomicLong`<br>- `isLockReceiverRegistered: Boolean`, `isScreenOff: Boolean`, `lastPostedChannelId: String?`<br>Trong `LiveCapsuleManager`:<br>- `CapsuleState(connectionState, isMuted, liveCapsuleEnabled, isLocked, appLocale, sessionStartTimeMs, sessionGeneration)`<br>- `CapsuleRenderKey(...)` (không chứa timestamp biến thiên) | **6 điều kiện thăng hạng Android 16 bắt buộc**:<br>1. `setOngoing(true)`<br>2. `contentTitle` không rỗng<br>3. **Cấm** `setColorized(true)`<br>4. **Cấm** `customContentView` (`RemoteViews`)<br>5. **Cấm** `setGroupSummary(true)`<br>6. Style chuẩn (`Standard` / `BigTextStyle`)<br>- `shortCriticalText <= 6` ký tự (`LIVE` / `MUTE` / `...`), `setWhen(sessionStartTimeMs).setShowWhen(true).setUsesChronometer(true)`, `setOnlyAlertOnce(true)` (không dùng `setSilent(true)` trên `Notification.Builder`). | - `VISIBILITY_PRIVATE` + `setPublicVersion(...)` tối giản (tên app + `LIVE`/`MUTE`), **tuyệt đối không** đưa nội dung phụ đề vào thông báo hay `miui.focus.param`.<br>- HyperOS JSON `{"param_v2": ...}` `<= 3072` bytes UTF-8 (`protocol` `1..3`, `business = "alad_live"`, `updatable = true`, `enableFloat = false`, `param_island` cắt an toàn `<= 6` ký tự); khi `isLocked == true` bỏ `miui.focus.actions` và `param_v2.actions`.<br>- Trên `compileSdk = 34`, kiểm tra `Build.VERSION.SDK_INT >= 36` và bọc mọi reflection (`canPostPromotedNotifications`, `setShortCriticalText`, `hasPromotableCharacteristics`) trong `runCatching`. |
| **Tầng 4: Settings UI & Resources** | `SettingsViewModel.kt`<br>`SettingsScreen.kt`<br>`res/drawable/ic_stat_live_capsule.xml`<br>`res/drawable/ic_stat_live_capsule_muted.xml` | - `SettingsUiState`: bổ sung `liveCapsuleEnabled: Boolean`, `canOpenPromotionSettings: Boolean` (`resolveActivity(pm) != null`).<br>- `SettingsScreen`: công tắc `live_capsule_enabled` + nút mở quyền truyền `Settings.EXTRA_APP_PACKAGE = context.packageName` (bọc `ActivityNotFoundException` rơi về kênh/app) + `DisposableEffect(lifecycleOwner)` (`ON_RESUME`) gọi `HyperOsFocusAdapter.invalidateFocusCache()`. | - Icon vector đơn sắc riêng: `ic_stat_live_capsule` (`LIVE`) và `ic_stat_live_capsule_muted` (`MUTE`) để nhận diện rõ ngay cả khi chip ẩn chữ. | - Tôn trọng quyền thông báo của người dùng (không tự bật lại hay spam nhắc quyền).<br>- **`ESCALATE` (không tự sửa)**: `app/src/main/res/values-fa/strings.xml`. |

---

## 5. Danh mục kiểm thử tối thiểu khóa cho Bước 4A/4B & Bước 5

1. **Unit Tests (JVM — Bước 4A)**:
   - `LiveCapsuleManagerTest`: kiểm chứng leading + trailing coalesce `600ms` (không rớt trạng thái cuối của burst), `immediate = true` bỏ qua nhịp chờ, `ensureActive()` + `pendingState` mới nhất trong `Mutex`, `CapsuleRenderKey` chặn notify trùng lặp, `sessionGeneration` chặn zombie notification sau `cancelPending()`, `shortCriticalText <= 6` ký tự, fallback an toàn trên API `< 36`.
   - `HyperOsFocusAdapterTest`: kiểm chứng JSON `{"param_v2": ...}` `<= 3072` bytes UTF-8, cắt nhãn `param_island <= 6` ký tự theo từ, gắn đủ 3 extra (`param`/`pics`/`actions`), ẩn `actions` khi `isLocked == true`, không chứa văn bản phụ đề, và TTL cache `60s` + `invalidateFocusCache()`.
   - `UserPreferencesRepositoryTest`: kiểm chứng fallback thiếu khóa `live_capsule_enabled` -> `true`.
2. **Runtime & UI Verification (Thiết bị / AVD — Bước 4B & Bước 5)**:
   - Bật phiên lồng tiếng khi `live_capsule_enabled = true`: xác nhận `startForeground(101)` chạy ngay không ANR, sau đó nâng cấp lên kênh `alad_live_capsule` (im lặng, gọi `startForeground(101)` khi đổi kênh, có đồng hồ đếm giờ và 2 nút `Tắt tiếng` / `Dừng`).
   - Bấm **Tắt tiếng** trên thông báo/viên thuốc: xác nhận đảo `isDubbingMuted` đồng bộ với `MainScreen` + `Overlay`, đổi chữ `LIVE` ↔ `MUTE` và đổi icon ngay, không reset đồng hồ `00:00` và không ngắt WebSocket (`adb logcat`).
   - Bật/tắt công tắc `live_capsule_enabled` giữa phiên: xác nhận đổi nóng giữa 2 kênh, giữ `sessionStartTimeMs`, không restart FGS.
   - Bấm **Dừng** ngay sau burst cập nhật: xác nhận `adb logcat` không có lệnh `notify(101)` hồi sinh sau `stopForeground(STOP_FOREGROUND_REMOVE)`.
   - Chạy trên Android 10–15 (API 29–35): xác nhận rơi về `alad_dubbing_channel` chuẩn, 0 crash `NoSuchMethodError` / `ActivityNotFoundException` / `SecurityException`.
