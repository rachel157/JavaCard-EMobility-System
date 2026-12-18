# Thiết kế: Quản lý Thẻ & Đội xe theo Quầy cho Nhân viên + Khóa/Xóa mềm Thẻ

**Ngày:** 2026-12-18  
**Trạng thái:** Đã duyệt

---

## 1. Mục tiêu & Bối cảnh
Tách rõ phạm vi vận hành giữa **Nhân viên quầy (`STAFF`)** và **Quản trị viên (`ADMIN`)** trong hệ thống thuê xe điện Xanh-SM:
- **Nhân viên (`/staff`):** Quản lý toàn bộ **thẻ** và **đội xe** thuộc đúng quầy/trạm (`station_id`) của mình; có thể **khóa/mở khóa thẻ** chủ động và **xóa mềm thẻ** (`DELETED`).
- **Quản trị viên (`/admin`):** Giữ nguyên đầy đủ 4 phân hệ quản trị toàn hệ thống (**Quản lý đội xe toàn hệ thống**, **Quản lý trạm**, **Quản lý nhân viên**, **Lịch sử & Nhật ký**). Khi Admin truy cập `/staff` (tài khoản không gắn trạm cố định, `station_id = NULL`), Admin vẫn thấy và thao tác được dữ liệu toàn hệ thống.

### Ngoài phạm vi (Non-goals)
- Không thay đổi bytecode JavaCard Applet (`.cap`); toàn bộ cơ chế khóa chủ động & xóa mềm được quản lý đồng bộ ở tầng Backend/Database và thực thi tại Kiosk/CardGateway.
- Không xóa vật lý (hard-delete) bản ghi `cards` trong DB để bảo toàn khóa ngoại và lịch sử `rental_sessions` / `card_audit_logs`.

---

## 2. Phương án kỹ thuật đã chọn (Approaches)
- **Phương án 1 (Đã chọn):** Thêm cột `station_id` trực tiếp vào bảng `cards` (Flyway `V4`), tách bạch trạng thái khóa chủ động (`cards.status = LOCKED`) với khóa PIN trên chip (`pin_locked`), và bổ sung bộ API thao tác thẻ + quản lý xe theo trạm tại `/api/staff/*`.
  - *Ưu điểm:* Lịch sử thẻ gắn cố định với quầy phát hành (không bị lệch nếu nhân viên chuyển trạm); tách rõ khóa báo mất với sai PIN 3 lần; không phá vỡ API Admin hiện có.
  - *Đánh đổi:* Thêm 1 migration Flyway `V4` (tự động chạy, tương thích PostgreSQL & H2).
- **Phương án 2 (Loại):** Join `cards.issued_by → staff_accounts.station_id` không đổi schema. Bị loại vì khi nhân viên chuyển trạm hoặc Admin cấp thẻ (`station_id = NULL`), dữ liệu quầy phát hành sẽ sai lệch.

---

## 3. Thiết kế chi tiết

### 3.1. Cơ sở dữ liệu (Flyway `V4__card_station_scoping.sql`)
- Thêm cột `station_id BIGINT NULL REFERENCES stations(id)` vào bảng `cards`.
- Backfill dữ liệu cũ: cập nhật `cards.station_id` từ `staff_accounts.station_id` theo `cards.issued_by`; các bản ghi vẫn `NULL` gán về trạm đầu tiên (`ORDER BY id ASC LIMIT 1`).
- Tạo index `idx_cards_station_id ON cards(station_id)`.

### 3.2. Vòng đời & Trạng thái thẻ (`cards.status`)
Chuẩn hóa 3 trạng thái nghiệp vụ của `cards.status`:
- `ACTIVE`: Thẻ hoạt động bình thường.
- `LOCKED`: Thẻ bị nhân viên **khóa chủ động** (ví dụ: báo mất thẻ).
- `DELETED`: Thẻ đã bị nhân viên **xóa mềm / thu hồi**.

