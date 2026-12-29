# Technical Specification: Bluetooth Remote Dialer System (Android)

## 1. Tổng quan hệ thống (System Overview)

Hệ thống gồm 2 ứng dụng Android hoạt động hoàn toàn **Offline** qua kết nối **Bluetooth Classic (RFCOMM/SPP)**:

* **App A (`app-host` - Máy chính có SIM):** Chạy ngầm liên tục, lắng nghe kết nối Bluetooth từ Máy B. Khi nhận lệnh gọi, tự động thực hiện cuộc gọi qua SIM của Máy A (âm thanh đàm thoại giữ nguyên trên Máy A), gửi trạng thái cuộc gọi và đồng bộ lịch sử cuộc gọi (có gắn nhãn nguồn gọi) về Máy B.
* **App B (`app-remote` - Máy điều khiển):** Có khả năng đăng ký làm **Ứng dụng gọi điện mặc định (Default Dialer)** trên Android. Khi người dùng bấm gọi từ bàn phím số trong app, từ danh bạ, từ lịch sử cuộc gọi, hoặc bấm vào đường link `tel:` từ bất kỳ ứng dụng nào khác, App B sẽ chặn lệnh gọi cục bộ và chuyển số điện thoại qua Bluetooth sang App A để thực hiện cuộc gọi. Đồng thời, App B hiển thị lịch sử cuộc gọi đồng bộ từ Máy A và phân biệt rõ cuộc gọi nào được bấm từ **Máy B** hay do **Máy A** tự gọi.

---

## 2. Yêu cầu kỹ thuật & Tech Stack

* **Ngôn ngữ:** Kotlin 100%
* **UI Framework:** Jetpack Compose (Material 3)
* **Kiến trúc:** MVVM + Clean Architecture đơn giản hóa, sử dụng Kotlin Coroutines & `StateFlow`
* **Lưu trữ cục bộ:** Room Database (hoặc DataStore/JSON file nhẹ) để lưu cache lịch sử cuộc gọi trên App B và lưu vết cuộc gọi từ xa trên App A.
* **Min SDK:** API 29 (Android 10) — Target SDK: API 35 (Android 15)
* **Serialization:** `kotlinx.serialization` (JSON)
* **Kết nối:** Android Bluetooth Classic API (`BluetoothAdapter`, `BluetoothServerSocket`, `BluetoothSocket`)
* **Cấu trúc dự án (Multi-module Gradle Project):**

  ```text
  BluetoothRemoteDialer/
  ├── core-protocol/   # Chứa Data models, JSON commands, hằng số UUID dùng chung
  ├── app-host/        # App A (Cài trên máy có SIM)
  └── app-remote/      # App B (Cài trên máy điều khiển, làm Default Dialer)
  ```

  *(Lý do dùng multi-module: Đảm bảo App A và App B luôn dùng chung 1 giao thức và UUID, tránh lệch phiên bản khi phát triển).*

---

## 3. Giao thức truyền tin (`:core-protocol`)

### 3.1. Hằng số Bluetooth

* **SPP Service Name:** `"BluetoothRemoteDialerService"`
* **Fixed Custom UUID:** `"8ce255c0-200a-11e0-ac64-0800200c9a66"`
* **Framing:** Mỗi gói tin là một chuỗi JSON nằm trên 1 dòng, kết thúc bằng ký tự xuống dòng `\n` (Newline-delimited JSON - NDJSON) để đọc/ghi dễ dàng bằng `BufferedReader.readLine()` và `BufferedWriter`.

### 3.2. Danh sách lệnh (Commands)

#### Từ App B (Remote) gửi sang App A (Host):

1. **Thực hiện cuộc gọi (`DIAL`):**

   ```json
   {"type": "DIAL", "phoneNumber": "0901234567", "timestamp": 1700000000000}
   ```
2. **Ngắt cuộc gọi hiện tại (`END_CALL`):**

   ```json
   {"type": "END_CALL", "timestamp": 1700000000000}
   ```
