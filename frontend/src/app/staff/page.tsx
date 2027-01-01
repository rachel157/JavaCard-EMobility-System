"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  AlertTriangle,
  ArrowRight,
  BatteryCharging,
  Bike,
  CheckCircle2,
  CreditCard,
  Loader2,
  Plug,
  Plus,
  RefreshCw,
  ShieldCheck,
  Users,
} from "lucide-react";
import { CardConnectionBar } from "@/components/CardConnectionBar";
import { Toast, type ToastMessage, type ToastType } from "@/components/Toast";
import { StaffProfileModal } from "@/components/StaffProfileModal";
import { XanhHeader } from "@/components/XanhHeader";
import {
  CardIssuancePanel,
  type IssueCardPayload,
} from "@/components/admin/CardIssuancePanel";
import { CardListTable } from "@/components/admin/CardListTable";
import {
  CardSupportPanel,
  type OverwriteCardPayload,
} from "@/components/admin/CardSupportPanel";
import {
  FleetTable,
  type VehicleUpsertPayload,
} from "@/components/admin/FleetTable";
import { BatteryCabinetPanel } from "@/components/admin/BatteryCabinetPanel";
import { ApiError, apiRequest, subscribeSync, uploadStaffCardAvatar, isSessionExpired } from "@/lib/api";
import type {
  BatteryItem,
  IssuedCardRecord,
  KioskState,
  StaffSnapshot,
  StaffUser,
  WalletTransactionItem,
} from "@/types/kiosk";

type StaffTab = "cards" | "fleet" | "batteries";

interface IssueCardResponse {
  issued: IssuedCardRecord;
  issuedPukOnce?: string;
  /** App activation code, returned exactly once (null if the customer already has an app account). */
  issuedActivationCodeOnce?: string | null;
  /** ISO-8601 instant, null when no code was issued. */
  activationCodeExpiresAt?: string | null;
  state: KioskState;
  admin: StaffSnapshot;
}

interface ResetPukResponse {
  cardUid: string;
  newPukOnce: string;
  admin: StaffSnapshot;
}

interface TopUpWalletResponse {
  transaction: WalletTransactionItem;
  state: KioskState;
  admin: StaffSnapshot;
}

interface StaffCardActionResponse {
  state: KioskState;
  admin: StaffSnapshot;
}

function formatActivationExpiry(expiresAt: string | null): string {
  if (!expiresAt) return "—";
  const date = new Date(expiresAt);
  if (Number.isNaN(date.getTime())) return expiresAt;
  return date.toLocaleString("vi-VN", {
    hour: "2-digit",
    minute: "2-digit",
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
  });
}

