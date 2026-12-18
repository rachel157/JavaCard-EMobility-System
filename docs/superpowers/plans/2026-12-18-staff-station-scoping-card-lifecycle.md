# Staff Station Scoping & Card Lifecycle Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Enable each counter staff (`STAFF`) to manage cards and vehicles strictly within their assigned station, support locking/unlocking and soft-deleting (`DELETED`) cards with Kiosk enforcement, enforce required station assignment for `STAFF` accounts, while keeping Admin's full 4-tab portal intact.

**Architecture:** Add a `station_id` foreign key on `cards` via Flyway `V4`, decouple administrative card status (`ACTIVE`/`LOCKED`/`DELETED`) from on-chip `pin_locked`, add station-scoped card lifecycle and vehicle CRUD endpoints under `/api/staff/**`, and enable lock/unlock/delete card actions plus fixed-station fleet management in `/staff`.

**Tech Stack:** Spring Boot 3 (Java 17), Flyway, PostgreSQL / H2 (test), Next.js 15 (React 19, TypeScript, Tailwind CSS).

**Spec:** `docs/superpowers/specs/2026-12-18-staff-station-scoping-card-lifecycle-design.md`

## Global Constraints
- JavaCard Applet (`.cap`) is NOT modified.
- All Flyway SQL must remain compatible with both PostgreSQL 17/18 and H2 (`MODE=PostgreSQL`).
- Backend tests run with JDK 17 (`$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test`).
- Frontend unit tests (`npm --prefix frontend test`) and production build (`npm --prefix frontend run build`) must pass.
- Admin portal (`/admin`) keeps all 4 tabs (`fleet`, `stations`, `staff`, `trips`) and `/api/admin/**` remains unchanged except requiring `stationId` when creating a `STAFF` account.

## Review Focus
1. **PIN sync clobbering staff lock:** Wrong PIN on a `LOCKED` card (or valid PIN on an `ACTIVE` card) must NEVER overwrite `cards.status` in `KioskService.syncCardPinState`. Covered in Task 2 & Task 4.
2. **Deleting a card with an active rental:** `DELETE /api/staff/cards/{cardUid}` must reject when `vehicles.current_card_uid = cardUid` or an `ACTIVE` `rental_sessions` row exists. Covered in Task 3 & Task 4.
3. **Cross-station isolation (`403 Forbidden`):** A `STAFF` at Station A must not see Station B's cards, nor lock/unlock/delete Station B's cards, nor update Station B's vehicles or move a vehicle to Station B. Covered in Task 3 & Task 4.
4. **Virtual tray cleanup on soft-delete:** Deleting a card currently in the `jCardSim` virtual tray (even if connected on `customer` or `admin` side) must disconnect and remove it without leaving `selectedSlot` null. Covered in Task 2 & Task 4.
5. **Admin visiting `/staff` (`stationId == null`):** Admin accounts have `stationId == null` and must still be able to view all non-deleted cards/vehicles and issue/create using default station fallback without NPE. Covered in Task 3 & Task 4.

---

### Task 1: Flyway `V4` Migration & Card Entity/Repository Updates

**Files:**
- Create: `backend/src/main/resources/db/migration/V4__card_station_scoping.sql`
- Modify: `backend/src/main/java/com/xanhsm/entity/Card.java`
- Modify: `backend/src/main/java/com/xanhsm/repository/CardRepository.java`
- Test: `backend/src/test/java/com/xanhsm/SchemaMigrationTest.java`

**Interfaces:**
- Produces:
  - `cards.station_id BIGINT NULL REFERENCES stations(id)` + index `idx_cards_station_id`
  - `Card.getStation()` / `Card.setStation(Station)`
  - `CardRepository.findByStatusNotOrderByIssuedAtDesc(String status)`
  - `CardRepository.findByStationIdAndStatusNotOrderByIssuedAtDesc(Long stationId, String status)`
  - `CardRepository.findByCustomerIdAndStatusNotOrderByIssuedAtDesc(Long customerId, String status)`

