# PHÂN CÔNG CÔNG VIỆC NHÓM 4 NGƯỜI — MILESTONE 1 & LÕI THUÊ/TRẢ XE ĐIỆN

**Đề tài:** Hệ thống Thẻ Thông Minh Quản lý Thuê Xe Điện & Trạm Đổi Pin Nhanh (`JavaCard E-Mobility System`)  
**Phạm vi hiện tại (cập nhật 04/12/2026):**
- **Milestone 1 (Đã hoàn thành):** Xác thực PIN/PUK (khóa sau 3 lần sai `6983`, mở khóa PUK `87654321`), Lưu/Đọc thông tin chủ thẻ & hạng thẻ trên EEPROM, Kiosk nền + APDU Inspector.
- **Tính năng Lõi mới (Đã hoàn thành):** **Quản lý Mượn/Trả xe điện, Mã xe, Seri pin, Thời gian nhận xe & Tự động tính cước + chiết khấu theo hạng thẻ trực tiếp trên chip** (`UInt32Util.java` + `INS 0x30, 0x31, 0x33` + Kiosk Tab 2 + `RentalTest`).
- **Đặc tả kỹ thuật tương ứng:** [`docs/superpowers/specs/2026-12-04-rental-core-design.md`](superpowers/specs/2026-12-04-rental-core-design.md)

---

## 1. Bảng phân công 4 thành viên

| Thành viên | Phần việc phụ trách | File code nắm giữ | Việc chính & Trọng tâm vấn đáp |
|---|---|---|---|
| **Người 1** | **Applet: Bảo mật PIN/PUK & Trạng thái Mượn xe trên chip** | - `applet/src/com/emobility/applet/EMobilityApplet.java`:<br>&nbsp;&nbsp;• Khai báo & `process()` (`dòng 1 – 327`, gồm `INS 0x01..0x13`)<br>&nbsp;&nbsp;• `handleGetRentalState()` & `handleRentVehicle()` (`INS 0x30, 0x31`, `dòng 391 – 461`)<br>- Test: `Milestone1AppletTest.java` (`dòng 56 – 122`) & `RentalTest.java` (`dòng 76 – 127`) | - Khởi tạo `OwnerPIN` (PIN 3 lần sai khóa `6983`, PUK `87654321`), mở rộng `GET_STATUS` trả 6 byte (gồm `rentalStatus`).<br>- Cài đặt `INS 0x30 (GET_RENTAL_STATE)` và `INS 0x31 (RENT_VEHICLE)`: kiểm tra PIN (`6982`), chặn thuê trùng (`6985`), ghi nguyên tử `checkoutTs`, `vehicleId`, `batterySerial` vào EEPROM. |
| **Người 2** | **Applet: Số học 32-bit, Hồ sơ EEPROM, Tính cước & Build `.cap`** | - `applet/src/com/emobility/applet/UInt32Util.java` (`dòng 1 – 147`)<br>- `applet/src/com/emobility/applet/EMobilityApplet.java`:<br>&nbsp;&nbsp;• `handleSetInfo()` & `handleGetInfo()` (`INS 0x20, 0x21`, `dòng 329 – 389`)<br>&nbsp;&nbsp;• `handleReturnVehicle()` (`INS 0x33`, `dòng 463 – 535`)<br>- Test: `Milestone1AppletTest.java` (`dòng 124 – 154`) & `RentalTest.java` (`dòng 129 – 186`)<br>- Build: `build.xml`, `bin/build_cap.ps1` | - Xây dựng lớp `UInt32Util` thuần `byte`/`short` xử lý số 32-bit `byte[4]` (timestamp & VND) không tràn `short`.<br>- Cài đặt `INS 0x20/0x21` lưu `infoBuf[128]` và `INS 0x33 (RETURN_VEHICLE)` tính thời lượng, block 15 phút (5.000 đ/block), chiết khấu (`0% / 20% / 40%`) trong `ramScratch[32]`, trả biên lai 22 byte và đóng gói `build/emobility.cap`. |
| **Người 3** | **Backend: Giao tiếp APDU, Mã hóa gói 32-bit & REST API** | - `kiosk/src/com/emobility/kiosk/CardManager.java` (`dòng 1 – 423`, gồm `getRentalState()`, `rentVehicle()`, `returnVehicle()`, `writeUint32`/`readUint32`)<br>- `kiosk/src/com/emobility/kiosk/KioskServerMain.java` (`dòng 1 – 293`, gồm `createDefaultFleet()`, `/api/rental*`, `buildState()`)<br>- `kiosk/src/com/emobility/kiosk/MiniJson.java`<br>- Test: `Milestone1ApiTest.java`, `RentalTest.java` (`dòng 188 – 229`), `TestRunner.java` | - Kết nối thẻ ảo `jCardSim 3.0.4` & đầu đọc thật `PC/SC` (`javax.smartcardio`).<br>- Đóng gói chuỗi UTF-8 & timestamp `uint32` Big-Endian gửi `CommandAPDU`, giải mã biên lai 22 byte từ `ResponseAPDU`, dịch mã `SW` và ghi log APDU.<br>- Mở API `/api/rental`, `/api/rental/rent`, `/api/rental/return` (hỗ trợ `simulatedMinutes` để demo nhanh). |
| **Người 4** | **Frontend: Giao diện Kiosk 4 phân khu, Tab Thuê/Trả xe & Tài liệu** | - `kiosk/web/index.html` (`dòng 1 – 474`, gồm Tab 1, **Tab 2 `#tabRentLive` dòng 303 – 410**, Tab 3–4, APDU Inspector)<br>- `kiosk/web/app.js` (`dòng 1 – 566`, gồm `formatVnd/Ts/Duration`, `renderRental()`, handler Tab 2)<br>- `kiosk/web/styles.css` (`dòng 1 – 677`, pill thời lượng & bảng biên lai `.receipt-card`)<br>- `docs/superpowers/specs/2026-12-04-rental-core-design.md`, `docs/BAO_CAO_LAN_1.md`, `README.md` | - Thiết kế giao diện Kiosk Offline (Tab 1 & Tab 2 chạy thật trên chip; Tab 3 & Tab 4 khung cho giai đoạn sau).<br>- Xây dựng luồng UX Tab 2: khóa khi chưa nhập PIN, hiển thị trạng thái thuê đọc từ EEPROM, chọn xe nhận xe, chọn mốc thời lượng demo và hiển thị biên lai 22 byte.<br>- Tổng hợp spec, phân công và kịch bản demo nhóm. |

