# PHÂN CÔNG CÔNG VIỆC NHÓM 4 NGƯỜI — QUẢN LÝ THẺ (ADMIN/KHÁCH) & LÕI THUÊ/TRẢ XE ĐIỆN

**Đề tài:** Hệ thống Thẻ Thông Minh Quản lý Thuê Xe Điện & Trạm Đổi Pin Nhanh (`JavaCard E-Mobility System`)  
**Phạm vi hiện tại (cập nhật 04/12/2026):**
- **Vòng đời thẻ chuẩn (Admin & Khách hàng):** Admin phát hành thẻ (`cardUid` 8 byte + `PUK` riêng từng thẻ + hồ sơ + gói thành viên), khách hàng tự đăng ký PIN cá nhân lần đầu cắm thẻ; sai PIN 3 lần khóa thẻ (`6983`), Admin dùng PUK riêng mở khóa để khách tự đặt lại PIN mới; chỉ Admin có PUK mới đổi được hạng thẻ (`SET_TIER`).
- **Tính năng Lõi Thuê & Trả xe điện:** Lưu trực tiếp trạng thái thuê, mã xe, seri pin, thời gian nhận xe và tự tính cước (5.000 đ/block 15 phút) + chiết khấu hạng thẻ (**0% / 20% / 40%**) trên chip.
- **Đặc tả kỹ thuật tương ứng:** [`docs/superpowers/specs/2026-12-04-rental-core-design.md`](superpowers/specs/2026-12-04-rental-core-design.md)

---

## 1. Bảng phân công 4 thành viên

| Thành viên | Phần việc phụ trách | File code nắm giữ | Việc chính & Trọng tâm vấn đáp |
|---|---|---|---|
| **Người 1** | **Applet: Vòng đời Phát hành, Bảo mật PIN/PUK & Nhận xe** | - `applet/src/com/emobility/applet/EMobilityApplet.java`:<br>&nbsp;&nbsp;• Khai báo & `process()` (`dòng 1 – 268`)<br>&nbsp;&nbsp;• `handleGetStatus()` (`0x01`), `handleIssueCard()` (`0x02`), `handleCreatePin()`..`handleUnblockPin()` (`0x10..0x13`, `dòng 270 – 414`)<br>&nbsp;&nbsp;• `handleGetRentalState()` (`0x30`), `handleRentVehicle()` (`0x31`, `dòng 470 – 541`)<br>- Test: `Milestone1AppletTest.java` (case 1–3) & `RentalTest.java` (case 1) | - Sinh `cardUid` 8 byte bằng `RandomData`, lưu PUK riêng từng thẻ khi Admin gọi `ISSUE_CARD` (`isIssued=true, hasPin=false`).<br>- Chặn tạo PIN trên phôi trắng chưa phát hành (`6985`).<br>- Khi mở khóa PUK (`0x13`), gọi `userPin.resetAndUnblock()` + `hasPin=false` để khách tự đặt PIN mới.<br>- Ghi nguyên tử trạng thái thuê xe, mã xe, seri pin (`0x31`) và chặn thuê trùng (`6985`). |
| **Người 2** | **Applet: Số học 32-bit, Hồ sơ, Đổi hạng & Tính cước + Build `.cap`** | - `applet/src/com/emobility/applet/UInt32Util.java` (`dòng 1 – 147`)<br>- `applet/src/com/emobility/applet/EMobilityApplet.java`:<br>&nbsp;&nbsp;• `handleSetInfo()` (`0x20`), `handleGetInfo()` (`0x21`), `handleSetTier()` (`0x22`, `dòng 416 – 468`)<br>&nbsp;&nbsp;• `handleReturnVehicle()` (`0x33`, `dòng 543 – 612`)<br>- Test: `Milestone1AppletTest.java` (case 4) & `RentalTest.java` (case 2)<br>- Build: `build.xml`, `bin/build_cap.ps1` | - Cài đặt `UInt32Util` thuần `byte`/`short` xử lý số 32-bit `byte[4]` không tràn `short`.<br>- Tách `cardTier` khỏi `SET_INFO` để khách không tự nâng hạng VIP; chỉ Admin có PUK mới gọi được `SET_TIER (0x22)`.<br>- Tính thời lượng, block 15 phút, chiết khấu (`0% / 20% / 40%`) trong `ramScratch[32]`, xuất biên lai 22 byte (`0x33`) và build `build/emobility.cap`. |
| **Người 3** | **Backend: Kho Admin `StationStore`, Giao tiếp APDU & REST API** | - `kiosk/src/com/emobility/kiosk/StationStore.java` (`dòng 1 – 108`)<br>- `kiosk/src/com/emobility/kiosk/CardManager.java` (`dòng 1 – 504`)<br>- `kiosk/src/com/emobility/kiosk/KioskServerMain.java` (`dòng 1 – 372`)<br>- `kiosk/src/com/emobility/kiosk/MiniJson.java`<br>- Test: `Milestone1ApiTest.java`, `RentalTest.java` (case 3), `TestRunner.java` | - Lưu danh sách thẻ đã phát hành (`cardUid -> PUK`) trong `data/station-store.json`.<br>- Đóng gói APDU cho `ISSUE_CARD`, `SET_TIER`, `UNBLOCK_PIN`, `SET_INFO`, `RENT/RETURN_VEHICLE`, giải mã `cardUid` & biên lai 22B.<br>- Mở API Admin (`/api/admin/cards`, `/api/admin/issue`, `/api/admin/tier`, `/api/admin/unblock`) và API Thuê xe (`/api/rental*`), tách riêng `/api/state` của Khách hàng không lộ PUK. |
| **Người 4** | **Frontend: 2 trang tách biệt (Khách hàng `/` & Admin `/admin`) & Tài liệu** | - Trang Khách hàng: `kiosk/web/index.html`, `kiosk/web/app.js`<br>- Trang Quản trị viên: `kiosk/web/admin.html`, `kiosk/web/admin.js`<br>- Style chung: `kiosk/web/styles.css`<br>- Tài liệu: `docs/superpowers/specs/2026-12-04-rental-core-design.md`, `docs/BAO_CAO_LAN_1.md`, `README.md` | - Tách hẳn 2 màn hình riêng biệt: **Trạm Khách hàng (`/` )** không chứa bất kỳ nút Admin/PUK nào, và **Quầy Quản trị viên (`/admin`)** quản lý phôi trắng, phát hành thẻ + sinh PUK riêng, tra cứu `cardUid → PUK`, mở khóa & đổi hạng.<br>- Tự động đồng bộ trạng thái giữa 2 tab khi chuyển qua lại; giữ ngôn ngữ thân thiện + giữ bảng **APDU Inspector**. |

