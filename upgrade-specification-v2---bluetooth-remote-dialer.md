# Upgrade Specification (v2.0): Bluetooth Remote Dialer System

## 1. Bối cảnh & Mục tiêu nâng cấp

Dự án **Bluetooth Remote Dialer** (gồm 3 module `:core-protocol`, `:app-host`, `:app-remote`) đã hoàn thiện phiên bản v1 (kết nối Bluetooth Classic RFCOMM, Default Dialer trên App B, gọi/ngắt cuộc gọi trên App A, đồng bộ lịch sử cuộc gọi phân biệt `REMOTE_B` / `HOST_A`).

**Mục tiêu bản nâng cấp v2.0:** Giữ nguyên kiến trúc và các tính năng đang hoạt động, bổ sung 5 nhóm tính năng mới sau:

1. **Mở trang cá nhân Zalo trên Máy A từ Máy B (`OPEN_ZALO`)**
2. **Nâng cấp ô nhập số Dialer trên App B** (hỗ trợ chỉnh sửa tại vị trí con trỏ, dán/copy và nhập bằng bàn phím hệ thống)
3. **Điều khiển âm thanh & Loa ngoài trên Máy A từ Máy B (`AUDIO_ROUTE`)**
4. **Đồng bộ Bộ nhớ đệm / Clipboard 2 chiều (`CLIPBOARD_SYNC`)**
5. **Chọn SIM gọi (Dual-SIM) từ Máy B (`SIM_LIST` & `DIAL` kèm SIM)**

---

## 2. Cập nhật Giao thức truyền tin (`:core-protocol`)

Giữ nguyên cơ chế NDJSON và UUID hiện tại. Mở rộng/thêm mới các gói tin sau:

### 2.1. Cập nhật lệnh `DIAL` (App B -> App A)

Thêm trường tùy chọn `simSlotIndex` (hoặc `subscriptionId`, mặc định `null` nếu dùng SIM mặc định của máy):

```json
{
  "type": "DIAL",
  "phoneNumber": "0901234567",
  "subscriptionId": 1,
  "timestamp": 1700000000000
}
```

### 2.2. Lệnh mới từ App B -> App A

1. **Mở trang cá nhân Zalo (`OPEN_ZALO`):**

   ```json
   {"type": "OPEN_ZALO", "phoneNumber": "0901234567", "timestamp": 1700000000000}
   ```
2. **Điều khiển nguồn âm thanh / Loa ngoài (`SET_AUDIO_ROUTE`):**

   ```json
   {"type": "SET_AUDIO_ROUTE", "route": "SPEAKER | EARPIECE | BLUETOOTH", "timestamp": 1700000000000}
   ```
3. **Yêu cầu danh sách SIM (`GET_SIM_LIST`):**

   ```json
   {"type": "GET_SIM_LIST", "timestamp": 1700000000000}
   ```

### 2.3. Lệnh mới từ App A -> App B

1. **Trả về danh sách SIM (`SIM_LIST`):** (Tự động gửi ngay sau khi kết nối thành công hoặc khi nhận `GET_SIM_LIST`)

   ```json
   {
     "type": "SIM_LIST",
     "sims": [
       {
         "subscriptionId": 1,
         "slotIndex": 0,
         "displayName": "Viettel",
         "carrierName": "Viettel Telecom"
       },
       {
         "subscriptionId": 2,
         "slotIndex": 1,
         "displayName": "Vinaphone",
         "carrierName": "VNPT"
       }
     ]
   }
   ```
2. **Cập nhật trạng thái âm thanh (`AUDIO_STATE`):**

   ```json
   {
     "type": "AUDIO_STATE",
     "currentRoute": "SPEAKER | EARPIECE | BLUETOOTH",
     "availableRoutes": ["EARPIECE", "SPEAKER", "BLUETOOTH"]
   }
   ```

### 2.4. Lệnh 2 chiều (App B <-> App A)

1. **Đồng bộ Bộ nhớ đệm (`CLIPBOARD_SYNC`):**

   ```json
   {
     "type": "CLIPBOARD_SYNC",
     "text": "Nội dung văn bản hoặc số điện thoại cần đồng bộ",
     "source": "HOST_A | REMOTE_B",
     "timestamp": 1700000000000
   }
   ```

---

## 3. Chi tiết nâng cấp App A (`:app-host` - Máy có SIM)

### 3.1. Bổ sung quyền (`AndroidManifest.xml`)

* `SYSTEM_ALERT_WINDOW`: Bắt buộc trên Android 10+ để Foreground Service có thể tự mở ứng dụng Zalo lên màn hình khi App A đang chạy ngầm. (Cần bổ sung mục kiểm tra và nút mở Settings xin quyền này trên Dashboard của App A).
* `MODIFY_AUDIO_SETTINGS`: Để chuyển đổi loa ngoài / loa trong / tai nghe Bluetooth.

