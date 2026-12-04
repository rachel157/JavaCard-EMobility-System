# BÁO CÁO TIẾN ĐỘ ĐỒ ÁN LẦN 1 (30/11/2026)

**Đề tài:** Hệ thống Thẻ Thông Minh Quản lý Thuê Xe Điện & Trạm Đổi Pin Nhanh (JavaCard E-Mobility System)  
**Nền tảng:** Java Card 3.0.4 Classic + jCardSim 3.0.4 / PC-SC + Phần mềm Kiosk máy tính (JDK 8)

---

## 1. Ý tưởng chung của bài toán

### 1.1. Bối cảnh & Vấn đề thực tế
Trong các hệ thống cho thuê xe máy điện công cộng và tủ đổi pin tự động hiện nay, việc định danh người dùng qua thẻ từ truyền thống hoặc mã QR tĩnh rất dễ bị sao chép (cloning), phụ thuộc hoàn toàn vào kết nối mạng máy chủ trung tâm, và không bảo vệ được dữ liệu cá nhân/số dư ngay trên thẻ.

### 1.2. Giải pháp đề xuất với Thẻ Thông Minh (Java Card)
Xây dựng **Thẻ thành viên E-Mobility trên chip Java Card** kết hợp **Phần mềm Trạm Kiosk tự phục vụ trên máy tính**:
- Mỗi khách hàng được cấp 1 thẻ chip thông minh lưu trữ an toàn định danh cá nhân, hạng thành viên, trạng thái xe/pin đang mượn, điểm thưởng xanh (Eco-Points), ví điện tử và lịch sử giao dịch ngay bên trong bộ nhớ không khả biến (EEPROM) của chip.
- Mọi thao tác nhạy cảm đều do vi xử lý trên thẻ trực tiếp kiểm soát quyền truy cập bằng mã PIN (tự khóa khi dò mã sai) và thực thi nguyên tử để chống gian lận hoặc lỗi rút thẻ đột ngột.

---

## 2. Mô tả chi tiết các chức năng của toàn hệ thống

Toàn bộ đồ án bao gồm **8 nhóm chức năng nghiệp vụ & bảo mật** được thiết kế đồng bộ giữa Thẻ (On-Card Applet) và Máy tính (Kiosk Host):

1. **Xác thực chủ thẻ bằng mã PIN & Khôi phục bằng PUK Quản trị viên:**
   - Chủ thẻ đăng nhập bằng mã PIN (4–8 chữ số). Sử dụng đối tượng phần cứng `OwnerPIN` của Java Card tự động giảm bộ đếm khi nhập sai và **khóa thẻ cứng sau 3 lần nhập sai liên tiếp (`SW = 0x6983`)**.
   - Khi thẻ bị khóa, Quản trị viên dùng mã bảo mật PUK (8 chữ số) để xác thực, mở khóa bộ đếm về `3/3` và cấp lại mã PIN mới cho chủ thẻ mà không làm mất dữ liệu trên thẻ.
2. **Bọc khóa mật mã (AES-128 Key Wrapping) đổi PIN tức thì *(Triển khai Lần 2)*:**
   - Sinh khóa chủ ngẫu nhiên `Master Key (MK)` 16 byte trên chip để mã hóa hồ sơ và ảnh. `MK` không lưu dạng rõ mà được mã hóa ("bọc") bởi khóa dẫn xuất từ PIN (`Wrapped_MK_PIN`) và từ PUK (`Wrapped_MK_PUK`).
   - Khi chủ thẻ đổi PIN, chip chỉ giải bọc 16 byte `MK` bằng PIN cũ rồi bọc lại bằng PIN mới — đổi PIN tức thì mà không phải giải mã/mã hóa lại toàn bộ hồ sơ và ảnh chân dung.
3. **Lưu trữ & cập nhật hồ sơ cá nhân, ảnh chân dung & Phân hạng thẻ:**
   - Lưu Mã khách hàng, Họ và tên (UTF-8 tiếng Việt), Ngày sinh, Số CCCD/GPLX và Phân hạng thẻ (`0 = Thường`, `1 = Vé tháng`, `2 = VIP`) trên bộ nhớ EEPROM. *(Ở Lần 2 bổ sung mã hóa AES-128-CBC và truyền ảnh chân dung theo từng mảnh APDU).*
