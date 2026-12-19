# Cloudflare R2 Avatar Storage & Self-Service Profile Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Store high-quality user avatars on Cloudflare R2 for Customers, Staff, and Admins (while preserving ≤ 8 KB JavaCard chip avatars for Customers), add Customer Mobile App avatar upload, and add Staff/Admin self-service profile editing, avatar upload, and password change.

**Architecture:** Spring Boot backend integrates Cloudflare R2 via AWS S3 SDK v2 (`AvatarStorageService`) and resizes/re-encodes uploads with `AvatarImageService` (512×512 JPEG for R2 + 128×128 ≤ 8 KB JPEG for JavaCard chip). Flyway migration `V6` adds `avatar_url` to `customers` and `staff_code`, `dob`, `phone`, `email`, `avatar_url` to `staff_accounts`. Next.js frontend consumes `avatarUrl` (with fallback to existing binary endpoints) and adds `StaffProfileModal` + `AccountTab` avatar upload.

**Tech Stack:** Java 17, Spring Boot 3.3.5, Flyway, PostgreSQL / H2 (`MODE=PostgreSQL`), AWS SDK v2 S3 (`url-connection-client`), TwelveMonkeys ImageIO WebP, Next.js (React/TypeScript/Tailwind).

**Spec:** `docs/superpowers/specs/2026-12-20-cloudflare-r2-avatar-and-profile-design.md`

## Global Constraints

- Java 17; Maven build compatible with Maven 3.6.0 on Windows and Linux/Docker (no JNI native image libs).
- Migrations must pass on both PostgreSQL 17/18 and H2 (`MODE=PostgreSQL` used in Spring Boot tests).
- Never break JavaCard chip avatar constraints (`MAX_CHIP_AVATAR_BYTES = 8192`, `128×128` JPEG).
- All uploaded images must be validated (≤ 5 MB, MIME in `image/jpeg`, `image/jpg`, `image/png`, `image/webp`) and re-encoded via `ImageIO` before uploading to R2.
- R2 credentials live strictly in backend env vars (`R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_BUCKET`, `R2_PUBLIC_URL`), never exposed to frontend or committed to git.
- Fail-fast R2 ordering on Customer upload: when R2 is enabled, upload to R2 *before* writing chip/DB; if R2 fails, return HTTP `503` without mutating chip/DB; if chip/DB fails after R2 upload, best-effort delete the newly uploaded R2 object; delete old R2 URL only after persistence succeeds.

## Review Focus

- **R2 failure during Kiosk upload does not mutate chip or DB:** tested in Task 3 (`KioskIntegrationTest`) with mocked `AvatarStorageService` throwing `AvatarStorageException` → HTTP 503 and chip unchanged.
- **Disabled R2 clears stale `customers.avatar_url`:** tested in Task 3 (`CustomerAppIntegrationTest`) so frontends never keep rendering an outdated R2 URL after an offline/local upload.
- **WebP image actually decodes on JDK 17:** tested in Task 2 (`AvatarImageServiceTest`) with real WebP bytes.
- **Staff/Admin `fullName` update refreshes JWT cookie & `GET /api/auth/me`:** tested in Task 4 (`StaffProfileIntegrationTest`) so the UI never shows a stale name after reload.
- **Optional `dob`/`phone`/`email` clearing on Staff profile:** tested in Task 4 (`StaffProfileIntegrationTest`) ensuring blank/null values clear fields cleanly while invalid non-blank values return HTTP 400 field errors.

---

### Task 1: Database Migration V6, Entities, and `staffCode` Generation

**Files:**
- Create: `backend/src/main/resources/db/migration/V6__avatar_url_and_staff_profile.sql`
- Modify: `backend/src/main/java/com/xanhsm/entity/Customer.java`
- Modify: `backend/src/main/java/com/xanhsm/entity/StaffAccount.java`
- Modify: `backend/src/main/java/com/xanhsm/service/AdminService.java`
- Test: `backend/src/test/java/com/xanhsm/StaffProfileIntegrationTest.java`

