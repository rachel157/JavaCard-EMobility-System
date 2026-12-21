# Group 1 — Bộ Lọc & Tìm Kiếm Cho 7 Danh Sách (Admin & Staff) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bổ sung bộ lọc, tìm kiếm, bộ đếm `Hiển thị X / Y` và nút `Xóa bộ lọc` đồng bộ cho toàn bộ 7 danh sách (Thẻ, Xe, Pin, Nhân viên, Trạm, Lịch sử chuyến đi, Audit Log) trên `/staff` và `/admin`.

**Architecture:** 5 danh sách tải toàn bộ dữ liệu (Thẻ, Xe, Pin, Nhân viên, Trạm) lọc trực tiếp trên Frontend qua các hàm thuần trong `frontend/src/lib/listFilters.ts` để phản hồi tức thì. 2 danh sách lớn/có phân trang (Lịch sử chuyến đi & Audit Log) lọc bằng query params ở Backend thông qua `JpaSpecificationExecutor` (tương thích cả PostgreSQL production lẫn H2 test) và đồng bộ state lọc từ `admin/page.tsx` xuống `TripsAndAuditPanel.tsx`.

**Tech Stack:** Spring Boot 3.3 + Spring Data JPA (`JpaSpecificationExecutor`), Next.js 15 + React 19 + TypeScript 5.8 + Tailwind CSS 4, JUnit 5 / MockMvc, Node built-in test runner (`node --experimental-strip-types --test`).

**Spec:** Tổng hợp yêu cầu Nhóm 1 đã chốt trong phiên hội thoại (7 danh sách + bộ đếm kết quả + nút Xóa bộ lọc).

## Global Constraints

- Không phá vỡ hợp đồng API hiện có: mọi query param lọc trên `GET /api/admin/trips` và `GET /api/admin/audit-logs` đều là **optional**; khi bỏ trống trả về kết quả y hệt hiện tại.
- Không thêm thư viện npm hay dependency Maven mới.
- Giữ đúng ngôn ngữ giao diện tiếng Việt và bảng màu Xanh-SM (`#00B5AD`, `#E2E8F0`, `#F5F7F9`, `#0F172A`).
- Tương thích đồng thời PostgreSQL (Render production) và H2 (Maven integration tests): không dùng JPQL `LOWER(:param)` với tham số `null` (tránh lỗi `could not determine data type of parameter` trên PostgreSQL).
- Toolchain Windows: PowerShell 5.1; Maven chạy với JDK 17 (`$env:JAVA_HOME='C:\Program Files\Java\jdk-17'`).

## Review Focus

1. **PostgreSQL null-parameter type error:** Query động chỉ thêm `Predicate` qua `JpaSpecificationExecutor` khi tham số thực sự non-blank; không truyền `null` vào hàm SQL `LOWER(...)` (được kiểm chứng ở Task 1).
2. **Khoảng ngày `from` / `to` biên cuối ngày & chuỗi sai định dạng:** Ngày `to=YYYY-MM-DD` phải bao gồm trọn ngày đó (`< to.plusDays(1)` theo UTC/local start-of-day); chuỗi ngày không hợp lệ không được gây lỗi 500 mà trả 400 rõ ràng hoặc bỏ qua an toàn (được kiểm chứng ở Task 1).
3. **Lệch trang khi lọc Chuyến đi:** Khi đang ở trang `page >= 1` mà đổi bất kỳ bộ lọc nào (`q`, `status`, `from`, `to`), Frontend phải reset về `page = 0` trước khi gọi `/api/admin/trips` (được kiểm chứng ở Task 4).
4. **Trường nullable gây crash bộ lọc Frontend:** `stationId`, `stationName`, `staffCode`, `cardUid`, `vehicleId` có thể `null`/`undefined`; mọi hàm lọc trong `listFilters.ts` phải xử lý null-safe (được kiểm chứng ở Task 2).
5. **Trạng thái "Xóa bộ lọc" & bộ đếm:** Khi chưa bật lọc nào thì ẩn nút "Xóa bộ lọc"; khi có ít nhất 1 bộ lọc active thì hiện nút "Xóa bộ lọc" và nhãn `Hiển thị X / Y` chính xác, bấm xóa sẽ đưa toàn bộ tiêu chí về mặc định (được kiểm chứng ở Task 2–4).

---

### Task 1: Backend Filtering cho `GET /api/admin/trips` và `GET /api/admin/audit-logs`