---

## 2. Chi tiết phần việc & Câu hỏi vấn đáp cho từng người

### Người 1 — Applet: Bảo mật PIN/PUK & Trạng thái Mượn xe (`INS 0x01..0x13`, `0x30`, `0x31`)
- **Hàm phụ trách trong `EMobilityApplet.java`:**
  - `EMobilityApplet()` (`dòng 106–124`): khởi tạo `userPin`, `adminPuk` (`"87654321"`), các mảng EEPROM (`rentalStatus`, `checkoutTs[4]`, `vehicleIdBuf[20]`, `batterySerialBuf[20]`) và `ramScratch[32]`.
  - `process()` (`dòng 131–181`) và `handleGetStatus()` (`dòng 208–217`, trả 6 byte gồm `rentalStatus`).
  - `handleCreatePin()` (`0x10`), `handleVerifyPin()` (`0x11`), `handleChangePin()` (`0x12`), `handleUnblockPin()` (`0x13`).
  - `handleGetRentalState()` (`0x30`, `dòng 393–412`) và `handleRentVehicle()` (`0x31`, `dòng 416–461`).
- **Điểm cốt lõi để trả lời giảng viên:**
  - Bộ đếm số lần nhập sai của `OwnerPIN` nằm trong EEPROM nên rút thẻ đột ngột không thể reset gian lận; sai 3 lần trả `SW_PIN_LOCKED (0x6983)`, mở khóa PUK bằng `userPin.update(...)` khôi phục lượt thử về `3/3` và giữ nguyên cả `infoBuf` lẫn trạng thái thuê xe.
  - Tại sao `handleRentVehicle` kiểm tra `rentalStatus != RENTAL_IDLE` (trả `0x6985` nếu đang thuê xe khác) và bọc việc ghi `checkoutTs`, `vehicleIdBuf`, `batterySerialBuf`, `rentalStatus = 1` trong `JCSystem.beginTransaction()` / `commitTransaction()`.
  - Cấu trúc phản hồi Length-Prefixed của `INS 0x30`: `[1B status][4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial]`.

### Người 2 — Applet: Số học 32-bit (`UInt32Util`), Hồ sơ EEPROM & Tính cước trên chip (`INS 0x20, 0x21, 0x33`)
- **File & Hàm phụ trách:**
  - `UInt32Util.java` (`dòng 1–147`): `setZero`, `setShort`, `isZero`, `copy`, `compare`, `add`, `addShort`, `sub`, `mulShort`, `divShort`.
  - `EMobilityApplet.java`: `handleSetInfo()` (`0x20`), `handleGetInfo()` (`0x21`) và `handleReturnVehicle()` (`0x33`, `dòng 466–534`).
  - Build: `build.xml`, `bin/build_cap.ps1` (xuất và xác minh bytecode `build/emobility.cap`).
- **Điểm cốt lõi để trả lời giảng viên:**
  - **Tại sao phải viết `UInt32Util`?** Chuẩn Java Card 3.0.4 Classic mặc định chỉ có `byte` và `short` (tối đa `32.767`), không đủ chứa Unix timestamp (~1,79 tỷ) hay tiền cước VND (`> 32.767 đ`). `UInt32Util` xử lý số không dấu 32-bit trên mảng `byte[4]` bằng phép dịch/cộng/chia từng bit nên không bao giờ tràn `short` và không cấp phát bộ nhớ động (`new`).
  - **Tại sao dùng `ramScratch[32]` (`CLEAR_ON_DESELECT`)?** Để tính toán trung gian (`durationSec`, `blocks`, `grossFee`, `discountAmt`, `finalFee`) ngay trên RAM nhanh, giảm hao mòn EEPROM và tự xóa trắng khi rút thẻ.
  - **Công thức tính cước trên chip:** `blocks = (durationSec == 0) ? 1 : (durationSec + 899) / 900`, đơn giá `5.000 đ/block`, áp dụng chiết khấu trực tiếp từ `cardTier` trên EEPROM (**Thường 0%**, **Vé tháng 20%**, **VIP 40%**), rồi xóa trạng thái thuê nguyên tử và trả biên lai 22 byte.

