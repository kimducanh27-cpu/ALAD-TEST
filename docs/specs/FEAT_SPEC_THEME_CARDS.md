# FEAT_SPEC_THEME_CARDS — Thẻ giao diện, Bảng màu nhấn & Kiểu biểu tượng (ALAD-Mobile)

## 1. Thông tin nguồn & Quy tắc Clean-Room
- **Repo nguồn tham khảo**: `https://github.com/ccch1mneyyy/dsh-go`
- **Commit SHA**: `2fd1604`
- **Bằng chứng mã nguồn đã đọc**: `appearance_state.dart:19-243`, `accent.dart:41-441`, `appearance_page.dart:76-758`, `tile_style_state.dart:8-65`, `tile_style_picker.dart:26-161`, `app_icon_state.dart:14-122`, `theme_packs_section.dart:60-335`, `theme_reveal.dart:13-120`.
- **Pháp lý xác minh tại `2fd1604`**:
  - `LICENSE:1-4`: `AGPL-3.0`.
  - `ASSETS.md:1-20`: Toàn bộ thương hiệu DSH Go, `brand_glyph.g.dart`, `ic_launcher_*`, mascot (`Deepy`, `pink-fish`, `whale-girl`) và `docs/assets/` giữ bản quyền riêng (All Rights Reserved), không thuộc AGPL-3.0.
- **Quy tắc Clean-Room áp dụng**: Chỉ trích xuất đặc tả hành vi đầu vào/đầu ra, ngưỡng tương phản WCAG AA (`>= 4.5:1` chữ, `>= 3:1` thành phần giao diện) và schema trạng thái. Viết mới 100% bằng Kotlin / Jetpack Compose / Material 3 cho `ALAD-Mobile`; tuyệt đối không sao chép mã Dart hay tài sản đồ họa từ `dsh-go`.

## 2. Phạm vi triển khai (In-scope vs Out-of-scope)
- **In-scope (Lượt 1 — Routing: Loại A, thuần UI + DataStore nhẹ -> Bước 2 -> 4A -> 4B -> 5 -> 6)**:
  1. **Thẻ chế độ giao diện (Theme Cards)**: Thay `Switch` đơn trong `SettingsScreen` bằng 3 thẻ xem trước mini (**Tối / Sáng / Theo hệ thống**) mô phỏng bố cục ALAD, có viền chọn rõ và tự cập nhật màu theo bảng màu nhấn đang chọn. Khi `fontScale >= 1.3f`, cụm thẻ tự chuyển sang bố cục `FlowRow` / tối đa 2 cột để không tràn hoặc cắt chữ.
  2. **Bảng màu nhấn (Accent Palettes) & Màu động**: 5 bảng màu biên soạn sẵn đạt chuẩn WCAG AA (`quiet_ink` mặc định giữ nguyên bản sắc Editorial Quiet Ink, `teal` — đổi từ `emerald` để không trùng màu trạng thái `liveEmerald`, `cobalt`, `amber`, `plum`) + tùy chọn `dynamic` dùng Material 3 gốc (`dynamicDarkColorScheme` / `dynamicLightColorScheme`, ẩn hoàn toàn khỏi UI trên Android `< 12` / API `< 31`). Giữ cố định 2 màu ngữ nghĩa trạng thái `liveEmerald` và `dangerStopCta`.
  3. **Kiểu biểu tượng (Icon Style)**: 3 kiểu hiển thị icon badge viết thuần bằng Compose (`tonal` mặc định, `outlined`, `minimal`) áp dụng cho `CardHeaderRow` trong `SettingsScreen` và các icon badge trên `MainScreen`, giữ nguyên vùng chạm `>= 48×48dp` và tự chuyển `FlowRow` / 2 cột khi `fontScale >= 1.3f`.
  4. **Đồng bộ nóng (Zero-Interruption)**: Thay đổi có hiệu lực tức thì trên cả `MainActivity` (gồm màu icon thanh trạng thái) và `OverlayWidgetService` (dùng 1 `snapshotFlow` hợp nhất + `OverlayWidgetService.onConfigurationChanged` và `LocaleHelper.localizedContext` bảo toàn `UI_MODE_NIGHT_MASK` để chế độ `"system"` đổi màu đúng trong Overlay) mà không khởi động lại Foreground Service hay ngắt WebSocket.
