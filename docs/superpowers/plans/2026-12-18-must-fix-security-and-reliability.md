# Xanh-SM Must-Fix Security & Reliability Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Eliminate all 11 high-severity security, data-corruption, concurrency, and UI-logic defects identified in the repository audit across the JavaCard applet, Spring Boot backend, and Next.js frontend.

**Architecture:** Fixes are grouped into 6 self-contained tasks by subsystem boundary so each task compiles, passes its own targeted tests, and leaves the repo green: (1) JavaCard applet EEPROM atomicity & secret hygiene, (2) backend auth/scoping guards, (3) fail-fast secret & dev-only seeding, (4) DB-locked rental & UID issuance, (5) CSPRNG PUK generation & admin staff-form scoping, and (6) `FORCE_CLOSED` trip status rendering.

**Tech Stack:** JavaCard 3.0.4 Classic (JDK 8 + Apache Ant + jCardSim 3.0.4), Spring Boot 3.3.5 (Java 17 + Spring Security + Spring Data JPA + Flyway + H2/PostgreSQL), Next.js 15 / React 19 / TypeScript 5.8 (Node native test runner).

**Spec:** Repository `ponytail-audit` findings #1–#8 and #17–#19 (2026-12-18 conversation audit).

## Global Constraints

- JavaCard applet must compile with `source="1.7" target="1.7"` using JavaCard 3.0.4 Classic API only (no `int`/`long`, no dynamic allocation during `process`).
- Whenever `EMobilityApplet.java` changes, rebuild `build/emobility.cap` via `ant all` AND repackage `backend/libs/emobility-applet.jar` so Docker and Maven runtime stay in sync.
- Backend must pass all tests under `mvn -f backend/pom.xml test` with JDK 17 (H2 PostgreSQL-compatibility mode).
- Frontend must pass `npm --prefix frontend test` and `npm --prefix frontend run build` with zero TypeScript/ESLint errors.
- No new Maven or npm dependencies may be added.
- All user-facing error messages remain in Vietnamese matching existing tone.

## Review Focus

- Unauthenticated request with `X-Kiosk-Side: admin` on any `/api/card/**`, `/api/pin/**`, `/api/info`, `/api/avatar`, `/api/rental/**`, or `/api/state` endpoint must return `403`, while `X-Kiosk-Side: customer` (or omitted header) remains accessible for the public customer kiosk.
- Disabled staff account (`active = false`) presenting a previously valid 12-hour JWT cookie must immediately get `401` on `/api/staff/**`, `/api/admin/**`, and `/api/auth/me`.
- Renting a vehicle with a card UID not present in `cards` must fail *before* mutating the JavaCard chip, leaving the chip in `RENTAL_IDLE`.
- Starting the Spring Boot app without `SPRING_PROFILES_ACTIVE=dev` and without `JWT_SECRET` must fail fast on startup instead of silently using a hardcoded repo secret.
- Creating an `ADMIN` account after the form initially defaulted to `STAFF` + Station 1 must send `stationId: null` unless the operator explicitly selects a station.

---

## File Structure

- **Applet (Task 1)**
  - Modify: `applet/src/com/emobility/applet/EMobilityApplet.java` — atomic `pinSalt` update via RAM scratch in `handleChangePin`; clear `avatarTempBuf` in `clearSessionSecrets()`.
  - Modify: `test/src/com/emobility/test/suites/CryptoAuthAndOverwriteTest.java` — test PIN change + avatar logout clearing behavior.
  - Update artifact: `backend/libs/emobility-applet.jar` — repackaged from `build/applet-classes`.
