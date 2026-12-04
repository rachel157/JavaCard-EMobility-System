# Đặc tả Kỹ thuật Tính năng Lõi: Quản lý Mượn / Trả Xe Điện & Tính Cước trên Chip

- **Ngày cập nhật:** 2026-12-04
- **Phạm vi:** Giai đoạn Demo Tính năng Lõi (nối tiếp Milestone 1 trên nhánh `main`)
- **Tài liệu tổng thể liên quan:** [2026-11-25-javacard-emobility-design.md](2026-11-25-javacard-emobility-design.md) · [BAO_CAO_LAN_1.md](../../BAO_CAO_LAN_1.md)

---

## 1. Mục tiêu & Phạm vi Chức năng

Bổ sung hoàn chỉnh luồng nghiệp vụ **Quản lý Mượn/Trả xe điện, Mã xe, Seri pin, Thời gian nhận xe và Tự động tính cước + chiết khấu theo hạng thẻ trực tiếp trên vi xử lý thẻ Java Card**, đồng thời kết nối End-to-End với Kiosk Backend (Java SE JDK 8) và giao diện Web Kiosk Tab 2 (`Thuê & Trả xe điện`).

### Điểm trọng tâm kỹ thuật
1. **Toàn bộ logic trạng thái & tính tiền chạy trên chip:** Máy trạm Kiosk chỉ gửi thời điểm nhận xe (`checkoutTs`) và thời điểm trả xe (`returnTs`); việc lưu giữ trạng thái thuê, tính thời lượng, làm tròn block 15 phút, áp đơn giá và tính chiết khấu theo hạng thẻ đều do Applet tự thực thi.
2. **Tuân thủ Java Card 3.0.4 Classic:** Không sử dụng `int`, `long`, `float`, `String`, `java.util.*`. Mọi giá trị Unix timestamp và tiền VND đều xử lý bằng số nguyên không dấu 32-bit (`byte[4]` Big-Endian) qua lớp tiện ích [`UInt32Util.java`](../../../applet/src/com/emobility/applet/UInt32Util.java).
3. **Bảo vệ EEPROM & Chống rút thẻ đột ngột:**
   - Trạng thái thuê lưu bền vững trong EEPROM được cập nhật nguyên tử bằng `JCSystem.beginTransaction()` / `commitTransaction()`.
   - Các phép tính cước trung gian chạy hoàn toàn trong vùng RAM tạm `ramScratch[32]` (`CLEAR_ON_DESELECT`) để tránh ghi mòn EEPROM.
4. **Kiểm soát truy cập:** Mọi lệnh đọc trạng thái, nhận xe và trả xe đều yêu cầu `hasPin && userPin.isValidated()` (nếu chưa xác thực PIN trả `SW = 0x6982`).

---

## 2. Thiết kế Tầng Chip (On-Card Applet)

### 2.1. Các tệp mã nguồn Applet
- [`applet/src/com/emobility/applet/UInt32Util.java`](../../../applet/src/com/emobility/applet/UInt32Util.java) (147 dòng): Tiện ích số học 32-bit unsigned trên `byte[4]` Big-Endian:
  - `setZero`, `setShort`, `isZero`, `copy`, `compare`
  - `add`, `addShort`, `sub`
  - `mulShort` (nhân nhị phân dịch-cộng với hệ số `short`, không tràn 16-bit)
  - `divShort` (chia nhị phân từng bit với số chia `<= 16383`, trả phần dư)
- [`applet/src/com/emobility/applet/EMobilityApplet.java`](../../../applet/src/com/emobility/applet/EMobilityApplet.java) (535 dòng): Bổ sung các trường EEPROM, RAM tạm, điều phối APDU và 3 hàm xử lý nghiệp vụ thuê/trả xe.

### 2.2. Bố trí bộ nhớ EEPROM & RAM tạm trên Applet

