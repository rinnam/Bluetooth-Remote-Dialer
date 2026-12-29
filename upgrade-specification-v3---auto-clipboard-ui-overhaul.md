# Upgrade Specification (v3.0): Auto Clipboard Sync, UI Overhaul & Rebranding

## 1. Bối cảnh & Mục tiêu nâng cấp

Dự án đã hoàn thiện các tính năng lõi ở v1 và v2 (Bluetooth Classic RFCOMM, Default Dialer, Chọn SIM, Mở Zalo, Điều khiển loa, Lịch sử cuộc gọi, Clipboard thủ công).

**Mục tiêu bản nâng cấp v3.0:**

1. **Đổi tên ứng dụng & Chuẩn hóa ngôn ngữ giao diện:** Bỏ hoàn toàn cách gọi "App A", "App B", "Máy A", "Máy B" trên tên app và toàn bộ giao diện người dùng.
2. **Đồng bộ Bộ nhớ đệm tự động (Real-time Auto Clipboard Sync):** Khi người dùng copy bất kỳ văn bản nào trên 1 trong 2 máy (dù đang ở app khác, không cần mở app), nội dung tự động đồng bộ ngay sang máy còn lại.
3. **Cải tiến toàn diện Giao diện (UI/UX Overhaul):** Nâng cấp cả 2 ứng dụng lên chuẩn **Material 3 (Material You)** hiện đại, gọn gàng, hỗ trợ Dark/Light Mode và tối ưu thao tác một tay.

---

## 2. Đổi tên ứng dụng & Chuẩn hóa thuật ngữ UI (Rebranding)

### 2.1. Tên hiển thị của 2 ứng dụng (`android:label` trong `strings.xml`)

* Module `:app-host` (máy lắp SIM): Đổi tên thành **`SimLink Hub`** *(hoặc `CallBridge Hub`)*
* Module `:app-remote` (máy điều khiển/gọi mặc định): Đổi tên thành **`SimLink Dialer`** *(hoặc `CallBridge Dialer`)*

### 2.2. Chuẩn hóa văn bản hiển thị (UI Copywriting)

Xóa bỏ toàn bộ chuỗi chứa "Máy A", "Máy B", "App A", "App B" trong giao diện và thông báo, thay bằng tên thiết bị thực tế hoặc vai trò tự nhiên:

* Khi đã kết nối: Hiển thị trực tiếp **tên thiết bị Bluetooth** (ví dụ: *"Đã kết nối với Galaxy S23"* thay vì *"Đã kết nối Máy A"*).
* Nhãn nguồn gọi trên Tab Lịch sử (`Origin Badge`):
  * `REMOTE_B` -> Hiển thị: **"Máy này gọi"** (hoặc icon điện thoại nhỏ + *"Từ máy này"*).
  * `HOST_A` -> Hiển thị: **"Máy SIM gọi"** (hoặc *"Từ \[Tên máy SIM\]"*).
  * `INCOMING` -> Hiển thị: **"Cuộc gọi đến"** / **"Gọi nhỡ"**.
* Thông báo Clipboard: *"Đã đồng bộ clipboard từ \[Tên thiết bị\]"*.

*(Lưu ý: Giữ nguyên tên module Gradle `:app-host`, `:app-remote` và enum trong `:core-protocol` để không làm gãy cấu trúc code hiện tại).*

---

## 3. Đồng bộ Bộ nhớ đệm tự động 2 chiều (Real-time Auto Clipboard Sync)

### 3.1. Giải quyết giới hạn bảo mật của Android 10+

Từ Android 10 trở lên, hệ điều hành chặn ứng dụng chạy ngầm đọc `ClipboardManager` nếu không có focus cửa sổ. Để đạt được trải nghiệm **copy là tự đồng bộ ngay** ở cả 2 máy mà không cần root hay ADB, triển khai cơ chế kết hợp sau cho **cả `:app-host` và `:app-remote`**:

1. **Khi app đang mở (Foreground):**
   * Lắng nghe trực tiếp `ClipboardManager.addPrimaryClipChangedListener`. Khi có thay đổi, đọc text và gửi ngay gói `CLIPBOARD_SYNC`.
