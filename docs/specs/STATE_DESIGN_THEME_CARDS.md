# STATE_DESIGN_THEME_CARDS — Thiết kế Luồng Trạng thái, Concurrency & Hợp đồng State (ALAD-Mobile)

- **Tính năng**: Lượt 1 — Theme Cards (`docs/specs/FEAT_SPEC_THEME_CARDS.md`, Loại A: Thuần UI + DataStore nhẹ)
- **Kho mã nguồn**: `.` (nhánh `feat/editorial-quiet-ink-ui`, Kotlin / Jetpack Compose BOM `2024.02.00` / Material 3, `minSdk = 29`, `compileSdk = 34`, `targetSdk = 34`)
- **Phạm vi Bước 2**: Chỉ chốt thiết kế trạng thái, concurrency và hợp đồng state làm chuẩn triển khai cho Bước 4A/4B. **Không sửa mã Kotlin/XML ở bước này.**

---

## 1. Bảng điểm chạm (Entry Points) & Khóa bẫy code cũ

### 1.1. Điểm chạm thật trên 3 bề mặt + lớp dùng chung

| Bề mặt / Lớp | Tệp & dòng thật đã kiểm chứng | Quyền (Đọc / Ghi) | Vai trò với Theme Cards |
| :--- | :--- | :--- | :--- |
| **SettingsScreen** | `SettingsViewModel.kt:42-43, 108-112`<br>`SettingsScreen.kt:219, 301, 350-391, 438, 513, 628, 724, 851, 902, 1226-1252` | **Ghi duy nhất (Single-Writer UI)** + Đọc | Thay `Switch` đơn (`350-391`) thành 3 Theme Cards (`dark`/`light`/`system`), 5 Accent Palettes (`+ dynamic` ẩn trên API `< 31`) và 3 Icon Style cards (`tonal`/`outlined`/`minimal`). 6 mục `CardHeaderRow` (`1226-1252`) đọc `LocalIconStyle`. |
| **MainScreen** | `MainActivity.kt:122, 136`<br>`MainScreen.kt:810-824, 1543-1645` | **Chỉ đọc (Read-Only)** | `MainActivity` đọc 1 luồng appearance rút gọn từ `snapshotFlow` và truyền `(themeMode, accentPalette, iconStyle)` vào `ALADTheme`. `MainScreen` tiêu thụ `MaterialTheme.colorScheme` và `LocalIconStyle` tại các nút `EditorialIconAction` và CTA chính. |
| **Overlay** | `OverlayWidgetService.kt:103-104, 136-145, 301-313, 342-356, 434-489` | **Chỉ đọc (Read-Only)** | `OverlayLocalizedThemeHost` (`301-313`) bọc `ALADTheme` quanh `FloatingControllerCapsule` và `SubtitleOverlay`. Nút Play/Stop dùng `MaterialTheme.colorScheme.primary` khi Idle; giữ cố định `liveEmerald` và `dangerStopCta` khi LIVE. |
| **Config, Theme, Locale & Data** | `AppConstants.kt:36-37, 108-110`<br>`Theme.kt:133-163`<br>`LocaleHelper.kt:63-70`<br>`UserPreferencesRepository.kt:21-44, 128, 194-196, 273-276` | **Nguồn sự thật (SSOT)** | DataStore `"alad_settings"` đã có sẵn `ReplaceFileCorruptionHandler` (`22-24`) và `snapshotFlow` (`128`). `ALADTheme` giải mã `isDark`, bảng màu WCAG AA / Dynamic Color (API 31+) và cung cấp `LocalIconStyle`. |

### 1.2. 4 bẫy code cũ bắt buộc khóa khi sang Bước 4A

1. **Nhánh nhị phân `!= THEME_LIGHT` ở 3 nơi** (`AppConstants.kt:108-110`, `Theme.kt:137`, `SettingsScreen.kt:219, 301`):
   - **Bẫy**: Code hiện tại chỉ phân biệt `THEME_LIGHT` vs còn lại; khi thêm `THEME_SYSTEM = "system"`, biểu thức `!= THEME_LIGHT` sẽ ép `"system"` luôn là Dark dù hệ thống đang Light.
   - **Khóa thiết kế**: Bắt buộc dùng `when (AppConstants.resolveThemeMode(themeMode))` 3 nhánh tường minh: `THEME_DARK -> true`, `THEME_LIGHT -> false`, `THEME_SYSTEM -> systemIsDark`. Đổi `onToggleDarkTheme(Boolean)` thành `onSelectThemeMode(String)`.