| Vùng nhớ | Biến | Kích thước / Kiểu | Vai trò |
|---|---|---|---|
| **EEPROM** | `rentalStatus` | `byte` (1B) | `0x00` = Rảnh (`RENTAL_IDLE`), `0x01` = Đang thuê (`RENTAL_ACTIVE`) |
| **EEPROM** | `checkoutTs` | `byte[4]` (4B) | Unix timestamp (giây, uint32 Big-Endian) lúc nhận xe |
| **EEPROM** | `vehicleIdBuf`, `vehicleIdLen` | `byte[20]`, `short` | Mã xe đang thuê (1..20 byte UTF-8, VD: `EV-HN-001`) |
| **EEPROM** | `batterySerialBuf`, `batterySerialLen` | `byte[20]`, `short` | Mã seri pin gắn kèm xe (1..20 byte UTF-8, VD: `BAT-2026-0001`) |
| **Transient RAM** | `ramScratch` | `byte[32]` (`CLEAR_ON_DESELECT`) | `0..3`: `durationSec`, `4..7`: `blocks`, `8..11`: `grossFee`, `12..15`: `discountAmt`, `16..19`: `finalFee`, `20..27`: `mulScratch` (8B), `28..31`: `temp32` (4B) |

### 2.3. Quy tắc tính cước & chiết khấu trên chip

- **Đơn giá & Khung thời gian:**
  - `BLOCK_SECONDS = 900` (1 block = 15 phút = 900 giây).
  - `RATE_PER_BLOCK = 5000` (5.000 VND / block).
- **Công thức tính trên chip (`handleReturnVehicle`):**
  1. `durationSec = returnTs - checkoutTs` (yêu cầu `returnTs >= checkoutTs`, ngược lại trả `0x6A80`).
  2. Quy đổi số block (làm tròn lên, tối thiểu 1 block):
     - Nếu `durationSec == 0` → `blocks = 1`.
     - Ngược lại → `blocks = (durationSec + 899) / 900`.
  3. Cước gốc: `grossFee = blocks * 5000`.
  4. Chiết khấu theo `cardTier` đang lưu trên EEPROM:
     - `0` (**Thường**): `0%`
     - `1` (**Vé tháng**): `20%` (`DISCOUNT_MONTHLY`)
     - `2` (**VIP**): `40%` (`DISCOUNT_VIP`)
  5. Tiền giảm: `discountAmt = (grossFee * discountPct) / 100`.
  6. Tổng thanh toán: `finalFee = grossFee - discountAmt`.

### 2.4. Bảng Đặc tả Lệnh APDU Mới & Mở Rộng (`CLA = 0x80`)

*(Các lệnh `0x03`, `0x10..0x13`, `0x20`, `0x21` giữ nguyên tương thích ngược với Milestone 1; `INS 0x32` được giữ chỗ cho `SWAP_BATTERY` ở bước tiếp theo).*

| Lệnh | `INS` | `P1 / P2` | C-APDU Data | R-APDU Data | Mã trạng thái (`SW`) |
|---|---|---|---|---|---|
| `GET_STATUS` *(mở rộng)* | `0x01` | `00 / 00` | *(Trống)* | `[hasPin, pinTries, isValidated, hasInfo, cardTier, rentalStatus]` (6B) | `9000` |
| `GET_RENTAL_STATE` | `0x30` | `00 / 00` | *(Trống)* | `[1B status][4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial]` | `9000`, `6982` (chưa xác thực PIN) |
| `RENT_VEHICLE` | `0x31` | `00 / 00` | `[4B checkoutTs][1B vehLen][vehId (1..20B)][1B batLen][batSerial (1..20B)]` | *(Trống)* | `9000`, `6982`, `6985` (đang thuê xe khác), `6A80` (sai độ dài mã xe/pin), `6700` (sai `Lc`) |
| `RETURN_VEHICLE` | `0x33` | `00 / 00` | `[4B returnTs]` | **Biên lai 22 byte:** `[4B durationSec][4B blocks][1B cardTier][1B discountPct][4B grossFee][4B discountAmt][4B finalFee]` | `9000`, `6982`, `6985` (chưa thuê xe), `6A80` (`returnTs < checkoutTs`), `6700` (`Lc != 4`) |

---

## 3. Thiết kế Kiosk Backend & Frontend (Tab 2)

### 3.1. Lớp giao tiếp thẻ & Server API (`kiosk/src/com/emobility/kiosk/`)
- [`CardManager.java`](../../../kiosk/src/com/emobility/kiosk/CardManager.java):
  - Mở rộng `getCardStatus()` đọc thêm byte thứ 6 (`rentalStatus`, `renting`, `discountPercent`).
  - Thêm `getRentalState()`, `rentVehicle(vehicleId, batterySerial, checkoutTs)`, `returnVehicle(returnTs)` cùng hàm trợ giúp `writeUint32`, `readUint32`, `tierDiscount`.
