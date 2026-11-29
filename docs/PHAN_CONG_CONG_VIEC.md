# PHÂN CÔNG CÔNG VIỆC NHÓM 4 NGƯỜI — MILESTONE 1 (BÁO CÁO LẦN 1)

**Đề tài:** Hệ thống Thẻ Thông Minh Quản lý Thuê Xe Điện & Trạm Đổi Pin Nhanh (JavaCard E-Mobility System)  
**Phạm vi Milestone 1:** Hoàn thiện ý tưởng & đặc tả hệ thống, lên giao diện phần mềm Kiosk tổng thể (4 phân khu), lập trình Applet quản lý mã PIN (Tạo, Kiểm tra, Đổi PIN, giới hạn khóa sau 3 lần sai + Mở khóa PUK) và Lưu/Đọc thông tin chủ thẻ bền vững trên EEPROM.

---

## 1. Bảng phân công 4 thành viên (Milestone 1)

| Thành viên | Phần việc phụ trách | File code nắm giữ | Việc cần làm & Trả lời vấn đáp |
|---|---|---|---|
| **Người 1** | **Applet: Quản lý PIN & Bảo mật thẻ** | - Nửa đầu `applet/src/com/emobility/applet/EMobilityApplet.java` (`INS 0x01..0x13`, dòng 1 – 285)<br>- Test PIN trong `test/src/com/emobility/test/suites/Milestone1AppletTest.java` (dòng 1 – 100) | - Khởi tạo Applet, `OwnerPIN` cho PIN (tối đa 3 lần sai) & PUK (`87654321`).<br>- Code 6 lệnh: `GET_STATUS`, `LOGOUT`, `CREATE_PIN`, `VERIFY_PIN` (sai 3 lần khóa thẻ `6983`), `CHANGE_PIN`, `UNBLOCK_PIN`. |
| **Người 2** | **Applet: Lưu/Đọc EEPROM & Đóng gói `.cap`** | - Nửa sau `applet/src/com/emobility/applet/EMobilityApplet.java` (`INS 0x20, 0x21`, dòng 287 – 348)<br>- Test Info trong `test/src/com/emobility/test/suites/Milestone1AppletTest.java` (dòng 101 – 156)<br>- `build.xml`, `bin/build_cap.ps1` | - Thiết kế vùng nhớ `infoBuf[128]` lưu Hạng thẻ, Mã KH, Họ tên, Ngày sinh, CCCD.<br>- Code 2 lệnh `SET_INFO (0x20)` (dùng `JCSystem.beginTransaction` chống rút thẻ đột ngột) & `GET_INFO (0x21)`.<br>- Cấu hình build file `build/emobility.cap`. |
| **Người 3** | **Backend: Giao tiếp Thẻ (APDU) & Server API** | - `kiosk/src/com/emobility/kiosk/CardManager.java`<br>- `kiosk/src/com/emobility/kiosk/KioskServerMain.java`<br>- `kiosk/src/com/emobility/kiosk/MiniJson.java`<br>- `test/src/com/emobility/test/suites/Milestone1ApiTest.java` | - Kết nối thẻ ảo `jCardSim` & đầu đọc thẻ thật `PC/SC`.<br>- Đóng gói dữ liệu tiếng Việt UTF-8 thành mảng byte gửi lệnh `CommandAPDU` xuống thẻ và dịch mã lỗi `SW`.<br>- Mở các cổng API (`/api/pin/*`, `/api/info`, `/api/traces`) cho giao diện gọi. |
| **Người 4** | **Frontend: Giao diện Kiosk 4 phân khu & Báo cáo** | - `kiosk/web/index.html`<br>- `kiosk/web/styles.css`<br>- `kiosk/web/app.js`<br>- `docs/BAO_CAO_LAN_1.md`, `README.md` | - Thiết kế giao diện tổng thể 4 Tab (Tab 1 chạy thật với thẻ; Tab 2, 3, 4 thiết kế khung giao diện cho Lần 2) + Bảng theo dõi lệnh `C-APDU / R-APDU`.<br>- Xử lý sự kiện nút bấm trong `app.js` (khóa ô nhập khi thẻ bị khóa `6983`, hiện ô nhập PUK).<br>- Viết báo cáo đặc tả hệ thống. |

---

## 2. Chi tiết phần việc & Câu hỏi vấn đáp cho từng người

### Người 1 — Applet: Quản lý PIN & Bảo mật thẻ
- **Hàm phụ trách trong `EMobilityApplet.java`:**
  - `EMobilityApplet()` (Hàm tạo khởi tạo `userPin` tối đa 3 lần thử, `adminPuk` mặc định `"87654321"`).
  - `handleGetStatus()` (`INS 0x01`), `INS_LOGOUT` (`0x03`).
  - `handleCreatePin()` (`INS 0x10`), `handleVerifyPin()` (`INS 0x11`), `handleChangePin()` (`INS 0x12`), `handleUnblockPin()` (`INS 0x13`).