2. **2 collector rời rạc & thiếu `onConfigurationChanged` trên `OverlayWidgetService`** (`OverlayWidgetService.kt:103-104, 136-145`):
   - **Bẫy**: Đang mở 2 `lifecycleScope.launch` riêng cho `themeModeFlow` và `appLocaleFlow`, không gộp `snapshotFlow`; đồng thời không override `onConfigurationChanged(newConfig)` nên không bắt được sự kiện đổi Dark/Light từ Quick Settings khi đang ở ngoài app.
   - **Khóa thiết kế**: Gộp thành **đúng 1 collector** trong `onCreate()` thu thập `preferencesRepository.snapshotFlow` (cập nhật đồng bộ `themeMode`, `accentPalette`, `iconStyle`, `appLocale`). Khởi tạo sẵn `systemNightModeMaskState` trong `onCreate()` từ `resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK` (tránh giá trị `0` / `UI_MODE_NIGHT_UNDEFINED` lúc mới bật), rồi cập nhật lại trong `override fun onConfigurationChanged(newConfig: Configuration)`.
3. **`LocaleHelper.localizedContext` làm cũ hoặc hỏng bitmask `UI_MODE_NIGHT_MASK`** (`LocaleHelper.kt:63-70`, `OverlayWidgetService.kt:301-312`):
   - **Bẫy**: `Configuration(base.resources.configuration)` trên `Service` context có thể giữ `uiMode` cũ; nếu ghi đè bằng phép `or` mà không xóa bit cũ sẽ trộn `NO | YES` thành `UI_MODE_NIGHT_UNDEFINED`.
   - **Khóa thiết kế**: Mở rộng chữ ký tương thích ngược `LocaleHelper.localizedContext(base: Context, appLocale: String, nightModeMask: Int? = null): Context`. Khi `nightModeMask != null`, bắt buộc xóa bit cũ trước khi gán: `config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightModeMask` và bọc trong `remember(appLocale, nightModeMask)` tại `OverlayLocalizedThemeHost`. Ngoài ra truyền trực tiếp `isDark` tính từ `nightModeMask` cho Overlay thay vì phụ thuộc hoàn toàn vào `isSystemInDarkTheme()` bên trong wrapped context.
4. **Nháy giao diện lúc khởi động / quay lại màn hình (`initialValue = THEME_DARK`)** (`MainActivity.kt:122`, `SettingsViewModel.kt:42-43`):
   - **Bẫy**: `SettingsViewModel` dùng `SharingStarted.WhileSubscribed(5000)` với `initialValue = THEME_DARK`, dễ phát lại mặc định nếu re-subscribe; `MainActivity` dùng `collectAsState(initial = THEME_DARK)` gây chớp 1 frame tối khi người dùng chọn Light/Accent khác.
   - **Khóa thiết kế (chọn 1 phương án duy nhất, 0 thư viện ngoài)**:
     - **`MainActivity`**: Chặn vẽ frame đầu bằng `ViewTreeObserver.OnPreDrawListener` gốc của Android trên `window.decorView.findViewById<View>(android.R.id.content)` (`return@OnPreDrawListener isAppearanceLoaded`) cho tới khi `appearanceFlow` phát snapshot đầu tiên từ DataStore (thường `< 15ms`; `safeData` đảm bảo luôn phát kể cả khi lỗi I/O nên không thể treo vô hạn) — loại bỏ hoàn toàn nháy màu và không sinh frame trắng, không cần thêm `core-splashscreen`.
     - **`SettingsViewModel`**: Hợp nhất toàn bộ cài đặt giao diện vào 1 `StateFlow<SettingsUiState>` duy nhất lấy từ `repository.snapshotFlow` với `SharingStarted.Eagerly` (giữ nóng snapshot đã đọc suốt vòng đời `SettingsViewModel`, tránh nháy khi rời màn hình > 5 giây quay lại).

---

## 2. Sơ đồ luồng trạng thái (Mermaid)

Sơ đồ phủ đủ 4 nhánh bắt buộc: **Idle**, **LIVE (Zero-Interruption)**, **Persistence & Upgrade**, và **Error & Permission**.

