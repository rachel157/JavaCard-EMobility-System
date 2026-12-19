# Cloudflare R2 Avatar Storage & Self-Service Profile Management Design

**Date:** 2026-12-20  
**Status:** Draft (Pending User Approval)  
**Scope:** Backend (Spring Boot + PostgreSQL/Flyway), Frontend (Next.js — Kiosk `/`, Customer App `/app`, Staff Portal `/staff`, Admin Portal `/admin`)

---

## 1. Intent & Why

Currently in the Xanh-SM E-Mobility Smart Card System:
- Only **Customers** have avatars, compressed to `128×128` JPEG (≤ 8 KB) to fit on the JavaCard chip (`EMobilityApplet`) and duplicated into PostgreSQL `customers.avatar_bytes`.
- Customers on the **Mobile App (`/app`)** can only view their avatar (`GET /api/customer/avatar`) and cannot upload/change it.
- **Staff** and **Admin** accounts have no avatar field, no `staff_code`, no `dob`/`phone`/`email`, and no way to edit their own profile or change their password.

The user wants to:
1. Store high-quality user avatars on **Cloudflare R2** (public bucket / CDN URL) for **all 3 roles** (Customer, Staff, Admin).
2. **Preserve the JavaCard Smart Card lab functionality**: when a Customer uploads an avatar (at Kiosk or on Mobile App, or when Staff issues a card), continue compressing a ≤ 8 KB JPEG version for the smart card chip and `customers.avatar_bytes` alongside storing the high-resolution image on Cloudflare R2.
3. Enable **self-service profile editing and password change** for **Staff and Admin** (including `staff_code` read-only, `dob`, `fullName`, `phone`, `email`, `avatarUrl`), and **self-service avatar upload** for **Customer** on `/app`.

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- **Cloudflare R2 storage (Approach A)**: Upload resized high-quality avatars (`512×512` JPEG, ≤ 5 MB input, JPEG/PNG/WebP accepted) to Cloudflare R2 via S3-compatible API (`software.amazon.awssdk:s3`) and persist the public CDN URL in `avatar_url`.
- **Dual-storage for Customers**:
  - Kiosk (`POST /api/avatar`) & Staff card issuance: upload `512×512` JPEG to Cloudflare R2 (`customers.avatar_url`), **and** compress `128×128` JPEG (≤ 8 KB) to write onto the JavaCard chip and `customers.avatar_bytes`.
  - Mobile App (`POST /api/customer/avatar`): upload `512×512` JPEG to Cloudflare R2 (`customers.avatar_url`), **and** update `customers.avatar_bytes` with the ≤ 8 KB chip-ready version (so future card issuance/re-sync automatically carries the updated chip photo).
- **Graceful local/test fallback**: When R2 environment variables are not configured (e.g., local dev without Cloudflare credentials or H2 integration tests), the system continues working cleanly without crashing:
  - Customer avatar falls back to `avatar_bytes` served via `/api/customer/avatar`, `/api/avatar`, `/api/staff/cards/{cardUid}/avatar`.
  - Staff/Admin avatar upload returns a clear configuration error if R2 is not enabled, OR uses a mockable `ObjectStorageService` interface in tests (leaving local dev behavior deterministic and testable).
- **Self-service Profile & Password for Staff/Admin**:
  - Editable: `fullName`, `dob` (`DD/MM/YYYY`), `phone`, `email`, `avatarUrl` (via upload), and password change (separate form requiring current password).
  - Read-only: `staffCode` (auto-generated, e.g. `ADM-0001`, `NV-0001`), `username`, `role`, `stationName`/`stationCode`.
  - Accessible from `XanhHeader` on both `/staff` and `/admin` via a clickable user profile chip opening a `StaffProfileModal`.
- **Self-service Avatar Upload for Customer on `/app`**:
  - Add avatar display + upload control in `AccountTab` and render `avatarUrl` (with fallback to `/api/customer/avatar`) in `HomeTab` and `AccountTab`.
- **Cleanup on overwrite**: When a user replaces their existing R2 avatar, best-effort delete the previous R2 object (non-blocking if deletion fails) and use a unique key per upload (`avatars/{role}/{id}/{uuid}.jpg`) so CDN caches never serve stale images.