- [ ] **Step 1: Add migration `V4__card_station_scoping.sql`**
  Add `station_id` column to `cards`, backfill from `staff_accounts.station_id` via `issued_by`, fallback any remaining `NULL` to `(SELECT id FROM stations ORDER BY id ASC LIMIT 1)`, and create `idx_cards_station_id`.

- [ ] **Step 2: Update `Card.java` and `CardRepository.java`**
  Add `@ManyToOne(fetch = FetchType.LAZY) @JoinColumn(name = "station_id") private Station station;` with getter/setter to `Card.java`. Add the 3 repository query methods above to `CardRepository.java`.

- [ ] **Step 3: Update & run `SchemaMigrationTest`**
  Verify `cards.station_id` column exists and Flyway runs cleanly on H2.
  Run: `$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml -Dtest=SchemaMigrationTest test`
  Expected: PASS.

- [ ] **Step 4: Commit**
  ```bash
  git add backend/src/main/resources/db/migration/V4__card_station_scoping.sql backend/src/main/java/com/xanhsm/entity/Card.java backend/src/main/java/com/xanhsm/repository/CardRepository.java backend/src/test/java/com/xanhsm/SchemaMigrationTest.java
  git commit -m "feat(db): add station_id to cards via Flyway V4 migration"
  ```

---

### Task 2: Virtual Tray Removal, Kiosk Card Status Enforcement & Customer App Filtering

**Files:**
- Modify: `backend/src/main/java/com/xanhsm/service/CardGatewayService.java`
- Modify: `backend/src/main/java/com/xanhsm/service/KioskService.java`
- Modify: `backend/src/main/java/com/xanhsm/service/CustomerAppService.java`
- Test: `backend/src/test/java/com/xanhsm/KioskIntegrationTest.java`

**Interfaces:**
- Consumes: `CardRepository.findByCustomerIdAndStatusNotOrderByIssuedAtDesc` (Task 1)
- Produces:
  - `CardGatewayService.removeVirtualCardByUid(String cardUid)` (synchronized, disconnects any side holding the slot, removes slot from `virtualSlots`, ensures both `customer` and `admin` contexts retain a valid `selectedSlot` by picking first remaining slot or creating a fresh blank slot).
  - `KioskService.assertCardActive(String side)`: checks DB card for connected `cardUid`; throws `IllegalStateException` with exact Vietnamese messages when `status` is `LOCKED` or `DELETED`. Called at start of `createPin`, `verifyPin`, `changePin`, `saveInfo`, `uploadAvatar`, `rentVehicle` (NOT `returnVehicle`).
  - `KioskService.syncCardPinState(String side)`: updates only `hasPin`, `pinLocked`, `pinTries` — never overwrites `card.status`.
  - `KioskService.buildState(String side)`: enriches `card` map with `dbStatus` (`ACTIVE` | `LOCKED` | `DELETED`) when a DB record exists so Kiosk UI can also display status if needed.

- [ ] **Step 1: Implement `removeVirtualCardByUid` in `CardGatewayService.java`**
  Disconnect any context whose `selectedSlot` matches `cardUid`, remove that slot from `virtualSlots`, and reassign `selectedSlot` for `customer`/`admin` if it pointed to the removed slot (creating a blank slot if `virtualSlots` is empty).

- [ ] **Step 2: Enforce `LOCKED`/`DELETED` checks and fix `syncCardPinState` in `KioskService.java`**
  Add private helper `assertCardActive(String side)` and invoke it in `createPin`, `verifyPin`, `changePin`, `saveInfo`, `uploadAvatar`, `rentVehicle`. Remove `card.setStatus(pinLocked ? "LOCKED" : "ACTIVE");` from `syncCardPinState`.

- [ ] **Step 3: Filter out `DELETED` cards in `CustomerAppService.java`**
  Use `cardRepository.findByCustomerIdAndStatusNotOrderByIssuedAtDesc(customer.getId(), "DELETED")` when loading customer's cards for `/app` overview.