- [`KioskServerMain.java`](../../../kiosk/src/com/emobility/kiosk/KioskServerMain.java):
  - Khởi tạo danh sách 4 xe mẫu tại trạm (`EV-HN-001`..`EV-HN-004` kèm mã seri pin `BAT-2026-0001`..`0004`).
  - Mở rộng `GET /api/state` trả thêm `fleet` và `rental` (khi đã xác thực PIN).
  - Thêm 3 endpoint REST:
    - `GET /api/rental`: đọc trạng thái thuê trực tiếp từ EEPROM (`INS 0x30`).
    - `POST /api/rental/rent`: nhận `{ vehicleId, batterySerial, checkoutTs? }`, gửi `INS 0x31` và trả state mới.
    - `POST /api/rental/return`: nhận `{ returnTs? }` hoặc `{ simulatedMinutes? }` (nếu không truyền thì dùng thời gian thực `>= checkoutTs`), gửi `INS 0x33` và trả `{ receipt, state }`.

### 3.2. Giao diện Web Kiosk (`kiosk/web/`)
- [`index.html`](../../../kiosk/web/index.html), [`app.js`](../../../kiosk/web/app.js), [`styles.css`](../../../kiosk/web/styles.css):
  - Thêm ô trạng thái **Thuê xe** (`#stRental`) trên thanh trạng thái tổng quan.
  - Kích hoạt **Tab 2: Thuê & Trả xe điện** (`#tabRentLive`):
    - Khóa thao tác nếu chưa đăng nhập PIN (có nút quay lại Tab PIN hoặc nạp nhanh thẻ mẫu).
    - Hiển thị thẻ trạng thái đọc từ EEPROM (`Rảnh 0x00` / `Đang thuê 0x01`, `Mã xe`, `Seri pin`, `Thời gian nhận xe`, nút `Đọc lại từ EEPROM`).
    - Khi rảnh: hiển thị danh sách xe tại trạm để bấm **Nhận xe này**.
    - Khi đang thuê: hiển thị form trả xe kèm pill chọn nhanh thời lượng mô phỏng (`Thời gian thực`, `+15 phút`, `+30 phút`, `+65 phút`, `+2h15p`) hoặc ô nhập số phút tùy chỉnh.
    - Hiển thị khung **Biên lai cước phí từ R-APDU (22 byte)** sau khi trả xe thành công.

---

## 4. Kiểm thử & Lộ trình Tích hợp Kế tiếp

### 4.1. Bộ kiểm thử tự động
- [`test/src/com/emobility/test/suites/RentalTest.java`](../../../test/src/com/emobility/test/suites/RentalTest.java) (đăng ký trong [`TestRunner.java`](../../../test/src/com/emobility/test/TestRunner.java)):
  1. Kiểm tra ràng buộc xác thực (`0x6982`), máy trạng thái (`0x6985`), bền vững EEPROM qua `sim.reset()` + `selectApplet()`, chặn `returnTs < checkoutTs` (`0x6A80`).
  2. Kiểm tra tính cước & chiết khấu trên chip cho cả 3 hạng thẻ: **Thường 0%** (`0s` → 1 block = `5.000 đ`), **Vé tháng 20%** (`901s` → 2 block = `10.000 đ`, giảm `2.000 đ` còn `8.000 đ`), **VIP 40%** (`3900s` → 5 block = `25.000 đ`, giảm `10.000 đ` còn `15.000 đ`).
  3. Kiểm tra luồng HTTP API End-to-End (`/api/card/sample` → `/api/rental/rent` → `/api/rental` → `/api/rental/return` với `simulatedMinutes = 65`).

### 4.2. Ghi chú nâng cấp lên Milestone 2 (Bản hoàn thiện 8 chức năng)
Khi mở rộng từ **Rental Core** hiện tại sang **Milestone 2 đầy đủ** (theo [`2026-11-25-javacard-emobility-design.md`](2026-11-25-javacard-emobility-design.md)):
- Bổ sung `INS 0x32 (SWAP_BATTERY)` đối chiếu `batterySerialBuf` và cộng Eco-Points (`>= 15%`).
- Tích hợp kiểm tra số dư ví tối thiểu khi thuê (`>= 10.000 VND`) và trừ tiền ví nguyên tử khi trả xe.
- Thêm `16B challenge` vào C-APDU và `txSeq + newBalance + 128B rsaSig` vào R-APDU cho `0x31` và `0x33`, đồng thời ghi `TransactionLog` xoay vòng 5 bản ghi.