**Interfaces:**
- Produces:
  - `Customer#getAvatarUrl() / setAvatarUrl(String)`
  - `StaffAccount#getStaffCode() / setStaffCode(String)`, `getDob() / setDob(String)`, `getPhone() / setPhone(String)`, `getEmail() / setEmail(String)`, `getAvatarUrl() / setAvatarUrl(String)`
  - `V6` columns: `customers.avatar_url`, `staff_accounts.{staff_code, dob, phone, email, avatar_url}`
  - `AdminService#createStaff` auto-populates unique `staffCode` (`ADM-XXXX` / `NV-XXXX`) and `mapStaff` includes `staffCode`, `dob`, `phone`, `email`, `avatarUrl`.

- [ ] **Step 1: Write failing integration test for V6 schema & `staffCode` generation**

Create `backend/src/test/java/com/xanhsm/StaffProfileIntegrationTest.java` asserting:
- Seeded `admin` account has `staffCode` matching `^ADM-\d{4}$` and seeded `nhanvien` has `staffCode` matching `^NV-\d{4}$`.
- `POST /api/admin/staff` creates a new staff account and returns non-blank unique `staffCode` (`NV-...`), `dob: null`, `phone: null`, `email: null`, `avatarUrl: null`.

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn -f backend/pom.xml test -Dtest=StaffProfileIntegrationTest`
Expected: FAIL (missing `staffCode` field / columns).

- [ ] **Step 3: Create `V6__avatar_url_and_staff_profile.sql` and update entities + `AdminService`**

- In `V6__avatar_url_and_staff_profile.sql`:
  - `ALTER TABLE customers ADD COLUMN avatar_url VARCHAR(500) NULL;`
  - `ALTER TABLE staff_accounts ADD COLUMN staff_code VARCHAR(20) NULL;`
  - `ALTER TABLE staff_accounts ADD COLUMN dob VARCHAR(12) NULL;`
  - `ALTER TABLE staff_accounts ADD COLUMN phone VARCHAR(20) NULL;`
  - `ALTER TABLE staff_accounts ADD COLUMN email VARCHAR(120) NULL;`
  - `ALTER TABLE staff_accounts ADD COLUMN avatar_url VARCHAR(500) NULL;`
  - Backfill using H2 + PostgreSQL compatible SQL (`LPAD(CAST(id AS VARCHAR), 4, '0')`):
    `UPDATE staff_accounts SET staff_code = CASE WHEN UPPER(role) = 'ADMIN' THEN 'ADM-' ELSE 'NV-' END || LPAD(CAST(id AS VARCHAR), 4, '0') WHERE staff_code IS NULL;`
  - `ALTER TABLE staff_accounts ALTER COLUMN staff_code SET NOT NULL;`
  - `ALTER TABLE staff_accounts ADD CONSTRAINT uq_staff_accounts_staff_code UNIQUE (staff_code);`
- Add matching JPA fields/getters/setters to `Customer.java` and `StaffAccount.java`.
- In `AdminService#createStaff`: assign temporary unique placeholder (e.g. `"TMP-" + UUID`), save & flush to obtain `id`, then set `staffCode = ("ADMIN".equals(role) ? "ADM-" : "NV-") + String.format("%04d", saved.getId())` and save again.
- In `AdminService#mapStaff`: include `staffCode`, `dob`, `phone`, `email`, `avatarUrl`.

- [ ] **Step 4: Run tests to verify Task 1 passes**

Run: `mvn -f backend/pom.xml test -Dtest=StaffProfileIntegrationTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/resources/db/migration/V6__avatar_url_and_staff_profile.sql backend/src/main/java/com/xanhsm/entity/Customer.java backend/src/main/java/com/xanhsm/entity/StaffAccount.java backend/src/main/java/com/xanhsm/service/AdminService.java backend/src/test/java/com/xanhsm/StaffProfileIntegrationTest.java
git commit -m "feat(db): add V6 migration for avatar_url and staff profile fields"
```