```mermaid
flowchart TD
    %% --- NHÁNH 1: PERSISTENCE & UPGRADE ---
    A["Khởi động App / Service"] --> B["Đọc DataStore alad_settings"]
    B --> C1{"File hỏng (CorruptionException)?"}
    C1 -- "Có" --> D1["ReplaceFileCorruptionHandler -> emptyPreferences()"]
    C1 -- "Không" --> C2{"Lỗi đọc I/O (IOException)?"}
    C2 -- "Có" --> D2["safeData.catch IOException -> emit emptyPreferences()"]
    C2 -- "Không" --> E["Đọc 3 khóa: theme_mode, accent_palette, icon_style"]
    D1 --> E
    D2 --> E
    E --> F["Chuẩn hóa qua AppConstants.resolve*()"]
    F --> G{"APK cũ thiếu khóa / chuỗi rác / emerald?"}
    G -- "Có" --> H["Fallback an toàn: dark / quiet_ink / tonal (0 crash, không ghi đè)"]
    G -- "Không" --> I{"accent_palette == dynamic và API < 31?"}
    I -- "Có" --> J["Runtime fallback -> quiet_ink (ẩn chip dynamic, không ghi đè)"]
    I -- "Không" --> K["Phát UserPreferencesSnapshot (distinctUntilChanged)"]
    H --> K
    J --> K

    %% --- PHÂN NHÁNH BỀ MẶT TIÊU THỤ ---
    K --> L["MainActivity: OnPreDraw gate -> ALADTheme + SideEffect status bar"]
    K --> M{"OverlayWidgetService đang chạy?"}
    M -- "Không (hoặc thiếu quyền Overlay)" --> N["Bỏ qua Overlay; Main và Settings vẫn đổi theme bình thường"]
    M -- "Có" --> O["OverlayLocalizedThemeHost: 1 snapshotFlow + nightModeMask"]

    %% --- NHÁNH 2: IDLE vs NHÁNH 3: LIVE (ZERO-INTERRUPTION) ---
    L --> P{"Trạng thái phiên lồng tiếng?"}
    O --> P
    P -- "Idle (chưa lồng tiếng)" --> Q["Cập nhật nóng ColorScheme + LocalIconStyle trên Main, Settings, Overlay"]
    P -- "LIVE (đang lồng tiếng)" --> R["Zero-Interruption: chỉ recompose UI"]
    R --> S["Giữ nguyên WebSocket, AudioCapture, FGS; khóa cứng liveEmerald và dangerStopCta"]

    %% --- THAO TÁC NGƯỜI DÙNG (SINGLE-WRITER) ---
    Q --> T["Người dùng tap Theme / Accent / Icon Style trong SettingsScreen"]
    S --> T
    T --> U["SettingsViewModel.update*() -> UserPreferencesRepository.store.edit (Dispatchers.IO)"]
    U --> E

    %% --- NHÁNH 4: ERROR, CONFIG CHANGE & ACCESSIBILITY ---
    V["Đổi Dark/Light hệ thống (Quick Settings) hoặc xoay/tắt màn hình"] --> W{"theme_mode == system?"}
    W -- "Không" --> X["Giữ nguyên chế độ dark/light đã khóa"]
    W -- "Có" --> Y1["MainActivity: Android recreate Activity (FGS và WebSocket vẫn sống)"]
    W -- "Có" --> Y2["Overlay: onConfigurationChanged cập nhật UI_MODE_NIGHT_MASK"]
    Y1 --> L
    Y2 --> O

    L --> Z{"Cỡ chữ hệ thống fontScale >= 1.3f (tới 200%)?"}
    Z -- "Có" --> AA["Theme Cards và Icon Style chuyển FlowRow / tối đa 2 cột, vùng chạm >= 48dp"]
    Z -- "Không" --> AB["Hiển thị hàng ngang tiêu chuẩn, vùng chạm >= 48dp"]
```

---

## 3. Bảng sở hữu Concurrency & Quyền ghi duy nhất (Single-Writer Ownership)