**Files:**
- Modify: `backend/src/main/java/com/xanhsm/repository/RentalSessionRepository.java`
- Modify: `backend/src/main/java/com/xanhsm/repository/CardAuditLogRepository.java`
- Modify: `backend/src/main/java/com/xanhsm/service/AdminService.java:455-565`
- Modify: `backend/src/main/java/com/xanhsm/controller/AdminController.java:104-116`
- Test: `backend/src/test/java/com/xanhsm/AdminListFiltersIntegrationTest.java`

**Interfaces:**
- Produces:
  - `GET /api/admin/trips?page=0&size=20&q=&status=&from=YYYY-MM-DD&to=YYYY-MM-DD`
    - `q` khớp không phân biệt hoa/thường theo `cardUid`, `vehicleId`, `batterySerial`, hoặc tên/mã khách hàng (`Customer.fullName` / `Customer.customerCode`).
    - `status` nhận `ACTIVE`, `COMPLETED`, `FORCE_CLOSED` (bỏ qua nếu rỗng/`ALL`).
    - `from` / `to` lọc theo `checkoutAt` (`>= from 00:00:00Z` và `< to+1d 00:00:00Z`).
    - Giữ nguyên cấu trúc `{ summary, trips, pagination }` (trong đó `pagination.totalElements` là tổng số bản ghi sau lọc).
  - `GET /api/admin/audit-logs?q=&action=&role=&from=YYYY-MM-DD&to=YYYY-MM-DD`
    - `q` khớp `cardUid`, `details`, `action`, hoặc tên nhân viên thực hiện.
    - `action` khớp chính xác `CardAuditLog.action` (không phân biệt hoa/thường).
    - `role` khớp `CardAuditLog.actorRole` (`ADMIN`, `STAFF`, `CUSTOMER`, `SYSTEM`).
    - `from` / `to` lọc theo `createdAt` (`>= from 00:00:00Z` và `< to+1d 00:00:00Z`).
    - Giới hạn tối đa 100 bản ghi mới nhất sau lọc (`Sort.by(DESC, "createdAt", "id")`).

- [ ] **Step 1: Write failing integration test**

Tạo `backend/src/test/java/com/xanhsm/AdminListFiltersIntegrationTest.java` với các test case:
- `tripsFilterByStatusAndQueryMatchesCustomerOrVehicle`: tạo 2 chuyến đi (1 `COMPLETED` cho `EV-HN-001`, 1 `FORCE_CLOSED` cho `EV-HN-002`), gọi `GET /api/admin/trips?status=FORCE_CLOSED` chỉ trả về 1 chuyến; gọi `?q=EV-HN-001` trả đúng chuyến `EV-HN-001`; gọi `?q=<customerName>` khớp theo tên khách hàng.
- `tripsFilterByDateRangeIncludesEndDayAndRejectsMalformedDateSafely`: kiểm tra `from`/`to` cùng ngày vẫn trả về chuyến trong ngày đó; `from` ở tương lai trả về 0 chuyến; ngày sai định dạng (`from=not-a-date`) trả HTTP 400 `ok=false` (không 500).
- `auditLogsFilterByActionRoleQueryAndDate`: tạo 2 log (`CREATE_STAFF` bởi `ADMIN`, `LOCK_CARD` bởi `STAFF` trên thẻ `XSM99999`), kiểm tra lọc theo `action=LOCK_CARD`, `role=ADMIN`, `q=XSM99999`, và `from`/`to`.