- **Backend Security & Scoping (Task 2)**
  - Modify: `backend/src/main/java/com/xanhsm/repository/StaffAccountRepository.java` — add `existsByIdAndActiveTrue(Long id)`.
  - Modify: `backend/src/main/java/com/xanhsm/security/JwtCookieFilter.java` — verify active staff account on every staff JWT.
  - Modify: `backend/src/main/java/com/xanhsm/controller/KioskController.java` — enforce `ROLE_STAFF`/`ROLE_ADMIN` when `X-Kiosk-Side` resolves to `"admin"`.
  - Modify: `backend/src/main/java/com/xanhsm/controller/StaffController.java` & `backend/src/main/java/com/xanhsm/service/StaffCardService.java` — enforce station scope on `GET /api/staff/cards/{cardUid}/avatar`.
  - Test: `backend/src/test/java/com/xanhsm/AuthSecurityTest.java`, `backend/src/test/java/com/xanhsm/StaffStationScopingAndCardLifecycleTest.java`.
- **Backend Secret & Seeder Config (Task 3)**
  - Modify: `backend/src/main/resources/application.yml` — remove default fallback from `xanhsm.jwt.secret`.
  - Create: `backend/src/main/resources/application-dev.yml` — local dev fallback secret.
  - Modify: `backend/src/test/resources/application-test.yml` — explicit test JWT secret.
  - Modify: `backend/src/main/java/com/xanhsm/config/DemoDataSeeder.java` — restrict to `@Profile("dev")`.
  - Modify: `bin/start_xanh_sm.ps1` — default `SPRING_PROFILES_ACTIVE=dev` if unset.
- **Backend Concurrency & Chip-DB Atomicity (Task 4)**
  - Modify: `backend/src/main/java/com/xanhsm/repository/VehicleRepository.java` — add `@Lock(LockModeType.PESSIMISTIC_WRITE)` `findByIdForUpdate(String vehicleId)`.
  - Modify: `backend/src/main/java/com/xanhsm/repository/CardRepository.java` — add `findMaxCardUidByPrefix(String prefix)`.
  - Modify: `backend/src/main/java/com/xanhsm/service/KioskService.java` — require DB card existence before chip write, lock vehicle row before rent, persist DB state before/with safe ordering.
  - Modify: `backend/src/main/java/com/xanhsm/service/StaffCardService.java` — replace `cardRepository.findAll()` with `findMaxCardUidByPrefix` under synchronized station-day lock.
  - Test: `backend/src/test/java/com/xanhsm/KioskIntegrationTest.java`, `backend/src/test/java/com/xanhsm/CardCryptoAndOverwriteIntegrationTest.java`.
- **Frontend Security & Admin Form (Task 5)**
  - Create: `frontend/src/lib/puk.ts` — shared CSPRNG `generateSecurePuk()`.
  - Modify: `frontend/src/components/admin/CardIssuancePanel.tsx` & `CardSupportPanel.tsx` — use `generateSecurePuk()`.
  - Modify: `frontend/src/components/admin/StaffManagementPanel.tsx` — clear `stationId` when switching role to `ADMIN`.
  - Test: `frontend/src/lib/validation.test.mjs`.
- **Frontend `FORCE_CLOSED` Status Display (Task 6)**
  - Modify: `frontend/src/components/admin/TripsAndAuditPanel.tsx` — render `FORCE_CLOSED` badge distinctly from `ACTIVE` and `COMPLETED`.
  - Modify: `frontend/src/components/mobile/TripsTab.tsx` — render `FORCE_CLOSED` badge and omit `0 đ` fee breakdown when `finalFee == null`.

---

### Task 1: JavaCard Applet EEPROM Atomicity & Secret Hygiene (Fixes #2, #7)

**Files:**
- Modify: `applet/src/com/emobility/applet/EMobilityApplet.java:211-220,744-761`
- Test: `test/src/com/emobility/test/suites/CryptoAuthAndOverwriteTest.java`
- Update: `backend/libs/emobility-applet.jar`

**Interfaces:**
- Consumes: Existing `EMobilityApplet` APDU protocol (`INS_CHANGE_PIN = 0x12`, `INS_GET_AVATAR = 0x24`, `INS_LOGOUT = 0x03`).
- Produces: Updated `build/emobility.cap` and `backend/libs/emobility-applet.jar` with identical APDU contract, atomic `pinSalt` update in `handleChangePin`, and `avatarTempBuf` zeroed in `clearSessionSecrets()`.

- [ ] **Step 1: Write failing applet test for `clearSessionSecrets()` and `handleChangePin` data preservation**

