# Thiết kế Nâng cấp Giao diện Xanh-SM trên Next.js

**Ngày:** 2026-12-13  
**Tên dự án:** Xanh-SM  
**Phạm vi:** Refactor toàn diện giao diện người dùng (Trạm Khách Hàng & Quầy Nhân Viên) sang Next.js, thay đổi nhận diện thương hiệu theo màu xanh đặc trưng Xanh SM, dọn sạch các yếu tố demo/kỹ thuật, bổ sung kiểm tra hợp lệ (validation) đầy đủ và cơ chế bật chế độ sửa thông tin khách hàng.

---

## 1. Mục tiêu & Lý do

Hệ thống hiện tại dùng HTML/CSS/JS thuần với nền đen kiểu trang kỹ thuật/demo (có bảng APDU Log, nút "Thử PIN sai", "Nạp thẻ mẫu", 2 tab "Sắp ra mắt", nhiều thuật ngữ kỹ thuật), thiếu kiểm tra hợp lệ ở các ô nhập liệu và mở sẵn form cho sửa thông tin cá nhân trực tiếp.

Bản nâng cấp hướng tới một giao diện **sản phẩm thực tế, hiện đại, tối giản và dễ dùng** mang thương hiệu **Xanh-SM**, tối đa hóa trải nghiệm cho cả khách hàng thuê xe tại trạm và nhân viên hỗ trợ tại quầy.

### Mục tiêu (Goals)
- Xây dựng giao diện mới bằng **Next.js** (App Router, TypeScript, Tailwind CSS) chạy độc lập ở cổng `3000` và proxy `/api/*` sang backend Java (`http://127.0.0.1:8090`).
- Đặt tên và nhận diện thương hiệu **Xanh-SM** với tông xanh ngọc lam (cyan/teal) chủ đạo trên nền sáng sạch sẽ.
- Dọn sạch toàn bộ chi tiết demo/kỹ thuật: bỏ hẳn **APDU Log**, nút **Thử PIN sai**, nút **Nạp thẻ mẫu**, và **2 tab Sắp ra mắt** (Đổi pin & Ví điện tử).
- Sử dụng ngôn từ tiếng Việt đơn giản, gần gũi, dễ hiểu với người dùng phổ thông.
- Áp dụng **chế độ xem trước — bấm "Sửa thông tin" mới được sửa** ở phần hồ sơ khách hàng.
- Kiểm tra hợp lệ (validate) đầy đủ cho mọi ô nhập liệu ở cả trang Khách hàng và trang Nhân viên, báo lỗi rõ ràng ngay dưới từng ô.

### Không nằm trong phạm vi (Non-goals)
- Không thay đổi logic JavaCard Applet (`EMobilityApplet.java`) hay hợp đồng REST API của `KioskServerMain.java`.
- Không xây dựng tính năng Đổi pin hay Ví điện tử (đã loại bỏ khỏi giao diện).
- Không viết lại backend sang Node.js trong đợt này (chỉ chuẩn bị sẵn nền tảng Next.js độc lập).

### Điều cần tránh (Anti-goals)
- Không để lọt thuật ngữ kỹ thuật/nội bộ lên giao diện người dùng (ví dụ: `APDU`, `C-APDU`, `R-APDU`, `SW 9000`, `UTF-8 byte`, `chip`, `Smart Dock`).
- Không cho người dùng sửa nhầm thông tin cá nhân ngay khi vừa mở màn hình tài khoản.
- Không phá vỡ các bài kiểm thử Java hiện có (`ant test`, `Milestone1ApiTest`, `RentalTest`).

---

## 2. Ràng buộc kỹ thuật

- **Backend Java giữ nguyên:** `KioskServerMain` chạy tại `http://127.0.0.1:8090`, tiếp nhận mọi API `/api/*` với header `X-Kiosk-Side: customer | admin`.
- **Giới hạn lưu trữ trên thẻ chip (`CardManager.java`):**
  - `customerId`: 1–20 byte UTF-8
  - `fullName`: 1–64 byte UTF-8
  - `dob`: 1–12 byte UTF-8
  - `idNumber`: 1–20 byte UTF-8
  - `pin`: 4–8 chữ số (`0-9`)
  - `puk`: đúng 8 chữ số (`0-9`)
