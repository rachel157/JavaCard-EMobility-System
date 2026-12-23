# Group 2 — Hoàn Thiện Quản Lý & Cách Ly Dữ Liệu Theo Trạm Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Chặn đổi pin chéo trạm ở Kiosk, seed đủ pin tủ dự phòng cho trạm `ST-HN-02` và `ST-HN-03`, và bổ sung chức năng điều chuyển Xe & Pin liên trạm (chỉ Admin) kèm Audit Log.

**Architecture:** Mở rộng `BatteryService#validateCabinetBatteryForSwap` để kiểm tra `expectedStationId` trước khi ghi chip `0x32`; thêm Flyway migration `V12__seed_station_cabinet_batteries.sql`; bổ sung 2 endpoint Admin-only `POST /api/admin/vehicles/{vehicleId}/transfer` và `POST /api/admin/batteries/{serial}/transfer` (đồng bộ `station_id` của pin gắn trên xe khi chuyển xe); gắn nút "Chuyển trạm" inline trong `FleetTable.tsx` và `BatteryCabinetPanel.tsx` chỉ khi mở tại `/admin`.

**Tech Stack:** Spring Boot 3.3 + Flyway + Spring Data JPA (PostgreSQL & H2), Next.js 15 + React 19 + TypeScript 5.8 + Tailwind CSS 4, JUnit 5 / MockMvc.

**Spec:** Tổng hợp yêu cầu Nhóm 2 đã chốt trong phiên hội thoại (chặn đổi pin chéo trạm + seed pin 2 trạm còn lại + điều chuyển xe/pin liên trạm cho Admin).

## Global Constraints

- Không phá vỡ các test hiện có (55/55 backend tests, 17/17 frontend tests). Đặc biệt `BatteryCabinetIntegrationTest` kiểm tra `availableBatteries.length() == 6` tại `ST-HN-01` → `V12` chỉ seed thêm cho `ST-HN-02` và `ST-HN-03`, giữ nguyên 6 pin tủ tại `ST-HN-01`.
- Chỉ tài khoản `ADMIN` (`/api/admin/**`) mới có quyền điều chuyển xe/pin liên trạm; `/staff` không hiển thị nút điều chuyển và không có endpoint transfer.
- Không thêm dependency mới.
- Migration SQL phải tương thích cả PostgreSQL (Render) lẫn H2 (test profile).

## Review Focus

1. **Đổi pin chéo trạm bị chặn TRƯỚC khi ghi chip `0x32`:** Khách tại `ST-HN-01` gửi mã pin tủ thuộc `ST-HN-02` (`BAT-HK-0001`) phải nhận HTTP 400 (`fieldErrors.newBatterySerial`), chip không đổi mã pin và không cộng Eco-Points (kiểm chứng ở Task 1).
2. **Đồng bộ pin gắn trên xe khi chuyển xe liên trạm:** Khi Admin chuyển xe `EV-HN-001` từ `ST-HN-01` sang `ST-HN-02`, bản ghi pin `BAT-2026-0001` trong bảng `batteries` cũng phải tự đổi `station_id` sang `ST-HN-02` (kiểm chứng ở Task 2).
3. **Chặn điều chuyển tài sản đang sử dụng hoặc trùng trạm:** Xe `RENTED` và pin `IN_USE` (hoặc có `vehicleId != null`) bị từ chối điều chuyển; chuyển sang chính trạm hiện tại bị trả lỗi 400 rõ ràng (kiểm chứng ở Task 2).
4. **Cập nhật lại trạng thái pin tủ theo trạng thái trạm đích:** Chuyển pin `AVAILABLE` (`100%`) sang trạm `INACTIVE` tự chuyển pin sang `CHARGING`; chuyển từ `INACTIVE` về trạm `ACTIVE` tự khôi phục `AVAILABLE`; pin `MAINTENANCE` giữ nguyên `MAINTENANCE` (kiểm chứng ở Task 2).
5. **Cô lập giao diện Staff vs Admin:** `FleetTable` và `BatteryCabinetPanel` trên `/staff` không truyền `onTransferVehicle`/`onTransferBattery` nên không hiển thị nút "Chuyển trạm" (kiểm chứng ở Task 3).

