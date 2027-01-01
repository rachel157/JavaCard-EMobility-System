# Xanh-SM — Hệ thống Thuê Xe Điện Thẻ Thông Minh JavaCard

Hệ thống thuê xe điện Xanh-SM dùng thẻ thông minh **JavaCard 3.0.4 Classic** kết hợp **Spring Boot 3** (chạy trên JDK 17 hoặc 21), **PostgreSQL** và **Next.js 15 (React 19 + Tailwind CSS)**.

## Kiến trúc hệ thống

```
Trình duyệt ──(cookie HttpOnly, X-Requested-With: XanhSM)──► Next.js :3000
                                                              │  src/middleware.ts (Node runtime)
                                                              │  + X-Kiosk-Key (chỉ phía server)
                                                              ▼
                                                     Spring Boot :8090 ──► PostgreSQL
                                                              │
                                                              ▼  APDU (CLA 0x80)
                                             Thẻ ảo jCardSim / đầu đọc PC/SC thật
```

### JavaCard Applet (`applet/`)

AID package `45 4D 4F 42 00 01`, applet `45 4D 4F 42 00 01 01`.

- **UID thẻ 16 byte.** Lệnh phát hành (ISSUE) có thể nhận UID tường minh do Backend cấp.
- **Không có PUK trên chip.** PUK chỉ nằm trên Server, băm **BCrypt (cost 12)**, và chỉ **hiển thị đúng 1 lần** cho nhân viên lúc phát hành, ghi đè hoặc cấp lại. Không ai tra cứu lại được PUK; nếu khách làm mất thì nhân viên phải cấp lại PUK mới.
- **PIN** 4–8 chữ số (`OwnerPIN`), khóa sau 3 lần nhập sai.
- **Ủy quyền thao tác quản trị và giá trị bằng chữ ký Issuer.** Backend giữ khóa riêng Issuer RSA-1024, mã hóa AES-256-GCM bằng `ISSUER_KEY_SECRET`. Khóa công khai được nạp lên thẻ một lần lúc cá nhân hóa (`SET_ISSUER_KEY`).
  - Các lệnh ISSUE, WIPE, UNBLOCK_PIN, SET_TIER, RENT, SWAP, RETURN, TOPUP và REDEEM đều phải kèm chữ ký `SHA1withRSA` trên `uid ‖ INS ‖ P1 ‖ dữ liệu lệnh ‖ nonce`.
  - `nonce` 16 byte do thẻ sinh (`GET_ADMIN_CHALLENGE`), nằm trong RAM và chỉ dùng 1 lần, nên lệnh cũ không phát lại được.
- **Xác thực thẻ.** Mỗi thẻ tự sinh cặp khóa RSA-1024 khi phát hành. Backend lưu khóa công khai và kiểm tra bằng thử thách–phản hồi (`SIGN_CHALLENGE`).
  - Thẻ chưa đăng ký khóa công khai bị từ chối mọi thao tác giá trị, với thông báo "Thẻ chưa đăng ký khóa công khai — cần phát hành lại".
- **Mã hóa dữ liệu trên thẻ.** Khóa chủ **MK AES-128** được bọc (wrap) bằng **KEK dẫn xuất từ PIN**: SHA-256 lặp 32 lần trên `PIN ‖ salt`.
  - Hồ sơ khách hàng và ảnh đại diện lưu trên EEPROM dưới dạng **mã hóa AES-128-CBC**. MK và KEK chỉ tồn tại trong RAM.
  - Ngay sau `CREATE_PIN`, Backend tự đẩy hồ sơ và ảnh đại diện lên chip (đã mã hóa). Bước phát hành không còn ghi hồ sơ lên chip.
- **Ví điện tử trên thẻ** (số dư, bộ đếm giao dịch, Eco-Points, nhật ký 5 giao dịch gần nhất).
  - Mỗi giao dịch nạp tiền, trả cước hoặc đổi điểm trả về **biên lai do thẻ ký RSA**, gồm `uid, loại, txCounter, số tiền, số dư mới, thời điểm, nonce server`. Backend kiểm tra chữ ký trước khi ghi CSDL.
  - Nếu chip đã ghi nhưng CSDL rollback, giao dịch được lưu ở trạng thái `PENDING_RECONCILIATION` và thẻ bị khóa chờ đối soát.
- **Thuê, đổi pin, trả xe trên chip**, giảm cước theo hạng thành viên: **Thường 0%**, **Vé tháng -20%**, **VIP -40%**.
- Chi tiết APDU: xem mã nguồn `applet/src/com/emobility/applet/EMobilityApplet.java`.
- **Giới hạn đã biết:**
  - RSA-1024/SHA-1 (jCardSim không hỗ trợ RSA_SHA_256, và chữ ký 2048-bit vượt quá APDU ngắn).
  - Lần `SET_ISSUER_KEY` đầu tiên là trust-on-first-use, nên cá nhân hóa phải làm trong môi trường kiểm soát.
  - Dữ liệu mã hóa trên thẻ không có MAC.
  - Lệnh TOPUP không yêu cầu PIN khách hàng.

