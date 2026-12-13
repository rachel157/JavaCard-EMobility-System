# Thiết kế Hệ thống Full-Stack Xanh-SM (Next.js + Spring Boot + PostgreSQL + JavaCard)

**Ngày:** 2026-12-13  
**Tên dự án:** Xanh-SM  
**Phạm vi:** Nâng cấp toàn diện hệ thống thành sản phẩm hoàn chỉnh gồm:
1. **JavaCard Applet (`applet/`)**: Lưu trữ ảnh đại diện khách hàng trực tiếp trên chip EEPROM qua APDU chia gói.
2. **Backend (`backend/`)**: Java 17 + Spring Boot 3 + Spring Security + Spring Data JPA + Flyway, nhúng trực tiếp giao tiếp thẻ thông minh (`jCardSim` + PC/SC) và lưu dữ liệu trên **PostgreSQL** (thiết kế 7 bảng sẵn sàng mở rộng App khách hàng).
3. **Frontend (`frontend/`)**: Next.js (App Router, TypeScript, Tailwind CSS) mang nhận diện thương hiệu **Xanh-SM**, loại bỏ hoàn toàn yếu tố demo, validate toàn bộ ô nhập liệu, bật chế độ sửa thông tin khách hàng, upload/xem trước ảnh đại diện, và phân quyền giao diện rõ ràng cho **Khách hàng**, **Nhân viên**, và **Quản trị viên (Admin)**.

---

## 1. Mục tiêu, Phạm vi & Điều cần tránh

### Mục tiêu (Goals)
- **Giao diện sản phẩm thực tế mang thương hiệu Xanh-SM:** Tông màu xanh ngọc lam đặc trưng Xanh SM trên nền sáng sạch sẽ, tối giản, dễ dùng, ngôn từ tiếng Việt phổ thông.
- **Loại bỏ hoàn toàn yếu tố demo/kỹ thuật:** Bỏ hẳn APDU Log, nút "Thử PIN sai", nút "Nạp thẻ mẫu", và 2 tab "Sắp ra mắt" (Đổi pin & Ví điện tử).
- **Trải nghiệm nhập liệu an toàn:** Mọi ô nhập liệu đều có validate rõ ràng, báo lỗi trực tiếp ngay dưới từng ô; hồ sơ khách hàng mặc định ở chế độ **chỉ xem**, phải bấm **Sửa thông tin** mới cho phép chỉnh sửa (bao gồm đổi ảnh đại diện).
- **Ảnh đại diện lưu trực tiếp trong `EMobilityApplet`:** Tự động cắt vuông và nén JPEG (`128×128px`, ≤ 8 KB) ghi xuống EEPROM của thẻ chip qua APDU, đồng thời đồng bộ bản sao vào bảng `customers` trong PostgreSQL để sẵn sàng cho App khách hàng sau này.
- **Phân tách 3 vai trò rõ ràng:**
  - **Khách hàng (`CUSTOMER`)**: Dùng thẻ chip + mã PIN tại Trạm Khách Hàng (`/`).
  - **Nhân viên quầy (`STAFF`)**: Đăng nhập vào Quầy Vận Hành (`/admin`) để cấp phát thẻ mới, mở khóa PIN bằng PUK, đổi gói thành viên, theo dõi thẻ và xe tại trạm.
  - **Quản trị viên (`ADMIN`)**: Có toàn bộ quyền của Nhân viên, cộng thêm quản lý tài khoản nhân viên, quản lý trạm/đội xe, xem lịch sử chuyến đi và nhật ký thao tác hệ thống.
- **Cơ sở dữ liệu PostgreSQL chuẩn hóa, sẵn sàng cho App khách hàng:** Tách `customers` khỏi `cards`, có bảng `stations`, `rental_sessions`, `staff_accounts`, `card_audit_logs`.

### Không nằm trong phạm vi đợt này (Non-goals)
- Chưa xây dựng ứng dụng di động (Mobile App) cho khách hàng — chỉ thiết kế sẵn schema PostgreSQL và cấu trúc backend để dễ dàng mở rộng.
- Chưa xây dựng nghiệp vụ Ví điện tử và Đổi pin (không hiển thị trên giao diện).

### Điều cần tránh (Anti-goals)
- Không hiển thị thuật ngữ kỹ thuật/nội bộ trên giao diện người dùng (`APDU`, `C-APDU`, `R-APDU`, `SW 9000`, `UTF-8 byte`, `Smart Dock`, `EEPROM`).
- Không phá vỡ 9 bài kiểm thử JavaCard hiện có (`ant test`).
- Không cho khách hàng sửa thông tin cá nhân trực tiếp khi chưa bấm nút **Sửa thông tin**.