### Non-Goals
- Direct browser-to-R2 presigned PUT uploads (backend-mediated upload keeps validation, image decoding, EXIF stripping, resizing, and chip dual-write in one trusted place).
- Modifying the JavaCard applet (`EMobilityApplet.java`) or increasing the 8192-byte chip limit.
- Admin editing other staff members' personal profile fields (Admin still manages staff creation and active/locked status; each staff/admin edits their own profile).
- Social login or email verification flows.

### Anti-Goals
- **Breaking JavaCard chip avatar functionality**: Kiosk and Smart Card tests must continue verifying on-chip JPEG bytes ≤ 8192 bytes.
- **Storing raw unvalidated uploads on R2**: All uploads must be decoded via `ImageIO`, validated for MIME type and 5 MB limit, center-cropped and re-encoded as clean JPEG before uploading to R2 (eliminating polyglot/XSS files and stripping EXIF metadata).
- **Exposing R2 credentials to the frontend**: All R2 keys stay strictly on the Spring Boot backend via environment variables.

---

## 3. Approaches Considered

| Approach | Summary | Trade-offs | Decision |
|---|---|---|---|
| **A. Cloudflare R2 (Public Bucket / CDN URL) + `avatar_url` in DB** | Backend uploads resized `512×512` JPEG to R2 via AWS S3 SDK v2, saves public URL (`R2_PUBLIC_URL + "/" + key`) in DB. Frontend loads directly from Cloudflare CDN. Customers still dual-write ≤ 8 KB JPEG to chip + `avatar_bytes`. | Requires enabling R2 Public Access (`r2.dev` or custom domain) and 5 env vars. Fast CDN delivery, free tier 10 GB + free egress, zero backend bandwidth for reads. | **Selected by user** |
| **B. Cloudflare R2 Private Bucket + Backend Proxy / Presigned URL** | R2 bucket stays private; backend proxies bytes or issues short-lived presigned GET URLs. | No public URLs, but adds latency/load on backend and loses straightforward CDN caching. | Rejected |
| **C. Cloudflare Images API** | Direct REST API to Cloudflare Images without S3 SDK. | Paid service (no 10 GB free tier like R2). | Rejected |

---

## 4. Technical Design

### 4.1 Database Migration (`V6__avatar_url_and_staff_profile.sql`)

Compatible with both PostgreSQL 17/18 and H2 (`MODE=PostgreSQL`):

1. **`customers` table**:
   - `ALTER TABLE customers ADD COLUMN avatar_url VARCHAR(500) NULL;`
   - Keep `avatar_bytes BYTEA NULL` for chip sync and offline/no-R2 fallback.
2. **`staff_accounts` table**:
   - `ALTER TABLE staff_accounts ADD COLUMN staff_code VARCHAR(20) NULL;`
   - `ALTER TABLE staff_accounts ADD COLUMN dob VARCHAR(12) NULL;`
   - `ALTER TABLE staff_accounts ADD COLUMN phone VARCHAR(20) NULL;`
   - `ALTER TABLE staff_accounts ADD COLUMN email VARCHAR(120) NULL;`
   - `ALTER TABLE staff_accounts ADD COLUMN avatar_url VARCHAR(500) NULL;`
   - Backfill existing rows with deterministic `staff_code`:
     - `ADM-` + zero-padded 4-digit id for `role = 'ADMIN'` (e.g., `ADM-0001`)
     - `NV-` + zero-padded 4-digit id for `role = 'STAFF'` (e.g., `NV-0002`)
   - Enforce `NOT NULL` and `UNIQUE` constraint on `staff_accounts.staff_code`.
   - Note on `phone` / `email` uniqueness on `staff_accounts`: allow `NULL`, no hard unique constraint needed unless desired — keep nullable and validated for format; this avoids friction when creating staff accounts without phone/email. *(Builder call: keep `phone`/`email` nullable without unique constraint on `staff_accounts`, unlike `customers` which uses phone for login.)*

### 4.2 Cloudflare R2 Integration (Backend)