---

## 2. Chi tiết phần việc & Câu hỏi vấn đáp cho từng người

### Người 1 — Applet: Vòng đời Phát hành, Bảo mật PIN/PUK & Nhận xe (`INS 0x01..0x13`, `0x30`, `0x31`)
- **Hàm phụ trách:** `EMobilityApplet()`, `process()`, `handleGetStatus()` (16B), `handleIssueCard()` (`0x02`), `handleCreatePin()` (`0x10`), `handleVerifyPin()` (`0x11`), `handleChangePin()` (`0x12`), `handleUnblockPin()` (`0x13`), `handleGetRentalState()` (`0x30`), `handleRentVehicle()` (`0x31`).
- **Điểm cốt lõi trả lời giảng viên:**
  - Tại sao bỏ mã PUK cố định `"87654321"` và sinh `cardUid` 8 byte ngẫu nhiên (`RandomData.ALG_SECURE_RANDOM`)? Để **mỗi thẻ có 1 mã PUK riêng**, tránh lộ PUK hàng loạt nếu mất 1 thẻ.
  - Tại sao khi Admin phát hành (`0x02`) và khi mở khóa PUK (`0x13`), chip đặt `hasPin = false` (dùng `userPin.resetAndUnblock()`)? Để **Admin không bao giờ biết mã PIN của khách**, khách hàng tự đặt lại mã PIN cá nhân khi cắm thẻ tại Kiosk (`0x10`).
  - Tại sao `handleCreatePin` chặn `!isIssued`? Chống người lạ lấy phôi thẻ trắng tự ý kích hoạt không qua quầy Admin.

### Người 2 — Applet: Số học 32-bit (`UInt32Util`), Hồ sơ, Đổi hạng & Tính cước (`INS 0x20..0x22`, `0x33`)
- **File & Hàm phụ trách:** Toàn bộ `UInt32Util.java`; `handleSetInfo()` (`0x20`), `handleGetInfo()` (`0x21`), `handleSetTier()` (`0x22`), `handleReturnVehicle()` (`0x33`), `build.xml`.
- **Điểm cốt lõi trả lời giảng viên:**
  - **Chống tự nâng hạng VIP:** `SET_INFO` chỉ cho khách sửa 4 trường cơ bản và không chạm vào `cardTier`; muốn đổi hạng (`0 = Thường`, `1 = Vé tháng`, `2 = VIP`) bắt buộc phải gọi `SET_TIER (0x22)` kèm `adminPuk`.
  - **Vì sao viết `UInt32Util` & dùng `ramScratch[32]`?** Do Java Card 3.0.4 Classic không có `int`/`long`, phép toán 32-bit viết trên `byte[4]` (dịch/cộng/chia từng bit) không tràn `short` 16-bit, và tính nháp trong RAM `CLEAR_ON_DESELECT` giúp không ghi mòn EEPROM.
  - **Công thức tính cước:** `blocks = (durationSec == 0) ? 1 : (durationSec + 899) / 900`, `5.000 đ/block`, áp chiết khấu `0% / 20% / 40%` ngay trên chip và trả biên lai 22 byte.

