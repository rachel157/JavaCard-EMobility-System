# Đặc tả Kỹ thuật: Quản lý Vòng đời Thẻ (Admin/Khách hàng) & Lõi Thuê/Trả Xe Điện trên Chip

- **Ngày cập nhật:** 2026-12-04
- **Phạm vi:** Phiên bản hoàn chỉnh phần **Quản lý thẻ (Admin cấp phát + PUK riêng theo UID + Khách tự đặt PIN)** kết hợp **Lõi Mượn/Trả xe điện & Tính cước/chiết khấu trên chip** trên nhánh `main`.
- **Tài liệu tổng thể liên quan:** [2026-11-25-javacard-emobility-design.md](2026-11-25-javacard-emobility-design.md) · [BAO_CAO_LAN_1.md](../../BAO_CAO_LAN_1.md)

---

## 1. Luồng Nghiệp vụ Chuẩn (5 Giai đoạn)

1. **Đăng ký & Phát hành tại Quầy Quản trị viên (`ISSUE_CARD 0x02`):**
   - Khách hàng khai báo thông tin (`Mã KH`, `Họ tên`, `Ngày sinh`, `CCCD/GPLX`) và chọn gói (`Thường 0%`, `Vé tháng 20%`, `VIP 40%`).
   - Admin cắm phôi thẻ trắng, hệ thống sinh **mã PUK 8 số riêng cho thẻ** (hoặc Admin tự nhập) → chip sinh **`cardUid` 8 byte ngẫu nhiên**, lưu `adminPuk`, `cardTier`, `infoBuf` vào EEPROM (`isIssued = true`, `hasPin = false`).
   - Backend lưu bản ghi `{ cardUid, customerId, fullName, dob, idNumber, tier, tierName, puk, issuedAt }` vào `data/station-store.json` để Admin tra cứu theo `cardUid`.
2. **Kích hoạt lần đầu tại Kiosk (`CREATE_PIN 0x10`):**
   - Khách hàng tự cắm thẻ mới nhận vào chế độ **Khách hàng** → Kiosk nhận biết `isIssued = true, hasPin = false` → buộc khách tự đặt mã PIN cá nhân (4–8 chữ số). Phôi trắng chưa qua Admin sẽ bị từ chối (`6985`).
3. **Đăng nhập, Hồ sơ & Đổi PIN (`VERIFY_PIN 0x11`, `SET_INFO 0x20`, `CHANGE_PIN 0x12`):**
   - Nhập sai PIN 3 lần tự động khóa thẻ (`SW = 6983`). Chế độ Khách hàng **không hiển thị mã PUK**.
   - Khách hàng chỉ được cập nhật 4 trường thông tin cá nhân cơ bản, **không thể tự nâng hạng thành viên** (`cardTier` tách riêng khỏi `infoBuf`).
4. **Mượn / Trả xe điện & Tính cước trên chip (`0x30`, `0x31`, `0x33`):**
   - Toàn bộ trạng thái thuê (`rentalStatus`, `checkoutTs`, `vehicleId`, `batterySerial`) lưu nguyên tử trên EEPROM.
   - Khi trả xe, chip dùng `UInt32Util` tính thời lượng, block 15 phút (`5.000 đ/block`, tối thiểu 1 block) và chiết khấu theo `cardTier` (**0% / 20% / 40%**) trên `ramScratch[32]`, xuất biên lai 22 byte.
5. **Hỗ trợ sau phát hành tại Quầy Admin (`UNBLOCK_PIN 0x13`, `SET_TIER 0x22`):**
   - Admin cắm thẻ bị khóa → hệ thống đọc công khai `cardUid` → tra đúng `PUK` riêng của thẻ từ `StationStore`.
   - `UNBLOCK_PIN (0x13)` kiểm tra đúng PUK riêng → gọi `userPin.resetAndUnblock()` và đặt `hasPin = false` (giữ nguyên toàn bộ hồ sơ, hạng thẻ và trạng thái thuê xe) để **khách hàng tự đặt lại mã PIN mới** khi cắm vào Kiosk.
   - `SET_TIER (0x22)` yêu cầu `adminPuk` để nâng/hạ hạng thẻ cho khách.

---

## 2. Thiết kế Tầng Chip (On-Card Applet)

