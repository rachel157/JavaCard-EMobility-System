"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  BatteryCharging,
  Bike,
  CreditCard,
  History,
  Loader2,
  MapPin,
  RefreshCw,
  Users,
} from "lucide-react";
import { Toast, type ToastMessage, type ToastType } from "@/components/Toast";
import { StaffProfileModal } from "@/components/StaffProfileModal";
import { XanhHeader } from "@/components/XanhHeader";
import {
  FleetTable,
  type VehicleUpsertPayload,
} from "@/components/admin/FleetTable";
import {
  StaffManagementPanel,
  type CreateStaffPayload,
} from "@/components/admin/StaffManagementPanel";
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
import { ApiError, apiRequest, subscribeSync } from "@/lib/api";
import type {
  AdminVehicleItem,
  AuditLogItem,
  BatteryItem,
  StaffAccountItem,
  StaffUser,
  StationItem,
  TripsReport,
} from "@/types/kiosk";

type AdminTab = "fleet" | "batteries" | "stations" | "staff" | "trips";

export default function AdminPortalPage() {
  const router = useRouter();

  const [user, setUser] = useState<StaffUser | null>(null);
  const [profileModalOpen, setProfileModalOpen] = useState(false);
  const [authChecking, setAuthChecking] = useState(true);
  const [busy, setBusy] = useState(false);

  const [activeTab, setActiveTab] = useState<AdminTab>("fleet");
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
        const [stationData, vehicleData, batteryData, staffData, tripsData, logsData] =
          await Promise.all([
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
          ]);
        setStations(stationData);
        setAdminVehicles(vehicleData);
        setBatteries(batteryData);
        setStaffList(staffData);
        setTripsReport(tripsData);
        setAuditLogs(logsData);
      } catch (err) {
        if (err instanceof ApiError && err.status === 401) {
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
        if (err instanceof ApiError && err.status === 401) {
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
        if (err instanceof ApiError && err.status === 401) {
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
        if (err instanceof ApiError && err.status === 401) {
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

  useEffect(() => {
    let active = true;
    async function bootstrap() {
      try {
        const me = await apiRequest<StaffUser>("admin", "GET", "/api/auth/me");
        if (!active) return;
        if (me.role !== "ADMIN") {
          router.replace("/staff");
          return;
        }
        setUser(me);
        setAuthChecking(false);
        await refreshAdminResources(true);
      } catch (err) {
        if (!active) return;
        if (err instanceof ApiError && err.status === 401) {
          router.replace("/admin/login");
          return;
        }
        setAuthChecking(false);
        showToast(
          "error",
          err instanceof ApiError
            ? err.message
            : "Không thể xác thực phiên đăng nhập."
        );
      }
    }
    void bootstrap();
    return () => {
      active = false;
    };
  }, [refreshAdminResources, router, showToast]);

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
    return null;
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