| Thành phần / Tác vụ | Luồng / Dispatcher | Quyền sở hữu (Owner) | Quy tắc đồng bộ & chống xung đột |
| :--- | :--- | :--- | :--- |
| **Ghi cấu hình (`theme_mode`, `accent_palette`, `icon_style`)** | `viewModelScope` (`Main.immediate`) gọi `suspend fun` -> `DataStore.edit` tự chuyển sang `Dispatchers.IO` nội bộ | **Single-Writer UI**: chỉ `SettingsViewModel` gọi `UserPreferencesRepository.update*()`. `MainActivity`, `MainScreen`, `OverlayWidgetService` **cấm ghi**. | DataStore `edit {}` thực thi tuần tự (serialized mutex + atomic rename). Tap liên tiếp nhiều thẻ trong `100ms` hội tụ về lựa chọn cuối (last-write-wins), không corrupt file. Không dùng `NonCancellable` (tác vụ ghi `< 5ms`, hủy hợp lệ nếu rời màn hình). **Cấm gọi `Activity.recreate()` hoặc restart FGS** khi đổi cài đặt giao diện. |
| **Đọc & chuẩn hóa (`snapshotFlow`)** | DataStore đọc trên `Dispatchers.IO`, xử lý `CorruptionException` qua `ReplaceFileCorruptionHandler` và `IOException` qua `safeData.catch`, map sang `UserPreferencesSnapshot` + `.distinctUntilChanged()` | `UserPreferencesRepository` (singleton trong process `com.alad.app`) | Trong `MainActivity` chỉ thu thập `.map { ThemeAppearance(it.themeMode, it.accentPalette, it.iconStyle) }.distinctUntilChanged()` (Overlay thêm `appLocale`) để tránh thay đổi cài đặt âm thanh/model làm recompose `ALADTheme`. |
| **Vòng đời `OverlayWidgetService`** | `lifecycleScope` (`Dispatchers.Main.immediate`) | `OverlayWidgetService` (`LifecycleService`) | **Chống Duplicate Start**: Collector `snapshotFlow` chỉ khởi tạo **1 lần duy nhất trong `onCreate()`** (tuyệt đối không đặt trong `onStartCommand()`). Nếu `onStartCommand()` được gọi lại khi Service đã sống, không sinh collector thứ 2. |
| **Hủy tác vụ khi đóng Overlay (`onDestroy`)** | `Main` | `OverlayWidgetService.onDestroy()` | `lifecycleScope` tự hủy `preferencesCollectorJob` khi `Lifecycle.State.DESTROYED`. Giữ nguyên hủy tường minh `subtitleHideJob?.cancel()`, `controllerCloseJob?.cancel()`, gỡ `controllerComposeView` / `subtitleComposeView` khỏi `WindowManager`, và `viewModelStoreOwner.viewModelStore.clear()` (`OverlayWidgetService.kt:342-356`). |
| **Chu kỳ `Start -> Stop -> Start` & Zero-Interruption khi LIVE** | `Main` + `IO` (Audio/WS độc lập) | `DubbingSessionRepository` & `AudioDubbingForegroundService` độc lập hoàn toàn với `UserPreferencesRepository` | Đổi theme khi LIVE chỉ recompose UI; không đụng FGS, không đóng/mở WebSocket. Khi `theme_mode == "system"` và user gạt Dark/Light trong Quick Settings: `AndroidManifest.xml` giữ nguyên (`Blast Radius = 0`), Android recreate `MainActivity` bình thường nhưng `AudioDubbingForegroundService` + WebSocket + AudioCapture sống độc lập ngoài Activity nên không gián đoạn phiên lồng tiếng. |
| **Hot Config Change & Dynamic Color trên Overlay** | `Main` (Android framework callback) | `OverlayWidgetService` | `onCreate()` khởi tạo `systemNightModeMaskState` từ `resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK`. `onConfigurationChanged(newConfig)` cập nhật mask mới vào `MutableStateFlow` mà **không** tháo/gắn lại view hay restart Service. Trên API `>= 31`, `dynamicDarkColorScheme(ctx)` / `dynamicLightColorScheme(ctx)` được key theo `remember(isDark, nightModeMask, ctx)` (ghi chú: đổi hình nền ngoài hệ thống khi không đổi `uiMode` sẽ làm mới ở lần mở lại Overlay kế tiếp). |

---

## 4. Hợp đồng State 4 tầng Android (Khớp 100% `FEAT_SPEC_THEME_CARDS.md`)

