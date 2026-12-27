# ALAD-Mobile (`v1.3.0`)

Ứng dụng Android lồng tiếng âm thanh trực tiếp bằng AI (**AI Live Audio Dubbing**), xây dựng bằng Kotlin, Jetpack Compose (BOM `2024.02.00`) và Material 3. Phiên bản `v1.3.0` áp dụng giao diện **Smooth Pastel UI** (Clean-Room, hỗ trợ Light pastel & Dark slate-navy, API `29–34`).

- **Kho mã nguồn:** `https://github.com/kimducanh27-cpu/ALAD-TEST`
- **Phiên bản:** `v1.3.0` (`versionCode = 5`, `minSdk = 29`, `compileSdk = 34`, `targetSdk = 34`)
- **Giấy phép:** [MIT License](LICENSE) · Ghi công & phụ thuộc: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)

## Tính năng chính

- **Smooth Pastel UI (Light & Dark):** bảng màu pastel tương phản chuẩn (`>= 4.5:1`), bo góc mềm `20–28dp`, nút pill `999dp`, viền hairline nhẹ tương thích đồng đều Android 10–14 (không phụ thuộc blur `RenderEffect` vốn chỉ có từ API 31+).
- **Chuyển động lò xo mượt (`Motion.kt`):** phản hồi chạm ngắt được giữa chừng, hỗ trợ chế độ *Calm* không nảy và tôn trọng `AnimatorDurationScale` của hệ thống.
- **Lồng tiếng & phụ đề trực tiếp:** thu âm thanh hệ thống qua `MediaProjection` + `ForegroundService`, kết nối WebSocket với Gemini Live và hiển thị phụ đề song song.
- **Dual Audio Mixer:** chỉnh riêng âm lượng và tắt/bật tiếng cho giọng AI lồng tiếng và âm thanh gốc.
- **Floating Pet & Quick Action Pill:** widget nổi kéo/thả linh hoạt, double-tap tạm dừng/tiếp tục và bung menu thao tác nhanh không làm nhảy bố cục.
- **Magic Capsule:** thanh trạng thái thu gọn cho phiên lồng tiếng đang hoạt động.
- **Khử nhiễu tại thiết bị:** tích hợp `sherpa-onnx` (`2.0.4`, GTCRN 16 kHz mono).
- **Cấu hình cá nhân hóa:** lưu tùy chọn bằng DataStore, hỗ trợ ngôn ngữ `en`/`vi` (`199` chuỗi) cùng bộ chủ đề/accent có sẵn.

## Ảnh chụp giao diện (AVD — Smooth Pastel UI)

| Màn hình chính | Cài đặt | Bảng chọn ngôn ngữ | Floating Pet |
| :---: | :---: | :---: | :---: |
| <img src="docs/screenshots/main.png" width="210" alt="Màn hình chính Smooth Pastel UI" /> | <img src="docs/screenshots/settings.png" width="210" alt="Màn hình cài đặt Smooth Pastel UI" /> | <img src="docs/screenshots/language-sheet.png" width="210" alt="Bảng chọn ngôn ngữ" /> | <img src="docs/screenshots/floating-pet.png" width="210" alt="Floating Pet mở rộng" /> |

## Yêu cầu & cách build từ mã nguồn

- **Môi trường:** JDK 17, Android SDK (`compileSdk = 34`, `minSdk = 29`, `targetSdk = 34`).
- **Tạo cấu hình SDK cục bộ:** sao chép `local.properties.example` thành `local.properties` và điền `sdk.dir` (không commit `local.properties`).
- **Lưu ý lần build đầu (cần Internet):** Gradle tự tải `sherpa-onnx-static-link-onnxruntime-2.0.4.aar` về `$GRADLE_USER_HOME/caches/alad-sherpa-onnx` và kiểm tra mã băm SHA-256.
- **Chạy test, build Debug APK & lint:**

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug
```

- **Tự nạp API key:** kho mã nguồn **không** chứa API key. Mở app -> **Cài đặt (Settings)** -> nhập **Gemini API Key** của riêng bạn.
- **Ký bản Release (cục bộ):** nếu có keystore riêng, truyền `ALAD_STORE_PASSWORD`, `ALAD_KEY_ALIAS` và `ALAD_KEY_PASSWORD` qua Gradle property hoặc biến môi trường (tuyệt đối không ghi cứng vào mã nguồn).

## Tài liệu liên quan

- [CHANGELOG.md](CHANGELOG.md) — lịch sử thay đổi phiên bản `v1.3.0`.
- [DOCS_ARCHITECTURE.md](DOCS_ARCHITECTURE.md) — kiến trúc tổng quan.
- [`docs/specs/`](docs/specs/) — đặc tả Floating Pet, Magic Capsule và Theme Cards.
- [LICENSE](LICENSE) & [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) — bản quyền MIT (giữ nguyên notice gốc) và thư viện bên thứ ba.

## Giấy phép & ghi công

Phát hành theo [MIT License](LICENSE). Dự án kế thừa từ mã nguồn mở ALAD-Mobile (chi tiết tác giả gốc và phụ thuộc xem tại [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)).

---

## English Summary

**ALAD-Mobile (`v1.3.0`)** is a native Android app (Kotlin, Jetpack Compose BOM `2024.02.00`, Material 3, API `29–34`) for real-time AI audio dubbing and live subtitles. This build introduces the clean-room **Smooth Pastel UI** (Light pastel & Dark slate-navy with hairline borders working across API 29–34), interruptible spring motion with a *Calm* mode, Dual Audio Mixer, draggable Floating Pet, Magic Capsule, and on-device `sherpa-onnx` (`2.0.4`) speech enhancement. No API key is bundled — enter your own Gemini API key in **Settings**. Build with JDK 17 after copying `local.properties.example` to `local.properties` (Internet is required on the first build to download and SHA-256-verify the `sherpa-onnx` AAR). Licensed under the [MIT License](LICENSE); see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for upstream and dependency attributions.