- **Môi trường máy chạy:** Windows, PowerShell 5.1, Node.js v22+, npm 10+, JDK 8 + Ant.
- **Thư mục `kiosk/web/` cũ:** Giữ nguyên không xóa để không ảnh hưởng tới các test Java đang trỏ vào `kiosk/web` (nếu có).

---

## 3. Các phương án tích hợp đã cân nhắc

### Cách 1: Next.js Static Export vào `kiosk/web`
- Build tĩnh (`output: 'export'`) ra thư mục `kiosk/web` để server Java serve trực tiếp trên cổng `8090`.
- **Đánh đổi:** Chỉ cần chạy 1 tiến trình Java, nhưng không dùng được server-side/SSR của Next.js về sau.

### Cách 2: Chạy Next.js server độc lập song song với backend Java *(Đã chọn)*
- Tạo ứng dụng Next.js tại thư mục `frontend/` chạy trên cổng `3000`, cấu hình `rewrites` trong `next.config.ts` chuyển toàn bộ `/api/:path*` sang `http://127.0.0.1:8090/api/:path*`.
- **Lý do chọn:** Người dùng chọn Cách 2 để sẵn sàng mở rộng logic backend/SSR trên Node.js trong tương lai.
- **Hỗ trợ vận hành:** Cung cấp script khởi động tiện lợi (ví dụ `bin/start_xanh_sm.ps1`) hoặc hướng dẫn chạy 2 tiến trình (Java backend `:8090` + Next.js `:3000`).

---

## 4. Nhận diện thương hiệu & Ngôn ngữ giao diện Xanh-SM

### Bảng màu chủ đạo (Light Mode — Sạch, Sáng, Tin cậy)
- **Màu thương hiệu chính (Xanh SM Cyan):** `#00B5AD` (hover: `#009B94`, nhấn đậm: `#007F79`)
- **Nền nhấn xanh nhạt:** `#E6F8F7` / `#F0FBFA` (dùng cho thẻ nổi bật, badge trạng thái tốt, tab đang chọn)
- **Nền trang:** `#F5F7F9` (xám trắng dịu mắt)
- **Bề mặt thẻ (Card):** `#FFFFFF` với viền mảnh `#E2E8F0` và đổ bóng nhẹ
- **Chữ chính:** `#0F172A` (xám đen sâu, độ tương phản cao)
- **Chữ phụ:** `#475569` và `#64748B`
- **Trạng thái:**
  - Thành công / Sẵn sàng: `#10B981` (nền `#ECFDF5`)
  - Cảnh báo / Đang thuê: `#F59E0B` (nền `#FFFBEB`)
  - Lỗi / Khóa thẻ: `#EF4444` (nền `#FEF2F2`)

### Nguyên tắc trải nghiệm & Ngôn từ
- Bố cục rộng thoáng, tập trung vào **1 việc chính trên mỗi màn hình** (không chia 2 cột kèm bảng log kỹ thuật).
- Thông báo toast gọn gàng ở góc trên/phải, tự biến mất sau vài giây (trừ lỗi quan trọng hiển thị trực tiếp trong khung thao tác).
- Đơn giản hóa toàn bộ nhãn và câu chữ:

| Nhãn cũ (Demo/Kỹ thuật) | Nhãn mới (Xanh-SM) |
|---|---|
| E-Mobility Kiosk — Trạm Khách Hàng | **Xanh-SM** · Trạm Khách Hàng |
| E-Mobility Admin — Quầy Quản Trị Viên | **Xanh-SM** · Quầy Nhân Viên |
| Thẻ ảo mô phỏng / Đầu đọc thẻ vật lý | Thẻ ảo / Đầu đọc thẻ |
| Phôi thẻ trắng mới | Thêm thẻ mới |
| Card UID | Mã thẻ |
| Mã PUK bảo mật riêng cho thẻ | Mã mở khóa (PUK) |
| Cảm biến trụ khóa: Xe đã khóa cố định vào trụ trạm | Xác nhận xe đã khóa vào trạm |
| Cảm biến hộc pin đọc được mã pin (đối chiếu với chip) | Mã pin trên xe trả |
| Kích hoạt lần đầu · Đăng ký mã PIN | Tạo mã PIN cho thẻ |
| APDU Inspector / Thử PIN sai / Nạp thẻ mẫu / Sắp ra mắt | *(Loại bỏ hoàn toàn)* |

