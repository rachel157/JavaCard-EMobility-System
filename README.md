# JavaCard E-Mobility System — Báo Cáo Lần 1 (30/11/2026)

Nhánh **`milestone-1`**: phiên bản gọn nhẹ, dễ đọc hiểu 100% mã nguồn phục vụ **Báo cáo tiến độ Lần 1 (30/11/2026)** (phiên bản đầy đủ 8 chức năng cho giai đoạn cuối kỳ được giữ nguyên an toàn trên nhánh `feat/emobility-system`).

## Nội dung hoàn thành ở Lần 1
- **Tài liệu báo cáo & đặc tả chi tiết:** xem [`docs/BAO_CAO_LAN_1.md`](docs/BAO_CAO_LAN_1.md).
- **JavaCard Applet gọn nhẹ (1 file duy nhất):** [`applet/src/com/emobility/applet/EMobilityApplet.java`](applet/src/com/emobility/applet/EMobilityApplet.java) — Tạo PIN, Kiểm tra PIN (giới hạn 3 lần sai tự khóa `SW=6983`), Đổi PIN, Mở khóa PUK, Lưu & Đọc thông tin chủ thẻ trên EEPROM.
- **Phần mềm Kiosk trên máy tính (Offline 100%):** Giao diện đầy đủ 4 phân khu (Tab PIN & Hồ sơ hoạt động thật với chip; 3 tab Thuê xe, Đổi pin, Ví & Log hiển thị giao diện thiết kế cho Lần 2) kèm bảng theo dõi trực tiếp lệnh `C-APDU` / `R-APDU`.

## Cách chạy nhanh

Mở PowerShell tại `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`:

```powershell
# 1. Đóng gói file build\emobility.cap & chạy kiểm thử tự động:
ant clean all

# 2. Khởi động phần mềm Kiosk (sau đó mở http://localhost:8090):
.\bin\start_kiosk.ps1
```
