# JavaCard E-Mobility System — Hệ thống Thẻ Thông Minh Thuê Xe Điện & Đổi Pin

Dự án độc lập hoàn chỉnh cho môn **Lập trình Thẻ thông minh (Smart Card / Java Card)** tại thư mục `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`.

## 1. Các chức năng đã triển khai

1. **Xác thực PIN (tự khóa sau 3 lần sai) & Khôi phục PUK Quản trị viên:**
   - `OwnerPIN(3, 8)` cho chủ thẻ, `OwnerPIN(5, 8)` cho Quản trị viên.
   - Mở khóa bằng PUK đặt lại PIN mới mà **không làm mất dữ liệu cá nhân và ảnh chân dung đã mã hóa**.
2. **Bọc khóa mật mã (AES-128 Key Wrapping) đổi PIN tức thì:**
   - Master Key (MK) 16 byte sinh ngẫu nhiên trên chip, không bao giờ lưu rõ trên EEPROM.
   - MK được bọc thành 2 bản (`Wrapped_MK_PIN` và `Wrapped_MK_PUK`) bằng khóa KEK dẫn xuất từ `SHA-256(secret || salt)`.
   - Khi đổi PIN, chip chỉ giải bọc MK vào RAM tạm (`TYPE_AES_TRANSIENT_DESELECT`) và bọc lại 16 byte MK bằng PIN mới — toàn bộ bản mã hồ sơ & ảnh trên EEPROM giữ nguyên 100%.
3. **Hồ sơ cá nhân & Ảnh chân dung mã hóa AES-128-CBC + Phân hạng thẻ:**
   - Lưu Mã KH, Họ tên (hỗ trợ tiếng Việt UTF-8), Ngày sinh, CCCD/GPLX và ảnh chân dung nén JPEG (truyền mảnh 192 byte/APDU, tối đa ~8 KB).
   - 3 phân hạng thẻ: **Thường (0%)**, **Vé tháng (-20%)**, **VIP (-40%)** (chỉ Quản trị viên xác thực PUK mới được đổi).
4. **Thuê/Trả xe điện & Tính cước tự động trực tiếp trên chip:**
   - Lưu trực tiếp trạng thái thuê, mã xe, mã seri pin, thời gian nhận xe trên chip.
   - Tự tính cước (5.000 đ / block 15 phút, xử lý số học 32-bit unsigned không tràn `short`) và áp dụng chiết khấu hạng thẻ ngay trên chip.
5. **Đổi pin nhanh, đối chiếu mã seri & Eco-Points:**
   - Đối chiếu byte-by-byte mã seri pin trả với seri lưu trên chip (từ chối `SW=6A91` nếu sai seri).
   - Kiểm tra dung lượng pin trả `>= 15%` để cộng **+10 Eco-Points**; cho phép quy đổi **1 Eco-Point = 1.000 đ** vào ví.
6. **Ví điện tử, Giao dịch nguyên tử (Atomic Transaction) & Chữ ký số RSA-1024:**
   - Mọi biến động số dư, trạng thái thuê và nhật ký đều bọc trong `JCSystem.beginTransaction()` / `commitTransaction()` / `abortTransaction()` kèm chế độ mô phỏng rút thẻ đột ngột (`P1=0xFF`, `SW=6F01`).
   - Ký số biên lai giao dịch trên chip bằng cặp khóa **RSA-1024 (`ALG_RSA_SHA_PKCS1`)** kết hợp `challenge` 16 byte ngẫu nhiên; trạm Kiosk xác minh bằng `PublicKey` đã đăng ký.
7. **Nhật ký 5 giao dịch gần nhất trên EEPROM (On-Card Transaction Log):**
   - Bộ đệm xoay vòng (Ring Buffer) cố định 5 ô nhớ × 13 byte trong EEPROM; giao dịch thứ 6 tự động ghi đè ô cũ nhất.
