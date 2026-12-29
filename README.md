# Bluetooth Remote Dialer (SimLink)

Hệ thống gồm **2 ứng dụng Android** hoạt động hoàn toàn **Offline** qua kết nối **Bluetooth Classic (RFCOMM/SPP)**, cho phép dùng một thiết bị Android (**SimLink Dialer**) để quay số, chọn SIM, điều khiển cuộc gọi/loa, mở Zalo, đồng bộ lịch sử cuộc gọi và đồng bộ clipboard tự động 2 chiều với một thiết bị Android khác có gắn SIM (**SimLink Hub**).

> Tài liệu đặc tả kỹ thuật:
> - Kiến trúc cốt lõi (v1): [technical-specification---bluetooth-remote-dialer.md](./technical-specification---bluetooth-remote-dialer.md)
> - Nâng cấp tính năng (v2.0): [upgrade-specification-v2---bluetooth-remote-dialer.md](./upgrade-specification-v2---bluetooth-remote-dialer.md)
> - Tự động Clipboard & Giao diện Material 3 (v3.0): [upgrade-specification-v3---auto-clipboard-ui-overhaul.md](./upgrade-specification-v3---auto-clipboard-ui-overhaul.md)

---

## Kiến trúc & Module

Dự án sử dụng cấu trúc Gradle multi-module:

```text
BluetoothRemoteDialer/
├── core-protocol/   # Thư viện Kotlin JVM dùng chung: UUID, NDJSON protocol, chuẩn hóa số & chống lặp clipboard
├── app-host/        # SimLink Hub - cài trên thiết bị có gắn SIM
└── app-remote/      # SimLink Dialer - cài trên thiết bị điều khiển (hỗ trợ làm Default Dialer)
```

### 1. `:core-protocol`
- **`BluetoothConstants`**: Định nghĩa SPP Service Name (`BluetoothRemoteDialerService`), UUID (`8ce255c0-200a-11e0-ac64-0800200c9a66`), chu kỳ heartbeat (`10s`), timeout (`15s`), cửa sổ khớp nguồn gọi (`15s`), và giới hạn đồng bộ.
- **`ProtocolMessages` & `ProtocolCodec`**: Giao thức **NDJSON** (mỗi gói tin là 1 dòng JSON kết thúc bằng `\n`) sử dụng `kotlinx.serialization`:
  - **SimLink Dialer → SimLink Hub**: `DIAL` (kèm `subscriptionId` tùy chọn), `END_CALL`, `SYNC_CALL_LOG`, `PING`, `OPEN_ZALO`, `SET_AUDIO_ROUTE`, `GET_SIM_LIST`
  - **SimLink Hub → SimLink Dialer**: `PONG`, `CALL_STATE`, `CALL_LOG_DATA`, `SIM_LIST`, `AUDIO_STATE`, `ERROR`
  - **Hai chiều (`↔`)**: `CLIPBOARD_SYNC`
- **`PhoneNumberNormalizer`**: Làm sạch chuỗi số (loại bỏ khoảng trắng/gạch ngang/ngoặc, giữ `+`, `*`, `#` cho số quốc tế và mã USSD) và chuẩn hóa đầu số Việt Nam (`+84` / `0084` / `84` ↔ `0`) khi đối chiếu lịch sử cuộc gọi.
- **`ClipboardSyncGuard`**: Bộ lọc chống lặp vô hạn (echo suppression trong cửa sổ `3s`) và khử trùng lặp cho tính năng đồng bộ clipboard 2 chiều.