4. **Quản lý Mượn / Trả xe điện & Tính cước tự động trên chip *(Triển khai Lần 2)*:**
   - Chip lưu trực tiếp trạng thái thuê (`Rảnh / Đang thuê`), `Mã xe`, `Mã seri pin` và `Thời gian nhận xe`.
   - Khi trả xe, chip tự tính thời lượng mượn theo block 15 phút (5.000 đ/block) và tự động trừ chiết khấu theo hạng thẻ (**Thường 0%**, **Vé tháng 20%**, **VIP 40%**).
5. **Đổi pin nhanh, Đối chiếu mã seri & Điểm thưởng xanh Eco-Points *(Triển khai Lần 2)*:**
   - Khi đổi pin tại tủ, chip đối chiếu mã seri pin khách mang trả với mã seri pin đang gắn trên thẻ (chặn ngay lỗi tráo pin giả `SW = 0x6A91`).
   - Tự động kiểm tra dung lượng pin trả lại: nếu `>= 15%` thì cộng **+10 Eco-Points** trực tiếp trên chip, đồng thời cho phép đổi điểm sang tiền ví (`1 điểm = 1.000 đ`).
6. **Ví điện tử nguyên tử (Atomic Transaction) & Chữ ký số RSA *(Triển khai Lần 2)*:**
   - Quản lý số dư ví, nạp tiền và trừ cước trong khối giao dịch nguyên tử (`JCSystem.beginTransaction()` / `commitTransaction()`), tự động hoàn tác (rollback) nếu rút thẻ đột ngột.
   - Sinh cặp khóa bất đối xứng RSA-1024 ngay trên chip để ký xác thực biên lai giao dịch, trạm Kiosk kiểm tra chữ ký bằng `Public Key`.
7. **Nhật ký xoay vòng 5 giao dịch gần nhất trên EEPROM *(Triển khai Lần 2)*:**
   - Cấu trúc bộ đệm vòng (Ring Buffer) cố định 5 bản ghi trong EEPROM lưu `(Loại giao dịch, Số tiền, Số dư sau GD, Thời gian)`, tự động ghi đè bản ghi cũ nhất khi phát sinh giao dịch thứ 6.
8. **Phần mềm máy tính mô phỏng Trạm Kiosk tự động:**
   - Giao diện trực quan trên máy tính kết nối trực tiếp với thẻ ảo (`jCardSim`) hoặc đầu đọc thẻ thật (`PC/SC - javax.smartcardio`), có bảng theo dõi trực tiếp từng gói lệnh `C-APDU` và `R-APDU`.

---

## 3. Lộ trình phân chia tiến độ thực hiện

| Giai đoạn | Hạng mục hoàn thành | Trạng thái |
|---|---|---|
| **Báo cáo Lần 1 (30/11/2026)** | 1. Hoàn thiện ý tưởng, mô tả chi tiết chức năng & kiến trúc.<br>2. Lên giao diện phần mềm Kiosk tổng thể (4 phân khu).<br>3. Applet quản lý mã PIN: Tạo PIN, Kiểm tra PIN, Đổi PIN, giới hạn khóa sau 3 lần sai + Mở khóa PUK.<br>4. Lưu & Đọc bền vững thông tin cá nhân + Hạng thẻ trên EEPROM. | **Đã hoàn thành & Demo thật** |
| **Lõi Thuê & Trả xe (04/12/2026)** | Bổ sung `UInt32Util.java` + 3 lệnh `INS 0x30`, `0x31`, `0x33` quản lý mượn/trả xe, mã xe, seri pin, thời gian & tính cước/chiết khấu trực tiếp trên chip + Tab 2 Kiosk thật & `RentalTest`. *(Chi tiết: [2026-12-04-rental-core-design.md](superpowers/specs/2026-12-04-rental-core-design.md))* | **Đã hoàn thành & Demo thật** |
| **Báo cáo Lần 2 / Hoàn thiện** | 1. Mã hóa AES-128 hồ sơ + ảnh chân dung phân mảnh & AES Key Wrapping.<br>2. Đổi pin nhanh (`INS 0x32`) & Eco-Points.<br>3. Ví điện tử Atomic Transaction, Chữ ký số RSA-1024 & Ring Buffer 5 giao dịch. | Đã lên khung giao diện sẵn sàng tích hợp |

---

## 4. Thiết kế kỹ thuật chi tiết cho Báo cáo Lần 1