---

### Task 2: Cloudflare R2 Storage Service & Dual-Size Image Processing

**Files:**
- Modify: `backend/pom.xml`
- Modify: `backend/src/main/resources/application.yml`
- Create: `backend/.env.example`
- Modify: `backend/src/main/java/com/xanhsm/service/AvatarImageService.java`
- Create: `backend/src/main/java/com/xanhsm/common/AvatarStorageException.java`
- Modify: `backend/src/main/java/com/xanhsm/common/GlobalExceptionHandler.java`
- Create: `backend/src/main/java/com/xanhsm/service/AvatarStorageService.java`
- Create: `backend/src/main/java/com/xanhsm/service/CloudflareR2AvatarStorageService.java`
- Test: `backend/src/test/java/com/xanhsm/AvatarImageServiceTest.java`

**Interfaces:**
- Produces:
  - `AvatarImageService`:
    - `static final int CLOUD_TARGET_SIZE = 512;`
    - `record ProcessedAvatar(byte[] chipBytes, byte[] cloudBytes)`
    - `BufferedImage validateAndDecode(MultipartFile file)`
    - `byte[] compressForChip(MultipartFile file)` & `byte[] compressForChip(BufferedImage source)`
    - `byte[] compressForCloud(MultipartFile file)` & `byte[] compressForCloud(BufferedImage source)`
    - `ProcessedAvatar processForChipAndCloud(MultipartFile file)`
  - `AvatarStorageService`:
    - `boolean isEnabled()`
    - `String uploadAvatar(String keyPrefix, byte[] jpegBytes)` (throws `AvatarStorageException` on failure)
    - `void deleteByUrl(String avatarUrl)` (best-effort, never throws)
  - `GlobalExceptionHandler`: maps `AvatarStorageException` → HTTP `503 SERVICE_UNAVAILABLE` with `ApiResponse.error(ex.getMessage())`.

- [ ] **Step 1: Write failing unit tests in `AvatarImageServiceTest.java`**

Test cases:
- `compressForCloudProduces512SquareJpeg` (from PNG input → valid JPEG with width 512, height 512).
- `processForChipAndCloudDecodesRealWebp` (minimal valid lossless WebP byte array → succeeds, chipBytes ≤ 8192, cloudBytes 512×512).
- `rejectsFakeMimeAndOversizedFile`.
- `disabledR2StorageServiceReportsDisabledAndIgnoresDelete` (`new CloudflareR2AvatarStorageService(false, "", "", "", "", "")`).
- `extractObjectKeyMatchesPublicUrlAndRejectsExternalUrls` (package-private helper test).

- [ ] **Step 2: Run test to verify it fails**

Run: `mvn -f backend/pom.xml test -Dtest=AvatarImageServiceTest`
Expected: FAIL (classes/methods do not exist yet).

- [ ] **Step 3: Add Maven dependencies, config, and implement `AvatarImageService` + `CloudflareR2AvatarStorageService`**

- In `backend/pom.xml`:
  - Add `<dependencyManagement>` importing `software.amazon.awssdk:bom` (e.g., `2.29.45`).
  - Add `software.amazon.awssdk:s3` (excluding `netty-nio-client` and `apache-client`) + `software.amazon.awssdk:url-connection-client`.
  - Add `com.twelvemonkeys.imageio:imageio-webp` (`3.12.0`).
- In `application.yml` & `backend/.env.example`: add `xanhsm.storage.r2.{enabled, account-id, access-key-id, secret-access-key, bucket, public-url}` properties.
- Refactor `AvatarImageService` to add `validateAndDecode`, `compressForCloud` (`512×512`, JPEG quality `0.85f`), and `processForChipAndCloud`.
- Create `AvatarStorageException`, handler in `GlobalExceptionHandler`, `AvatarStorageService`, and `CloudflareR2AvatarStorageService` (auto-enables when `enabled` is true and all 5 fields are non-blank; builds `S3Client` with `endpointOverride("https://" + accountId + ".r2.cloudflarestorage.com")`, `region(Region.of("auto"))`, `serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())`, `UrlConnectionHttpClient.builder().build()`, `@PreDestroy` closes client; `uploadAvatar` uploads `{keyPrefix}/{uuid}.jpg` with `image/jpeg` and `public, max-age=31536000, immutable`).