- **Điểm cốt lõi để trả lời giảng viên:**
  - Bộ đếm số lần nhập sai của `OwnerPIN` nằm trong EEPROM nên rút thẻ đột ngột không thể reset gian lận số lượt thử.
  - Khi nhập sai 3 lần (`userPin.getTriesRemaining() == 0`), Applet trả về `SW_PIN_LOCKED (0x6983)`.
  - Khi mở khóa bằng PUK (`handleUnblockPin`), hàm `userPin.update(...)` vừa ghi mã PIN mới vừa tự động khôi phục số lượt thử về `3/3` mà không làm mất dữ liệu trong `infoBuf`.

### Người 2 — Applet: Lưu/Đọc EEPROM & Đóng gói `.cap`
- **Hàm phụ trách trong `EMobilityApplet.java` & Build:**
  - Khai báo vùng nhớ `infoBuf[128]`, `infoLen`, `cardTier`, `hasInfo`.
  - `handleSetInfo()` (`INS 0x20`) và `handleGetInfo()` (`INS 0x21`).
  - Cấu hình `build.xml` biên dịch mã JavaCard ra file `build/emobility.cap`.
- **Điểm cốt lõi để trả lời giảng viên:**
  - Cấu trúc đóng gói 5 trường trong `infoBuf[128]`: `[1B Tier][1B idLen][Mã KH][1B nameLen][Họ tên UTF-8][1B dobLen][Ngày sinh][1B cccdLen][CCCD]`.
  - Bắt buộc kiểm tra `userPin.isValidated()` trước khi cho phép đọc/ghi (nếu chưa đăng nhập PIN sẽ chặn ngay với `SW = 0x6982`).
  - Sử dụng `JCSystem.beginTransaction()` và `JCSystem.commitTransaction()` khi chép dữ liệu vào `infoBuf` để đảm bảo tính nguyên tử (chống hỏng dữ liệu khi rút thẻ đột ngột).

### Người 3 — Backend: Giao tiếp Thẻ (APDU) & Server API
- **File phụ trách:** `CardManager.java`, `KioskServerMain.java`, `MiniJson.java`, `Milestone1ApiTest.java`.
- **Điểm cốt lõi để trả lời giảng viên:**
  - Cơ chế chuyển đổi linh hoạt giữa thẻ ảo `jCardSim 3.0.4` và đầu đọc thẻ vật lý `PC/SC` (`javax.smartcardio`).
  - Cách đóng gói chuỗi tiếng Việt sang mảng `byte[]` chuẩn `UTF-8` để truyền qua `CommandAPDU` (`0x80 0x20 ...`) và bóc tách mảng byte từ `ResponseAPDU` (`0x80 0x21 ...`) ngược lại thành chuỗi tiếng Việt.
  - Cơ chế bắt mã trạng thái `SW` (`9000`, `63C2`, `63C1`, `6983`, `6982`) và ghi log trực tiếp từng gói `C-APDU / R-APDU` để gửi lên giao diện.

### Người 4 — Frontend: Giao diện Kiosk 4 phân khu & Báo cáo
- **File phụ trách:** `index.html`, `styles.css`, `app.js`, `docs/BAO_CAO_LAN_1.md`.
- **Điểm cốt lõi để trả lời giảng viên:**
  - Thiết kế tổng thể 4 phân khu của trạm Kiosk: Tab 1 (PIN & Thông tin thẻ) hoạt động thật 100% với chip ở Milestone 1; Tab 2 (Thuê xe), Tab 3 (Đổi pin), Tab 4 (Ví & Log 5 GD) là khung giao diện thiết kế cho giai đoạn 2.
  - Tự động cập nhật mô hình thẻ nhựa trên màn hình (màu sắc theo hạng thẻ Thường / Vé tháng / VIP, huy hiệu số lượt thử PIN, khóa form nhập PIN và bật khung khôi phục PUK khi thẻ bị khóa `6983`).

---

## 3. Cách phối hợp & Demo trước giảng viên (4 bước)

1. **Người 4 (Giao diện & Báo cáo):** Trình bày ý tưởng đề tài, giới thiệu giao diện Kiosk 4 phân khu và bấm thao tác demo trên màn hình.
2. **Người 1 (Applet PIN):** Giải thích khi demo tới đoạn **Tạo PIN, Nhập sai 3 lần khóa thẻ (`6983`), Đổi PIN và Mở khóa PUK** (cơ chế `OwnerPIN` trên chip).
3. **Người 2 (Applet EEPROM):** Giải thích khi demo tới đoạn **Lưu & Đọc thông tin chủ thẻ, rút thẻ cắm lại không mất dữ liệu** (cấu trúc `infoBuf[128]` và giao dịch nguyên tử `JCSystem`).
4. **Người 3 (Backend & APDU):** Chỉ vào **Bảng APDU Monitor** bên phải màn hình, giải thích cách máy tính đóng gói tiếng Việt UTF-8 thành gói `C-APDU` gửi xuống thẻ qua `jCardSim`/`PC-SC` và nhận về `R-APDU`.