### Backend Spring Boot (`backend/`, cổng `8090`)

- Kết nối thẻ ảo (`jCardSim`) hoặc đầu đọc thật (`PC/SC`). Dữ liệu được lưu trên PostgreSQL, migrate bằng Flyway.
- **Khóa thiết bị Kiosk.** Các endpoint `/api/state`, `/api/info`, `/api/avatar`, `/api/card/**`, `/api/pin/**` và `/api/rental/**` yêu cầu header `X-Kiosk-Key` bằng `KIOSK_API_KEY`. Thiếu hoặc sai khóa sẽ nhận 401.
- **Chống CSRF.** Mọi request `/api/**` không phải GET (kể cả đăng nhập và upload multipart) phải có header `X-Requested-With: XanhSM`, nếu không sẽ nhận 403. Cookie là `HttpOnly`, `SameSite=Lax` và mặc định `Secure` ngoài profile dev.
- **Chống dò mật khẩu.**
  - Sai 5 lần liên tiếp (theo tài khoản, mã KH hoặc IP) sẽ bị khóa 5 phút và nhận **429** kèm thông báo tiếng Việt. Áp dụng cho đăng nhập nhân viên, đăng nhập khách hàng và kích hoạt App.
  - Lỗi đăng nhập nhân viên luôn là thông báo chung, có so BCrypt giả cho tài khoản không tồn tại, và được ghi nhật ký `auth_audit_logs`.
- **JWT có token version.** Mỗi request đều tải lại tài khoản từ CSDL (vai trò, trạm, trạng thái).
  - Đăng xuất, đổi hoặc đặt lại mật khẩu, đổi vai trò, đổi trạm, hoặc khóa tài khoản đều tăng `token_version`. Mọi token cũ lập tức hết hiệu lực.
- **Kích hoạt App bằng mã kích hoạt dùng 1 lần.** Mã gồm 10 ký tự, lưu BCrypt, hết hạn sau 7 ngày, và chỉ hiển thị 1 lần cho nhân viên khi phát hành hoặc ghi đè thẻ.
- **Mật khẩu App khách hàng** dài ≥ 8 ký tự, gồm cả chữ cái và chữ số.
- **Tài khoản mặc định.** Ngoài profile dev, `admin/Admin@123` và `nhanvien/Staff@123` bị vô hiệu hóa. Nếu có `XANHSM_*_INITIAL_PASSWORD` thì mật khẩu được đổi tự động.
- **Hạn mức nạp tiền** cho nhân viên và quản trị viên.
- **Thuê và trả xe gắn với trạm của Kiosk** (`KIOSK_STATION_CODE`).
- **Chống gian lận đổi pin.** Pin mới phải có trong kho tại trạm và SoC chỉ được giảm. Thời gian chờ giữa 2 lần đổi pin là 5 phút; thưởng +10 Eco-Points khi pin trả 15%–50% tối đa 3 lần nhận thưởng/ngày.
- **Giảm lộ thông tin cá nhân.** Ở phía khách hàng, `/api/state` chỉ trả nhãn và UID thẻ đã che, và không có thông tin người đang thuê xe.

### Frontend Next.js (`frontend/`, cổng `3000`)

- **Trạm Khách Hàng (`/`)**: tạo PIN lần đầu, đăng nhập PIN, xem và cập nhật hồ sơ, ảnh đại diện, đổi PIN, thuê, đổi pin, trả xe và nhận biên lai.
- **App Khách Hàng (`/app/login`, `/app`)**:
  - Đăng nhập.
  - Kích hoạt từ thẻ đã cấp, cần mã KH, CCCD/GPLX và **mã kích hoạt** do nhân viên cấp.
  - Đăng ký mới.
  - Thẻ thành viên điện tử, trạm, lịch sử chuyến và tài khoản.
- **Quầy Nhân Viên (`/staff/login`, `/staff`)**:
  - Phát hành thẻ, kèm hiển thị **một lần** PUK và mã kích hoạt App (có nút sao chép và thời hạn).
  - Ghi đè thẻ, mở khóa PIN bằng PUK, cấp lại PUK, đổi gói, nạp ví, đội xe và tủ pin.
