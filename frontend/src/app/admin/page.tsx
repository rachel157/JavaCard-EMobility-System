"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  AlertTriangle,
  ArrowRight,
  Bike,
  CheckCircle2,
  CreditCard,
  History,
  Loader2,
  Plug,
  Plus,
  RefreshCw,
  Users,
} from "lucide-react";
import { CardConnectionBar } from "@/components/CardConnectionBar";
import { Toast, type ToastMessage, type ToastType } from "@/components/Toast";
import { XanhHeader } from "@/components/XanhHeader";
import {
  CardIssuancePanel,
  type IssueCardPayload,
} from "@/components/admin/CardIssuancePanel";
import { CardListTable } from "@/components/admin/CardListTable";
import { CardSupportPanel } from "@/components/admin/CardSupportPanel";
import {
  FleetTable,
  type VehicleUpsertPayload,
} from "@/components/admin/FleetTable";
import {
  StaffManagementPanel,
  type CreateStaffPayload,
} from "@/components/admin/StaffManagementPanel";
import { TripsAndAuditPanel } from "@/components/admin/TripsAndAuditPanel";
import { ApiError, apiRequest, subscribeSync, uploadAvatar } from "@/lib/api";
import type {
  AdminVehicleItem,
  AuditLogItem,
  IssuedCardRecord,
  KioskState,
  StaffAccountItem,
  StaffSnapshot,
  StaffUser,
  StationItem,
  TripsReport,
} from "@/types/kiosk";

type AdminTab = "cards" | "fleet" | "staff" | "trips";

interface IssueCardResponse {
  issued: IssuedCardRecord;
  state: KioskState;
  admin: StaffSnapshot;
}

interface StaffCardActionResponse {
  state: KioskState;
  admin: StaffSnapshot;
}