2. **Khi app chạy ngầm (Background - Cơ chế chính):**
   * Tạo một `ClipboardAccessibilityService` kế thừa `AccessibilityService` (khai báo trong Manifest với `accessibility_service_config.xml`).
   * Lắng nghe các sự kiện giao diện liên quan đến thao tác copy:
     * `TYPE_VIEW_CLICKED` (khi người dùng bấm nút có text/contentDescription chứa `"Copy"`, `"Sao chép"`, `"Cut"`, `"Cắt"`).
     * `TYPE_NOTIFICATION_STATE_CHANGED` / `TYPE_ANNOUNCEMENT` (khi hệ thống hiện thông báo/toast *"Copied to clipboard"* / *"Đã sao chép"*).
     * `TYPE_VIEW_TEXT_SELECTION_CHANGED` (debounce 600ms sau khi kết thúc chọn văn bản).
   * Khi phát hiện khả năng vừa có thao tác copy:
     * Tạo một **View trong suốt kích thước 1x1 pixel** bằng `WindowManager` với cờ `TYPE_ACCESSIBILITY_OVERLAY` (không cần xin thêm quyền vẽ đè phức tạp) và cho phép nhận focus trong khoảng **80–120ms**.
     * Ngay khi View nhận focus (`onWindowFocusChanged(true)`), gọi `ClipboardManager.primaryClip` để đọc nội dung text mới nhất.
     * Lập tức gỡ bỏ View 1x1 khỏi `WindowManager` (người dùng hoàn toàn không thấy nhấp nháy hay bị gián đoạn thao tác).
     * So sánh với nội dung clipboard đã đồng bộ trước đó; nếu khác thì gửi ngay gói tin `CLIPBOARD_SYNC` qua Bluetooth.
3. **Cơ chế chống lặp vô hạn (Echo Suppression - BẮT BUỘC):**
   * Khi nhận được gói `CLIPBOARD_SYNC(text)` từ máy kia:
     * Lưu `lastReceivedText = text` và `lastReceivedTime = System.currentTimeMillis()`.
     * Ghi `text` vào `ClipboardManager` cục bộ.
   * Khi chuẩn bị gửi `CLIPBOARD_SYNC(newText)` đi:
     * Nếu `newText == lastReceivedText` VÀ `(now - lastReceivedTime) < 3000L` (3 giây) -> **Bỏ qua, không gửi ngược lại**.
     * Nếu `newText.isBlank()` hoặc `newText == lastSentText` -> **Bỏ qua**.
4. **Cài đặt bật/tắt linh hoạt:**
   * Thêm công tắc **"Tự động đồng bộ Clipboard"** trong màn hình Cài đặt của cả 2 app. Nếu người dùng chưa bật dịch vụ Trợ năng (`AccessibilityService`), bấm vào công tắc sẽ hiện hộp thoại giải thích ngắn gọn và nút mở thẳng `Settings.ACTION_ACCESSIBILITY_SETTINGS`.

---

## 4. Cải tiến toàn diện Giao diện (UI/UX Overhaul - Material 3)

### 4.1. Design System chung cho cả 2 ứng dụng

* **Theme:** Áp dụng **Material 3** đầy đủ, hỗ trợ **Dynamic Color** trên Android 12+ (`dynamicDarkColorScheme` / `dynamicLightColorScheme`), fallback về bảng màu xanh dương hiện đại (Primary: `#0061A4`, Surface tint nhẹ) cho Android 10–11.
* **Dark / Light Mode:** Tự động theo hệ thống (không hardcode màu trắng/đen).
* **Bo góc & Khoảng cách:** Card bo góc `16.dp`–`24.dp`, nút bấm bo tròn (`CircleShape` hoặc `RoundedCornerShape(16.dp)`), padding thoáng (`16.dp`).

### 4.2. Thiết kế lại `SimLink Dialer` (`:app-remote`)

1. **Top App Bar tối giản:**
   * Hiển thị **Status Pill** nhỏ gọn ở giữa/trái: Chấm tròn màu (Xanh/Vàng/Đỏ) + Tên thiết bị SIM đang kết nối (ví dụ: `● Galaxy S23`). Chạm vào pill này để mở nhanh danh sách chọn thiết bị Bluetooth / kết nối lại.
   * Bên phải chỉ giữ 1 nút **Cài đặt (Settings)** (đưa nút Default Dialer, bật Auto Clipboard, chọn thiết bị vào màn hình Settings cho gọn).
2. **Tab Bàn phím (Dialpad) - Chuẩn Google Phone:**
   * Khu vực hiển thị số điện thoại ở nửa trên: Font chữ lớn (`32.sp`), căn giữa, hỗ trợ cuộn ngang khi số dài. Kèm 2 nút icon tinh tế ở 2 bên: nút **Bàn phím chữ (Keyboard)** để bật/tắt bàn phím hệ thống, và nút **Xóa (Backspace)** (nhấn giữ để xóa hết).
   * **Thanh chọn SIM (SIM Selector Chips):** Đặt gọn ngay trên bàn phím số (chỉ hiện khi máy SIM có >= 2 SIM), thiết kế dạng `SegmentedButton` hoặc `FilterChip` có icon SIM + tên nhà mạng.
   * **Lưới phím số 0–9, `*`, `#`:** Phím dạng hình tròn hoặc bo góc mềm (`TonalButton` màu `surfaceContainerHigh`), kèm chữ cái phụ (ABC, DEF...) dưới mỗi số, có phản hồi rung nhẹ (`HapticFeedbackType.TextHandleMove`) khi bấm.
   * **Hàng nút hành động dưới cùng:**
     * Ở giữa: Nút **Gọi** hình tròn/viên thuốc lớn màu xanh lá (`#2E7D32`).
     * Bên trái/phải: Nút **Mở Zalo** dạng `FilledTonalIconButton` bo tròn nổi bật.
