# JavaCard E-Mobility System Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a completely standalone JavaCard 3.0.4 E-Mobility Smart Card system (on-card Applet + offline Web Kiosk on JDK 8 + automated jCardSim test suite + verified `.cap` package) demonstrating all 8 required security and e-mobility features.

**Architecture:** Three-tier offline stack inside `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`: (1) `EMobilityApplet` in pure JavaCard 3.0.4 Classic (`byte`/`short`, AES-128 Key Wrapping, AES-128-CBC+PKCS#7 profile/chunked avatar, RSA-1024 `ALG_RSA_SHA_PKCS1` receipts, 32-bit unsigned wallet/rental arithmetic, `JCSystem` Atomic Transactions with defensive jCardSim rollback snapshots, 5-slot EEPROM ring log); (2) JDK 8 Kiosk backend using built-in `HttpServer`, `CardTransport` (`JCardSimTransport` + `PcscCardTransport`), `EMobilityCardClient`, and JSON `StationStore`; (3) offline HTML5/CSS3/Vanilla JS Kiosk frontend with Customer Mode, Admin Mode, and Live APDU/Crypto Inspector.

**Tech Stack:** JDK 8 (`C:\jdk1.8.0`), Apache Ant 1.10.14, Oracle Java Card SDK 3.0.4 (`D:\JavaCard\oracle_javacard_sdks\jc304_kit`), `jcardsim-3.0.4.jar`, `ant-javacard.jar`, `javax.smartcardio`, `com.sun.net.httpserver.HttpServer`, HTML5/CSS3/Vanilla JS.

**Spec:** [2026-11-25-javacard-emobility-design.md](file:///D:/bai_thuc_hanh_smart_card/JavaCard-EMobility-System/docs/superpowers/specs/2026-11-25-javacard-emobility-design.md) · **Incremental Rental Core Spec (04/12/2026):** [2026-12-04-rental-core-design.md](file:///D:/bai_thuc_hanh_smart_card/JavaCard-EMobility-System/docs/superpowers/specs/2026-12-04-rental-core-design.md)

## Global Constraints

- Completely isolated in `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`; never read, modify, or reference files inside `D:\bai_thuc_hanh_smart_card\bai_tap_1`.
- SDK paths configured via `local.properties` defaulting to `D:/JavaCard/oracle_javacard_sdks/jc304_kit`, `D:/JavaCard/lib/jcardsim-3.0.4.jar`, `D:/JavaCard/lib/ant-javacard.jar`.
- All code under `applet/src/` must compile cleanly with `-source 1.7 -target 1.7` against `jc304_kit/lib/api_classic.jar` and pass `ant-javacard` off-card verification (`verify="true"`) producing `build/emobility.cap`: **zero `int`, `long`, `float`, `String`, or `java.util.*` inside `applet/src/`**.
- Cryptographic primitives pinned to `jcardsim-3.0.4.jar` + `jc304_kit`: `Cipher.ALG_AES_BLOCK_128_CBC_NOPAD` (with on-card PKCS#7), `MessageDigest.ALG_SHA_256`, `KeyPair.ALG_RSA_CRT` (`LENGTH_RSA_1024`), `Signature.ALG_RSA_SHA_PKCS1` (verified via Java SE `SHA1withRSA`), `RandomData.ALG_SECURE_RANDOM`.
- Short APDU only (`CLA = 0x80`, `Lc <= 255`, `Le <= 255`); never rely on Extended Length APDU.
- Atomic mutations wrap `JCSystem.beginTransaction()` / `commitTransaction()` / `abortTransaction()` AND maintain a transient pre-mutation snapshot restored on abort so rollback works identically in `jCardSim 3.0.4` and real hardware.
- Web Kiosk must run 100% offline with zero external npm packages, CDN links, or external JARs beyond `jcardsim-3.0.4.jar` and JDK 8 standard library.

## Review Focus

1. **UTF-8 multi-byte Vietnamese profile fields (`fullName` > 64 UTF-8 bytes while Java `String.length() <= 64`):** Client and Applet must validate UTF-8 byte lengths (`id<=20`, `name<=64`, `dob<=12`, `cccd<=20`) and reject cleanly (`0x6A84` / HTTP 400) rather than truncating mid-codepoint. (Pinned in Task 3 & Task 5)
2. **Avatar plaintext whose size is an exact multiple of 16 bytes or 192 bytes (e.g., 192B, 384B):** PKCS#7 padding adds a full 16-byte block (`0x10 × 16`), so the final chunk expands from 192B plaintext to 208B ciphertext; chunk encryption/decryption and buffer sizing (`8192B` max ciphertext → `<= 8176B` max plaintext) must handle exact block/chunk boundaries without throwing `ArrayIndexOutOfBoundsException`. (Pinned in Task 3)
3. **Failed `CHANGE_PIN` (wrong old PIN) and post-`UNBLOCK_PUK` session integrity:** Wrong old PIN in `CHANGE_PIN` must decrement PIN tries, lock on 3rd strike (`0x6983`), and leave `wrappedMkByPin` intact; after `UNBLOCK_PUK`, the old PIN must fail while the new PIN unwraps the original MK and decrypts pre-existing profile and avatar identically. (Pinned in Task 2 & Task 3)
4. **32-bit unsigned rental duration & fee edge cases (`duration = 0s`, `duration = 86,400s` > `65,535s` unsigned short max, wallet near `50,000,000 VND` cap):** `UInt32Util` must perform full 32-bit division by `900` (not cast to `short`) and reject balance overflow (`> 50,000,000`) cleanly (`0x6A84`). (Pinned in Task 1 & Task 4)
5. **Simulator reset / unknown card UID vs `station-store.json`:** Switching cards or restarting jCardSim generates a new `cardUid`; `StationStore` must upsert Public Keys by `cardUid`, reset/release fleet items on demand, and fail RSA verification cleanly with a descriptive error (`UNREGISTERED_CARD`) if a card's Public Key is missing. (Pinned in Task 5 & Task 6)

---

## File Map & Responsibilities

- `local.properties`, `build.xml`, `.gitignore`, `.vscode/settings.json`, `bin/*.ps1` — standalone build, CAP verification, automated test runner, Kiosk launcher.
- `applet/src/com/emobility/applet/ApduConstants.java` — single source of truth for AID, CLA, INS, SW, tier/tx constants, buffer limits.
- `applet/src/com/emobility/applet/UInt32Util.java` — pure `byte`/`short` 32-bit unsigned big-endian arithmetic (`compare`, `add`, `sub`, `mulSmall`, `divSmall`, `ceilDivSmall`, `setFromShort`, `isZero`).
- `applet/src/com/emobility/applet/TransactionLog.java` — 5-slot × 13B EEPROM ring buffer + monotonic `txSeq` + transient rollback snapshot.
- `applet/src/com/emobility/applet/CryptoManager.java` — SHA-256 KEK derivation, AES-128 Key Wrapping (PIN & PUK), transient MK lifecycle, AES-128-CBC + PKCS#7 helpers, RSA-1024 CRT keypair & `ALG_RSA_SHA_PKCS1` signing.
- `applet/src/com/emobility/applet/EMobilityApplet.java` — JavaCard Applet implementing all 23 short APDU commands, access-control matrix, encrypted profile/avatar, rental/battery/Eco-Points/wallet state machine, Atomic Transaction + rollback snapshot.
- `kiosk/src/com/emobility/kiosk/transport/{CardTransport,JCardSimTransport,PcscCardTransport}.java` — pluggable simulator & real PC/SC smart card transport layer.
- `kiosk/src/com/emobility/kiosk/client/{ApduTrace,EMobilityCardClient}.java` — host APDU codec, avatar chunking, RSA-1024 receipt verification, sample portrait generator, APDU trace ring buffer.
- `kiosk/src/com/emobility/kiosk/api/MiniJson.java` — zero-dependency JSON parser & serializer for JDK 8.
- `kiosk/src/com/emobility/kiosk/store/StationStore.java` — thread-safe `data/station-store.json` persistence for issued card Public Keys, simulated e-bike fleet, and battery cabinet.
- `kiosk/src/com/emobility/kiosk/api/KioskApiHandler.java` & `KioskServerMain.java` — JDK 8 `HttpServer` serving REST `/api/*` endpoints and static `kiosk/web/` assets.
- `kiosk/web/{index.html,styles.css,app.js}` — offline touchscreen Web Kiosk UI (Customer Mode, Admin Mode, Canvas JPEG compressor, Live APDU & Crypto Inspector).
- `test/src/com/emobility/test/{TestContext,TestRunner}.java` & `suites/*.java` — automated headless test suites covering every layer.
- `README.md` — setup, build, test, and class demo guide in Vietnamese.

---

### Task 1: Project Scaffold, Ant Build, `ApduConstants`, `UInt32Util` & `TransactionLog`

**Files:**
- Create: `.gitignore`, `local.properties`, `build.xml`, `.vscode/settings.json`, `bin/build_cap.ps1`, `bin/run_tests.ps1`, `bin/start_kiosk.ps1`
- Create: `applet/src/com/emobility/applet/ApduConstants.java`
- Create: `applet/src/com/emobility/applet/UInt32Util.java`
- Create: `applet/src/com/emobility/applet/TransactionLog.java`
- Create: `test/src/com/emobility/test/TestContext.java`
- Create: `test/src/com/emobility/test/TestRunner.java`
- Create: `test/src/com/emobility/test/suites/FoundationTest.java`

**Interfaces:**
- Consumes: none (first task).
- Produces:
  - `ApduConstants`: all `CLA = (byte) 0x80`, `INS_*` (`0x01..0x42`), `SW_*` (`0x6A90`, `0x6A91`, `0x6A92`, `0x6F01`, `0x6982`, `0x6983`, `0x6985`, `0x6A84`), `TIER_STANDARD=0`, `TIER_MONTHLY=1`, `TIER_VIP=2`, `TX_TOP_UP=1`, `TX_RENTAL_PAY=2`, `TX_BATTERY_SWAP=3`, `TX_REDEEM_POINTS=4`, `AUTH_USER_PIN=0x01`, `AUTH_ADMIN_PUK=0x02`, `AUTH_MK_UNLOCKED=0x04`, `AVATAR_MAX_CIPHER_LEN = (short) 8192`, `AVATAR_CHUNK_SIZE = (short) 192`, `MAX_BALANCE_BYTES = {0x02, (byte) 0xFA, (byte) 0xF0, (byte) 0x80}` (`50,000,000`), `MIN_RENT_BALANCE_BYTES = {0x00, 0x00, 0x27, 0x10}` (`10,000`), `RATE_PER_BLOCK_VND = (short) 5000`, `BLOCK_SECONDS = (short) 900`, `ECO_SOC_THRESHOLD = (byte) 15`, `ECO_POINTS_PER_SWAP = (short) 10`, `VND_PER_ECO_POINT = (short) 1000`.
  - `UInt32Util` (pure `byte`/`short`, zero `int`):
    - `static void zero(byte[] buf, short off)`
    - `static void copy(byte[] src, short sOff, byte[] dst, short dOff)`
    - `static void setShort(byte[] buf, short off, short unsignedVal)`
    - `static boolean isZero(byte[] buf, short off)`
    - `static byte compare(byte[] a, short aOff, byte[] b, short bOff)` (`-1`, `0`, `1`)
    - `static boolean add(byte[] a, short aOff, byte[] b, short bOff, byte[] out, short oOff)` (returns `false` on 32-bit overflow)
    - `static boolean sub(byte[] a, short aOff, byte[] b, short bOff, byte[] out, short oOff)` (returns `false` on underflow `a < b`)
    - `static boolean mulShort(byte[] a, short aOff, short factor, byte[] out, short oOff)` (`factor >= 0`, returns `false` on overflow)
    - `static short divShort(byte[] a, short aOff, short divisor, byte[] qOut, short qOff)` (`divisor > 0`, writes 32-bit quotient to `qOut`, returns remainder `0..divisor-1`)
    - `static void ceilDivShort(byte[] a, short aOff, short divisor, byte[] qOut, short qOff)` (minimum 1 if `a == 0` handled by caller or separate helper)
  - `TransactionLog`:
    - `TransactionLog()` (allocates 5×13B EEPROM array, `txSeq[4]`, `head`, `count`, and transient snapshot buffer)
    - `void saveSnapshot()` / `void restoreSnapshot()`
    - `void append(byte txType, byte[] amt4, short amtOff, byte[] bal4, short balOff, byte[] ts4, short tsOff)`
    - `void getTxSeq(byte[] dst, short off)`
    - `void nextTxSeq(byte[] dst, short off)` (increments `txSeq` in place & copies)
    - `short writeLogsNewestFirst(byte[] dst, short off)` (writes `[1B count][4B txSeq][count * 13B newest-first]`, returns total bytes written)
  - `TestContext` & `TestRunner`: assertion helpers (`assertEquals`, `assertArrayEquals`, `assertTrue`, `assertSw`), suite runner writing `build/reports/test-report.txt` and exiting non-zero on any failure.

- [ ] **Step 1: Initialize git repo and scaffold build/config files**

Initialize git (`git init`) inside `D:\bai_thuc_hanh_smart_card\JavaCard-EMobility-System`, commit the existing design spec & plan, and create `.gitignore` (ignoring `build/`, `data/station-store.json`, `*.class`), `local.properties` (pointing to `D:/JavaCard/oracle_javacard_sdks/jc304_kit`, `D:/JavaCard/lib/jcardsim-3.0.4.jar`, `D:/JavaCard/lib/ant-javacard.jar`), `build.xml` with targets `clean`, `init`, `compile-applet` (`source="1.7" target="1.7"` against `jc304_kit/lib/api_classic.jar`), `cap` (`ant-javacard`, package `com.emobility.applet`, AID `45:4D:4F:42:00:01`, applet `EMobilityApplet` AID `45:4D:4F:42:00:01:01`, `verify="true"`, output `build/emobility.cap`), `compile-kiosk` (`source="1.8" target="1.8"`), `compile-test`, `test`, `run-kiosk`, `all`, plus `.vscode/settings.json` and `bin/{build_cap,run_tests,start_kiosk}.ps1`.

- [ ] **Step 2: Write failing `FoundationTest` covering `UInt32Util` (including 24h rental & 50M VND edge cases) and `TransactionLog` (ring buffer + rollback)**

Create `test/src/com/emobility/test/TestContext.java`, `TestRunner.java`, and `suites/FoundationTest.java` asserting:
- `UInt32Util.add`: `49,990,000 + 10,000 = 50,000,000`; `0xFFFFFFFF + 1` returns `false` (overflow).
- `UInt32Util.sub`: `50,000,000 - 15,000 = 49,985,000`; `10,000 - 10,001` returns `false` (underflow).
- `UInt32Util.divShort` + `mulShort` for **Review Focus #4**: `duration = 86,400s` (24 hours, > 65,535 short max) `/ 900 = 96` blocks, `96 * 5,000 = 480,000 VND`; `480,000 * 60 / 100 = 288,000 VND` (VIP 40% off); `duration = 901s` → `ceilDivShort = 2` blocks = `10,000 VND`.
- `TransactionLog`: instantiate `new CardSimulator()` first (so `JCSystem.makeTransientByteArray` has an active jCardSim runtime), then append 7 entries (`amt = 1000..7000`), verify `writeLogsNewestFirst` yields `count = 5`, `txSeq = 7`, entries in order `[7000, 6000, 5000, 4000, 3000]`.
- `TransactionLog` rollback snapshot: `saveSnapshot()`, `append(...)`, `restoreSnapshot()` → `count`, `head`, `txSeq`, and entries match pre-snapshot byte-for-byte.

- [ ] **Step 3: Run `ant test` to verify it fails (classes missing)**

Run: `ant test`
Expected: FAIL during compilation because `ApduConstants`, `UInt32Util`, and `TransactionLog` do not exist yet.

- [ ] **Step 4: Implement `ApduConstants`, `UInt32Util`, and `TransactionLog`**

Implement strictly using JavaCard Classic `byte` and `short` types (`javacard.framework.Util`, `JCSystem.makeTransientByteArray`) with zero `int` declarations or literals requiring 32-bit JVM `int` ops in `applet/src/com/emobility/applet/`.
- For `UInt32Util.divShort(byte[] a, short aOff, short divisor, byte[] qOut, short qOff)`: perform bit-by-bit or byte-by-byte long division using `short` accumulator (`rem` stays `< divisor`; note `divisor <= 900`, so `rem * 256` can exceed `32767`! Use **bit-by-bit binary long division** across the 32 bits of `a`: `rem = (short)((rem << 1) | bit)` keeps `rem < 2 * divisor <= 2000`, guaranteed safe inside signed 16-bit `short` for any `divisor <= 16383`!).
- For `UInt32Util.mulShort(byte[] a, short aOff, short factor, byte[] out, short oOff)`: use **shift-and-add** across the 15 bits of `factor` calling `add` (or nibble-by-nibble), guaranteeing zero 16-bit signed overflow for any `factor <= 32767` and exact overflow detection!

- [ ] **Step 5: Run `ant test` to verify `FoundationTest` passes**

Run: `ant test`
Expected: PASS — all `FoundationTest` assertions pass (0 failures) and `compile-applet` succeeds against `jc304_kit/lib/api_classic.jar`.

- [ ] **Step 6: Commit**

```bash
git add .gitignore local.properties build.xml .vscode bin applet test docs
git commit -m "feat: scaffold project, build pipeline, UInt32Util, and TransactionLog"
```

---

### Task 2: On-Card Crypto, PIN/PUK Auth, AES-128 Key Wrapping & RSA-1024 Core (`CryptoManager` + `EMobilityApplet`)

**Files:**
- Create: `applet/src/com/emobility/applet/CryptoManager.java`
- Create: `applet/src/com/emobility/applet/EMobilityApplet.java`
- Create: `test/src/com/emobility/test/suites/AuthKeyWrapTest.java`
- Modify: `test/src/com/emobility/test/TestRunner.java` (register `AuthKeyWrapTest`)

**Interfaces:**
- Consumes: `ApduConstants`, `UInt32Util`, `TransactionLog` from Task 1.
- Produces:
  - `CryptoManager`:
    - `void initNewKeys(byte[] pinBuf, short pinOff, short pinLen, byte[] pukBuf, short pukOff, short pukLen)` (generates random 16B `MK`, `pinSalt`, `pinIv`, `pukSalt`, `pukIv`, wraps `MK` into `wrappedMkByPin` & `wrappedMkByPuk`, generates RSA-1024 CRT keypair, wipes `MK` from temp RAM)
    - `void unwrapWithPin(byte[] pinBuf, short pinOff, short pinLen)` (loads `MK` into `transientMk`)
    - `void unwrapWithPuk(byte[] pukBuf, short pukOff, short pukLen)` (loads `MK` into `transientMk`)
    - `void rewrapPinWithTransientMk(byte[] newPinBuf, short off, short len)` (fresh `pinSalt` + `pinIv`, updates `wrappedMkByPin` atomically; never touches profile/avatar)
    - `boolean isMkUnlocked()` / `void clearTransientMk()`
    - `void saveKeyWrapSnapshot()` / `void restoreKeyWrapSnapshot()`
    - `short encryptCbcPkcs7(byte[] iv16, byte[] plain, short pOff, short pLen, byte[] out, short oOff)`
    - `short decryptCbcPkcs7(byte[] iv16, byte[] cipher, short cOff, short cLen, byte[] out, short oOff)`
    - `void encryptCbcNoPad(byte[] iv16, short ivOff, byte[] in, short inOff, short len, byte[] out, short outOff)` (for avatar streaming chunks)
    - `void decryptCbcNoPad(byte[] iv16, short ivOff, byte[] in, short inOff, short len, byte[] out, short outOff)`
    - `void generateRandom(byte[] out, short off, short len)`
    - `short exportPublicKey(byte p1, byte[] out, short off)` (`p1=0`: 128B modulus; `p1=1`: 3B exponent)
    - `short signReceipt(byte[] msg, short mOff, short mLen, byte[] sigOut, short sOff)` (128B RSA-1024 `ALG_RSA_SHA_PKCS1`)
    - `void copyWrappedMkByPin(byte[] out, short off)` (16B for `GET_CRYPTO_PROOF`)
  - `EMobilityApplet`:
    - Standard dual-mode `install(byte[] bArray, short bOffset, byte bLength)` supporting both jCardSim (`bLength == 0` or empty AID) and JCRE/JCIDE.
    - `deselect()` calls `logout()` (clears `transientMk`, resets PIN/PUK validation).
    - Implements `INS_GET_CARD_STATUS (0x01)` (29-byte response), `INS_ISSUE_CARD (0x02)`, `INS_LOGOUT (0x03)`, `INS_GET_PUBLIC_KEY (0x04)`, `INS_GET_CRYPTO_PROOF (0x05)` (80-byte response: `16B wrappedMkByPin + 16B profileIv + 16B profileCipherPrefix + 16B avatarIv + 16B avatarCipherPrefix`), `INS_VERIFY_PIN (0x10)`, `INS_CHANGE_PIN (0x11)`, `INS_VERIFY_PUK (0x12)`, `INS_UNBLOCK_PUK (0x13)`, `INS_SET_TIER (0x22)`.

- [ ] **Step 1: Write failing `AuthKeyWrapTest`**

Create `test/src/com/emobility/test/suites/AuthKeyWrapTest.java` using `CardSimulator` (`com.licel.jcardsim.smartcardio.CardSimulator`) testing:
- Fresh card status: `isIssued == 0`, `pinTries == 3`, `pukTries == 5`.
- `ISSUE_CARD` (`tier = STANDARD`, PIN `"123456"`, PUK `"87654321"`) returns 8B `cardUid` + `9000`; calling `ISSUE_CARD` a second time returns `6985`.
- `VERIFY_PIN` wrong 1st time → `63C2`, 2nd time → `63C1`, 3rd time → `6983` (locked); subsequent correct PIN still returns `6983`.
- `UNBLOCK_PUK` with wrong PUK → `63C4`; with correct PUK `"87654321"` and new PIN `"654321"` → `9000`; old PIN `"123456"` now returns `63C2`, new PIN `"654321"` returns `9000` and `authFlags == 0x05` (`USER_PIN | MK_UNLOCKED`).
- `CHANGE_PIN` (**Review Focus #3**): wrong old PIN decrements tries (`63C2`) and leaves `wrappedMkByPin` unchanged; valid old PIN `"654321"` → new PIN `"112233"` returns `9000`, mutates `wrappedMkByPin` in `GET_CRYPTO_PROOF`, old PIN fails, new PIN succeeds.
- `SET_TIER`: rejected (`6982`) when only User PIN is validated; allowed (`9000`) after `VERIFY_PUK` and reflected in `GET_CARD_STATUS`.
- `LOGOUT` clears `authFlags` back to `0x00`.
- `GET_PUBLIC_KEY` (`P1=0`, `P1=1`) constructs a valid Java SE `RSAPublicKey` (1024-bit modulus, exponent `65537`).

- [ ] **Step 2: Run `ant test` to verify it fails**

Run: `ant test`
Expected: FAIL (compile error: `EMobilityApplet` missing).

- [ ] **Step 3: Implement `CryptoManager` and core `EMobilityApplet`**

Implement `CryptoManager` and `EMobilityApplet` in `applet/src/com/emobility/applet/`:
- `CryptoManager` uses `MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false)`, `Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false)`, `RandomData.getInstance(RandomData.ALG_SECURE_RANDOM)`, `KeyPair(KeyPair.ALG_RSA_CRT, KeyBuilder.LENGTH_RSA_1024)`, `Signature.getInstance(Signature.ALG_RSA_SHA_PKCS1, false)`.
- `transientMk = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_DESELECT, KeyBuilder.LENGTH_AES_128, false)`; temporary `kekKey` is also `TYPE_AES_TRANSIENT_DESELECT` and cleared (`clearKey()`) immediately after wrap/unwrap!
- Validate PIN length `4..8` ASCII digits (`'0'..'9'`) and PUK length `8` ASCII digits; reject invalid lengths/chars with `0x6A80`.
- In `INS_CHANGE_PIN`: verify `oldPin` via `userPin.check(...)` (if fail, return `63Cx` or `6983`), unwrap MK, begin atomic transaction, update `userPin.update(newPin)` + `rewrapPinWithTransientMk(newPin)`, commit.
- In `INS_UNBLOCK_PUK`: verify `puk` via `adminPuk.check(...)`, unwrap MK via `wrappedMkByPuk`, begin atomic transaction, `userPin.update(newPin)` (which also resets tries to 3!), `rewrapPinWithTransientMk(newPin)`, commit, then clear `transientMk` and reset `adminPuk` validation so user must log in cleanly with `newPin`.

- [ ] **Step 4: Run `ant cap test` to verify CAP verification and tests pass**

Run: `ant cap test`
Expected: PASS — `build/emobility.cap` generated & off-card verified (`verify="true"`), and all `FoundationTest` + `AuthKeyWrapTest` assertions pass.

- [ ] **Step 5: Commit**

```bash
git add applet test
git commit -m "feat(applet): implement PIN/PUK auth, AES-128 key wrapping, and RSA-1024 core"
```

---

### Task 3: On-Card Encrypted Profile & Chunked AES-128-CBC Portrait Storage

**Files:**
- Modify: `applet/src/com/emobility/applet/EMobilityApplet.java`
- Create: `test/src/com/emobility/test/suites/ProfileAvatarTest.java`
- Modify: `test/src/com/emobility/test/TestRunner.java` (register `ProfileAvatarTest`)

**Interfaces:**
- Consumes: `CryptoManager.encryptCbcPkcs7`, `decryptCbcPkcs7`, `encryptCbcNoPad`, `decryptCbcNoPad`, `isMkUnlocked` from Task 2.
- Produces:
  - `INS_SET_PROFILE (0x20)`: requires `isMkUnlocked()`, validates `[1B idLen<=20][id][1B nameLen<=64][name][1B dobLen<=12][dob][1B cccdLen<=20][cccd]` exact total length `== Lc` (rejects mismatch with `6700`, field overflow with `6A84`), generates fresh `profileIv[16]`, encrypts with `transientMk` into `profileCipherBuf[144]`, commits `profileCipherLen` & `hasProfile = 1` atomically.
  - `INS_GET_PROFILE (0x21)`: requires `isMkUnlocked()` and `hasProfile == 1` (else `6A88`), decrypts `profileCipherBuf` with `profileIv` & `transientMk`, returns plaintext binary payload.
  - `INS_AVATAR_UPLOAD_INIT (0x23)`: requires `isMkUnlocked()`, expects `[2B totalPlainLen]` where `1 <= totalPlainLen <= 8176` (else `6A84`), generates transient `stagingAvatarIv[16]`, sets `uploadInProgress = true`, `uploadExpectedPlain = totalPlainLen`, `uploadPlainWritten = 0`, `uploadCipherWritten = 0`, `uploadNextChunk = 0`.
  - `INS_AVATAR_UPLOAD_CHUNK (0x24)`: requires `isMkUnlocked()` and `uploadInProgress`, checks `P1 == uploadNextChunk` (else `6985`). For `P2 == 0` (non-final): requires `Lc == 192` (else `6700`), encrypts 192B into `avatarCipherStaging` (or directly into `avatarCipherBuf` after backing up metadata — wait: to avoid allocating 16KB EEPROM on a real card, write ciphertext into `avatarCipherBuf` ONLY after clearing `avatarPlainLen = 0` or maintain a single `8192B` `avatarCipherBuf` and set `avatarReady = false` during upload, committing `avatarPlainLen`, `avatarCipherLen`, `avatarIv`, `avatarReady = true` atomically on `P2 == 1`!). For `P2 == 1` (final): `1 <= Lc <= 192`, applies PKCS#7 padding (`pad = 16 - (Lc % 16)`, `1..16` bytes, total `paddedLen <= 208`), verifies `uploadCipherWritten + paddedLen <= 8192` (`6A84`), verifies `uploadPlainWritten + Lc == uploadExpectedPlain` (`6700`), encrypts with IV = (`chunkIdx == 0 ? stagingAvatarIv : prev16CipherBytes`), commits metadata atomically.
  - `INS_AVATAR_INFO (0x25)`: requires `isMkUnlocked()`, returns `[2B avatarPlainLen][2B avatarCipherLen][2B 192]`.
  - `INS_AVATAR_DOWNLOAD_CHUNK (0x26)`: requires `isMkUnlocked()` and `avatarPlainLen > 0` (`6A88`). Computes `cipherOffset = P1 * 192`, `remaining = avatarCipherLen - cipherOffset`. If `remaining <= 0` returns `6A86`. Note on final chunk sizing: if `remaining <= 208` (meaning this is the final chunk — because final chunk ciphertext can be up to `208` bytes when final plaintext was 192B + 16B PKCS#7 pad!), decrypts all `remaining` bytes (`<= 208`), validates & strips PKCS#7 padding, returns unpadded plaintext (`<= 192` bytes)! Otherwise decrypts `192` bytes and returns them.
    - *Important boundary check:* Because chunk `k` writes `192` ciphertext bytes for every non-final chunk and `16..208` ciphertext bytes for the final chunk, for total ciphertext length `C`: number of chunks is `numChunks = (avatarPlainLen + 191) / 192` (so chunk `numChunks - 1` is ALWAYS the final chunk, starting at `(numChunks - 1) * 192` with ciphertext length `C - offset`, which is ALWAYS in `16..208`!). Using `isLastChunk = (P1 == (numChunks - 1))` guarantees ZERO ambiguity even when `remaining == 192` on a penultimate chunk!

- [ ] **Step 1: Write failing `ProfileAvatarTest`**

Create `test/src/com/emobility/test/suites/ProfileAvatarTest.java` asserting:
- Unauthenticated `SET_PROFILE` / `GET_PROFILE` → `6982`.
- Profile round-trip with Vietnamese UTF-8 (`"KH-2026-001"`, `"Phạm Viết Hùng"`, `"15/07/2004"`, `"022204001234"`) succeeds and matches byte-for-byte.
- **Review Focus #1:** `fullName` with 40 Vietnamese accented chars (>64 UTF-8 bytes) rejected with `6A84`.
- **Review Focus #2 (Exact block & chunk boundaries):** Upload & download 3 avatar sizes and assert byte-for-byte equality with original random bytes:
  1. `192` bytes (exact single-chunk + exact 16B multiple → 208B ciphertext)
  2. `384` bytes (exact 2-chunk + exact 16B multiple → 192B + 208B = 400B ciphertext)
  3. `5,123` bytes (multi-chunk non-16B tail → 27 chunks)
- Oversized avatar (`8177` bytes) rejected at `AVATAR_UPLOAD_INIT` with `6A84`.
- **Key Wrapping Proof (Review Focus #3):** Capture `GET_CRYPTO_PROOF` (80B) after uploading profile + 5,123B avatar. Execute `CHANGE_PIN`. Capture `GET_CRYPTO_PROOF` again and assert:
  - Bytes `0..15` (`wrappedMkByPin`) **CHANGED**;
  - Bytes `16..79` (`profileIv`, `profileCipherPrefix`, `avatarIv`, `avatarCipherPrefix`) are **100% IDENTICAL**;
  - `GET_PROFILE` and full `AVATAR_DOWNLOAD_CHUNK` with new PIN decrypt byte-for-byte identically!
- Lock PIN (3 wrong tries) → `UNBLOCK_PUK` with new PIN → `VERIFY_PIN(newPin)` → `GET_PROFILE` and `AVATAR_DOWNLOAD_CHUNK` STILL decrypt byte-for-byte identically!

- [ ] **Step 2: Run `ant test` to verify it fails**

Run: `ant test`
Expected: FAIL (`INS_SET_PROFILE` returns `6D00`).

- [ ] **Step 3: Implement Profile & Chunked Avatar handlers in `EMobilityApplet`**

Add persistent fields `profileIv[16]`, `profileCipherBuf[144]`, `profileCipherLen`, `hasProfile`, `avatarIv[16]`, `avatarCipherBuf[8192]`, `avatarPlainLen`, `avatarCipherLen`, plus transient upload staging (`stagingAvatarIv[16]`, `uploadState[8]` transient short array) and handlers for `0x20`, `0x21`, `0x23`, `0x24`, `0x25`, `0x26`. Populate bytes `16..79` of `INS_GET_CRYPTO_PROOF` from `profileIv`, `profileCipherBuf[0..15]`, `avatarIv`, `avatarCipherBuf[0..15]`.

- [ ] **Step 4: Run `ant cap test` to verify CAP verification and all tests pass**

Run: `ant cap test`
Expected: PASS — `build/emobility.cap` verified, and `FoundationTest`, `AuthKeyWrapTest`, `ProfileAvatarTest` all pass.

- [ ] **Step 5: Commit**

```bash
git add applet test
git commit -m "feat(applet): implement AES-128 encrypted profile and chunked portrait storage"
```

---

### Task 4: On-Card Rental, Battery Swap, Eco-Points, Wallet, RSA Receipts & Atomic Rollback

**Files:**
- Modify: `applet/src/com/emobility/applet/EMobilityApplet.java`
- Create: `test/src/com/emobility/test/suites/MobilityWalletTest.java`
- Modify: `test/src/com/emobility/test/TestRunner.java` (register `MobilityWalletTest`)

**Interfaces:**
- Consumes: `UInt32Util`, `TransactionLog`, `CryptoManager.signReceipt`, `ApduConstants` from Tasks 1–3.
- Produces: All 7 mobility/wallet APDU handlers (`0x30..0x33`, `0x40..0x42`) with exact **RSA-1024 Signed Receipt Payload Layouts** (canonical byte arrays signed via `ALG_RSA_SHA_PKCS1` on-card and verified via Java SE `SHA1withRSA` in Task 5):
  - `RENT_VEHICLE (0x31)` signed message:
    `[8B cardUid][4B txSeq][1B 0x05(RENT)][4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial][4B balance][16B challenge]`
    Response: `[4B txSeq][4B balance][128B sig]` (`136B`).
  - `SWAP_BATTERY (0x32)` signed message:
    `[8B cardUid][4B txSeq][1B 0x03(TX_BATTERY_SWAP)][4B ts][1B socPct][1B ptsAwarded][1B newBatLen][newBat][4B totalPts][16B challenge]`
    Response: `[4B txSeq][1B ptsAwarded][4B totalPts][128B sig]` (`137B`).
  - `RETURN_VEHICLE (0x33)` signed message:
    `[8B cardUid][4B txSeq][1B 0x02(TX_RENTAL_PAY)][4B returnTs][4B durationSec][4B grossFee][4B finalFee][4B newBalance][16B challenge]`
    Response: `[4B txSeq][4B durationSec][4B grossFee][4B finalFee][4B newBalance][128B sig]` (`148B`).
  - `TOP_UP (0x40)` signed message:
    `[8B cardUid][4B txSeq][1B 0x01(TX_TOP_UP)][4B ts][4B amountVnd][4B newBalance][16B challenge]`
    Response: `[4B txSeq][4B newBalance][128B sig]` (`136B`).
  - `REDEEM_POINTS (0x41)` signed message:
    `[8B cardUid][4B txSeq][1B 0x04(TX_REDEEM_POINTS)][4B ts][4B vndAdded][4B newBalance][4B remainPts][16B challenge]`
    Response: `[4B txSeq][4B vndAdded][4B newBalance][4B remainPts][128B sig]` (`144B`).
  - `GET_RENTAL_STATE (0x30)` (requires `userPin.isValidated()`): returns `[1B rentalStatus][4B checkoutTs][1B vehLen][vehId][1B batLen][batSerial]`.
  - `GET_TX_LOGS (0x42)` (requires `userPin.isValidated()`): returns `TransactionLog.writeLogsNewestFirst(...)`.
  - Note: `RENT_VEHICLE` advances `txSeq` for receipt uniqueness (no money changed, so it does NOT consume one of the 5 financial/swap log slots, OR logs only the 4 spec types `TOP_UP`, `RENTAL_PAY`, `BATTERY_SWAP`, `REDEEM_POINTS`).

- [ ] **Step 1: Write failing `MobilityWalletTest`**

Create `test/src/com/emobility/test/suites/MobilityWalletTest.java` verifying:
- `TOP_UP`: reject `0` (`6A80`), reject exceeding `50,000,000 VND` (`6A84`), valid `100,000 VND` succeeds and Java SE `Signature("SHA1withRSA")` verifies 128B receipt; flipping 1 bit of payload makes verify return `false`.
- `TOP_UP` with `P1 = 0xFF` (Atomic Rollback): returns `6F01`, balance & `txSeq` & `GET_TX_LOGS` are 100% unchanged.
- `RENT_VEHICLE`: rejected with `6A90` when balance `< 10,000`; succeeds once topped up; double-rent returns `6985`; `GET_RENTAL_STATE` returns exact `vehicleId`, `batterySerial`, `checkoutTs`; RSA receipt verifies.
- `SWAP_BATTERY`: wrong `oldBatSerial` returns `6A91` (chip `batterySerial` unchanged); valid `oldBatSerial` with `soc = 14%` swaps to `newBatSerial` and awards `0` Eco-Points; second swap with `soc = 15%` awards `+10` Eco-Points; RSA receipts verify.
- `REDEEM_POINTS`: redeeming `11` points when having `10` → `6A92`; redeeming `10` points → `+10,000 VND` to wallet, `0` remaining points, RSA receipt verifies.
- `RETURN_VEHICLE` pricing & tier discounts (**Review Focus #4**):
  - Rejects `returnTs < checkoutTs` (`6A80`).
  - Duration `0s` → 1 block = `5,000 VND` (Standard 0% off).
  - Duration `86,400s` (24h, > 65,535s) → 96 blocks = `480,000 VND`; with `MONTHLY` (20% off) → `384,000 VND`; with `VIP` (40% off) → `288,000 VND`.
  - Insufficient balance on return → `6A90`, rental remains `RENTING`, balance unchanged.
  - `P1 = 0xFF` (Atomic Rollback) on `RETURN_VEHICLE` → `6F01`, rental stays `RENTING`, balance & logs unchanged.
- On-card 5-slot Ring Buffer (`GET_TX_LOGS`): execute 7 transactions total → assert `count == 5`, newest-first ordering, oldest 2 overwritten.

- [ ] **Step 2: Run `ant test` to verify it fails**

Run: `ant test`
Expected: FAIL (`0x6D00` for `INS_TOP_UP`).

- [ ] **Step 3: Implement all 7 mobility/wallet handlers and atomic rollback snapshot in `EMobilityApplet`**

Add persistent state (`balance[4]`, `ecoPoints[4]`, `rentalStatus`, `checkoutTs[4]`, `vehicleId[16]`, `vehicleIdLen`, `batterySerial[16]`, `batterySerialLen`) + transient pre-mutation snapshot (`stateSnap` holding `balance`, `ecoPoints`, `rentalStatus`, `checkoutTs`, `vehicleId`, `batterySerial`) restored alongside `txLog.restoreSnapshot()` inside `catch` / `P1 == 0xFF` after calling `JCSystem.abortTransaction()`. Enforce `vehLen` (`1..16`), `batLen` (`1..16`), `socPct` (`0..100`).

- [ ] **Step 4: Run `ant cap test` to verify CAP verification and all Applet tests pass**

Run: `ant cap test`
Expected: PASS — `build/emobility.cap` off-card verified (`verify="true"`), and all 4 Applet test suites pass 100%.

- [ ] **Step 5: Commit**

```bash
git add applet test
git commit -m "feat(applet): implement rental, battery swap, Eco-Points, RSA receipts, and atomic rollback"
```

---

### Task 5: Kiosk Card Transport (`jCardSim` & `PC/SC`), `EMobilityCardClient`, `MiniJson` & `StationStore`

**Files:**
- Create: `kiosk/src/com/emobility/kiosk/transport/CardTransport.java`
- Create: `kiosk/src/com/emobility/kiosk/transport/JCardSimTransport.java`
- Create: `kiosk/src/com/emobility/kiosk/transport/PcscCardTransport.java`
- Create: `kiosk/src/com/emobility/kiosk/client/ApduTrace.java`
- Create: `kiosk/src/com/emobility/kiosk/client/EMobilityCardClient.java`
- Create: `kiosk/src/com/emobility/kiosk/api/MiniJson.java`
- Create: `kiosk/src/com/emobility/kiosk/store/StationStore.java`
- Create: `test/src/com/emobility/test/suites/KioskClientTest.java`
- Modify: `test/src/com/emobility/test/TestRunner.java` (register `KioskClientTest`)

**Interfaces:**
- Consumes: `EMobilityApplet` + `ApduConstants` (Tasks 1–4).
- Produces:
  - `CardTransport`: `String getMode()`, `boolean isConnected()`, `List<String> listReaders()`, `void connect(String readerName) throws Exception`, `void disconnect()`, `void resetCard() throws Exception`, `ResponseAPDU transmit(CommandAPDU cmd) throws Exception`.
  - `JCardSimTransport`: installs `EMobilityApplet` (`AID 454D4F42000101`) into `CardSimulator`, supports connect/select, disconnect (deselects applet wiping transient MK!), and `resetCard()` (fresh simulator card for issuing new cards in demo).
  - `PcscCardTransport`: uses `TerminalFactory.getDefault().terminals()`, connects to selected reader, sends `SELECT AID 454D4F42000101` on connect.
  - `MiniJson`: `static Object parse(String json)`, `static String stringify(Object value)` supporting `Map<String, Object>`, `List<Object>`, `String`, `Number`, `Boolean`, `null` with proper UTF-8 & JSON escaping.
  - `StationStore`: loads/saves `data/station-store.json` (creates default fleet of 5 e-bikes `EV-HN-001..005` and 6 cabinet batteries `BAT-2026-0001..0006` with varied SoC if missing):
    - `synchronized void savePublicKey(String cardUidHex, String modulusHex, String exponentHex, String customerLabel)`
    - `synchronized RSAPublicKey getPublicKey(String cardUidHex)` (returns `null` if unknown → triggers `UNREGISTERED_CARD`)
    - `synchronized Map<String, Object> getInventorySnapshot()`
    - `synchronized void markVehicleRented(String vehicleId, String cardUidHex)` / `markVehicleReturned(String vehicleId, String batterySerial)` / `swapCabinetBattery(String returnedBat, int returnedSoc, String takenBat)` / `resetDemoInventory()`
  - `EMobilityCardClient`:
    - Wraps `CardTransport` + `StationStore`, records last 50 `ApduTrace` entries (`insName`, `commandHex`, `responseHex`, `swHex`, `durationMs`, `rsaVerified`).
    - Typed methods matching every APDU (`getCardStatus`, `issueCard`, `verifyPin`, `changePin`, `verifyPuk`, `unblockPuk`, `logout`, `setTier`, `getProfile`, `setProfile`, `uploadAvatar`, `downloadAvatar`, `getCryptoProof`, `getRentalState`, `rentVehicle`, `swapBattery`, `returnVehicle`, `topUp`, `redeemPoints`, `getTxLogs`, `issueQuickSampleCard`).
    - Every financial/mobility method generates a 16B `SecureRandom` challenge, sends APDU, reconstructs the canonical signed payload from Task 4, and verifies RSA-1024 signature against `StationStore.getPublicKey(cardUidHex)` — returning `rsaVerified = true/false` and `verificationStatus` (`VERIFIED` / `UNREGISTERED_CARD` / `INVALID_SIGNATURE`).
    - Built-in `generateSamplePortraitJpeg()` using JDK 8 `BufferedImage` + `ImageIO` (`javax.imageio.ImageIO`) creating a crisp `160x160` JPEG (`~3–4 KB`) for 1-click sample card demo!

- [ ] **Step 1: Write failing `KioskClientTest`**

Create `test/src/com/emobility/test/suites/KioskClientTest.java` exercising:
- `MiniJson` round-trip with Vietnamese UTF-8 strings, nested maps/lists, escaped quotes, booleans, numbers.
- `EMobilityCardClient` over `JCardSimTransport` + temp `StationStore` file:
  - `issueQuickSampleCard()` issues card, saves RSA public key into `StationStore`, uploads profile & generated JPEG avatar (`<= 6 KB`), tops up `200,000 VND`.
  - **Review Focus #1:** `setProfile` with >64 UTF-8 bytes Vietnamese `fullName` throws `IllegalArgumentException` before sending invalid APDU.
  - Full client flow: `verifyPin` → `getProfile` + `downloadAvatar` (valid JPEG header `FF D8`) → `rentVehicle` (`rsaVerified == true`) → `swapBattery` (`15%` → `+10` pts, `rsaVerified == true`) → `redeemPoints(10)` (`+10,000 VND`, `rsaVerified == true`) → `returnVehicle(simulatedDuration = 3600s, simulateAbort = false)` (`rsaVerified == true`) → `getTxLogs` returns logs.
  - **Review Focus #5:** Recreate `StationStore` empty (forgetting card's Public Key) and execute `topUp` → client reports `verificationStatus = "UNREGISTERED_CARD"` and `rsaVerified == false` without crashing.
  - `disconnect()` + `connect()` wipes transient session (`authFlags == 0`).

- [ ] **Step 2: Run `ant test` to verify it fails**

Run: `ant test`
Expected: FAIL (compile error: kiosk classes missing).

- [ ] **Step 3: Implement `MiniJson`, `CardTransport` hierarchy, `StationStore`, `ApduTrace`, and `EMobilityCardClient`**

Implement all classes in `kiosk/src/com/emobility/kiosk/` cleanly on pure JDK 8 + `jcardsim-3.0.4.jar`.

- [ ] **Step 4: Run `ant test` to verify all tests pass**

Run: `ant test`
Expected: PASS — all 5 suites (`FoundationTest`, `AuthKeyWrapTest`, `ProfileAvatarTest`, `MobilityWalletTest`, `KioskClientTest`) pass.

- [ ] **Step 5: Commit**

```bash
git add kiosk test
git commit -m "feat(kiosk): implement CardTransport, EMobilityCardClient, RSA verification, and StationStore"
```

---

### Task 6: Kiosk HTTP REST Server (`KioskServerMain` & `KioskApiHandler`)

**Files:**
- Create: `kiosk/src/com/emobility/kiosk/api/KioskApiHandler.java`
- Create: `kiosk/src/com/emobility/kiosk/KioskServerMain.java`
- Create: `test/src/com/emobility/test/suites/KioskApiTest.java`
- Modify: `test/src/com/emobility/test/TestRunner.java` (register `KioskApiTest`)

**Interfaces:**
- Consumes: `EMobilityCardClient`, `CardTransport`, `JCardSimTransport`, `PcscCardTransport`, `StationStore`, `MiniJson` from Task 5.
- Produces:
  - `KioskServerMain`:
    - `static HttpServer startServer(int port, Path webDir, Path storePath) throws IOException` (supports `port = 0` for tests; `main(String[] args)` defaults to `8080`, `kiosk/web`, `data/station-store.json` and prints `http://localhost:8080`).
  - `KioskApiHandler`: JSON REST endpoints (all return `{"ok": true, "data": ...}` or `{"ok": false, "error": "...", "sw": "6983"}` with UTF-8 `application/json`):
    - `GET /api/system/state` (mode, connected, readers, cardStatus, rentalState if authenticated, inventory)
    - `POST /api/card/mode` (`{"mode": "sim" | "pcsc"}`)
    - `POST /api/card/connect` (`{"reader": "..."}`), `POST /api/card/disconnect`, `POST /api/card/reset`
    - `POST /api/card/quick-sample` (resets sim card, issues sample card with PIN `123456`, PUK `87654321`, VIP/Monthly/Standard option, sample profile + JPEG avatar + `200,000 VND`)
    - `GET /api/apdu/traces`, `POST /api/apdu/clear`
    - `POST /api/auth/verify-pin`, `POST /api/auth/change-pin`, `POST /api/auth/verify-puk`, `POST /api/auth/unblock-puk`, `POST /api/auth/logout`
    - `POST /api/admin/issue` (body: `pin`, `puk`, `tier`, `customerId`, `fullName`, `dob`, `idNumber`, optional `avatarBase64`, optional `resetSimulator` boolean to insert a blank virtual card in jCardSim mode before issuing)
    - `POST /api/admin/tier` (`{"tier": 0|1|2}`)
    - `GET /api/profile`, `POST /api/profile`
    - `GET /api/avatar` (returns `image/jpeg` binary or `404`), `POST /api/avatar` (`{"avatarBase64": "..."}`)
    - `GET /api/crypto/proof` (returns `wrappedMkByPin`, `profileIv`, `profileCipherPrefix`, `avatarIv`, `avatarCipherPrefix`)
    - `GET /api/station/inventory`, `POST /api/station/reset-inventory`
    - `POST /api/mobility/rent` (`{"vehicleId": "..."}`)
    - `POST /api/mobility/swap-battery` (`{"returnedSerial": "...", "returnedSoc": 20, "newSerial": "..."}`)
    - `POST /api/mobility/return` (`{"simulatedMinutes": 60, "simulateAbort": false}`)
    - `POST /api/wallet/topup` (`{"amount": 100000, "simulateAbort": false}`)
    - `POST /api/wallet/redeem` (`{"points": 10}`)
    - `GET /api/wallet/logs`
    - Static file handler serving `kiosk/web/` (`/` → `index.html`, safe path traversal prevention).

- [ ] **Step 1: Write failing `KioskApiTest`**

Create `test/src/com/emobility/test/suites/KioskApiTest.java` starting `KioskServerMain.startServer(0, ...)` and sending real `HttpURLConnection` requests verifying:
- `POST /api/card/quick-sample` → `200`, `ok == true`, card issued with `balance == 200000`.
- `POST /api/auth/verify-pin` (`123456`) → `ok == true`; `GET /api/profile` returns Vietnamese name; `GET /api/avatar` returns `200` with `image/jpeg` bytes starting with `FF D8`.
- `POST /api/mobility/rent` → `POST /api/mobility/swap-battery` (wrong serial → `ok == false`, `sw == "6A91"`; valid serial `soc = 20` → `pointsAwarded == 10`, `rsaVerified == true`) → `POST /api/wallet/redeem` (`points = 10` → `vndAdded == 10000`) → `POST /api/mobility/return` (`simulateAbort = true` → `ok == false`, `sw == "6F01"`, card still `RENTING`) → `POST /api/mobility/return` (`simulatedMinutes = 60`, `simulateAbort = false` → `ok == true`, `rsaVerified == true`).
- `GET /api/crypto/proof` before & after `POST /api/auth/change-pin` confirms `wrappedMkByPin` changed while `profileCipherPrefix` and `avatarCipherPrefix` stayed identical.
- `GET /api/wallet/logs` returns recent transactions; `GET /api/apdu/traces` is non-empty.
- Path traversal `GET /../build.xml` returns `403` / `404`.

- [ ] **Step 2: Run `ant test` to verify it fails**

Run: `ant test`
Expected: FAIL (compile error: `KioskServerMain` / `KioskApiHandler` missing).

- [ ] **Step 3: Implement `KioskApiHandler` and `KioskServerMain`**

Implement thread-safe request serialization around the single active card connection (`synchronized` on the client lock so concurrent UI polls never interleave APDU commands on the smart card!), clean error mapping from JavaCard `SW` codes to Vietnamese human-readable messages, Base64 decoding via `javax.xml.bind.DatatypeConverter` or `java.util.Base64` (built-in JDK 8!), and safe static file serving.

- [ ] **Step 4: Run `ant test` to verify all tests pass**

Run: `ant test`
Expected: PASS — all 6 suites pass (100% green).

- [ ] **Step 5: Commit**

```bash
git add kiosk test
git commit -m "feat(kiosk): implement JDK 8 HttpServer REST API and static asset server"
```

---

### Task 7: Offline Web Kiosk UI (`index.html`, `styles.css`, `app.js`), `README.md` & End-to-End Verification

**Files:**
- Create: `kiosk/web/index.html`
- Create: `kiosk/web/styles.css`
- Create: `kiosk/web/app.js`
- Create: `README.md`

**Interfaces:**
- Consumes: All REST endpoints from `KioskApiHandler` (Task 6).
- Produces: Complete offline Kiosk touchscreen web interface + Vietnamese project documentation & demo script.

- [ ] **Step 1: Build offline Web Kiosk UI (`index.html`, `styles.css`, `app.js`)**

Implement a clean, modern, high-contrast E-Mobility Kiosk UI (electric teal/emerald + dark slate accents, inline SVG icons, zero external fonts/CDNs):
- **Top Control Bar:**
  - Card Mode selector (`Giả lập jCardSim` / `Thẻ thật PC/SC` + reader dropdown)
  - `Cắm thẻ` / `Rút thẻ` button + live connection & auth badges
  - `Phát hành nhanh thẻ mẫu` button (with tier picker: Thường / Vé tháng / VIP)
  - Mode tabs: **`Kiosk Khách hàng`** | **`Quản trị viên (Admin)`**
- **Customer Kiosk View:**
  - **Locked / Unauthenticated Gate:** PIN input + onscreen numeric keypad, tries remaining indicator (`3/3`), clear locked banner prompting Admin PUK recovery.
  - **Authenticated Dashboard:** Portrait image (`GET /api/avatar`), Customer ID, Full Name, DOB, CCCD/GPLX, Tier badge (`Thường 0%` / `Vé tháng -20%` / `VIP -40%`), Wallet Balance (formatted VND), Eco-Points counter, Active Rental card (vehicle ID, current battery serial, checkout time).
  - **6 Action Panels (tabs/cards):**
    1. *Thuê xe điện:* Clickable vehicle cards from `/api/station/inventory` showing vehicle ID & attached battery serial → Rent + RSA receipt banner.
    2. *Đổi pin nhanh:* Pre-filled current battery serial + quick button *"Giả lập tráo pin sai seri"* to test `0x6A91`, SoC slider (`0%..100%` highlighting the `15%` Eco-Points threshold), target battery selector from cabinet → Swap + Eco-Points & RSA verification banner.
    3. *Trả xe & Thanh toán:* Duration selector (`Thời gian thực` or quick demo offsets `+15p`, `+1h`, `+2h15p`, `+24h`), live fee preview, toggle *"Mô phỏng rút thẻ đột ngột (Test Atomic Rollback)"* → Return & Pay + itemized receipt (duration, gross fee, tier discount, final fee, RSA badge).
    4. *Ví & Đổi Eco-Points:* Quick amount chips (`50k`, `100k`, `200k`, `500k`) + custom amount + toggle *"Mô phỏng rút thẻ đột ngột (Test Atomic Rollback)"*; Eco-Points redeem box (`1 điểm = 1.000 VND`).
    5. *Lịch sử 5 giao dịch (EEPROM):* Clean table showing Type, Amount, Balance After, Timestamp, reading directly from `GET /api/wallet/logs` with note explaining 5-slot ring buffer rotation.
    6. *Hồ sơ, Ảnh & Đổi PIN tức thì:* Update profile form (UTF-8 byte length counter for Vietnamese names!), Portrait uploader using HTML5 `<canvas>` auto-resizing to `160×160` JPEG `<= 6 KB` before Base64 POST, and Instant Change PIN form with side-by-side **Bằng chứng AES Key Wrapping** table (`Wrapped_MK_PIN` BEFORE vs AFTER = CHANGED; `Profile Ciphertext` & `Avatar Ciphertext` BEFORE vs AFTER = UNCHANGED 100%).
- **Admin View:**
  - *Phát hành thẻ mới:* Reset/issue form (PIN, PUK, Tier, Customer ID, Full Name, DOB, CCCD, Canvas-compressed Portrait).
  - *Mở khóa PIN bằng PUK:* Verify PUK & set new User PIN (`UNBLOCK_PUK`), with clear notice confirming encrypted data preserved.
  - *Quản lý Hạng thẻ:* Login Admin PUK → change card tier (`Thường / Vé tháng / VIP`).
- **Collapsible Live APDU & Security Inspector (Right/Bottom Drawer):**
  - Displays live chronological `C-APDU` / `R-APDU` hex, instruction name, `SW`, latency (ms), and `RSA-1024 VERIFIED` / `INVALID` pills + Clear button.

- [ ] **Step 2: Write `README.md`**

Write concise Vietnamese documentation covering: project overview, architecture, standalone folder isolation, build/test/run commands (`ant cap`, `ant test`, `ant run-kiosk`, `.\bin\start_kiosk.ps1`), APDU summary table, and a step-by-step **Kịch bản Demo 8 chức năng** for class presentation.

- [ ] **Step 3: Run full build, CAP verification, and automated test suite**

Run: `ant clean all`
Expected: PASS — `build/emobility.cap` built and off-card verified (`verify="true"`), and all 6 automated test suites pass with 0 failures.

- [ ] **Step 4: Run live end-to-end Web Kiosk verification in browser**

Start `KioskServerMain` (`ant run-kiosk` in background daemon) and walk through the live UI at `http://localhost:8080`:
1. Quick-sample issuance → verify profile, portrait image, balance `200,000 VND`.
2. Wrong PIN 3× → verify lock banner → switch to Admin → Unblock via PUK → login with new PIN → verify profile & portrait still intact!
3. Change PIN → inspect side-by-side **AES Key Wrapping Proof** (`Wrapped_MK` changed, `Profile/Avatar Cipher` identical).
4. Rent e-bike → Swap battery (test wrong serial rejection, then valid serial `>= 15%` earning +10 Eco-Points) → Redeem 10 Eco-Points (+10,000 VND).
5. Test Return Vehicle with **Atomic Rollback** toggle ON → confirm error `6F01` and unchanged balance/rental state → turn toggle OFF → Return Vehicle (+1h) → confirm fee & tier discount + `RSA-1024 VERIFIED`.
6. Inspect 5-entry On-Card Transaction Log & Live APDU Inspector hex trace.
Stop the background Kiosk server cleanly when verification finishes.

- [ ] **Step 5: Commit**

```bash
git add kiosk/web README.md
git commit -m "feat(ui): add offline Web Kiosk frontend and demo documentation"
```