- **Out-of-scope (cố tình KHÔNG port từ `dsh-go`)**:
  - Nhập/xuất gói giao diện `.zip`, `ThemeStudio`, Workshop, nạp font cục bộ (`ThemePacksSection`).
  - Thanh trượt Hue chọn màu tự do & bộ tính toán OKLCH động (`CustomAccentPanel`).
  - Đổi biểu tượng app ngoài màn hình chính qua `<activity-alias>` (`AppIconPicker`) do rủi ro bị ROM Android đóng tiến trình, vi phạm Zero-Interruption.
  - Hình nền chat (`WallpaperSection`), màn hình khởi động (`LaunchScreenSection`), và hiệu ứng chụp GPU toàn màn hình `560ms` (`ThemeRevealHost`).

### Bảng mã màu WCAG AA đã kiểm chứng (Dark nền `#090A0C`/`#121315`, Light nền `#FBFBFB`/`#F4F4F6`)

| Palette | Chế độ | `primary` | `onPrimary` | `primaryContainer` | `onPrimaryContainer` | `outline` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `quiet_ink` *(mặc định)* | Dark | `#F3F3F3` | `#000000` | `#1C1D20` | `#FFFFFF` | `#6B6B72` |
| `quiet_ink` *(mặc định)* | Light | `#0B0B0D` | `#FFFFFF` | `#EEEEF0` | `#000000` | `#71717A` |
| `teal` *(đổi từ `emerald`)* | Dark | `#2DD4BF` | `#042F2E` | `#113B38` | `#CCFBF1` | `#268C82` |
| `teal` *(đổi từ `emerald`)* | Light | `#0F766E` | `#FFFFFF` | `#CCFBF1` | `#115E59` | `#0D9488` |
| `cobalt` | Dark | `#60A5FA` | `#0B1F3A` | `#172E54` | `#DBEAFE` | `#4B83CC` |
| `cobalt` | Light | `#1D4ED8` | `#FFFFFF` | `#DBEAFE` | `#1E3A8A` | `#2563EB` |
| `amber` | Dark | `#FBBF24` | `#2B1803` | `#422808` | `#FEF3C7` | `#C28A1A` |
| `amber` | Light | `#9A5B00` | `#FFFFFF` | `#FEF3C7` | `#6B3D00` | `#B4690E` |
| `plum` | Dark | `#C084FC` | `#230D38` | `#361A54` | `#F3E8FF` | `#9663CC` |
| `plum` | Light | `#7E22CE` | `#FFFFFF` | `#F3E8FF` | `#581C87` | `#9333EA` |

## 3. Lớp kỹ thuật `ALAD-Mobile` bị ảnh hưởng
- **Config & Theme**: `core/config/AppConstants.kt`, `ui/theme/Color.kt`, `ui/theme/Theme.kt` (bổ sung `THEME_SYSTEM`, bảng màu 5 palette + `dynamic` API 31+, `LocalIconStyle`).
- **Locale & Service Config**: `core/locale/LocaleHelper.kt` (giữ nguyên `Configuration.uiMode` / `UI_MODE_NIGHT_MASK` khi tạo `localizedContext`), `core/service/OverlayWidgetService.kt` (thêm `onConfigurationChanged` cập nhật dark/light hệ thống + gom quan sát `themeMode`/`accentPalette`/`iconStyle` qua 1 `snapshotFlow`).
- **DataStore & ViewModel**: `data/repository/UserPreferencesRepository.kt`, `presentation/settings/SettingsViewModel.kt`.
- **UI**: `presentation/settings/SettingsScreen.kt` (dùng `FlowRow` / 2 cột khi `fontScale >= 1.3f`), `presentation/main/MainScreen.kt` (áp dụng `LocalIconStyle` cho các icon badge), `MainActivity.kt`, `res/values/strings.xml`, `res/values-vi/strings.xml`.
- **ESCALATE (không tự sửa)**: `app/src/main/res/values-fa/strings.xml` (tài nguyên legacy).
- **Không bị ảnh hưởng (Blast Radius = 0)**: AudioCapture, Dual Audio Mixer, WebSocket / Gemini Live API, `AndroidManifest.xml`, quyền OS, độ trễ âm thanh và chi phí token API.