- **Cổng Quản Trị (`/admin/login`, `/admin`)**: đội xe, trạm, nhân viên, báo cáo chuyến đi, nhật ký và khóa Issuer. Có bảng đối soát giao dịch ví, gồm cột **trạng thái** (`COMPLETED` / `PENDING_RECONCILIATION`) và xuất CSV.
- **Proxy `/api/*` phía server (`src/middleware.ts`).**
  - Mọi request `/api/*` được rewrite sang `BACKEND_URL`. Middleware truyền nguyên body (kể cả multipart), mã trạng thái và mọi `Set-Cookie`.
  - Với các đường dẫn kiosk, middleware gắn `X-Kiosk-Key` lấy từ biến môi trường server `KIOSK_API_KEY`. Header `X-Kiosk-Key` do trình duyệt gửi lên luôn bị loại bỏ.
  - Khóa này không có tiền tố `NEXT_PUBLIC_`, không nằm trong bundle JS gửi cho trình duyệt, và không xuất hiện trong response.

## Yêu cầu môi trường

- **JDK 8** (Adoptium) và **Apache Ant** để biên dịch applet và `.cap` (JavaCard SDK 3.0.4, jCardSim 3.0.4)
- **JDK 17 hoặc 21** và **Apache Maven 3.9+** cho Backend
- **Node.js 22.6+** và **npm** cho Frontend (`npm test` dùng `node --experimental-strip-types`)
- **PostgreSQL 15+** (cài cục bộ hoặc dùng Docker Compose)

## Thiết lập PostgreSQL

**Cách 1 — Docker Compose:**
```powershell
docker compose -f backend/docker-compose.yml up -d
```

**Cách 2 — PostgreSQL cục bộ:** tạo database `xanh_sm` (mặc định `postgres` / `postgres`, cổng `5432`). Có thể cấu hình qua `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.

## Biến môi trường

### Backend

| Biến | Bắt buộc ngoài dev | Mặc định | Ý nghĩa |
| --- | --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | – | – | `dev` để dùng các giá trị mặc định công khai trong `application-dev.yml` (**chỉ để phát triển**) |
| `JWT_SECRET` | **có** | dev: có sẵn | Khóa ký JWT (≥ 32 byte) |
| `KIOSK_API_KEY` | **có** (≥ 16 ký tự) | dev: `xanh-sm-dev-kiosk-key-2026` | Khóa thiết bị Kiosk, phải **trùng** với `KIOSK_API_KEY` của Next.js |
| `ISSUER_KEY_SECRET` | **có** (≥ 32 ký tự) | dev: dẫn xuất từ JWT secret dev | Mã hóa khóa riêng Issuer trong CSDL |
| `PII_KEY_SECRET` | **có** (≥ 32 ký tự) | dev: giá trị mặc định công khai | AES-256-GCM cho CCCD và ngày sinh khách hàng (R2-3). Mất khóa thì mất dữ liệu này |
| `PII_INDEX_SECRET` | **có** (≥ 32 ký tự, khác `PII_KEY_SECRET`) | dev: giá trị mặc định công khai | HMAC-SHA256 chỉ mục mù `id_number_hmac` (chống trùng CCCD, tra cứu khi kích hoạt) |
| `PASSWORD_BCRYPT_COST` | không | 12 | BCrypt cost cho mật khẩu; hash cost thấp hơn được băm lại khi đăng nhập |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | – | `jdbc:postgresql://localhost:5432/xanh_sm`, `postgres`/`postgres` | Kết nối PostgreSQL |
| `PORT` | – | `8090` | Cổng HTTP |
| `COOKIE_SECURE` | – | `true` (dev: `false`) | Cờ `Secure` của cookie phiên |
| `TRUSTED_PROXIES` | – | `127.0.0.1,0:0:0:0:0:0:0:1,::1` | Các proxy được tin `X-Forwarded-For` (Next.js) |
| `KIOSK_STATION_CODE` / `KIOSK_STATION_ID` | – | `ST-HN-01` / rỗng | Trạm mà Kiosk thuộc về |
| `XANHSM_ADMIN_INITIAL_PASSWORD` / `XANHSM_STAFF_INITIAL_PASSWORD` | – | rỗng | Mật khẩu (≥ 10 ký tự) thay cho tài khoản mặc định; nếu rỗng thì tài khoản mặc định bị vô hiệu hóa ngoài dev |
| `TOPUP_STAFF_MAX_PER_TX` / `TOPUP_STAFF_MAX_PER_DAY` / `TOPUP_ADMIN_MAX_PER_TX` | – | 5 000 000 / 20 000 000 / 50 000 000 | Hạn mức nạp ví (VND) |
| `R2_ENABLED`, `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET`, `R2_PUBLIC_URL` | – | – | Lưu ảnh đại diện trên Cloudflare R2 |

### Frontend (chỉ đọc phía server, xem `frontend/.env.example`)