### 2.1. Các tệp mã nguồn Applet
- [`applet/src/com/emobility/applet/UInt32Util.java`](../../../applet/src/com/emobility/applet/UInt32Util.java) (147 dòng): Số học 32-bit unsigned trên `byte[4]` Big-Endian (`setZero`, `setShort`, `isZero`, `copy`, `compare`, `add`, `addShort`, `sub`, `mulShort`, `divShort`).
- [`applet/src/com/emobility/applet/EMobilityApplet.java`](../../../applet/src/com/emobility/applet/EMobilityApplet.java) (612 dòng): Toàn bộ vòng đời thẻ, PIN/PUK, hồ sơ, phân hạng và nghiệp vụ thuê/trả xe.

### 2.2. Bố trí bộ nhớ EEPROM & RAM tạm trên Applet

| Vùng nhớ | Biến | Kích thước / Kiểu | Vai trò |
|---|---|---|---|
| **EEPROM** | `userPin`, `adminPuk` | `OwnerPIN(3,8)`, `OwnerPIN(5,8)` | PIN chủ thẻ (tối đa 3 lần sai) & PUK riêng từng thẻ (tối đa 5 lần sai) |
| **EEPROM** | `cardUid` | `byte[8]` | Định danh 8 byte sinh bằng `RandomData.ALG_SECURE_RANDOM` lúc phát hành |
| **EEPROM** | `isIssued`, `hasPin`, `hasInfo`, `cardTier` | `boolean` × 3, `byte` | Cờ vòng đời thẻ và phân hạng (`0 = Thường`, `1 = Vé tháng`, `2 = VIP`) |
| **EEPROM** | `infoBuf`, `infoLen` | `byte[128]`, `short` | `[1B idLen][id][1B nameLen][name][1B dobLen][dob][1B cccdLen][cccd]` |
| **EEPROM** | `rentalStatus`, `checkoutTs`, `vehicleIdBuf`, `batterySerialBuf` | `byte`, `byte[4]`, `byte[20]`, `byte[20]` | Trạng thái thuê xe điện lưu bền vững |
| **Transient RAM** | `ramScratch` | `byte[32]` (`CLEAR_ON_DESELECT`) | `0..3`: `durationSec`, `4..7`: `blocks`, `8..11`: `grossFee`, `12..15`: `discountAmt`, `16..19`: `finalFee`, `20..27`: `mulScratch`, `28..31`: `temp32` |

### 2.3. Bảng Đặc tả Lệnh APDU (`CLA = 0x80`)

| Lệnh | `INS` | C-APDU Data | R-APDU Data | Mã trạng thái (`SW`) |
|---|---|---|---|---|
| `GET_STATUS` | `0x01` | *(Trống)* | **16 byte:** `[isIssued, hasPin, pinTries, isValidated, hasInfo, cardTier, rentalStatus, pukTries, 8B cardUid]` | `9000` |
| `ISSUE_CARD` | `0x02` | `[1B pukLen(8)][8B puk][1B tier][4 trường info][tùy chọn 8B hostSeed]` | **`[8B cardUid]`** | `9000`, `6985` (đã phát hành), `6A80`, `6A84` |
| `LOGOUT` | `0x03` | *(Trống)* | *(Trống)* | `9000` |
| `CREATE_PIN` | `0x10` | `pinBytes` (4..8 chữ số) | *(Trống)* | `9000`, `6985` (chưa phát hành hoặc đã có PIN), `6A80` |
| `VERIFY_PIN` | `0x11` | `pinBytes` | *(Trống)* | `9000`, `63Cx`, `6983` (đã khóa), `6985` |
| `CHANGE_PIN` | `0x12` | `[1B oldLen][oldPin][1B newLen][newPin]` | *(Trống)* | `9000`, `63Cx`, `6983` |
| `UNBLOCK_PIN` | `0x13` | `[8B puk]` | *(Trống — đặt `hasPin=false` để khách đặt PIN mới)* | `9000`, `63Cx`, `6983` (khóa PUK), `6985` |
| `SET_INFO` | `0x20` | `[1B idLen][id][1B nameLen][name][1B dobLen][dob][1B cccdLen][cccd]` | *(Trống — giữ nguyên `cardTier`)* | `9000`, `6982`, `6A84` |
| `GET_INFO` | `0x21` | *(Trống)* | `[1B cardTier]` + `infoBuf` | `9000`, `6982`, `6A88` |
| `SET_TIER` | `0x22` | `[1B newTier][8B puk]` | *(Trống)* | `9000`, `63Cx`, `6983`, `6985`, `6A80` |
| `GET_RENTAL_STATE` | `0x30` | *(Trống)* | `[1B status][4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial]` | `9000`, `6982` |
| `RENT_VEHICLE` | `0x31` | `[4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial]` | *(Trống)* | `9000`, `6982`, `6985`, `6A80` |
| `RETURN_VEHICLE` | `0x33` | `[4B returnTs]` | **Biên lai 22 byte:** `[4B durationSec][4B blocks][1B tier][1B discountPct][4B grossFee][4B discountAmt][4B finalFee]` | `9000`, `6982`, `6985`, `6A80` |