## 4. Bảng dữ liệu mới (`alad_settings` DataStore)

| Khóa DataStore | Kiểu | Giá trị mặc định | Miền hợp lệ | Fallback an toàn cho APK cũ / giá trị lạ |
| :--- | :--- | :--- | :--- | :--- |
| `theme_mode` *(mở rộng)* | `String` | `"dark"` | `"dark"`, `"light"`, `"system"` | Giá trị `null`/lạ -> `"dark"` |
| `accent_palette` *(mới)* | `String` | `"quiet_ink"` | `"quiet_ink"`, `"teal"`, `"cobalt"`, `"amber"`, `"plum"`, `"dynamic"` | Thiếu khóa / lạ (kể cả `"emerald"`) -> `"quiet_ink"`; `"dynamic"` trên API `< 31` -> fallback runtime `"quiet_ink"` |
| `icon_style` *(mới)* | `String` | `"tonal"` | `"tonal"`, `"outlined"`, `"minimal"` | Thiếu khóa / lạ -> `"tonal"` |

## 5. Tiêu chí nghiệm thu & Đối chiếu hành vi (Behavior Parity)
1. **Đổi chế độ giao diện & Đồng bộ hệ thống**: Tap thẻ `Tối` / `Sáng` / `Theo hệ thống` -> `theme_mode` lưu xuống DataStore; `MainActivity` (kể cả status bar icons) và `OverlayWidgetService` (kể cả khi đổi Dark/Light ở thanh cài đặt nhanh của Android qua `onConfigurationChanged` + `UI_MODE_NIGHT_MASK`) đổi `ColorScheme` ngay lập tức, phiên WebSocket đang chạy không bị ngắt. *(Khác `dsh-go`: dùng `isSystemInDarkTheme()` gốc của Compose + 1 `snapshotFlow`, không chụp GPU `ThemeRevealHost`.)*
2. **Đổi bảng màu nhấn & Dynamic Color**: Tap bất kỳ swatch nào trong 5 palette (`quiet_ink`, `teal`, `cobalt`, `amber`, `plum`) hoặc `Dynamic` (ẩn trên API `< 31`) -> `accent_palette` lưu xuống DataStore; màu `primary`/`onPrimary`/`primaryContainer`/`onPrimaryContainer`/`outline` cập nhật tức thì theo bảng hex WCAG AA (`>= 4.5:1` chữ, `>= 3:1` UI), còn `liveEmerald` và `dangerStopCta` giữ nguyên không đổi. *(Khác `dsh-go`: dùng 5 bảng màu tuyển chọn sẵn + Material 3 Dynamic Color thay vì thanh trượt Hue/OKLCH.)*
3. **Đổi kiểu biểu tượng & Chống tràn chữ lớn**: Tap thẻ `Tonal` / `Outlined` / `Minimal` -> `icon_style` lưu xuống DataStore; toàn bộ icon badge trên `SettingsScreen` và `MainScreen` đổi kiểu hiển thị ngay, giữ nguyên vùng chạm `>= 48×48dp`; ở chiều rộng `360dp` và `fontScale >= 1.3f` (tới `200%`), cụm thẻ tự chuyển `FlowRow`/2 cột không tràn hay cắt chữ. *(Khác `dsh-go`: áp dụng cho icon badge trong `SettingsScreen`/`MainScreen` thay vì lưới 2×2 feature tiles.)*
4. **Nâng cấp an toàn từ bản APK cũ**: Khởi chạy trên DataStore chưa có `accent_palette`/`icon_style`, hoặc chứa chuỗi rác (`"unknown"`, `"emerald"`), hoặc lưu `"dynamic"` trên Android `< 12` -> hàm `resolve*()` tự động đưa về `"dark"` / `"quiet_ink"` / `"tonal"`, 0 crash, giao diện giữ nguyên chuẩn Editorial Quiet Ink.