3. **Yêu cầu đồng bộ lịch sử cuộc gọi (`SYNC_CALL_LOG`):**

   ```json
   {"type": "SYNC_CALL_LOG", "limit": 50, "sinceTimestamp": 0}
   ```
4. **Kiểm tra kết nối (`PING`):** (Gửi định kỳ mỗi 10 giây)

   ```json
   {"type": "PING", "timestamp": 1700000000000}
   ```

#### Từ App A (Host) gửi ngược về App B (Remote):

1. **Phản hồi kết nối (`PONG`):**

   ```json
   {"type": "PONG", "timestamp": 1700000000000}
   ```
2. **Cập nhật trạng thái cuộc gọi (`CALL_STATE`):**

   ```json
   {
     "type": "CALL_STATE",
     "state": "IDLE | RINGING | OFFHOOK | DIALING | DISCONNECTED",
     "phoneNumber": "0901234567",
     "errorMessage": null
   }
   ```
3. **Dữ liệu lịch sử cuộc gọi (`CALL_LOG_DATA`):**

   ```json
   {
     "type": "CALL_LOG_DATA",
     "items": [
       {
         "id": "1024",
         "phoneNumber": "0901234567",
         "callType": "OUTGOING | INCOMING | MISSED | REJECTED",
         "origin": "REMOTE_B | HOST_A | INCOMING",
         "timestamp": 1700000000000,
         "durationSeconds": 125
       }
     ]
   }
   ```

   *(Giải thích `origin`: `REMOTE_B` = cuộc gọi đi do Máy B ra lệnh; `HOST_A` = cuộc gọi đi do Máy A tự bấm; `INCOMING` = cuộc gọi đến/nhỡ từ bên ngoài).*
4. **Báo lỗi (`ERROR`):**

   ```json
   {"type": "ERROR", "code": "NO_PERMISSION | CALL_FAILED", "message": "Chi tiết lỗi"}
   ```

---

## 4. Đặc tả chi tiết App A (`:app-host` - Máy có SIM)

### 4.1. Quyền bắt buộc (`AndroidManifest.xml`)