- [ ] **Step 4: Run tests to verify Task 2 passes**

Run: `mvn -f backend/pom.xml test -Dtest=AvatarImageServiceTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/pom.xml backend/src/main/resources/application.yml backend/.env.example backend/src/main/java/com/xanhsm/service/AvatarImageService.java backend/src/main/java/com/xanhsm/common/AvatarStorageException.java backend/src/main/java/com/xanhsm/common/GlobalExceptionHandler.java backend/src/main/java/com/xanhsm/service/AvatarStorageService.java backend/src/main/java/com/xanhsm/service/CloudflareR2AvatarStorageService.java backend/src/test/java/com/xanhsm/AvatarImageServiceTest.java
git commit -m "feat(storage): add Cloudflare R2 avatar storage service and WebP/512px image processing"
```

---

### Task 3: Customer Avatar Dual-Write (Kiosk & Mobile App `/api/customer/avatar`)

**Files:**
- Modify: `backend/src/main/java/com/xanhsm/service/KioskService.java`
- Modify: `backend/src/main/java/com/xanhsm/service/CustomerAppService.java`
- Modify: `backend/src/main/java/com/xanhsm/controller/CustomerAppController.java`
- Modify: `backend/src/main/java/com/xanhsm/service/StaffCardService.java`
- Test: `backend/src/test/java/com/xanhsm/KioskIntegrationTest.java`
- Test: `backend/src/test/java/com/xanhsm/CustomerAppIntegrationTest.java`

**Interfaces:**
- Consumes: `AvatarImageService#processForChipAndCloud`, `AvatarStorageService`, `Customer#setAvatarUrl`
- Produces:
  - `POST /api/customer/avatar` (`multipart/form-data`, `file`) → `ApiResponse<Map<String, Object>>` (`CustomerAppOverview` with `profile.avatarUrl` & `profile.hasAvatar = true`)
  - `KioskService#buildState` includes `card.avatarUrl`
  - `CustomerAppService#getCustomerOverview` includes `profile.avatarUrl` and `profile.hasAvatar` (`avatarUrl != null || avatarBytes != null`)
  - `StaffCardService` card DTO includes `avatarUrl`

- [ ] **Step 1: Write failing integration tests for Customer R2 + chip dual-write**

- In `CustomerAppIntegrationTest`:
  - `uploadCustomerAvatarUpdatesAvatarBytesAndClearsStaleUrlWhenR2Disabled` (POST `/api/customer/avatar` → 200, `profile.hasAvatar = true`, `GET /api/customer/avatar` returns JPEG bytes, stale `avatarUrl` cleared to null).
  - `uploadCustomerAvatarDualWritesToR2AndDeletesOldUrlWhenR2Enabled` (using `@SpyBean`/`@MockBean` or dedicated test class with `@MockBean AvatarStorageService` to verify `uploadAvatar("avatars/customers/" + id, ...)` called, `profile.avatarUrl` set, old URL deleted on second upload).
- In `KioskIntegrationTest`:
  - Verify Kiosk `POST /api/avatar` returns `card.avatarUrl` when R2 is enabled and fails fast with HTTP `503` leaving chip untouched when R2 throws `AvatarStorageException`.

- [ ] **Step 2: Run tests to verify failure**

Run: `mvn -f backend/pom.xml test -Dtest=CustomerAppIntegrationTest,KioskIntegrationTest`
Expected: FAIL (`POST /api/customer/avatar` returns 404/405).

- [ ] **Step 3: Implement dual-write in `KioskService`, `CustomerAppService`, `CustomerAppController`, and `StaffCardService`**