8. **Phần mềm Kiosk Web 100% Offline (JDK 8 + jCardSim / PC-SC):**
   - Chạy bằng `HttpServer` có sẵn của JDK 8, giao diện HTML5/CSS3/JS thuần offline.
   - Chuyển đổi trực tiếp giữa **Giả lập `jCardSim 3.0.4`** và **Đầu đọc thẻ vật lý `PC/SC` (`javax.smartcardio`)**, kèm **Live APDU & Security Inspector**.

---

## 2. Lệnh biên dịch, kiểm thử & chạy Kiosk

Mở PowerShell tại `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`:

- **Biên dịch Applet & đóng gói file `.cap` đã xác minh off-card:**
  ```powershell
  ant cap
  # Hoặc: .\bin\build_cap.ps1
  # File đầu ra: build\emobility.cap (AID Package: 454D4F420001, Applet: 454D4F42000101)
  ```
- **Chạy toàn bộ bộ kiểm thử tự động (Applet + Kiosk Client + HTTP API):**
  ```powershell
  ant test
  # Hoặc: .\bin\run_tests.ps1
  ```
- **Build `.cap` + chạy toàn bộ kiểm thử cùng lúc:**
  ```powershell
  ant clean all
  ```
- **Khởi chạy phần mềm Trạm Kiosk Web (mở trình duyệt tới `http://localhost:8090`):**
  ```powershell
  ant run-kiosk
  # Hoặc: .\bin\start_kiosk.ps1
  ```

---

## 3. Kịch bản Demo nhanh 8 chức năng trước giảng viên

1. Mở `http://localhost:8090`, bấm **Phát hành nhanh thẻ mẫu** (hạng Vé tháng `-20%` hoặc VIP `-40%`) → thẻ tự tạo hồ sơ tiếng Việt, ảnh chân dung, nạp `200.000 đ` và hiện huy hiệu **`RSA-1024: VERIFIED`**.
2. Bấm **Đăng xuất**, bấm **Thử PIN sai** 3 lần liên tiếp → xem số lần thử giảm `2 → 1 → 0` và thẻ tự khóa (`SW=6983`).
3. Bấm **Đi tới Mở khóa PUK (Admin)** → nhập PUK `87654321` và PIN mới `112233` → quay lại Kiosk đăng nhập bằng `112233` → xác nhận **hồ sơ & ảnh chân dung giữ nguyên 100%**.
4. Mở tab **6. Hồ sơ, Ảnh & Đổi PIN** → đổi PIN từ `112233` sang `654321` → xem bảng **Bằng chứng AES Key Wrapping** (`Wrapped_MK_PIN` đổi hoàn toàn, còn `Profile Cipher` và `Avatar Cipher` giữ nguyên 100%).
5. Mở tab **1. Thuê xe điện** → chọn xe `EV-HN-001` (pin `BAT-2026-0001`) → nhận biên lai ký số RSA-1024.
6. Mở tab **2. Đổi pin nhanh** → bấm **Giả lập tráo pin sai seri** để thấy chip chặn ngay với `SW=6A91`; sau đó đổi lại seri đúng `BAT-2026-0001`, kéo thanh dung lượng `>= 15%` để nhận **+10 Eco-Points**; mở tab **4. Ví & Đổi Eco-Points** đổi 10 điểm thành `+10.000 đ`.
7. Mở tab **3. Trả xe & Thanh toán** → bật công tắc **Mô phỏng rút thẻ đột ngột (Test Atomic Rollback)** rồi bấm trả xe → nhận `SW=6F01` và kiểm chứng số dư + trạng thái thuê không hề bị thay đổi; tắt công tắc rồi bấm trả xe (mô phỏng `+1 giờ`) → xem cước gốc, chiết khấu hạng thẻ, trừ tiền và `RSA-1024: VERIFIED`.
8. Mở tab **5. Lịch sử 5 GD (EEPROM)** và quan sát **Live APDU & Security Inspector** bên phải (nạp thêm giao dịch để thấy vòng lặp xoay vòng tối đa 5 bản ghi).