Add a test method in `test/src/com/emobility/test/suites/CryptoAuthAndOverwriteTest.java` that:
1. Issues a card, creates PIN, verifies PIN, uploads a 300-byte avatar, reads it back (populating `avatarTempBuf`), then sends `INS_LOGOUT` (`0x80 0x03 0x00 0x00`).
2. Changes PIN (`INS_CHANGE_PIN`), logs out, re-verifies with the new PIN, and asserts both `GET_INFO` and `GET_AVATAR` return the exact original plaintext bytes (verifying salt+wrap atomicity and decryption after re-wrap).

- [ ] **Step 2: Implement atomic `pinSalt` update in `EMobilityApplet.handleChangePin` and wipe `avatarTempBuf` in `clearSessionSecrets()`**

In `applet/src/com/emobility/applet/EMobilityApplet.java`:
1. Inside `clearSessionSecrets()` (around line 220), add:
   `Util.arrayFillNonAtomic(avatarTempBuf, (short) 0, (short) avatarTempBuf.length, (byte) 0);`
2. Inside `handleChangePin` (lines 748–756):
   - Generate the new 8-byte salt into transient RAM `ramScratch[0..7]` (`random.generateData(ramScratch, (short) 0, PIN_SALT_LEN)`).
   - Call `deriveKekFromPin(buf, newOff, newLen, ramScratch, (short) 0)`.
   - Inside `JCSystem.beginTransaction()` ... `JCSystem.commitTransaction()`, copy `ramScratch[0..7]` into `pinSalt[0..7]` via `Util.arrayCopy(...)` alongside `wrapMasterKey(...)` and `userPin.update(...)`.
   - Zero `ramScratch[0..7]` after commit.

- [ ] **Step 3: Rebuild `.cap`, run all 14+ applet tests, and repackage `backend/libs/emobility-applet.jar`**

Run:
```powershell
ant all
jar cf backend/libs/emobility-applet.jar -C build/applet-classes .
```
Expected: `BUILD SUCCESSFUL`, all applet tests PASS, and `backend/libs/emobility-applet.jar` updated.

- [ ] **Step 4: Commit**

```powershell
git add applet/src/com/emobility/applet/EMobilityApplet.java test/src/com/emobility/test/suites/CryptoAuthAndOverwriteTest.java backend/libs/emobility-applet.jar
git commit -m "fix(applet): make pinSalt rotation atomic and wipe avatarTempBuf on logout"
```

---

### Task 2: Backend Auth Hardening — Kiosk Admin-Side Guard, Revoked Staff Check & Avatar Scope (Fixes #1, #3, #8)

**Files:**
- Modify: `backend/src/main/java/com/xanhsm/repository/StaffAccountRepository.java`
- Modify: `backend/src/main/java/com/xanhsm/security/JwtCookieFilter.java:50-63`
- Modify: `backend/src/main/java/com/xanhsm/controller/KioskController.java:31-173`
- Modify: `backend/src/main/java/com/xanhsm/controller/StaffController.java:43-53`
- Modify: `backend/src/main/java/com/xanhsm/service/StaffCardService.java:163-174`
- Test: `backend/src/test/java/com/xanhsm/AuthSecurityTest.java`
- Test: `backend/src/test/java/com/xanhsm/StaffStationScopingAndCardLifecycleTest.java`

**Interfaces:**
- Consumes: `StaffAccountRepository`, `StaffPrincipal`, `CardGatewayService.resolveSide(String)`.
- Produces:
  - `boolean StaffAccountRepository.existsByIdAndActiveTrue(Long id)`
  - `byte[] StaffCardService.getCardAvatar(StaffPrincipal principal, String cardUid)`
  - `KioskController` rejects `X-Kiosk-Side: admin` with `403 Forbidden` unless caller has `ROLE_STAFF` or `ROLE_ADMIN`.

- [ ] **Step 1: Write failing security tests**

