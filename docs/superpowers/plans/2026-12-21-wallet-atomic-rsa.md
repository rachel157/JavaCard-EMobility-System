# On-Card E-Wallet, Atomic Transactions & RSA Transaction Signing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (with ponytail ultra discipline: smallest complete change, zero speculative endpoints/abstractions). Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add an on-card prepaid E-Wallet (`walletBalance`, `txCounter`) with Atomic Transactions and RSA-1024 transaction signatures for Staff top-up (`INS_TOPUP`) and Kiosk rental payment (`INS_RETURN_VEHICLE`), minimum rent balance (`10,000 VND`), backend RSA verification + persistence, and Kiosk/Staff/App UI.

**Architecture:** `EMobilityApplet` stores 4B `walletBalance` and 4B `txCounter` in EEPROM, guards `INS_TOPUP (0x41)` with Admin PUK, enforces `>= 10,000 VND` on `INS_RENT_VEHICLE (0x31)` and `>= finalFee` on `INS_RETURN_VEHICLE (0x33)`, and returns a 128B RSA-1024 (`ALG_RSA_SHA_PKCS1`) signature over a 41B canonical payload (`cardUid[16]|txType[1]|txCounter[4]|amount[4]|newBalance[4]|timestamp[4]|nonce[8]`) in the same APDU. Spring Boot verifies every signature with `SHA1withRSA` against `cards.public_key`, persists `wallet_transactions` (`V7`), and syncs `cards.wallet_balance`/`tx_counter`.

**Tech Stack:** JavaCard 3.0.4 Classic (JDK 8 + Ant + jCardSim 3.0.4), Java 17 / Spring Boot 3.3.5 / Flyway (PostgreSQL + H2), Next.js 15 / React / TypeScript / Tailwind.

**Spec:** `docs/superpowers/specs/2026-12-21-wallet-atomic-rsa-design.md`

## Global Constraints

- Applet compiles with JDK 8 (`source=1.7`, `target=1.7`), passes `ant cap` (`verify="true"`) & `ant test`, and `backend/libs/emobility-applet.jar` is rebuilt from `build/applet-classes`.
- Backend uses JDK 17 (`C:\Program Files\Java\jdk-17`) and Flyway `V7` runs cleanly on both PostgreSQL 17/18 and H2 (`MODE=PostgreSQL`).
- `walletBalance` and `txCounter` are preserved across `INS_UNBLOCK_PIN` and reset to `0` only on `INS_ISSUE_CARD`.
- Every `TOPUP` and `PAY_RENTAL` verifies the 128B RSA-1024 signature on the backend before committing DB state.
- Ponytail ultra trim: skip standalone `GET /api/.../transactions` list endpoints (no UI consumes them yet; top-up and return return the verified transaction/receipt directly, and `wallet_transactions` is stored in DB ready for the next On-Card Log increment).

---

### Task 1: JavaCard Applet E-Wallet, Atomic Transactions & RSA Signing (`EMobilityApplet.java`)

**Files:**
- Modify: `applet/src/com/emobility/applet/EMobilityApplet.java`
- Modify: `test/src/com/emobility/test/TestRunner.java` (or applet test suite)
- Rebuild: `build/emobility.cap`, `backend/libs/emobility-applet.jar`

**Interfaces:**
- Produces:
  - `INS_GET_BALANCE (0x40)` → `[walletBalance(4B) | txCounter(4B)]`
  - `INS_TOPUP (0x41)` input `[puk(8B) | amount(4B) | ts(4B) | nonce(8B)]` → `[txCounter(4B) | newBalance(4B) | rsaSig(128B)]`
  - `INS_RENT_VEHICLE (0x31)` enforces `walletBalance >= 10,000` else `SW_INSUFFICIENT_BALANCE (0x6988)`
  - `INS_RETURN_VEHICLE (0x33)` input `[returnTs(4B) | nonce(8B)]` → `[22B receipt | newBalance(4B) | txCounter(4B) | rsaSig(128B)]` (158B), or `0x6988` if `walletBalance < finalFee`

- [ ] **Step 1:** Implement wallet fields, `INS_GET_BALANCE`, `INS_TOPUP`, rent min-balance check, return atomic deduct + 41B canonical RSA signing in `EMobilityApplet.java`.
- [ ] **Step 2:** Update & expand jCardSim tests in `test/src/com/emobility/test/` covering top-up PUK/limit/RSA verify, rent `< 10,000` rejection, return `< finalFee` rejection (atomic unchanged state), return success + RSA verify, and `INS_UNBLOCK_PIN` balance preservation.
- [ ] **Step 3:** Run `ant cap test` (JDK 8) and repackage `backend/libs/emobility-applet.jar`.
- [ ] **Step 4:** Commit Task 1.

---