- [ ] **Step 4: Run existing Kiosk & CustomerApp tests**
  Run: `$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml -Dtest=KioskIntegrationTest,CustomerAppIntegrationTest test`
  Expected: PASS.

- [ ] **Step 5: Commit**
  ```bash
  git add backend/src/main/java/com/xanhsm/service/CardGatewayService.java backend/src/main/java/com/xanhsm/service/KioskService.java backend/src/main/java/com/xanhsm/service/CustomerAppService.java
  git commit -m "feat(kiosk): enforce LOCKED/DELETED card status and add virtual tray removal"
  ```

---

### Task 3: Staff Station-Scoped Card Lifecycle, Staff Fleet Management & Admin Staff Validation

**Files:**
- Modify: `backend/src/main/java/com/xanhsm/service/StaffCardService.java`
- Modify: `backend/src/main/java/com/xanhsm/controller/StaffController.java`
- Modify: `backend/src/main/java/com/xanhsm/service/AdminService.java`
- Modify: `backend/src/main/java/com/xanhsm/repository/RentalSessionRepository.java` (if active rental check by `cardUid` is needed)

**Interfaces:**
- Consumes: `Card.getStation/setStation`, `CardRepository` queries (Task 1), `CardGatewayService.removeVirtualCardByUid` (Task 2), `UpsertVehicleRequest` (existing DTO).
- Produces:
  - `GET /api/staff/cards`: returns `stationId`, `stationName`, `cards` (filtered by `principal.stationId()` if non-null, excluding `DELETED`), each card DTO includes `stationId` and `stationName`, plus `fleet` (already station-scoped).
  - `POST /api/staff/cards/{cardUid}/lock`: `StaffCardService.lockCard(StaffPrincipal, String cardUid)` -> `ACTIVE` to `LOCKED`, writes `LOCK_CARD` audit log, returns `{ state, admin }`.
  - `POST /api/staff/cards/{cardUid}/unlock`: `StaffCardService.unlockCard(StaffPrincipal, String cardUid)` -> `LOCKED` to `ACTIVE`, writes `UNLOCK_CARD` audit log, returns `{ state, admin }`.
  - `DELETE /api/staff/cards/{cardUid}`: `StaffCardService.deleteCard(StaffPrincipal, String cardUid)` -> rejects if active rental exists (`IllegalStateException`), sets `DELETED`, removes from virtual tray via `removeVirtualCardByUid`, writes `DELETE_CARD` audit log, returns `{ state, admin }`.
  - `POST /api/staff/vehicles`: `StaffCardService.createStationVehicle(StaffPrincipal, UpsertVehicleRequest)` -> forces `stationId = principal.stationId()` when `STAFF` has a station (rejects `403` if request specifies a different station), delegates vehicle creation/validation.
  - `PUT /api/staff/vehicles/{vehicleId}`: `StaffCardService.updateStationVehicle(StaffPrincipal, String vehicleId, UpsertVehicleRequest)` -> verifies vehicle belongs to `principal.stationId()` (`403` otherwise) and prevents moving vehicle to another station (`403`), delegates update/maintenance/force-close.
  - `AdminService.createStaff`: requires `stationId != null` when `role == "STAFF"` (throws `FieldValidationException("stationId", "Vui lòng chọn trạm phụ trách cho nhân viên quầy.")`).
  - `StaffCardService.unblockPin` & `updateTier`: also verify the connected card is not `DELETED` and belongs to `principal.stationId()` when `principal.stationId() != null` (`403` otherwise).

- [ ] **Step 1: Update `RentalSessionRepository.java` & `AdminService.java`**
  Add `boolean existsByCardUidAndStatus(String cardUid, String status);` to `RentalSessionRepository`.
  In `AdminService.createStaff`, require `req.stationId() != null` when `"STAFF".equals(role)`.