### 4.1. Kiến trúc kết nối Phần mềm Kiosk & Thẻ JavaCard

```text
+-------------------------------------------------------------------+
|  Giao diện Trạm Kiosk trên Máy tính (HTML5 / CSS3 / JS Offline)   |
|  - Tab 1: Quản lý PIN & Lưu/Đọc thông tin thẻ (Hoạt động thật)    |
|  - Tab 2, 3, 4: Giao diện Thuê xe, Đổi pin, Ví & Log 5 GD         |
|  - Bảng theo dõi trực tiếp lệnh C-APDU / R-APDU / Mã SW           |
+---------------------------------+---------------------------------+
                                  | HTTP JSON (localhost:8090)
+---------------------------------v---------------------------------+
|  Kiosk Backend Java SE (JDK 8: KioskServerMain + CardManager)     |
|  - Chế độ Giả lập (jCardSim 3.0.4) hoặc Thẻ thật (PC/SC)          |
+---------------------------------+---------------------------------+
                                  | Giao thức APDU ISO/IEC 7816-4
+---------------------------------v---------------------------------+
|  JavaCard Applet: EMobilityApplet.java (AID: 45 4D 4F 42 00 01 01)|
|  - OwnerPIN userPin (tối đa 3 lần sai, độ dài 4..8 chữ số)        |
|  - OwnerPIN adminPuk (tối đa 5 lần sai, mặc định "87654321")      |
|  - Vùng nhớ EEPROM infoBuf[128] lưu Hạng thẻ + Mã KH + Họ tên +   |
|    Ngày sinh + CCCD/GPLX (giao dịch nguyên tử JCSystem)           |
+-------------------------------------------------------------------+
```

### 4.2. Cấu trúc đóng gói thông tin chủ thẻ trên EEPROM (`infoBuf`)
Dữ liệu cá nhân được đóng gói gọn theo định dạng **độ dài tiền tố (Length-Prefixed)** hỗ trợ đầy đủ tiếng Việt UTF-8 (tối đa 121 byte, nằm gọn trong 1 gói Short APDU chuẩn):

```text
[ 1B Tier ] [ 1B idLen ][ Mã KH (<=20B) ] [ 1B nameLen ][ Họ tên UTF-8 (<=64B) ]
            [ 1B dobLen ][ Ngày sinh (<=12B) ] [ 1B cccdLen ][ CCCD/GPLX (<=20B) ]
```

### 4.3. Bảng đặc tả lệnh APDU Lần 1 (`CLA = 0x80`)

| Lệnh | `INS` | Dữ liệu gửi (`C-APDU Data`) | Dữ liệu nhận (`R-APDU`) | Mã trạng thái (`SW`) |
|---|---|---|---|---|
| `GET_STATUS` | `0x01` | *(Trống)* | `[hasPin, pinTries, isValidated, hasInfo, tier]` (5B) | `9000` |
| `LOGOUT` | `0x03` | *(Trống)* | *(Trống)* | `9000` |
| `CREATE_PIN` | `0x10` | `pinBytes` (4..8 ký tự `'0'..'9'`) | *(Trống)* | `9000`, `6985` (đã có PIN), `6A80` (sai định dạng) |
| `VERIFY_PIN` | `0x11` | `pinBytes` | *(Trống)* | `9000`, `63C2` (còn 2), `63C1` (còn 1), **`6983` (đã khóa)** |
| `CHANGE_PIN` | `0x12` | `[1B oldLen][oldPin][1B newLen][newPin]` | *(Trống)* | `9000`, `63Cx` / `6983` (sai PIN cũ) |
| `UNBLOCK_PIN` | `0x13` | `[1B pukLen][puk][1B newLen][newPin]` | *(Trống)* | `9000` (mở khóa về `3/3`, giữ nguyên EEPROM) |
| `SET_INFO` | `0x20` | Cấu trúc `infoBuf` ở mục 4.2 | *(Trống)* | `9000`, `6982` (chưa nhập PIN), `6A84` (quá độ dài) |
| `GET_INFO` | `0x21` | *(Trống)* | Toàn bộ `infoBuf` đã lưu | `9000`, `6982` (chưa nhập PIN), `6A88` (chưa có dữ liệu) |

---

## 5. Giải thích nhanh Code Applet (Phục vụ trả lời vấn đáp)