### 3.2. Tính năng Mở Zalo (`ZaloLauncher`)

* Khi nhận lệnh `OPEN_ZALO`:
  1. Chuẩn hóa số điện thoại: chỉ giữ lại chữ số và dấu `+` (`Regex("[^0-9+]")`).
  2. Tạo `Intent(Intent.ACTION_VIEW, Uri.parse("https://zalo.me/$cleanPhone"))` với `setPackage("com.zing.zalo")` và cờ `Intent.FLAG_ACTIVITY_NEW_TASK`.
  3. Nếu thiết bị báo `ActivityNotFoundException` (không cài Zalo hoặc gói khác), fallback mở cùng URI đó không gắn `setPackage` để trình duyệt tự điều hướng.
  4. Nếu thiếu quyền `SYSTEM_ALERT_WINDOW` và app đang chạy ngầm, gửi gói tin `ERROR` về App B thông báo cần cấp quyền hiển thị trên ứng dụng khác.

### 3.3. Tính năng Chọn SIM gọi (`SimManager` & cập nhật `CallController`)

* **`SimManager`:**
  * Dùng `SubscriptionManager.activeSubscriptionInfoList` (đã có quyền `READ_PHONE_STATE`) để lấy danh sách SIM đang hoạt động (Slot 1, Slot 2, tên nhà mạng).
  * Dùng `TelecomManager.callCapablePhoneAccounts` để ánh xạ `subscriptionId` sang `PhoneAccountHandle` tương ứng.
* **Cập nhật `CallController.placeCall()`:**
  * Nếu lệnh `DIAL` có `subscriptionId != null`: Tìm `PhoneAccountHandle` tương ứng và đính kèm vào `Bundle` bằng khóa `TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE` khi gọi `telecomManager.placeCall(uri, extras)`.
  * Nếu `subscriptionId == null` hoặc không tìm thấy handle: Gọi bằng SIM mặc định như v1.

### 3.4. Tính năng Xử lý âm thanh (`AudioRouteController`)

* Quản lý qua `AudioManager`:
  * **Android 12+ (API 31+):** Sử dụng `audioManager.availableCommunicationDevices` và `audioManager.setCommunicationDevice(device)` (chọn `TYPE_BUILTIN_SPEAKER`, `TYPE_BUILTIN_EARPIECE`, `TYPE_BLUETOOTH_SCO` / `TYPE_BLE_HEADSET`).
  * **Android 10–11 (API 29–30):** Fallback sử dụng `audioManager.mode = AudioManager.MODE_IN_CALL`, `audioManager.isSpeakerphoneOn = true/false`, và `startBluetoothSco()`/`stopBluetoothSco()`.
* Khi nhận lệnh `SET_AUDIO_ROUTE`: Thực hiện chuyển nguồn âm thanh và gửi ngay gói tin `AUDIO_STATE` xác nhận về App B.
* Khi cuộc gọi bắt đầu (`OFFHOOK`), tự động đọc trạng thái loa hiện tại và gửi `AUDIO_STATE` về App B để đồng bộ UI.

### 3.5. Tính năng Đồng bộ Clipboard (`ClipboardSyncManager`)

* **Nhận (`CLIPBOARD_SYNC` từ B):** Ghi trực tiếp nội dung vào `ClipboardManager` hệ thống của Máy A và hiển thị Toast/Notification ngắn *"Đã nhận Clipboard từ Máy B"*.
* **Gửi (A -> B):**
  * *Lưu ý Android 10+:* Hệ điều hành chặn app chạy ngầm tự đọc Clipboard.
  * Thêm nút **"Gửi Clipboard sang Máy B"** ngay trên màn hình Dashboard của App A và trên **Notification của Foreground Service** (kèm 1 Transparent Activity ngắn hạn nếu cần lấy focus để đọc `ClipboardManager` rồi đóng ngay lập tức, sau đó gửi `CLIPBOARD_SYNC` sang App B).

---

## 4. Chi tiết nâng cấp App B (`:app-remote` - Máy điều khiển)

### 4.1. Nâng cấp ô nhập số Dialpad (Editable Input + System Keyboard)

* Thay thế text hiển thị số tĩnh bằng `BasicTextField` / `OutlinedTextField` sử dụng `TextFieldValue` (để quản lý chính xác vị trí con trỏ `selection`):
  * **Mặc định khi bấm phím trên Dialpad số của app:** Chèn ký tự mới vào đúng vị trí con trỏ hiện tại (hoặc xóa ký tự ngay trước con trỏ khi bấm Backspace), **không** tự động bật bàn phím ảo gây che Dialpad.
  * **Chỉnh sửa bằng bàn phím người dùng:** Thêm một nút biểu tượng **Bàn phím (Keyboard)** nhỏ cạnh ô nhập số (hoặc cho phép chạm trực tiếp vào ô số để bật/tắt chế độ nhập bàn phím hệ thống). Hỗ trợ đầy đủ bôi đen, di chuyển con trỏ, Cắt/Sao chép/Dán (Paste) số điện thoại.
  * Khi người dùng dán chuỗi có chứa ký tự lạ (VD: `090-123 4567`), giữ cho phép chỉnh sửa thoải mái và chỉ làm sạch chuỗi khi bấm nút Gọi hoặc Mở Zalo.

