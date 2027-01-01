export type KioskSide = "customer" | "admin";

export interface ApiEnvelope<T> {
  ok: boolean;
  data?: T;
  error?: string;
  fieldErrors?: Record<string, string>;
}

export interface SimCardOption {
  slotId: string;
  cardUid: string;
  label: string;
  active: boolean;
  connected: boolean;
  holderSide: "none" | "customer" | "admin" | string;
  busyByOther: boolean;
}

export interface CardStatus {
  isIssued: boolean;
  hasPin: boolean;
  pinTries: number;
  pinLocked: boolean;
  hasIssuerKey?: boolean;
  authenticated: boolean;
  hasInfo: boolean;
  hasAvatar: boolean;
  avatarUrl?: string | null;
  walletBalance?: number;
  txCounter?: number;
  ecoPoints?: number;
  tier: number;
  tierName: string;
  discountPercent: number;
  rentalStatus: number;
  renting: boolean;
  cardUid: string;
  dbStatus?: string;
  hasPublicKey?: boolean;
  cryptoMode?: string;
}

export interface CustomerInfo {
  tier: number;
  tierName: string;
  discountPercent: number;
  customerId: string;
  fullName: string;
  dob: string;
  idNumber: string;
}

export interface RentalState {
  status: number;
  renting: boolean;
  checkoutTs: number;
  vehicleId: string;
  batterySerial: string;
}

export interface VehicleItem {
  vehicleId: string;
  model: string;
  batterySerial: string;
  batterySoc: number;
  status: "AVAILABLE" | "RENTED" | "MAINTENANCE" | string;
  stationId?: number | null;
  stationName?: string | null;
  currentCardUid?: string | null;
  /** Staff side only — omitted from the customer-side /api/state (PII minimisation). */
  rentedByUid?: string | null;
  rentedByName?: string | null;
  rentedAt: string | null;
}

export interface ChipTxLogItem {
  txType: "TOPUP" | "PAY_RENTAL" | "REDEEM_ECO" | "ECO_REWARD" | string;
  txCounter: number;
  amount: number;
  balanceAfter: number;
  timestamp: number;
}

export interface BatteryItem {
  batterySerial: string;
  stationId: number | null;
  stationName: string | null;
  soc: number;
  status: "AVAILABLE" | "IN_USE" | "CHARGING" | "MAINTENANCE" | string;
  vehicleId: string | null;
  cycleCount: number;
  eligibleForSwap: boolean;
  updatedAt: string | null;
}

export interface KioskState {
  side: KioskSide;
  mode: "sim" | "pcsc";
  connected: boolean;
  blockedBy: "" | "customer" | "admin" | string;
  readers: string[];
  simCards: SimCardOption[];
  activeSlotId: string;
  fleet: VehicleItem[];
  availableBatteries?: BatteryItem[];
  card: CardStatus | null;
  info: CustomerInfo | null;
  rental: RentalState | null;
  chipTxLogs?: ChipTxLogItem[];
}

export interface RentalReceipt {
  vehicleId: string;
  batterySerial: string;
  checkoutTs: number;
  returnTs: number;
  durationSec: number;
  billedMinutes: number;
  tier: number;
  tierName: string;
  discountPercent: number;
  grossFee: number;
  discountAmount: number;
  finalFee: number;
  newBalance?: number;
  txCounter?: number;
  rsaSignature?: string;
  signatureVerified?: boolean;
}

export interface StaffUser {
  id: number;
  staffCode?: string | null;
  username: string;
  fullName: string;
  dob?: string | null;
  phone?: string | null;
  email?: string | null;
  avatarUrl?: string | null;
  role: "ADMIN" | "STAFF";
  stationId: number | null;
  stationCode?: string | null;
  stationName?: string | null;
}

