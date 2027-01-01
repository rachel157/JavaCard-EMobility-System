"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  BatteryCharging,
  Bike,
  CreditCard,
  History,
  LayoutDashboard,
  Loader2,
  MapPin,
  RefreshCw,
  ShieldCheck,
  Users,
} from "lucide-react";
import { Toast, type ToastMessage, type ToastType } from "@/components/Toast";
import { StaffProfileModal } from "@/components/StaffProfileModal";
import { XanhHeader } from "@/components/XanhHeader";
import { CardListTable } from "@/components/admin/CardListTable";
import {
  FleetTable,
  type VehicleUpsertPayload,
} from "@/components/admin/FleetTable";
import {
  StaffManagementPanel,
  type CreateStaffPayload,
  type UpdateStaffPayload,
} from "@/components/admin/StaffManagementPanel";
import { StationDashboardPanel } from "@/components/admin/StationDashboardPanel";
import {
  DEFAULT_WALLET_AUDIT_FILTER,
  SecurityAndWalletPanel,
  type WalletAuditFilterState,
} from "@/components/admin/SecurityAndWalletPanel";
import {
  StationManagementPanel,
  type StationUpsertPayload,
} from "@/components/admin/StationManagementPanel";
import {
  DEFAULT_AUDIT_FILTER,
  DEFAULT_TRIPS_FILTER,
  TripsAndAuditPanel,
  type AuditFilterState,
  type TripsFilterState,
} from "@/components/admin/TripsAndAuditPanel";
import { BatteryCabinetPanel } from "@/components/admin/BatteryCabinetPanel";
import { ApiError, apiRequest, subscribeSync, isSessionExpired } from "@/lib/api";
import type {
  AdminDashboardData,
  AdminSecurityCenterData,
  AdminVehicleItem,
  AdminWalletAuditData,
  AuditLogItem,
  BatteryItem,
  IssuedCardRecord,
  ResolveReconciliationResult,
  StaffAccountItem,
  StaffUser,
  StationItem,
  TripsReport,
} from "@/types/kiosk";

type AdminTab = "overview" | "cards" | "fleet" | "batteries" | "stations" | "staff" | "trips" | "security";