### 2. `:app-host` — **SimLink Hub** (Thiết bị có SIM)
- **`HostBluetoothService`**: Foreground Service (`connectedDevice`) mở `BluetoothServerSocket` lắng nghe kết nối từ thiết bị điều khiển, tự động gửi `SIM_LIST` khi kết nối và tự quay lại trạng thái chờ khi mất kết nối.
- **`SimManager` & `CallController`**: Lấy danh sách SIM đang hoạt động (`SubscriptionManager`), ánh xạ `subscriptionId` sang `PhoneAccountHandle`, thực hiện cuộc gọi qua `TelecomManager.placeCall(...)` (fallback `Intent.ACTION_CALL`) theo đúng SIM được chọn, và ngắt cuộc gọi qua `TelecomManager.endCall()`.
- **`AudioRouteController`**: Điều khiển chuyển đổi nguồn âm thanh cuộc gọi (`EARPIECE` / `SPEAKER` / `BLUETOOTH`) qua `AudioManager` và phản hồi `AUDIO_STATE` về thiết bị điều khiển.
- **`ZaloLauncher`**: Chuẩn hóa số điện thoại và mở trang cá nhân Zalo (`https://zalo.me/<số>`) trên thiết bị SIM từ lệnh từ xa.
- **`CallStateMonitor`, `RemoteCallTracker` & `CallLogSyncManager`**: Theo dõi trạng thái cuộc gọi, tự đồng bộ lịch sử sau khi kết thúc cuộc gọi `1.5s`, và lưu vết các lệnh `DIAL` từ xa (`remote_call_tracker.json`, tối đa 200 bản ghi / 30 ngày) để gắn nhãn nguồn gọi:
  - `REMOTE_B`: Cuộc gọi đi do thiết bị điều khiển ra lệnh
  - `HOST_A`: Cuộc gọi đi bấm trực tiếp trên thiết bị SIM
  - `INCOMING`: Cuộc gọi đến / nhỡ / từ chối
- **`AutoClipboardManager`, `ClipboardAccessibilityService` & `ClipboardReadActivity`**: Hỗ trợ đồng bộ clipboard tự động 2 chiều (kể cả khi app chạy ngầm trên Android 10+) lẫn gửi clipboard thủ công từ Dashboard / Notification.
- **Giao diện Material 3 (Dashboard)**: Hero Status Card kèm công tắc bật/tắt dịch vụ, thông tin SIM & trạng thái đồng bộ clipboard, danh sách kiểm tra quyền thu gọn khi đã đủ quyền, và nhật ký hoạt động đóng/mở được.

### 3. `:app-remote` — **SimLink Dialer** (Thiết bị điều khiển)
- **Hỗ trợ Default Dialer**: Khai báo đầy đủ `intent-filter` (`DIAL`, `VIEW`, `CALL` với scheme `tel:`), `RemoteInCallService` (`BIND_INCALL_SERVICE`), và yêu cầu quyền qua `RoleManager.ROLE_DIALER`. Khi bấm link `tel:` hoặc gọi từ Danh bạ, cuộc gọi được chuyển qua Bluetooth sang SimLink Hub.
- **`RemoteBluetoothService` & `RemoteBluetoothManager`**: Duy trì kết nối RFCOMM ổn định, gửi `PING` mỗi `10s`, tự động kết nối lại theo backoff (`3s → 5s → 10s`), tự động đồng bộ `SYNC_CALL_LOG` và `SIM_LIST`.
- **`CallLogCacheRepository` & `ContactsLookup`**: Lưu cache lịch sử cuộc gọi cục bộ (`remote_call_log_cache.json`) để xem kể cả khi tạm mất kết nối, kết hợp tra cứu tên danh bạ (nếu được cấp `READ_CONTACTS`).
- **`AutoClipboardManager` & `ClipboardAccessibilityService`**: Tự động phát hiện thao tác sao chép và đồng bộ clipboard 2 chiều với SimLink Hub.
- **Giao diện Material 3**:
  - **Top Bar**: Status Pill hiển thị trạng thái & tên thiết bị SIM đang kết nối (chạm để chọn thiết bị / kết nối lại) và nút Cài đặt (chọn thiết bị Bluetooth, đặt Default Dialer, bật/tắt Auto Clipboard).
  - **Tab Bàn phím (Dialpad)**: Ô nhập số dùng `TextFieldValue` cho phép chỉnh sửa tại vị trí con trỏ, dán/sao chép, bật/tắt bàn phím hệ thống; thanh chọn SIM (hiển thị khi có từ 2 SIM trở lên); bàn phím số có phản hồi rung; nút **Gọi** và nút **Mở Zalo**.
  - **Tab Lịch sử (Call History)**: Bộ lọc nhanh (**Tất cả** | **Máy này gọi** | **Máy SIM gọi** | **Gọi nhỡ** | **Cuộc gọi đến**), avatar chữ cái đầu, nhãn nguồn gọi, nút mở Zalo và gọi lại một chạm.
  - **Active Call Sheet**: Hiển thị khi có cuộc gọi đang diễn ra với bộ đếm thời gian, tên SIM, nút chuyển nguồn âm thanh (Loa trong / Loa ngoài / Bluetooth) và nút kết thúc cuộc gọi.

---

## Công nghệ sử dụng