---

### Task 1: Seed Pin Tủ Cho `ST-HN-02` / `ST-HN-03` (`V12`) & Chặn Đổi Pin Chéo Trạm

**Files:**
- Create: `backend/src/main/resources/db/migration/V12__seed_station_cabinet_batteries.sql`
- Modify: `backend/src/main/java/com/xanhsm/service/BatteryService.java:180-212`
- Modify: `backend/src/main/java/com/xanhsm/service/KioskService.java:590-610`
- Test: `backend/src/test/java/com/xanhsm/StationIsolationAndTransferIntegrationTest.java`

**Interfaces:**
- Produces:
  - `V12` seeds 4 `AVAILABLE` (`soc=100`, `vehicle_id=NULL`) cabinet batteries for `ST-HN-02` (`BAT-HK-0001..0004`) and 4 for `ST-HN-03` (`BAT-MD-0001..0004`).
  - `BatteryService#validateCabinetBatteryForSwap(String newBatSerial, String vehicleId, Long expectedStationId)` (giữ overload 2 tham số cũ gọi `validateCabinetBatteryForSwap(newBatSerial, vehicleId, null)` nếu cần tương thích).

- [ ] **Step 1: Write failing integration test for seeded stations & cross-station swap rejection**

Tạo `backend/src/test/java/com/xanhsm/StationIsolationAndTransferIntegrationTest.java` với test:
- `seededStationsHaveAvailableCabinetBatteries`: kiểm tra `BAT-HK-0001..0004` thuộc `ST-HN-02` và `BAT-MD-0001..0004` thuộc `ST-HN-03` đều có trạng thái `AVAILABLE` (`100%`), trong khi `ST-HN-01` vẫn đúng 6 pin tủ.
- `kioskRejectsCrossStationCabinetBatteryBeforeChipMutation`: khách thuê `EV-HN-001` tại Kiosk mặc định (`ST-HN-01`), gửi `POST /api/rental/swap-battery` với `newBatterySerial = "BAT-HK-0001"` (thuộc `ST-HN-02`) → phải trả HTTP 400 `fieldErrors.newBatterySerial`, và `GET /api/state` xác nhận chip vẫn giữ pin cũ `BAT-2026-0001` với `ecoPoints == 0`.

- [ ] **Step 2: Run test to verify it fails**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=StationIsolationAndTransferIntegrationTest
```
Expected: FAIL vì chưa có `V12` và chưa kiểm tra `expectedStationId`.

- [ ] **Step 3: Create `V12__seed_station_cabinet_batteries.sql` and update `BatteryService` + `KioskService`**

- `V12__seed_station_cabinet_batteries.sql`: `INSERT INTO batteries (battery_serial, station_id, soc, status, vehicle_id, cycle_count) SELECT ... WHERE st.code = 'ST-HN-02' AND NOT EXISTS (...)` cho `BAT-HK-0001..0004` và tương tự cho `ST-HN-03` (`BAT-MD-0001..0004`).
- `BatteryService#validateCabinetBatteryForSwap(String newBatSerial, String vehicleId, Long expectedStationId)`: khi `expectedStationId != null` và `!expectedStationId.equals(bat.getStation().getId())` → ném `FieldValidationException("newBatterySerial", "Pin " + newBatSerial + " thuộc trạm " + bat.getStation().getName() + ", không nằm trong tủ sạc tại trạm hiện tại.")`.
- `KioskService#swapBattery`: lấy `Station swapStation = getDefaultStation();` trước bước validate và gọi `batteryService.validateCabinetBatteryForSwap(newBat, vehicleId, swapStation != null ? swapStation.getId() : null);`.

- [ ] **Step 4: Run tests to verify pass**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=StationIsolationAndTransferIntegrationTest,BatteryCabinetIntegrationTest
```
Expected: PASS toàn bộ.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/resources/db/migration/V12__seed_station_cabinet_batteries.sql backend/src/main/java/com/xanhsm/service/BatteryService.java backend/src/main/java/com/xanhsm/service/KioskService.java backend/src/test/java/com/xanhsm/StationIsolationAndTransferIntegrationTest.java
git commit -m "feat(backend): seed ST-HN-02/03 cabinet batteries and block cross-station kiosk swaps"
```