1. In `AuthSecurityTest.java`, add:
   - `unauthenticatedCannotUseAdminKioskSideReturns403()`: sends `GET /api/state` and `POST /api/card/disconnect` with header `X-Kiosk-Side: admin` and no cookie -> expects `403`; also sends `GET /api/state` with `X-Kiosk-Side: customer` and no cookie -> expects `200`.
   - `disabledStaffJwtIsImmediatelyRejectedWith401()`: logs in as `nhanvien`, verifies `GET /api/auth/me` returns `200`, sets `active = false` via `staffAccountRepository`, then calls `GET /api/staff/cards` and `GET /api/auth/me` with the same cookie -> expects `401` (then restores `active = true` in `finally`).
2. In `StaffStationScopingAndCardLifecycleTest.java`, add:
   - In `staffSeesOnlyOwnStationCardsAndVehiclesAndCannotAccessOtherStationCards`, assert `GET /api/staff/cards/{station2CardUid}/avatar` with Station 1 staff cookie returns `403`.

- [ ] **Step 2: Run targeted tests to verify they fail**

Run:
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=AuthSecurityTest,StaffStationScopingAndCardLifecycleTest
```
Expected: FAIL on the 3 new assertions.

- [ ] **Step 3: Implement the 3 security fixes**

1. `StaffAccountRepository.java`: add `boolean existsByIdAndActiveTrue(Long id);`.
2. `JwtCookieFilter.java`: inject `StaffAccountRepository`; inside the staff token branch, only populate `SecurityContextHolder` if `staffAccountRepository.existsByIdAndActiveTrue(principal.id())` is `true`.
3. `KioskController.java`: add private helper `assertSideAuthorized(String side, Authentication auth)` that checks if `"admin".equals(CardGatewayService.resolveSide(side))`; if so, require `auth != null && auth.isAuthenticated()` and an authority of `ROLE_STAFF` or `ROLE_ADMIN`, else throw `new ResponseStatusException(HttpStatus.FORBIDDEN, "Bạn không có quyền thao tác với đầu đọc Quầy Nhân viên.")`. Call it at the start of every endpoint in `KioskController`.
4. `StaffController.java` & `StaffCardService.java`: pass `@AuthenticationPrincipal StaffPrincipal principal` into `getCardAvatar(StaffPrincipal principal, String cardUid)`, and call `assertCardInStaffScope(principal, card)` when `cardOpt.isPresent()`.

- [ ] **Step 4: Run tests to verify they pass**

Run:
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test
```
Expected: All 32+ backend tests PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/repository/StaffAccountRepository.java backend/src/main/java/com/xanhsm/security/JwtCookieFilter.java backend/src/main/java/com/xanhsm/controller/KioskController.java backend/src/main/java/com/xanhsm/controller/StaffController.java backend/src/main/java/com/xanhsm/service/StaffCardService.java backend/src/test/java/com/xanhsm/AuthSecurityTest.java backend/src/test/java/com/xanhsm/StaffStationScopingAndCardLifecycleTest.java
git commit -m "fix(security): guard admin kiosk side, revoke disabled staff JWTs, scope card avatars"
```

---

### Task 3: Fail-Fast JWT/PUK Secret & Dev-Only Demo Data Seeding (Fix #4)

**Files:**
- Modify: `backend/src/main/resources/application.yml:27-31`
- Create: `backend/src/main/resources/application-dev.yml`
- Modify: `backend/src/test/resources/application-test.yml`
- Modify: `backend/src/main/java/com/xanhsm/config/DemoDataSeeder.java:28-30`
- Modify: `bin/start_xanh_sm.ps1:47-54`
- Test: `backend/src/test/java/com/xanhsm/AuthSecurityTest.java`

**Interfaces:**
- Consumes: `xanhsm.jwt.secret` property in `JwtService` and `PukCryptoService`.
- Produces:
  - `application.yml` requires `${JWT_SECRET}` with no hardcoded default.
  - `application-dev.yml` provides the local dev secret when `SPRING_PROFILES_ACTIVE=dev`.
  - `DemoDataSeeder` runs only under `@Profile("dev")`.

- [ ] **Step 1: Write failing test verifying `DemoDataSeeder` is restricted to `dev` profile and `application.yml` has no hardcoded secret**

In `AuthSecurityTest.java`, add a unit test `demoDataSeederIsRestrictedToDevProfileAndMainConfigHasNoDefaultSecret()`:
- Assert `DemoDataSeeder.class.getAnnotation(Profile.class).value()` equals `new String[]{"dev"}`.
- Read `classpath:application.yml` and assert it contains `${JWT_SECRET}` without `xanh-sm-dev-jwt-secret-key`.

- [ ] **Step 2: Run test to verify it fails**

Run:
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=AuthSecurityTest
```
Expected: FAIL.

