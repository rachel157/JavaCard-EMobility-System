# Battery Inventory & Swap Cabinet Management Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a dedicated Battery Inventory & Swap Cabinet module (`batteries`) enforcing the 4 real-world `AVAILABLE` criteria (`in cabinet at ACTIVE station`, `soc >= 90%`, `not MAINTENANCE`, `cycle_count < 1000`) across Kiosk battery swapping, Staff counter, and Admin portal.

**Architecture:** Introduce Flyway `V11__batteries_cabinet.sql` backfilling existing vehicle batteries (`IN_USE`) and seeding 6 ready cabinet batteries (`BAT-CAB-0001..0006`) at `ST-HN-01`. Centralize all 4 `AVAILABLE` rules and state transitions in `BatteryService`, integrate cabinet battery selection & old-battery return-to-charging into `KioskService#swapBattery`, and build one shared `BatteryCabinetPanel.tsx` reused in both `/staff` and `/admin`.

**Tech Stack:** Spring Boot 3.3 (Java 17), Flyway + PostgreSQL / H2, Next.js 15 + React 19 + Tailwind CSS.

## Global Constraints
- `AVAILABLE` battery criteria: `vehicle_id IS NULL` AND `station.status == 'ACTIVE'` AND `soc >= 90` AND `status != 'MAINTENANCE'` AND `cycle_count < 1000`.
- `KioskService#swapBattery` must validate cabinet battery eligibility BEFORE mutating chip EEPROM (`cardGateway.swapBattery`), preventing chip/DB desync.
- No JavaCard applet changes needed (`INS_SWAP_BATTERY 0x32` already supports any 1–20 byte battery serial).
- All Vietnamese error messages follow existing `ApiResponse` / `FieldValidationException` conventions.

## Review Focus
1. **Swapping to a `CHARGING` (<90%) or `MAINTENANCE` or `IN_USE` battery:** must reject with 400 BEFORE calling chip `0x32`.
2. **Swapping when `cycle_count` hits 1000 on the returned old battery:** old battery must auto-transition to `MAINTENANCE` (not `AVAILABLE`/`CHARGING`) even if `returnedSoc >= 90%`.
3. **Returned old battery with `returnedSoc >= 90%` and `cycle_count < 1000`:** old battery returns directly to `AVAILABLE`; with `returnedSoc < 90%` it enters `CHARGING`.
4. **Staff station scoping:** a `STAFF` user can only view, add, charge, or maintain batteries belonging to their assigned `stationId` (403 on other stations).
5. **Charging a `MAINTENANCE` or `IN_USE` battery:** must reject with 400 (only `CHARGING` or `<100%` cabinet batteries can be charged).

---

### Task 1: Database Migration `V11`, `Battery` Entity, `BatteryRepository` & `BatteryService`

**Files:**
- Create: `backend/src/main/resources/db/migration/V11__batteries_cabinet.sql`
- Create: `backend/src/main/java/com/xanhsm/entity/Battery.java`
- Create: `backend/src/main/java/com/xanhsm/repository/BatteryRepository.java`
- Create: `backend/src/main/java/com/xanhsm/dto/UpsertBatteryRequest.java`
- Create: `backend/src/main/java/com/xanhsm/service/BatteryService.java`
- Modify: `backend/src/main/java/com/xanhsm/controller/StaffController.java`
- Modify: `backend/src/main/java/com/xanhsm/controller/AdminController.java`

**Interfaces:**
- Produces:
  - `BatteryService#listForStaff(StaffPrincipal)` → `List<Map<String, Object>>`
  - `BatteryService#listAvailableAtStation(Long stationId)` → `List<Map<String, Object>>`
  - `BatteryService#createBattery(StaffPrincipal, UpsertBatteryRequest)` → `Map<String, Object>`
  - `BatteryService#chargeFull(StaffPrincipal, String batterySerial)` → `Map<String, Object>`
  - `BatteryService#setMaintenance(StaffPrincipal, String batterySerial, boolean maintenance)` → `Map<String, Object>`
  - `BatteryService#validateCabinetBatteryForSwap(String newBatSerial, String vehicleId)` → `Optional<Battery>`
  - `BatteryService#completeSwapInDb(String oldBatSerial, String newBatSerial, int returnedSoc, Vehicle vehicle, Station station)` → `short newBatSoc`

- [ ] **Step 1: Create `V11__batteries_cabinet.sql`**
  Create table `batteries` (`battery_serial` PK, `station_id` FK, `soc`, `status`, `vehicle_id` FK nullable, `cycle_count`, `updated_at`), backfill all existing `vehicles` rows as `IN_USE`, and insert 6 `AVAILABLE` cabinet batteries `BAT-CAB-0001`..`BAT-CAB-0006` (`soc=100`, `cycle_count=0`) for station `ST-HN-01`.
- [ ] **Step 2: Create `Battery`, `BatteryRepository`, `UpsertBatteryRequest`**
  Include `@Lock(LockModeType.PESSIMISTIC_WRITE) findByIdForUpdate(String serial)` and `findByStationIdOrderByBatterySerialAsc(Long stationId)` in `BatteryRepository`.
