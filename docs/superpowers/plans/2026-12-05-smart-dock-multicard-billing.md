# Smart Dock, Dual-Slot Card Lock & Per-Minute Billing Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Upgrade the E-Mobility JavaCard system to charge per minute (`400 VND / min`) on-chip using 100% server-side real-time timestamps, enforce Smart Dock vehicle/battery verification with shared fleet inventory, and split `CardManager` into two independent reader slots (`customer` and `admin`) with per-card mutual exclusion.

**Architecture:** `EMobilityApplet` updates its billing unit from 900s/5000 VND to 60s/400 VND while keeping the 22-byte R-APDU receipt format unchanged. `CardManager` manages per-side `ReaderContext` instances over a shared `virtualSlots` tray with per-slot `holderSide` locking. `StationStore` persists shared 4-vehicle fleet state alongside issued cards, and `KioskServerMain` enforces server clock, fleet availability, and dock battery verification across both `/` and `/admin` UIs.

**Tech Stack:** JavaCard 3.0.4 SDK, JDK 8, Ant + `ant-javacard`, jCardSim, JDK `HttpServer`, Vanilla JS + HTML/CSS, `BroadcastChannel`.

**Spec:** `docs/superpowers/specs/2026-12-05-smart-dock-multicard-billing-design.md`

## Global Constraints
- JavaCard 3.0.4 SDK with JDK 8 (`-source 1.7` for applet; no `int` in applet; unsigned 32-bit math via `UInt32Util`).
- Zero external runtime dependencies added (`StationStore` continues using `MiniJson` + `data/station-store.json`).
- Keep `APDU Inspector` visible/toggleable on both `/` and `/admin`.
- Maintain backward compatibility when `X-Kiosk-Side` header is omitted (default to `"customer"`).
- All automated checks (`ant clean all` including `.cap` verify) must pass with 0 failures.

## Review Focus
- Customer tries to forge `simulatedMinutes` / `checkoutTs` / `returnTs` via HTTP POST -> server ignores client values and uses server clock.
- Customer tries to return a vehicle with `dockLocked: false` or a mismatched `dockBatterySerial` -> server rejects with HTTP 400 and leaves EEPROM rental state intact.
- Two different cards try to rent the same vehicle (`EV-HN-001`) -> second card is rejected while first holds it; after first returns it (or Admin releases it), second can rent it.
- Admin holds `Thẻ #2` while Customer connects `Thẻ #1` -> both work concurrently; attempting to plug the same card on the other side is rejected until released.
- Old `data/station-store.json` without `fleet` field -> `StationStore` cleanly initializes the 4 default vehicles without losing existing `cards`.

---

### Task 1: Per-Minute On-Chip Billing (`400 VND / min`)
**Files:**
- Modify: `applet/src/com/emobility/applet/EMobilityApplet.java`
- Test: `test/src/com/emobility/test/suites/RentalTest.java`

- [ ] Update `BLOCK_SECONDS = (short) 60` and `RATE_PER_BLOCK = (short) 400` in `EMobilityApplet.java` (preserving 22-byte R-APDU format and `0% / 20% / 40%` tier discounts).
- [ ] Update APDU fare assertions in `RentalTest.java` (`0s` -> 1 min = `400/320/240`; `61s` -> 2 min = `800/640/480`; `3900s` -> 65 min = `26000/20800/15600`).
- [ ] Run `ant clean cap compile-applet` and verify `.cap` verification passes.

### Task 2: Dual-Slot `CardManager` with Per-Card Mutual Exclusion
**Files:**
- Modify: `kiosk/src/com/emobility/kiosk/CardManager.java`

