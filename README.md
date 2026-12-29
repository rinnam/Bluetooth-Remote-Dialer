# Bluetooth Remote Dialer

Hệ thống gồm **2 ứng dụng Android** hoạt động hoàn toàn **Offline** qua kết nối **Bluetooth Classic (RFCOMM/SPP)**, cho phép dùng một thiết bị Android (**Máy B - Remote**) để quay số, điều khiển cuộc gọi và đồng bộ lịch sử cuộc gọi từ một thiết bị Android khác có gắn SIM (**Máy A - Host**).

> Tài liệu đặc tả kỹ thuật chi tiết: [technical-specification---bluetooth-remote-dialer.md](./technical-specification---bluetooth-remote-dialer.md)

---

## Kiến trúc & Module

Dự án sử dụng cấu trúc Gradle multi-module:

```text
BluetoothRemoteDialer/
├── core-protocol/   # Thư viện Kotlin JVM dùng chung: hằng số UUID, NDJSON messages, chuẩn hóa số điện thoại
├── app-host/        # App A (Remote Dialer Host (A)) - cài trên máy có SIM
└── app-remote/      # App B (Remote Dialer (B)) - cài trên máy điều khiển, hỗ trợ làm Default Dialer
```

### 1. `:core-protocol`
- **`BluetoothConstants`**: Định nghĩa SPP Service Name (`BluetoothRemoteDialerService`), UUID (`8ce255c0-200a-11e0-ac64-0800200c9a66`), chu kỳ heartbeat (`10s`), timeout (`15s`), cửa sổ khớp nguồn gọi (`15s`), và giới hạn đồng bộ.
- **`ProtocolMessages` & `ProtocolCodec`**: Giao thức **NDJSON** (mỗi gói tin là 1 dòng JSON kết thúc bằng `\n`) sử dụng `kotlinx.serialization`:
  - **Remote → Host**: `DIAL`, `END_CALL`, `SYNC_CALL_LOG`, `PING`
  - **Host → Remote**: `PONG`, `CALL_STATE`, `CALL_LOG_DATA`, `ERROR`
- **`PhoneNumberNormalizer`**: Làm sạch chuỗi số (loại bỏ khoảng trắng/gạch ngang/ngoặc, giữ `+`, `*`, `#` cho số quốc tế và mã USSD) và chuẩn hóa đầu số Việt Nam (`+84` / `0084` / `84` ↔ `0`) khi đối chiếu lịch sử cuộc gọi.

### 2. `:app-host` (Máy A - Có SIM)
- **`HostBluetoothService`**: Foreground Service (`connectedDevice`) mở `BluetoothServerSocket` lắng nghe kết nối từ Máy B và tự động quay lại trạng thái chờ khi mất kết nối.
- **`CallController`**: Thực hiện cuộc gọi qua `TelecomManager.placeCall(...)` (fallback `Intent.ACTION_CALL`), ngắt cuộc gọi qua `TelecomManager.endCall()`, và kiểm tra thiết bị 2 SIM chưa chọn SIM gọi mặc định.
- **`CallStateMonitor`**: Theo dõi trạng thái cuộc gọi (`IDLE`, `RINGING`, `OFFHOOK`, ...) và đẩy `CALL_STATE` sang Máy B; sau khi kết thúc cuộc gọi `1.5s`, tự động đồng bộ lịch sử mới nhất sang Máy B.
- **`RemoteCallTracker` & `CallLogSyncManager`**: Lưu vết các lệnh `DIAL` từ Máy B (`remote_call_tracker.json`, tối đa 200 bản ghi / 30 ngày) để gắn nhãn chính xác nguồn cuộc gọi trong `CallLog`:
  - `REMOTE_B`: Cuộc gọi đi được bấm từ Máy B
  - `HOST_A`: Cuộc gọi đi được bấm trực tiếp trên Máy A
  - `INCOMING`: Cuộc gọi đến / nhỡ / từ chối
- **Giao diện Dashboard (Jetpack Compose)**: Bật/tắt Host Service, trạng thái kết nối Bluetooth, danh sách kiểm tra quyền + bỏ qua tối ưu hóa pin, cảnh báo chọn SIM mặc định, và nhật ký lệnh gần đây.

