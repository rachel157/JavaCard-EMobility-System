# Xanh-SM Full-Stack Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Upgrade the JavaCard E-Mobility system into the production-ready **Xanh-SM** full-stack platform: on-chip customer avatar storage in `EMobilityApplet`, a Java 17 Spring Boot 3 + PostgreSQL (7-table, App-ready) backend with 3-role RBAC (`CUSTOMER`, `STAFF`, `ADMIN`), and a clean Next.js Xanh-SM frontend with full input validation, view/edit profile toggle, and zero demo artifacts.

**Architecture:** `applet/` (JDK 8 + Ant) compiles `EMobilityApplet` with two new chunked APDU commands (`INS 0x23`/`0x24`, 8 KB EEPROM avatar buffer). `backend/` (JDK 17 + Spring Boot 3 + Maven, port `8090`) embeds `jCardSim`/PC-SC communication directly, compresses uploaded avatars to `128×128` JPEG ≤ 8 KB for chip storage, persists 7 Flyway-managed PostgreSQL tables, and enforces JWT HTTP-only cookie auth for `STAFF`/`ADMIN`. `frontend/` (Next.js App Router + TypeScript + Tailwind CSS, port `3000`) proxies `/api/*` to `:8090` and serves Customer Kiosk (`/`) and Operations Portal (`/admin/login`, `/admin`).

**Tech Stack:** JavaCard 3.0.4 Classic (`jCardSim 3.0.4`, JDK 8 Ant), Java 17, Spring Boot 3.3.5 (Web, Security, Data JPA, Validation), Flyway, PostgreSQL 17/18, JJWT, Next.js 15 (App Router, TypeScript), Tailwind CSS, `lucide-react`.

**Spec:** `docs/superpowers/specs/2026-12-13-xanh-sm-fullstack-design.md`

## Global Constraints

- Brand name is **Xanh-SM**; primary cyan `#00B5AD` (hover `#009B94`, soft surface `#E6F8F7`), light background `#F5F7F9`, white cards `#FFFFFF`, primary text `#0F172A`.
- Zero demo/technical elements on UI: no APDU Log, no "Thử PIN sai", no "Nạp thẻ mẫu", no "Sắp ra mắt" tabs, no jargon (`APDU`, `C-APDU`, `R-APDU`, `SW 9000`, `UTF-8 byte`, `Smart Dock`, `EEPROM`).
- Customer profile on `/` defaults to **read-only view mode**; only clicking **Sửa thông tin** enables editing `Họ và tên`, `Ngày sinh`, `CCCD / GPLX`, and uploading a new avatar (`Lưu thay đổi` + `Hủy`); `Mã khách hàng` and `Gói thành viên` stay read-only.
- On-chip limits (`EMobilityApplet`): `customerId` 1–20B UTF-8, `fullName` 1–64B UTF-8, `dob` 1–12B UTF-8, `idNumber` 1–20B UTF-8, `pin` 4–8 digits, `puk` 8 digits, `avatarBuf` max `8192` bytes.
- Existing `applet/` build (`ant all`) and all 9 existing JavaCard tests MUST remain passing; legacy `kiosk/` directory stays intact.
- Windows PowerShell 5.1 environment: JDK 8 (`C:\jdk1.8.0`) for `ant`, JDK 17 (`C:\Program Files\Java\jdk-17`) for Spring Boot/Maven, Node 22 for Next.js.

## Review Focus

1. **Interrupted avatar write on chip:** If a multi-chunk `INS_SET_AVATAR` fails or stops before the final chunk (`P1` bit `0x02`), the previously committed avatar length/data must not report a truncated half-image — pinned in Task 1 test.
2. **UTF-8 multi-byte Vietnamese full name overflow:** A 30-character Vietnamese name with diacritics can exceed 64 UTF-8 bytes even though `.length <= 64` — pinned in Task 4 and Task 6 validation tests.
3. **Partial customer identity conflict on issuance:** Issuing a card with an existing `customer_code` paired with a different `id_number` (or vice versa) must return `400` with a clear message instead of an unhandled PostgreSQL `500` unique-constraint exception — pinned in Task 5 test.
4. **`STAFF` privilege escalation attempt:** A logged-in `STAFF` user calling `POST /api/admin/staff` or `PUT /api/admin/vehicles/{id}` must receive `403 Forbidden` — pinned in Task 3 and Task 5 tests.
5. **Oversized or non-image avatar upload:** Uploading a `.txt` renamed or a >5 MB file to `POST /api/avatar` must return `400` with a friendly Vietnamese message rather than crashing `ImageIO` — pinned in Task 4 and Task 6 tests.

---

## File Structure Map

