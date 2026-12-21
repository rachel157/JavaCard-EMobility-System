import test from "node:test";
import assert from "node:assert/strict";
import {
  filterBatteries,
  filterCards,
  filterStaff,
  filterStations,
  filterVehicles,
  hasActiveFilter,
} from "./listFilters.ts";

test("filterCards handles status, tier, pinState, stationId, and null stationName", () => {
  const cards = [
    {
      cardUid: "XSM00001",
      customerId: "KH-CG01",
      fullName: "Nguyễn Minh Anh",
      tier: 2,
      status: "ACTIVE",
      hasPin: true,
      pinLocked: false,
      stationId: 1,
      stationName: "Trạm Cầu Giấy",
    },
    {
      cardUid: "XSM00002",
      customerId: "KH-CG02",
      fullName: "Trần Quốc Bảo",
      tier: 1,
      status: "LOCKED",
      hasPin: true,
      pinLocked: true,
      stationId: 1,
      stationName: null,
    },
    {
      cardUid: "XSM00003",
      customerId: "KH-HK01",
      fullName: "Lê Thu Hà",
      tier: 0,
      status: "ACTIVE",
      hasPin: false,
      pinLocked: false,
      stationId: 2,
      stationName: "Trạm Hoàn Kiếm",
    },
  ];

  assert.equal(
    filterCards(cards, { query: "", status: "LOCKED", tier: "ALL", pinState: "LOCKED", stationId: "ALL" }).length,
    1
  );
  assert.equal(
    filterCards(cards, { query: "", status: "ALL", tier: "ALL", pinState: "UNSET", stationId: "ALL" })[0].cardUid,
    "XSM00003"
  );
  assert.equal(
    filterCards(cards, { query: "", status: "ALL", tier: "2", pinState: "SET", stationId: "1" })[0].cardUid,
    "XSM00001"
  );
  assert.equal(
    filterCards(cards, { query: "bảo", status: "ALL", tier: "ALL", pinState: "ALL", stationId: "ALL" })[0].cardUid,
    "XSM00002"
  );
});

test("filterVehicles handles socRange boundaries, stationId, status, and batterySerial query", () => {
  const vehicles = [
    { vehicleId: "EV-01", model: "Evo200", batterySerial: "BAT-01", batterySoc: 29, status: "AVAILABLE", stationId: 1, stationName: "CG" },
    { vehicleId: "EV-02", model: "Feliz S", batterySerial: "BAT-02", batterySoc: 30, status: "RENTED", stationId: 1, stationName: "CG" },
    { vehicleId: "EV-03", model: "Quantum", batterySerial: "BAT-03", batterySoc: 90, status: "MAINTENANCE", stationId: 2, stationName: "HK" },
  ];

  assert.deepEqual(
    filterVehicles(vehicles, { query: "", stationId: "ALL", status: "ALL", socRange: "LOW" }).map((v) => v.vehicleId),
    ["EV-01"]
  );
  assert.deepEqual(
    filterVehicles(vehicles, { query: "", stationId: "ALL", status: "ALL", socRange: "MID" }).map((v) => v.vehicleId),
    ["EV-02"]
  );
  assert.deepEqual(
    filterVehicles(vehicles, { query: "", stationId: "ALL", status: "ALL", socRange: "HIGH" }).map((v) => v.vehicleId),
    ["EV-03"]
  );
  assert.deepEqual(
    filterVehicles(vehicles, { query: "bat-02", stationId: "1", status: "RENTED", socRange: "ALL" }).map((v) => v.vehicleId),
    ["EV-02"]
  );
});

test("filterBatteries handles nearLimitOnly threshold (900) and null vehicleId", () => {
  const batteries = [
    { batterySerial: "BAT-A", stationId: 1, stationName: "CG", soc: 100, status: "AVAILABLE", vehicleId: null, cycleCount: 899 },
    { batterySerial: "BAT-B", stationId: 1, stationName: "CG", soc: 95, status: "AVAILABLE", vehicleId: null, cycleCount: 900 },
    { batterySerial: "BAT-C", stationId: 2, stationName: "HK", soc: 40, status: "IN_USE", vehicleId: "EV-05", cycleCount: 12 },
  ];

  assert.deepEqual(
    filterBatteries(batteries, { query: "", stationId: "ALL", status: "ALL", nearLimitOnly: true }).map((b) => b.batterySerial),
    ["BAT-B"]
  );
  assert.deepEqual(
    filterBatteries(batteries, { query: "ev-05", stationId: "2", status: "IN_USE", nearLimitOnly: false }).map((b) => b.batterySerial),
    ["BAT-C"]
  );
});

test("filterStaff and filterStations filter accurately including null stationId and staffCode", () => {
  const staff = [
    { id: 1, staffCode: "ADM-0001", username: "admin", fullName: "Quản trị", role: "ADMIN", stationId: null, active: true },
    { id: 2, staffCode: "NV-0002", username: "nhanvien", fullName: "Nguyễn A", role: "STAFF", stationId: 1, active: false },
  ];
  assert.deepEqual(
    filterStaff(staff, { query: "NV-0002", role: "STAFF", stationId: "1", active: "LOCKED" }).map((s) => s.id),
    [2]
  );
  assert.deepEqual(
    filterStaff(staff, { query: "", role: "ADMIN", stationId: "ALL", active: "ACTIVE" }).map((s) => s.id),
    [1]
  );

  const stations = [
    { id: 1, code: "ST-01", name: "Cầu Giấy", address: "144 Xuân Thủy", status: "ACTIVE" },
    { id: 2, code: "ST-02", name: "Hoàn Kiếm", address: "12 Đinh Tiên Hoàng", status: "INACTIVE" },
  ];
  assert.deepEqual(
    filterStations(stations, { query: "đinh tiên hoàng", status: "INACTIVE" }).map((s) => s.code),
    ["ST-02"]
  );
});

test("hasActiveFilter detects default vs active filter values", () => {
  assert.equal(hasActiveFilter({ query: "", status: "ALL", nearLimitOnly: false }), false);
  assert.equal(hasActiveFilter({ query: "   ", status: "ALL", nearLimitOnly: false }), false);
  assert.equal(hasActiveFilter({ query: "", status: "LOCKED", nearLimitOnly: false }), true);
  assert.equal(hasActiveFilter({ query: "", status: "ALL", nearLimitOnly: true }), true);
});