export default function AdminPortalPage() {
  const router = useRouter();

  const [user, setUser] = useState<StaffUser | null>(null);
  const [profileModalOpen, setProfileModalOpen] = useState(false);
  const [authChecking, setAuthChecking] = useState(true);
  const [authError, setAuthError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [activeTab, setActiveTab] = useState<AdminTab>("overview");
  const [dashboard, setDashboard] = useState<AdminDashboardData | null>(null);
  const [allCards, setAllCards] = useState<IssuedCardRecord[]>([]);
  const [oneTimePuk, setOneTimePuk] = useState<{ cardUid: string; puk: string } | null>(null);
  const [stations, setStations] = useState<StationItem[]>([]);
  const [adminVehicles, setAdminVehicles] = useState<AdminVehicleItem[]>([]);
  const [batteries, setBatteries] = useState<BatteryItem[]>([]);
  const [staffList, setStaffList] = useState<StaffAccountItem[]>([]);
  const [tripsReport, setTripsReport] = useState<TripsReport | null>(null);
  const [tripsLoading, setTripsLoading] = useState(false);
  const tripsPageRef = useRef(0);
  const [tripsFilter, setTripsFilter] = useState<TripsFilterState>(DEFAULT_TRIPS_FILTER);
  const tripsFilterRef = useRef<TripsFilterState>(DEFAULT_TRIPS_FILTER);
  const [auditLogs, setAuditLogs] = useState<AuditLogItem[]>([]);
  const [auditLoading, setAuditLoading] = useState(false);
  const [auditFilter, setAuditFilter] = useState<AuditFilterState>(DEFAULT_AUDIT_FILTER);
  const auditFilterRef = useRef<AuditFilterState>(DEFAULT_AUDIT_FILTER);
  const [securityData, setSecurityData] = useState<AdminSecurityCenterData | null>(null);
  const [walletAudit, setWalletAudit] = useState<AdminWalletAuditData | null>(null);
  const [walletLoading, setWalletLoading] = useState(false);
  const [walletFilter, setWalletFilter] = useState<WalletAuditFilterState>(DEFAULT_WALLET_AUDIT_FILTER);
  const walletFilterRef = useRef<WalletAuditFilterState>(DEFAULT_WALLET_AUDIT_FILTER);

  function buildWalletAuditUrl(f: WalletAuditFilterState): string {
    const params = new URLSearchParams();
    if (f.q.trim()) params.set("q", f.q.trim());
    if (f.txType && f.txType !== "ALL") params.set("txType", f.txType);
    if (f.verified && f.verified !== "ALL") params.set("verified", f.verified);
    if (f.from) params.set("from", f.from);
    if (f.to) params.set("to", f.to);
    const qs = params.toString();
    return qs ? `/api/admin/wallet-transactions?${qs}` : "/api/admin/wallet-transactions";
  }

  function buildTripsUrl(page: number, f: TripsFilterState): string {
    const params = new URLSearchParams({ page: String(page), size: "20" });
    if (f.q.trim()) params.set("q", f.q.trim());
    if (f.status && f.status !== "ALL") params.set("status", f.status);
    if (f.from) params.set("from", f.from);
    if (f.to) params.set("to", f.to);
    return `/api/admin/trips?${params.toString()}`;
  }

  function buildAuditUrl(f: AuditFilterState): string {
    const params = new URLSearchParams();
    if (f.q.trim()) params.set("q", f.q.trim());
    if (f.action && f.action !== "ALL") params.set("action", f.action);
    if (f.role && f.role !== "ALL") params.set("role", f.role);
    if (f.from) params.set("from", f.from);
    if (f.to) params.set("to", f.to);
    const qs = params.toString();
    return qs ? `/api/admin/audit-logs?${qs}` : "/api/admin/audit-logs";
  }

  const [toast, setToast] = useState<ToastMessage | null>(null);
  const toastIdRef = useRef(0);

  const showToast = useCallback((type: ToastType, message: string) => {
    toastIdRef.current += 1;
    setToast({ id: toastIdRef.current, type, message });
  }, []);

  const closeToast = useCallback(() => {
    setToast(null);
  }, []);

  const refreshAdminResources = useCallback(
    async (silent = false) => {
      if (!silent) setBusy(true);
      try {
        const [
          dashboardData,
          cardsData,
          stationData,
          vehicleData,
          batteryData,
          staffData,
          tripsData,
          logsData,
          secData,
          walletData,
        ] = await Promise.all([
          apiRequest<AdminDashboardData>("admin", "GET", "/api/admin/dashboard"),
          apiRequest<IssuedCardRecord[]>("admin", "GET", "/api/admin/cards"),
          apiRequest<StationItem[]>("admin", "GET", "/api/admin/stations"),
          apiRequest<AdminVehicleItem[]>("admin", "GET", "/api/admin/vehicles"),
          apiRequest<BatteryItem[]>("admin", "GET", "/api/admin/batteries"),
          apiRequest<StaffAccountItem[]>("admin", "GET", "/api/admin/staff"),
          apiRequest<TripsReport>(
            "admin",
            "GET",
            buildTripsUrl(tripsPageRef.current, tripsFilterRef.current)
          ),
          apiRequest<AuditLogItem[]>(
            "admin",
            "GET",
            buildAuditUrl(auditFilterRef.current)
          ),
          apiRequest<AdminSecurityCenterData>("admin", "GET", "/api/admin/security-center"),
          apiRequest<AdminWalletAuditData>(
            "admin",
            "GET",
            buildWalletAuditUrl(walletFilterRef.current)
          ),
        ]);
        setDashboard(dashboardData);
        setAllCards(cardsData);
        setStations(stationData);
        setAdminVehicles(vehicleData);
        setBatteries(batteryData);
        setStaffList(staffData);
        setTripsReport(tripsData);
        setAuditLogs(logsData);
        setSecurityData(secData);
        setWalletAudit(walletData);
      } catch (err) {
        if (isSessionExpired(err)) {
          router.replace("/admin/login");
          return;
        }
        if (err instanceof ApiError && err.status === 403) {
          router.replace("/staff");
          return;
        }
        if (!silent) {
          showToast(
            "error",
            err instanceof ApiError
              ? err.message
              : "Không thể tải dữ liệu quản trị hệ thống."
          );
        }
      } finally {
        if (!silent) setBusy(false);
      }
    },
    [router, showToast]
  );

  const handleTripsPageChange = useCallback(
    async (nextPage: number) => {
      const safePage = Math.max(0, nextPage);
      setTripsLoading(true);
      try {
        const tripsData = await apiRequest<TripsReport>(
          "admin",
          "GET",
          buildTripsUrl(safePage, tripsFilterRef.current)
        );
        setTripsReport(tripsData);
        tripsPageRef.current = tripsData.pagination?.page ?? safePage;
      } catch (err) {
        if (isSessionExpired(err)) {
          router.replace("/admin/login");
          return;
        }
        showToast(
          "error",
          err instanceof ApiError
            ? err.message
            : "Không thể tải danh sách chuyến đi."
        );
      } finally {
        setTripsLoading(false);
      }
    },
    [router, showToast]
  );

  const handleTripsFilterChange = useCallback(
    async (next: TripsFilterState) => {
      tripsFilterRef.current = next;
      tripsPageRef.current = 0;
      setTripsFilter(next);
      setTripsLoading(true);
      try {
        const tripsData = await apiRequest<TripsReport>(
          "admin",
          "GET",
          buildTripsUrl(0, next)
        );
        setTripsReport(tripsData);
        tripsPageRef.current = tripsData.pagination?.page ?? 0;
      } catch (err) {
        if (isSessionExpired(err)) {
          router.replace("/admin/login");
          return;
        }
        showToast(
          "error",
          err instanceof ApiError
            ? err.message
            : "Không thể lọc danh sách chuyến đi."
        );
      } finally {
        setTripsLoading(false);
      }
    },
    [router, showToast]
  );

  const handleAuditFilterChange = useCallback(
    async (next: AuditFilterState) => {
      auditFilterRef.current = next;
      setAuditFilter(next);
      setAuditLoading(true);
      try {
        const logsData = await apiRequest<AuditLogItem[]>(
          "admin",
          "GET",
          buildAuditUrl(next)
        );
        setAuditLogs(logsData);
      } catch (err) {
        if (isSessionExpired(err)) {
          router.replace("/admin/login");
          return;
        }
        showToast(
          "error",
          err instanceof ApiError
            ? err.message
            : "Không thể lọc nhật ký hệ thống."
        );
      } finally {
        setAuditLoading(false);
      }
    },
    [router, showToast]
  );

  const handleWalletFilterChange = useCallback(
    async (next: WalletAuditFilterState) => {
      walletFilterRef.current = next;
      setWalletFilter(next);
      setWalletLoading(true);
      try {
        const walletData = await apiRequest<AdminWalletAuditData>(
          "admin",
          "GET",
          buildWalletAuditUrl(next)
        );
        setWalletAudit(walletData);
      } catch (err) {
        if (isSessionExpired(err)) {
          router.replace("/admin/login");
          return;
        }
        showToast(
          "error",
          err instanceof ApiError
            ? err.message
            : "Không thể lọc giao dịch ví."
        );
      } finally {
        setWalletLoading(false);
      }
    },
    [router, showToast]
  );

  const bootstrapSession = useCallback(async () => {
    setAuthChecking(true);
    setAuthError(null);
    try {
      const me = await apiRequest<StaffUser>("admin", "GET", "/api/auth/me");
      if (me.role !== "ADMIN") {
        router.replace("/staff");
        return;
      }
      setUser(me);
      setAuthChecking(false);
      await refreshAdminResources(true);
    } catch (err) {
      if (isSessionExpired(err)) {
        router.replace("/admin/login");
        return;
      }
      const message =
        err instanceof ApiError
          ? err.message
          : "Không thể kết nối máy chủ để xác thực phiên quản trị.";
      setAuthError(message);
      setAuthChecking(false);
    }
  }, [refreshAdminResources, router]);

  useEffect(() => {
    void bootstrapSession();
  }, [bootstrapSession]);

  useEffect(() => {
    if (!user) return;
    const unsubscribe = subscribeSync("admin", () => {
      void refreshAdminResources(true);
    });
    const handleFocus = () => {
      void refreshAdminResources(true);
    };
    window.addEventListener("focus", handleFocus);
    return () => {
      unsubscribe();
      window.removeEventListener("focus", handleFocus);
    };
  }, [user, refreshAdminResources]);

  async function handleLogout() {
    setBusy(true);
    try {
      await apiRequest<boolean>("admin", "POST", "/api/auth/logout");
      router.replace("/admin/login");
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể đăng xuất."
      );
      setBusy(false);
    }
  }

  async function handleCreateVehicle(payload: VehicleUpsertPayload) {
    await apiRequest<AdminVehicleItem>(
      "admin",
      "POST",
      "/api/admin/vehicles",
      payload
    );
    await refreshAdminResources(true);
    showToast("success", `Đã thêm xe điện ${payload.vehicleId} vào hệ thống.`);
  }

  async function handleUpdateVehicle(
    vehicleId: string,
    payload: VehicleUpsertPayload
  ) {
    await apiRequest<AdminVehicleItem>(
      "admin",
      "PUT",
      `/api/admin/vehicles/${encodeURIComponent(vehicleId)}`,
      payload
    );
    await refreshAdminResources(true);
    showToast("success", `Đã cập nhật trạng thái xe ${vehicleId}.`);
  }

  async function handleTransferVehicle(
    vehicleId: string,
    targetStationId: number
  ) {
    await apiRequest<AdminVehicleItem>(
      "admin",
      "POST",
      `/api/admin/vehicles/${encodeURIComponent(vehicleId)}/transfer`,
      { targetStationId }
    );
    await refreshAdminResources(true);
    const targetName =
      stations.find((s) => s.id === targetStationId)?.name ?? `#${targetStationId}`;
    showToast("success", `Đã điều chuyển xe ${vehicleId} sang ${targetName}.`);
  }

  async function handleCreateBattery(payload: {
    batterySerial: string;
    stationId?: number | null;
    soc: number;
  }) {
    await apiRequest("admin", "POST", "/api/admin/batteries", payload);
    await refreshAdminResources(true);
    showToast("success", `Đã thêm pin ${payload.batterySerial} vào tủ sạc.`);
  }

  async function handleChargeBattery(serial: string) {
    await apiRequest("admin", "POST", `/api/admin/batteries/${encodeURIComponent(serial)}/charge`);
    await refreshAdminResources(true);
    showToast("success", `Đã sạc đầy pin ${serial} lên 100%.`);
  }

  async function handleToggleBatteryMaintenance(serial: string, maintenance: boolean) {
    await apiRequest("admin", "PATCH", `/api/admin/batteries/${encodeURIComponent(serial)}/maintenance`, { maintenance });
    await refreshAdminResources(true);
    showToast("info", maintenance ? `Đã chuyển pin ${serial} sang Bảo trì.` : `Đã mở lại pin ${serial}.`);
  }

  async function handleTransferBattery(serial: string, targetStationId: number) {
    await apiRequest(
      "admin",
      "POST",
      `/api/admin/batteries/${encodeURIComponent(serial)}/transfer`,
      { targetStationId }
    );
    await refreshAdminResources(true);
    const targetName =
      stations.find((s) => s.id === targetStationId)?.name ?? `#${targetStationId}`;
    showToast("success", `Đã điều chuyển pin ${serial} sang ${targetName}.`);
  }

  async function handleCreateStation(payload: StationUpsertPayload) {
    await apiRequest<StationItem>(
      "admin",
      "POST",
      "/api/admin/stations",
      payload
    );
    await refreshAdminResources(true);
    showToast("success", `Đã thêm trạm ${payload.name} thành công.`);
  }

  async function handleUpdateStation(
    id: number,
    payload: StationUpsertPayload
  ) {
    await apiRequest<StationItem>(
      "admin",
      "PUT",
      `/api/admin/stations/${id}`,
      payload
    );
    await refreshAdminResources(true);
    showToast("success", "Đã cập nhật thông tin trạm thành công.");
  }

  async function handleCreateStaff(payload: CreateStaffPayload) {
    await apiRequest<StaffAccountItem>(
      "admin",
      "POST",
      "/api/admin/staff",
      payload
    );
    await refreshAdminResources(true);
    showToast("success", `Đã tạo tài khoản ${payload.username} thành công.`);
  }

  async function handleUpdateStaff(id: number, payload: UpdateStaffPayload) {
    await apiRequest<StaffAccountItem>(
      "admin",
      "PUT",
      `/api/admin/staff/${id}`,
      payload
    );
    await refreshAdminResources(true);
    showToast("success", "Đã cập nhật thông tin & trạm phụ trách nhân sự.");
  }

  async function handleResetStaffPassword(id: number, newPassword: string) {
    await apiRequest<boolean>(
      "admin",
      "POST",
      `/api/admin/staff/${id}/reset-password`,
      { newPassword }
    );
    await refreshAdminResources(true);
    showToast("success", "Đã đặt lại mật khẩu nhân sự thành công.");
  }

  async function handleAdminLockCard(cardUid: string) {
    await apiRequest("admin", "POST", `/api/admin/cards/${encodeURIComponent(cardUid)}/lock`);
    await refreshAdminResources(true);
    showToast("info", `Đã khóa thẻ ${cardUid}.`);
  }

  async function handleAdminUnlockCard(cardUid: string) {
    await apiRequest("admin", "POST", `/api/admin/cards/${encodeURIComponent(cardUid)}/unlock`);
    await refreshAdminResources(true);
    showToast("success", `Đã mở khóa thẻ ${cardUid}.`);
  }

  async function handleAdminDeleteCard(cardUid: string) {
    await apiRequest("admin", "DELETE", `/api/admin/cards/${encodeURIComponent(cardUid)}`);
    await refreshAdminResources(true);
    showToast("success", `Đã thu hồi (xóa) thẻ ${cardUid}.`);
  }

  async function handleAdminResetPuk(cardUid: string, staffPassword: string) {
    const res = await apiRequest<{ cardUid: string; newPukOnce: string }>(
      "admin",
      "POST",
      `/api/admin/cards/${encodeURIComponent(cardUid)}/reset-puk`,
      { staffPassword }
    );
    setOneTimePuk({ cardUid: res.cardUid, puk: res.newPukOnce });
    await refreshAdminResources(true);
    showToast("success", `Đã cấp lại mã PUK mới cho thẻ ${res.cardUid} (chỉ hiển thị 1 lần).`);
  }

  async function handleAdminRestoreVirtualCard(cardUid: string, pin: string) {
    const res = await apiRequest<{
      slotId: string;
      pinConfigured: boolean;
      tempPin?: string | null;
    }>(
      "admin",
      "POST",
      `/api/admin/cards/${encodeURIComponent(cardUid)}/restore-virtual`,
      { pin }
    );
    await refreshAdminResources(true);
    showToast(
      "success",
      res.pinConfigured && res.tempPin
        ? `Đã khôi phục phôi thẻ ảo ${cardUid} (${res.slotId}) với PIN tạm ${res.tempPin} — sẵn sàng quẹt tại Kiosk!`
        : `Đã khôi phục phôi thẻ ảo ${cardUid} (${res.slotId}). Khách có thể tạo mã PIN mới tại Kiosk.`
    );
  }

  async function handleResolveReconciliation(
    txId: number,
    note: string,
    unlockCard: boolean
  ) {
    const res = await apiRequest<ResolveReconciliationResult>(
      "admin",
      "POST",
      `/api/admin/wallet-transactions/${txId}/resolve`,
      { note, unlockCard }
    );
    await refreshAdminResources(true);
    if (res.cardUnlocked) {
      showToast(
        "success",
        `Đã chốt đối soát GD #${res.transaction.txCounter} và mở khóa lại thẻ ${res.cardUid}.`
      );
    } else if (res.remainingPending) {
      showToast(
        "info",
        `Đã chốt đối soát GD #${res.transaction.txCounter}. Thẻ ${res.cardUid} vẫn đang khóa vì còn giao dịch chờ đối soát khác.`
      );
    } else {
      showToast(
        "success",
        `Đã chốt đối soát GD #${res.transaction.txCounter} cho thẻ ${res.cardUid} (giữ nguyên trạng thái thẻ).`
      );
    }
  }

  async function handleToggleStaffStatus(id: number, active: boolean) {
    try {
      await apiRequest<StaffAccountItem>(
        "admin",
        "PATCH",
        `/api/admin/staff/${id}/status`,
        { active }
      );
      await refreshAdminResources(true);
      showToast(
        "success",
        active
          ? "Đã mở khóa tài khoản nhân sự."
          : "Đã khóa tài khoản nhân sự."
      );
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError
          ? err.message
          : "Không thể cập nhật trạng thái tài khoản."
      );
    }
  }

  if (authChecking) {
    return (
      <div className="flex min-h-screen flex-col items-center justify-center bg-[#F5F7F9]">
        <Loader2 className="h-8 w-8 animate-spin text-[#00B5AD]" />
        <p className="mt-3 text-sm font-medium text-[#475569]">
          Đang kiểm tra phiên quản trị...
        </p>
      </div>
    );
  }

  if (!user) {
    if (!authError) {
      return null;
    }
    return (
      <div className="flex min-h-screen items-center justify-center bg-[#F5F7F9] px-4">
        <div className="w-full max-w-md rounded-2xl border border-[#E2E8F0] bg-white p-6 text-center shadow-xs">
          <ShieldCheck className="mx-auto h-9 w-9 text-[#D97706]" />
          <h1 className="mt-3 text-base font-bold text-[#0F172A]">
            Không thể kết nối Cổng Quản trị
          </h1>
          <p className="mt-1.5 text-xs leading-relaxed text-[#64748B]">
            {authError}
          </p>
          <div className="mt-5 flex items-center justify-center gap-2.5">
            <button
              type="button"
              onClick={() => void bootstrapSession()}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white hover:bg-[#009B94]"
            >
              <RefreshCw className="h-3.5 w-3.5" />
              <span>Thử lại</span>
            </button>
            <Link
              href="/admin/login"
              className="inline-flex h-9 items-center rounded-xl border border-[#E2E8F0] bg-white px-4 text-xs font-semibold text-[#475569] hover:bg-[#F8FAFC]"
            >
              Trang đăng nhập
            </Link>
          </div>
        </div>
      </div>
    );
  }

  return (
    <div className="min-h-screen bg-[#F5F7F9] pb-14">
      <XanhHeader
        scopeLabel="Quản Trị Viên"
        user={user}
        onOpenProfile={() => setProfileModalOpen(true)}
        onLogout={() => void handleLogout()}
      >
        <Link
          href="/staff"
          className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#00B5AD]/40 bg-[#E6F8F7] px-3.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0]"
        >
          <CreditCard className="h-3.5 w-3.5" />
          <span>Mở Quầy Nhân Viên</span>
        </Link>
      </XanhHeader>

      <main className="mx-auto max-w-7xl px-4 pt-6 sm:px-6">
        <nav
          aria-label="Danh mục quản trị hệ thống"
          className="mb-6 flex flex-wrap items-center justify-between gap-3 border-b border-[#E2E8F0] pb-3"
        >
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={() => setActiveTab("overview")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                activeTab === "overview"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <LayoutDashboard className="h-4 w-4" />
              <span>Tổng quan</span>
            </button>

            <button
              type="button"
              onClick={() => setActiveTab("cards")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                activeTab === "cards"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <CreditCard className="h-4 w-4" />
              <span>Quản lý thẻ ({allCards.length})</span>
            </button>

            <button
              type="button"
              onClick={() => setActiveTab("fleet")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                activeTab === "fleet"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <Bike className="h-4 w-4" />
              <span>Quản lý đội xe</span>
            </button>

            <button
              type="button"
              onClick={() => setActiveTab("batteries")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                activeTab === "batteries"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <BatteryCharging className="h-4 w-4" />
              <span>Kho pin ({batteries.length})</span>
            </button>

            <button
              type="button"
              onClick={() => setActiveTab("stations")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                activeTab === "stations"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <MapPin className="h-4 w-4" />
              <span>Quản lý trạm</span>
            </button>

            <button
              type="button"
              onClick={() => setActiveTab("staff")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                activeTab === "staff"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <Users className="h-4 w-4" />
              <span>Quản lý nhân viên</span>
            </button>

            <button
              type="button"
              onClick={() => setActiveTab("trips")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                activeTab === "trips"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <History className="h-4 w-4" />
              <span>Lịch sử &amp; Nhật ký</span>
            </button>

            <button
              type="button"
              onClick={() => setActiveTab("security")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                activeTab === "security"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <ShieldCheck className="h-4 w-4" />
              <span>Ví &amp; Bảo mật</span>
            </button>
          </div>

          <button
            type="button"
            disabled={busy}
            onClick={() => void refreshAdminResources(false)}
            className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79] disabled:opacity-60"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${busy ? "animate-spin" : ""}`} />
            <span>Làm mới</span>
          </button>
        </nav>

        {activeTab === "overview" && (
          <StationDashboardPanel
            dashboard={dashboard}
            onNavigateTab={(tab) => setActiveTab(tab)}
          />
        )}

        {activeTab === "cards" && (
          <div className="space-y-4">
            {oneTimePuk && (
              <div className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border-2 border-[#F59E0B]/50 bg-[#FFFBEB] px-5 py-3.5 text-xs">
                <div>
                  <p className="font-bold text-[#92400E]">
                    Mã PUK mới cấp lại 1 lần cho thẻ {oneTimePuk.cardUid}
                  </p>
                  <p className="mt-1 flex items-center gap-2 text-[#B45309]">
                    <span>Vui lòng lưu lại ngay (chỉ hiển thị 1 lần duy nhất):</span>
                    <span className="rounded-lg bg-white px-3 py-1 font-mono text-sm font-extrabold tracking-widest text-[#0F172A] ring-1 ring-[#F59E0B]/40">
                      {oneTimePuk.puk}
                    </span>
                  </p>
                </div>
                <button
                  type="button"
                  onClick={() => setOneTimePuk(null)}
                  className="rounded-lg border border-[#F59E0B]/40 bg-white px-3 py-1.5 text-xs font-semibold text-[#92400E] hover:bg-[#FEF3C7]"
                >
                  Đã lưu, ẩn mã
                </button>
              </div>
            )}
            <CardListTable
              cards={allCards}
              stations={stations}
              showStationColumn={true}
              busy={busy}
              onResetPuk={handleAdminResetPuk}
              onRestoreVirtualCard={handleAdminRestoreVirtualCard}
              onLockCard={handleAdminLockCard}
              onUnlockCard={handleAdminUnlockCard}
              onDeleteCard={handleAdminDeleteCard}
            />
          </div>
        )}

        {activeTab === "fleet" && (
          <FleetTable
            vehicles={adminVehicles}
            stations={stations}
            isAdmin={true}
            busy={busy}
            onCreateVehicle={handleCreateVehicle}
            onUpdateVehicle={handleUpdateVehicle}
            onTransferVehicle={handleTransferVehicle}
          />
        )}

        {activeTab === "batteries" && (
          <BatteryCabinetPanel
            batteries={batteries}
            stations={stations}
            showStationSelect={true}
            busy={busy}
            onCreateBattery={handleCreateBattery}
            onChargeFull={handleChargeBattery}
            onToggleMaintenance={handleToggleBatteryMaintenance}
            onTransferBattery={handleTransferBattery}
          />
        )}

        {activeTab === "stations" && (
          <StationManagementPanel
            stations={stations}
            busy={busy}
            onCreateStation={handleCreateStation}
            onUpdateStation={handleUpdateStation}
          />
        )}

        {activeTab === "staff" && (
          <StaffManagementPanel
            staffList={staffList}
            stations={stations}
            currentUserId={user.id}
            busy={busy}
            onCreateStaff={handleCreateStaff}
            onToggleStaffStatus={handleToggleStaffStatus}
            onUpdateStaff={handleUpdateStaff}
            onResetStaffPassword={handleResetStaffPassword}
          />
        )}

        {activeTab === "trips" && (
          <TripsAndAuditPanel
            tripsReport={tripsReport}
            auditLogs={auditLogs}
            tripsLoading={tripsLoading}
            auditLoading={auditLoading}
            tripsFilter={tripsFilter}
            auditFilter={auditFilter}
            onTripsPageChange={handleTripsPageChange}
            onTripsFilterChange={handleTripsFilterChange}
            onAuditFilterChange={handleAuditFilterChange}
          />
        )}

        {activeTab === "security" && (
          <SecurityAndWalletPanel
            securityData={securityData}
            walletAudit={walletAudit}
            walletLoading={walletLoading}
            walletFilter={walletFilter}
            onWalletFilterChange={handleWalletFilterChange}
            onResolveReconciliation={handleResolveReconciliation}
          />
        )}
      </main>

      <StaffProfileModal
        open={profileModalOpen}
        user={user}
        onClose={() => setProfileModalOpen(false)}
        onUserUpdated={(updated) => {
          setUser(updated);
          void refreshAdminResources(true);
        }}
      />

      <Toast toast={toast} onClose={closeToast} />
    </div>
  );
}