- **JavaCard Applet (`applet/` & `test/`):**
  - Modify: `applet/src/com/emobility/applet/EMobilityApplet.java` (add `INS_SET_AVATAR 0x23`, `INS_GET_AVATAR 0x24`, 8 KB `avatarBuf`)
  - Modify: `kiosk/src/com/emobility/kiosk/CardManager.java` (add `setAvatar`, `getAvatar` chunked helpers)
  - Create: `test/src/com/emobility/test/suites/AvatarAppletTest.java`
  - Modify: `test/src/com/emobility/test/TestRunner.java`
- **Spring Boot Backend (`backend/`):**
  - Create: `backend/pom.xml`, `backend/docker-compose.yml`, `backend/src/main/resources/application.yml`
  - Create: `backend/src/main/resources/db/migration/V1__init_schema.sql`, `V2__seed_data.sql`
  - Create: `backend/src/main/java/com/xanhsm/XanhSmApplication.java`
  - Create: `backend/src/main/java/com/xanhsm/entity/{Station,StaffAccount,Customer,Card,Vehicle,RentalSession,CardAuditLog}.java`
  - Create: `backend/src/main/java/com/xanhsm/repository/{Station,StaffAccount,Customer,Card,Vehicle,RentalSession,CardAuditLog}Repository.java`
  - Create: `backend/src/main/java/com/xanhsm/security/{JwtService,JwtCookieFilter,SecurityConfig,StaffPrincipal}.java`
  - Create: `backend/src/main/java/com/xanhsm/common/{ApiResponse,GlobalExceptionHandler,ValidationRules}.java`
  - Create: `backend/src/main/java/com/xanhsm/service/{CardGatewayService,AvatarImageService,KioskService,StaffCardService,AdminService}.java`
  - Create: `backend/src/main/java/com/xanhsm/controller/{AuthController,KioskController,StaffController,AdminController}.java`
  - Create: `backend/src/main/java/com/xanhsm/dto/*.java`
  - Create: `backend/src/test/java/com/xanhsm/{SchemaMigrationTest,AuthSecurityTest,KioskIntegrationTest,StaffAdminIntegrationTest}.java`
- **Next.js Frontend (`frontend/`):**
  - Create: `frontend/package.json`, `frontend/next.config.ts`, `frontend/tsconfig.json`, `frontend/tailwind.config.ts`, `frontend/src/app/layout.tsx`, `frontend/src/app/globals.css`
  - Create: `frontend/src/types/kiosk.ts`, `frontend/src/lib/api.ts`, `frontend/src/lib/validation.ts`, `frontend/src/lib/validation.test.mjs`
  - Create: `frontend/src/components/{XanhHeader,CardConnectionBar,Toast,AvatarUploader}.tsx`
  - Create: `frontend/src/components/customer/{PinAuthPanel,MemberProfilePanel,ChangePinPanel,RentalPanel}.tsx`
  - Create: `frontend/src/components/admin/{CardIssuancePanel,CardSupportPanel,CardListTable,FleetTable,StaffManagementPanel,TripsAndAuditPanel}.tsx`
  - Create: `frontend/src/app/page.tsx`, `frontend/src/app/admin/login/page.tsx`, `frontend/src/app/admin/page.tsx`
- **Scripts & Docs:**
  - Create: `bin/start_xanh_sm.ps1`
  - Modify: `README.md`

---

### Task 1: JavaCard Applet On-Chip Avatar Storage (`INS_SET_AVATAR 0x23` & `INS_GET_AVATAR 0x24`)

**Files:**
- Modify: `applet/src/com/emobility/applet/EMobilityApplet.java`
- Modify: `kiosk/src/com/emobility/kiosk/CardManager.java`
- Create: `test/src/com/emobility/test/suites/AvatarAppletTest.java`
- Modify: `test/src/com/emobility/test/TestRunner.java`

**Interfaces:**
- Produces in `EMobilityApplet`:
  - `INS_SET_AVATAR = (byte) 0x23` (`P1`: bit `0x01` = start, bit `0x02` = finish; `P2 = 0x00`; data ≤ 200B per chunk; max total `8192`B; commits `avatarLen` only on finish bit)
  - `INS_GET_AVATAR = (byte) 0x24` (`P1=0xFF, P2=0xFF` returns 2B big-endian `avatarLen`; otherwise `offset = ((P1 & 0xFF) << 8) | (P2 & 0xFF)` returns up to 200B)
- Produces in `CardManager`:
  - `public synchronized void setAvatar(String side, byte[] jpegBytes) throws Exception`
  - `public synchronized byte[] getAvatar(String side) throws Exception`

- [ ] **Step 1: Write failing tests in `test/src/com/emobility/test/suites/AvatarAppletTest.java` and register in `TestRunner.java`**