- [ ] **Step 2: Run test to verify it fails**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=AdminListFiltersIntegrationTest
```
Expected: FAIL vì `AdminController` / `AdminService` chưa nhận tham số lọc.

- [ ] **Step 3: Implement `JpaSpecificationExecutor` & filtering in Repository, Service, Controller**

- Cho `RentalSessionRepository` kế thừa thêm `JpaSpecificationExecutor<RentalSession>` và `CardAuditLogRepository` kế thừa thêm `JpaSpecificationExecutor<CardAuditLog>`.
- Trong `AdminService`:
  - Giữ overload cũ `getTripsReport(int page, int size)` ủy quyền sang `getTripsReport(int page, int size, String q, String status, String from, String to)` và `getAuditLogs()` ủy quyền sang `getAuditLogs(String q, String action, String role, String from, String to)`.
  - Thêm helper `parseStartOfDay(String dateStr, String field)` / `parseExclusiveEndOfDay(String dateStr, String field)` dùng `LocalDate.parse(...)` → `Instant` (UTC); nếu sai định dạng ném `FieldValidationException(field, "Định dạng ngày không hợp lệ (YYYY-MM-DD).")`.
  - Với `getTripsReport`: build `Specification<RentalSession>` kết hợp `status`, `fromInstant`, `toExclusiveInstant`, và `q` (khớp `cardUid`, `vehicleId`, `batterySerial` hoặc `customerId IN (matchingCustomerIds)`).
  - Với `getAuditLogs`: build `Specification<CardAuditLog>` kết hợp `action`, `role`, `fromInstant`, `toExclusiveInstant`, và `q` (khớp `cardUid`, `details`, `action` hoặc `actorStaffId IN (matchingStaffIds)`), truy vấn `PageRequest.of(0, 100, Sort.by(DESC, "createdAt", "id"))`.
- Trong `AdminController`: bổ sung `@RequestParam(required = false)` cho `q`, `status`, `from`, `to` trên `/trips` và `q`, `action`, `role`, `from`, `to` trên `/audit-logs`.

- [ ] **Step 4: Run tests to verify pass**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test -Dtest=AdminListFiltersIntegrationTest
```
Expected: PASS (3/3).

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/repository/RentalSessionRepository.java backend/src/main/java/com/xanhsm/repository/CardAuditLogRepository.java backend/src/main/java/com/xanhsm/service/AdminService.java backend/src/main/java/com/xanhsm/controller/AdminController.java backend/src/test/java/com/xanhsm/AdminListFiltersIntegrationTest.java
git commit -m "feat(backend): add query/status/role/date filters for admin trips and audit logs"
```

---

### Task 2: Pure Filter Helpers & Unit Tests (`frontend/src/lib/listFilters.ts`)

**Files:**
- Create: `frontend/src/lib/listFilters.ts`
- Create: `frontend/src/lib/listFilters.test.mjs`
- Modify: `frontend/package.json:9` (chạy cả `validation.test.mjs` và `listFilters.test.mjs` trong `npm test`)

**Interfaces:**
- Produces (exported từ `frontend/src/lib/listFilters.ts`):
  - `filterCards(cards: IssuedCardRecord[], f: { query: string; status: string; tier: string; pinState: string; stationId: string }): IssuedCardRecord[]`
    - `pinState`: `"ALL" | "SET" | "UNSET" | "LOCKED"` (`LOCKED` = `c.pinLocked`; `SET` = `c.hasPin && !c.pinLocked`; `UNSET` = `!c.hasPin`).
  - `filterVehicles<T extends VehicleItem | AdminVehicleItem>(vehicles: T[], f: { query: string; stationId: string; status: string; socRange: string }): T[]`
    - `socRange`: `"ALL" | "LOW"` (`< 30`) `| "MID"` (`30..89`) `| "HIGH"` (`>= 90`).
  - `filterBatteries(batteries: BatteryItem[], f: { query: string; stationId: string; status: string; nearLimitOnly: boolean }): BatteryItem[]`
    - `nearLimitOnly`: `b.cycleCount >= 900`.
  - `filterStaff(staff: StaffAccountItem[], f: { query: string; role: string; stationId: string; active: string }): StaffAccountItem[]`
    - `active`: `"ALL" | "ACTIVE" | "LOCKED"`.
  - `filterStations(stations: StationItem[], f: { query: string; status: string }): StationItem[]`
  - `hasActiveFilter(values: Record<string, string | boolean>): boolean` — trả `true` nếu có ít nhất 1 giá trị khác `""`, `"ALL"`, `false`.

- [ ] **Step 1: Write failing unit tests in `frontend/src/lib/listFilters.test.mjs`**

Kiểm thử các trường hợp:
- `filterCards`: lọc kết hợp `status="LOCKED"`, `tier="2"`, `pinState="LOCKED" | "UNSET" | "SET"`, `stationId`, và `stationName: null` không crash.
- `filterVehicles`: lọc `socRange="LOW"` (`29%` khớp, `30%` không khớp), `"MID"`, `"HIGH"` (`90%` khớp), `stationId`, `query` theo `batterySerial`.
- `filterBatteries`: lọc `nearLimitOnly=true` (`cycleCount: 900` khớp, `899` không khớp), `vehicleId: null` không crash.
- `filterStaff`: lọc `role`, `stationId` (gồm cả `stationId: null` cho Admin), `active="LOCKED"`, `query` theo `staffCode`.
- `filterStations`: lọc `status="INACTIVE"` và `query` theo `address`.
- `hasActiveFilter`: trả `false` khi toàn bộ là `""`/`"ALL"`/`false`, trả `true` khi 1 tiêu chí thay đổi.

- [ ] **Step 2: Run test to verify it fails**

Run:
```powershell
npm --prefix frontend test
```
Expected: FAIL với lỗi không tìm thấy module `listFilters.ts`.

- [ ] **Step 3: Implement `frontend/src/lib/listFilters.ts` and update `frontend/package.json`**

Viết 6 hàm thuần null-safe đúng chữ ký ở mục **Interfaces**, cập nhật script `"test"` trong `frontend/package.json` chạy `node --experimental-strip-types --test src/lib/validation.test.mjs src/lib/listFilters.test.mjs`.

- [ ] **Step 4: Run tests to verify pass**

Run:
```powershell
npm --prefix frontend test
```
Expected: PASS toàn bộ test cases.

- [ ] **Step 5: Commit**

```powershell
git add frontend/src/lib/listFilters.ts frontend/src/lib/listFilters.test.mjs frontend/package.json
git commit -m "feat(frontend): add pure list filter helpers with unit tests"
```

---

### Task 3: Bổ sung thanh bộ lọc cho 5 bảng Client-Side (Thẻ, Xe, Pin, Nhân viên, Trạm)

**Files:**
- Modify: `frontend/src/components/admin/CardListTable.tsx`
- Modify: `frontend/src/components/admin/FleetTable.tsx`
- Modify: `frontend/src/components/admin/BatteryCabinetPanel.tsx`
- Modify: `frontend/src/components/admin/StaffManagementPanel.tsx`
- Modify: `frontend/src/components/admin/StationManagementPanel.tsx`

**Interfaces:**
- Consumes: `filterCards`, `filterVehicles`, `filterBatteries`, `filterStaff`, `filterStations`, `hasActiveFilter` từ `frontend/src/lib/listFilters.ts`.
- Produces:
  - `CardListTableProps` thêm prop optional `stations?: StationItem[]` (khi truyền vào cùng `showStationColumn` sẽ hiện dropdown lọc Trạm).
  - Mỗi bảng có thanh lọc gọn ngay dưới tiêu đề bảng gồm: ô tìm kiếm, các `<select>` lọc theo bảng đặc tả Nhóm 1, bộ đếm `Hiển thị X / Y`, và nút **"Xóa bộ lọc"** (chỉ hiện khi `hasActiveFilter(...) === true`), cùng trạng thái rỗng thân thiện *"Không tìm thấy mục nào khớp với bộ lọc hiện tại."* khi `filtered.length === 0 && total > 0`.

- [ ] **Step 1: Cập nhật `CardListTable.tsx`**
  - Thay bộ lọc `query`-only bằng `filterCards` (thêm `status`, `tier`, `pinState`, và `stationId` nếu có `stations`).
  - Hiển thị `Hiển thị {filteredCards.length} / {cards.length}` và nút `Xóa bộ lọc`.

- [ ] **Step 2: Cập nhật `FleetTable.tsx`**
  - Dùng `filterVehicles` với `query`, `stationId` (chỉ hiện khi `isAdmin && stations.length > 0`), `status`, `socRange` (`Tất cả mức pin` / `Pin yếu (<30%)` / `Trung bình (30–89%)` / `Pin đầy (≥90%)`).
  - Hiển thị bộ đếm và nút `Xóa bộ lọc`.

- [ ] **Step 3: Cập nhật `BatteryCabinetPanel.tsx`**
  - Dùng `filterBatteries` với `query`, `stationId` (chỉ hiện khi `showStationSelect && stations.length > 0`), `status`, checkbox/toggle `Gần ngưỡng chu kỳ (≥900)`.
  - Hiển thị bộ đếm và nút `Xóa bộ lọc`.

- [ ] **Step 4: Cập nhật `StaffManagementPanel.tsx` và `StationManagementPanel.tsx`**
  - `StaffManagementPanel`: dùng `filterStaff` với `query`, `role`, `stationId`, `active`.
  - `StationManagementPanel`: dùng `filterStations` với `query`, `status`.
  - Cả hai hiển thị bộ đếm `Hiển thị X / Y` và nút `Xóa bộ lọc`.

- [ ] **Step 5: Verify TypeScript & tests**

Run:
```powershell
.\frontend\node_modules\.bin\tsc.cmd -p frontend/tsconfig.json --noEmit; npm --prefix frontend test
```
Expected: 0 lỗi TypeScript, toàn bộ unit tests PASS.

- [ ] **Step 6: Commit**

```powershell
git add frontend/src/components/admin/CardListTable.tsx frontend/src/components/admin/FleetTable.tsx frontend/src/components/admin/BatteryCabinetPanel.tsx frontend/src/components/admin/StaffManagementPanel.tsx frontend/src/components/admin/StationManagementPanel.tsx
git commit -m "feat(ui): add search and filters to cards, fleet, batteries, staff, and stations tables"
```

---

### Task 4: Bổ sung bộ lọc Backend-Backed cho Lịch sử Chuyến đi & Audit Log

**Files:**
- Modify: `frontend/src/components/admin/TripsAndAuditPanel.tsx`
- Modify: `frontend/src/app/admin/page.tsx`

**Interfaces:**
- Consumes:
  - `GET /api/admin/trips?page=&size=&q=&status=&from=&to=` (Task 1)
  - `GET /api/admin/audit-logs?q=&action=&role=&from=&to=` (Task 1)
- Produces:
  - `TripsFilterState = { q: string; status: string; from: string; to: string }`
  - `AuditFilterState = { q: string; action: string; role: string; from: string; to: string }`
  - `TripsAndAuditPanelProps` thêm:
    - `tripsFilter: TripsFilterState`, `onTripsFilterChange: (next: TripsFilterState) => void`
    - `auditFilter: AuditFilterState`, `onAuditFilterChange: (next: AuditFilterState) => void`
    - `auditLoading?: boolean`

- [ ] **Step 1: Cập nhật `TripsAndAuditPanel.tsx`**
  - Thêm thanh lọc cho bảng **Lịch sử chuyến đi**: ô tìm kiếm (khách / mã thẻ / mã xe), `<select>` trạng thái (`Tất cả`, `Hoàn tất`, `Đang thuê`, `Đóng cưỡng chế`), 2 ô chọn ngày `Từ ngày` – `Đến ngày`, nút `Áp dụng` / `Xóa bộ lọc`, và bộ đếm kết quả.
  - Thêm thanh lọc cho bảng **Nhật ký thao tác (Audit Log)**: ô tìm kiếm (mã thẻ / người thực hiện / chi tiết), `<select>` loại thao tác (đồng bộ từ danh sách action tiếng Việt sẵn có), `<select>` vai trò (`Tất cả`, `Quản trị viên`, `Nhân viên`, `Khách hàng`), 2 ô chọn ngày `Từ ngày` – `Đến ngày`, nút `Áp dụng` / `Xóa bộ lọc`, và bộ đếm kết quả.

- [ ] **Step 2: Nối state & API query trong `frontend/src/app/admin/page.tsx`**
  - Lưu `tripsFilter` và `auditFilter` (dùng ref đồng bộ để `refreshAdminResources` luôn giữ nguyên bộ lọc đang chọn khi làm mới hoặc nhận sync event).
  - Khi `onTripsFilterChange(next)` được gọi: reset `tripsPageRef.current = 0`, cập nhật state và gọi `GET /api/admin/trips?page=0&size=20&...`.
  - Khi `onAuditFilterChange(next)` được gọi: cập nhật state và gọi `GET /api/admin/audit-logs?...`.

- [ ] **Step 3: Full Verification (Backend + Frontend)**

Run:
```powershell
$env:JAVA_HOME='C:\Program Files\Java\jdk-17'; $env:Path="$env:JAVA_HOME\bin;$env:Path"; mvn -f backend/pom.xml test
```
and:
```powershell
npm --prefix frontend test; .\frontend\node_modules\.bin\tsc.cmd -p frontend/tsconfig.json --noEmit; npm --prefix frontend run build
```
Expected:
- Toàn bộ backend integration tests PASS (55/55, 0 lỗi).
- Toàn bộ frontend unit tests PASS, `tsc --noEmit` 0 lỗi, `next build` thành công.

- [ ] **Step 4: Commit**

```powershell
git add frontend/src/components/admin/TripsAndAuditPanel.tsx frontend/src/app/admin/page.tsx
git commit -m "feat(ui): wire backend filters for admin trips history and audit logs"
```
