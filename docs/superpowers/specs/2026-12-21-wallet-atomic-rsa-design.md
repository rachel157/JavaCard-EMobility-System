# On-Card E-Wallet, Atomic Transactions & RSA Transaction Signing Design

**Date:** 2026-12-21  
**Status:** Draft (Pending User Approval)  
**Scope:** JavaCard Applet (`EMobilityApplet.java` + `emobility.cap` / `emobility-applet.jar`), Backend (Spring Boot + Flyway `V7` + PostgreSQL/H2), Frontend (Next.js — Kiosk `/`, Staff Portal `/staff`, Customer App `/app`, Admin Portal `/admin`)

---

## 1. Intent & Why

In the Xanh-SM E-Mobility Smart Card System, the JavaCard applet currently handles PIN/PUK auth, AES-128 Key Wrapping, encrypted personal info/avatar, RSA-1024 card challenge authentication, and on-chip rental fee calculation (`400 VND/min` with tier discounts). However:
- There is **no on-card e-wallet balance**, so rental fees are only calculated and displayed without being deducted from a prepaid balance.
- There is **no Staff top-up flow**, no minimum balance check at vehicle checkout, and no insufficient-balance protection at vehicle return.
- RSA-1024 is currently used only for card presence authentication (`INS_SIGN_CHALLENGE`), not for **digitally signing financial transactions** (top-up and rental payment) bound directly to an on-chip **Atomic Transaction**.

This feature delivers:
1. **On-Card E-Wallet (`walletBalance` + `txCounter`)** stored persistently in JavaCard EEPROM, acting as the single source of truth for card funds.
2. **Atomic Transactions (`JCSystem.beginTransaction()` / `commitTransaction()`)** ensuring balance mutations, `txCounter` increments, and rental state transitions succeed or fail together with zero partial writes.
3. **Hardware-Protected Top-Up** at the Staff Counter (`/staff`), requiring Admin PUK verification on the chip so rogue readers outside the backend cannot credit arbitrary funds.
4. **Minimum Rent Balance (`10,000 VND`)** enforced on-chip at checkout (`INS_RENT_VEHICLE`) and **Strict Prepaid Return** on-chip at return (`INS_RETURN_VEHICLE`): if `walletBalance < finalFee`, the chip rejects return (`SW_INSUFFICIENT_BALANCE = 0x6988`) leaving both balance and active rental untouched until the customer tops up at the Staff Counter.
5. **RSA-1024 Digital Signature on Every Financial Transaction**, computed inside the chip over a canonical transaction payload (including `cardUid`, `txType`, `txCounter`, `amount`, `newBalance`, `timestamp`, and 8-byte `serverNonce` for replay protection), verified by the backend against `cards.public_key`, and persisted in `wallet_transactions` for auditability and UI display.

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- **On-Card Wallet & Replay Protection**:
  - `walletBalance`: 4-byte unsigned 32-bit integer (`UInt32Util`, VND), max cap `100,000,000 VND` (`MAX_WALLET_BALANCE`), initialized to `0` on `INS_ISSUE_CARD` (and reset to `0` on card overwrite).
  - `txCounter`: 4-byte unsigned 32-bit integer, initialized to `0` on `INS_ISSUE_CARD`, incremented atomically on every `TOPUP` and `PAY_RENTAL`.
  - `MIN_RENT_BALANCE = 10,000 VND`: enforced inside `INS_RENT_VEHICLE`.
  - Custom ISO 7816-4 status word `SW_INSUFFICIENT_BALANCE = 0x6988` (used on both insufficient rent minimum and insufficient return payment) and `SW_WALLET_LIMIT_EXCEEDED = 0x6989` (if top-up would exceed `100,000,000 VND`).