* `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (Android 12+)
* `BLUETOOTH`, `BLUETOOTH_ADMIN` (maxSdkVersion 30)
* `CALL_PHONE` (Để tự động quay số)
* `READ_PHONE_STATE` (Để lắng nghe trạng thái cuộc gọi)
* `READ_CALL_LOG` (Để đọc lịch sử cuộc gọi hệ thống và đồng bộ sang Máy B)
* `ANSWER_PHONE_CALLS` (Để dùng `TelecomManager.endCall()` ngắt cuộc gọi từ xa)
* `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_CONNECTED_DEVICE`
* `POST_NOTIFICATIONS` (Android 13+)
* `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`

### 4.2. Thành phần cốt lõi

1. **`HostBluetoothService` (Foreground Service):**
   * Khai báo `android:foregroundServiceType="connectedDevice"`.
   * Hiển thị Notification thường trực cho biết trạng thái: *"Đang chờ kết nối từ Máy B..."* hoặc *"Đã kết nối với \[Tên Máy B\]"*.
   * Mở `BluetoothServerSocket` bằng `listenUsingRfcommWithServiceRecord(SERVICE_NAME, APP_UUID)` trên một coroutine `Dispatchers.IO`.
   * Khi có kết nối từ App B, duy trì vòng lặp đọc NDJSON từ `InputStream`. Nếu mất kết nối (`IOException`), tự động đóng socket cũ và quay lại trạng thái lắng nghe (`accept()`) ngay lập tức.
2. **`CallController`:**
   * Khi nhận lệnh `DIAL`: Làm sạch chuỗi số điện thoại, **lưu vết vào `RemoteCallTracker`** (gồm số điện thoại đã chuẩn hóa + thời điểm nhận lệnh), sau đó gọi `TelecomManager.placeCall(Uri.fromParts("tel", number, null), Bundle())` (hoặc fallback sang `Intent(Intent.ACTION_CALL)` với cờ `FLAG_ACTIVITY_NEW_TASK`).
   * Khi nhận lệnh `END_CALL`: Gọi `TelecomManager.endCall()`.
3. **`CallStateMonitor`:**
   * Sử dụng `TelephonyManager.registerTelephonyCallback()` (API 31+) và fallback `PhoneStateListener` (API 29-30) để theo dõi sự kiện `CALL_STATE_IDLE`, `CALL_STATE_RINGING`, `CALL_STATE_OFFHOOK`.
   * Mỗi khi trạng thái thay đổi, tự động gửi gói tin `CALL_STATE` qua Bluetooth về App B.
   * Khi trạng thái chuyển về `IDLE` (kết thúc cuộc gọi), đợi khoảng 1.5 giây để hệ thống Android kịp ghi vào `CallLog`, sau đó tự động đọc lại lịch sử mới nhất và đẩy `CALL_LOG_DATA` về App B.
4. **`CallLogSyncManager` & `RemoteCallTracker` (Phân biệt nguồn gọi):**
   * **`RemoteCallTracker`:** Lưu danh sách các cuộc gọi do Máy B khởi tạo (lưu bền vững bằng Room/DataStore, giữ tối đa 200 bản ghi gần nhất hoặc 30 ngày).
   * **`CallLogSyncManager`:** Truy vấn `CallLog.Calls.CONTENT_URI` sắp xếp theo `DATE DESC` với giới hạn `limit`.
   * **Thuật toán gắn nhãn `origin`:**
     * Nếu `callType` là `INCOMING`, `MISSED`, hoặc `REJECTED` → gắn `origin = "INCOMING"`.
     * Nếu `callType` là `OUTGOING`: So khớp với danh sách trong `RemoteCallTracker` theo điều kiện: **cùng số điện thoại (đã chuẩn hóa bỏ khoảng trắng/gạch ngang)** VÀ **độ lệch thời gian `|callLog.timestamp - remoteRecord.timestamp| <= 15_000` ms (15 giây)**.
       * Khớp → gắn `origin = "REMOTE_B"`.
       * Không khớp → gắn `origin = "HOST_A"`.

### 4.3. Giao diện người dùng (UI - Jetpack Compose)

* **Màn hình chính (Dashboard):**
  * Trạng thái Service (Nút Bật/Tắt Host Service).
  * Trạng thái kết nối Bluetooth hiện tại (Tên thiết bị Máy B đang kết nối).
  * Checklist trạng thái các quyền (Bluetooth, Gọi điện, Trạng thái điện thoại, Đọc lịch sử cuộc gọi, Bỏ qua tối ưu hóa pin) kèm nút xin quyền nhanh.
  * Nhật ký lệnh gần đây (Log đơn giản hiển thị 10 lệnh gần nhất để dễ kiểm tra).

---

## 5. Đặc tả chi tiết App B (`:app-remote` - Máy điều khiển)

### 5.1. Quyền bắt buộc (`AndroidManifest.xml`)

* `BLUETOOTH_CONNECT`, `BLUETOOTH_SCAN` (Android 12+)
* `BLUETOOTH`, `BLUETOOTH_ADMIN` (maxSdkVersion 30)
* `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_CONNECTED_DEVICE`
* `POST_NOTIFICATIONS` (Android 13+)
* `READ_CONTACTS` (Tùy chọn: để tra cứu hiển thị tên danh bạ trên lịch sử cuộc gọi và màn hình gọi)

### 5.2. Yêu cầu bắt buộc để trở thành Default Dialer (CRITICAL)

Android yêu cầu ứng dụng phải khai báo **đầy đủ** các thành phần sau trong `AndroidManifest.xml` thì mới được phép xuất hiện trong hộp thoại chọn Default Phone App:

1. **Main/Dialer Activity** phải có các `intent-filter`:
   * `android.intent.action.DIAL` (không có data và có data `scheme="tel"`).
   * `android.intent.action.VIEW` với `category="DEFAULT"`, `category="BROWSABLE"`, `scheme="tel"`.
   * `android.intent.action.CALL` với `scheme="tel"` (để bắt lệnh gọi trực tiếp từ Danh bạ / ứng dụng bên thứ 3).
2. **`RemoteInCallService`** kế thừa `android.telecom.InCallService`:
   * Khai báo trong Manifest với quyền `android.permission.BIND_INCALL_SERVICE`, `android:exported="true"`, và `intent-filter` action `android.telecom.InCallService`.
   * Khai báo `<meta-data android:name="android.telecom.IN_CALL_SERVICE_UI" android:value="true" />`.
3. **Xin quyền Default Dialer trong code:**
   * Sử dụng `RoleManager.createRequestRoleIntent(RoleManager.ROLE_DIALER)` để mở hộp thoại hệ thống cho phép người dùng chọn App B làm ứng dụng gọi mặc định.

### 5.3. Luồng xử lý khi có yêu cầu gọi trên Máy B

1. Người dùng bấm gọi một số (từ Danh bạ, từ trình duyệt web, từ tab Lịch sử, hoặc từ bàn phím của App B).
2. Activity của App B nhận được `Intent` chứa `Uri` dạng `tel:0901234567`.
3. App B tách lấy số điện thoại, kiểm tra kết nối Bluetooth tới App A:
   * **Nếu đã kết nối:** Gửi gói tin `DIAL` sang App A, chuyển sang màn hình/trạng thái hiển thị *"Đang gọi trên Máy A: 0901234567"* kèm nút Đỏ (`END_CALL`).
   * **Nếu chưa kết nối:** Thử tự động kết nối lại với Máy A đã lưu trong tối đa 3 giây rồi gửi lệnh; nếu vẫn thất bại, hiển thị thông báo lỗi rõ ràng (Toast/Snackbar).

### 5.4. Thành phần kết nối Bluetooth & Đồng bộ (`RemoteBluetoothManager`)

* Lưu địa chỉ MAC của Máy A đã chọn vào `SharedPreferences` / `DataStore`.
* Chạy trong một Foreground Service (hoặc Singleton quản lý vòng đời kết nối) để giữ socket kết nối ổn định.
* **Tự động đồng bộ lịch sử:** Ngay khi kết nối Bluetooth thành công với App A, App B tự động gửi lệnh `SYNC_CALL_LOG` để tải lịch sử mới nhất và lưu cache cục bộ (Room/DataStore) giúp người dùng vẫn xem được lịch sử khi tạm mất kết nối.
* **Auto-reconnect & Heartbeat:** Gửi `PING` mỗi 10 giây. Nếu quá 15 giây không nhận `PONG` hoặc gặp lỗi Socket, đánh dấu trạng thái `DISCONNECTED` và thực hiện thử kết nối lại theo cơ chế backoff (3s -> 5s -> 10s).

### 5.5. Giao diện người dùng (UI - Jetpack Compose)

* **Thanh trạng thái trên cùng (Top Bar):**
  * Đèn báo trạng thái kết nối Máy A (Xanh: Đã kết nối | Vàng: Đang kết nối lại | Đỏ: Mất kết nối).
  * Nút Cài đặt (chọn thiết bị Máy A từ danh sách thiết bị Bluetooth đã ghép đôi - `bondedDevices`, nút đặt làm Default Dialer).
* **Điều hướng chính (Bottom Navigation Bar gồm 2 Tab):**
  1. **Tab Bàn phím (Dialpad):**
     * Ô hiển thị số đang bấm + nút Xóa.
     * Bàn phím số 0-9, `*`, `#`.
     * Nút Gọi màu xanh (gửi lệnh `DIAL` sang Máy A).
  2. **Tab Lịch sử (Call History):**
     * Thanh lọc nhanh (Filter Chips): **Tất cả** | **Từ Máy B** | **Từ Máy A** | **Gọi đến/Nhỡ**.
     * Nút làm mới (Pull-to-refresh hoặc nút Sync) gửi lệnh `SYNC_CALL_LOG`.
     * Danh sách cuộc gọi hiển thị:
       * Tên danh bạ (nếu có quyền `READ_CONTACTS` trên Máy B) hoặc Số điện thoại.
       * Icon loại cuộc gọi (Gọi đi / Gọi đến / Nhỡ), thời gian, thời lượng.
       * **Nhãn nguồn gọi (Origin Badge) nổi bật:** Ví dụ chip màu xanh dương **"Máy B gọi"** (`REMOTE_B`) và chip màu cam/xám **"Máy A gọi"** (`HOST_A`).
     * Chạm vào một dòng bất kỳ để gọi lại nhanh qua Máy A.