- In `KioskService#uploadAvatar`:
  - Decode via `avatarImageService.processForChipAndCloud(file)`.
  - Look up existing `Card`/`Customer` before chip write to know `customerId` and `oldAvatarUrl`.
  - If `avatarStorageService.isEnabled()` and customer exists: upload `cloudBytes` to R2 (`"avatars/customers/" + customer.getId()`) **first**; on exception let `AvatarStorageException` propagate (HTTP 503, chip untouched).
  - Write `chipBytes` to chip (`cardGateway.setAvatar(side, chipBytes)`) inside `try/catch`; if chip write or DB fails after `newAvatarUrl != null`, call `avatarStorageService.deleteByUrl(newAvatarUrl)` before rethrowing.
  - Save `customer.setAvatarBytes(chipBytes)`, `customer.setAvatarUrl(newAvatarUrl)` (which is `null` when R2 disabled), `card.setHasAvatar(true)`.
  - After save, if `oldAvatarUrl != null && !oldAvatarUrl.equals(newAvatarUrl)`: `avatarStorageService.deleteByUrl(oldAvatarUrl)`.
  - In `buildState`: attach `avatarUrl` from customer if card exists in DB.
- In `CustomerAppService#uploadAvatar(Long customerId, MultipartFile file)` & `CustomerAppController`:
  - Add `POST /api/customer/avatar` (`consumes = MediaType.MULTIPART_FORM_DATA_VALUE`).
  - Same fail-fast R2 ordering + update `customer.avatarBytes`, `customer.avatarUrl`, active cards' `hasAvatar = true`, delete old R2 URL, return `getCustomerOverview(customerId)`.
- In `StaffCardService`: include `avatarUrl` in card map DTO.

- [ ] **Step 4: Run tests to verify Task 3 passes**

Run: `mvn -f backend/pom.xml test -Dtest=CustomerAppIntegrationTest,KioskIntegrationTest,StaffStationScopingAndCardLifecycleTest`
Expected: PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/service/KioskService.java backend/src/main/java/com/xanhsm/service/CustomerAppService.java backend/src/main/java/com/xanhsm/controller/CustomerAppController.java backend/src/main/java/com/xanhsm/service/StaffCardService.java backend/src/test/java/com/xanhsm/KioskIntegrationTest.java backend/src/test/java/com/xanhsm/CustomerAppIntegrationTest.java
git commit -m "feat(customer): add R2 avatar dual-write for Kiosk and Mobile App upload endpoint"
```

---

### Task 4: Staff & Admin Self-Service Profile, Avatar & Password APIs

**Files:**
- Create: `backend/src/main/java/com/xanhsm/dto/StaffProfileUpdateRequest.java`
- Create: `backend/src/main/java/com/xanhsm/dto/StaffChangePasswordRequest.java`
- Create: `backend/src/main/java/com/xanhsm/service/StaffProfileService.java`
- Modify: `backend/src/main/java/com/xanhsm/controller/AuthController.java`
- Modify: `backend/src/main/java/com/xanhsm/controller/StaffController.java`
- Test: `backend/src/test/java/com/xanhsm/StaffProfileIntegrationTest.java`

**Interfaces:**
- Consumes: `StaffAccount`, `AvatarImageService#compressForCloud`, `AvatarStorageService`, `ValidationRules`, `JwtService`
- Produces:
  - `GET /api/auth/me` → returns fresh DB profile map (`id`, `staffCode`, `username`, `fullName`, `dob`, `phone`, `email`, `avatarUrl`, `role`, `stationId`, `stationCode`, `stationName`)
  - `GET /api/staff/profile` → same profile map
  - `PUT /api/staff/profile` (`{ fullName, dob, phone, email }`) → updated profile map + refreshed JWT cookie if `fullName` changed
  - `POST /api/staff/profile/avatar` (`multipart/form-data`, `file`) → updated profile map (or HTTP `503` if R2 disabled/fails)
  - `POST /api/staff/profile/change-password` (`{ oldPassword, newPassword }`) → `ApiResponse<Boolean>`