- **Single-Round Signed APDU Transactions (Approach 1)**:
  - `INS_GET_BALANCE (0x40)`: returns `[walletBalance(4B) | txCounter(4B)]` (8 bytes). Allowed whenever card is issued (so both authenticated Kiosk customer and Staff counter can read balance without exposing private PII).
  - `INS_TOPUP (0x41)`: Staff-only. Input `[8B PUK | 4B amount | 4B timestamp | 8B serverNonce]` (24 bytes). Verifies `adminPuk`, checks `amount > 0` and `walletBalance + amount <= MAX_WALLET_BALANCE`, atomically updates `walletBalance` and `txCounter`, signs canonical 41-byte payload with `rsaKeyPair.getPrivate()` (`ALG_RSA_SHA_PKCS1`), returns `[txCounter(4B) | newBalance(4B) | rsaSignature(128B)]` (136 bytes).
  - `INS_RETURN_VEHICLE (0x33)`: Updated input `[4B returnTs | 8B serverNonce]` (12 bytes). Calculates `finalFee` on-chip; if `walletBalance < finalFee`, throws `SW_INSUFFICIENT_BALANCE (0x6988)` without touching EEPROM. Otherwise atomically deducts `walletBalance -= finalFee`, increments `txCounter`, clears rental state to `RENTAL_IDLE`, signs canonical 41-byte payload (`txType = 0x02`), and returns `[22B existing receipt | newBalance(4B) | txCounter(4B) | rsaSignature(128B)]` (158 bytes).
- **Backend RSA Verification & Persistence (`V7__wallet_and_rsa_transactions.sql`)**:
  - `cards.wallet_balance BIGINT NOT NULL DEFAULT 0` and `cards.tx_counter BIGINT NOT NULL DEFAULT 0` synced from chip.
  - New `wallet_transactions` table storing `card_uid`, `customer_id`, `station_id`, `actor_staff_id`, `rental_session_id` (nullable), `tx_type` (`TOPUP` / `PAY_RENTAL`), `tx_counter`, `amount`, `balance_before`, `balance_after`, `tx_timestamp`, `server_nonce_hex`, `rsa_signature_base64`, `signature_verified`, `created_at`.
  - Backend reconstructs the exact 41-byte canonical payload and verifies the 128-byte RSA signature with `SHA1withRSA` against `cards.public_key` before committing DB changes (rejects with `IllegalStateException` if signature verification fails).
- **UI across Kiosk, Staff, Mobile App & Admin**:
  - **Staff (`/staff`)**: Top-up card panel in `CardSupportPanel` (preset amounts `50.000₫`, `100.000₫`, `200.000₫`, `500.000₫` + custom input, PUK auto-fill / override, instant confirmation with RSA verified badge) + wallet balance column in `CardListTable`.
  - **Kiosk (`/`)**: Display live chip wallet balance (`MemberProfilePanel` / `RentalPanel`), show clear warning if balance < `10.000₫` when renting, show detailed shortfall message if return fails due to `SW_INSUFFICIENT_BALANCE` (showing fee, current balance, missing amount), and display **RSA-Verified Digital Receipt** badge + `txCounter` + signature snippet after return.
  - **Customer Mobile App (`/app`)**: Show synced `walletBalance` on `HomeTab` member card and `totalWalletBalance` in `stats` *(architect call: keep `/app` focused on balance display; detailed on-card/wallet history will be expanded in the On-Card Log increment)*.
  - **Admin (`/admin`)**: Include `TOPUP` / `PAY_RENTAL` audit labels in `TripsAndAuditPanel`.

### Non-Goals
- **On-Card 5-Transaction Circular Log (`EEPROM`)**: Planned as the next independent increment right after this feature (note: our `txType`, `amount`, `newBalance`, `timestamp`, `txCounter` layout is designed so the 5-slot EEPROM log plugs directly into the exact same `beginTransaction()` blocks later!).
- **Battery Swap & Eco-Points (`INS_SWAP_BATTERY`)**: Planned as a separate follow-up increment.
- **Customer self-top-up at Kiosk or online payment gateway (VNPay/MoMo)**: Top-up is strictly Staff-mediated at `/staff` per user requirement.
- **Negative balances / debt / post-paid billing**: Strictly prepaid; chip rejects insufficient balance.

