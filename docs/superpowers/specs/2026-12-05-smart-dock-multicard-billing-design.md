# Thiết kế: Kiosk Tự động (Smart Dock), 2 Khe đọc độc lập & Tính cước theo từng phút trên Chip

**Ngày:** 2026-12-05
**Phạm vi:** `EMobilityApplet` (JavaCard 3.0.4), `CardManager`, `StationStore`, `KioskServerMain`, giao diện Khách hàng (`/`) & Quản trị viên (`/admin`), bộ kiểm thử tự động (`RentalTest`, `Milestone1ApiTest`).

---

## 1. Mục tiêu & Lý do (Intent & Why)

Hệ thống hiện đã chạy luồng cấp phát thẻ -> tạo/đăng nhập PIN -> thuê/trả xe cơ bản, nhưng khi trải nghiệm thực tế phát sinh 4 vấn đề nghiệp vụ cần giải quyết đồng bộ:

1. **Chống gian lận giờ thuê:** Giao diện Khách hàng (`/`) hiện cho chọn/nhập `simulatedMinutes` và API `/api/rental/rent`, `/api/rental/return` vẫn nhận `checkoutTs`/`returnTs`/`simulatedMinutes` từ client. Cần ép 100% dùng đồng hồ Server để khách thuê bao lâu tính tiền bấy nhiêu.
2. **Tính sát theo thời gian thuê thực tế:** Chuyển đơn giá trên chip từ block 15 phút (`5.000 đ / 15 phút`) sang **tính theo từng phút (`400 đ / phút`, làm tròn lên từng phút, tối thiểu 1 phút = `400 đ`)** để khi chạy theo thời gian thực, tiền cước phản ánh sát thời lượng thuê và chia chiết khấu `20%` / `40%` luôn chẵn đồng.
3. **Nghiệp vụ Kiosk tự động (Smart Dock) & Kho xe toàn trạm:** Cần quản lý trạng thái 4 xe dùng chung trong `StationStore` để 2 thẻ không thể thuê cùng 1 xe, đồng thời bổ sung bước kiểm tra trụ khóa & đối chiếu mã pin thực tế tại hộc đọc khi trả xe.
4. **Tách 2 khe đọc độc lập & khóa theo từng thẻ:** Cơ chế khóa hiện tại dùng chung 1 khe đọc duy nhất (`activeSlot` + `holder`), khiến khi Admin cắm `Thẻ #2` thì Khách hàng không thể cắm `Thẻ #1`. Cần tách 2 khe đọc riêng cho `/` và `/admin`, chỉ khóa khi 2 bên chọn cắm **cùng một thẻ** (hoặc dùng chung 1 đầu đọc vật lý PC/SC duy nhất).

---

## 2. Goals, Non-Goals & Anti-Goals

### Goals
- **Chip JavaCard (`EMobilityApplet`):** Đổi hằng số cước sang `60` giây / `400 đ` mỗi phút (làm tròn lên, tối thiểu 1 phút), giữ nguyên cấu trúc R-APDU biên lai `22 byte`, biên dịch và verify lại `build/emobility.cap`.
- **2 khe đọc độc lập (`CardManager`):** `customer` và `admin` mỗi bên có trạng thái cắm thẻ riêng (`slotId`, `connected`, `mode`, `pcscReader`), dùng chung danh sách `virtualSlots` (tối đa 20 thẻ ảo trong RAM). Một thẻ chỉ được cắm ở tối đa 1 bên tại một thời điểm.
- **100% đồng hồ Server trên Web & HTTP API:** Xóa UI chọn/nhập thời lượng thuê ở `/`; `POST /api/rental/rent` và `POST /api/rental/return` luôn lấy `System.currentTimeMillis() / 1000L` của Server, bỏ qua mọi `checkoutTs`, `returnTs`, `simulatedMinutes` gửi từ client.
- **Kho xe toàn trạm (`StationStore`):** Lưu trạng thái 4 xe (`EV-HN-001`..`EV-HN-004`: `available` / `rented`, `rentedByUid`, `rentedAt`) bền vững vào `data/station-store.json`. Chặn thuê trùng xe ở cả UI lẫn API; trang `/admin` xem được bảng trạng thái đội xe và có nút **Giải phóng xe** để xử lý xe kẹt từ thẻ phiên cũ.
- **Smart Dock Verification khi trả xe:** Màn hình trả xe trên `/` mô phỏng bước kiểm tra trụ khóa & hộc pin: yêu cầu xác nhận xe đã vào trụ và đối chiếu `dockBatterySerial` (mặc định điền sẵn mã pin của chuyến đi nhưng cho phép đổi thử sang mã pin khác để kiểm chứng trường hợp trả sai pin bị từ chối). Backend so khớp với `batterySerial` đọc từ EEPROM trước khi gọi `0x33 RETURN_VEHICLE`.
- **Giữ nguyên APDU Inspector** trên cả `/` và `/admin`, gắn thêm nhãn phía gọi (`customer` / `admin`) cho mỗi dòng trace để dễ quan sát khi 2 bên hoạt động song song.

