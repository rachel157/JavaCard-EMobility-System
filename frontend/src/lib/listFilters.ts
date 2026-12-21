import type {
  AdminVehicleItem,
  BatteryItem,
  IssuedCardRecord,
  StaffAccountItem,
  StationItem,
  VehicleItem,
} from "../types/kiosk";

export interface CardFilterState {
  query: string;
  status: string;
  tier: string;
  pinState: string;
  stationId: string;
}

export interface VehicleFilterState {
  query: string;
  stationId: string;
  status: string;
  socRange: string;
}

export interface BatteryFilterState {
  query: string;
  stationId: string;
  status: string;
  nearLimitOnly: boolean;
}

export interface StaffFilterState {
  query: string;
  role: string;
  stationId: string;
  active: string;
}

export interface StationFilterState {
  query: string;
  status: string;
}

export const BATTERY_NEAR_LIMIT_CYCLES = 900;

function norm(value: string | null | undefined): string {
  return (value ?? "").trim().toLowerCase();
}

export function hasActiveFilter(
  values: Record<string, string | boolean>
): boolean {
  return Object.values(values).some((v) => {
    if (typeof v === "boolean") return v;
    const trimmed = v.trim();
    return trimmed !== "" && trimmed !== "ALL";
  });
}

export function filterCards(
  cards: IssuedCardRecord[],
  f: CardFilterState
): IssuedCardRecord[] {
  const q = norm(f.query);
  return cards.filter((c) => {
    if (f.status !== "ALL" && (c.status || "").toUpperCase() !== f.status) {
      return false;
    }
    if (f.tier !== "ALL" && String(c.tier) !== f.tier) {
      return false;
    }
    if (f.pinState === "LOCKED" && !c.pinLocked) {
      return false;
    }
    if (f.pinState === "SET" && (!c.hasPin || c.pinLocked)) {
      return false;
    }
    if (f.pinState === "UNSET" && c.hasPin) {
      return false;
    }
    if (f.stationId !== "ALL" && String(c.stationId ?? "") !== f.stationId) {
      return false;
    }
    if (q) {
      return (
        norm(c.fullName).includes(q) ||
        norm(c.customerId).includes(q) ||
        norm(c.cardUid).includes(q) ||
        norm(c.stationName).includes(q)
      );
    }
    return true;
  });
}

export function filterVehicles<T extends VehicleItem | AdminVehicleItem>(
  vehicles: T[],
  f: VehicleFilterState
): T[] {
  const q = norm(f.query);
  return vehicles.filter((v) => {
    if (f.stationId !== "ALL" && String(v.stationId ?? "") !== f.stationId) {
      return false;
    }
    if (f.status !== "ALL" && (v.status || "").toUpperCase() !== f.status) {
      return false;
    }
    if (f.socRange === "LOW" && !(v.batterySoc < 30)) {
      return false;
    }
    if (f.socRange === "MID" && !(v.batterySoc >= 30 && v.batterySoc < 90)) {
      return false;
    }
    if (f.socRange === "HIGH" && !(v.batterySoc >= 90)) {
      return false;
    }
    if (q) {
      return (
        norm(v.vehicleId).includes(q) ||
        norm(v.model).includes(q) ||
        norm(v.batterySerial).includes(q) ||
        norm(v.stationName).includes(q)
      );
    }
    return true;
  });
}

export function filterBatteries(
  batteries: BatteryItem[],
  f: BatteryFilterState
): BatteryItem[] {
  const q = norm(f.query);
  return batteries.filter((b) => {
    if (f.stationId !== "ALL" && String(b.stationId ?? "") !== f.stationId) {
      return false;
    }
    if (f.status !== "ALL" && (b.status || "").toUpperCase() !== f.status) {
      return false;
    }
    if (f.nearLimitOnly && b.cycleCount < BATTERY_NEAR_LIMIT_CYCLES) {
      return false;
    }
    if (q) {
      return (
        norm(b.batterySerial).includes(q) ||
        norm(b.vehicleId).includes(q) ||
        norm(b.stationName).includes(q)
      );
    }
    return true;
  });
}

export function filterStaff(
  staff: StaffAccountItem[],
  f: StaffFilterState
): StaffAccountItem[] {
  const q = norm(f.query);
  return staff.filter((s) => {
    if (f.role !== "ALL" && (s.role || "").toUpperCase() !== f.role) {
      return false;
    }
    if (f.stationId !== "ALL" && String(s.stationId ?? "") !== f.stationId) {
      return false;
    }
    if (f.active === "ACTIVE" && !s.active) {
      return false;
    }
    if (f.active === "LOCKED" && s.active) {
      return false;
    }
    if (q) {
      return (
        norm(s.username).includes(q) ||
        norm(s.staffCode).includes(q) ||
        norm(s.fullName).includes(q)
      );
    }
    return true;
  });
}

export function filterStations(
  stations: StationItem[],
  f: StationFilterState
): StationItem[] {
  const q = norm(f.query);
  return stations.filter((s) => {
    if (f.status !== "ALL" && (s.status || "").toUpperCase() !== f.status) {
      return false;
    }
    if (q) {
      return (
        norm(s.code).includes(q) ||
        norm(s.name).includes(q) ||
        norm(s.address).includes(q)
      );
    }
    return true;
  });
}