Toàn bộ mã nguồn trên thẻ nằm gọn trong **1 file duy nhất**: `applet/src/com/emobility/applet/EMobilityApplet.java`. Các điểm cốt lõi giảng viên thường hỏi:

1. **Tại sao không dùng `int` hay `String` trong Applet?**
   - Chuẩn Java Card 3.0.4 Classic chạy trên vi điều khiển thẻ 8/16-bit không hỗ trợ `String` và không bật `int` mặc định; mọi độ dài và chỉ số mảng đều dùng `byte` và `short`, chuỗi ký tự truyền dưới dạng mảng `byte[]` UTF-8/ASCII.
2. **Cơ chế giới hạn 3 lần nhập sai PIN hoạt động thế nào?**
   - Khởi tạo `new OwnerPIN((byte) 3, (byte) 8)` trong hàm tạo của Applet (lưu trong EEPROM).
   - Mỗi lần gọi `userPin.check(buf, off, len)`: nếu đúng trả `true` và bật cờ xác thực trong RAM; nếu sai thì `OwnerPIN` **tự động trừ đi 1 lượt trong EEPROM** (ngay cả khi rút thẻ đột ngột vẫn không thể reset gian lận lượt thử!). Khi `userPin.getTriesRemaining() == 0`, Applet chặn mọi lệnh và ném `SW_PIN_LOCKED (0x6983)`.
3. **Làm sao mở khóa thẻ mà không mất thông tin đã lưu?**
   - Hàm `handleUnblockPin` kiểm tra `adminPuk.check(...)` (mặc định `"87654321"`). Khi đúng, gọi `userPin.update(buf, newOff, newLen)` — phương thức `update` của `OwnerPIN` vừa ghi PIN mới vừa tự động đặt lại số lần thử về tối đa (`3/3`), hoàn toàn không đụng chạm tới mảng `infoBuf` trong EEPROM.
4. **Tại sao khi ghi thông tin (`handleSetInfo`) lại dùng `JCSystem.beginTransaction()` / `commitTransaction()`?**
   - Để đảm bảo tính nguyên tử: nếu đang chép dở mảng `infoBuf` mà thẻ bị rút khỏi đầu đọc (mất nguồn), Java Card Runtime tự động khôi phục lại dữ liệu cũ, không bao giờ để lại hồ sơ bị ghi nửa chừng.

---

## 6. Kịch bản Demo 3 phút ngày 30/11/2026

1. **Khởi động Kiosk:** Chạy `.\bin\start_kiosk.ps1` → mở `http://localhost:8090`. Giới thiệu nhanh 4 tab trên thanh điều hướng (Tab 1 hoạt động thật với chip ở Lần 1; Tab 2, 3, 4 là giao diện thiết kế cho Lần 2) và bảng theo dõi lệnh APDU bên phải.
2. **Tạo mã PIN mới (`CREATE_PIN`):** Bấm **Cắm phôi thẻ trắng** → nhập mã PIN `123456` → quan sát gói `C-APDU: 80 10 ...` trả về `9000`.
3. **Demo khóa thẻ sau 3 lần nhập sai (`VERIFY_PIN`):** Bấm **Thử PIN sai** 3 lần liên tiếp → chỉ rõ bộ đếm giảm `Còn 2/3` (`63C2`) → `Còn 1/3` (`63C1`) → **THẺ ĐÃ BỊ KHÓA (`6983`)**, ô nhập PIN bị vô hiệu hóa. Sau đó nhập PUK `87654321` mở khóa lại về `3/3`.
4. **Lưu & Đọc bền vững trên EEPROM (`SET_INFO` / `GET_INFO`):** Đăng nhập PIN `123456` → nhập Mã KH, Họ tên tiếng Việt, Ngày sinh, CCCD, chọn hạng VIP → bấm **Ghi thông tin xuống thẻ**. Sau đó bấm **Rút thẻ** rồi **Cắm thẻ** lại → đăng nhập PIN → thông tin trên EEPROM vẫn hiển thị nguyên vẹn!
5. **Đổi mã PIN (`CHANGE_PIN`):** Nhập PIN hiện tại `123456`, PIN mới `654321` → bấm **Cập nhật mã PIN** → bấm **Đăng xuất** → thử đăng nhập bằng `123456` bị từ chối (`63C2`), đăng nhập bằng `654321` thành công (`9000`).