---

### Task 2: Admin-Only Inter-Station Transfer APIs (Vehicles & Batteries)

**Files:**
- Create: `backend/src/main/java/com/xanhsm/dto/TransferStationRequest.java`
- Modify: `backend/src/main/java/com/xanhsm/service/AdminService.java` (thêm `BatteryRepository` dependency và `transferVehicle`)
- Modify: `backend/src/main/java/com/xanhsm/service/BatteryService.java` (thêm `transferBattery`)
- Modify: `backend/src/main/java/com/xanhsm/controller/AdminController.java` (thêm `POST /vehicles/{vehicleId}/transfer` và `POST /batteries/{serial}/transfer`)
- Test: `backend/src/test/java/com/xanhsm/StationIsolationAndTransferIntegrationTest.java`

**Interfaces:**
- Produces:
  - `TransferStationRequest(Long targetStationId)`
  - `POST /api/admin/vehicles/{vehicleId}/transfer` → `ApiResponse<Map<String, Object>>` (vehicle DTO sau chuyển, ghi audit `TRANSFER_VEHICLE`, đồng bộ `batteries.station_id` của pin đang gắn).
  - `POST /api/admin/batteries/{serial}/transfer` → `ApiResponse<Map<String, Object>>` (battery DTO sau chuyển, ghi audit `TRANSFER_BATTERY`, tính lại status theo trạng thái trạm đích trừ `MAINTENANCE`).

- [ ] **Step 1: Add failing transfer tests to `StationIsolationAndTransferIntegrationTest.java`**

Thêm 2 test methods:
- `adminCanTransferVehicleAndSyncsAttachedBatteryWhileBlockingRentedOrSameStationAndStaff`:
  - Staff gọi `POST /api/admin/vehicles/EV-HN-001/transfer` → 403 Forbidden.
  - Admin chuyển `EV-HN-001` sang chính `ST-HN-01` → 400.
  - Admin chuyển `EV-HN-001` sang `ST-HN-02` → 200, kiểm tra `vehicle.stationId == ST-HN-02`, pin `BAT-2026-0001` cũng chuyển sang `ST-HN-02`, và có audit log `TRANSFER_VEHICLE`.
  - Khi xe đang `RENTED`, Admin gọi transfer → 409/400 `ok=false`.
- `adminCanTransferCabinetBatteryUpdatesStatusForInactiveStationAndBlocksInUse`:
  - Admin chuyển pin `BAT-2026-0001` (`IN_USE`) → bị từ chối (`ok=false`).
  - Admin chuyển `BAT-CAB-0001` (`AVAILABLE`, `100%`) sang `ST-HN-02` (`ACTIVE`) → 200, `stationId == ST-HN-02`, `status == AVAILABLE`, có audit log `TRANSFER_BATTERY`.
  - Chuyển `BAT-CAB-0001` sang trạm `INACTIVE` → `status == CHARGING`; chuyển về `ST-HN-01` (`ACTIVE`) → `status == AVAILABLE`.

- [ ] **Step 2: Run test to verify it fails**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=StationIsolationAndTransferIntegrationTest
```
Expected: FAIL (404 vì chưa có endpoint transfer).

- [ ] **Step 3: Implement DTO, `AdminService#transferVehicle`, `BatteryService#transferBattery`, and `AdminController` endpoints**

- Tạo record `TransferStationRequest(Long targetStationId)`.
- `AdminService`: inject `BatteryRepository`, thêm `transferVehicle(StaffPrincipal admin, String vehicleId, TransferStationRequest req)`.
- `BatteryService`: thêm `transferBattery(StaffPrincipal admin, String batterySerial, TransferStationRequest req)`.
- `AdminController`: expose `POST /vehicles/{vehicleId}/transfer` và `POST /batteries/{serial}/transfer`.