Tests to include:
1. `Staff writes 1500B chunked avatar right after ISSUE_CARD (before PIN) and reads exact bytes back` — asserts `Arrays.equals(written, read)` and persists across card reconnect/reselect.
2. `After PIN created, unauthenticated SET_AVATAR fails with SW 6982; authenticated customer can overwrite and clear (0B)` — asserts `SW == 0x6982` before verify, then `setAvatar` succeeds after `verifyPin`, then empty `new byte[0]` resets `getAvatar().length == 0`.
3. `Avatar exceeding 8192B fails with SW 6A84 and interrupted partial write does not corrupt committed avatar` — asserts `SW == 0x6A84` on overflow; asserts sending only a `P1=0x01` start chunk without finish leaves previous committed avatar length/bytes intact.

- [ ] **Step 2: Run `ant test` to verify new tests fail**

Run: `ant test`
Expected: FAIL (compile error or `SW 6D00` INS not supported).

- [ ] **Step 3: Implement `INS_SET_AVATAR` and `INS_GET_AVATAR` in `EMobilityApplet.java` and chunked `setAvatar`/`getAvatar` in `CardManager.java`**

In `EMobilityApplet.java`:
- Add constants `INS_SET_AVATAR = (byte) 0x23`, `INS_GET_AVATAR = (byte) 0x24`, `MAX_AVATAR_LEN = (short) 8192`.
- Add EEPROM fields `avatarBuf` (`new byte[MAX_AVATAR_LEN]`), `avatarLen`, `avatarWriteOffset`.
- Note on safe interrupted write: write incoming chunks into `avatarBuf` only if no committed avatar or stage safely; simpler and 100% atomic on single-buffer constraint: store `avatarStagingBuf`? Even better: `EMobilityApplet` in JC 3.0.4 Classic easily supports a `private short avatarPendingLen` or reject partial overwrite? To guarantee a partial write NEVER corrupts the previously committed avatar in Review Focus #1, check `avatarBuf` + `avatarStaging` OR only write into `avatarBuf` when `avatarLen == 0`, OR allocate a 2nd 8 KB staging buffer? Better yet: `jCardSim` and JC 3.0.4 cards have 32–64 KB EEPROM, so `avatarBuf` (8 KB) + `avatarTempBuf` (8 KB) = 16 KB total, copying `avatarTempBuf -> avatarBuf` inside `JCSystem.beginTransaction() / commitTransaction()` on the final chunk (`(p1 & 0x02) != 0`). This guarantees 100% atomic replacement!
- Add `setAvatar(String side, byte[] jpegBytes)` (splits into 200B chunks with `P1` start/finish bits) and `getAvatar(String side)` (queries `P1=0xFF, P2=0xFF` for length, then loops 200B reads) in `CardManager.java`.

- [ ] **Step 4: Run `ant all` to verify `.cap` builds and all tests pass**

Run: `ant all`
Expected: `cap` succeeds (`build/emobility.cap` verified) and `TOTAL: 12 | PASSED: 12 | FAILED: 0`.

- [ ] **Step 5: Commit**

```powershell
git add applet/src/com/emobility/applet/EMobilityApplet.java kiosk/src/com/emobility/kiosk/CardManager.java test/src/com/emobility/test/suites/AvatarAppletTest.java test/src/com/emobility/test/TestRunner.java
git commit -m "feat(applet): add on-chip chunked avatar storage (INS 0x23/0x24)"
```

---

### Task 2: Spring Boot 3 Scaffold, Flyway PostgreSQL Schema (7 Tables) & JPA Entities

**Files:**
- Create: `backend/pom.xml`
- Create: `backend/docker-compose.yml`
- Create: `backend/src/main/resources/application.yml`
- Create: `backend/src/main/resources/db/migration/V1__init_schema.sql`
- Create: `backend/src/main/resources/db/migration/V2__seed_data.sql`
- Create: `backend/src/main/java/com/xanhsm/XanhSmApplication.java`
- Create: `backend/src/main/java/com/xanhsm/entity/{Station,StaffAccount,Customer,Card,Vehicle,RentalSession,CardAuditLog}.java`
- Create: `backend/src/main/java/com/xanhsm/repository/{Station,StaffAccount,Customer,Card,Vehicle,RentalSession,CardAuditLog}Repository.java`
- Test: `backend/src/test/java/com/xanhsm/SchemaMigrationTest.java`