- [ ] **Step 2: Update `StaffCardService.java`**
  - Inject `StationRepository`, `RentalSessionRepository`, and `AdminService` (to reuse `createVehicle` / `updateVehicle` after station ownership enforcement, avoiding duplicated validation logic).
  - Scope `getStaffSnapshot` cards by `principal.stationId()` and exclude `DELETED`; include `stationId`, `stationName` on snapshot and on each `mapCard` DTO.
  - In `issueCard`, assign `card.setStation(resolveStaffStation(principal))`.
  - Add `assertCardInStaffScope(StaffPrincipal, Card)` throwing `ResponseStatusException(HttpStatus.FORBIDDEN, ...)` when `principal.stationId() != null` and card's station doesn't match.
  - Implement `lockCard`, `unlockCard`, `deleteCard`, `createStationVehicle`, `updateStationVehicle`.

- [ ] **Step 3: Add endpoints to `StaffController.java`**
  Add `POST /cards/{cardUid}/lock`, `POST /cards/{cardUid}/unlock`, `DELETE /cards/{cardUid}`, `POST /vehicles`, `PUT /vehicles/{vehicleId}`.

- [ ] **Step 4: Run existing backend tests to verify no regressions**
  Run: `$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test`
  Expected: PASS (update any existing test in `StaffAdminIntegrationTest` if it created a `STAFF` without `stationId`).

- [ ] **Step 5: Commit**
  ```bash
  git add backend/src/main/java/com/xanhsm/
  git commit -m "feat(backend): add station-scoped staff card lifecycle and vehicle management APIs"
  ```

---

### Task 4: Backend Integration Tests for Station Scoping & Card Lifecycle

**Files:**
- Create: `backend/src/test/java/com/xanhsm/StaffStationScopingAndCardLifecycleTest.java`

**Interfaces:**
- Consumes: All endpoints and behaviors from Tasks 1–3.

- [ ] **Step 1: Write comprehensive integration test suite**
  Include tests covering all 5 Review Focus items:
  1. `staffSeesOnlyOwnStationCardsAndVehiclesAndCannotAccessOtherStation`: create Station B + Staff B; Staff A issues Card A & adds Vehicle A; Staff B issues Card B & adds Vehicle B; verify Staff A's `/api/staff/cards` only contains Card A and Vehicle A; Staff A gets `403` when attempting to lock/unlock/delete Card B or update Vehicle B or create a vehicle at Station B.
  2. `lockAndUnlockCardBlocksAndRestoresKioskWithoutPinSyncOverwrite`: issue card, create PIN, lock card via `/api/staff/cards/{uid}/lock`, verify Kiosk `/api/pin/verify` is blocked (and `cards.status` stays `LOCKED`), unlock via `/api/staff/cards/{uid}/unlock`, verify `/api/pin/verify` succeeds again.
  3. `softDeleteCardHidesFromListRemovesFromTrayBlocksKioskAndPreservesHistory`: issue card, rent & return a vehicle so `rental_sessions` exists, delete card via `DELETE /api/staff/cards/{uid}`, verify card disappears from `/api/staff/cards`, DB row still exists with `status = DELETED`, `rental_sessions` row preserved, virtual tray no longer holds it, and Kiosk blocks it.
  4. `deleteCardBlockedWhileActivelyRentingVehicle`: issue card, rent vehicle, verify `DELETE /api/staff/cards/{uid}` fails with `409`/`400` and card remains `ACTIVE`.
  5. `adminRequiredStationForStaffAndAdminCanViewAllInStaffPortal`: `POST /api/admin/staff` with `role=STAFF` and `stationId=null` returns `400` field error on `stationId`; Admin calling `GET /api/staff/cards` sees both Station A and Station B cards/vehicles.

- [ ] **Step 2: Run full backend test suite**
  Run: `$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test`
  Expected: All test classes PASS with 0 failures.

- [ ] **Step 3: Commit**
  ```bash
  git add backend/src/test/java/com/xanhsm/StaffStationScopingAndCardLifecycleTest.java
  git commit -m "test(backend): add integration tests for station scoping and card lock/delete lifecycle"
  ```