### Anti-Goals
- **Allowing top-up without PUK on the chip**: `INS_TOPUP` MUST verify `adminPuk` inside `EMobilityApplet` so unauthorized APDU tools cannot mint money.
- **Unverified financial transactions in DB**: Every `TOPUP` and `PAY_RENTAL` must verify the chip's RSA-1024 signature against `cards.public_key` on the backend.
- **Breaking existing JavaCard 3.0.4 Classic `.cap` verification**: Applet code must compile cleanly with JDK 8 (`source=1.7`, `target=1.7`), pass `ant cap` (`verify="true"`), and keep `backend/libs/emobility-applet.jar` updated.
- **Breaking existing backend integration tests**: Existing rental tests (`KioskIntegrationTest`, `StaffStationScopingAndCardLifecycleTest`, etc.) must be updated to top up cards before renting so all tests prove the real prepaid wallet flow.

---

## 3. Approaches Considered

| Approach | Summary | Trade-offs | Decision |
|---|---|---|---|
| **1. On-chip Wallet + `txCounter` + PUK-guarded `INS_TOPUP` + Single-Round RSA-Signed APDU** | Balance & `txCounter` live on EEPROM; `INS_TOPUP` (0x41) and `INS_RETURN_VEHICLE` (0x33) run atomically and return a 128B RSA-1024 signature over a 41B canonical payload (with `serverNonce`) in the same APDU. | Requires updating `INS_RETURN_VEHICLE` payload (4B→12B) & response (22B→158B), rebuilding `emobility.cap` & `emobility-applet.jar`, and updating existing rental tests to top up first. Cryptographically airtight and ready for On-Card Log + Eco-Points. | **Selected by user** |
| **2. Two-Step APDU (Transaction + separate `INS_SIGN_CHALLENGE`)** | Keep 22B return response and call `INS_SIGN_CHALLENGE` separately. | Weak cryptographic binding (chip signs host-supplied bytes instead of its own post-transaction state); vulnerable to critique in thesis defense. | Rejected |
| **3. Backend-only auth for `INS_TOPUP` (no PUK on chip)** | Rely solely on Spring Security JWT for `/api/staff/topup`. | Vulnerable at smart card hardware layer (any external APDU reader could credit funds). | Rejected |

---

## 4. Technical Design

### 4.1 Canonical Signed Transaction Payload (41 Bytes)

Both `INS_TOPUP` (`txType = 0x01`) and `INS_RETURN_VEHICLE` (`txType = 0x02`) assemble the exact same 41-byte canonical buffer inside the chip's transient RAM (`sigScratch`, 48 bytes `CLEAR_ON_DESELECT`) and sign it with `rsaSigner` (`Signature.ALG_RSA_SHA_PKCS1` — verified on backend with `SHA1withRSA`, matching existing `INS_SIGN_CHALLENGE` due to jCardSim 3.0.4):

| Offset | Length | Field | Encoding |
|---|---|---|---|
| `0` | `16` | `cardUid` | 16 raw bytes from chip EEPROM |
| `16` | `1` | `txType` | `0x01` = `TOPUP`, `0x02` = `PAY_RENTAL` |
| `17` | `4` | `txCounter` | Big-endian unsigned 32-bit (post-increment value) |
| `21` | `4` | `amount` | Big-endian unsigned 32-bit (`topupAmount` or `finalFee`, VND) |
| `25` | `4` | `newBalance` | Big-endian unsigned 32-bit (post-transaction balance, VND) |
| `29` | `4` | `timestamp` | Big-endian unsigned 32-bit Unix epoch seconds |
| `33` | `8` | `serverNonce` | 8 random bytes supplied by backend in request APDU |