3. **Tab Lịch sử (Call History):**
   * Thanh `FilterChip` cuộn ngang phía trên: `Tất cả`, `Máy này gọi`, `Máy SIM gọi`, `Gọi nhỡ`.
   * Mỗi mục cuộc gọi là một Card/Row thoáng mắt:
     * Avatar tròn (chữ cái đầu của tên danh bạ hoặc icon người).
     * Dòng 1: Tên danh bạ (in đậm) hoặc số điện thoại.
     * Dòng 2: Icon hướng gọi + Thời gian + Thời lượng + **Origin Badge** dạng pill nhỏ gọn có màu phân biệt nhẹ nhàng.
     * Bên phải: Nút icon **Zalo** nhỏ và nút **Gọi lại** một chạm.
4. **Giao diện Cuộc gọi đang diễn ra (Active Call Sheet / Screen):**
   * Khi đang gọi (`DIALING` / `OFFHOOK`), hiển thị `ModalBottomSheet` hoặc màn hình overlay toàn màn hình sang trọng:
     * Avatar lớn ở giữa, tên/số điện thoại, nhãn trạng thái (*Đang đổ chuông...* / bộ đếm thời gian `01:24`) và tên SIM đang dùng.
     * Cụm nút điều khiển dạng tròn lớn phía dưới: **Loa ngoài / Chọn nguồn âm thanh (Speaker/Bluetooth)** và nút **Kết thúc cuộc gọi** màu đỏ nổi bật.

### 4.3. Thiết kế lại `SimLink Hub` (`:app-host`)

1. **Hero Status Card (Thẻ trạng thái chính ở đầu màn hình):**
   * Card lớn đổi màu theo trạng thái:
     * Xanh lá nhạt khi đang kết nối với máy điều khiển (hiển thị tên thiết bị).
     * Xanh dương nhạt khi đang bật Service và chờ kết nối.
     * Xám khi Service đang tắt.
   * Tích hợp sẵn công tắc **Bật/Tắt Dịch vụ (Switch)** lớn ngay trong Card.
2. **Thẻ Thông tin SIM & Trạng thái nhanh:**
   * Hiển thị gọn danh sách SIM đang nhận diện (SIM 1, SIM 2) và trạng thái **Tự động đồng bộ Clipboard** (Đang bật / Cần cấp quyền).
3. **Khu vực Quyền hệ thống (Permissions):**
   * Chỉ hiển thị nổi bật dạng thẻ cảnh báo màu cam nếu **còn thiếu quyền** (kèm nút "Cấp quyền ngay"). Khi tất cả quyền đã cấp đủ, thu gọn lại thành 1 dòng trạng thái màu xanh *"Tất cả quyền đã sẵn sàng"*.
4. **Nhật ký hoạt động (Activity Log):**
   * Đưa vào dạng thẻ có thể **Thu gọn / Mở rộng (Expandable)** ở cuối màn hình để giao diện chính luôn sạch sẽ, không rối mắt.

---

## 5. Kế hoạch triển khai cho AI (Implementation Plan)

1. **Bước 1 (Rebranding):** Cập nhật `strings.xml` ở cả `:app-host` và `:app-remote` (đổi tên app thành `SimLink Hub` và `SimLink Dialer`, thay thế toàn bộ chữ "Máy A / Máy B" bằng tên thiết bị động hoặc "Máy SIM / Máy này").
2. **Bước 2 (Auto Clipboard Sync):**
   * Tạo `ClipboardAccessibilityService` và `AutoClipboardManager` (có cơ chế 1x1 focusable overlay + chống lặp 3 giây) tích hợp vào cả `:app-host` và `:app-remote`.
   * Khai báo `accessibility_service_config.xml` và đăng ký service trong `AndroidManifest.xml` của cả 2 app.
3. **Bước 3 (UI Overhaul):**
   * Cập nhật Theme Material 3 + Dynamic Color cho cả 2 app.
   * Thiết kế lại màn hình `Dialpad`, `CallHistory`, `ActiveCallOverlay`, `Settings` của `SimLink Dialer`.
   * Thiết kế lại Dashboard của `SimLink Hub` theo bố cục Hero Card + Permissions thu gọn + Expandable Log.
4. **Bước 4 (Kiểm thử):** Kiểm tra luồng copy 2 chiều khi app chạy ngầm (đảm bảo không bị vòng lặp vô hạn), kiểm tra UI ở cả Light Mode và Dark Mode.