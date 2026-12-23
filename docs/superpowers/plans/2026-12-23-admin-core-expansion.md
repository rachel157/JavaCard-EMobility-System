# Group 3 — Mở Rộng Vai Trò Cốt Lõi Của Admin (`/admin`) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mở rộng Cổng Quản Trị `/admin` với 3 năng lực cốt lõi: (1) Dashboard KPI tổng quan & theo từng trạm, (2) Tab Quản lý Thẻ toàn hệ thống (lọc theo trạm, khóa/mở khóa/thu hồi/cấp lại PUK), và (3) Sửa thông tin / Đổi trạm / Đặt lại mật khẩu cho nhân viên.

**Architecture:** Tái sử dụng tối đa logic đã được kiểm chứng: `AdminController` ủy quyền các thao tác vòng đời thẻ sang `StaffCardService` (Admin có `stationId == null` nên quản lý toàn hệ thống), bổ sung `updateStaff` / `resetStaffPassword` và `getDashboardSummary` trong `AdminService`, và mở rộng UI `/admin` với tab mặc định `Tổng quan` (`StationDashboardPanel.tsx`), tab `Quản lý thẻ` (tái sử dụng `CardListTable.tsx` với `showStationColumn={true}`), và inline edit/reset-password trong `StaffManagementPanel.tsx`.

**Tech Stack:** Spring Boot 3.3 + Spring Data JPA (PostgreSQL & H2), Next.js 15 + React 19 + TypeScript 5.8 + Tailwind CSS 4, JUnit 5 / MockMvc.

**Spec:** Tổng hợp yêu cầu Nhóm 3 đã chốt trong phiên hội thoại (Tab Thẻ Admin + Sửa/Đổi trạm/Reset mật khẩu nhân viên + Dashboard KPI từng trạm).

## Global Constraints

- Không phá vỡ các test hiện có (59/59 backend tests, 17/17 frontend tests).
- Tất cả endpoint mới nằm dưới `/api/admin/**` (chỉ `ROLE_ADMIN` được phép gọi; `STAFF` nhận HTTP 403).
- Không cho phép Admin tự hạ vai trò (`ADMIN` → `STAFF`) của chính mình đang đăng nhập.
- Không thêm dependency Maven hay npm mới.

## Review Focus

1. **Phân quyền RBAC chặt chẽ:** Tài khoản `STAFF` gọi `GET /api/admin/dashboard`, `GET /api/admin/cards`, `PUT /api/admin/staff/{id}`, `POST /api/admin/staff/{id}/reset-password` đều bị chặn 403 (kiểm chứng ở Task 1 & 2).
2. **Bảo vệ tự hạ quyền & ràng buộc trạm khi sửa nhân viên:** Admin tự đổi role mình từ `ADMIN` xuống `STAFF` bị chặn 400; sửa nhân sự thành `STAFF` mà bỏ trống `stationId` bị chặn 400 (kiểm chứng ở Task 1).
3. **Đặt lại mật khẩu nhân viên thực sự đăng nhập được:** Sau khi Admin gọi `POST /api/admin/staff/{id}/reset-password`, mật khẩu cũ đăng nhập thất bại và mật khẩu mới đăng nhập thành công (kiểm chứng ở Task 1).
4. **Tính đúng KPI từng trạm trong Dashboard:** `GET /api/admin/dashboard` cộng đúng số xe (`AVAILABLE`/`RENTED`/`MAINTENANCE`), pin (`AVAILABLE`/`CHARGING`/`IN_USE`/`MAINTENANCE`), thẻ `ACTIVE`, số chuyến và doanh thu theo đúng `stationId` (kiểm chứng ở Task 2).
5. **Tái sử dụng `CardListTable` không làm hỏng `/staff`:** Khi `onPlugCard` không được truyền (ở `/admin`), nút "Cắm thẻ" ẩn gọn; ở `/staff` vẫn truyền `onPlugCard` và hoạt động y như cũ (kiểm chứng ở Task 3).

---

### Task 1: Backend — Sửa/Đổi Trạm Nhân Viên, Đặt Lại Mật Khẩu & Admin Card Endpoints

**Files:**
- Create: `backend/src/main/java/com/xanhsm/dto/UpdateStaffRequest.java`
- Create: `backend/src/main/java/com/xanhsm/dto/ResetStaffPasswordRequest.java`
- Modify: `backend/src/main/java/com/xanhsm/service/AdminService.java` (thêm `updateStaff`, `resetStaffPassword`)
- Modify: `backend/src/main/java/com/xanhsm/controller/AdminController.java` (inject `StaffCardService`; thêm `PUT /staff/{id}`, `POST /staff/{id}/reset-password`, `GET /cards`, `POST /cards/{uid}/lock`, `POST /cards/{uid}/unlock`, `DELETE /cards/{uid}`, `POST /cards/{uid}/reset-puk`)
- Test: `backend/src/test/java/com/xanhsm/AdminCoreExpansionIntegrationTest.java`