### 3. `:app-remote` (Máy B - Điều khiển)
- **Hỗ trợ Default Dialer**: Khai báo đầy đủ `intent-filter` (`DIAL`, `VIEW`, `CALL` với scheme `tel:`), `RemoteInCallService` (`BIND_INCALL_SERVICE`), và yêu cầu quyền qua `RoleManager.ROLE_DIALER`. Khi bấm link `tel:` hoặc gọi từ Danh bạ trên Máy B, cuộc gọi được chuyển hướng qua Bluetooth sang Máy A.
- **`RemoteBluetoothService` & `RemoteBluetoothManager`**: Duy trì kết nối RFCOMM ổn định, gửi `PING` mỗi `10s`, tự động kết nối lại theo backoff (`3s → 5s → 10s`), và tự động gửi `SYNC_CALL_LOG` khi kết nối thành công.
- **`CallLogCacheRepository` & `ContactsLookup`**: Lưu cache lịch sử cuộc gọi cục bộ (`remote_call_log_cache.json`) để xem kể cả khi tạm mất kết nối, kết hợp tra cứu tên danh bạ trên Máy B (nếu được cấp `READ_CONTACTS`).
- **Giao diện người dùng (Jetpack Compose)**:
  - Thanh trạng thái kết nối Máy A và màn hình cài đặt (chọn thiết bị Máy A đã ghép đôi, đặt làm Default Dialer).
  - Thẻ trạng thái cuộc gọi đang diễn ra (bộ đếm thời gian + nút kết thúc cuộc gọi `END_CALL`).
  - **Tab Bàn phím (Dialpad)**: Bàn phím số `0-9`, `*`, `#` và nút gọi.
  - **Tab Lịch sử (Call History)**: Bộ lọc nhanh (**Tất cả** | **Từ Máy B** | **Từ Máy A** | **Gọi đến/Nhỡ**), nhãn phân biệt nguồn gọi (**Máy B gọi** / **Máy A gọi**), chạm để gọi lại qua Máy A.

---

## Công nghệ sử dụng

- **Ngôn ngữ**: Kotlin `2.1.20` (Java/JVM Toolchain `21`)
- **Android SDK**: `minSdk = 29` (Android 10), `targetSdk = 35` / `compileSdk = 35` (Android 15)
- **UI**: Jetpack Compose + Material 3 (Compose BOM `2025.01.01`)
- **Bất đồng bộ**: Kotlin Coroutines `1.10.1` & `StateFlow`
- **Serialization**: `kotlinx.serialization` JSON `1.8.0`
- **Build System**: Gradle (AGP `8.10.1`)

---

## Yêu cầu & Quyền Android

Trước khi sử dụng, hai thiết bị cần được **ghép đôi (Pair) Bluetooth** trong phần Cài đặt hệ thống.

- **Trên Máy A (`:app-host`)**:
  - Bluetooth (`BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` trên Android 12+, hoặc `BLUETOOTH` / `BLUETOOTH_ADMIN` trên Android 10–11)
  - Điện thoại & Lịch sử (`CALL_PHONE`, `READ_PHONE_STATE`, `READ_CALL_LOG`, `ANSWER_PHONE_CALLS`)
  - Thông báo & Chạy nền (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)
- **Trên Máy B (`:app-remote`)**:
  - Bluetooth (`BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` / legacy Bluetooth)
  - Thông báo & Chạy nền (`FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`)
  - `READ_CONTACTS` (tùy chọn, để hiển thị tên danh bạ trong lịch sử cuộc gọi)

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
- `core-protocol`: `ProtocolCodecTest` (kiểm tra encode/decode NDJSON và chuẩn hóa số điện thoại)
- `app-host`: `CallOriginResolverTest` (kiểm tra thuật toán gắn nhãn `REMOTE_B` / `HOST_A` / `INCOMING`)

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

1. Ghép đôi Bluetooth giữa **Máy A** (máy có SIM) và **Máy B** (máy điều khiển).
2. Cài đặt **Remote Dialer Host (A)** lên Máy A, cấp đầy đủ quyền và bật **Host Service**.
3. Cài đặt **Remote Dialer (B)** lên Máy B, cấp quyền Bluetooth/Thông báo.
4. Trong App B, mở **Cài đặt** → chọn thiết bị **Máy A** từ danh sách đã ghép đôi → (tùy chọn) bấm đặt App B làm **Ứng dụng gọi mặc định (Default Dialer)**.
5. Thực hiện cuộc gọi từ bàn phím App B, lịch sử cuộc gọi hoặc link `tel:` bất kỳ trên Máy B.
