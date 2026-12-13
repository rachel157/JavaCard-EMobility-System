# Xanh-SM — Hệ thống Thuê Xe Điện Thẻ Thông Minh JavaCard

Hệ thống thuê xe điện Xanh-SM ứng dụng thẻ thông minh **JavaCard 3.0.4 Classic** kết hợp **Spring Boot 3 (Java 17)**, **PostgreSQL** và **Next.js 15 (React 19 + Tailwind CSS)**.

## Kiến trúc hệ thống

- **JavaCard Applet (`applet/`)**: Lưu trữ định danh thẻ (`8 byte`), mã PIN/PUK bảo mật (khóa sau 3 lần sai PIN, mở khóa bằng PUK riêng), thông tin thành viên, ảnh đại diện nén trực tiếp trên chip và lõi thuê/trả xe tự động tính cước theo hạng thành viên (**Thường 0%**, **Vé tháng -20%**, **VIP -40%**).
- **Backend Spring Boot (`backend/`, cổng `8090`)**:
  - Kết nối thẻ ảo (`jCardSim`) hoặc đầu đọc thẻ thật (`PC/SC`).
  - Xác thực nhân sự bằng JWT lưu trong cookie `HttpOnly` với phân quyền `STAFF` / `ADMIN`.
  - Lưu trữ dữ liệu trạm, đội xe, khách hàng, thẻ, lịch sử chuyến đi và nhật ký thao tác trên **PostgreSQL** (tự động migrate với Flyway).
- **Frontend Next.js (`frontend/`, cổng `3000`)**:
  - **Trạm Khách Hàng (`/`)**: Kích hoạt mã PIN lần đầu, đăng nhập PIN, xem/cập nhật hồ sơ và ảnh đại diện, đổi PIN, thuê và trả xe điện nhận biên lai tức thì.
  - **App Khách Hàng (`/app/login` & `/app`)**: Ứng dụng di động dành cho khách hàng (đăng nhập, kích hoạt từ thẻ đã cấp, đăng ký mới, xem thẻ thành viên điện tử, tra cứu trạm xe điện, lịch sử chuyến đi và cập nhật tài khoản).
  - **Quầy Nhân Viên (`/staff/login` & `/staff`)**: Cấp phát thẻ mới (kèm ảnh đại diện), tra cứu PUK, mở khóa PIN, đổi gói thành viên, theo dõi đội xe tại trạm.
  - **Cổng Quản Trị Viên (`/admin/login` & `/admin`)**: Quản lý đội xe (thêm/sửa/bảo trì/thu hồi xe), quản lý tài khoản nhân viên, báo cáo chuyến đi/doanh thu và nhật ký hệ thống (có lối tắt chuyển sang Quầy Nhân Viên khi cần).

## Yêu cầu môi trường

- **JDK 8** (cho JavaCard SDK 3.0.4 & Apache Ant biên dịch `.cap`)
- **JDK 17** & **Apache Maven 3.6+** (cho Spring Boot Backend)
- **Node.js 20+** & **npm** (cho Next.js Frontend)
- **PostgreSQL 15+** (cài cục bộ hoặc chạy bằng Docker Compose)

## Thiết lập PostgreSQL

Chọn một trong hai cách:

**Cách 1 — Docker Compose:**
```powershell
docker compose -f backend/docker-compose.yml up -d
```

**Cách 2 — PostgreSQL cài đặt cục bộ:**
Tạo database `xanh_sm` với tài khoản mặc định trong `backend/src/main/resources/application.yml` (`postgres` / `postgres`, cổng `5432`) hoặc cấu hình qua biến môi trường `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.

## Tài khoản mặc định (Flyway seed)

| Vai trò | Tên đăng nhập | Mật khẩu |
| --- | --- | --- |
| Quản trị viên (`ADMIN`) | `admin` | `Admin@123` |
| Nhân viên (`STAFF`) | `nhanvien` | `Staff@123` |

## Khởi chạy nhanh toàn bộ hệ thống

Mở PowerShell tại thư mục gốc dự án và chạy:

```powershell
.\bin\start_xanh_sm.ps1
```

Sau khi khởi động, truy cập:
- **Trạm Khách Hàng:** `http://localhost:3000/`
- **App Khách Hàng:** `http://localhost:3000/app`
- **Quầy Nhân Viên:** `http://localhost:3000/staff` (`nhanvien` / `Staff@123`)
- **Cổng Quản Trị Viên:** `http://localhost:3000/admin` (`admin` / `Admin@123`)
- **Backend API:** `http://localhost:8090`

## Kiểm thử & Build

```powershell
# 1. Biên dịch JavaCard Applet (.cap) & chạy 12 bài kiểm thử Applet
ant all

# 2. Chạy kiểm thử Spring Boot Backend (JDK 17)
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
mvn -f backend/pom.xml test

# 3. Chạy kiểm thử unit Frontend (validation)
npm --prefix frontend test

# 4. Build production Frontend
npm --prefix frontend run build
```