| Tầng State | Thành phần / Tệp | Kiểu dữ liệu, Hằng số & Khóa chính xác | Giá trị mặc định & Miền hợp lệ | Quy tắc Fallback & Bất biến (Invariants) |
| :--- | :--- | :--- | :--- | :--- |
| **Tầng 1: Persistent (DataStore `"alad_settings"`)** | `UserPreferencesRepository.kt` | - `stringPreferencesKey("theme_mode")`<br>- `stringPreferencesKey("accent_palette")`<br>- `stringPreferencesKey("icon_style")` | - `theme_mode`: mặc định `"dark"`; hợp lệ: `"dark"`, `"light"`, `"system"`<br>- `accent_palette`: mặc định `"quiet_ink"`; hợp lệ: `"quiet_ink"`, `"teal"`, `"cobalt"`, `"amber"`, `"plum"`, `"dynamic"`<br>- `icon_style`: mặc định `"tonal"`; hợp lệ: `"tonal"`, `"outlined"`, `"minimal"` | - Thiếu khóa (APK cũ), `null`, chuỗi rác (kể cả `"emerald"` cũ) -> fallback `"dark"` / `"quiet_ink"` / `"tonal"`, **0 crash**.<br>- **Không ghi đè ngược khi đọc (No write-back on read)**: giữ nguyên giá trị lưu trong DataStore (kể cả `"dynamic"` trên API `< 31`) cho tới khi user chủ động chọn.<br>- `CorruptionException` -> `ReplaceFileCorruptionHandler`; `IOException` -> `safeData.catch`. |
| **Tầng 2: Process-wide / Repository & Constants** | `AppConstants.kt`<br>`UserPreferencesRepository.kt` | Hằng số mới trong `AppConstants`:<br>- `THEME_DARK = "dark"`, `THEME_LIGHT = "light"`, `THEME_SYSTEM = "system"`<br>- `ACCENT_QUIET_INK = "quiet_ink"`, `ACCENT_TEAL = "teal"`, `ACCENT_COBALT = "cobalt"`, `ACCENT_AMBER = "amber"`, `ACCENT_PLUM = "plum"`, `ACCENT_DYNAMIC = "dynamic"`<br>- `ICON_STYLE_TONAL = "tonal"`, `ICON_STYLE_OUTLINED = "outlined"`, `ICON_STYLE_MINIMAL = "minimal"`<br>Hàm chuẩn hóa:<br>- `resolveThemeMode(raw: String?): String`<br>- `resolveAccentPalette(raw: String?, isDynamicSupported: Boolean): String`<br>- `resolveIconStyle(raw: String?): String` | `UserPreferencesSnapshot` bổ sung `accentPalette: String`, `iconStyle: String`.<br>Các hàm ghi `updateThemeMode`, `updateAccentPalette`, `updateIconStyle` đều sanitize qua `resolve*()` trước khi `store.edit`. | - `resolveAccentPalette("emerald", ...)` -> `"quiet_ink"`.<br>- `resolveAccentPalette("dynamic", isDynamicSupported = false)` -> `"quiet_ink"` (chỉ fallback runtime ở API `< 31`).<br>- `Blast Radius = 0` với `AndroidManifest.xml`, `AudioDubbingForegroundService`, WebSocket, quyền OS. |
| **Tầng 3: Screen / Service State** | `SettingsViewModel.kt`<br>`MainActivity.kt`<br>`OverlayWidgetService.kt` | - `SettingsViewModel`: 1 `StateFlow<SettingsUiState>` hợp nhất từ `repository.snapshotFlow` (`SharingStarted.Eagerly`), bổ sung `accentPalette: String`, `iconStyle: String`, `isDynamicColorSupported: Boolean` (`Build.VERSION.SDK_INT >= Build.VERSION_CODES.S`).<br>- `MainActivity`: thu thập 1 luồng `ThemeAppearance(themeMode, accentPalette, iconStyle)` + `OnPreDrawListener` gate.<br>- `OverlayWidgetService`: 1 `overlayPrefsState` + `systemNightModeMaskState: MutableStateFlow<Int>`. | - `SettingsScreen` ẩn hoàn toàn chip `dynamic` khi `!uiState.isDynamicColorSupported` (API `< 31`).<br>- `OverlayWidgetService` khởi tạo `systemNightModeMaskState` trong `onCreate()` từ `resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK`. | - `MainActivity` đọc trực tiếp `preferencesRepository.snapshotFlow`, tách biệt vòng đời với `SettingsViewModel`.<br>- `OverlayWidgetService` chỉ đọc, không có hàm ghi vào `UserPreferencesRepository`.<br>- `LocaleHelper.localizedContext(base, appLocale, nightModeMask: Int? = null)` bảo toàn tương thích ngược với mọi caller cũ. |
| **Tầng 4: Ephemeral UI & CompositionLocal** | `Theme.kt`<br>`Color.kt`<br>`SettingsScreen.kt`<br>`MainScreen.kt`<br>`OverlayWidgetService.kt` | - `ALADTheme(themeMode, accentPalette, iconStyle, systemDarkOverride: Boolean? = null, content)`<br>- `val LocalIconStyle = staticCompositionLocalOf { AppConstants.ICON_STYLE_TONAL }`<br>- `LocalEditorialColors` giữ **bất biến** `liveEmerald` và `dangerStopCta` (nằm ngoài `MaterialTheme.colorScheme`, không bao giờ bị `accent_palette` hay `dynamic` ghi đè). | - `isDark = when (resolveThemeMode(themeMode)) { THEME_DARK -> true; THEME_LIGHT -> false; else -> systemDarkOverride ?: isSystemInDarkTheme() }`<br>- 5 bảng màu WCAG AA khớp 100% bảng hex trong `FEAT_SPEC_THEME_CARDS.md` (`quiet_ink`, `teal`, `cobalt`, `amber`, `plum`) + `dynamicDarkColorScheme`/`dynamicLightColorScheme` khi `SDK_INT >= 31`. | - `SideEffect` cập nhật status bar bọc trong `if (!view.isInEditMode && context is Activity)` (an toàn cho Compose Preview và `OverlayWidgetService`).<br>- `LocalIconStyle` dùng `staticCompositionLocalOf` (tách khỏi state audio/WS nên recompose khi user tap là tức thì và an toàn khi LIVE); chỉ đổi nền/viền badge, **không thu nhỏ** vùng chạm tối thiểu `48×48dp`.<br>- Khi `LocalDensity.current.fontScale >= 1.3f` (tới `200%`), cụm Theme Cards và Icon Style tự chuyển `FlowRow` / tối đa 2 cột, giữ vùng chạm `>= 48×48dp`. |