**Interfaces:**
- Produces: Spring Boot 3.3.5 Maven module (`JAVA_HOME = C:\Program Files\Java\jdk-17`), 7 JPA entities matching the exact table/column names in Section 4 of the spec, and Spring Data JPA repositories with lookup methods:
  - `StationRepository.findByCode(String code)`
  - `StaffAccountRepository.findByUsername(String username)`
  - `CustomerRepository.findByCustomerCode(String code)`, `findByIdNumber(String idNumber)`
  - `CardRepository.findByCardUid(String cardUid)`, `findAllByOrderByIssuedAtDesc()`
  - `VehicleRepository.findByStationIdOrderByVehicleIdAsc(Long stationId)`, `findAllByOrderByVehicleIdAsc()`
  - `RentalSessionRepository.findFirstByVehicleIdAndStatusOrderByCheckoutAtDesc(String vehicleId, String status)`, `findAllByOrderByCheckoutAtDesc()`
  - `CardAuditLogRepository.findTop100ByOrderByCreatedAtDesc()`

- [ ] **Step 1: Create `backend/pom.xml`, `backend/docker-compose.yml`, `application.yml`, and `XanhSmApplication.java`**

Configure `pom.xml` with Java 17, Spring Boot 3.3.5 parent, `spring-boot-starter-web`, `spring-boot-starter-security`, `spring-boot-starter-data-jpa`, `spring-boot-starter-validation`, `flyway-core`, `flyway-database-postgresql`, `postgresql`, `jjwt-api`/`jjwt-impl`/`jjwt-jackson` (`0.12.6`), `h2` (test scope), `spring-boot-starter-test`, `spring-security-test`, plus system-scope dependency for `D:/JavaCard/lib/jcardsim-3.0.4.jar` and `<additionalClasspathElements>` / resource classpath for `../build/applet-classes`.
Configure `application.yml`: port `8090`, PostgreSQL datasource (`${DB_URL:jdbc:postgresql://localhost:5432/xanh_sm}`, `${DB_USERNAME:postgres}`, `${DB_PASSWORD:postgres}`), `spring.jpa.hibernate.ddl-auto: validate`, `spring.servlet.multipart.max-file-size: 6MB`, `xanhsm.station.code: ST-HN-01`, `xanhsm.jwt.secret: ${JWT_SECRET:...}`.

- [ ] **Step 2: Write Flyway migrations `V1__init_schema.sql` and `V2__seed_data.sql`**

`V1__init_schema.sql` creates all 7 tables (`stations`, `staff_accounts`, `customers`, `cards`, `vehicles`, `rental_sessions`, `card_audit_logs`) with exact columns, constraints, and indexes from Spec Section 4.
`V2__seed_data.sql` seeds:
- Station `ST-HN-01` (`Trạm Xanh-SM Cầu Giấy`, `144 Xuân Thủy, Cầu Giấy, Hà Nội`)
- Staff accounts: `admin` (BCrypt hash of `Admin@123`, role `ADMIN`, `station_id = NULL`) and `nhanvien` (BCrypt hash of `Staff@123`, role `STAFF`, `station_id = ST-HN-01`)
- 4 vehicles: `EV-HN-001` (`VinFast Evo200`, `BAT-2026-0001`, 96%), `EV-HN-002` (`VinFast Feliz S`, `BAT-2026-0002`, 92%), `EV-HN-003` (`Dat Bike Quantum`, `BAT-2026-0003`, 89%), `EV-HN-004` (`VinFast Klara S`, `BAT-2026-0004`, 98%).

- [ ] **Step 3: Create the 7 JPA entities and 7 repositories**

- [ ] **Step 4: Write `SchemaMigrationTest.java` and run Maven test**

Test (using H2 `MODE=PostgreSQL` with Flyway enabled) asserts:
- Station `ST-HN-01` exists.
- Accounts `admin` (`ADMIN`) and `nhanvien` (`STAFF`) exist.
- All 4 default vehicles exist and are `AVAILABLE`.
- Creating a `Customer` and attaching 2 `Card` rows works; duplicate `customer_code` throws `DataIntegrityViolationException`.

Run: `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=SchemaMigrationTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/
git commit -m "feat(backend): scaffold Spring Boot 3 with 7-table Flyway PostgreSQL schema"
```

---

### Task 3: Spring Security (`ADMIN` / `STAFF` JWT Cookie Auth) & Global Validation Handler

**Files:**
- Create: `backend/src/main/java/com/xanhsm/common/{ApiResponse,GlobalExceptionHandler,ValidationRules}.java`
- Create: `backend/src/main/java/com/xanhsm/security/{StaffPrincipal,JwtService,JwtCookieFilter,SecurityConfig}.java`
- Create: `backend/src/main/java/com/xanhsm/dto/LoginRequest.java`
- Create: `backend/src/main/java/com/xanhsm/controller/AuthController.java`
- Test: `backend/src/test/java/com/xanhsm/AuthSecurityTest.java`