export default function AdminPortalPage() {
  const router = useRouter();

  const [user, setUser] = useState<StaffUser | null>(null);
  const [authChecking, setAuthChecking] = useState(true);

  const [state, setState] = useState<KioskState | null>(null);
  const [snapshot, setSnapshot] = useState<StaffSnapshot | null>(null);
  const [selectedReader, setSelectedReader] = useState("");
  const [busy, setBusy] = useState(false);

  const [activeTab, setActiveTab] = useState<AdminTab>("cards");
  const [issuedBanner, setIssuedBanner] = useState<IssuedCardRecord | null>(
    null
  );
  const [prefilledPuk, setPrefilledPuk] = useState("");
  const [prefillVersion, setPrefillVersion] = useState(0);
  const [avatarVersion, setAvatarVersion] = useState(1);

  // ADMIN-only data
  const [stations, setStations] = useState<StationItem[]>([]);
  const [adminVehicles, setAdminVehicles] = useState<AdminVehicleItem[]>([]);
  const [staffList, setStaffList] = useState<StaffAccountItem[]>([]);
  const [tripsReport, setTripsReport] = useState<TripsReport | null>(null);
  const [auditLogs, setAuditLogs] = useState<AuditLogItem[]>([]);

  const [toast, setToast] = useState<ToastMessage | null>(null);
  const toastIdRef = useRef(0);

  const isAdmin = user?.role === "ADMIN";

  const showToast = useCallback((type: ToastType, message: string) => {
    toastIdRef.current += 1;
    setToast({ id: toastIdRef.current, type, message });
  }, []);

  const closeToast = useCallback(() => {
    setToast(null);
  }, []);

  const applyKioskState = useCallback((next: KioskState) => {
    setState(next);
    if (next.readers && next.readers.length > 0) {
      setSelectedReader((prev) =>
        prev && next.readers.includes(prev) ? prev : next.readers[0]
      );
    }
  }, []);

  const refreshAdminResources = useCallback(async (role: "ADMIN" | "STAFF") => {
    if (role !== "ADMIN") return;
    const [stationData, vehicleData, staffData, tripsData, logsData] =
      await Promise.all([
        apiRequest<StationItem[]>("admin", "GET", "/api/admin/stations"),
        apiRequest<AdminVehicleItem[]>("admin", "GET", "/api/admin/vehicles"),
        apiRequest<StaffAccountItem[]>("admin", "GET", "/api/admin/staff"),
        apiRequest<TripsReport>("admin", "GET", "/api/admin/trips"),
        apiRequest<AuditLogItem[]>("admin", "GET", "/api/admin/audit-logs"),
      ]);
    setStations(stationData);
    setAdminVehicles(vehicleData);
    setStaffList(staffData);
    setTripsReport(tripsData);
    setAuditLogs(logsData);
  }, []);

  const refreshAll = useCallback(
    async (role: "ADMIN" | "STAFF", silent = false) => {
      if (!silent) setBusy(true);
      try {
        const [kioskState, staffSnapshot] = await Promise.all([
          apiRequest<KioskState>("admin", "GET", "/api/state"),
          apiRequest<StaffSnapshot>("admin", "GET", "/api/staff/cards"),
        ]);
        applyKioskState(kioskState);
        setSnapshot(staffSnapshot);
        await refreshAdminResources(role);
      } catch (err) {
        if (err instanceof ApiError && err.status === 401) {
          router.replace("/admin/login");
          return;
        }
        if (!silent) {
          showToast(
            "error",
            err instanceof ApiError
              ? err.message
              : "Không thể tải dữ liệu quầy vận hành."
          );
        }
      } finally {
        if (!silent) setBusy(false);
      }
    },
    [applyKioskState, refreshAdminResources, router, showToast]
  );

  // Check authentication on mount
  useEffect(() => {
    let active = true;
    async function bootstrap() {
      try {
        const me = await apiRequest<StaffUser>("admin", "GET", "/api/auth/me");
        if (!active) return;
        setUser(me);
        setAuthChecking(false);
        await refreshAll(me.role, true);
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
  }, [refreshAll, router, showToast]);

  // Cross-tab sync & window focus refresh
  useEffect(() => {
    if (!user) return;
    const role = user.role;

    const unsubscribe = subscribeSync("admin", () => {
      void refreshAll(role, true);
    });

    const handleFocus = () => {
      void refreshAll(role, true);
    };
    window.addEventListener("focus", handleFocus);

    return () => {
      unsubscribe();
      window.removeEventListener("focus", handleFocus);
    };
  }, [user, refreshAll]);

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

  async function handleChangeMode(mode: "sim" | "pcsc") {
    setBusy(true);
    try {
      const next = await apiRequest<KioskState>(
        "admin",
        "POST",
        "/api/card/mode",
        { mode }
      );
      applyKioskState(next);
      setIssuedBanner(null);
      if (user) await refreshAll(user.role, true);
      showToast(
        "info",
        mode === "sim"
          ? "Đã chuyển sang chế độ Thẻ ảo."
          : "Đã chuyển sang chế độ Đầu đọc thẻ."
      );
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể đổi chế độ kết nối."
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleSelectSim(slotId: string) {
    setBusy(true);
    try {
      const next = await apiRequest<KioskState>(
        "admin",
        "POST",
        "/api/card/select-sim",
        { slotId }
      );
      applyKioskState(next);
      setIssuedBanner(null);
      if (user) await refreshAll(user.role, true);
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể chọn thẻ."
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleConnect() {
    setBusy(true);
    try {
      const body =
        state?.mode === "pcsc" && selectedReader
          ? { reader: selectedReader }
          : undefined;
      const next = await apiRequest<KioskState>(
        "admin",
        "POST",
        "/api/card/connect",
        body
      );
      applyKioskState(next);
      if (user) await refreshAll(user.role, true);
      showToast("success", "Đã kết nối thẻ tại quầy vận hành.");
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể cắm thẻ."
      );
      if (user) await refreshAll(user.role, true);
    } finally {
      setBusy(false);
    }
  }

  async function handleDisconnect() {
    setBusy(true);
    try {
      const next = await apiRequest<KioskState>(
        "admin",
        "POST",
        "/api/card/disconnect"
      );
      applyKioskState(next);
      setIssuedBanner(null);
      if (user) await refreshAll(user.role, true);
      showToast("info", "Đã rút thẻ khỏi quầy.");
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể rút thẻ."
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleAddNewBlankCard() {
    setBusy(true);
    try {
      const next = await apiRequest<KioskState>(
        "admin",
        "POST",
        "/api/card/reset"
      );
      applyKioskState(next);
      setIssuedBanner(null);
      setPrefilledPuk("");
      if (user) await refreshAll(user.role, true);
      showToast(
        "success",
        "Đã thêm thẻ mới chưa phát hành. Bạn có thể điền thông tin để cấp thẻ."
      );
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể thêm thẻ mới."
      );
    } finally {
      setBusy(false);
    }
  }

  async function handlePlugCardFromList(cardUid: string) {
    setBusy(true);
    try {
      await apiRequest<KioskState>("admin", "POST", "/api/card/select-sim", {
        cardUid,
      });
      const connectedState = await apiRequest<KioskState>(
        "admin",
        "POST",
        "/api/card/connect"
      );
      applyKioskState(connectedState);
      setIssuedBanner(null);
      if (user) await refreshAll(user.role, true);
      showToast("success", `Đã cắm thẻ ${cardUid} vào quầy.`);
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể cắm thẻ đã chọn."
      );
      if (user) await refreshAll(user.role, true);
    } finally {
      setBusy(false);
    }
  }

  async function handleIssueCard(
    payload: IssueCardPayload,
    avatarFile: File | null
  ) {
    const res = await apiRequest<IssueCardResponse>(
      "admin",
      "POST",
      "/api/staff/issue",
      payload
    );

    let nextState = res.state;
    if (avatarFile) {
      try {
        nextState = await uploadAvatar("admin", avatarFile);
        setAvatarVersion((v) => v + 1);
      } catch (avatarErr) {
        showToast(
          "info",
          avatarErr instanceof ApiError
            ? `Đã phát hành thẻ thành công, nhưng chưa tải được ảnh đại diện: ${avatarErr.message}`
            : "Đã phát hành thẻ thành công, nhưng chưa tải được ảnh đại diện."
        );
      }
    }

    applyKioskState(nextState);
    setSnapshot(res.admin);
    setIssuedBanner(res.issued);
    setPrefilledPuk(res.issued.puk);
    setPrefillVersion((v) => v + 1);

    if (user) {
      await refreshAll(user.role, true);
    }
    showToast(
      "success",
      `Phát hành thẻ ${res.issued.cardUid} cho ${res.issued.fullName} thành công!`
    );
  }

  async function handleUnblockPin(puk: string) {
    const res = await apiRequest<StaffCardActionResponse>(
      "admin",
      "POST",
      "/api/staff/unblock",
      { puk }
    );
    applyKioskState(res.state);
    setSnapshot(res.admin);
    if (user) await refreshAdminResources(user.role);
    showToast(
      "success",
      "Đã mở khóa và đặt lại PIN thành công! Khách hàng có thể tạo mã PIN mới tại trạm."
    );
  }

  async function handleUpdateTier(tier: number, puk: string) {
    const res = await apiRequest<StaffCardActionResponse>(
      "admin",
      "POST",
      "/api/staff/tier",
      { tier, puk }
    );
    applyKioskState(res.state);
    setSnapshot(res.admin);
    if (user) await refreshAdminResources(user.role);
    showToast("success", "Đã cập nhật gói thành viên cho thẻ thành công.");
  }

  async function handleCreateVehicle(payload: VehicleUpsertPayload) {
    await apiRequest<AdminVehicleItem>(
      "admin",
      "POST",
      "/api/admin/vehicles",
      payload
    );
    if (user) await refreshAll(user.role, true);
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
    if (user) await refreshAll(user.role, true);
    showToast("success", `Đã cập nhật trạng thái xe ${vehicleId}.`);
  }

  async function handleCreateStaff(payload: CreateStaffPayload) {
    await apiRequest<StaffAccountItem>(
      "admin",
      "POST",
      "/api/admin/staff",
      payload
    );
    if (user) await refreshAdminResources(user.role);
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
      if (user) await refreshAdminResources(user.role);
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
          Đang kiểm tra phiên đăng nhập...
        </p>
      </div>
    );
  }

  if (!user) {
    return null;
  }

  const card = state?.card ?? null;
  const activeSim = state?.simCards?.find(
    (s) => s.slotId === state.activeSlotId
  );
  const isBlockedByCustomer =
    !state?.connected &&
    (Boolean(state?.blockedBy) ||
      Boolean(snapshot?.blockedBy) ||
      Boolean(activeSim?.busyByOther));

  const cards = snapshot?.cards ?? [];
  const staffFleet = snapshot?.fleet ?? state?.fleet ?? [];

  return (
    <div className="min-h-screen bg-[#F5F7F9] pb-14">
      <XanhHeader
        scopeLabel={isAdmin ? "Quản Trị Viên" : "Quầy Nhân Viên"}
        user={user}
        onLogout={() => void handleLogout()}
      >
        <CardConnectionBar
          state={state}
          selectedReader={selectedReader}
          onSelectReader={setSelectedReader}
          onChangeMode={(mode) => void handleChangeMode(mode)}
          onSelectSim={(slotId) => void handleSelectSim(slotId)}
          onConnect={() => void handleConnect()}
          onDisconnect={() => void handleDisconnect()}
          showAddCard={true}
          onAddCard={() => void handleAddNewBlankCard()}
          busy={busy}
        />
      </XanhHeader>

      <main className="mx-auto max-w-7xl px-4 pt-6 sm:px-6">
        {/* Role-Based Navigation Tabs */}
        <nav
          aria-label="Danh mục vận hành"
          className="mb-6 flex flex-wrap items-center justify-between gap-3 border-b border-[#E2E8F0] pb-3"
        >
          <div className="flex flex-wrap items-center gap-2">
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
              <span>Cấp phát &amp; Hỗ trợ thẻ</span>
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
              <span>{isAdmin ? "Quản lý đội xe" : "Đội xe tại trạm"}</span>
            </button>

            {isAdmin && (
              <>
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
              </>
            )}
          </div>

          <button
            type="button"
            disabled={busy}
            onClick={() => void refreshAll(user.role, false)}
            className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79] disabled:opacity-60"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${busy ? "animate-spin" : ""}`} />
            <span>Làm mới</span>
          </button>
        </nav>

        {/* Tab 1: Card Issuance & Support */}
        {activeTab === "cards" && (
          <div className="space-y-6">
            {/* Compact Card Overview Banner */}
            <section className="grid grid-cols-1 gap-3 sm:grid-cols-3">
              <div className="flex items-center gap-3 rounded-2xl border border-[#E2E8F0] bg-white px-4 py-3 shadow-2xs">
                <span
                  className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-xl ${
                    state?.connected
                      ? "bg-[#E6F8F7] text-[#00B5AD]"
                      : isBlockedByCustomer
                        ? "bg-[#FFFBEB] text-[#F59E0B]"
                        : "bg-[#F5F7F9] text-[#64748B]"
                  }`}
                >
                  <CreditCard className="h-4 w-4" />
                </span>
                <div className="min-w-0">
                  <p className="text-[11px] font-medium text-[#64748B]">
                    Trạng thái thẻ tại quầy
                  </p>
                  <p className="truncate text-xs font-bold text-[#0F172A]">
                    {isBlockedByCustomer
                      ? "Đang dùng ở Trạm Khách Hàng"
                      : !state?.connected
                        ? "Chưa cắm thẻ"
                        : !card?.isIssued
                          ? "Thẻ mới chưa phát hành"
                          : `Đã phát hành (${card.cardUid})`}
                  </p>
                </div>
              </div>

              <div className="flex items-center gap-3 rounded-2xl border border-[#E2E8F0] bg-white px-4 py-3 shadow-2xs">
                <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
                  <Users className="h-4 w-4" />
                </span>
                <div className="min-w-0">
                  <p className="text-[11px] font-medium text-[#64748B]">
                    Chủ thẻ hiện tại
                  </p>
                  <p className="truncate text-xs font-bold text-[#0F172A]">
                    {snapshot?.currentCardRecord
                      ? `${snapshot.currentCardRecord.fullName} (${snapshot.currentCardRecord.tierName})`
                      : "Chưa có thông tin"}
                  </p>
                </div>
              </div>

              <div className="flex items-center gap-3 rounded-2xl border border-[#E2E8F0] bg-white px-4 py-3 shadow-2xs">
                <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-[#ECFDF5] text-[#10B981]">
                  <CheckCircle2 className="h-4 w-4" />
                </span>
                <div className="min-w-0">
                  <p className="text-[11px] font-medium text-[#64748B]">
                    Tổng thẻ đã cấp
                  </p>
                  <p className="truncate text-xs font-bold text-[#0F172A]">
                    {cards.length} thẻ thành viên
                  </p>
                </div>
              </div>
            </section>

            {/* Issued Success Banner */}
            {issuedBanner && (
              <div className="flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-[#10B981]/30 bg-[#ECFDF5] px-5 py-4">
                <div className="flex items-start gap-3">
                  <CheckCircle2 className="mt-0.5 h-5 w-5 shrink-0 text-[#059669]" />
                  <div>
                    <p className="text-sm font-bold text-[#065F46]">
                      Phát hành thẻ thành công cho {issuedBanner.fullName}
                    </p>
                    <p className="mt-0.5 text-xs text-[#047857]">
                      Mã thẻ:{" "}
                      <span className="font-mono font-bold">
                        {issuedBanner.cardUid}
                      </span>{" "}
                      · Mã mở khóa (PUK):{" "}
                      <span className="font-mono font-bold">
                        {issuedBanner.puk}
                      </span>
                      . Rút thẻ và hướng dẫn khách sang Trạm Khách Hàng để tự tạo mã PIN lần đầu.
                    </p>
                  </div>
                </div>
                <Link
                  href="/"
                  className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#059669] px-4 text-xs font-semibold text-white transition hover:bg-[#047857]"
                >
                  <span>Mở Trạm Khách Hàng</span>
                  <ArrowRight className="h-3.5 w-3.5" />
                </Link>
              </div>
            )}

            {/* Blocked by customer / Unconnected / Issuance / Support */}
            {isBlockedByCustomer ? (
              <div className="rounded-2xl border border-[#F59E0B]/40 bg-white p-8 text-center shadow-xs">
                <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-[#FFFBEB] text-[#F59E0B]">
                  <AlertTriangle className="h-6 w-6" />
                </div>
                <h2 className="mt-3 text-base font-bold text-[#0F172A]">
                  Thẻ này đang được sử dụng ở Trạm Khách Hàng
                </h2>
                <p className="mx-auto mt-1.5 max-w-md text-xs leading-relaxed text-[#475569]">
                  Vui lòng yêu cầu khách rút thẻ khỏi Trạm Khách Hàng, hoặc chọn thẻ khác / thêm thẻ mới để tiếp tục thao tác.
                </p>
                <div className="mt-5 flex flex-wrap items-center justify-center gap-2.5">
                  <button
                    type="button"
                    disabled={busy}
                    onClick={() => void refreshAll(user.role, false)}
                    className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#E2E8F0] bg-white px-4 text-xs font-semibold text-[#475569] hover:border-[#00B5AD] hover:text-[#007F79]"
                  >
                    <RefreshCw className="h-3.5 w-3.5" />
                    <span>Kiểm tra lại</span>
                  </button>
                  {state?.mode === "sim" && (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => void handleAddNewBlankCard()}
                      className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white hover:bg-[#009B94]"
                    >
                      <Plus className="h-3.5 w-3.5" />
                      <span>Thêm thẻ mới</span>
                    </button>
                  )}
                </div>
              </div>
            ) : !state?.connected ? (
              <div className="rounded-2xl border border-[#E2E8F0] bg-white p-8 text-center shadow-xs">
                <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#00B5AD]">
                  <CreditCard className="h-6 w-6" />
                </div>
                <h2 className="mt-3 text-base font-bold text-[#0F172A]">
                  Chưa có thẻ nào được cắm tại quầy
                </h2>
                <p className="mx-auto mt-1.5 max-w-md text-xs leading-relaxed text-[#475569]">
                  Cắm thẻ hiện tại để kiểm tra, mở khóa PIN, đổi gói thành viên hoặc thêm thẻ mới để phát hành cho khách hàng mới.
                </p>
                <div className="mt-5 flex flex-wrap items-center justify-center gap-2.5">
                  <button
                    type="button"
                    disabled={
                      busy ||
                      (state?.mode === "pcsc" &&
                        (state?.readers?.length ?? 0) === 0)
                    }
                    onClick={() => void handleConnect()}
                    className="inline-flex h-10 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-5 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-50"
                  >
                    <Plug className="h-4 w-4" />
                    <span>Cắm thẻ hiện tại</span>
                  </button>
                  {state?.mode === "sim" && (
                    <button
                      type="button"
                      disabled={busy}
                      onClick={() => void handleAddNewBlankCard()}
                      className="inline-flex h-10 items-center gap-1.5 rounded-xl border border-[#00B5AD]/40 bg-[#E6F8F7] px-5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-60"
                    >
                      <Plus className="h-4 w-4" />
                      <span>Thêm thẻ mới</span>
                    </button>
                  )}
                </div>
              </div>
            ) : !card?.isIssued ? (
              <CardIssuancePanel busy={busy} onIssue={handleIssueCard} />
            ) : (
              <CardSupportPanel
                card={card}
                currentCardRecord={snapshot?.currentCardRecord ?? null}
                prefilledPuk={prefilledPuk}
                prefillVersion={prefillVersion}
                busy={busy}
                onUnblockPin={handleUnblockPin}
                onUpdateTier={handleUpdateTier}
              />
            )}

            {/* Issued Card List Table */}
            <CardListTable
              cards={cards}
              currentUid={snapshot?.currentUid ?? card?.cardUid ?? ""}
              avatarVersion={avatarVersion}
              busy={busy}
              onFillPuk={(puk) => {
                setPrefilledPuk(puk);
                setPrefillVersion((v) => v + 1);
                showToast("info", "Đã điền sẵn mã mở khóa (PUK) vào biểu mẫu.");
              }}
              onPlugCard={(cardUid) => void handlePlugCardFromList(cardUid)}
            />
          </div>
        )}

        {/* Tab 2: Fleet (STAFF read-only / ADMIN full CRUD) */}
        {activeTab === "fleet" && (
          <FleetTable
            vehicles={isAdmin ? adminVehicles : staffFleet}
            stations={stations}
            isAdmin={isAdmin}
            busy={busy}
            onCreateVehicle={isAdmin ? handleCreateVehicle : undefined}
            onUpdateVehicle={isAdmin ? handleUpdateVehicle : undefined}
          />
        )}

        {/* Tab 3: Staff Management (ADMIN only) */}
        {activeTab === "staff" && isAdmin && (
          <StaffManagementPanel
            staffList={staffList}
            stations={stations}
            currentUserId={user.id}
            busy={busy}
            onCreateStaff={handleCreateStaff}
            onToggleStaffStatus={handleToggleStaffStatus}
          />
        )}

        {/* Tab 4: Trips & Audit Logs (ADMIN only) */}
        {activeTab === "trips" && isAdmin && (
          <TripsAndAuditPanel
            tripsReport={tripsReport}
            auditLogs={auditLogs}
          />
        )}
      </main>

      <Toast toast={toast} onClose={closeToast} />
    </div>
  );
}