- [ ] **Step 3: Update configs, `DemoDataSeeder`, and `bin/start_xanh_sm.ps1`**

1. `backend/src/main/resources/application.yml`: change `secret: ${JWT_SECRET:xanh-sm-dev-...}` to `secret: ${JWT_SECRET}`.
2. Create `backend/src/main/resources/application-dev.yml`:
   ```yaml
   xanhsm:
     jwt:
       secret: ${JWT_SECRET:xanh-sm-dev-jwt-secret-key-at-least-32-bytes-long-2026}
   ```
3. `backend/src/test/resources/application-test.yml`: add:
   ```yaml
   xanhsm:
     jwt:
       secret: xanh-sm-test-jwt-secret-key-at-least-32-bytes-long-2026
   ```
4. `DemoDataSeeder.java`: change `@Profile("!test")` to `@Profile("dev")`.
5. `bin/start_xanh_sm.ps1`: in `$BackendCmd`, set `if (-not $env:SPRING_PROFILES_ACTIVE) { $env:SPRING_PROFILES_ACTIVE = 'dev' }` before launching `XanhSmApplication`.

- [ ] **Step 4: Run full backend test suite**

Run:
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test
```
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/resources/application.yml backend/src/main/resources/application-dev.yml backend/src/test/resources/application-test.yml backend/src/main/java/com/xanhsm/config/DemoDataSeeder.java bin/start_xanh_sm.ps1 backend/src/test/java/com/xanhsm/AuthSecurityTest.java
git commit -m "fix(config): require JWT_SECRET outside dev/test and restrict DemoDataSeeder to dev profile"
```

---

### Task 4: Rental Row Locking, Chip-DB Consistency & Atomic Card UID Generation (Fixes #5, #6)

**Files:**
- Modify: `backend/src/main/java/com/xanhsm/repository/VehicleRepository.java`
- Modify: `backend/src/main/java/com/xanhsm/repository/CardRepository.java`
- Modify: `backend/src/main/java/com/xanhsm/service/KioskService.java:343-391`
- Modify: `backend/src/main/java/com/xanhsm/service/StaffCardService.java:684-703`
- Test: `backend/src/test/java/com/xanhsm/KioskIntegrationTest.java`
- Test: `backend/src/test/java/com/xanhsm/CardCryptoAndOverwriteIntegrationTest.java`

**Interfaces:**
- Produces:
  - `Optional<Vehicle> VehicleRepository.findByIdForUpdate(String vehicleId)` (`@Lock(LockModeType.PESSIMISTIC_WRITE)`)
  - `Optional<String> CardRepository.findMaxCardUidByPrefix(String prefix)` (`@Query("SELECT MAX(c.cardUid) FROM Card c WHERE c.cardUid LIKE CONCAT(:prefix, '%')")`)

- [ ] **Step 1: Write failing tests**

1. In `KioskIntegrationTest.java`, add `rentVehicleWithUnregisteredCardRejectsBeforeMutatingChip()`:
   - Issue a card directly via `cardGateway.issueCard(...)` (not saved in `cards` table), create & verify PIN, then call `POST /api/rental/rent` for `EV-HN-001`.
   - Assert HTTP `400` AND assert `cardGateway.getRentalState("customer").get("renting")` is still `false` (chip was NOT mutated).