**Interfaces:**
- Produces:
  - `ApiResponse<T>` (`ok: boolean`, `data: T`, `error: String`, `fieldErrors: Map<String, String>`)
  - `ValidationRules`: static helpers validating `customerCode`, `fullName` (Vietnamese letters + spaces, ≤ 64B UTF-8), `dob` (`DD/MM/YYYY`, real calendar date, age 16–100), `idNumber` (9 or 12 digits), `pin` (4–8 digits), `puk` (8 digits) — throwing `FieldValidationException` mapped to `400` + `fieldErrors`.
  - `POST /api/auth/login` -> sets `HttpOnly; Path=/; SameSite=Lax` cookie `xanhsm_token`, returns `{ id, username, fullName, role, stationId }`.
  - `POST /api/auth/logout` -> clears `xanhsm_token` cookie.
  - `GET /api/auth/me` -> returns current `StaffPrincipal` or `401`.
  - Route rules: `/api/admin/**` requires `ROLE_ADMIN`; `/api/staff/**` and `POST /api/card/reset` require `ROLE_STAFF` or `ROLE_ADMIN`; `/api/auth/**`, `/api/state`, `/api/card/**`, `/api/pin/**`, `/api/info`, `/api/avatar`, `/api/rental/**` permitted for Kiosk.

- [ ] **Step 1: Write failing `AuthSecurityTest.java`**

Tests:
1. `loginWithValidAdminSetsHttpOnlyCookieAndMeReturnsAdmin`
2. `loginWithWrongPasswordReturns401`
3. `staffCannotAccessAdminEndpointReturns403`
4. `unauthenticatedCannotAccessStaffEndpointReturns401`
5. `invalidLoginPayloadReturns400WithFieldErrors`

- [ ] **Step 2: Run `AuthSecurityTest` to verify it fails**

Run: `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=AuthSecurityTest`
Expected: FAIL.

- [ ] **Step 3: Implement `ApiResponse`, `GlobalExceptionHandler`, `ValidationRules`, `JwtService`, `JwtCookieFilter`, `SecurityConfig`, `AuthController`**

- [ ] **Step 4: Run `AuthSecurityTest` to verify it passes**

Run: `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=AuthSecurityTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/common backend/src/main/java/com/xanhsm/security backend/src/main/java/com/xanhsm/controller/AuthController.java backend/src/main/java/com/xanhsm/dto/LoginRequest.java backend/src/test/java/com/xanhsm/AuthSecurityTest.java
git commit -m "feat(backend): add JWT cookie auth, STAFF/ADMIN RBAC, and validation handler"
```

---

### Task 4: CardGatewayService, AvatarImageService & Customer Kiosk APIs

**Files:**
- Create: `backend/src/main/java/com/xanhsm/service/CardGatewayService.java`
- Create: `backend/src/main/java/com/xanhsm/service/AvatarImageService.java`
- Create: `backend/src/main/java/com/xanhsm/service/KioskService.java`
- Create: `backend/src/main/java/com/xanhsm/dto/{CardModeRequest,CardConnectRequest,SelectSimRequest,PinRequest,ChangePinRequest,UpdateInfoRequest,RentRequest,ReturnRequest}.java`
- Create: `backend/src/main/java/com/xanhsm/controller/KioskController.java`
- Test: `backend/src/test/java/com/xanhsm/KioskIntegrationTest.java`

**Interfaces:**
- Consumes: `EMobilityApplet` (`build/applet-classes`), `ValidationRules`, 7 repositories.
- Produces:
  - `CardGatewayService`: Spring `@Service` wrapping dual-side (`customer` / `admin`) `jCardSim` + PC/SC card management including `setAvatar(side, byte[])` and `getAvatar(side)`.
  - `AvatarImageService.compressForChip(MultipartFile file) -> byte[]`: validates MIME (`image/jpeg`, `image/png`, `image/webp`) and size ≤ 5 MB, decodes with `ImageIO`, center-crops to square, scales to `128×128`, encodes JPEG stepping quality down (`0.80 -> 0.35`) until `bytes.length <= 8192`.
  - Endpoints in `KioskController`: `GET /api/state`, `POST /api/card/{mode,connect,disconnect,select-sim,reset}`, `POST /api/pin/{create,verify,change,logout}`, `GET/POST /api/info`, `GET/POST /api/avatar`, `GET /api/rental`, `POST /api/rental/{rent,return}`.

- [ ] **Step 1: Write failing `KioskIntegrationTest.java`**