* **Thẻ trạng thái cuộc gọi (Active Call Card / Overlay):**
  * Hiển thị khi App A báo trạng thái `DIALING` hoặc `OFFHOOK`.
  * Hiển thị số điện thoại đang gọi, trạng thái từ Máy A, bộ đếm thời gian và nút **Kết thúc cuộc gọi** màu đỏ (gửi lệnh `END_CALL`).

---

## 6. Yêu cầu chất lượng & Edge Cases cần xử lý

1. **Xử lý chuỗi số điện thoại:** Tự động loại bỏ khoảng trắng, dấu gạch ngang `-`, dấu ngoặc `()` nhưng **giữ nguyên** dấu `+`, `*`, `#` (để hỗ trợ gọi quốc tế và mã USSD/tổng đài nội bộ). Khi so khớp số điện thoại trong `CallLogSyncManager`, chuẩn hóa mã vùng (ví dụ `+84` và `0`) để tránh nhận nhầm nguồn gọi.
2. **Thread Safety:** Toàn bộ thao tác `BluetoothSocket.connect()`, `InputStream.read()`, `OutputStream.write()` phải chạy trên `Dispatchers.IO`, tuyệt đối không chạy trên Main Thread.
3. **Android 12+ Permissions:** Phải kiểm tra quyền `BLUETOOTH_CONNECT` trước mọi lời gọi API Bluetooth và kiểm tra `READ_CALL_LOG` trước khi đọc lịch sử để tránh `SecurityException` gây crash app.
4. **Hỗ trợ thiết bị 2 SIM trên Máy A:** Mặc định dùng SIM gọi mặc định của hệ thống; nếu máy không chọn SIM mặc định, có thể hiển thị cảnh báo trong App A nhắc người dùng cài đặt SIM gọi mặc định trong Cài đặt Android.

---

## 7. Kế hoạch triển khai từng bước (Implementation Plan cho AI)

1. **Bước 1:** Khởi tạo cấu trúc project Gradle 3 module (`:core-protocol`, `:app-host`, `:app-remote`), cấu hình Kotlin, Jetpack Compose, `kotlinx.serialization`.
2. **Bước 2:** Viết hoàn chỉnh `:core-protocol` (Data classes cho Commands, `CallLogItem`, `CallOrigin`, JSON parser, UUID constants).
3. **Bước 3:** Xây dựng `:app-host` (Manifest, Permissions, `HostBluetoothService`, `CallController`, `RemoteCallTracker`, `CallLogSyncManager`, `CallStateMonitor`, UI Dashboard).
4. **Bước 4:** Xây dựng `:app-remote` (Manifest chuẩn Default Dialer, `RemoteInCallService`, `RoleManager`, `RemoteBluetoothManager`, Cache lịch sử, Dialpad UI, Call History UI có bộ lọc & nhãn nguồn gọi, Active Call UI).
5. **Bước 5:** Kiểm tra lại toàn bộ quyền Android 12–15, luồng đồng bộ lịch sử sau khi kết thúc cuộc gọi và cơ chế tự kết nối lại (reconnect).