---

## 5. Thiết kế chi tiết các màn hình

### 5.1. Trạm Khách Hàng (`/`)

#### Thanh đầu trang (Header)
- Bên trái: Logo/tên **Xanh-SM** + nhãn nhỏ `Trạm Khách Hàng`.
- Bên phải *(đề xuất thiết kế)*: Cụm kết nối thẻ gọn gàng gồm bộ chọn chế độ (`Thẻ ảo` / `Đầu đọc thẻ`), danh sách chọn thẻ hoặc đầu đọc (tự ẩn khi không cần), và nút **Cắm thẻ** / **Rút thẻ**.
- Dưới header: Thanh trạng thái tóm tắt ngắn gọn (Trạng thái thẻ, Đăng nhập, Chuyến đi hiện tại) chỉ hiển thị những gì khách hàng cần biết.

#### Điều hướng chính (2 tab duy nhất)
1. **Tài khoản**
2. **Thuê & Trả xe**

*(Ẩn thanh tab khi thẻ đang bận ở Quầy Nhân Viên.)*

#### Luồng Tab 1: Tài khoản
Hiển thị đúng 1 thẻ trung tâm theo trạng thái hiện tại:
1. **Thẻ đang dùng ở Quầy Nhân Viên:** Thông báo thân thiện, hướng dẫn chọn thẻ khác hoặc chờ nhân viên rút thẻ.
2. **Chưa cắm thẻ:** Màn hình chào mừng Xanh-SM với nút lớn **Cắm thẻ để bắt đầu**.
3. **Thẻ chưa kích hoạt:** Thông báo thẻ chưa được đăng ký thành viên, mời mang tới quầy nhân viên.
4. **Tạo mã PIN lần đầu:** Form nhập **Mã PIN mới** (4–8 số) và **Nhập lại mã PIN**, có nút hiện/ẩn PIN và validate trực tiếp.
5. **Đăng nhập bằng mã PIN:**
   - Hiển thị số lượt thử còn lại (`Còn X / 3 lượt`).
   - Ô nhập PIN + bàn phím số cảm ứng lớn, dễ bấm (không còn nút "Thử PIN sai").
   - Nếu thẻ đã bị khóa (0/3 lượt): hiện hộp cảnh báo rõ ràng, hướng dẫn mang thẻ tới quầy nhân viên để mở khóa, khóa ô nhập & nút đăng nhập.
6. **Đã đăng nhập:**
   - **Thẻ thành viên tóm tắt:** Họ tên, badge hạng thành viên (`Thường`, `Vé tháng`, `VIP`), Mã KH, Ngày sinh, CCCD/GPLX, cùng nút **Đăng xuất** (và nút nhỏ **Làm mới**).
   - **2 mục con:**
     - **Thông tin cá nhân (Chế độ Xem / Sửa):**
       - **Mặc định là chế độ Chỉ xem:** Hiển thị thông tin rõ ràng (không mở ô input để gõ trực tiếp) kèm nút **Sửa thông tin**.
       - **Khi bấm "Sửa thông tin":** Mở form chỉnh sửa cho 3 trường `Họ và tên`, `Ngày sinh`, `CCCD / GPLX`. Giữ `Mã khách hàng` và `Gói thành viên` ở chế độ chỉ đọc *(đề xuất thiết kế cho đúng sản phẩm thật; khi gọi `POST /api/info` vẫn gửi nguyên `customerId` hiện có của thẻ)*.
       - Nút hành động trong chế độ sửa: **Lưu thay đổi** (chỉ gửi khi hợp lệ) và **Hủy** (thoát chế độ sửa, khôi phục giá trị ban đầu và xóa lỗi).
     - **Đổi mã PIN:** Form gồm `Mã PIN hiện tại`, `Mã PIN mới`, `Nhập lại mã PIN mới` với nút hiện/ẩn và validate trực tiếp.