---

## 2. Kiến trúc Tổng thể & Phương án đã chọn

### Các phương án đã cân nhắc
1. **Frontend (Next.js):**
   - *Cách 1 (Static Export vào `kiosk/web`):* Chỉ chạy 1 tiến trình nhưng không mở đường cho SSR/Node server sau này.
   - *Cách 2 (Next.js server độc lập cổng `3000`, proxy `/api/*` → `:8090`) **(Đã chọn)**.*
2. **Backend (Spring Boot + JavaCard):**
   - *Cách 1 (Spring Boot 3 trên JDK 17 nhúng trực tiếp `CardManager` + `jCardSim` + PC/SC) **(Đã chọn)**.* Đã kiểm chứng thực tế `jcardsim-3.0.4.jar` + `EMobilityApplet` chạy pass 9/9 test trực tiếp trên JDK 17.0.12 của máy.
   - *Cách 2 (Tách thêm dịch vụ cầu nối JDK 8 ở cổng `8091`):* Không cần thiết vì JDK 17 chạy `jCardSim` ổn định, tránh phải vận hành 3 tiến trình.
3. **Lưu trữ ảnh đại diện khách hàng:**
   - *Cách A (Chỉ lưu trên server/PostgreSQL):* Không lưu trên thẻ chip.
   - *Cách B (Lưu trực tiếp trong `EMobilityApplet` + đồng bộ bản sao vào PostgreSQL) **(Đã chọn)**.*

### Sơ đồ kết nối
```
[Browser: Khách hàng (/) & Nhân viên/Admin (/admin)]
        │ HTTP :3000
        ▼
[Next.js App Router (frontend/)]  ── proxy /api/* ──►  [Spring Boot 3 API (backend/, JDK 17, :8090)]
                                                              ├──► [PostgreSQL 17/18 (xanh_sm)]
                                                              └──► [CardService (jCardSim / PC/SC)]
                                                                         └──► [EMobilityApplet (EEPROM)]
```

### Quy ước môi trường & chạy song song
- `applet/`: Biên dịch `.cap` và `.class` bằng Ant + JDK 8 (`build.xml` giữ nguyên, đảm bảo `ant all` luôn pass).
- `backend/`: Dự án Maven Spring Boot 3.3.x (Java 17), nhúng `jcardsim-3.0.4.jar` và `build/applet-classes` (hoặc jar build từ `applet/`), chạy cổng `8090`.
- `frontend/`: Dự án Next.js (Node 22), chạy cổng `3000`, cấu hình `rewrites` chuyển toàn bộ `/api/:path*` sang `http://127.0.0.1:8090/api/:path*`.
- PostgreSQL: Kết nối mặc định tới PostgreSQL cục bộ (`jdbc:postgresql://localhost:5432/xanh_sm`, cấu hình qua biến môi trường `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`) kèm file `docker-compose.yml` tùy chọn cho ai muốn chạy PostgreSQL bằng Docker.
- Thư mục `kiosk/` cũ giữ nguyên để không làm hỏng các test cũ trong `test/`.

---

## 3. Nâng cấp JavaCard Applet — Lưu Ảnh Đại Diện trên Chip

Bổ sung vào `applet/src/com/emobility/applet/EMobilityApplet.java` (giữ nguyên toàn bộ 13 lệnh `INS 0x01..0x33` và cấu trúc 16 byte của `INS_GET_STATUS`):

### Bộ đệm EEPROM
- `public static final short MAX_AVATAR_LEN = (short) 8192;` (8 KB)
- `private final byte[] avatarBuf = new byte[MAX_AVATAR_LEN];`
- `private short avatarLen = 0;`
- `private short avatarWriteOffset = 0;` (tạm giữ tiến độ ghi nhiều gói, chỉ cập nhật `avatarLen` khi gói cuối thành công để tránh ảnh hỏng nếu rút thẻ giữa chừng).

### 2 lệnh APDU mới
1. **`INS_SET_AVATAR = (byte) 0x23`** (Ghi ảnh theo từng gói ≤ 200 byte):
   - **Điều kiện bảo mật:** Thẻ phải đã phát hành (`isIssued == true`) VÀ thỏa một trong hai điều kiện:
     - Khách hàng đã đăng nhập (`userPin.isValidated() == true`), HOẶC
     - Thẻ vừa phát hành xong chưa tạo PIN (`hasPin == false`, cho phép Nhân viên ghi ảnh ban đầu ngay sau `ISSUE_CARD`).
   - **Tham số `P1`:** Cờ điều khiển:
     - Bit `0x01`: Gói đầu tiên (reset `avatarWriteOffset = 0`).
     - Bit `0x02`: Gói cuối cùng (cam kết `avatarLen = avatarWriteOffset`).
     - (`P1 = 0x03` cho ảnh chỉ có 1 gói duy nhất; `P1 = 0x00` cho gói ở giữa; `P1 = 0x03` với `Lc = 0` để xóa ảnh.)
   - **Tham số `P2`:** `0x00` (dự phòng).
   - **Kiểm tra tràn:** Nếu `avatarWriteOffset + lc > MAX_AVATAR_LEN` → ném `SW_FILE_FULL (0x6A84)`.