Tests:
1. `avatarImageServiceCompressesPngToUnder8192BytesAndRejectsNonImageOrOversized`
2. `customerInfoUpdateValidatesVietnameseRulesAndUtf8ByteLimit` — asserts `dob = "31/02/2000"`, `dob = "01/01/2015"` (age < 16), `idNumber = "1234567890"` (10 digits), and a 35-char accented name exceeding 64 UTF-8 bytes all return `400` with `fieldErrors`.
3. `fullCustomerLifecycleWithOnChipAvatarAndRentalSessionPersistence` — connects card, issues via service, uploads PNG to `POST /api/avatar` (verifies `GET /api/avatar` returns `image/jpeg` matching chip bytes and `customers.avatar_bytes` is synced), creates PIN, verifies PIN, updates info, rents `EV-HN-001`, returns `EV-HN-001`, asserts `rental_sessions` has 1 `COMPLETED` row with fee & `card_audit_logs` recorded.

- [ ] **Step 2: Run `KioskIntegrationTest` to verify it fails**

Run: `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=KioskIntegrationTest`
Expected: FAIL.

- [ ] **Step 3: Implement `CardGatewayService`, `AvatarImageService`, `KioskService`, DTOs, and `KioskController`**

- [ ] **Step 4: Run `KioskIntegrationTest` to verify it passes**

Run: `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=KioskIntegrationTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/service backend/src/main/java/com/xanhsm/controller/KioskController.java backend/src/main/java/com/xanhsm/dto backend/src/test/java/com/xanhsm/KioskIntegrationTest.java
git commit -m "feat(backend): implement CardGateway, on-chip avatar compression, and Kiosk APIs"
```

---

### Task 5: Staff Quầy API (`/api/staff/**`) & Admin Management API (`/api/admin/**`)

**Files:**
- Create: `backend/src/main/java/com/xanhsm/service/StaffCardService.java`
- Create: `backend/src/main/java/com/xanhsm/service/AdminService.java`
- Create: `backend/src/main/java/com/xanhsm/dto/{IssueCardRequest,UnblockRequest,UpdateTierRequest,CreateStaffRequest,UpdateStaffStatusRequest,UpsertVehicleRequest}.java`
- Create: `backend/src/main/java/com/xanhsm/controller/StaffController.java`
- Create: `backend/src/main/java/com/xanhsm/controller/AdminController.java`
- Test: `backend/src/test/java/com/xanhsm/StaffAdminIntegrationTest.java`

**Interfaces:**
- Consumes: `CardGatewayService`, `AvatarImageService`, `ValidationRules`, 7 repositories, `StaffPrincipal`.
- Produces:
  - `StaffController` (`STAFF` & `ADMIN`):
    - `GET /api/staff/cards` -> `{ currentUid, currentCardRecord, cards, fleet }` (fleet scoped to `staff.stationId` if non-null)
    - `GET /api/staff/cards/{cardUid}/avatar` -> `image/jpeg` from `customers.avatar_bytes` (or `404`)
    - `POST /api/staff/issue` -> issues blank card on chip, upserts `customers` (reuses if both `customerCode` & `idNumber` match; returns `400` on partial mismatch), inserts `cards` + `card_audit_logs`
    - `POST /api/staff/unblock` -> unblocks PIN with PUK, updates `cards.pin_locked=false, has_pin=false, status='ACTIVE'`, logs audit
    - `POST /api/staff/tier` -> updates tier on chip with PUK, updates `cards.tier`, logs audit
  - `AdminController` (`ADMIN` only):
    - `GET/POST /api/admin/staff`, `PATCH /api/admin/staff/{id}/status`
    - `GET/POST /api/admin/vehicles`, `PUT /api/admin/vehicles/{vehicleId}` (if transitioning `RENTED` -> `AVAILABLE`/`MAINTENANCE`, closes active `rental_sessions` as `FORCE_CLOSED` and logs audit)
    - `GET /api/admin/stations`
    - `GET /api/admin/trips` -> `{ summary: { totalTrips, totalRevenue, activeCards }, trips }`
    - `GET /api/admin/audit-logs`

- [ ] **Step 1: Write failing `StaffAdminIntegrationTest.java`**

Tests:
1. `staffIssuesNewCardThenReissuesForSameCustomerAndRejectsPartialConflict` — asserts 2nd card with matching `customerCode` + `idNumber` attaches to same `customer_id`; asserts matching `customerCode` with different `idNumber` returns `400`.
2. `staffUnblocksLockedCardAndUpdatesTierWithAuditLogs`
3. `adminCreatesStaffAndTogglesStatusWhileStaffGets403`
4. `adminForceClosesStuckRentedVehicleUpdatesSessionToForceClosed`
5. `adminTripsEndpointReturnsRevenueSummaryAndAuditLogs`

- [ ] **Step 2: Run `StaffAdminIntegrationTest` to verify it fails**