---

## 3. Kiosk Backend & Giao diện Web

- [`StationStore.java`](../../../kiosk/src/com/emobility/kiosk/StationStore.java) (108 dòng): Lưu danh sách thẻ đã phát hành theo `cardUid` vào `data/station-store.json`.
- [`CardManager.java`](../../../kiosk/src/com/emobility/kiosk/CardManager.java): Quản lý khay nhiều thẻ ảo (`VirtualCardSlot`) trong RAM (cho phép rút/cắm chuyển qua lại nhiều thẻ giả lập), bổ sung 8 byte `hostSeed` khi `ISSUE_CARD` để `jCardSim` luôn sinh `cardUid` khác nhau cho từng thẻ, cùng các lệnh `setTier`, `unblockPin`, `getCardStatus` 16B.
- [`KioskServerMain.java`](../../../kiosk/src/com/emobility/kiosk/KioskServerMain.java): Thêm `GET /api/admin/cards`, `POST /api/admin/issue`, `POST /api/admin/tier`, `POST /api/admin/unblock`, `POST /api/card/select-sim`; định tuyến `/` → `index.html` và `/admin` → `admin.html`; giữ `/api/state` sạch (không lộ PUK sang phía Khách hàng).
- **2 giao diện tách biệt hoàn toàn trên cùng Backend:**
  - **Trạm Khách hàng (`/` — [`index.html`](../../../kiosk/web/index.html) · [`app.js`](../../../kiosk/web/app.js)):** Hoàn toàn không chứa công cụ Admin hay PUK; chỉ hiển thị kích hoạt đặt PIN lần đầu, đăng nhập PIN, xem/sửa hồ sơ cơ bản (khóa đổi hạng), Thuê/Trả xe điện và `APDU Inspector`.
  - **Quầy Quản trị viên (`/admin` — [`admin.html`](../../../kiosk/web/admin.html) · [`admin.js`](../../../kiosk/web/admin.js)):** Giao diện riêng cho nhân viên để lắp phôi trắng, phát hành thẻ + sinh PUK ngẫu nhiên, tra cứu `cardUid → PUK`, mở khóa PIN, nâng/hạ hạng thẻ và `APDU Inspector`.
- [`styles.css`](../../../kiosk/web/styles.css): Giao diện dùng chung phong cách tối giản, ngôn ngữ thân thiện người dùng cuối.

---

## 4. Kiểm thử (`ant clean all`)

- [`Milestone1AppletTest.java`](../../../test/src/com/emobility/test/suites/Milestone1AppletTest.java): Test phát hành thẻ (`ISSUE_CARD`), chặn `CREATE_PIN` trên phôi trắng, khóa PIN 3 lần sai, Admin `UNBLOCK_PIN` bằng PUK riêng cho phép khách tự đặt PIN mới, chặn khách tự nâng hạng & Admin `SET_TIER`.
- [`Milestone1ApiTest.java`](../../../test/src/com/emobility/test/suites/Milestone1ApiTest.java): Test end-to-end HTTP API (`admin/issue` → `admin/cards` → `pin/create` → khóa 3 lần → `admin/unblock` → `pin/create` mới → `pin/verify` → `admin/tier`).
- [`RentalTest.java`](../../../test/src/com/emobility/test/suites/RentalTest.java): Test thuê/trả xe, bền vững EEPROM và tính cước chiết khấu `0% / 20% / 40%`.