### Người 3 — Backend: Kho Admin `StationStore`, Giao tiếp APDU & REST API
- **File phụ trách:** `StationStore.java`, `CardManager.java`, `KioskServerMain.java`, `MiniJson.java`, `Milestone1ApiTest.java`, `RentalTest.java` (API), `TestRunner.java`.
- **Điểm cốt lõi trả lời giảng viên:**
  - **Admin biết PUK từng thẻ bằng cách nào?** Lúc phát hành (`/api/admin/issue`), Backend gọi `ISSUE_CARD` nhận về `cardUid` 8 byte rồi lưu `{ cardUid -> PUK, hồ sơ, hạng }` vào `StationStore` (`data/station-store.json`). Khi cắm thẻ bị khóa ở màn hình Admin, Backend đọc `cardUid` từ `GET_STATUS` (`0x01`) để tra đúng PUK riêng của thẻ đó.
  - **Phân tách dữ liệu API:** `/api/state` phục vụ Khách hàng không bao giờ trả `puk`; chỉ `/api/admin/cards` phía Quản trị viên mới tra cứu được.
  - Hỗ trợ song song `jCardSim 3.0.4` và `PC/SC` thật, chuyển đổi `uint32` Big-Endian (`writeUint32` / `readUint32`), giải mã biên lai 22B và hỗ trợ `simulatedMinutes` để demo nhanh.

### Người 4 — Frontend: 2 trang tách biệt (Khách hàng `/` & Admin `/admin`) & Tài liệu
- **File phụ trách:** `index.html`, `app.js`, `admin.html`, `admin.js`, `styles.css`, `docs/`.
- **Điểm cốt lõi trả lời giảng viên:**
  - Tách hẳn 2 ứng dụng web riêng biệt trên cùng Backend: **Kiosk Khách hàng (`http://localhost:8090/`)** hoàn toàn sạch, không có nút Admin/phôi trắng/PUK và khóa ô Hạng thành viên; **Quầy Quản trị viên (`http://localhost:8090/admin`)** chuyên trách cấp thẻ, tra `cardUid → PUK`, mở khóa và đổi hạng.
  - Quy trình trực quan theo đúng trạng thái thẻ từ chip: Phôi trắng → Admin cấp phát → Khách tự đặt PIN lần đầu → Đăng nhập PIN → Thuê/Trả xe & Biên lai → Khóa 3 lần → Admin tra `cardUid` mở khóa → Khách tự đặt lại PIN mới.
  - Ngôn ngữ giao diện thân thiện người dùng cuối, giữ nguyên **APDU Inspector** phục vụ vấn đáp kỹ thuật.

---

## 3. Kịch bản Demo 4 bước trước giảng viên (Mở 2 tab song song)

Mở sẵn 2 tab trình duyệt: **Tab Admin (`http://localhost:8090/admin`)** và **Tab Khách hàng (`http://localhost:8090/`)**:

1. **Bước 1 — Admin cấp thẻ mới tại `/admin` (Người 4 thao tác, Người 3 & Người 1 giải thích):**
   - Trên tab **Admin**: bấm **Phôi thẻ trắng mới** → nhập thông tin khách khai báo, chọn gói **Vé tháng (Giảm 20%)**, bấm **Sinh PUK ngẫu nhiên** → **Phát hành thẻ cho khách**.
   - Chỉ bảng danh sách đã lưu `Card UID → Mã PUK riêng` và `ISSUE_CARD (80 02 ...)` trả về 8 byte `cardUid`.
2. **Bước 2 — Khách hàng kích hoạt & tự đặt PIN lần đầu tại `/` (Người 4 & Người 1):**
   - Chuyển sang tab **Khách hàng (`/`)** → giao diện tự đồng bộ hiển thị **Tạo mã PIN cá nhân của bạn** (kèm gói `Vé tháng` đã đăng ký).
   - Khách tự nhập mã PIN (VD: `246810`) → gọi `CREATE_PIN (80 10 ...)` → đăng nhập bằng `246810`.
3. **Bước 3 — Khách thuê & trả xe tính cước trên chip tại `/` (Người 2 & Người 3):**
   - Sang tab **Thuê & Trả xe điện** → bấm **Nhận xe này** (`EV-HN-001`) → bấm **Rút thẻ → Cắm thẻ → Đăng nhập lại `246810`** để chứng minh trạng thái thuê còn nguyên trên EEPROM (`GET_RENTAL_STATE 80 30`).
   - Chọn **+65 phút** → bấm **Xác nhận trả xe** → chip tự tính `5 × 5.000 đ = 25.000 đ`, giảm 20% còn **20.000 đ** qua `RETURN_VEHICLE (80 33 ...)`.
4. **Bước 4 — Khóa thẻ 3 lần sai, Admin mở khóa bằng PUK riêng & Khách tự đặt PIN mới (Cả nhóm):**
   - Trên tab **Khách hàng**: Đăng xuất → bấm **Thử PIN sai** 3 lần → thẻ khóa (`6983`), màn hình Khách hàng không lộ PUK hay nút Admin.
   - Chuyển qua tab **Admin (`/admin`)**: hệ thống tự khớp `Card UID` đang cắm và hiện `PUK riêng` → bấm **Điền PUK** → **Mở khóa & Cho khách đặt lại PIN** (`UNBLOCK_PIN 80 13 ...`).
   - Quay lại tab **Khách hàng (`/`)**: khách tự nhập PIN mới (VD: `135790`) → đăng nhập lại thành công, hồ sơ và hạng `Vé tháng` vẫn giữ nguyên 100%!