2. **`INS_GET_AVATAR = (byte) 0x24`** (Đọc ảnh theo từng gói):
   - **Điều kiện:** Thẻ đã phát hành (`isIssued == true`).
   - **Nếu `P1 == (byte) 0xFF && P2 == (byte) 0xFF`:** Trả về 2 byte độ dài `avatarLen` (big-endian) để máy chủ biết chính xác dung lượng ảnh đang có trên chip (`0` nếu chưa có ảnh).
   - **Ngược lại:** `offset = ((P1 & 0xFF) << 8) | (P2 & 0xFF)`. Trả về tối đa `min(200, avatarLen - offset)` byte từ `avatarBuf[offset]`. Nếu `offset >= avatarLen` trả về 0 byte (`9000`).

### Xử lý ảnh tại Backend Spring Boot
- Nhận file upload (`multipart/form-data`), kiểm tra định dạng (`image/jpeg`, `image/png`, `image/webp`) và dung lượng file gốc ≤ 5 MB.
- Tự động cắt vuông chính giữa (center-crop) và thu nhỏ về `128×128px`, nén JPEG (tự giảm chất lượng từ `0.80` xuống dần nếu cần để đảm bảo kích thước cuối **≤ 8.192 byte**).
- Ghi từng gói 200 byte xuống chip qua `INS_SET_AVATAR`, đồng thời cập nhật bản sao `avatar_bytes` vào bảng `customers` trong PostgreSQL và đặt cờ `has_avatar = true` trên `cards`.
- Khi hiển thị trên Kiosk có cắm thẻ: ưu tiên đọc trực tiếp từ thẻ chip qua `INS_GET_AVATAR` (cache trong phiên cắm thẻ để không đọc lặp lại).

---

## 4. Thiết kế Cơ sở dữ liệu PostgreSQL (`xanh_sm`)

Quản lý bằng **Flyway** (`backend/src/main/resources/db/migration/V1__init_schema.sql` và `V2__seed_data.sql`).

### Sơ đồ quan hệ (7 bảng)
```
stations (1) ──< (N) staff_accounts
stations (1) ──< (N) vehicles
stations (1) ──< (N) rental_sessions (start_station_id, end_station_id)

customers (1) ──< (N) cards
customers (1) ──< (N) rental_sessions
cards     (1) ──< (N) rental_sessions
vehicles  (1) ──< (N) rental_sessions

staff_accounts (1) ──< (N) card_audit_logs
cards          (1) ──< (N) card_audit_logs
```

### Chi tiết các bảng