- [ ] **Step 1: Write failing integration tests in `StaffProfileIntegrationTest.java`**

Test cases:
- `authMeAndStaffProfileReturnFullDbFields` (for both ADMIN and STAFF).
- `updateStaffProfileValidatesUpdatesAndRefreshesJwtAndAllowsClearingOptionalFields` (update `fullName`, `dob`, `phone`, `email` → verify `GET /api/auth/me` reflects new `fullName`; then send blank `dob`/`phone`/`email` → cleared to `null`; send invalid `dob`/`phone`/`email` → HTTP 400 with `fieldErrors`).
- `changeStaffPasswordVerifiesOldPasswordAndPersistsNewHash` (wrong old password → 400, same password → 400, valid change → login works with new password).
- `uploadStaffAvatarReturns503WhenR2DisabledAndUploadsAndDeletesOldWhenEnabled`.
- `unauthenticatedAccessToStaffProfileReturns401`.

- [ ] **Step 2: Run tests to verify failure**

Run: `mvn -f backend/pom.xml test -Dtest=StaffProfileIntegrationTest`
Expected: FAIL.

- [ ] **Step 3: Implement DTOs, `StaffProfileService`, and controller endpoints**

- `StaffProfileUpdateRequest(String fullName, String dob, String phone, String email)`
- `StaffChangePasswordRequest(String oldPassword, String newPassword)`
- `StaffProfileService`:
  - `getProfile(Long staffId)`
  - `updateProfile(StaffPrincipal principal, StaffProfileUpdateRequest req)` (validates `fullName` required; `dob`, `phone`, `email` validated only when non-blank, blank/null clears to `null`; writes `UPDATE_STAFF_PROFILE` audit log)
  - `uploadAvatar(StaffPrincipal principal, MultipartFile file)` (checks `avatarStorageService.isEnabled()` else throws `AvatarStorageException("Hệ thống chưa cấu hình lưu trữ ảnh Cloudflare R2.")`, resizes via `compressForCloud`, uploads under `avatars/staff/{id}`, saves `avatarUrl`, best-effort deletes old URL, writes `UPDATE_STAFF_AVATAR` audit log)
  - `changePassword(StaffPrincipal principal, StaffChangePasswordRequest req)` (verifies `oldPassword`, validates `newPassword`, encodes BCrypt, writes `CHANGE_STAFF_PASSWORD` audit log)
- Update `AuthController#me` to load fresh profile via `StaffProfileService#getProfile(principal.id())` (keeping 401 when unauthenticated).
- Update `StaffController` with `GET /api/staff/profile`, `PUT /api/staff/profile` (re-issuing JWT cookie when `fullName` changed), `POST /api/staff/profile/avatar`, `POST /api/staff/profile/change-password`.

- [ ] **Step 4: Run all backend tests to verify Task 4 passes**

Run: `mvn -f backend/pom.xml test`
Expected: ALL backend tests PASS.

- [ ] **Step 5: Commit**

```powershell
git add backend/src/main/java/com/xanhsm/dto/StaffProfileUpdateRequest.java backend/src/main/java/com/xanhsm/dto/StaffChangePasswordRequest.java backend/src/main/java/com/xanhsm/service/StaffProfileService.java backend/src/main/java/com/xanhsm/controller/AuthController.java backend/src/main/java/com/xanhsm/controller/StaffController.java backend/src/test/java/com/xanhsm/StaffProfileIntegrationTest.java
git commit -m "feat(staff): add self-service profile, R2 avatar upload, and password change APIs"
```

---

### Task 5: Frontend UI — R2 Avatar Display, Customer App Upload & Staff/Admin Profile Modal