Run: `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test -Dtest=StaffAdminIntegrationTest`
Expected: FAIL.

- [ ] **Step 3: Implement `StaffCardService`, `AdminService`, DTOs, `StaffController`, and `AdminController`**

- [ ] **Step 4: Run entire backend test suite**

Run: `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test`
Expected: ALL backend tests PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/service backend/src/main/java/com/xanhsm/controller backend/src/main/java/com/xanhsm/dto backend/src/test/java/com/xanhsm/StaffAdminIntegrationTest.java
git commit -m "feat(backend): add Staff card operations and Admin management APIs"
```

---

### Task 6: Next.js Frontend Scaffold, Xanh-SM Theme, API Client & Shared Validation

**Files:**
- Create: `frontend/package.json`, `frontend/next.config.ts`, `frontend/tsconfig.json`, `frontend/postcss.config.mjs`
- Create: `frontend/src/app/layout.tsx`, `frontend/src/app/globals.css`
- Create: `frontend/src/types/kiosk.ts`
- Create: `frontend/src/lib/api.ts`
- Create: `frontend/src/lib/validation.ts`
- Create: `frontend/src/components/{XanhHeader,CardConnectionBar,Toast,AvatarUploader}.tsx`
- Test: `frontend/src/lib/validation.test.mjs`

**Interfaces:**
- Produces:
  - `next.config.ts`: rewrites `/api/:path*` -> `http://127.0.0.1:8090/api/:path*`
  - `src/lib/api.ts`: `apiRequest<T>(side: "customer" | "admin", method, path, body?)`, `uploadAvatar(side, file)` (sends `FormData` to `POST /api/avatar`), `broadcastSync(from)` using `BroadcastChannel("xanhsm-kiosk-sync")`
  - `src/lib/validation.ts`: pure functions returning `string | null` (error message or null if valid):
    - `validateCustomerCode(v)`, `validateFullName(v)`, `validateDob(v)`, `validateIdNumber(v)`, `validatePin(v)`, `validatePinConfirm(pin, confirm)`, `validateNewPinDifferent(oldPin, newPin)`, `validatePuk(v)`, `validateAvatarFile(file)`, `validateUsername(v)`, `validatePassword(v)`
  - Shared UI components styled with Xanh-SM cyan (`#00B5AD`), light surface (`#F5F7F9`), white cards, `lucide-react` icons.

- [ ] **Step 1: Initialize `frontend/` with Next.js 15, React 19/18, TypeScript, Tailwind CSS, `lucide-react` and configure `next.config.ts`**

- [ ] **Step 2: Write failing unit tests in `frontend/src/lib/validation.test.mjs`**

Tests assert:
- `validateFullName("Nguyễn Minh Anh") === null`, rejects `"Nguyễn 123"`, rejects 35-char accented string > 64 UTF-8 bytes with Vietnamese error containing no "UTF-8 byte" jargon.
- `validateDob("15/08/2000") === null`, rejects `"31/02/2000"`, rejects `"01/01/2015"` (<16 years old), rejects future date.
- `validateIdNumber("022204001234") === null`, `validateIdNumber("123456789") === null`, rejects `"1234567890"` (10 digits) and `"ABC123456"`.
- `validatePin("123456") === null`, rejects `"123"`, `"123456789"`, `"12ab"`.
- `validatePuk("12345678") === null`, rejects `"1234567"`.
- `validateAvatarFile({ type: "image/jpeg", size: 1024 * 1024 }) === null`, rejects `image/gif` and `6 * 1024 * 1024`.

- [ ] **Step 3: Implement `src/lib/validation.ts`, `src/types/kiosk.ts`, `src/lib/api.ts`, `layout.tsx`, `globals.css`, and shared components**

- [ ] **Step 4: Run validation tests**

Run: `node --test frontend/src/lib/validation.test.mjs`
Expected: ALL tests PASS.

- [ ] **Step 5: Commit**

```powershell
git add frontend/
git commit -m "feat(frontend): scaffold Next.js Xanh-SM theme, API client, and validation"
```

---

### Task 7: Customer Kiosk UI (`/`) — Auth, View/Edit Profile + Chip Avatar & EV Rental

**Files:**
- Create: `frontend/src/components/customer/PinAuthPanel.tsx`
- Create: `frontend/src/components/customer/MemberProfilePanel.tsx`
- Create: `frontend/src/components/customer/ChangePinPanel.tsx`
- Create: `frontend/src/components/customer/RentalPanel.tsx`
- Create: `frontend/src/app/page.tsx`