#### Dependencies (`backend/pom.xml`)
- Add `software.amazon.awssdk:s3` (pinned via `software.amazon.awssdk:bom`, using `url-connection-client` to avoid Netty overhead).
- Add `com.twelvemonkeys.imageio:imageio-webp` *(architect call)*: pure-Java `ImageIO` SPI plugin so JDK 17 can decode `.webp` uploads cleanly on both Windows and Linux/Docker without JNI dependencies.

#### Configuration (`application.yml` & `.env`)
```yaml
xanhsm:
  storage:
    r2:
      enabled: ${R2_ENABLED:false}
      account-id: ${R2_ACCOUNT_ID:}
      access-key-id: ${R2_ACCESS_KEY_ID:}
      secret-access-key: ${R2_SECRET_ACCESS_KEY:}
      bucket: ${R2_BUCKET:}
      public-url: ${R2_PUBLIC_URL:}
```
- Auto-enable logic: R2 is active when `enabled=true` OR when all 5 required values (`account-id`, `access-key-id`, `secret-access-key`, `bucket`, `public-url`) are non-blank. (Builder may simplify to: active when all 5 values are non-blank, with an explicit `r2.enabled` kill-switch defaulting to `true` when credentials are present, or `false` in tests.)
- Endpoint format: `https://<account-id>.r2.cloudflarestorage.com`, region: `auto`, path-style access enabled (`forcePathStyle(true)`).