2. In `CardCryptoAndOverwriteIntegrationTest.java`, add `findMaxCardUidByPrefixReturnsHighestSequenceWithoutFullTableScan()`:
   - Issue 2 cards at the same station today (`...-0001`, `...-0002`), assert `cardRepository.findMaxCardUidByPrefix(prefix)` returns `...-0002` and next generated UID is `...-0003`.

- [ ] **Step 2: Run targeted tests to verify they fail**

Run:
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=KioskIntegrationTest,CardCryptoAndOverwriteIntegrationTest
```
Expected: FAIL.

- [ ] **Step 3: Implement DB locking & prefix-max UID query**

1. `VehicleRepository.java`: add:
   ```java
   @Lock(LockModeType.PESSIMISTIC_WRITE)
   @Query("SELECT v FROM Vehicle v WHERE v.vehicleId = :vehicleId")
   Optional<Vehicle> findByIdForUpdate(@Param("vehicleId") String vehicleId);
   ```
2. `KioskService.rentVehicle`:
   - Fetch `cardUid` from `cardGateway.getCardStatus(side)` and load `Card card = cardRepository.findByCardUid(cardUid).orElseThrow(() -> new IllegalStateException("Thẻ chưa được đăng ký trong hệ thống."));` BEFORE touching the chip.
   - Replace `vehicleRepository.findById(vehicleId)` with `vehicleRepository.findByIdForUpdate(vehicleId)`.
   - Save `Vehicle` (`RENTED`) and `RentalSession` (`ACTIVE`) and call `vehicleRepository.flush()` + `rentalSessionRepository.flush()` BEFORE calling `cardGateway.rentVehicle(...)` so any DB constraint/lock failure aborts before writing the chip (and if `cardGateway.rentVehicle(...)` throws, `@Transactional` rolls back the DB changes).
3. `CardRepository.java`: add:
   ```java
   @Query("SELECT MAX(c.cardUid) FROM Card c WHERE c.cardUid LIKE CONCAT(:prefix, '%')")
   Optional<String> findMaxCardUidByPrefix(@Param("prefix") String prefix);
   ```
4. `StaffCardService.generateStructuredCardUid`:
   - Synchronize UID generation with an explicit lock object (e.g., `private final Object uidGenLock = new Object();`) and query `cardRepository.findMaxCardUidByPrefix(prefix)` instead of `cardRepository.findAll()`. Parse the 4-digit tail if present, increment by 1.

- [ ] **Step 4: Run full backend test suite**

Run:
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test
```
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/repository/VehicleRepository.java backend/src/main/java/com/xanhsm/repository/CardRepository.java backend/src/main/java/com/xanhsm/service/KioskService.java backend/src/main/java/com/xanhsm/service/StaffCardService.java backend/src/test/java/com/xanhsm/KioskIntegrationTest.java backend/src/test/java/com/xanhsm/CardCryptoAndOverwriteIntegrationTest.java
git commit -m "fix(backend): lock vehicle row before chip rent and generate card UID via max-prefix query"
```

---

### Task 5: Frontend CSPRNG PUK Helper & Admin Staff Role Station Reset (Fixes #17, #19)

**Files:**
- Create: `frontend/src/lib/puk.ts`
- Modify: `frontend/src/components/admin/CardIssuancePanel.tsx:29-34,366-369`
- Modify: `frontend/src/components/admin/CardSupportPanel.tsx:49-53,636-639`
- Modify: `frontend/src/components/admin/StaffManagementPanel.tsx:257-265`
- Test: `frontend/src/lib/validation.test.mjs`

**Interfaces:**
- Produces: `export function generateSecurePuk(): string` in `frontend/src/lib/puk.ts` returning an 8-digit string using `globalThis.crypto.getRandomValues` with rejection sampling (`byte < 250`, then `byte % 10`).

- [ ] **Step 1: Write failing unit test for `generateSecurePuk`**

In `frontend/src/lib/validation.test.mjs`, import `generateSecurePuk` from `./puk.ts` and add a test asserting:
- 50 generated values each match `/^\d{8}$/`.
- Generated values are not constant (at least 45 unique out of 50).

- [ ] **Step 2: Run frontend test to verify it fails**

Run: `npm --prefix frontend test`
Expected: FAIL (`Cannot find module './puk.ts'`).

- [ ] **Step 3: Implement `generateSecurePuk` and update the 3 admin components**

1. Create `frontend/src/lib/puk.ts` exporting `generateSecurePuk(): string` using `globalThis.crypto.getRandomValues(new Uint8Array(1))` with rejection sampling (`v < 250`) to build 8 unbiased decimal digits.
2. Delete the local `Math.random()` `generateRandomPuk` functions in `CardIssuancePanel.tsx` and `CardSupportPanel.tsx`, and import `generateSecurePuk` from `@/lib/puk`.
3. In `StaffManagementPanel.tsx` (`#staff-role` `onChange`, lines 257–264):
   ```ts
   if (nextRole === "ADMIN") {
     setStationId("");
   } else if (!stationId && stations[0]?.id) {
     setStationId(String(stations[0].id));
   }
   ```