export interface IssuedCardRecord {
  cardUid: string;
  customerId: string;
  fullName: string;
  dob: string;
  idNumber: string;
  tier: number;
  tierName: string;
  puk?: string;
  hasPuk?: boolean;
  hasPublicKey?: boolean;
  hasPin: boolean;
  pinLocked: boolean;
  pinTries: number;
  hasAvatar: boolean;
  avatarUrl?: string | null;
  walletBalance?: number;
  txCounter?: number;
  ecoPoints?: number;
  status: string;
  stationId?: number | null;
  stationName?: string | null;
  issuedAt: string | null;
  inTray: boolean;
  heldBySide: "none" | "customer" | "admin" | string;
}

export interface StaffSnapshot {
  stationId?: number | null;
  stationName?: string | null;
  blockedBy: "" | "customer" | "admin" | string;
  currentUid: string;
  currentCardRecord: IssuedCardRecord | null;
  cards: IssuedCardRecord[];
  fleet: VehicleItem[];
}

export interface StationItem {
  id: number;
  code: string;
  name: string;
  address: string;
  latitude?: number | null;
  longitude?: number | null;
  status: string;
}

export interface StaffAccountItem {
  id: number;
  staffCode?: string | null;
  username: string;
  fullName: string;
  dob?: string | null;
  phone?: string | null;
  email?: string | null;
  avatarUrl?: string | null;
  role: "ADMIN" | "STAFF";
  stationId: number | null;
  stationName: string | null;
  active: boolean;
  createdAt: string | null;
}

export interface AdminVehicleItem {
  vehicleId: string;
  stationId: number | null;
  stationName: string | null;
  model: string;
  batterySerial: string;
  batterySoc: number;
  status: "AVAILABLE" | "RENTED" | "MAINTENANCE" | string;
  currentCardUid: string | null;
  rentedAt: string | null;
}

export interface TripItem {
  id: number;
  customerId: number;
  customerCode: string | null;
  customerName: string | null;
  cardUid: string;
  vehicleId: string;
  batterySerial: string;
  startStationId: number | null;
  startStationName: string | null;
  endStationId: number | null;
  endStationName: string | null;
  checkoutAt: string | null;
  returnAt: string | null;
  durationSec: number | null;
  billedMinutes: number | null;
  tierAtReturn: number | null;
  discountPercent: number | null;
  grossFee: number | null;
  discountAmount: number | null;
  finalFee: number | null;
  status: "ACTIVE" | "COMPLETED" | string;
}

export interface TripsReportSummary {
  totalTrips: number;
  completedTrips: number;
  activeTrips: number;
  totalRevenue: number;
  activeCards: number;
}