### Non-Goals
- Chưa triển khai Ví điện tử (số dư, nạp tiền, trừ tiền tự động trên chip) hay lịch sử 5 giao dịch trên EEPROM (Tab 4 giữ trạng thái *Sắp ra mắt*).
- Chưa triển khai Đổi pin giữa chuyến & tích điểm Eco-Points (Tab 3 giữ trạng thái *Sắp ra mắt*).
- Chưa triển khai chữ ký số RSA/HMAC xác thực timestamp giữa PC và thẻ vật lý.

### Anti-Goals
- Không cho phép khách hàng trên `/` tự chọn/nhập giờ thuê hoặc trả xe khi mã pin đặt vào hộc không khớp `batterySerial` trên chip.
- Không cho phép 2 bên cắm đồng thời cùng 1 thẻ (`slotId` / `cardUid`).
- Không cho phép 2 thẻ khác nhau thuê cùng 1 chiếc xe đang ở trạng thái `rented`.
- Không làm giảm độ ổn định của `ant clean all` (CAP verify + toàn bộ test suites phải đạt 100%).

---

## 3. Ràng buộc kỹ thuật (Constraints)
- **JavaCard 3.0.4 SDK + JDK 8:** Applet biên dịch `-source 1.7`, không dùng `int`, mọi phép tính cước tiếp tục dùng `UInt32Util` 32-bit không dấu trên `ramScratch`.
- **Không thêm thư viện bên ngoài:** `StationStore` tiếp tục dùng `MiniJson` và lưu vào `data/station-store.json`.
- **Giao tiếp 2 trang `/` và `/admin`:** Tiếp tục dùng header `X-Kiosk-Side` (`customer` | `admin`) và đồng bộ tức thời qua `BroadcastChannel("emobility-kiosk-sync")` + `window.focus`. Với các request không gửi `X-Kiosk-Side` (như một số test cũ gọi tuần tự), mặc định gán về ngữ cảnh `"default"` (hoặc `"customer"`) để không phá tương thích ngược.

---

## 4. Các phương án đã cân nhắc (Approaches)

| Quyết định | Các phương án đã cân nhắc | Lựa chọn chốt & Lý do |
|---|---|---|
| **Kiểm soát nhận/trả xe** | (1) Kiosk tự động / Smart Dock (trụ khóa + cảm biến pin + kho xe chung)<br>(2) Nhân viên `/admin` duyệt thủ công từng lượt nhận & trả | **Chọn (1):** Đúng mô hình trạm tự phục vụ e-mobility; giữ trải nghiệm khách hàng liền mạch trên `/` mà vẫn chống thuê trùng xe và trả sai pin. |
| **Nguồn thời gian thuê** | (A) Chuyển nút tua thời gian trạm sang `/admin` để demo<br>(B) 100% thời gian thực của Server trên web, bỏ hoàn toàn mô phỏng giờ | **Chọn (B):** Đảm bảo nguyên tắc "thuê bao nhiêu tính tiền bấy nhiêu", không có cơ chế chỉnh giờ giả trên web; các mốc thời gian dài vẫn được kiểm chứng ở tầng APDU trong `RentalTest`. |
| **Đơn giá trên chip** | (1) Giữ block 15 phút (`5.000 đ / 15 phút`, không sửa applet)<br>(2) Tính sát theo từng phút (`400 đ / phút`, sửa `EMobilityApplet` & build lại `.cap`) | **Chọn (2):** Phản ánh sát thời lượng thuê thực tế ngay từ phút thứ 2 (`61s` -> `2 phút = 800 đ`); `400 đ` chia hết `20%` (`80 đ`) và `40%` (`160 đ`) không lẻ đồng; giữ nguyên R-APDU 22 byte. |
| **Phạm vi khóa thẻ** | (1) Khóa toàn bộ 1 đầu đọc dùng chung (hiện tại)<br>(2) Tách 2 khe đọc độc lập (`customer`, `admin`), khóa theo từng thẻ (`slotId` / `cardUid`) | **Chọn (2):** Admin có thể cắm `Thẻ #2` song song với Khách cắm `Thẻ #1`; chỉ chặn khi 2 bên chọn cắm cùng 1 thẻ (hoặc cùng 1 đầu đọc PC/SC vật lý). |