**Interfaces:**
- Produces:
  - `PUT /api/admin/staff/{id}` body `{ fullName, role, stationId }` → `ApiResponse<Map<String, Object>>` (audit `UPDATE_STAFF`).
  - `POST /api/admin/staff/{id}/reset-password` body `{ newPassword }` → `ApiResponse<Boolean>` (audit `RESET_STAFF_PASSWORD`).
  - `GET /api/admin/cards` → `ApiResponse<List<Map<String, Object>>>` (toàn bộ thẻ khác `DELETED` trên tất cả các trạm).
  - `POST /api/admin/cards/{cardUid}/lock`, `POST /api/admin/cards/{cardUid}/unlock`, `DELETE /api/admin/cards/{cardUid}`, `POST /api/admin/cards/{cardUid}/reset-puk`.

- [ ] **Step 1: Write failing integration tests in `AdminCoreExpansionIntegrationTest.java`**
  - `adminCanUpdateStaffStationAndResetPasswordWhileBlockingSelfDemotionAndStaffAccess`:
    - Staff gọi `PUT /api/admin/staff/...` → 403.
    - Admin tự đổi role chính mình sang `STAFF` → 400.
    - Admin đổi trạm của `nhanvien` từ `ST-HN-01` sang `ST-HN-02` và đổi tên → 200, kiểm tra `stationId == ST-HN-02` + audit `UPDATE_STAFF`.
    - Admin đặt lại mật khẩu `nhanvien` thành `NewStaff@99` → đăng nhập mật khẩu cũ 401, đăng nhập mật khẩu mới 200 + audit `RESET_STAFF_PASSWORD`.
  - `adminCanListAndManageCardsAcrossAllStations`:
    - Tạo 2 thẻ ở `ST-HN-01` và `ST-HN-02`, Admin gọi `GET /api/admin/cards` thấy cả 2 thẻ; khóa → mở khóa → xóa thẻ thành công qua `/api/admin/cards/...`.

- [ ] **Step 2: Run test to verify it fails**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=AdminCoreExpansionIntegrationTest
```
Expected: FAIL (404).

- [ ] **Step 3: Implement DTOs, `AdminService` methods, and `AdminController` endpoints**

- [ ] **Step 4: Run test to verify it passes**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=AdminCoreExpansionIntegrationTest
```
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/dto/UpdateStaffRequest.java backend/src/main/java/com/xanhsm/dto/ResetStaffPasswordRequest.java backend/src/main/java/com/xanhsm/service/AdminService.java backend/src/main/java/com/xanhsm/controller/AdminController.java backend/src/test/java/com/xanhsm/AdminCoreExpansionIntegrationTest.java
git commit -m "feat(backend): add admin staff edit/password-reset and global card management APIs"
```

---

### Task 2: Backend — Dashboard KPI Tổng Quan & Theo Từng Trạm (`GET /api/admin/dashboard`)

**Files:**
- Modify: `backend/src/main/java/com/xanhsm/service/AdminService.java` (thêm `getDashboardSummary()`)
- Modify: `backend/src/main/java/com/xanhsm/controller/AdminController.java` (thêm `GET /api/admin/dashboard`)
- Test: `backend/src/test/java/com/xanhsm/AdminCoreExpansionIntegrationTest.java`

**Interfaces:**
- Produces:
  - `GET /api/admin/dashboard` → `ApiResponse<{ overview: {...}, stations: [...] }>`
    - `overview`: `totalStations`, `activeStations`, `totalVehicles`, `availableVehicles`, `rentedVehicles`, `maintenanceVehicles`, `totalBatteries`, `availableBatteries`, `chargingBatteries`, `inUseBatteries`, `maintenanceBatteries`, `activeCards`, `lockedCards`, `totalTrips`, `activeTrips`, `totalRevenue`.
    - `stations[]`: `stationId`, `code`, `name`, `status`, `vehiclesTotal`, `vehiclesAvailable`, `vehiclesRented`, `vehiclesMaintenance`, `batteriesAvailable`, `batteriesCharging`, `batteriesInUse`, `batteriesMaintenance`, `activeCards`, `totalTrips`, `revenue`.

- [ ] **Step 1: Add failing test `adminDashboardAggregatesOverviewAndPerStationMetrics` to `AdminCoreExpansionIntegrationTest.java`**
  - Kiểm tra Staff gọi `/api/admin/dashboard` → 403.
  - Tạo 1 chuyến hoàn tất 15.000đ xuất phát từ `ST-HN-01` và 1 thẻ `ACTIVE` tại `ST-HN-02`; Admin gọi `GET /api/admin/dashboard` → kiểm tra `overview.totalStations == 3`, `overview.totalRevenue == 15000`, `ST-HN-01` có `batteriesAvailable == 6` & `revenue == 15000`, `ST-HN-02` có `batteriesAvailable == 4` & `activeCards == 1`.

- [ ] **Step 2: Run test to verify it fails**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=AdminCoreExpansionIntegrationTest
```
Expected: FAIL (404).