- **Ngôn ngữ**: Kotlin `2.1.20` (Java/JVM Toolchain `21`)
- **Android SDK**: `minSdk = 29` (Android 10), `targetSdk = 35` / `compileSdk = 35` (Android 15)
- **UI**: Jetpack Compose + Material 3 (Compose BOM `2025.01.01`, hỗ trợ Dynamic Color trên Android 12+ và Dark/Light Mode)
- **Bất đồng bộ**: Kotlin Coroutines `1.10.1` & `StateFlow`
- **Serialization**: `kotlinx.serialization` JSON `1.8.0`
- **Build System**: Gradle (AGP `8.10.1`)

---

## Yêu cầu & Quyền Android

Trước khi sử dụng, hai thiết bị cần được **ghép đôi (Pair) Bluetooth** trong phần Cài đặt hệ thống.

- **Trên thiết bị SIM — SimLink Hub (`:app-host`)**:
  - Bluetooth (`BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` trên Android 12+, hoặc `BLUETOOTH` / `BLUETOOTH_ADMIN` trên Android 10–11)
  - Điện thoại & Lịch sử (`CALL_PHONE`, `READ_PHONE_STATE`, `READ_CALL_LOG`, `ANSWER_PHONE_CALLS`)
  - Âm thanh & Mở ứng dụng từ nền (`MODIFY_AUDIO_SETTINGS`, `SYSTEM_ALERT_WINDOW` để mở Zalo khi chạy ngầm)
  - Thông báo & Chạy nền (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)
  - Dịch vụ Trợ năng (`BIND_ACCESSIBILITY_SERVICE` — tùy chọn để tự động đồng bộ clipboard khi chạy ngầm)
- **Trên thiết bị điều khiển — SimLink Dialer (`:app-remote`)**:
  - Bluetooth (`BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` / legacy Bluetooth)
  - Thông báo & Chạy nền (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`)
  - `READ_CONTACTS` (tùy chọn, để hiển thị tên danh bạ trong lịch sử cuộc gọi)
  - Dịch vụ Trợ năng (`BIND_ACCESSIBILITY_SERVICE` — tùy chọn để tự động đồng bộ clipboard khi chạy ngầm)

---

## Build & Kiểm thử

### Chạy Unit Test
```bash
# Windows
.\gradlew.bat test

# Linux / macOS
./gradlew test
```

Các unit test hiện có:
- `core-protocol`: `ProtocolCodecTest` (encode/decode NDJSON, chuẩn hóa số điện thoại), `ClipboardSyncGuardTest` (kiểm tra chống lặp và khử trùng lặp clipboard)
- `app-host`: `CallOriginResolverTest` (kiểm tra thuật toán gắn nhãn `REMOTE_B` / `HOST_A` / `INCOMING`)
- `app-remote`: `DialInputEditorTest` (kiểm tra chèn/xóa tại con trỏ trên ô nhập số Dialpad)

### Build file APK Debug
```bash
# Windows
.\gradlew.bat :app-host:assembleDebug :app-remote:assembleDebug

# Linux / macOS
./gradlew :app-host:assembleDebug :app-remote:assembleDebug
```

File APK sau khi build nằm tại:
- `app-host/build/outputs/apk/debug/app-host-debug.apk`
- `app-remote/build/outputs/apk/debug/app-remote-debug.apk`

---

## Hướng dẫn sử dụng nhanh

1. Ghép đôi Bluetooth giữa **thiết bị có SIM** và **thiết bị điều khiển**.
2. Cài đặt **SimLink Hub** lên thiết bị có SIM, cấp đầy đủ quyền (bao gồm hiển thị trên ứng dụng khác nếu muốn mở Zalo từ nền) và bật dịch vụ.
3. Cài đặt **SimLink Dialer** lên thiết bị điều khiển, cấp quyền Bluetooth/Thông báo.
4. Trong **SimLink Dialer**, mở **Cài đặt** → chọn thiết bị SIM từ danh sách đã ghép đôi → (tùy chọn) đặt làm **Ứng dụng gọi mặc định (Default Dialer)** và bật **Dịch vụ Trợ năng** trên cả 2 máy nếu muốn tự động đồng bộ clipboard khi chạy ngầm.
5. Gọi điện, chọn SIM, chuyển loa, mở Zalo hoặc xem lịch sử cuộc gọi đồng bộ trực tiếp từ SimLink Dialer.