**Quy tắc nghiệp vụ & đồng bộ Kiosk:**
1. **Tách bạch với `pin_locked`:** `KioskService.syncCardPinState()` chỉ cập nhật `hasPin`, `pinLocked`, `pinTries`; **không ghi đè `cards.status`** để tránh làm mất trạng thái `LOCKED` hoặc `DELETED`.
2. **Chặn thao tác tại Kiosk:** Trong `KioskService`, khi gọi `createPin`, `verifyPin`, `changePin`, `saveInfo`, `uploadAvatar`, `rentVehicle`:
   - Nếu thẻ có `status = LOCKED` → ném `IllegalStateException("Thẻ đã bị khóa bởi quầy nhân viên. Vui lòng liên hệ nhân viên để được hỗ trợ.")`.
   - Nếu thẻ có `status = DELETED` → ném `IllegalStateException("Thẻ này đã bị thu hồi/xóa khỏi hệ thống.")`.
   - Riêng `returnVehicle` vẫn cho phép hoàn tất trả xe nếu thẻ đang có phiên thuê dở dang.
3. **Chặn khi xóa/khóa thẻ:**
   - **Khóa thẻ (`LOCKED`):** Chỉ áp dụng cho thẻ `ACTIVE` thuộc trạm của nhân viên. Cho phép khóa ngay cả khi chưa cắm thẻ (thao tác theo `cardUid`).
   - **Mở khóa thẻ (`ACTIVE`):** Áp dụng cho thẻ `LOCKED` thuộc trạm của nhân viên.
   - **Xóa mềm thẻ (`DELETED`):**
     - **Chặn xóa** nếu thẻ đang thuê xe (có `rental_sessions` trạng thái `ACTIVE` hoặc có `vehicles.current_card_uid = cardUid`).
     - Đặt `cards.status = 'DELETED'`.
     - Tự động ngắt kết nối và gỡ thẻ khỏi khay thẻ ảo (`CardGatewayService.removeVirtualCardByUid(cardUid)`).
     - Ghi `card_audit_logs` với action `LOCK_CARD`, `UNLOCK_CARD`, `DELETE_CARD`.
4. **Danh sách hiển thị:**
   - `/api/staff/cards` lọc bỏ các thẻ có `status = 'DELETED'`.
   - Nếu `principal.stationId() != null` (tài khoản `STAFF` gắn trạm): chỉ trả về các thẻ có `station_id = principal.stationId()`.
   - Nếu `principal.stationId() == null` (tài khoản `ADMIN` vào `/staff`): trả về tất cả thẻ chưa bị `DELETED` kèm tên trạm phát hành.
   - Khi phát hành thẻ mới (`issueCard`), tự động gán `card.station` từ `principal.stationId()` (nếu `null` thì lấy trạm đầu tiên).
   - `CustomerAppService`: khi hiển thị thẻ trên App khách hàng (`/app`), bỏ qua các thẻ `DELETED` (chỉ ưu tiên thẻ chưa bị xóa).

### 3.3. Quản lý đội xe theo quầy cho Nhân viên
Thêm 2 endpoint tại `StaffController` (dùng chung logic validate với `AdminService`, tái sử dụng qua helper hoặc service chung):
- `POST /api/staff/vehicles`: Thêm xe mới.
  - Nếu `principal.stationId() != null`: **bắt buộc** gắn xe vào đúng trạm của nhân viên (bỏ qua hoặc từ chối nếu truyền `stationId` khác trạm mình).
- `PUT /api/staff/vehicles/{vehicleId}`: Cập nhật thông tin xe, chuyển trạng thái `AVAILABLE` / `MAINTENANCE`, hoặc cưỡng chế thu hồi xe (`FORCE_CLOSE_VEHICLE`) khi xe đang `RENTED`.
  - Nếu `principal.stationId() != null`: kiểm tra xe thuộc đúng `principal.stationId()`; nếu thuộc trạm khác trả về `403 Forbidden`, và không cho phép chuyển xe sang trạm khác.