export default function StaffCounterPage() {
  const router = useRouter();

  const [user, setUser] = useState<StaffUser | null>(null);
  const [profileModalOpen, setProfileModalOpen] = useState(false);
  const [authChecking, setAuthChecking] = useState(true);
  const [authError, setAuthError] = useState<string | null>(null);

  const [state, setState] = useState<KioskState | null>(null);
  const [snapshot, setSnapshot] = useState<StaffSnapshot | null>(null);
  const [batteries, setBatteries] = useState<BatteryItem[]>([]);
  const [selectedReader, setSelectedReader] = useState("");
  const [busy, setBusy] = useState(false);

  const [activeTab, setActiveTab] = useState<StaffTab>("cards");
  const [issuedBanner, setIssuedBanner] = useState<IssuedCardRecord | null>(
    null
  );
  const [oneTimePuk, setOneTimePuk] = useState<{
    cardUid: string;
    puk: string;
    label: string;
  } | null>(null);
  const [oneTimeActivation, setOneTimeActivation] = useState<{
    cardUid: string;
    code: string;
    expiresAt: string | null;
    label: string;
  } | null>(null);
  const [prefilledPuk, setPrefilledPuk] = useState("");
  const [prefillVersion, setPrefillVersion] = useState(0);
  const [avatarVersion, setAvatarVersion] = useState(1);

  const [toast, setToast] = useState<ToastMessage | null>(null);
  const toastIdRef = useRef(0);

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

  const refreshCounterData = useCallback(
    async (silent = false) => {
      if (!silent) setBusy(true);
      try {
        const [kioskState, staffSnapshot, batteryList] = await Promise.all([
          apiRequest<KioskState>("admin", "GET", "/api/state"),
          apiRequest<StaffSnapshot>("admin", "GET", "/api/staff/cards"),
          apiRequest<BatteryItem[]>("admin", "GET", "/api/staff/batteries"),
        ]);
        applyKioskState(kioskState);
        setSnapshot(staffSnapshot);
        setBatteries(batteryList);
      } catch (err) {
        if (isSessionExpired(err)) {
          router.replace("/staff/login");
          return;
        }
        if (!silent) {
          showToast(
            "error",
            err instanceof ApiError
              ? err.message
              : "Không thể tải dữ liệu quầy nhân viên."
          );
        }
      } finally {
        if (!silent) setBusy(false);
      }
    },
    [applyKioskState, router, showToast]
  );

  const bootstrapSession = useCallback(async () => {
    setAuthChecking(true);
    setAuthError(null);
    try {
      const me = await apiRequest<StaffUser>("admin", "GET", "/api/auth/me");
      setUser(me);
      setAuthChecking(false);
      await refreshCounterData(true);
    } catch (err) {
      if (isSessionExpired(err)) {
        router.replace("/staff/login");
        return;
      }
      const message =
        err instanceof ApiError
          ? err.message
          : "Không thể kết nối máy chủ để xác thực phiên đăng nhập.";
      setAuthError(message);
      setAuthChecking(false);
    }
  }, [refreshCounterData, router]);

  useEffect(() => {
    void bootstrapSession();
  }, [bootstrapSession]);

  useEffect(() => {
    if (!user) return;
    const unsubscribe = subscribeSync("admin", () => {
      void refreshCounterData(true);
    });
    const handleFocus = () => {
      void refreshCounterData(true);
    };
    window.addEventListener("focus", handleFocus);
    return () => {
      unsubscribe();
      window.removeEventListener("focus", handleFocus);
    };
  }, [user, refreshCounterData]);

  async function handleLogout() {
    setBusy(true);
    try {
      await apiRequest<boolean>("admin", "POST", "/api/auth/logout");
      router.replace("/staff/login");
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
      await refreshCounterData(true);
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
      await refreshCounterData(true);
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
      await refreshCounterData(true);
      showToast("success", "Đã kết nối thẻ tại quầy nhân viên.");
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể cắm thẻ."
      );
      await refreshCounterData(true);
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
      await refreshCounterData(true);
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
      await refreshCounterData(true);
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
      await refreshCounterData(true);
      showToast("success", `Đã cắm thẻ ${cardUid} vào quầy.`);
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể cắm thẻ đã chọn."
      );
      await refreshCounterData(true);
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
    let nextAdmin = res.admin;
    let avatarFailedMessage: string | null = null;
    if (avatarFile) {
      try {
        const avatarRes = await uploadStaffCardAvatar(
          res.issued.cardUid,
          avatarFile
        );
        nextState = avatarRes.state;
        nextAdmin = avatarRes.admin;
        setAvatarVersion((v) => v + 1);
      } catch (avatarErr) {
        avatarFailedMessage =
          avatarErr instanceof ApiError
            ? `Đã phát hành thẻ ${res.issued.cardUid}, nhưng chưa lưu được ảnh đại diện: ${avatarErr.message}`
            : `Đã phát hành thẻ ${res.issued.cardUid}, nhưng chưa lưu được ảnh đại diện.`;
      }
    }

    applyKioskState(nextState);
    setSnapshot(nextAdmin);
    setIssuedBanner(res.issued);
    if (res.issuedPukOnce) {
      setOneTimePuk({
        cardUid: res.issued.cardUid,
        puk: res.issuedPukOnce,
        label: `Mã PUK cấp 1 lần cho thẻ ${res.issued.cardUid} (${res.issued.fullName})`,
      });
      setPrefilledPuk(res.issuedPukOnce);
      setPrefillVersion((v) => v + 1);
    }
    applyOneTimeActivation(res, `Mã kích hoạt App cấp 1 lần cho ${res.issued.fullName} (thẻ ${res.issued.cardUid})`);
    await refreshCounterData(true);
    showToast(
      avatarFailedMessage ? "info" : "success",
      avatarFailedMessage ??
        `Phát hành thẻ ${res.issued.cardUid} (Mã KH: ${res.issued.customerId}) cho ${res.issued.fullName} thành công!`
    );
  }

  function applyOneTimeActivation(res: IssueCardResponse, label: string) {
    if (res.issuedActivationCodeOnce) {
      setOneTimeActivation({
        cardUid: res.issued.cardUid,
        code: res.issuedActivationCodeOnce,
        expiresAt: res.activationCodeExpiresAt ?? null,
        label,
      });
    } else {
      // Customer already has an app account: no code is issued, hide any stale one.
      setOneTimeActivation(null);
    }
  }

  async function handleTopUpWallet(
    amount: number
  ): Promise<WalletTransactionItem> {
    const res = await apiRequest<TopUpWalletResponse>(
      "admin",
      "POST",
      "/api/staff/topup",
      { amount }
    );
    applyKioskState(res.state);
    setSnapshot(res.admin);
    showToast(
      "success",
      `Đã nạp ${amount.toLocaleString("vi-VN")}₫ vào ví thẻ thành công (Mã GD #${res.transaction.txCounter}).`
    );
    return res.transaction;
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
    showToast(
      "success",
      "Đã mở khóa và đặt lại PIN thành công! Khách hàng có thể tạo mã PIN mới tại trạm."
    );
  }

  async function handleResetPuk(cardUid: string, staffPassword: string) {
    const res = await apiRequest<ResetPukResponse>(
      "admin",
      "POST",
      `/api/staff/cards/${encodeURIComponent(cardUid)}/reset-puk`,
      { staffPassword }
    );
    setSnapshot(res.admin);
    setOneTimePuk({
      cardUid: res.cardUid,
      puk: res.newPukOnce,
      label: `Mã PUK mới cấp lại 1 lần cho thẻ ${res.cardUid}`,
    });
    setPrefilledPuk(res.newPukOnce);
    setPrefillVersion((v) => v + 1);
    showToast(
      "success",
      `Đã cấp lại mã PUK mới cho thẻ ${res.cardUid}. Vui lòng ghi lại ngay — chỉ hiển thị 1 lần!`
    );
  }

  async function handleUpdateTier(tier: number) {
    const res = await apiRequest<StaffCardActionResponse>(
      "admin",
      "POST",
      "/api/staff/tier",
      { tier }
    );
    applyKioskState(res.state);
    setSnapshot(res.admin);
    showToast("success", "Đã cập nhật gói thành viên cho thẻ thành công.");
  }

  async function handleOverwriteCard(payload: OverwriteCardPayload) {
    const res = await apiRequest<IssueCardResponse>(
      "admin",
      "POST",
      "/api/staff/cards/overwrite",
      payload
    );
    applyKioskState(res.state);
    setSnapshot(res.admin);
    setIssuedBanner(res.issued);
    if (res.issuedPukOnce) {
      setOneTimePuk({
        cardUid: res.issued.cardUid,
        puk: res.issuedPukOnce,
        label: `Mã PUK cấp 1 lần cho thẻ mới ${res.issued.cardUid} (${res.issued.fullName})`,
      });
      setPrefilledPuk(res.issuedPukOnce);
      setPrefillVersion((v) => v + 1);
    }
    applyOneTimeActivation(res, `Mã kích hoạt App cấp 1 lần cho ${res.issued.fullName} (thẻ mới ${res.issued.cardUid})`);
    await refreshCounterData(true);
    showToast(
      "success",
      `Đã ghi đè thẻ thành công! Mã thẻ mới: ${res.issued.cardUid} (${res.issued.fullName}).`
    );
  }

  async function handleLockCard(cardUid: string) {
    try {
      const res = await apiRequest<StaffCardActionResponse>(
        "admin",
        "POST",
        `/api/staff/cards/${encodeURIComponent(cardUid)}/lock`
      );
      applyKioskState(res.state);
      setSnapshot(res.admin);
      showToast("info", `Đã khóa thẻ ${cardUid}.`);
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể khóa thẻ."
      );
    }
  }

  async function handleRestoreVirtualCard(cardUid: string, pin: string) {
    const res = await apiRequest<
      StaffCardActionResponse & {
        slotId: string;
        pinConfigured: boolean;
        tempPin?: string | null;
      }
    >(
      "admin",
      "POST",
      `/api/staff/cards/${encodeURIComponent(cardUid)}/restore-virtual`,
      { pin }
    );
    applyKioskState(res.state);
    setSnapshot(res.admin);
    showToast(
      "success",
      res.pinConfigured && res.tempPin
        ? `Đã khôi phục phôi thẻ ảo ${cardUid} (${res.slotId}) với PIN tạm ${res.tempPin} — sẵn sàng quẹt tại Kiosk!`
        : `Đã khôi phục phôi thẻ ảo ${cardUid} (${res.slotId}). Khách có thể tạo mã PIN mới tại Kiosk.`
    );
  }

  async function handleUnlockCard(cardUid: string) {
    try {
      const res = await apiRequest<StaffCardActionResponse>(
        "admin",
        "POST",
        `/api/staff/cards/${encodeURIComponent(cardUid)}/unlock`
      );
      applyKioskState(res.state);
      setSnapshot(res.admin);
      showToast("success", `Đã mở khóa thẻ ${cardUid}.`);
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể mở khóa thẻ."
      );
    }
  }

  async function handleDeleteCard(cardUid: string) {
    try {
      const res = await apiRequest<StaffCardActionResponse>(
        "admin",
        "DELETE",
        `/api/staff/cards/${encodeURIComponent(cardUid)}`
      );
      applyKioskState(res.state);
      setSnapshot(res.admin);
      if (issuedBanner?.cardUid === cardUid) {
        setIssuedBanner(null);
      }
      showToast("success", `Đã xóa (thu hồi) thẻ ${cardUid} khỏi danh sách hoạt động.`);
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể xóa thẻ."
      );
    }
  }

  async function handleCreateVehicle(payload: VehicleUpsertPayload) {
    await apiRequest(
      "admin",
      "POST",
      "/api/staff/vehicles",
      payload
    );
    await refreshCounterData(true);
    showToast("success", `Đã thêm xe điện ${payload.vehicleId} vào trạm.`);
  }

  async function handleUpdateVehicle(
    vehicleId: string,
    payload: VehicleUpsertPayload
  ) {
    await apiRequest(
      "admin",
      "PUT",
      `/api/staff/vehicles/${encodeURIComponent(vehicleId)}`,
      payload
    );
    await refreshCounterData(true);
    showToast("success", `Đã cập nhật xe ${vehicleId} thành công.`);
  }

  async function handleCreateBattery(payload: {
    batterySerial: string;
    stationId?: number | null;
    soc: number;
  }) {
    await apiRequest("admin", "POST", "/api/staff/batteries", payload);
    await refreshCounterData(true);
    showToast("success", `Đã thêm pin ${payload.batterySerial} vào tủ sạc.`);
  }

  async function handleChargeBattery(serial: string) {
    await apiRequest("admin", "POST", `/api/staff/batteries/${encodeURIComponent(serial)}/charge`);
    await refreshCounterData(true);
    showToast("success", `Đã sạc đầy pin ${serial} lên 100% (Sẵn sàng đổi).`);
  }

  async function handleToggleBatteryMaintenance(serial: string, maintenance: boolean) {
    await apiRequest("admin", "PATCH", `/api/staff/batteries/${encodeURIComponent(serial)}/maintenance`, { maintenance });
    await refreshCounterData(true);
    showToast("info", maintenance ? `Đã chuyển pin ${serial} sang Bảo trì.` : `Đã mở lại pin ${serial}.`);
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
    if (!authError) {
      return null;
    }
    return (
      <div className="flex min-h-screen items-center justify-center bg-[#F5F7F9] px-4">
        <div className="w-full max-w-md rounded-2xl border border-[#E2E8F0] bg-white p-6 text-center shadow-xs">
          <AlertTriangle className="mx-auto h-9 w-9 text-[#D97706]" />
          <h1 className="mt-3 text-base font-bold text-[#0F172A]">
            Không thể kết nối Quầy Nhân viên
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
              href="/staff/login"
              className="inline-flex h-9 items-center rounded-xl border border-[#E2E8F0] bg-white px-4 text-xs font-semibold text-[#475569] hover:bg-[#F8FAFC]"
            >
              Trang đăng nhập
            </Link>
          </div>
        </div>
      </div>
    );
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
        scopeLabel={
          snapshot?.stationName
            ? `Quầy Nhân Viên · ${snapshot.stationName}`
            : "Quầy Nhân Viên"
        }
        user={user}
        onOpenProfile={() => setProfileModalOpen(true)}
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
        <nav
          aria-label="Danh mục quầy nhân viên"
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
              <span>Đội xe tại trạm</span>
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
              <span>Kho pin &amp; Tủ sạc ({batteries.length})</span>
            </button>
          </div>

          <div className="flex items-center gap-2">
            {user.role === "ADMIN" && (
              <Link
                href="/admin"
                className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#00B5AD]/40 bg-[#E6F8F7] px-3.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0]"
              >
                <ShieldCheck className="h-3.5 w-3.5" />
                <span>Cổng Quản Trị</span>
              </Link>
            )}
            <button
              type="button"
              disabled={busy}
              onClick={() => void refreshCounterData(false)}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79] disabled:opacity-60"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${busy ? "animate-spin" : ""}`} />
              <span>Làm mới</span>
            </button>
          </div>
        </nav>

        {activeTab === "cards" && (
          <div className="space-y-6">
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

            {oneTimePuk && (
              <div className="flex flex-wrap items-center justify-between gap-4 rounded-2xl border-2 border-[#F59E0B]/50 bg-[#FFFBEB] px-5 py-4">
                <div>
                  <p className="text-xs font-bold text-[#92400E]">
                    {oneTimePuk.label}
                  </p>
                  <p className="mt-1 flex flex-wrap items-center gap-2 text-xs text-[#B45309]">
                    <span>Mã PUK (chỉ hiển thị 1 lần duy nhất, vui lòng ghi lại và bàn giao cho khách):</span>
                    <span className="rounded-lg bg-white px-3 py-1 font-mono text-base font-extrabold tracking-widest text-[#0F172A] ring-1 ring-[#F59E0B]/40">
                      {oneTimePuk.puk}
                    </span>
                  </p>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => {
                      void navigator.clipboard?.writeText(oneTimePuk.puk);
                      showToast("info", "Đã sao chép mã PUK.");
                    }}
                    className="inline-flex h-9 items-center rounded-xl bg-[#D97706] px-3.5 text-xs font-semibold text-white transition hover:bg-[#B45309]"
                  >
                    Sao chép PUK
                  </button>
                  <button
                    type="button"
                    onClick={() => setOneTimePuk(null)}
                    className="inline-flex h-9 items-center rounded-xl border border-[#F59E0B]/40 bg-white px-3.5 text-xs font-semibold text-[#92400E] hover:bg-[#FEF3C7]"
                  >
                    Đã lưu / Đóng
                  </button>
                </div>
              </div>
            )}

            {oneTimeActivation && (
              <div className="flex flex-wrap items-center justify-between gap-4 rounded-2xl border-2 border-[#0EA5E9]/50 bg-[#F0F9FF] px-5 py-4">
                <div>
                  <p className="text-xs font-bold text-[#075985]">
                    {oneTimeActivation.label}
                  </p>
                  <p className="mt-1 flex flex-wrap items-center gap-2 text-xs text-[#0369A1]">
                    <span>Mã kích hoạt App (chỉ hiển thị 1 lần, Server lưu BCrypt, dùng 1 lần):</span>
                    <span className="rounded-lg bg-white px-3 py-1 font-mono text-base font-extrabold tracking-widest text-[#0F172A] ring-1 ring-[#0EA5E9]/40">
                      {oneTimeActivation.code}
                    </span>
                  </p>
                  <p className="mt-1 text-[11px] text-[#0369A1]">
                    Hết hạn: {formatActivationExpiry(oneTimeActivation.expiresAt)} · Giao trực tiếp cho khách để kích hoạt tại mục &quot;Kích hoạt từ thẻ&quot; trên App.
                  </p>
                </div>
                <div className="flex items-center gap-2">
                  <button
                    type="button"
                    onClick={() => {
                      void navigator.clipboard?.writeText(oneTimeActivation.code);
                      showToast("info", "Đã sao chép mã kích hoạt.");
                    }}
                    className="inline-flex h-9 items-center rounded-xl bg-[#0284C7] px-3.5 text-xs font-semibold text-white transition hover:bg-[#0369A1]"
                  >
                    Sao chép mã
                  </button>
                  <button
                    type="button"
                    onClick={() => setOneTimeActivation(null)}
                    className="inline-flex h-9 items-center rounded-xl border border-[#0EA5E9]/40 bg-white px-3.5 text-xs font-semibold text-[#075985] hover:bg-[#E0F2FE]"
                  >
                    Đã giao / Đóng
                  </button>
                </div>
              </div>
            )}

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
                      · Thẻ đã sẵn sàng sử dụng. Mã PUK chỉ hiển thị 1 lần ở trên — nếu mất, dùng chức năng cấp lại PUK. Rút thẻ và hướng dẫn khách sang Trạm Khách Hàng để tự tạo mã PIN lần đầu.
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
                    onClick={() => void refreshCounterData(false)}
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
                stationName={snapshot?.stationName ?? null}
                prefilledPuk={prefilledPuk}
                prefillVersion={prefillVersion}
                busy={busy}
                onUnblockPin={handleUnblockPin}
                onUpdateTier={handleUpdateTier}
                onTopUpWallet={handleTopUpWallet}
                onOverwriteCard={handleOverwriteCard}
              />
            )}

            <CardListTable
              cards={cards}
              currentUid={snapshot?.currentUid ?? card?.cardUid ?? ""}
              avatarVersion={avatarVersion}
              busy={busy}
              showStationColumn={!user.stationId}
              onResetPuk={handleResetPuk}
              onPlugCard={(cardUid) => void handlePlugCardFromList(cardUid)}
              onRestoreVirtualCard={handleRestoreVirtualCard}
              onLockCard={handleLockCard}
              onUnlockCard={handleUnlockCard}
              onDeleteCard={handleDeleteCard}
            />
          </div>
        )}

        {activeTab === "fleet" && (
          <FleetTable
            vehicles={staffFleet}
            stations={[]}
            isAdmin={false}
            canManage={true}
            fixedStationId={user.stationId}
            fixedStationName={snapshot?.stationName ?? null}
            busy={busy}
            onCreateVehicle={handleCreateVehicle}
            onUpdateVehicle={handleUpdateVehicle}
          />
        )}

        {activeTab === "batteries" && (
          <BatteryCabinetPanel
            batteries={batteries}
            showStationSelect={false}
            busy={busy}
            onCreateBattery={handleCreateBattery}
            onChargeFull={handleChargeBattery}
            onToggleMaintenance={handleToggleBatteryMaintenance}
          />
        )}
      </main>

      <StaffProfileModal
        open={profileModalOpen}
        user={user}
        onClose={() => setProfileModalOpen(false)}
        onUserUpdated={(updated) => setUser(updated)}
      />

      <Toast toast={toast} onClose={closeToast} />
    </div>
  );
}