---

## 5. Thiết kế chi tiết từng thành phần

### 5.1. Chip JavaCard — `EMobilityApplet.java`
- Cập nhật hằng số đơn giá:
  - `BLOCK_SECONDS = (short) 60` *(1 phút = 60 giây — giữ tên hoặc đặt alias rõ nghĩa `BILLING_UNIT_SECONDS`)*
  - `RATE_PER_BLOCK = (short) 400` *(400 VND / phút)*
  - Giữ nguyên `DISCOUNT_MONTHLY = 20` (20%) và `DISCOUNT_VIP = 40` (40%).
- Công thức trong `handleReturnVehicle`:
  - `durationSec = returnTs - checkoutTs`
  - `billedMinutes = (durationSec == 0) ? 1 : (durationSec + 59) / 60`
  - `grossFee = billedMinutes * 400`
  - `discountAmt = (grossFee * discountPct) / 100`
  - `finalFee = grossFee - discountAmt`
- **Định dạng R-APDU giữ nguyên 22 byte:**
  `[4B durationSec][4B billedMinutes][1B cardTier][1B discountPct][4B grossFee][4B discountAmt][4B finalFee]`
- Ví dụ kiểm chứng:
  - `0s` -> `1 phút`: Thường `400 đ`, Vé tháng `320 đ`, VIP `240 đ`.
  - `61s` -> `2 phút`: Thường `800 đ`, Vé tháng `640 đ`, VIP `480 đ`.
  - `3900s` (`65 phút`): `grossFee = 26.000 đ`; Thường `26.000 đ`, Vé tháng `20.800 đ`, VIP `15.600 đ`.

### 5.2. Hai khe đọc độc lập & Khóa theo từng thẻ — `CardManager.java`
- Tách trạng thái đầu đọc theo từng phía qua lớp nội bộ `ReaderContext` (map 2 ngữ cảnh chính `"customer"` và `"admin"`, plus fallback `"customer"` khi header `X-Kiosk-Side` bị bỏ trống):
  - Mỗi `ReaderContext` giữ: `mode` (`"sim"` | `"pcsc"`), `selectedSlot` (`VirtualCardSlot`), `simConnected`, `pcscCard`, `pcscChannel`, `activeReader`.
  - Khay thẻ ảo `virtualSlots` (tối đa 20 `VirtualCardSlot`) là **dùng chung** cho cả 2 phía.
  - Mỗi `VirtualCardSlot` lưu thêm `holderSide` (`"none"` | `"customer"` | `"admin"`):
    - Khi phía `S` gọi `connect(side)` hoặc `selectVirtualCard(target, side)` trên slot `X`:
      - Nếu `X.holderSide` đang là phía khác (`!"none".equals(X.holderSide) && !X.holderSide.equals(S)`): từ chối với lỗi rõ ràng (`"Thẻ <slotId> đang được cắm tại <bên kia>. Vui lòng chọn thẻ khác hoặc rút thẻ bên đó trước!"`).
      - Nếu phía `S` đang cắm một slot cũ `Y` (`Y != X`): reset `Y.sim`, đặt `Y.holderSide = "none"` trước khi cắm `X` và đặt `X.holderSide = S`.
    - Khi phía `S` gọi `disconnect(side)`: reset `selectedSlot.sim`, đặt `selectedSlot.holderSide = "none"`, `ctx.simConnected = false`.
    - Khi phía `S` gọi `resetBlankCard(side)` (chủ yếu từ Admin tạo phôi mới): chỉ thao tác trên `ctx` của phía `S`, tạo/tái sử dụng phôi trắng không bị phía kia giữ, **không làm ngắt kết nối thẻ mà phía kia đang cắm**.
  - Chế độ `pcsc`: nếu phía kia đang giữ đúng tên đầu đọc `activeReader` đó, chặn kết nối trùng đầu đọc vật lý với thông báo rõ ràng.
- Danh sách `listVirtualCards(side)` trả về mỗi slot kèm:
  - `slotId`, `cardUid`, `label`, `active` (đang được chọn ở `side`), `connected` (đang cắm ở `side`), `holderSide` (`"none" | "customer" | "admin"`), `busyByOther` (`boolean`).