- **Total signed payload:** 41 bytes.
- **RSA-1024 signature output:** 128 bytes.
- **Replay protection:** Combining monotonic on-chip `txCounter` with fresh 8-byte `serverNonce` guarantees every signature is unique and bound to that exact server request and card sequence number.

### 4.2 JavaCard Applet Specification (`EMobilityApplet.java`)

#### New Constants
- `INS_GET_BALANCE = (byte) 0x40`
- `INS_TOPUP = (byte) 0x41`
- `TX_TYPE_TOPUP = (byte) 0x01`
- `TX_TYPE_PAY_RENTAL = (byte) 0x02`
- `MIN_RENT_BALANCE = 10000` (4-byte constant `0x00002710`)
- `MAX_WALLET_BALANCE = 100000000` (`0x05F5E100`, 100,000,000 VND)
- `NONCE_LEN = (short) 8`
- `SW_INSUFFICIENT_BALANCE = (short) 0x6988`
- `SW_WALLET_LIMIT_EXCEEDED = (short) 0x6989`

#### New EEPROM / Transient Fields
- `private final byte[] walletBalance;` — 4B EEPROM (`UInt32Util`), reset to `0` in `INS_ISSUE_CARD`.
- `private final byte[] txCounter;` — 4B EEPROM (`UInt32Util`), reset to `0` in `INS_ISSUE_CARD`.
- `private final byte[] txSignBuf;` — 48B transient RAM (`CLEAR_ON_DESELECT`) for building the 41B canonical payload.
- Note: Keep `walletBalance` and `txCounter` **unchanged** on `INS_UNBLOCK_PIN` (admin unblocking a forgotten PIN must NOT wipe the customer's money!). Only `INS_ISSUE_CARD` (new card / overwrite to new customer) resets them to `0`.

#### Command Specifications
1. **`INS_GET_BALANCE (0x40)`**:
   - Precondition: `isIssued` must be `true` (else `SW_CONDITIONS_NOT_SATISFIED`).
   - Response (8B): `[walletBalance(4B) | txCounter(4B)]`.
2. **`INS_TOPUP (0x41)`**:
   - Precondition: `isIssued` must be `true`.
   - Input (24B): `[puk(8B) | amount(4B) | timestamp(4B) | serverNonce(8B)]`.
   - Validation:
     - Verify `adminPuk.check(buf, pukOff, PUK_LEN)` (if locked → `SW_PIN_LOCKED`; if wrong → `0x63C0 | rem`).
     - `amount` must be `> 0` (else `SW_WRONG_DATA`).
     - Compute `newBalance = walletBalance + amount` into RAM; check overflow (`carry != 0`) or `newBalance > MAX_WALLET_BALANCE` → throw `SW_WALLET_LIMIT_EXCEEDED (0x6989)`.
     - Compute `nextTxCounter = txCounter + 1` into RAM.
   - Atomic Transaction:
     ```java
     JCSystem.beginTransaction();
     UInt32Util.copy(newBal, 0, walletBalance, 0);
     UInt32Util.copy(nextCounter, 0, txCounter, 0);
     JCSystem.commitTransaction();
     ```
   - Sign 41B canonical payload (`txType = TX_TYPE_TOPUP`) into `buf[8..135]`, write `[txCounter(4B) | walletBalance(4B)]` into `buf[0..7]`, send 136 bytes.
3. **`INS_RENT_VEHICLE (0x31)`** (enhanced):
   - After PIN & `RENTAL_IDLE` checks, verify `walletBalance >= MIN_RENT_BALANCE (10,000 VND)`. If `< 10,000`, throw `SW_INSUFFICIENT_BALANCE (0x6988)`.
4. **`INS_RETURN_VEHICLE (0x33)`** (enhanced):
   - Input (12B): `[returnTs(4B) | serverNonce(8B)]` (backwards-check: reject if `lc != 12`).
   - Compute `durationSec`, `billedMinutes`, `grossFee`, `discountAmount`, `finalFee` as before.
   - Check `UInt32Util.compare(walletBalance, 0, finalFee, 0) < 0`: if insufficient, throw `SW_INSUFFICIENT_BALANCE (0x6988)` immediately (no EEPROM writes!).
   - Compute `newBalance = walletBalance - finalFee` and `nextTxCounter = txCounter + 1` in RAM.
   - Atomic Transaction:
     ```java
     JCSystem.beginTransaction();
     UInt32Util.copy(newBalance, 0, walletBalance, 0);
     UInt32Util.copy(nextTxCounter, 0, txCounter, 0);
     rentalStatus = RENTAL_IDLE;
     UInt32Util.setZero(checkoutTs, (short) 0);
     vehicleIdLen = (short) 0;
     batterySerialLen = (short) 0;
     JCSystem.commitTransaction();
     ```
   - Build 41B canonical payload (`txType = TX_TYPE_PAY_RENTAL`, `amount = finalFee`, `newBalance`, `returnTs`, `serverNonce`) and sign with `rsaSigner`.
   - Response (158B): `[durationSec(4) | billedMin(4) | tier(1) | discountPct(1) | grossFee(4) | discountAmt(4) | finalFee(4) | newBalance(4) | txCounter(4) | rsaSignature(128)]`.

#### Packaging Applet Artifacts
- Run `ant cap` & `ant test` (JDK 8) to compile `build/applet-classes`, verify `build/emobility.cap`, and pass all jCardSim applet tests.
- Repackage `backend/libs/emobility-applet.jar` from `build/applet-classes` (`jar cf backend/libs/emobility-applet.jar -C build/applet-classes .`) so Maven & Docker builds use the updated applet classes.

### 4.3 Database Migration (`V7__wallet_and_rsa_transactions.sql`)

Compatible with PostgreSQL 17/18 and H2 (`MODE=PostgreSQL`):
1. `ALTER TABLE cards ADD COLUMN wallet_balance BIGINT NOT NULL DEFAULT 0;`
2. `ALTER TABLE cards ADD COLUMN tx_counter BIGINT NOT NULL DEFAULT 0;`
3. Create `wallet_transactions`:
   ```sql
   CREATE TABLE wallet_transactions (
       id BIGSERIAL PRIMARY KEY,
       card_uid VARCHAR(32) NOT NULL REFERENCES cards(card_uid),
       customer_id BIGINT NOT NULL REFERENCES customers(id),
       station_id BIGINT NULL REFERENCES stations(id),
       actor_staff_id BIGINT NULL REFERENCES staff_accounts(id),
       rental_session_id BIGINT NULL REFERENCES rental_sessions(id),
       tx_type VARCHAR(20) NOT NULL,
       tx_counter BIGINT NOT NULL,
       amount INTEGER NOT NULL,
       balance_before BIGINT NOT NULL,
       balance_after BIGINT NOT NULL,
       tx_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
       server_nonce_hex VARCHAR(32) NOT NULL,
       rsa_signature_base64 TEXT NOT NULL,
       signature_verified BOOLEAN NOT NULL DEFAULT FALSE,
       created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
   );
   CREATE INDEX idx_wallet_tx_card_uid ON wallet_transactions(card_uid, created_at DESC);
   CREATE INDEX idx_wallet_tx_customer_id ON wallet_transactions(customer_id, created_at DESC);
   ```

### 4.4 Backend Services & APIs

1. **`CardGatewayService`**:
   - Add `getWalletBalance(String side)` → calls `INS_GET_BALANCE (0x40)` → returns `{ balance, txCounter }`.
   - Include `walletBalance` and `txCounter` in `getCardStatus(String side)` whenever `isIssued == true`.
   - Add `topUp(String side, String puk, long amount, long timestampSec, byte[] serverNonce)` → calls `INS_TOPUP (0x41)` → parses `{ txCounter, newBalance, signatureBase64, signatureBytes }`.
   - Update `returnVehicle(String side, long returnTs, byte[] serverNonce)` → calls `INS_RETURN_VEHICLE (0x33)` with 12B payload → parses 158B response returning existing receipt fields + `newBalance`, `txCounter`, `signatureBase64`, `signatureBytes`.
   - Add `verifyTransactionSignature(String expectedPublicKeyBase64, String cardUid, byte txType, long txCounter, long amount, long newBalance, long timestampSec, byte[] serverNonce, byte[] signatureBytes)` → builds exact 41B canonical payload and verifies with `SHA1withRSA` against `expectedPublicKeyBase64`.
   - Map `0x6988` (`SW_INSUFFICIENT_BALANCE`) and `0x6989` (`SW_WALLET_LIMIT_EXCEEDED`) in `checkSw(...)` to clear, user-friendly Vietnamese `IllegalStateException` messages.
2. **`StaffController` & `StaffCardService`**:
   - New endpoint `POST /api/staff/topup` (`TopUpRequest(Long amount, String puk)`):
     - Requires connected issued card on `admin` side, verifies station scoping (`assertCardInStaffScope`), rejects `DELETED` cards (allows `LOCKED` cards *(architect call)* — consistent with `unblockPin`, `updateTier`, and `returnVehicle` so a card locked mid-trip with insufficient balance can still be topped up to complete return), validates `amount` (`1,000 <= amount <= 50,000,000` VND, multiple of `1,000` VND).
     - Resolves PUK (explicit `req.puk()` or decrypted `card.getPukCode()` if blank).
     - Generates 8-byte `serverNonce` (`SecureRandom`), calls `cardGateway.topUp(...)`, verifies RSA signature against `card.getPublicKey()`.
     - Updates `card.walletBalance` & `card.txCounter`, inserts `WalletTransaction` (`txType = "TOPUP"`, `signatureVerified = true`), writes `TOPUP` audit log, returns `{ transaction, state, admin }`.
   - Expose `walletBalance` and `txCounter` in `StaffCardService#mapCard`.
   - `GET /api/staff/cards/{cardUid}/transactions` → lists recent `wallet_transactions` for that card (station-scoped).
3. **`KioskService` (`POST /api/rental/return` & `POST /api/rental/rent`)**:
   - In `rentVehicle`: if chip throws `SW_INSUFFICIENT_BALANCE`, return HTTP `400` with clear message (`"Số dư ví trên thẻ không đủ mức tối thiểu 10.000₫ để nhận xe. Vui lòng nạp thêm tiền tại Quầy Nhân viên."`).
   - In `returnVehicle`:
     - Before calling chip (or on `SW_INSUFFICIENT_BALANCE`), if balance < estimated `finalFee`, return a clear message stating exact fee, current balance, and shortfall (`"Số dư ví không đủ để thanh toán cước (Cước: X₫, Số dư: Y₫, Còn thiếu: Z₫). Vui lòng sang Quầy Nhân viên nạp thêm tiền rồi quẹt trả xe lại."`).
     - Generate 8-byte `serverNonce`, call `cardGateway.returnVehicle(side, returnTs, serverNonce)`, verify RSA signature against `card.getPublicKey()`.
     - Update `card.walletBalance` & `card.txCounter`, insert `WalletTransaction` (`txType = "PAY_RENTAL"`, linked to `rentalSession.id`, `signatureVerified = true`), include `newBalance`, `txCounter`, `rsaSignature`, `signatureVerified` in receipt response!
   - Expose `GET /api/wallet/transactions` (or include last 10 transactions in Kiosk `buildState` when authenticated) so Kiosk can display recent signed transactions.
4. **`CustomerAppService` (`GET /api/customer/me`)**:
   - Include `walletBalance` on each card in `cards[]` and `totalWalletBalance` in `stats`.

### 4.5 Frontend UI Changes

1. **Types (`frontend/src/types/kiosk.ts`)**:
   - Add `walletBalance?: number`, `txCounter?: number` to `CardStatus`, `IssuedCardRecord`, `CustomerAppCard`.
   - Add `newBalance?: number`, `txCounter?: number`, `rsaSignature?: string`, `signatureVerified?: boolean` to `RentalReceipt`.
   - Add `WalletTransactionItem` interface.
2. **Staff Counter (`/staff` — `CardSupportPanel.tsx` & `CardListTable.tsx`)**:
   - Add **"Nạp tiền vào ví thẻ"** card inside `CardSupportPanel`:
     - Displays current on-chip balance (`walletBalance`) and `txCounter`.
     - Quick-select buttons (`50.000₫`, `100.000₫`, `200.000₫`, `500.000₫`) + custom VND input.
     - Optional PUK input (auto-fills from DB/quick-fill just like Unblock/Tier).
     - On success, displays confirmation banner with new balance, `txCounter`, and **"Đã xác thực chữ ký số RSA-1024"** badge.
   - Show formatted `walletBalance` in `CardListTable`.
3. **Customer Kiosk (`/` — `MemberProfilePanel.tsx` & `RentalPanel.tsx`)**:
   - Display prominent **Số dư ví trên thẻ** badge in `MemberProfilePanel` and `RentalPanel`.
   - In `RentalPanel`:
     - Show notice if `walletBalance < 10_000` ("Cần tối thiểu 10.000₫ trong ví để nhận xe — vui lòng nạp tại Quầy Nhân viên").
     - On return receipt modal/card, show **Số dư sau thanh toán**, **Mã giao dịch (`#txCounter`)**, and **"Chữ ký số RSA-1024 hợp lệ"** verification pill with truncated signature preview.
4. **Customer Mobile App (`/app` — `HomeTab.tsx`)**:
   - Show synced `walletBalance` on the digital member card.
5. **Admin (`/admin` — `TripsAndAuditPanel.tsx`)**:
   - Add Vietnamese label for `TOPUP` ("Nạp tiền ví thẻ").

### 4.6 Verification Strategy
- **Applet tests (`ant cap && ant test`)**:
  - Verify `INS_GET_BALANCE` starts at `0`.
  - Verify `INS_TOPUP` rejects wrong PUK, rejects `0` amount, rejects overflow > `100,000,000`, succeeds with valid PUK, increments `txCounter`, and produces a valid `SHA1withRSA` signature over the 41B canonical payload.
  - Verify `INS_RENT_VEHICLE` rejects when balance `< 10,000`, succeeds when balance `>= 10,000`.
  - Verify `INS_RETURN_VEHICLE` rejects with `0x6988` when `balance < finalFee` (preserving `rentalStatus == ACTIVE` and unchanged balance), and succeeds after top-up, atomically deducting `finalFee`, resetting rental to `IDLE`, incrementing `txCounter`, and returning a valid RSA-1024 signature.
  - Verify `INS_UNBLOCK_PIN` preserves `walletBalance` and `txCounter`.
- **Backend tests (`mvn -f backend/pom.xml test`)**:
  - New `WalletRsaIntegrationTest`: tests `POST /api/staff/topup`, station scoping on top-up, rent blocked below `10,000`, return blocked when balance < fee (with shortfall message), return succeeding after top-up with `wallet_transactions` row (`signatureVerified = true`), and tampered signature rejection.
  - Update existing rental tests (`KioskIntegrationTest`, `StaffStationScopingAndCardLifecycleTest`, `StaffAdminIntegrationTest`) to top up before renting.
- **Frontend**: `tsc -p frontend/tsconfig.json --noEmit` & `npm --prefix frontend run build`.

---

## 5. What's Left to the Builder
- Exact helper method organization inside `EMobilityApplet.java` (keeping all `UInt32Util` arithmetic safe against 16-bit signed `short` sign-extension in JavaCard 3.0.4).
- Exact UI layout/spacing of the Top-Up card in `CardSupportPanel.tsx` and RSA Receipt badge in `RentalPanel.tsx` matching the existing Xanh-SM teal (`#00B5AD`) design system.