### 4.2. UI Chọn SIM gọi (Dual-SIM Selector)

* Lưu danh sách `SIM_LIST` nhận được từ App A vào StateFlow.
* Nếu Máy A có từ 2 SIM trở lên:
  * Trên **Tab Bàn phím (Dialpad):** Hiển thị thanh chọn SIM gọn gàng ngay phía trên nút Gọi (ví dụ: `[SIM 1: Viettel]` | `[SIM 2: Vina]` | `[Mặc định]`), lưu lại SIM người dùng vừa chọn để tiện cho lần gọi sau.
  * Trên **Tab Lịch sử:** Chạm vào dòng cuộc gọi để gọi bằng SIM đang chọn, hoặc nhấn giữ / bấm icon SIM để chọn SIM khác.
* Nếu Máy A chỉ có 1 SIM: Ẩn bộ chọn SIM để giữ giao diện gọn gàng.

### 4.3. UI Mở Zalo trên Máy A

* **Trên Tab Bàn phím (Dialpad):** Thêm nút **"Zalo"** (icon Zalo hoặc nút phụ bên cạnh nút Gọi màu xanh). Khi bấm, gửi lệnh `OPEN_ZALO` kèm số đang có trong ô nhập sang App A.
* **Trên Tab Lịch sử (Call History):** Thêm nút icon Zalo nhỏ ở mỗi dòng lịch sử để mở nhanh trang cá nhân Zalo của số đó trên Máy A.

### 4.4. UI Điều khiển Âm thanh / Loa ngoài (Active Call Card)

* Trên thẻ cuộc gọi đang diễn ra (`Active Call Card`):
  * Thêm nút **Loa ngoài (Speaker)** bên cạnh nút Đỏ kết thúc cuộc gọi.
  * Nếu `AUDIO_STATE` báo có tai nghe Bluetooth đang nối với Máy A, cho phép chuyển vòng tròn hoặc mở menu nhỏ chọn: **Loa trong / Loa ngoài / Bluetooth**.
  * Trạng thái bật/tắt của nút đồng bộ theo gói tin `AUDIO_STATE` trả về từ App A.

### 4.5. UI Đồng bộ Bộ nhớ đệm (Clipboard Sync)

* **Gửi (B -> A):** Thêm nút icon **Đồng bộ Clipboard (Copy/Paste Sync)** trên Top Bar của App B. Khi bấm, đọc nội dung hiện tại trong Clipboard của Máy B và gửi `CLIPBOARD_SYNC` sang Máy A (hiện Snackbar xác nhận *"Đã gửi Clipboard sang Máy A"*).
* **Nhận (A -> B):** Khi nhận gói tin `CLIPBOARD_SYNC` từ App A, tự động ghi vào `ClipboardManager` của Máy B và hiện Snackbar/Notification thông báo *"Đã sao chép nội dung từ Máy A"*.

---

## 5. Kế hoạch triển khai cho AI (Implementation Plan)

1. **Bước 1 (`:core-protocol`):** Cập nhật data class `DialCommand` (thêm `subscriptionId: Int? = null`), thêm các command mới: `OpenZaloCommand`, `SetAudioRouteCommand`, `GetSimListCommand`, `SimListEvent`, `AudioStateEvent`, `ClipboardSyncEvent` và đăng ký vào bộ serializer.
2. **Bước 2 (`:app-host`):**
   * Thêm quyền `SYSTEM_ALERT_WINDOW`, `MODIFY_AUDIO_SETTINGS` vào Manifest và Dashboard checklist.
   * Viết `ZaloLauncher`, `SimManager`, `AudioRouteController`, `ClipboardSyncManager`.
   * Cập nhật `CallController` (hỗ trợ `PhoneAccountHandle`) và `HostBluetoothService` (xử lý các lệnh mới, tự gửi `SIM_LIST` khi kết nối).
3. **Bước 3 (`:app-remote`):**
   * Nâng cấp Dialpad dùng `TextFieldValue` cho phép sửa tại con trỏ và bật/tắt bàn phím hệ thống.
   * Thêm UI chọn SIM, nút Mở Zalo (ở Dialpad & Call History), nút Loa ngoài/Audio Route (ở Active Call Card), và nút Sync Clipboard (ở Top Bar).
   * Cập nhật `RemoteBluetoothManager` để gửi/nhận đầy đủ các sự kiện mới.