#### Luồng Tab 2: Thuê & Trả xe
- Nếu chưa đăng nhập: Hiện thông báo ngắn + nút **Đăng nhập ngay** chuyển về tab Tài khoản.
- Nếu đã đăng nhập:
  - **Thẻ trạng thái chuyến đi:** Hiển thị trạng thái (`Sẵn sàng thuê xe` hoặc `Đang thuê xe <Mã xe>`), hạng ưu đãi hiện tại, mã xe, mã pin, giờ nhận xe.
  - **Khi chưa thuê xe:** Lưới danh sách xe điện tại trạm (hiển thị tên dòng xe, mã xe, mức pin dạng thanh trực quan + %, trạng thái `Sẵn sàng` / `Đang được thuê`, giá cước `400 đ / phút`, nút **Thuê xe này**).
  - **Khi đang thuê xe:**
    - Đồng hồ đếm thời gian thuê chạy trực tiếp từng giây.
    - Khung trả xe đơn giản: checkbox **Xác nhận xe đã khóa vào trạm** (mặc định bật) + ô chọn **Mã pin trên xe trả** (mặc định chọn đúng pin theo xe) + nút nổi bật **Trả xe & Thanh toán**.
  - **Biên lai chuyến đi (sau khi trả xe):** Hiển thị rõ ràng mã xe/pin, thời gian đi thực tế, số phút tính tiền, giá gốc, ưu đãi theo hạng thẻ, và **Tổng thanh toán** nổi bật màu xanh Xanh-SM, kèm nút **Đóng**.

---

### 5.2. Quầy Nhân Viên (`/admin`)

#### Thanh đầu trang (Header)
- Bên trái: Logo/tên **Xanh-SM** + nhãn `Quầy Nhân Viên`.
- Bên phải: Cụm chọn chế độ (`Thẻ ảo` / `Đầu đọc thẻ`), chọn thẻ/đầu đọc, nút **Cắm thẻ** / **Rút thẻ**, và nút **Thêm thẻ mới** (tạo phôi thẻ trắng mới). Không còn nút "Nạp thẻ mẫu" và không có APDU Log.

#### Nội dung chính (1 cột rộng thoáng, sắp xếp rõ ràng)
1. **Thẻ tổng quan thẻ đang cắm:** Mã thẻ, Trạng thái, Hạng hiện tại, Số lượt mở khóa (PUK) còn lại.
2. **Khu vực thao tác theo trạng thái thẻ:**
   - **Thẻ đang dùng ở Trạm Khách Hàng:** Thông báo rõ ràng, gợi ý chọn thẻ khác hoặc bấm "Thêm thẻ mới".
   - **Chưa cắm thẻ:** Mời cắm thẻ hiện tại hoặc bấm **Thêm thẻ mới** để cấp thẻ cho khách.
   - **Phôi thẻ chưa phát hành -> Form Cấp phát thẻ mới:**
     - Các trường: `Mã khách hàng`, `Gói thành viên` (`Thường` / `Vé tháng` / `VIP`), `Họ và tên`, `Ngày sinh`, `CCCD / GPLX`, `Mã mở khóa (PUK)` (8 số, có nút **Tạo mã ngẫu nhiên**).
     - Validate đầy đủ từng trường trước khi gọi `POST /api/admin/issue`.
     - Sau khi phát hành thành công: Hiện thẻ thông báo thành công kèm Mã thẻ, Tên khách, Mã PUK và liên kết mở nhanh `/` để khách đặt PIN.
   - **Thẻ đã phát hành -> 2 thẻ hỗ trợ đặt cạnh nhau:**
     - Nếu hệ thống nhận diện được thẻ trong danh sách đã phát hành: hiện thanh gợi ý ngắn có nút **Điền nhanh mã PUK**.
     - **Thẻ 1 — Mở khóa thẻ (khi quên/khóa PIN):** Nhập mã PUK 8 số (có validate) -> bấm **Mở khóa thẻ**.
     - **Thẻ 2 — Đổi gói thành viên:** Chọn gói mới + nhập mã PUK 8 số (có validate) -> bấm **Cập nhật gói**.
3. **Danh sách thẻ đã phát hành:** Bảng sạch sẽ hiển thị Mã thẻ, Mã KH, Họ tên, Gói, Trạng thái PIN, Mã PUK, và nút thao tác nhanh (`Cắm thẻ này` / `Điền PUK`).
4. **Danh sách xe tại trạm:** Bảng hiển thị Mã xe, Dòng xe, Pin (mã + %), Trạng thái (`Sẵn sàng` / `Đang thuê`), Khách đang giữ.