- [ ] **Step 3: Implement `BatteryService`**
  Enforce the 4 `AVAILABLE` criteria (`soc >= 90`, `vehicle == null`, `station.status == ACTIVE`, `status != MAINTENANCE`, `cycleCount < 1000`), station scoping for Staff, audit logs (`CREATE_BATTERY`, `CHARGE_BATTERY`, `UPDATE_BATTERY_STATUS`), and `completeSwapInDb(...)`.
- [ ] **Step 4: Wire REST endpoints in `StaffController` & `AdminController`**
  - `GET/POST /api/staff/batteries`, `POST /api/staff/batteries/{serial}/charge`, `PATCH /api/staff/batteries/{serial}/maintenance`
  - `GET/POST /api/admin/batteries`, `POST /api/admin/batteries/{serial}/charge`, `PATCH /api/admin/batteries/{serial}/maintenance`

---

### Task 2: Integrate Cabinet Batteries into `KioskService#swapBattery` & Backend Integration Tests

**Files:**
- Modify: `backend/src/main/java/com/xanhsm/service/KioskService.java`
- Create: `backend/src/test/java/com/xanhsm/BatteryCabinetIntegrationTest.java`

**Interfaces:**
- Consumes: `BatteryService#listAvailableAtStation`, `BatteryService#validateCabinetBatteryForSwap`, `BatteryService#completeSwapInDb`
- Produces: `GET /api/state` includes `availableBatteries: BatteryItem[]`.

- [ ] **Step 1: Update `KioskService#buildState` and `KioskService#swapBattery`**
  - Put `availableBatteries` into `buildState(side)` from `batteryService.listAvailableAtStation(getDefaultStation().getId())`.
  - In `swapBattery`: call `batteryService.validateCabinetBatteryForSwap(newBat, vehicleId)` BEFORE `cardGateway.swapBattery(...)`; after chip succeeds, call `batteryService.completeSwapInDb(...)` to move old battery to `CHARGING`/`AVAILABLE`/`MAINTENANCE` (with `cycleCount + 1`) and new battery to `IN_USE`.
- [ ] **Step 2: Write `BatteryCabinetIntegrationTest.java`**
  Test all 5 Review Focus cases:
  1. `GET /api/state` lists seeded `BAT-CAB-0001..0006`.
  2. Swapping to `BAT-CAB-0001` with `returnedSoc=20%` moves `BAT-2026-0001` → `CHARGING (20%, cycle=1)` and `BAT-CAB-0001` → `IN_USE` on `EV-HN-001`.
  3. Attempting to swap to a `CHARGING` or `MAINTENANCE` battery rejects 400 BEFORE mutating chip.
  4. Staff charges `BAT-2026-0001` → `100% AVAILABLE`; toggling `MAINTENANCE` hides it from `availableBatteries`; Staff from station 2 gets 403 on station 1 battery.
  5. Battery reaching `cycleCount == 1000` auto-transitions to `MAINTENANCE`.
- [ ] **Step 3: Run `mvn -f backend/pom.xml test`**
  Expected: All tests PASS (51 existing + new `BatteryCabinetIntegrationTest`).
- [ ] **Step 4: Commit backend changes**

---

### Task 3: Frontend — Kiosk Cabinet Selector & Shared `BatteryCabinetPanel` for `/staff` and `/admin`

**Files:**
- Modify: `frontend/src/types/kiosk.ts`
- Create: `frontend/src/components/admin/BatteryCabinetPanel.tsx`
- Modify: `frontend/src/components/customer/RentalPanel.tsx`
- Modify: `frontend/src/app/page.tsx`
- Modify: `frontend/src/app/staff/page.tsx`
- Modify: `frontend/src/app/admin/page.tsx`
- Modify: `frontend/src/components/admin/TripsAndAuditPanel.tsx`

**Interfaces:**
- Produces:
  - `BatteryItem` type in `kiosk.ts` + `availableBatteries?: BatteryItem[]` on `KioskState`
  - `BatteryCabinetPanel` component (reused in `/staff` and `/admin`)

- [ ] **Step 1: Update `kiosk.ts` & `TripsAndAuditPanel.tsx`**
  Add `BatteryItem`, `availableBatteries`, and Vietnamese audit labels for `CREATE_BATTERY`, `CHARGE_BATTERY`, `UPDATE_BATTERY_STATUS`.
- [ ] **Step 2: Update Kiosk `RentalPanel.tsx` & `page.tsx`**
  Pass `availableBatteries={state?.availableBatteries ?? []}` into `RentalPanel`. In the "Đổi pin nhanh tại trạm" card, render a `<select>` of real `AVAILABLE` cabinet batteries (`BAT-CAB-0001 — 100% · 0 chu kỳ`) instead of random serial generation (with fallback text input if cabinet is empty).
- [ ] **Step 3: Create `BatteryCabinetPanel.tsx` and wire tabs in `/staff` and `/admin`**
  - Add tab **"Kho pin & Tủ sạc"** in `staff/page.tsx` and `admin/page.tsx`.
  - Show 4 status summary pills (`Sẵn sàng đổi`, `Đang sạc`, `Đang gắn xe`, `Bảo trì`), compact form to add a battery to cabinet, and table with **"Sạc đầy 100%"** + **"Bảo trì / Mở lại"** buttons.
- [ ] **Step 4: Verify `tsc --noEmit` & `npm --prefix frontend run build` and commit**