---

## 5. Danh mục kiểm thử tối thiểu khóa cho Bước 4A/4B & Bước 5

1. **Unit Tests (JVM — Bước 4A)**:
   - `AppConstantsTest`: kiểm chứng `resolveThemeMode` (`"dark"`, `"light"`, `"system"`, `null`, `"invalid"`), `resolveAccentPalette` (5 palette + `"dynamic"` với `isDynamicSupported = true/false` + `"emerald"` -> `"quiet_ink"`), `resolveIconStyle` (`"tonal"`, `"outlined"`, `"minimal"`, chuỗi rác -> `"tonal"`).
   - `ThemeColorSchemeTest`: kiểm chứng 10 tổ hợp (`5 palette × Dark/Light`) khớp mã hex WCAG AA trong `FEAT_SPEC_THEME_CARDS.md`, và `liveEmerald` / `dangerStopCta` bất biến trên mọi palette.
2. **Runtime & UI Verification (Thiết bị / AVD — Bước 4B & Bước 5)**:
   - Đổi `theme_mode` (`dark` / `light` / `system`), `accent_palette` và `icon_style` khi đang **LIVE**: xác nhận `adb logcat` không có sự kiện restart `AudioDubbingForegroundService` hay reconnect WebSocket.
   - Bật `theme_mode = "system"` + bật Overlay, gạt Dark Theme trong Quick Settings Android: xác nhận cả `MainActivity` và `OverlayWidgetService` đổi màu tức thì và phiên LIVE không gián đoạn.
   - Kill & reopen app: xác nhận giữ đúng cấu hình đã chọn, không nháy sai màu lúc mở lại (`OnPreDrawListener` gate).
   - Kiểm tra A11y ở chiều rộng `360dp` với `fontScale = 1.3f` và `2.0f`: không tràn/cắt chữ, vùng chạm icon `>= 48×48dp`.