export interface TripsReportPagination {
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface TripsReport {
  summary: TripsReportSummary;
  trips: TripItem[];
  pagination?: TripsReportPagination;
}

export interface AuditLogItem {
  id: number;
  cardUid: string | null;
  actorName: string;
  actorRole: string;
  action: string;
  details: string;
  createdAt: string | null;
}

export interface AdminDashboardOverview {
  totalStations: number;
  activeStations: number;
  totalVehicles: number;
  availableVehicles: number;
  rentedVehicles: number;
  maintenanceVehicles: number;
  totalBatteries: number;
  availableBatteries: number;
  chargingBatteries: number;
  inUseBatteries: number;
  maintenanceBatteries: number;
  activeCards: number;
  lockedCards: number;
  totalTrips: number;
  activeTrips: number;
  totalRevenue: number;
}

export interface AdminStationKpi {
  stationId: number;
  code: string;
  name: string;
  status: string;
  vehiclesTotal: number;
  vehiclesAvailable: number;
  vehiclesRented: number;
  vehiclesMaintenance: number;
  batteriesAvailable: number;
  batteriesCharging: number;
  batteriesInUse: number;
  batteriesMaintenance: number;
  activeCards: number;
  totalTrips: number;
  revenue: number;
}

export interface AdminDashboardData {
  overview: AdminDashboardOverview;
  stations: AdminStationKpi[];
}

export interface AdminWalletAuditTx {
  id: number;
  cardUid: string;
  customerCode: string | null;
  customerName: string | null;
  stationId: number | null;
  stationName: string | null;
  txType: "TOPUP" | "PAY_RENTAL" | "REDEEM_ECO" | "ECO_REWARD" | string;
  txCounter: number;
  amount: number;
  balanceBefore: number;
  balanceAfter: number;
  txTimestamp: string | null;
  serverNonceHex: string;
  rsaSignatureBase64: string;
  signatureVerified: boolean;
  /** COMPLETED, PENDING_RECONCILIATION, or RESOLVED after admin reconciliation. */
  status?: "COMPLETED" | "PENDING_RECONCILIATION" | "RESOLVED" | string | null;
}

export interface ResolveReconciliationResult {
  transaction: {
    id: number;
    cardUid: string;
    txType: string;
    txCounter: number;
    status: string;
    signatureVerified: boolean;
  };
  cardUid: string;
  cardStatus: string | null;
  cardUnlocked: boolean;
  remainingPending: boolean;
}

export interface AdminWalletAuditData {
  summary: {
    totalCount: number;
    verifiedCount: number;
    failedCount: number;
    pendingCount?: number;
    totalTopup: number;
    totalPaid: number;
    totalRedeem: number;
  };
  transactions: AdminWalletAuditTx[];
}

export interface IssuerKeyInfo {
  keyName: string;
  algorithm: string;
  keySizeBits: number;
  signatureAlgorithm: string;
  storageProtection: string;
  fingerprintSha256: string;
  publicKeyBase64: string;
  modulusHexPreview: string;
}

export interface AdminSecurityCenterData {
  issuerKey: IssuerKeyInfo;
  sensitiveActions: string[];
  sensitiveAuditCount: number;
  recentSensitiveLogs: AuditLogItem[];
}

export interface CustomerAppProfile {
  id: number;
  customerCode: string;
  fullName: string;
  dob: string;
  idNumber: string;
  phone: string | null;
  email: string | null;
  hasAvatar: boolean;
  avatarUrl?: string | null;
}

export interface CustomerAppCard {
  cardUid: string;
  tier: number;
  tierName: string;
  discountPercent: number;
  hasPin: boolean;
  pinLocked: boolean;
  pinTries: number;
  walletBalance?: number;
  txCounter?: number;
  ecoPoints?: number;
  status: string;
  issuedAt: string | null;
}

export interface CustomerAppTrip {
  id: number;
  cardUid: string;
  vehicleId: string;
  vehicleModel: string;
  batterySerial: string | null;
  startStationName: string;
  endStationName: string | null;
  checkoutAt: string | null;
  returnAt: string | null;
  durationSec: number | null;
  billedMinutes: number | null;
  discountPercent: number | null;
  grossFee: number | null;
  discountAmount: number | null;
  finalFee: number | null;
  status: "ACTIVE" | "COMPLETED" | string;
}

export interface CustomerAppStats {
  totalTrips: number;
  completedTrips: number;
  totalSpent: number;
  totalSaved: number;
  totalWalletBalance?: number;
  totalEcoPoints?: number;
}

export interface WalletTransactionItem {
  id: number;
  cardUid: string;
  txType: "TOPUP" | "PAY_RENTAL" | "REDEEM_ECO" | "ECO_REWARD" | string;
  txCounter: number;
  amount: number;
  balanceBefore: number;
  balanceAfter: number;
  txTimestamp: string;
  rsaSignature: string;
  signatureVerified: boolean;
}

export interface CustomerAppOverview {
  profile: CustomerAppProfile;
  cards: CustomerAppCard[];
  activeRental: CustomerAppTrip | null;
  stats: CustomerAppStats;
}

export interface CustomerStationVehicle {
  vehicleId: string;
  model: string;
  batterySerial: string;
  batterySoc: number;
  status: "AVAILABLE" | "RENTED" | "MAINTENANCE" | string;
}

export interface CustomerStationWithVehicles {
  id: number;
  code: string;
  name: string;
  address: string;
  latitude: number | null;
  longitude: number | null;
  distanceKm?: number | null;
  availableCount: number;
  totalCount: number;
  vehicles: CustomerStationVehicle[];
}