#### 1. `stations` — Trạm xe điện
| Cột | Kiểu | Ràng buộc | Mô tả |
|---|---|---|---|
| `id` | `BIGSERIAL` | `PRIMARY KEY` | Khóa chính |
| `code` | `VARCHAR(32)` | `UNIQUE NOT NULL` | Mã trạm (VD: `ST-HN-01`) |
| `name` | `VARCHAR(120)` | `NOT NULL` | Tên trạm (VD: `Trạm Xanh-SM Cầu Giấy`) |
| `address` | `VARCHAR(255)` | `NOT NULL` | Địa chỉ trạm |
| `latitude` | `DOUBLE PRECISION` | `NULL` | Vĩ độ (sẵn sàng cho bản đồ App) |
| `longitude` | `DOUBLE PRECISION` | `NULL` | Kinh độ (sẵn sàng cho bản đồ App) |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'ACTIVE'` | `ACTIVE` / `INACTIVE` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm tạo |

#### 2. `staff_accounts` — Tài khoản Nhân viên & Quản trị viên
| Cột | Kiểu | Ràng buộc | Mô tả |
|---|---|---|---|
| `id` | `BIGSERIAL` | `PRIMARY KEY` | Khóa chính |
| `username` | `VARCHAR(50)` | `UNIQUE NOT NULL` | Tên đăng nhập |
| `password_hash` | `VARCHAR(255)` | `NOT NULL` | Mật khẩu băm BCrypt |
| `full_name` | `VARCHAR(100)` | `NOT NULL` | Họ và tên |
| `role` | `VARCHAR(20)` | `NOT NULL` | `ADMIN` hoặc `STAFF` |
| `station_id` | `BIGINT` | `REFERENCES stations(id)` | Trạm phụ trách (`NULL` nếu Admin toàn hệ thống) |
| `active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` | Trạng thái hoạt động |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm tạo |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm cập nhật |

#### 3. `customers` — Hồ sơ Khách hàng (tách riêng khỏi Thẻ để sẵn sàng cho App)
| Cột | Kiểu | Ràng buộc | Mô tả |
|---|---|---|---|
| `id` | `BIGSERIAL` | `PRIMARY KEY` | Khóa chính |
| `customer_code` | `VARCHAR(20)` | `UNIQUE NOT NULL` | Mã khách hàng (VD: `KH-2026-001`) |
| `full_name` | `VARCHAR(100)` | `NOT NULL` | Họ và tên |
| `dob` | `VARCHAR(12)` | `NOT NULL` | Ngày sinh (`DD/MM/YYYY`) |
| `id_number` | `VARCHAR(20)` | `UNIQUE NOT NULL` | CCCD / GPLX |
| `phone` | `VARCHAR(20)` | `UNIQUE NULL` | Số điện thoại (tùy chọn ở Kiosk, dùng cho App) |
| `email` | `VARCHAR(120)` | `UNIQUE NULL` | Email (tùy chọn ở Kiosk, dùng cho App) |
| `password_hash` | `VARCHAR(255)` | `NULL` | Mật khẩu App khách hàng (khi kích hoạt App) |
| `avatar_bytes` | `BYTEA` | `NULL` | Bản sao ảnh JPEG (≤ 8 KB) đồng bộ từ thẻ chip |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm tạo |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm cập nhật |

#### 4. `cards` — Thẻ thông minh đã phát hành
| Cột | Kiểu | Ràng buộc | Mô tả |
|---|---|---|---|
| `card_uid` | `VARCHAR(32)` | `PRIMARY KEY` | Mã UID 8 byte dạng HEX từ chip |
| `customer_id` | `BIGINT` | `NOT NULL REFERENCES customers(id)` | Chủ thẻ |
| `tier` | `SMALLINT` | `NOT NULL DEFAULT 0` | `0`: Thường, `1`: Vé tháng, `2`: VIP |
| `puk_code` | `VARCHAR(8)` | `NOT NULL` | Mã mở khóa PUK 8 số riêng của thẻ |
| `has_pin` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Đã đặt mã PIN hay chưa |
| `pin_locked` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Đang bị khóa PIN hay không |
| `pin_tries` | `SMALLINT` | `NOT NULL DEFAULT 3` | Số lượt thử PIN còn lại |
| `has_avatar` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` | Đã ghi ảnh lên chip hay chưa |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'ACTIVE'` | `ACTIVE` / `LOCKED` / `REVOKED` |
| `issued_by` | `BIGINT` | `REFERENCES staff_accounts(id)` | Nhân viên/Admin phát hành |
| `issued_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm phát hành |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm cập nhật |

