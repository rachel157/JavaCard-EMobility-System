# JavaCard E-Mobility System — Milestone 1 & Lõi Thuê/Trả Xe Điện

Nhánh **`main`**: phiên bản phục vụ demo **Milestone 1 (PIN/PUK + Hồ sơ EEPROM)** kết hợp **Tính năng Lõi Thuê & Trả xe điện trực tiếp trên chip** (phiên bản đầy đủ 8 chức năng cuối kỳ được tham chiếu trong đặc tả tổng thể và nhánh `feat/emobility-system`).

## Nội dung đã hoàn thành trên `main`
- **Tài liệu đặc tả & phân công nhóm:**
  - Đặc tả tính năng lõi Thuê/Trả xe: [`docs/superpowers/specs/2026-12-04-rental-core-design.md`](docs/superpowers/specs/2026-12-04-rental-core-design.md)
  - Đặc tả tổng thể toàn hệ thống: [`docs/superpowers/specs/2026-11-25-javacard-emobility-design.md`](docs/superpowers/specs/2026-11-25-javacard-emobility-design.md)
  - Báo cáo tiến độ Lần 1: [`docs/BAO_CAO_LAN_1.md`](docs/BAO_CAO_LAN_1.md)
  - Phân công công việc nhóm 4 người: [`docs/PHAN_CONG_CONG_VIEC.md`](docs/PHAN_CONG_CONG_VIEC.md)
- **JavaCard Applet (`JC 3.0.4 Classic`):**
  - [`EMobilityApplet.java`](applet/src/com/emobility/applet/EMobilityApplet.java) & [`UInt32Util.java`](applet/src/com/emobility/applet/UInt32Util.java)
  - Quản lý PIN (3 lần sai tự khóa `SW=6983`), mở khóa PUK (`87654321`), lưu/đọc thông tin chủ thẻ & hạng thẻ trên EEPROM.
  - Quản lý mượn/trả xe điện (`INS 0x30`, `0x31`, `0x33`), lưu mã xe, seri pin, thời gian nhận xe trên EEPROM và tự tính cước (5.000 đ/block 15 phút) + chiết khấu hạng thẻ (**Thường 0%**, **Vé tháng 20%**, **VIP 40%**) ngay trên chip.
- **Phần mềm Kiosk trên máy tính (Offline 100%):**
  - Tab 1 (PIN/PUK & Hồ sơ) và Tab 2 (Thuê & Trả xe điện) chạy thật với chip (`jCardSim 3.0.4` hoặc đầu đọc `PC/SC`), kèm bảng **APDU Inspector** theo dõi trực tiếp gói `C-APDU` / `R-APDU`.
  - Tab 3 (Đổi pin & Eco-Points) và Tab 4 (Ví điện tử & Nhật ký 5 GD) hiển thị khung giao diện cho chặng hoàn thiện.

## Cách chạy nhanh

Mở PowerShell tại `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`:

```powershell
# 1. Đóng gói & xác minh build\emobility.cap + chạy toàn bộ 8 bài test (Milestone 1 + RentalTest):
ant clean all

# 2. Khởi động phần mềm Kiosk (sau đó mở http://localhost:8090):
.\bin\start_kiosk.ps1
```