- Toàn bộ phương thức APDU (`getCardStatus`, `issueCard`, `createPin`, `verifyPin`, `changePin`, `unblockPin`, `logout`, `readInfo`, `saveInfo`, `setTier`, `getRentalState`, `rentVehicle`, `returnVehicle`) nhận tham số `side` để định tuyến đúng `ReaderContext` của phía gọi (giữ overload không `side` gọi mặc định `"customer"` cho tương thích).
- APDU trace trong `traces` gắn thêm trường `"side"` (`"customer"` | `"admin"`).

### 5.3. Kho xe toàn trạm & Kiểm tra Smart Dock — `StationStore.java` & `KioskServerMain.java`
- Mở rộng `StationStore` lưu thêm danh sách `fleet` (khởi tạo mặc định 4 xe: `EV-HN-001` / `BAT-2026-0001` 96%, `EV-HN-002` / `BAT-2026-0002` 92%, `EV-HN-003` / `BAT-2026-0003` 89%, `EV-HN-004` / `BAT-2026-0004` 98%) trong `data/station-store.json`:
  - Mỗi xe có các trường: `vehicleId`, `model`, `batterySerial`, `batterySoc`, `status` (`"available"` | `"rented"`), `rentedByUid`, `rentedByName`, `rentedAt`.
  - Phương thức nguyên tử (`synchronized`): `listFleet()`, `markVehicleRented(vehicleId, cardUid, ownerName, ts)`, `markVehicleAvailable(vehicleId)`, `findVehicle(vehicleId)`.
- API cập nhật trong `KioskServerMain`:
  - `POST /api/rental/rent`:
    - Kiểm tra `vehicleId` có tồn tại trong `StationStore` và đang `available`; kiểm tra `batterySerial` khớp với pin gắn trên xe đó (hoặc tự lấy đúng `batterySerial` của xe từ `StationStore`).
    - Luôn dùng `nowSec = System.currentTimeMillis() / 1000L` (bỏ qua `checkoutTs` từ request).
    - Gọi `card.rentVehicle(side, vehId, batSerial, nowSec)` -> thành công mới gọi `store.markVehicleRented(...)`.
  - `POST /api/rental/return`:
    - Đọc trạng thái thuê trên chip `before = card.getRentalState(side)` (`renting == true`, `vehicleId`, `batterySerial`, `checkoutTs`).
    - Kiểm tra **Smart Dock Verification**:
      - Bắt buộc `dockLocked == true` (xe đã khóa vào trụ) và `dockBatterySerial` (mã pin cảm biến hộc pin đọc được) phải khớp chính xác với `before.batterySerial` trên chip. Nếu không khớp -> trả lỗi `400` rõ ràng (`"Mã pin tại hộc trả không khớp với mã pin đã ghi nhận trên thẻ..."`), **không gọi `RETURN_VEHICLE`**.
    - Luôn dùng `returnTs = Math.max(checkoutTs, System.currentTimeMillis() / 1000L)` (bỏ qua mọi `returnTs` / `simulatedMinutes` từ request).
    - Gọi `card.returnVehicle(side, returnTs)` -> thành công thì gọi `store.markVehicleAvailable(prevVeh)` và trả về `receipt` (kèm `billedMinutes`, giữ thêm `blocks` alias bằng `billedMinutes` nếu cần tương thích) + `state`.
  - `POST /api/admin/fleet/release` *(dành cho Admin)*: cho phép giải phóng trạng thái `rented` của một xe về `available` trong `StationStore` (hữu ích khi thẻ phiên cũ trong RAM đã mất sau restart).
  - `buildState(side)` và `buildAdminSnapshot(side)`:
    - Không còn chặn toàn trang khi phía kia cắm thẻ khác.
    - Trả về `fleet` mới nhất từ `StationStore`, `selectedSlotBusyBy` (nếu thẻ đang chọn trong dropdown bị phía kia giữ), `simCards` kèm `holderSide` / `busyByOther`.