- [ ] **Step 4: Run tests to verify pass**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=StationIsolationAndTransferIntegrationTest
```
Expected: PASS toàn bộ test cases.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/dto/TransferStationRequest.java backend/src/main/java/com/xanhsm/service/AdminService.java backend/src/main/java/com/xanhsm/service/BatteryService.java backend/src/main/java/com/xanhsm/controller/AdminController.java backend/src/test/java/com/xanhsm/StationIsolationAndTransferIntegrationTest.java
git commit -m "feat(backend): add admin-only inter-station transfer for vehicles and batteries"
```

---

### Task 3: Admin UI Điều Chuyển Xe & Pin Liên Trạm + Nhãn Audit Log

**Files:**
- Modify: `frontend/src/components/admin/FleetTable.tsx`
- Modify: `frontend/src/components/admin/BatteryCabinetPanel.tsx`
- Modify: `frontend/src/app/admin/page.tsx`
- Modify: `frontend/src/components/admin/TripsAndAuditPanel.tsx`

**Interfaces:**
- Consumes:
  - `POST /api/admin/vehicles/{vehicleId}/transfer` (Task 2)
  - `POST /api/admin/batteries/{serial}/transfer` (Task 2)
- Produces:
  - `FleetTableProps` thêm optional `onTransferVehicle?: (vehicleId: string, targetStationId: number) => Promise<void>`.
  - `BatteryCabinetPanelProps` thêm optional `onTransferBattery?: (batterySerial: string, targetStationId: number) => Promise<void>`.
  - Chỉ hiển thị nút **"Chuyển trạm"** trên `/admin` (không truyền prop trên `/staff`); vô hiệu hóa khi xe đang `RENTED` hoặc pin đang `IN_USE`; mở inline dropdown chọn trạm đích (loại trừ trạm hiện tại) + nút Xác nhận / Hủy.
  - `TripsAndAuditPanel.tsx`: bổ sung nhãn tiếng Việt & tùy chọn lọc cho `TRANSFER_VEHICLE` (*"Điều chuyển xe liên trạm"*) và `TRANSFER_BATTERY` (*"Điều chuyển pin liên trạm"*).

- [ ] **Step 1: Cập nhật `FleetTable.tsx` và `BatteryCabinetPanel.tsx`**
  - Thêm state inline `transferringId` / `transferTargetStationId` + nút **"Chuyển trạm"** (`ArrowRightLeft` icon) khi prop handler được truyền và `stations.length > 1`.
  - Xử lý lỗi API hiển thị rõ tại chỗ.

- [ ] **Step 2: Nối handler trong `frontend/src/app/admin/page.tsx` và thêm nhãn Audit trong `TripsAndAuditPanel.tsx`**
  - `handleTransferVehicle` gọi `POST /api/admin/vehicles/{id}/transfer`, `refreshAdminResources(true)`, hiện toast thành công.
  - `handleTransferBattery` gọi `POST /api/admin/batteries/{serial}/transfer`, `refreshAdminResources(true)`, hiện toast thành công.
  - Bổ sung `TRANSFER_VEHICLE` và `TRANSFER_BATTERY` vào `formatActionLabel` và `AUDIT_ACTION_OPTIONS` của `TripsAndAuditPanel.tsx`.

- [ ] **Step 3: Full Verification (Backend + Frontend)**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test
```
and:
```powershell
npm --prefix frontend test; .\frontend\node_modules\.bin\tsc.cmd -p frontend/tsconfig.json --noEmit; npm --prefix frontend run build
```
Expected: Toàn bộ backend tests PASS, frontend unit tests PASS, `tsc --noEmit` 0 lỗi, `next build` 10/10 routes thành công.

- [ ] **Step 4: Commit**

```powershell
git add docs/superpowers/plans/2026-12-23-station-isolation-and-transfers.md frontend/src/components/admin/FleetTable.tsx frontend/src/components/admin/BatteryCabinetPanel.tsx frontend/src/app/admin/page.tsx frontend/src/components/admin/TripsAndAuditPanel.tsx
git commit -m "feat(ui): add admin inter-station transfer controls for vehicles and batteries"
```