### Người 3 — Backend: Giao tiếp Thẻ (APDU) & Server API
- **File phụ trách:** `CardManager.java`, `KioskServerMain.java`, `MiniJson.java`, `Milestone1ApiTest.java`, `RentalTest.java` (API test), `TestRunner.java`.
- **Điểm cốt lõi để trả lời giảng viên:**
  - Chuyển đổi linh hoạt giữa `jCardSim 3.0.4` và đầu đọc vật lý `PC/SC` (`javax.smartcardio`) mà không sửa code nghiệp vụ.
  - Cách chuyển đổi `long` ở Java SE sang 4 byte Big-Endian (`writeUint32`) khi gọi `INS 0x31 / 0x33` và giải mã 22 byte biên lai từ `R-APDU` (`readUint32`) trong `returnVehicle()`.
  - Cơ chế `POST /api/rental/return`: khi demo với `simulatedMinutes`, Backend chỉ tính `returnTs = checkoutTs + simulatedMinutes * 60` rồi gửi xuống chip (`INS 0x33`); toàn bộ phép tính block, giá gốc và chiết khấu vẫn do chip thực hiện và trả về.

### Người 4 — Frontend: Giao diện Kiosk, Tab Thuê/Trả xe & Tài liệu
- **File phụ trách:** `index.html`, `styles.css`, `app.js`, `docs/superpowers/specs/2026-12-04-rental-core-design.md`, `docs/BAO_CAO_LAN_1.md`, `README.md`.
- **Điểm cốt lõi để trả lời giảng viên:**
  - Kiến trúc giao diện Kiosk 4 phân khu: Tab 1 (PIN/PUK & Hồ sơ) và Tab 2 (Thuê & Trả xe điện) kết nối trực tiếp với chip; Tab 3 (Đổi pin & Eco-Points) và Tab 4 (Ví điện tử & Nhật ký 5 GD) là khung giao diện cho chặng hoàn thiện.
  - Cách Tab 2 (`renderRental()` trong `app.js`) đồng bộ 100% theo trạng thái EEPROM của chip: chưa nhập PIN thì khóa thao tác; đang `0x00` hiện danh sách 4 xe trạm; đang `0x01` hiện thông tin xe/pin/thời gian nhận xe đọc từ chip + thanh chọn thời lượng mô phỏng; trả xe xong hiện ngay biên lai 22 byte kèm log gói `C-APDU / R-APDU` bên phải.

---

## 3. Cách phối hợp & Kịch bản Demo trước giảng viên (4 bước)

1. **Người 4 (Giao diện & Kịch bản tổng thể):** Chạy `.\bin\start_kiosk.ps1` → mở `http://localhost:8090`, giới thiệu tổng quan Kiosk & thanh trạng thái (`Kết nối`, `Mã PIN`, `Phiên`, `EEPROM`, `Thuê xe`), bấm **Nạp thẻ mẫu** (PIN `123456`, Hạng **Vé tháng -20%**), chuyển sang Tab **Thuê & Trả xe điện** và thao tác demo.
2. **Người 1 (Applet Bảo mật & Nhận xe):** Giải thích quy trình xác thực `OwnerPIN` (3 lần sai khóa `6983`, mở khóa PUK) và lúc bấm **Nhận xe này** (`EV-HN-001` / `BAT-2026-0001`): chỉ vào lệnh `RENT_VEHICLE (80 31 ...)` trên APDU Inspector, rồi bấm **Rút thẻ → Cắm thẻ → Nhập PIN** để chứng minh trạng thái thuê vẫn còn nguyên trên EEPROM qua lệnh `GET_RENTAL_STATE (80 30)`.
3. **Người 2 (Applet Số học 32-bit & Tính cước):** Khi bấm chọn mốc **+65 phút (5 block)** và bấm **Trả xe & Tính cước trên chip**, giải thích `UInt32Util` xử lý `byte[4]` không tràn `short`, cách tính 5 block × 5.000 đ = 25.000 đ, tự động trừ 20% (-5.000 đ) còn **20.000 đ** ngay trên chip (có thể đổi hạng thẻ ở Tab 1 sang **VIP -40%** rồi test lại ra **15.000 đ**).
4. **Người 3 (Backend & APDU Monitor):** Chỉ vào **APDU Inspector** bên phải màn hình, giải thích cách Backend đóng gói Unix timestamp 4 byte, gửi lệnh `80 33 00 00 04 ...`, nhận về đúng **22 byte R-APDU** biên lai và trả JSON lên Web UI; đồng thời minh chứng toàn bộ bộ test tự động (`ant all` → 8/8 PASS + `.cap` verified).