**Files:**
- Modify: `frontend/src/types/kiosk.ts`
- Modify: `frontend/src/lib/api.ts`
- Modify: `frontend/src/lib/validation.ts`
- Modify: `frontend/src/lib/validation.test.mjs`
- Create: `frontend/src/components/StaffProfileModal.tsx`
- Modify: `frontend/src/components/XanhHeader.tsx`
- Modify: `frontend/src/components/admin/StaffManagementPanel.tsx`
- Modify: `frontend/src/components/admin/CardListTable.tsx`
- Modify: `frontend/src/components/customer/MemberProfilePanel.tsx`
- Modify: `frontend/src/components/mobile/HomeTab.tsx`
- Modify: `frontend/src/components/mobile/AccountTab.tsx`
- Modify: `frontend/src/app/staff/page.tsx`
- Modify: `frontend/src/app/admin/page.tsx`
- Modify: `frontend/src/app/app/page.tsx`

**Interfaces:**
- Consumes: Task 3 & Task 4 API endpoints (`POST /api/customer/avatar`, `PUT /api/staff/profile`, `POST /api/staff/profile/avatar`, `POST /api/staff/profile/change-password`, updated `GET /api/auth/me` & `GET /api/customer/me`).
- Produces:
  - `uploadCustomerAvatar(file: File): Promise<CustomerAppOverview>` in `frontend/src/lib/api.ts`
  - `uploadStaffAvatar(file: File): Promise<StaffUser>` in `frontend/src/lib/api.ts`
  - `validateOptionalDob(value: string): string | null` and `validateOptionalPhone(value: string): string | null` in `frontend/src/lib/validation.ts`
  - `<StaffProfileModal open user onClose onUserUpdated />` in `frontend/src/components/StaffProfileModal.tsx`

- [ ] **Step 1: Add failing validation unit tests in `frontend/src/lib/validation.test.mjs`**

Test `validateOptionalDob` (empty/whitespace → null, valid `"15/06/1995"` → null, invalid `"31/02/2000"` → error) and `validateOptionalPhone` (empty → null, `"0912345678"` → null, `"12345"` → error).

- [ ] **Step 2: Run frontend validation tests to verify failure**

Run: `node --test frontend/src/lib/validation.test.mjs`
Expected: FAIL (`validateOptionalDob` / `validateOptionalPhone` not exported).

- [ ] **Step 3: Implement validation helpers, types, API helpers, and UI components**

- Update `validation.ts`, `types/kiosk.ts`, `lib/api.ts`.
- Create `StaffProfileModal.tsx` (displays read-only `staffCode`, `username`, `role`, `stationName`/`stationCode`; `AvatarUploader` for immediate upload to `POST /api/staff/profile/avatar`; editable form for `fullName`, `dob`, `phone`, `email` → `PUT /api/staff/profile`; collapsible password change → `POST /api/staff/profile/change-password`).
- Update `XanhHeader.tsx` to display `user.avatarUrl` (with `UserCircle2` fallback) and accept `onOpenProfile?: () => void`.
- Wire `StaffProfileModal` into `frontend/src/app/staff/page.tsx` and `frontend/src/app/admin/page.tsx`.
- Update `StaffManagementPanel.tsx` to show `staffCode` and small circular avatar thumbnail (falling back to initials/icon).
- Update `AccountTab.tsx` (and `app/page.tsx`) to display current avatar (`profile.avatarUrl || /api/customer/avatar?v=...`) + `AvatarUploader` calling `uploadCustomerAvatar`.
- Update `HomeTab.tsx`, `MemberProfilePanel.tsx`, and `CardListTable.tsx` to prefer `avatarUrl` when present, falling back to the legacy binary endpoint.

- [ ] **Step 4: Run frontend tests, type-check, and production build**

Run:
- `node --test frontend/src/lib/validation.test.mjs`
- `npm --prefix frontend run build`
Expected: All tests PASS and Next.js build succeeds with zero TypeScript/lint errors.

- [ ] **Step 5: Commit**

```powershell
git add frontend/
git commit -m "feat(ui): add Cloudflare R2 avatar display, customer app upload, and staff/admin profile modal"
```