### 5.4. Giao diện Web — Khách hàng (`/`) & Quản trị viên (`/admin`)
- **Trạm Khách hàng (`index.html`, `app.js`):**
  - Dropdown `#simCardSelect` luôn cho phép chọn đổi thẻ khác; thẻ đang cắm ở Admin hiển thị nhãn `(Đang cắm ở Admin)`. Nếu thẻ đang chọn bị Admin giữ -> hiện thông báo `#boxBlockedByAdmin` hướng dẫn chọn thẻ khác trong danh sách hoặc rút thẻ bên Admin (KHÔNG khóa dropdown `#simCardSelect`, nên khách có thể chuyển ngay sang `Thẻ #1` và cắm bình thường!).
  - **Tab Thuê & Trả xe:**
    - Cập nhật đơn giá hiển thị: **400 đ / phút** (làm tròn lên từng phút, tối thiểu 400 đ).
    - Trong `#fleetGrid`: xe đang `rented` hiển thị trạng thái `Đang có người thuê` và disable nút **Nhận xe này**.
    - Khi đang thuê xe (`#rentReturnCard`):
      - **Xóa hoàn toàn** cụm chọn thời lượng (`+15/+30/+65/+135 phút`) và ô `#inpCustomMinutes`.
      - Hiển thị đồng hồ đếm thời gian thuê trực tiếp (chỉ để khách quan sát, không gửi lên server) và khung **Kiểm tra Trụ khóa & Hộc pin**:
        - Checkbox/trạng thái xác nhận xe đã khóa vào trụ (`#chkDockLocked`, mặc định bật hoặc bấm xác nhận).
        - Ô/dropdown **Mã pin đặt vào hộc kiểm tra** (`#selDockBattery`: mặc định chọn đúng `rental.batterySerial`, kèm các mã pin khác của 4 xe để dễ kiểm thử tình huống trả sai pin bị trạm chặn).
      - Bấm **Xác nhận trả xe** -> gửi `{ dockLocked, dockBatterySerial }`, nhận biên lai hiển thị `Thời gian thuê`, `Số phút tính cước`, `Giá gốc (400 đ / phút)`, `Ưu đãi hạng thẻ`, `Tổng tiền thanh toán`.
- **Quầy Quản trị viên (`admin.html`, `admin.js`):**
  - Không bị khóa toàn trang khi Khách đang cắm thẻ khác: Admin vẫn chọn được thẻ khác trong `#simCardSelect`, bấm `Phôi thẻ trắng mới`, `Nạp thẻ mẫu`, hoặc cắm thẻ không bị Khách giữ.
  - Chỉ hiển thị `#admBlockedBox` nếu thẻ hiện tại Admin chọn đang bị Khách hàng cắm; trong bảng danh sách thẻ, dòng nào đang cắm ở Khách hàng hiện badge `Đang cắm ở Khách hàng` và khóa nút `Cắm thẻ này` của riêng dòng đó.
  - Bổ sung bảng nhỏ **Trạng thái đội xe tại trạm** (4 xe: `Sẵn sàng` / `Đang thuê bởi UID ...`) kèm nút **Đặt lại sẵn sàng** cho xe đang `rented` (phòng trường hợp mất thẻ hoặc phiên cũ).

### 5.5. Kiểm thử tự động
- `RentalTest.java`:
  - Cập nhật test tầng APDU (`On-chip fare & tier discount calculation`) theo đơn giá mới `400 đ / phút` (`0s` -> 1 phút = `400/320/240 đ`; `61s` -> 2 phút = `800/640/480 đ`; `3900s` -> 65 phút = `26000/20800/15600 đ`).
  - Cập nhật test HTTP API:
    - Kiểm chứng `POST /api/rental/rent` khóa xe trong `fleet` -> thẻ thứ 2 thuê trùng xe bị từ chối.
    - Kiểm chứng `POST /api/rental/return` từ chối khi `dockBatterySerial` sai hoặc `dockLocked == false`, và bỏ qua `simulatedMinutes` nếu client cố tình gửi lên (tính đúng theo giờ Server thực).
- `Milestone1ApiTest.java`:
  - Cập nhật test khóa thẻ thành **khóa theo từng thẻ với 2 khe đọc độc lập**:
    - Khách cắm `Thẻ #1`, Admin tạo/cắm `Thẻ #2` song song thành công.
    - Admin cố cắm trùng `Thẻ #1` (đang ở Khách) -> bị từ chối; Khách cố cắm trùng `Thẻ #2` (đang ở Admin) -> bị từ chối.
    - Sau khi Khách rút `Thẻ #1`, Admin cắm được `Thẻ #1` bình thường.

---

## 6. Phần để bước triển khai tự quyết định (Left to the Builder)
- Cách trình bày CSS chi tiết cho badge trạng thái xe, đồng hồ đếm thời gian đang thuê (client-side display timer chỉ để hiển thị), nhãn `[Khách]` / `[Admin]` trong APDU Inspector, và câu chữ thông báo toast tiếng Việt tự nhiên.
- Giữ alias JSON tương thích nếu có trường cũ (`blocks` song song `billedMinutes`) để UI/test gọn gàng.