#### 5. `vehicles` — Đội xe điện & Pin tại trạm
| Cột | Kiểu | Ràng buộc | Mô tả |
|---|---|---|---|
| `vehicle_id` | `VARCHAR(20)` | `PRIMARY KEY` | Mã xe (VD: `EV-HN-001`) |
| `station_id` | `BIGINT` | `NOT NULL REFERENCES stations(id)` | Trạm hiện tại |
| `model` | `VARCHAR(100)` | `NOT NULL` | Dòng xe (VD: `VinFast Evo200`) |
| `battery_serial` | `VARCHAR(20)` | `UNIQUE NOT NULL` | Mã pin đang lắp |
| `battery_soc` | `SMALLINT` | `NOT NULL DEFAULT 100` | Phần trăm pin (`0..100`) |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'AVAILABLE'` | `AVAILABLE` / `RENTED` / `MAINTENANCE` |
| `current_card_uid` | `VARCHAR(32)` | `REFERENCES cards(card_uid)` | Thẻ đang thuê xe (nếu có) |
| `rented_at` | `TIMESTAMPTZ` | `NULL` | Thời điểm nhận xe hiện tại |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm cập nhật |

#### 6. `rental_sessions` — Lịch sử chuyến đi & Biên lai thanh toán
| Cột | Kiểu | Ràng buộc | Mô tả |
|---|---|---|---|
| `id` | `BIGSERIAL` | `PRIMARY KEY` | Khóa chính |
| `customer_id` | `BIGINT` | `NOT NULL REFERENCES customers(id)` | Khách hàng |
| `card_uid` | `VARCHAR(32)` | `NOT NULL REFERENCES cards(card_uid)` | Thẻ dùng để thuê |
| `vehicle_id` | `VARCHAR(20)` | `NOT NULL REFERENCES vehicles(vehicle_id)` | Xe thuê |
| `battery_serial` | `VARCHAR(20)` | `NOT NULL` | Mã pin lúc nhận/trả |
| `start_station_id` | `BIGINT` | `NOT NULL REFERENCES stations(id)` | Trạm nhận xe |
| `end_station_id` | `BIGINT` | `REFERENCES stations(id)` | Trạm trả xe (`NULL` nếu đang đi) |
| `checkout_at` | `TIMESTAMPTZ` | `NOT NULL` | Giờ nhận xe |
| `return_at` | `TIMESTAMPTZ` | `NULL` | Giờ trả xe |
| `duration_sec` | `INTEGER` | `NULL` | Thời gian đi thực tế (giây) |
| `billed_minutes` | `INTEGER` | `NULL` | Số phút tính tiền (làm tròn lên) |
| `tier_at_return` | `SMALLINT` | `NULL` | Hạng thẻ tại thời điểm trả xe |
| `discount_percent` | `SMALLINT` | `NULL` | % ưu đãi áp dụng |
| `gross_fee` | `INTEGER` | `NULL` | Giá gốc (VND) |
| `discount_amount` | `INTEGER` | `NULL` | Số tiền giảm (VND) |
| `final_fee` | `INTEGER` | `NULL` | Tổng tiền thanh toán (VND) |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'ACTIVE'` | `ACTIVE` / `COMPLETED` / `FORCE_CLOSED` |