- `AdminController` giữ nguyên toàn bộ `/api/admin/vehicles` để Admin quản lý đội xe toàn hệ thống.

### 3.4. API mới tại `StaffController`
| Method | Endpoint | Mô tả |
| --- | --- | --- |
| `POST` | `/api/staff/cards/{cardUid}/lock` | Khóa chủ động thẻ thuộc quầy (`ACTIVE → LOCKED`) |
| `POST` | `/api/staff/cards/{cardUid}/unlock` | Mở khóa thẻ thuộc quầy (`LOCKED → ACTIVE`) |
| `DELETE` | `/api/staff/cards/{cardUid}` | Xóa mềm thẻ thuộc quầy (`→ DELETED`, gỡ khay ảo, chặn nếu đang thuê xe) |
| `POST` | `/api/staff/vehicles` | Thêm xe điện mới vào đúng quầy của nhân viên |
| `PUT` | `/api/staff/vehicles/{vehicleId}` | Cập nhật / bảo trì / thu hồi xe thuộc quầy của nhân viên |

### 3.5. Giao diện Frontend (`/staff`)
- **Thanh thông tin quầy (`staff/page.tsx`):** Hiển thị rõ tên trạm hiện tại của nhân viên (ví dụ: `Trạm Xanh-SM Cầu Giấy`), cập nhật `CardListTable` hiển thị thêm cột **Trạng thái thẻ** (`Hoạt động` / `Đã khóa`) và **Quầy phát hành**.
- **Thao tác trên từng thẻ (`CardListTable.tsx`):**
  - Bổ sung nút **Khóa thẻ** (khi `status = ACTIVE`) / **Mở khóa** (khi `status = LOCKED`) và nút **Xóa thẻ** (có hộp thoại xác nhận trước khi xóa).
  - Không cho bấm `Điền PUK` hoặc `Cắm thẻ này` nếu cần, hoặc hiển thị rõ badge `Đã khóa` nổi bật.
- **Tab Đội xe tại trạm (`staff/page.tsx` + `FleetTable.tsx`):**
  - Bật chế độ chỉnh sửa cho `FleetTable` ở `/staff` (truyền `onCreateVehicle`, `onUpdateVehicle` gọi `/api/staff/vehicles`), nhưng **khóa cố định trạm** là trạm của nhân viên (không cho chọn đổi trạm khác khi là `STAFF`).
- **Admin (`/admin`):** Giữ nguyên toàn bộ 4 tab hiện tại (`Quản lý đội xe`, `Quản lý trạm`, `Quản lý nhân viên`, `Lịch sử & Nhật ký`). Khi Admin tạo tài khoản vai trò `STAFF` (tại `AdminService.createStaff` và `StaffManagementPanel`), **bắt buộc chọn trạm phụ trách (`stationId`)** để mỗi nhân viên quầy luôn gắn với 1 trạm cụ thể.

---

## 4. Kiểm thử dự kiến
- **Backend integration tests:**
  - Migration `V4` backfill `cards.station_id` chính xác.
  - Nhân viên Trạm A chỉ thấy thẻ & xe của Trạm A; bị từ chối (`403`) khi khóa/xóa thẻ hoặc sửa xe của Trạm B.
  - Nhân viên Trạm A thêm/sửa/bảo trì/thu hồi xe tại Trạm A thành công.
  - Khóa thẻ → Kiosk chặn `verifyPin` và `rentVehicle`; mở khóa → Kiosk hoạt động lại bình thường.
  - Xóa mềm thẻ đang rảnh → ẩn khỏi `/api/staff/cards`, vẫn tồn tại trong DB với `status = DELETED`, lịch sử chuyến đi giữ nguyên, Kiosk chặn sử dụng.
  - Xóa mềm thẻ đang thuê xe → bị từ chối với thông báo lỗi rõ ràng.
- **Frontend:** `npm --prefix frontend test` và `npm --prefix frontend run build` pass sạch.