**Interfaces:**
- Consumes: `XanhHeader`, `CardConnectionBar`, `Toast`, `AvatarUploader`, `apiRequest`, `uploadAvatar`, all validators in `src/lib/validation.ts`.
- Produces: Complete `/` Customer Kiosk with:
  - Only 2 tabs: **Tài khoản** and **Thuê & Trả xe** (no APDU Log, no "Thử PIN sai", no "Sắp ra mắt").
  - `MemberProfilePanel`: defaults to **read-only view mode** showing chip avatar (`/api/avatar?t=...`) + member details + **Sửa thông tin** button; clicking **Sửa thông tin** unlocks `Họ và tên`, `Ngày sinh`, `CCCD / GPLX`, and `AvatarUploader` (with instant preview), keeping `Mã khách hàng` & `Gói thành viên` read-only, with **Lưu thay đổi** and **Hủy**.
  - `RentalPanel`: fleet cards with battery progress bar, live trip timer, simple return confirmation ("Xác nhận xe đã khóa vào trạm", "Mã pin trên xe trả"), and Xanh-SM payment receipt.

- [ ] **Step 1: Implement `PinAuthPanel.tsx`, `MemberProfilePanel.tsx`, `ChangePinPanel.tsx`, `RentalPanel.tsx`, and `src/app/page.tsx`**

- [ ] **Step 2: Verify Next.js build & scan for prohibited demo strings**

Run: `npm --prefix frontend run build`
Expected: Build succeeds with 0 TypeScript / ESLint errors.
Run: `Select-String -Path "frontend\src\**\*" -Pattern "APDU|Thử PIN sai|Nạp thẻ mẫu|Sắp ra mắt|Smart Dock|UTF-8 byte"`
Expected: No matches.

- [ ] **Step 3: Commit**

```powershell
git add frontend/src/app/page.tsx frontend/src/components/customer/
git commit -m "feat(frontend): build Xanh-SM Customer Kiosk with view/edit profile and chip avatar"
```

---

### Task 8: Operations Portal (`/admin/login` & `/admin`) — Role-Based `STAFF` / `ADMIN` UI & Launch Script

**Files:**
- Create: `frontend/src/app/admin/login/page.tsx`
- Create: `frontend/src/app/admin/page.tsx`
- Create: `frontend/src/components/admin/{CardIssuancePanel,CardSupportPanel,CardListTable,FleetTable,StaffManagementPanel,TripsAndAuditPanel}.tsx`
- Create: `bin/start_xanh_sm.ps1`
- Modify: `README.md`

**Interfaces:**
- Consumes: `GET /api/auth/me`, `POST /api/auth/login`, `POST /api/auth/logout`, `/api/staff/**`, `/api/admin/**`, `AvatarUploader`, `validation.ts`.
- Produces:
  - `/admin/login`: clean Xanh-SM login form with inline validation, redirects to `/admin` on success.
  - `/admin`: guards via `/api/auth/me`, shows user name + role badge (**Nhân viên** / **Quản trị viên**) + **Đăng xuất**.
    - `STAFF` tabs: **Cấp phát & Hỗ trợ thẻ** (issue card with optional avatar uploaded immediately to chip after issuance, unblock PUK, change tier, card table with avatar thumbnails) & **Đội xe tại trạm**.
    - `ADMIN` tabs: same 2 tabs + **Quản lý đội xe** (add/edit/maintenance/force-release stuck `RENTED` vehicle), **Quản lý nhân viên** (create `STAFF`/`ADMIN`, toggle active), **Lịch sử chuyến đi & Nhật ký** (revenue & trip KPI cards + tables).
  - `bin/start_xanh_sm.ps1`: builds applet classes if needed, starts Spring Boot `:8090` (using JDK 17) and Next.js `:3000` cleanly.

- [ ] **Step 1: Implement `/admin/login/page.tsx`, all 6 admin components, and `/admin/page.tsx`**

- [ ] **Step 2: Create `bin/start_xanh_sm.ps1` and update `README.md` with setup/run instructions**

- [ ] **Step 3: Run full verification across all 3 tiers**

Run:
1. `ant all` → Expected: `build/emobility.cap` verified, `FAILED: 0`.
2. `$env:JAVA_HOME="C:\Program Files\Java\jdk-17"; mvn -f backend/pom.xml test` → Expected: ALL Spring Boot tests PASS.
3. `node --test frontend/src/lib/validation.test.mjs` → Expected: ALL PASS.
4. `npm --prefix frontend run build` → Expected: Next.js production build succeeds with 0 errors.

- [ ] **Step 4: Commit**

```powershell
git add frontend/src/app/admin frontend/src/components/admin bin/start_xanh_sm.ps1 README.md
git commit -m "feat(frontend): add role-based Staff/Admin portal and Xanh-SM launch script"
```