| Biến | Mặc định | Ý nghĩa |
| --- | --- | --- |
| `BACKEND_URL` | `http://127.0.0.1:8090` | Đích mà middleware proxy `/api/*` tới |
| `KIOSK_API_KEY` | – (bắt buộc) | Gắn vào header `X-Kiosk-Key` của các request kiosk. Thiếu biến này thì backend trả 401 "Thiết bị Kiosk chưa được xác thực…" |

Hai biến trên đọc lúc chạy, nên đổi giá trị chỉ cần khởi động lại `next start`/`next dev`, không cần build lại.

## Tài khoản mặc định (Flyway seed — chỉ dùng trong profile `dev`)

| Vai trò | Tên đăng nhập | Mật khẩu |
| --- | --- | --- |
| Quản trị viên (`ADMIN`) | `admin` | `Admin@123` |
| Nhân viên (`STAFF`) | `nhanvien` | `Staff@123` |

Ngoài profile `dev`, hai tài khoản này bị vô hiệu hóa, hoặc được đổi mật khẩu nếu có `XANHSM_*_INITIAL_PASSWORD`.

## Khởi chạy nhanh toàn bộ hệ thống

```powershell
.\bin\start_xanh_sm.ps1
```

Script sẽ:
- chọn JDK 17, hoặc JDK 21 nếu không có JDK 17 (`C:\Program Files\Java\jdk-17` → `jdk-21`);
- tìm Maven trên `PATH` hoặc trong `~/.m2/wrapper/dists`;
- đặt các biến dev (`SPRING_PROFILES_ACTIVE=dev`, `KIOSK_API_KEY`, `BACKEND_URL`) **giống nhau** cho cả Backend và Next.js;
- mở hai cửa sổ: Backend `:8090` và Frontend `:3000`.

Sau khi khởi động:
- **Trạm Khách Hàng:** `http://localhost:3000/`
- **App Khách Hàng:** `http://localhost:3000/app` (`0901000001` / `Customer@123`, hoặc kích hoạt tài khoản mới bằng `KH-CG-0003` + CCCD `001200001003` + mã `XSMDEV2345`)
- **Quầy Nhân Viên:** `http://localhost:3000/staff` (`nhanvien` / `Staff@123` tại Cầu Giấy; `nhanvien_hk`, `nhanvien_md`, `nhanvien_dd`, `nhanvien_ht` tại 4 trạm còn lại)
- **Cổng Quản Trị Viên:** `http://localhost:3000/admin` (`admin` / `Admin@123`, dev — sẵn 2 giao dịch `PENDING_RECONCILIATION` để thử luồng chốt đối soát)
- **4 thẻ ảo `jCardSim` sống nạp sẵn (dev, bật/tắt qua `DEMO_SEED_ENABLED`):**
  - `Thẻ #1` (`ST01-260101-0001`, VIP, PIN `123456`, PUK `11223344`): ví `119.000đ`, `10 Eco-Points`, sẵn ảnh & đủ 4 loại log on-chip.
  - `Thẻ #2` (`ST01-260101-0002`, Vé tháng, PIN `123456`, PUK `22334455`): ví `80.000đ`, **đang thuê `EV-HN-002`** sẵn sàng đổi pin/trả xe ngay.
  - `Thẻ #3` (`ST01-260101-0003`, Thường, chưa có PIN, PUK `33445566`): sẵn ảnh trong DB (tự đẩy xuống chip khi tạo PIN) & mã kích hoạt App `XSMDEV2345`.
  - `Thẻ #4` (`ST01-260101-0004`, Vé tháng, **khóa PIN 0/3**, PUK `44556677`): ví `45.000đ`, sẵn sàng mở khóa PIN bằng PUK tại Quầy.
  - `Thẻ #5`: phôi trắng sẵn sàng phát hành mới.
- **Backend API:** `http://localhost:8090`. Gọi trực tiếp các endpoint kiosk mà không có `X-Kiosk-Key` sẽ nhận 401, vì phải đi qua Next.js.

## Kiểm thử & Build

```powershell
# 1. Biên dịch Applet (.cap) và chạy kiểm thử Applet trên jCardSim (JDK 8)
#    -> 23 bài kiểm thử (Milestone1 4, Rental 5, Avatar 4, CryptoAuth 4, SecurityHardening 6)
ant clean all

# 2. Kiểm thử Backend (JDK 17 hoặc 21) — số lượng: xem kết quả `mvn test`
mvn -B -f backend/pom.xml test

# 3. Kiểm thử unit Frontend (validation, bộ lọc danh sách, CSV) — 20 bài kiểm thử
npm --prefix frontend test

# 4. Build production Frontend
npm --prefix frontend run build
```