### Task 2: Flyway `V7` Migration, `WalletTransaction` Entity & `CardGatewayService`

**Files:**
- Create: `backend/src/main/resources/db/migration/V7__wallet_and_rsa_transactions.sql`
- Modify: `backend/src/main/java/com/xanhsm/entity/Card.java`
- Create: `backend/src/main/java/com/xanhsm/entity/WalletTransaction.java`
- Create: `backend/src/main/java/com/xanhsm/repository/WalletTransactionRepository.java`
- Modify: `backend/src/main/java/com/xanhsm/service/CardGatewayService.java`

**Interfaces:**
- Produces:
  - `Card#getWalletBalance()/setWalletBalance(long)`, `getTxCounter()/setTxCounter(long)`
  - `WalletTransaction` entity & `WalletTransactionRepository`
  - `CardGatewayService#getWalletBalance(side)`, `topUp(side, puk, amount, tsSec, nonce)`, `returnVehicle(side, returnTs, nonce)`, `verifyTransactionSignature(...)`, SW `0x6988`/`0x6989` handling.

- [ ] **Step 1:** Create `V7__wallet_and_rsa_transactions.sql`, update `Card.java`, create `WalletTransaction.java` & `WalletTransactionRepository.java`.
- [ ] **Step 2:** Update `CardGatewayService.java` with `getWalletBalance`, `topUp`, 12B/158B `returnVehicle`, and `verifyTransactionSignature`.
- [ ] **Step 3:** Compile backend (`mvn -f backend/pom.xml compile`).

---

### Task 3: Backend Top-Up, Rental Payment RSA Verification & Integration Tests

**Files:**
- Create: `backend/src/main/java/com/xanhsm/dto/TopUpRequest.java`
- Modify: `backend/src/main/java/com/xanhsm/controller/StaffController.java`
- Modify: `backend/src/main/java/com/xanhsm/service/StaffCardService.java`
- Modify: `backend/src/main/java/com/xanhsm/service/KioskService.java`
- Modify: `backend/src/main/java/com/xanhsm/service/CustomerAppService.java`
- Create: `backend/src/test/java/com/xanhsm/WalletRsaIntegrationTest.java`
- Modify: `backend/src/test/java/com/xanhsm/KioskIntegrationTest.java`
- Modify: `backend/src/test/java/com/xanhsm/StaffStationScopingAndCardLifecycleTest.java`

- [ ] **Step 1:** Add `TopUpRequest`, `POST /api/staff/topup`, `StaffCardService#topUp` (rejects `DELETED`, allows `LOCKED`, verifies RSA signature, saves `WalletTransaction`, syncs `Card`), and expose `walletBalance`/`txCounter` in `mapCard`.
- [ ] **Step 2:** Update `KioskService#returnVehicle` (shortfall error message when balance < fee, generate 8B nonce, verify RSA signature, persist `WalletTransaction`, include `newBalance`/`txCounter`/`rsaSignature`/`signatureVerified` in receipt) and `CustomerAppService` (`walletBalance` on cards + `totalWalletBalance` in stats).
- [ ] **Step 3:** Write `WalletRsaIntegrationTest` and update existing rental tests to top up before renting.
- [ ] **Step 4:** Run full backend test suite `mvn -f backend/pom.xml test` → ALL PASS, then commit Tasks 2–3.

---

### Task 4: Frontend UI (Staff Top-Up, Kiosk Balance & RSA Receipt, App Balance)

**Files:**
- Modify: `frontend/src/types/kiosk.ts`
- Modify: `frontend/src/components/admin/CardSupportPanel.tsx`
- Modify: `frontend/src/components/admin/CardListTable.tsx`
- Modify: `frontend/src/app/staff/page.tsx`
- Modify: `frontend/src/components/customer/MemberProfilePanel.tsx`
- Modify: `frontend/src/components/customer/RentalPanel.tsx`
- Modify: `frontend/src/components/mobile/HomeTab.tsx`
- Modify: `frontend/src/components/admin/TripsAndAuditPanel.tsx`

- [ ] **Step 1:** Update `types/kiosk.ts`.
- [ ] **Step 2:** Add Staff Top-Up UI in `CardSupportPanel.tsx` + `handleTopUp` in `staff/page.tsx` + balance column in `CardListTable.tsx`.
- [ ] **Step 3:** Add Kiosk wallet balance display, `< 10.000₫` rent warning, and RSA-verified receipt badge in `MemberProfilePanel.tsx` & `RentalPanel.tsx`; show `walletBalance` on `HomeTab.tsx` and `TOPUP` label in `TripsAndAuditPanel.tsx`.
- [ ] **Step 4:** Verify `tsc -p frontend/tsconfig.json --noEmit` and `npm --prefix frontend run build` → PASS, then commit Task 4.
