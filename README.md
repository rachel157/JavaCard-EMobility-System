# JavaCard E-Mobility System — Quản lý Vòng đời Thẻ & Lõi Thuê/Trả Xe Điện

Nhánh **`main`**: phiên bản demo hoàn chỉnh luồng **Quản lý thẻ tách quyền Quản trị viên / Khách hàng (mỗi thẻ 1 `Card UID` & `PUK` riêng, khách tự đặt PIN lần đầu và tự đặt lại PIN sau mở khóa)** kết hợp **Tính năng Lõi Thuê & Trả xe điện trực tiếp trên chip**.

## Nội dung đã hoàn thành trên `main`
- **Tài liệu đặc tả & phân công nhóm:**
  - Đặc tả kỹ thuật hiện hành: [`docs/superpowers/specs/2026-12-04-rental-core-design.md`](docs/superpowers/specs/2026-12-04-rental-core-design.md)
  - Đặc tả tổng thể toàn hệ thống: [`docs/superpowers/specs/2026-11-25-javacard-emobility-design.md`](docs/superpowers/specs/2026-11-25-javacard-emobility-design.md)
  - Báo cáo tiến độ Lần 1: [`docs/BAO_CAO_LAN_1.md`](docs/BAO_CAO_LAN_1.md)
  - Phân công công việc nhóm 4 người: [`docs/PHAN_CONG_CONG_VIEC.md`](docs/PHAN_CONG_CONG_VIEC.md)
- **JavaCard Applet (`JC 3.0.4 Classic`):**
  - [`EMobilityApplet.java`](applet/src/com/emobility/applet/EMobilityApplet.java) & [`UInt32Util.java`](applet/src/com/emobility/applet/UInt32Util.java)
  - Phát hành thẻ (`INS 0x02`): sinh `cardUid` 8 byte, lưu `PUK` riêng từng thẻ, hạng thẻ và hồ sơ EEPROM.
  - Bảo mật PIN/PUK (`INS 0x10..0x13`): khách tự đặt PIN lần đầu, khóa sau 3 lần sai (`SW=6983`), Admin dùng PUK riêng mở khóa để khách tự đặt lại PIN mới; khách không thể tự nâng hạng VIP (chỉ Admin có PUK dùng `INS 0x22`).
  - Mượn/Trả xe điện (`INS 0x30`, `0x31`, `0x33`): lưu mã xe, seri pin, thời gian nhận xe trên EEPROM và tự tính cước (5.000 đ/block 15 phút) + chiết khấu (**Thường 0%**, **Vé tháng 20%**, **VIP 40%**) ngay trên chip.
- **Phần mềm Kiosk trên máy tính (Offline 100% — tách 2 trang riêng biệt):**
  - **Trạm Khách hàng (`http://localhost:8090/`):** Đăng ký PIN lần đầu, đăng nhập PIN, xem/sửa hồ sơ cơ bản, Thuê/Trả xe điện & **APDU Inspector**.
  - **Quầy Quản trị viên (`http://localhost:8090/admin`):** Lắp phôi trắng, phát hành thẻ + sinh PUK riêng, tra cứu `cardUid → PUK` trong `data/station-store.json`, mở khóa PIN, đổi hạng thẻ & **APDU Inspector**.

## Cách chạy nhanh

Mở PowerShell tại `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`:

```powershell
# 1. Đóng gói & xác minh build\emobility.cap + chạy toàn bộ 8 bài test:
ant clean all

# 2. Khởi động phần mềm Kiosk:
#    - Kiosk Khách hàng : http://localhost:8090/
#    - Quầy Quản trị   : http://localhost:8090/admin
.\bin\start_kiosk.ps1
```