#### Service Abstraction (`AvatarStorageService`)
- Interface `AvatarStorageService`:
  - `boolean isEnabled()`
  - `String uploadAvatar(String keyPrefix, byte[] jpegBytes)` → uploads object at `{keyPrefix}/{uuid}.jpg` with `Content-Type: image/jpeg` and `Cache-Control: public, max-age=31536000, immutable`, returns `{publicUrl}/{objectKey}`.
  - `void deleteByUrl(String avatarUrl)` → parses object key if it starts with `publicUrl`, issues best-effort `DeleteObject` (logs warning on failure, never throws to fail the user's request).
- Implementation `CloudflareR2AvatarStorageService` (used when configured) + no-op fallback when unconfigured.

#### Image Processing (`AvatarImageService`)
- Refactor/extend `AvatarImageService`:
  - Validate input once (`validateAndDecode(MultipartFile file)` → checks non-empty, ≤ 5 MB, MIME type in `{image/jpeg, image/jpg, image/png, image/webp}`, decodes `BufferedImage`).
  - `byte[] compressForChip(BufferedImage source)` (and keep `compressForChip(MultipartFile)` for backwards compatibility): center-crop to `128×128`, JPEG ≤ 8192 bytes.
  - `byte[] compressForCloud(BufferedImage source)` (and `compressForCloud(MultipartFile)`): center-crop to `512×512`, JPEG quality `0.85f` (typically 25–80 KB, crisp on retina avatars).

### 4.3 Backend APIs & Flows

#### A. Customer Avatar Flows
1. **Kiosk Upload — `POST /api/avatar`** (existing endpoint, enhanced):
   - Decode image once → produce `chipBytes` (≤ 8 KB) and `cloudBytes` (`512×512`).
   - **Safe ordering & failure handling *(architect call)*:**
     - If `avatarStorageService.isEnabled()`: upload `cloudBytes` to R2 **first** (under `avatars/customers/{customerId}`). If R2 upload fails, fail fast with HTTP `503` (`"Không thể tải ảnh lên Cloudflare R2. Vui lòng thử lại sau."`) without touching the JavaCard chip or DB.
     - Next, write `chipBytes` to JavaCard chip (`cardGateway.setAvatar`) and update `customer.avatarBytes`, `customer.avatarUrl` (new R2 URL, or `null` when R2 is disabled so UIs never show a stale URL), and `card.hasAvatar = true`.
     - If the chip write or DB update fails after a successful R2 upload, best-effort delete the newly uploaded R2 object.
     - Only after the chip write and DB update succeed, best-effort delete the previous R2 object URL (if any).
   - Include `avatarUrl` in Kiosk state (`buildState`) and `CustomerAppService` profile payload.
2. **Mobile App Upload — `POST /api/customer/avatar`** (new, `hasRole("CUSTOMER")`, `multipart/form-data`, param `file`):
   - Decode image once → produce `chipBytes` (≤ 8 KB) and `cloudBytes` (`512×512`).
   - Same fail-fast ordering: if `avatarStorageService.isEnabled()`, upload `cloudBytes` to R2 first (HTTP `503` on failure), then persist `customer.avatarUrl` and `customer.avatarBytes` (and set `hasAvatar = true` on customer's active cards; physical chip updates next time card is re-issued or updated at Kiosk), then best-effort delete the previous R2 object URL. If R2 is disabled, save `chipBytes` to `customer.avatarBytes` and clear `customer.avatarUrl = null`.
   - Return updated `CustomerAppOverview` (same shape as `GET /api/customer/me`).
3. **Read Endpoints (Backwards-Compatible)**:
   - `GET /api/customer/me` includes `profile.avatarUrl` (nullable) and `profile.hasAvatar` (`avatarUrl != null || avatarBytes != null`).
   - `GET /api/staff/cards` includes `avatarUrl` on each card item alongside `hasAvatar`.
   - `GET /api/avatar`, `GET /api/customer/avatar`, `GET /api/staff/cards/{cardUid}/avatar` continue working as fallback / chip-verification endpoints.

#### B. Staff & Admin Profile APIs
Place self-profile endpoints under `/api/staff/profile/**` (automatically protected by `.requestMatchers("/api/staff/**").hasAnyRole("STAFF", "ADMIN")` in `SecurityConfig`):
1. **`GET /api/auth/me`** (enhanced):
   - Loads fresh `StaffAccount` from DB using `principal.id()` (with station relation) instead of returning only JWT fields, returning:
     `id`, `staffCode`, `username`, `fullName`, `dob`, `phone`, `email`, `avatarUrl`, `role`, `stationId`, `stationCode`, `stationName`.
2. **`GET /api/staff/profile`**:
   - Returns the same full profile DTO for the currently authenticated Staff/Admin.
3. **`PUT /api/staff/profile`**:
   - Request body: `{ fullName, dob, phone, email }`.
   - Validation:
     - `fullName`: required, 2–100 chars (reuse existing name validation rules).
     - `dob`: optional (null/blank clears it); if provided, must match `DD/MM/YYYY` and be a valid past calendar date (same rules as Customer).
     - `phone`: optional; if provided, valid Vietnamese phone format (`0xxxxxxxxx`, 10–11 digits).
     - `email`: optional; if provided, valid email format, ≤ 120 chars.
   - Updates `StaffAccount`, re-issues JWT cookie if `fullName` changed so `StaffPrincipal` stays in sync, logs audit entry (`UPDATE_STAFF_PROFILE`), returns updated profile DTO.
4. **`POST /api/staff/profile/avatar`** (`multipart/form-data`, param `file`):
   - Validates & resizes image to `512×512` JPEG via `AvatarImageService.compressForCloud`.
   - Requires `avatarStorageService.isEnabled()` (if not configured, returns HTTP 503 with clear message: `"Hệ thống chưa cấu hình lưu trữ ảnh Cloudflare R2."`).
   - Uploads to R2 under `avatars/staff/{staffId}`, saves `avatarUrl`, best-effort deletes previous R2 URL, logs audit entry (`UPDATE_STAFF_AVATAR`), returns updated profile DTO.
5. **`POST /api/staff/profile/change-password`**:
   - Request body: `{ oldPassword, newPassword }`.
   - Verifies `oldPassword` matches `passwordHash`, validates `newPassword` (≥ 6 chars, different from `oldPassword`), encodes with BCrypt, saves, logs audit entry (`CHANGE_STAFF_PASSWORD`), returns `true`.
6. **Admin Staff Creation (`POST /api/admin/staff`) & Listing (`GET /api/admin/staff`)**:
   - Auto-generate unique `staffCode` (`ADM-XXXX` / `NV-XXXX`) when creating a new staff account.
   - Include `staffCode`, `dob`, `phone`, `email`, `avatarUrl` in `GET /api/admin/staff` response so Admin can see them in `StaffManagementPanel`.

### 4.4 Frontend Changes

1. **Types (`frontend/src/types/kiosk.ts`)**:
   - Extend `StaffUser` and `StaffAccountItem` with `staffCode`, `dob`, `phone`, `email`, `avatarUrl`.
   - Extend `CustomerAppProfile`, `CardStatus`, and `StaffCardItem` with `avatarUrl: string | null`.
2. **Staff & Admin Header + Profile Modal**:
   - Update `XanhHeader.tsx`: display the user's circular avatar (`user.avatarUrl` or `UserCircle2` fallback) + make the user badge clickable (`onOpenProfile`) with a subtle hover state/tooltip ("Hồ sơ cá nhân").
   - New component `frontend/src/components/StaffProfileModal.tsx`:
     - Accessible from both `/staff` and `/admin` pages.
     - Displays read-only header info: `staffCode`, `username`, `role` badge, `station` name/code.
     - Avatar section using existing `AvatarUploader` component (immediate upload on file selection or Save button via `POST /api/staff/profile/avatar`).
     - Profile form: `fullName`, `dob` (`DD/MM/YYYY`), `phone`, `email` → `PUT /api/staff/profile`.
     - Collapsible "Đổi mật khẩu" section (matching `AccountTab` UX) → `POST /api/staff/profile/change-password`.
   - Update `StaffManagementPanel.tsx` to show `staffCode` and small avatar thumbnail in the staff list table.
3. **Customer Mobile App (`/app`)**:
   - Update `HomeTab.tsx`: prefer `profile.avatarUrl` when present, falling back to `/api/customer/avatar?v=...`.
   - Update `AccountTab.tsx`: add an Avatar section (circular preview + `AvatarUploader` button) calling `POST /api/customer/avatar` and refreshing `overview`.
4. **Customer Kiosk (`/`) & Staff Card List (`/staff`)**:
   - `MemberProfilePanel.tsx`: prefer `card.avatarUrl` when available, falling back to `/api/avatar?uid=...&v=...` (chip avatar).
   - `CardListTable.tsx`: prefer `c.avatarUrl` when available, falling back to `/api/staff/cards/{uid}/avatar?v=...`.
   - Note: using standard `<img>` tags (as the app already does) means no Next.js `images.remotePatterns` restriction is hit when loading from any `R2_PUBLIC_URL`.

### 4.5 Testing & Verification Strategy
- **Backend unit & integration tests**:
  - `AvatarImageServiceTest`: verifies `compressForCloud` outputs `512×512` valid JPEG and `compressForChip` stays ≤ 8192 bytes; rejects invalid MIME/oversized/corrupt files.
  - `StaffProfileIntegrationTest`: tests `GET /api/auth/me`, `PUT /api/staff/profile` (validation + update + JWT refresh), `POST /api/staff/profile/change-password`, `POST /api/staff/profile/avatar` (with mocked `AvatarStorageService` verifying R2 upload + old-key deletion, and 503 when R2 disabled), and verifies `staffCode` backfill + auto-generation on `POST /api/admin/staff`.
  - `CustomerAppIntegrationTest` & `KioskIntegrationTest`: verify `POST /api/customer/avatar` updates `avatarUrl` (with mocked `AvatarStorageService`) + `avatarBytes`, and Kiosk `POST /api/avatar` dual-writes both chip (≤ 8 KB) and R2 (`avatarUrl`).
- **Frontend**:
  - Update `validation.test.mjs` if any new validator helpers are added.
  - `npm run build` / `tsc --noEmit` verification.
- **Documentation**:
  - Add `.env.example` / README instructions for configuring the 5 Cloudflare R2 environment variables.

---

## 5. What's Left to the Builder
- Exact `staffCode` sequence formatting helper (e.g. `String.format("%s-%04d", prefix, id)` after save or max+1 query) as long as it guarantees uniqueness under PostgreSQL and H2.
- Exact UI spacing/styling details inside `StaffProfileModal.tsx` and `AccountTab.tsx`, consistent with the existing Xanh-SM teal (`#00B5AD`) design system.
- Choice of AWS SDK v2 HTTP client (`url-connection-client` recommended to avoid Netty overhead).