---

### 5.3. Đồng bộ giữa 2 màn hình
- Sử dụng `BroadcastChannel("xanhsm-kiosk-sync")` và sự kiện `window.focus` để tự động đồng bộ trạng thái thẻ và đội xe giữa tab `/` (Khách hàng) và `/admin` (Nhân viên) giống hệ thống hiện tại.

---

## 6. Quy tắc kiểm tra hợp lệ (Validation)

Áp dụng thống nhất cho tất cả form trên `/` và `/admin`. Mọi lỗi hiển thị **ngay bên dưới ô nhập liệu tương ứng** bằng tiếng Việt dễ hiểu, kèm viền đỏ ở ô lỗi; lỗi tự biến mất khi người dùng chỉnh sửa hợp lệ. Không cho gửi form khi còn lỗi.

| Trường | Quy tắc kiểm tra | Thông báo lỗi thân thiện |
|---|---|---|
| **Mã khách hàng** (Admin cấp thẻ) | Không rỗng; chỉ gồm chữ cái không dấu, số, dấu `-` hoặc `_`; độ dài 3–20 ký tự (và ≤ 20 byte UTF-8) | "Vui lòng nhập mã khách hàng (3–20 ký tự, chỉ gồm chữ, số, dấu - hoặc _)." |
| **Họ và tên** | Không rỗng; tối thiểu 2 ký tự; chỉ gồm chữ cái tiếng Việt có/không dấu và khoảng trắng (không chứa số hay ký tự đặc biệt); vừa giới hạn lưu trên thẻ (≤ 64 byte UTF-8) | "Vui lòng nhập họ tên hợp lệ (chỉ gồm chữ cái và khoảng trắng)." / "Họ tên quá dài để lưu trên thẻ." |
| **Ngày sinh** | Định dạng `DD/MM/YYYY`; ngày/tháng/năm tồn tại thật trên lịch (ví dụ chặn `31/02/2000`); không lớn hơn ngày hiện tại; tuổi hợp lệ (từ 16 đến 100 tuổi để thuê xe điện) | "Vui lòng nhập ngày sinh đúng định dạng DD/MM/YYYY." / "Ngày sinh không hợp lệ." / "Khách hàng cần từ 16 tuổi trở lên." |
| **CCCD / GPLX** | Không rỗng; chỉ gồm chữ số (`0-9`), độ dài đúng 9 chữ số (CMND cũ) hoặc 12 chữ số (CCCD / GPLX chuẩn) | "Số CCCD / GPLX phải gồm 9 hoặc 12 chữ số." |
| **Mã PIN** (Tạo / Nhập / Đổi) | Chỉ gồm chữ số (`0-9`), độ dài từ 4 đến 8 chữ số | "Mã PIN phải gồm 4 đến 8 chữ số." |
| **Xác nhận mã PIN** | Khớp chính xác với Mã PIN mới | "Mã PIN xác nhận không khớp." |
| **Mã PIN mới (khi đổi)** | Khác với Mã PIN hiện tại | "Mã PIN mới không được trùng với mã PIN hiện tại." |
| **Mã mở khóa (PUK)** | Chỉ gồm chữ số (`0-9`), đúng 8 chữ số | "Mã mở khóa (PUK) phải gồm đúng 8 chữ số." |

---

## 7. Phần để lại cho người triển khai (Builder)

- Cấu trúc thư mục chi tiết trong `frontend/` (`src/app`, `src/components`, `src/lib/api.ts`, `src/lib/validation.ts`, `src/types/kiosk.ts`).
- Chọn thư viện icon (`lucide-react`) và font tiếng Việt sạch đẹp (ví dụ `Inter` hoặc `Plus Jakarta Sans` qua `next/font/google`).
- Chi tiết hiệu ứng chuyển trạng thái, responsive cho màn hình tablet/mobile, và tùy chọn ô tìm kiếm nhanh ở bảng danh sách thẻ trên `/admin`.
- Chi tiết script khởi động song song Java backend + Next.js (`bin/start_xanh_sm.ps1`) sao cho dễ chạy trên Windows PowerShell 5.1.