---

### Task 5: Frontend Staff Portal Updates (Card Lock/Delete, Station Badge, Staff Fleet CRUD) & Admin Staff Station Validation

**Files:**
- Modify: `frontend/src/types/kiosk.ts`
- Modify: `frontend/src/components/admin/CardListTable.tsx`
- Modify: `frontend/src/components/admin/FleetTable.tsx`
- Modify: `frontend/src/app/staff/page.tsx`
- Modify: `frontend/src/components/admin/StaffManagementPanel.tsx`

**Interfaces:**
- Consumes: Task 3 endpoints (`/api/staff/cards/{uid}/lock`, `/unlock`, `DELETE /api/staff/cards/{uid}`, `POST/PUT /api/staff/vehicles`) and `stationId`/`stationName` fields on `StaffSnapshot` and `IssuedCardRecord`.
- Produces:
  - `IssuedCardRecord`: optional `stationId?: number | null`, `stationName?: string | null`.
  - `StaffSnapshot`: optional `stationId?: number | null`, `stationName?: string | null`.
  - `CardListTable`: shows Card Status badge (`Hoạt động` / `Đã khóa`), Station name, plus `Khóa` / `Mở khóa` and `Xóa` (with inline confirmation modal/prompt) buttons.
  - `FleetTable`: supports `fixedStationId?: number | null` and `fixedStationName?: string | null` so `STAFF` can add/edit/maintain/release vehicles with station locked to their counter, while `ADMIN` keeps full station selector.
  - `staff/page.tsx`: wires `handleLockCard`, `handleUnlockCard`, `handleDeleteCard`, `handleCreateVehicle`, `handleUpdateVehicle` to `/api/staff/*`, displays staff's counter/station badge.
  - `StaffManagementPanel.tsx`: requires selecting a station when `role === "STAFF"` with inline validation error.

- [ ] **Step 1: Update `frontend/src/types/kiosk.ts`**
  Add `stationId` and `stationName` to `IssuedCardRecord` and `StaffSnapshot`.

- [ ] **Step 2: Update `CardListTable.tsx`**
  Add props `onLockCard?: (cardUid: string) => Promise<void>`, `onUnlockCard?: (cardUid: string) => Promise<void>`, `onDeleteCard?: (cardUid: string) => Promise<void>`, `showStationColumn?: boolean`. Render status badge (`Hoạt động` / `Đã khóa`), Lock/Unlock button, and Delete button with confirmation modal.

- [ ] **Step 3: Update `FleetTable.tsx`**
  Add `canManage?: boolean`, `fixedStationId?: number | null`, `fixedStationName?: string | null` (defaulting `canManage = isAdmin` for backwards compatibility). When `fixedStationId` is set, display fixed station name instead of editable station dropdown in both Add and Edit forms.

- [ ] **Step 4: Wire handlers in `frontend/src/app/staff/page.tsx` and update `StaffManagementPanel.tsx`**
  - In `staff/page.tsx`: add `handleLockCard`, `handleUnlockCard`, `handleDeleteCard`, `handleCreateVehicle`, `handleUpdateVehicle` calling `/api/staff/*`; display counter station name in header/banner; pass `canManage={true}` and `fixedStationId={user.stationId}` / `fixedStationName={snapshot?.stationName}` to `FleetTable`.
  - In `StaffManagementPanel.tsx`: require `stationId` when `role === "STAFF"` and clear `stationId` requirement when `role === "ADMIN"`.

- [ ] **Step 5: Run frontend tests and production build**
  Run: `npm --prefix frontend test` and `npm --prefix frontend run build`
  Expected: Both exit 0 with no TypeScript or build errors.

- [ ] **Step 6: Commit**
  ```bash
  git add frontend/src/
  git commit -m "feat(frontend): add staff card lock/delete, station-scoped fleet CRUD, and staff station validation"
  ```