- [ ] **Step 3: Implement `AdminService#getDashboardSummary()` and `AdminController#getDashboard()`**

- [ ] **Step 4: Run test to verify it passes**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=AdminCoreExpansionIntegrationTest
```
Expected: PASS (3/3).

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/service/AdminService.java backend/src/main/java/com/xanhsm/controller/AdminController.java backend/src/test/java/com/xanhsm/AdminCoreExpansionIntegrationTest.java
git commit -m "feat(backend): add admin dashboard overview and per-station KPI endpoint"
```

---

### Task 3: Frontend — Dashboard KPI, Tab Quản Lý Thẻ Toàn Hệ Thống & Sửa/Reset MK Nhân Viên

**Files:**
- Modify: `frontend/src/types/kiosk.ts` (thêm `AdminDashboardOverview`, `AdminStationKpi`, `AdminDashboardData`)
- Create: `frontend/src/components/admin/StationDashboardPanel.tsx`
- Modify: `frontend/src/components/admin/CardListTable.tsx` (`onPlugCard` optional để tái sử dụng gọn trên `/admin`)
- Modify: `frontend/src/components/admin/StaffManagementPanel.tsx` (thêm sửa thông tin/đổi trạm inline + đặt lại mật khẩu inline)
- Modify: `frontend/src/components/admin/TripsAndAuditPanel.tsx` (thêm nhãn & lọc cho `UPDATE_STAFF`, `RESET_STAFF_PASSWORD`)
- Modify: `frontend/src/app/admin/page.tsx` (thêm tab mặc định `Tổng quan` + tab `Quản lý thẻ`, banner PUK 1 lần khi Admin cấp lại PUK, nối toàn bộ API mới)

**Interfaces:**
- Consumes: `GET /api/admin/dashboard`, `GET /api/admin/cards`, `POST /api/admin/cards/{uid}/lock|unlock|reset-puk`, `DELETE /api/admin/cards/{uid}`, `PUT /api/admin/staff/{id}`, `POST /api/admin/staff/{id}/reset-password`.

- [ ] **Step 1: Thêm types Dashboard vào `frontend/src/types/kiosk.ts` và tạo `StationDashboardPanel.tsx`**
  - 4 thẻ KPI tổng hệ thống (Doanh thu & Chuyến đi, Đội xe, Pin tủ sạc `AVAILABLE`, Thẻ đang lưu hành).
  - Bảng KPI chi tiết từng trạm (Trạm, Trạng thái, Xe sẵn sàng/tổng, Pin sẵn sàng/đang sạc/bảo trì, Thẻ hoạt động, Chuyến đi, Doanh thu).

- [ ] **Step 2: Cập nhật `CardListTable.tsx`, `StaffManagementPanel.tsx`, `TripsAndAuditPanel.tsx`, và `admin/page.tsx`**
  - `CardListTable.tsx`: `onPlugCard?: (cardUid: string) => void`; chỉ render nút "Cắm thẻ" khi `onPlugCard` được truyền.
  - `StaffManagementPanel.tsx`: thêm nút `Sửa` (inline form đổi Họ tên, Vai trò, Trạm) và nút `Đặt lại MK` (inline form nhập mật khẩu mới ≥ 6 ký tự).
  - `admin/page.tsx`: 7 tab gọn (`Tổng quan`, `Quản lý thẻ`, `Đội xe`, `Kho pin`, `Trạm`, `Nhân viên`, `Lịch sử & Nhật ký`), mặc định mở `Tổng quan`.

- [ ] **Step 3: Full Verification (Backend + Frontend)**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test
```
and:
```powershell
npm --prefix frontend test; .\frontend\node_modules\.bin\tsc.cmd -p frontend/tsconfig.json --noEmit; npm --prefix frontend run build
```
Expected: Toàn bộ backend tests PASS (62/62), frontend unit tests PASS (17/17), `tsc --noEmit` 0 lỗi, `next build` 10/10 routes thành công.

- [ ] **Step 4: Commit**

```powershell
git add docs/superpowers/plans/2026-12-23-admin-core-expansion.md frontend/src/types/kiosk.ts frontend/src/components/admin/StationDashboardPanel.tsx frontend/src/components/admin/CardListTable.tsx frontend/src/components/admin/StaffManagementPanel.tsx frontend/src/components/admin/TripsAndAuditPanel.tsx frontend/src/app/admin/page.tsx
git commit -m "feat(ui): add admin station dashboard, global cards tab, and staff edit/password-reset"
```