#### 7. `card_audit_logs` — Nhật ký thao tác hệ thống
| Cột | Kiểu | Ràng buộc | Mô tả |
|---|---|---|---|
| `id` | `BIGSERIAL` | `PRIMARY KEY` | Khóa chính |
| `card_uid` | `VARCHAR(32)` | `REFERENCES cards(card_uid)` | Thẻ liên quan (có thể NULL nếu sự kiện quản trị xe/nhân viên) |
| `actor_staff_id` | `BIGINT` | `REFERENCES staff_accounts(id)` | Nhân viên/Admin thực hiện (`NULL` nếu do khách tại Kiosk) |
| `actor_role` | `VARCHAR(20)` | `NOT NULL` | `CUSTOMER` / `STAFF` / `ADMIN` |
| `action` | `VARCHAR(50)` | `NOT NULL` | VD: `ISSUE_CARD`, `UNBLOCK_PIN`, `CHANGE_TIER`, `UPDATE_INFO`, `UPDATE_AVATAR`, `RENT`, `RETURN`, `CREATE_STAFF`, `UPDATE_VEHICLE` |
| `details` | `TEXT` | `NULL` | Mô tả ngắn gọn bằng tiếng Việt |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` | Thời điểm ghi nhận |

### Dữ liệu khởi tạo mặc định (`V2__seed_data.sql`)
- 1 trạm mặc định: `ST-HN-01` — `Trạm Xanh-SM Cầu Giấy` (`144 Xuân Thủy, Cầu Giấy, Hà Nội`).
- 2 tài khoản vận hành mặc định (mật khẩu mã hóa BCrypt):
  - `admin` / `Admin@123` (vai trò `ADMIN`)
  - `nhanvien` / `Staff@123` (vai trò `STAFF`, gắn `ST-HN-01`)
- 4 xe điện mặc định gắn `ST-HN-01`: `EV-HN-001` (`VinFast Evo200`), `EV-HN-002` (`VinFast Feliz S`), `EV-HN-003` (`Dat Bike Quantum`), `EV-HN-004` (`VinFast Klara S`).

---

## 5. Kiến trúc Backend Spring Boot & Hợp đồng API

### Xác thực & Phân quyền (Spring Security — đề xuất thiết kế)
- Dùng **JWT ký HS256 lưu trong HTTP-only Cookie** (`xanhsm_token`) — an toàn hơn localStorage, tự động đi qua proxy của Next.js (`/api/*`), có endpoint `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me`.
- **Phân quyền route API:**
  - **Công khai cho Trạm Khách Hàng** (bảo vệ bằng thẻ chip + PIN trên phần cứng): `/api/state`, `/api/card/**` (trừ `/api/card/reset` yêu cầu `STAFF`/`ADMIN`), `/api/pin/**`, `/api/info`, `/api/avatar`, `/api/rental/**`, `/api/auth/**`.
  - **Yêu cầu vai trò `STAFF` hoặc `ADMIN`:** `/api/staff/**` (cấp thẻ mới, phát hành kèm ảnh, mở khóa PUK, đổi hạng, danh sách thẻ, danh sách xe tại trạm, lắp phôi thẻ mới).
  - **Chỉ dành cho `ADMIN`:** `/api/admin/staff/**` (quản lý tài khoản nhân viên), `/api/admin/vehicles/**` (thêm/sửa/bảo trì/đặt lại trạng thái xe), `/api/admin/stations` (chỉ đọc danh sách trạm để gán cho nhân viên/xe; chưa làm CRUD trạm trong đợt này), `/api/admin/trips` (lịch sử chuyến đi & thống kê doanh thu), `/api/admin/audit-logs` (nhật ký hệ thống).
- Tất cả DTO đầu vào có **Jakarta Bean Validation** (`@NotBlank`, `@Pattern`, `@Size`, `@Min`, `@Max`) kèm `GlobalExceptionHandler` trả JSON thống nhất `{ "ok": false, "error": "...", "fieldErrors": { ... } }`.

### Danh sách API chính
- **Auth nhân sự:** `POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me`
- **Trạng thái & Thẻ (dùng `X-Kiosk-Side: customer | admin`):** `GET /api/state`, `POST /api/card/mode`, `POST /api/card/connect`, `POST /api/card/disconnect`, `POST /api/card/select-sim`, `POST /api/card/reset` (STAFF/ADMIN)
- **PIN & Hồ sơ khách hàng:** `POST /api/pin/create`, `POST /api/pin/verify`, `POST /api/pin/change`, `POST /api/pin/logout`, `GET /api/info`, `POST /api/info`
- **Ảnh đại diện (đọc/ghi thẳng vào `EMobilityApplet`):**
  - `GET /api/avatar` — đọc ảnh JPEG trực tiếp từ chip thẻ đang cắm (trả `image/jpeg` hoặc `404` nếu chưa có ảnh)
  - `GET /api/staff/cards/{cardUid}/avatar` — đọc bản sao ảnh từ PostgreSQL cho bảng danh sách thẻ (không cần cắm thẻ)
  - `POST /api/avatar` (`multipart/form-data`, field `file`) — nén `128×128` JPEG ≤ 8 KB, ghi xuống chip (cho phép khách đang đăng nhập hoặc nhân viên ngay sau khi cấp thẻ) và đồng bộ vào `customers.avatar_bytes`
- **Thuê & Trả xe:** `GET /api/rental`, `POST /api/rental/rent`, `POST /api/rental/return`
- **Quầy Nhân Viên (`STAFF` + `ADMIN`):** `GET /api/staff/cards`, `POST /api/staff/issue`, `POST /api/staff/unblock`, `POST /api/staff/tier`
- **Quản trị hệ thống (`ADMIN`):**
  - `GET/POST/PUT /api/admin/staff` & `PATCH /api/admin/staff/{id}/status`
  - `GET/POST/PUT /api/admin/vehicles`
  - `GET /api/admin/stations`
  - `GET /api/admin/trips` (kèm tổng hợp doanh thu, số chuyến)
  - `GET /api/admin/audit-logs`

### Quy ước nghiệp vụ & edge-case đã chốt (Đề xuất thiết kế)
1. **Cấp phát thẻ khi khách hàng đã tồn tại (`POST /api/staff/issue`):**
   - Nếu cả `customer_code` và `id_number` (CCCD/GPLX) chưa tồn tại → tạo mới bản ghi `customers` rồi gắn thẻ mới vào `cards`.
   - Nếu cả `customer_code` và `id_number` cùng khớp với 1 khách hàng đã có → gắn thẻ mới vào khách hàng đó (hỗ trợ cấp thêm / cấp lại thẻ mà không mất lịch sử) và cập nhật lại họ tên/ngày sinh mới nhất.
   - Nếu chỉ trùng 1 trong 2 trường (xung đột danh tính) → trả lỗi `400` rõ ràng để nhân viên kiểm tra lại.
2. **Phạm vi Trạm (`stations`):**
   - Đợt này seed sẵn 1 trạm mặc định (`ST-HN-01`), API `GET /api/admin/stations` ở chế độ chỉ đọc để chọn trạm khi tạo nhân viên/xe (chưa làm màn hình thêm/xóa trạm).
   - Trạm Kiosk đọc mã trạm mặc định từ cấu hình `xanhsm.station.code=ST-HN-01` để ghi `start_station_id` / `end_station_id` khi thuê/trả xe.
   - Tài khoản `STAFF` gắn với `station_id` nào sẽ thấy và giám sát đội xe thuộc trạm đó (nếu `station_id` là `NULL` thì thấy toàn bộ).
3. **Vòng đời `cards.status`:**
   - Trong đợt này `cards.status` đồng bộ trực tiếp theo trạng thái chip (`LOCKED` khi `pin_locked = true`, `ACTIVE` khi hoạt động bình thường); giá trị `REVOKED` được chuẩn bị sẵn trong schema cho tính năng báo mất thẻ trên App sau này (chưa thêm nút thu hồi thẻ trong đợt này để giữ giao diện gọn).
4. **Đồng bộ `jCardSim` (RAM) với PostgreSQL khi khởi động lại server:**
   - Thẻ ảo `jCardSim` chỉ tồn tại trong RAM mỗi phiên chạy (thẻ PC/SC vật lý lưu bền vững trên phần cứng). Nếu server khởi động lại khi đang có xe `RENTED` bởi thẻ ảo cũ, `ADMIN` có quyền chuyển trạng thái xe đó về `AVAILABLE` hoặc `MAINTENANCE` trên mục Quản lý đội xe; hệ thống sẽ tự đóng bản ghi `rental_sessions` đang treo với trạng thái `FORCE_CLOSED` và ghi vào `card_audit_logs`.

---

## 6. Giao diện Xanh-SM trên Next.js (`frontend/`)

### Nhận diện thương hiệu & Ngôn từ
- **Màu chủ đạo Xanh SM Cyan:** `#00B5AD` (hover `#009B94`, nền nhấn `#E6F8F7`), nền trang sáng `#F5F7F9`, thẻ trắng `#FFFFFF` viền mảnh `#E2E8F0`, chữ chính `#0F172A`.
- **Dọn sạch 100% yếu tố demo:** Không có APDU Log, không có "Thử PIN sai", không có "Nạp thẻ mẫu", không có 2 tab "Sắp ra mắt".
- **Ngôn từ đơn giản:** `Xanh-SM`, `Thẻ ảo / Đầu đọc thẻ`, `Thêm thẻ mới`, `Mã thẻ`, `Mã mở khóa (PUK)`, `Xác nhận xe đã khóa vào trạm`, `Mã pin trên xe trả`.

### Các tuyến màn hình (Routes)

#### 1. Trạm Khách Hàng (`/`)
- **Header:** Logo **Xanh-SM** · `Trạm Khách Hàng` + cụm gọn chọn `Thẻ ảo` / `Đầu đọc thẻ`, chọn thẻ, nút `Cắm thẻ` / `Rút thẻ`.
- **2 tab chính:** `Tài khoản` và `Thuê & Trả xe`.
- **Tab Tài khoản:**
  - Đầy đủ trạng thái: Thẻ đang dùng ở quầy / Chưa cắm thẻ / Thẻ chưa kích hoạt / Tạo PIN lần đầu / Đăng nhập PIN (bàn phím số cảm ứng lớn, không có nút Thử PIN sai) / Thẻ bị khóa.
  - **Khi đã đăng nhập:**
    - Thẻ thành viên nổi bật hiển thị **ảnh đại diện đọc trực tiếp từ thẻ chip** (hoặc chữ cái viết tắt nếu chưa có ảnh), họ tên, hạng thành viên, mã KH, ngày sinh, CCCD/GPLX.
    - Mục **Thông tin cá nhân (Chế độ Xem / Sửa):** Mặc định **chỉ xem**. Chỉ khi bấm **Sửa thông tin** mới mở chỉnh sửa `Họ và tên`, `Ngày sinh`, `CCCD / GPLX` và **chọn/tải lên ảnh đại diện mới** (xem trước ngay ảnh tròn + nút lưu ghi trực tiếp xuống thẻ chip), kèm nút **Lưu thay đổi** và **Hủy**. `Mã khách hàng` và `Gói thành viên` giữ chỉ đọc.
    - Mục **Đổi mã PIN**: PIN hiện tại, PIN mới, xác nhận PIN mới.
- **Tab Thuê & Trả xe:** Chọn xe điện (thanh pin trực quan, giá `400 đ/phút` + ưu đãi hạng thẻ), đồng hồ đếm giờ thuê trực tiếp, xác nhận trả xe đơn giản, biên lai thanh toán rõ ràng.

#### 2. Đăng nhập Vận hành (`/admin/login`) & Cổng Nhân Viên / Quản Trị (`/admin`)
- Khi chưa đăng nhập: tự chuyển về `/admin/login` (form đăng nhập gọn đẹp thương hiệu Xanh-SM, validate đầy đủ).
- Sau khi đăng nhập: thanh đầu trang hiển thị tên người dùng, nhãn vai trò (**Nhân viên** hoặc **Quản trị viên**), cụm kết nối thẻ và nút **Đăng xuất**.
- **Điều hướng theo vai trò:**
  - **Nhân viên (`STAFF`)** thấy 2 mục:
    1. **Cấp phát & Hỗ trợ thẻ:** Lắp thẻ mới + form cấp thẻ (có **chọn ảnh đại diện khách hàng** xem trước, ghi thẳng xuống chip sau khi phát hành), mở khóa PIN bằng PUK, đổi gói thành viên, bảng danh sách thẻ đã phát hành (có ảnh đại diện nhỏ).
    2. **Đội xe tại trạm:** Giám sát tình trạng xe và pin.
  - **Quản trị viên (`ADMIN`)** thấy 2 mục trên **cộng thêm 3 mục quản trị**:
    3. **Quản lý đội xe:** Thêm xe mới, chỉnh sửa thông tin xe/pin, chuyển trạng thái `Sẵn sàng` / `Bảo trì`.
    4. **Quản lý nhân viên:** Danh sách tài khoản, tạo tài khoản `STAFF`/`ADMIN`, bật/tắt khóa tài khoản.
    5. **Lịch sử chuyến đi & Nhật ký:** Thẻ thống kê nhanh (tổng chuyến, tổng doanh thu, thẻ đang hoạt động), bảng lịch sử chuyến đi & biên lai, bảng nhật ký thao tác.

### Quy tắc kiểm tra hợp lệ (Validation — áp dụng cả Frontend lẫn Backend)
Mọi lỗi hiển thị ngay dưới ô nhập liệu với viền đỏ, tự xóa khi sửa đúng, chặn gửi form khi còn lỗi:

| Trường | Quy tắc | Thông báo lỗi |
|---|---|---|
| **Mã khách hàng** | 3–20 ký tự, chỉ chữ không dấu, số, `-`, `_` (≤ 20 byte UTF-8) | "Mã khách hàng từ 3–20 ký tự, chỉ gồm chữ, số, dấu - hoặc _." |
| **Họ và tên** | ≥ 2 ký tự, chỉ chữ cái tiếng Việt và khoảng trắng, vừa bộ nhớ thẻ (≤ 64 byte UTF-8) | "Vui lòng nhập họ tên hợp lệ (chỉ gồm chữ cái và khoảng trắng)." |
| **Ngày sinh** | `DD/MM/YYYY`, ngày thật trên lịch, tuổi từ 16 đến 100 | "Ngày sinh không hợp lệ (định dạng DD/MM/YYYY, từ 16 tuổi trở lên)." |
| **CCCD / GPLX** | Đúng 9 chữ số hoặc 12 chữ số (`0-9`) | "Số CCCD / GPLX phải gồm 9 hoặc 12 chữ số." |
| **Ảnh đại diện** | Định dạng JPG, PNG hoặc WebP; dung lượng file gốc ≤ 5 MB | "Chỉ hỗ trợ ảnh JPG, PNG hoặc WebP (tối đa 5 MB)." |
| **Mã PIN** | 4–8 chữ số (`0-9`); xác nhận phải khớp; PIN mới khác PIN cũ | "Mã PIN phải gồm 4 đến 8 chữ số." |
| **Mã mở khóa (PUK)** | Đúng 8 chữ số (`0-9`) | "Mã mở khóa (PUK) phải gồm đúng 8 chữ số." |
| **Tài khoản đăng nhập / Tạo nhân viên** | Tên đăng nhập 4–30 ký tự (`a-z`, `0-9`, `_`, `.`); mật khẩu ≥ 6 ký tự | "Tên đăng nhập từ 4–30 ký tự, không dấu, không khoảng trắng." |

---

## 7. Phần để lại cho người triển khai (Builder)

- Cấu trúc package chi tiết trong `backend/src/main/java/com/xanhsm/...` và `frontend/src/...`.
- Cấu hình Maven (`pom.xml`) để nạp `jcardsim-3.0.4.jar` và `build/applet-classes` (hoặc script build tự động biên dịch `applet/` trước khi chạy `backend/`).
- Chi tiết ảnh nén JPEG (`javax.imageio.ImageIO` + `ImageWriteParam` điều chỉnh quality vòng lặp để đảm bảo ≤ 8192 byte).
- Script khởi chạy tiện lợi trên Windows PowerShell (`bin/start_xanh_sm.ps1`) khởi động Spring Boot `:8090` và Next.js `:3000`.
- Bổ sung unit/integration test cho 2 lệnh APDU ảnh mới (`INS_SET_AVATAR`, `INS_GET_AVATAR`), kiểm thử Spring Boot API & phân quyền `STAFF`/`ADMIN`, và kiểm thử build Next.js (`npm run build`).