- [ ] **Step 4: Run frontend tests and production build**

Run:
```powershell
npm --prefix frontend test
npm --prefix frontend run build
```
Expected: 11/11 tests PASS and Next.js build succeeds.

- [ ] **Step 5: Commit**

```powershell
git add frontend/src/lib/puk.ts frontend/src/lib/validation.test.mjs frontend/src/components/admin/CardIssuancePanel.tsx frontend/src/components/admin/CardSupportPanel.tsx frontend/src/components/admin/StaffManagementPanel.tsx
git commit -m "fix(frontend): use CSPRNG for random PUK and clear stationId when creating ADMIN"
```

---

### Task 6: Accurate `FORCE_CLOSED` Trip Display in Admin & Customer App (Fix #18)

**Files:**
- Modify: `frontend/src/components/admin/TripsAndAuditPanel.tsx:202-212`
- Modify: `frontend/src/components/mobile/TripsTab.tsx:65-98,131-189`

**Interfaces:**
- Consumes: `RentalSession.status` values `"ACTIVE"`, `"COMPLETED"`, `"FORCE_CLOSED"`.
- Produces: Distinct amber `"Đóng cưỡng chế"` badge in both `TripsAndAuditPanel` and `TripsTab`; hides `0 đ` fee breakdown in `TripsTab` for `FORCE_CLOSED` trips when `finalFee == null`.

- [ ] **Step 1: Update `TripsAndAuditPanel.tsx` status badge**

In `frontend/src/components/admin/TripsAndAuditPanel.tsx:202-212`, handle all 3 states:
- `"COMPLETED"` -> green `"Hoàn tất"`
- `"FORCE_CLOSED"` -> amber (`bg-[#FFFBEB] text-[#B45309]`) `"Đóng cưỡng chế"`
- `"ACTIVE"` (default) -> teal `"Đang thuê"`

- [ ] **Step 2: Update `TripsTab.tsx` status badge and fee section**

In `frontend/src/components/mobile/TripsTab.tsx`:
1. Compute `const statusUpper = (trip.status ?? "").toUpperCase();`, `const isActive = statusUpper === "ACTIVE";`, `const isForceClosed = statusUpper === "FORCE_CLOSED";`.
2. Render badge: `isActive` -> teal `"Đang thuê"`, `isForceClosed` -> amber `"Đóng cưỡng chế"`, else green `"Hoàn thành"`.
3. In the fee section: if `isForceClosed && trip.finalFee == null`, render a single muted notice `"Phiên thuê đã được quản trị viên đóng cưỡng chế."` instead of `0 giây` / `0 đ`.

- [ ] **Step 3: Run frontend build & full verification across all 3 stacks**

Run:
```powershell
npm --prefix frontend test
npm --prefix frontend run build
ant all
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test
```
Expected: All builds and tests PASS (0 failures).

- [ ] **Step 4: Commit**

```powershell
git add frontend/src/components/admin/TripsAndAuditPanel.tsx frontend/src/components/mobile/TripsTab.tsx
git commit -m "fix(frontend): render FORCE_CLOSED trips accurately in admin and mobile views"
```