- [ ] Introduce `ReaderContext` keyed by side (`"customer"`, `"admin"`) and add `holderSide` (`"none" | "customer" | "admin"`) on `VirtualCardSlot`.
- [ ] Enforce per-slot locking in `connect(reader, side)` and `selectVirtualCard(slotOrUid, side)` and per-reader locking in PC/SC mode.
- [ ] Ensure `resetBlankCard(side)` and `initSampleCard(side)` allocate/use a blank slot not held by the other side without disturbing the other side's connected card.
- [ ] Route all APDU operations (`getCardStatus`, `issueCard`, `createPin`, `verifyPin`, `changePin`, `unblockPin`, `logout`, `readInfo`, `saveInfo`, `setTier`, `getRentalState`, `rentVehicle`, `returnVehicle`) by `side` (keeping no-side overloads delegating to `"customer"`).
- [ ] Add `side` field to trace entries and expose `holderSide`, `busyByOther`, `getSelectedSlotBusyBy(side)`, `getSlotHolderByUid(uid)` helpers.

### Task 3: Shared Fleet State in `StationStore` & Smart Dock / Server-Clock APIs in `KioskServerMain`
**Files:**
- Modify: `kiosk/src/com/emobility/kiosk/StationStore.java`
- Modify: `kiosk/src/com/emobility/kiosk/KioskServerMain.java`
- Test: `test/src/com/emobility/test/suites/Milestone1ApiTest.java`, `test/src/com/emobility/test/suites/RentalTest.java`

- [ ] Extend `StationStore` to initialize, load, and save 4 default vehicles (`fleet`) in `station-store.json` with `listFleet()`, `findVehicle(id)`, `markVehicleRented(id, uid, name, ts)`, `markVehicleAvailable(id)`.
- [ ] Update `KioskServerMain`:
  - Normalize missing `X-Kiosk-Side` to `"customer"` so all APIs route cleanly through `CardManager` contexts.
  - Enforce server clock in `POST /api/rental/rent` and `POST /api/rental/return` (ignore client `checkoutTs`, `returnTs`, `simulatedMinutes`).
  - Enforce fleet availability on rent and `dockLocked == true` + `dockBatterySerial` matching chip's `batterySerial` on return; include `billedMinutes` (and `blocks` alias) in receipt.
  - Add `POST /api/admin/fleet/release` endpoint.
  - Update `buildState(side)` and `buildAdminSnapshot(side)` to return `fleet`, `selectedSlotBusyBy`, per-card `holderSide`, and `cards` with `heldBySide`.
- [ ] Update `Milestone1ApiTest` (parallel 2-card operation + same-card blocking) and `RentalTest` (fleet double-rent lock, Smart Dock mismatch rejection, server-clock enforcement).
- [ ] Run `ant clean all` and verify 100% pass.

### Task 4: Customer (`/`) & Admin (`/admin`) Web UIs
**Files:**
- Modify: `kiosk/web/index.html`, `kiosk/web/app.js`, `kiosk/web/admin.html`, `kiosk/web/admin.js`

- [ ] Customer UI (`index.html`, `app.js`):
  - Keep `#simCardSelect` enabled when selected card is held by Admin; display `(Đang cắm ở Admin)` on busy slots and show `#boxBlockedByAdmin` only when the selected slot is held by Admin.
  - Update fare text to `400 đ / phút`; disable occupied vehicles in `#fleetGrid`.
  - Remove `#simDurationPills` and `#inpCustomMinutes`; add live elapsed display (`#rentElapsedDisp`), `#chkDockLocked`, and `#selDockBattery` Smart Dock controls.
  - Update receipt labels (`Số phút tính cước`, `Giá gốc (400 đ / phút)`) and APDU trace side badges.
- [ ] Admin UI (`admin.html`, `admin.js`):
  - Keep `#simCardSelect`, `#btnAdminBlank`, `#btnInitSample` usable when Customer holds another card; show `#admBlockedBox` only when Admin's selected card is held by Customer; mark customer-held rows in card table.
  - Add `#adminFleetTableBody` showing all 4 vehicles (`Sẵn sàng` / `Đang thuê`) + **Đặt lại sẵn sàng** action.
  - Add APDU trace side badges.

### Task 5: End-to-End Verification & Server Restart
- [ ] Verify zero missing DOM IDs between `index.html`/`app.js` and `admin.html`/`admin.js`.
- [ ] Stop previous server task, run `ant clean all` (verify `.cap` + all tests passing, 0 failures).
- [ ] Restart `ant run-kiosk` daemon and verify HTTP 200 on `/` and `/admin`.
