"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  AlertTriangle,
  Bike,
  CreditCard,
  Info,
  KeyRound,
  Loader2,
  Plug,
  RefreshCw,
  ShieldCheck,
  User,
  UserCheck,
} from "lucide-react";
import { CardConnectionBar } from "@/components/CardConnectionBar";
import { Toast, type ToastMessage, type ToastType } from "@/components/Toast";
import { XanhHeader } from "@/components/XanhHeader";
import { ChangePinPanel } from "@/components/customer/ChangePinPanel";
import { MemberProfilePanel } from "@/components/customer/MemberProfilePanel";
import { PinAuthPanel } from "@/components/customer/PinAuthPanel";
import { RentalPanel } from "@/components/customer/RentalPanel";
import { ApiError, apiRequest, subscribeSync, uploadAvatar } from "@/lib/api";
import type { KioskState, RentalReceipt } from "@/types/kiosk";

type MainTab = "account" | "rental";
type AccountSubTab = "profile" | "change-pin";

interface ReturnVehicleResponse {
  receipt: RentalReceipt;
  state: KioskState;
}

interface SwapBatteryResponse {
  earnedPoints: number;
  ecoPoints: number;
  newBatterySerial: string;
  returnedSoc: number;
  dailyLimitReached?: boolean;
  state: KioskState;
}

interface RedeemPointsResponse {
  transaction: {
    pointsRedeemed: number;
    creditedVnd: number;
    newBalance: number;
    remainingPoints: number;
    txCounter: number;
    signatureVerified: boolean;
  };
  state: KioskState;
}

export default function CustomerKioskPage() {
  const [state, setState] = useState<KioskState | null>(null);
  const [selectedReader, setSelectedReader] = useState("");
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);

  const [mainTab, setMainTab] = useState<MainTab>("account");
  const [accountSubTab, setAccountSubTab] = useState<AccountSubTab>("profile");
  const [receipt, setReceipt] = useState<RentalReceipt | null>(null);
  const [avatarVersion, setAvatarVersion] = useState(1);
  const [toast, setToast] = useState<ToastMessage | null>(null);

  const toastIdRef = useRef(0);
  const prevCardUidRef = useRef<string>("");

  const showToast = useCallback((type: ToastType, message: string) => {
    toastIdRef.current += 1;
    setToast({ id: toastIdRef.current, type, message });
  }, []);

  const closeToast = useCallback(() => {
    setToast(null);
  }, []);

  const applyState = useCallback((next: KioskState) => {
    setState(next);
    if (next.readers && next.readers.length > 0) {
      setSelectedReader((prev) =>
        prev && next.readers.includes(prev) ? prev : next.readers[0]
      );
    }
    const nextUid = next.card?.cardUid ?? "";
    if (nextUid !== prevCardUidRef.current) {
      prevCardUidRef.current = nextUid;
      setAvatarVersion((v) => v + 1);
      setAccountSubTab("profile");
      setReceipt(null);
    }
  }, []);

  const fetchState = useCallback(
    async (silent = false) => {
      if (!silent) {
        setBusy(true);
      }
      try {
        const next = await apiRequest<KioskState>(
          "customer",
          "GET",
          "/api/state"
        );
        applyState(next);
      } catch (err) {
        if (!silent) {
          const message =
            err instanceof ApiError
              ? err.message
              : "Không thể tải trạng thái trạm.";
          showToast("error", message);
        }
      } finally {
        setLoading(false);
        if (!silent) {
          setBusy(false);
        }
      }
    },
    [applyState, showToast]
  );

  useEffect(() => {
    void fetchState(true);

    const unsubscribe = subscribeSync("customer", () => {
      void fetchState(true);
    });

    const handleFocus = () => {
      void fetchState(true);
    };
    window.addEventListener("focus", handleFocus);

    return () => {
      unsubscribe();
      window.removeEventListener("focus", handleFocus);
    };
  }, [fetchState]);

  async function handleChangeMode(mode: "sim" | "pcsc") {
    setBusy(true);
    try {
      const next = await apiRequest<KioskState>(
        "customer",
        "POST",
        "/api/card/mode",
        { mode }
      );
      applyState(next);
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
        "customer",
        "POST",
        "/api/card/select-sim",
        { slotId }
      );
      applyState(next);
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
        "customer",
        "POST",
        "/api/card/connect",
        body
      );
      applyState(next);
      setAvatarVersion((v) => v + 1);
      showToast("success", "Đã kết nối thẻ thành viên thành công.");
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể kết nối thẻ."
      );
      await fetchState(true);
    } finally {
      setBusy(false);
    }
  }

  async function handleDisconnect() {
    setBusy(true);
    try {
      const next = await apiRequest<KioskState>(
        "customer",
        "POST",
        "/api/card/disconnect"
      );
      applyState(next);
      setReceipt(null);
      setAccountSubTab("profile");
      showToast("info", "Đã rút thẻ khỏi trạm.");
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể rút thẻ."
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleCreatePin(pin: string) {
    const next = await apiRequest<KioskState>(
      "customer",
      "POST",
      "/api/pin/create",
      { pin }
    );
    applyState(next);
    showToast("success", "Kích hoạt thẻ thành công! Vui lòng đăng nhập bằng mã PIN mới.");
  }

  async function handleVerifyPin(pin: string) {
    try {
      const next = await apiRequest<KioskState>(
        "customer",
        "POST",
        "/api/pin/verify",
        { pin }
      );
      applyState(next);
      setAvatarVersion((v) => v + 1);
      showToast("success", "Đăng nhập thành công. Chào mừng bạn trở lại Xanh-SM!");
    } catch (err) {
      await fetchState(true);
      throw err;
    }
  }

  async function handleChangePin(oldPin: string, newPin: string) {
    try {
      const next = await apiRequest<KioskState>(
        "customer",
        "POST",
        "/api/pin/change",
        { oldPin, newPin }
      );
      applyState(next);
      showToast("success", "Đã cập nhật mã PIN mới thành công.");
    } catch (err) {
      await fetchState(true);
      throw err;
    }
  }

  async function handleLogout() {
    setBusy(true);
    try {
      const next = await apiRequest<KioskState>(
        "customer",
        "POST",
        "/api/pin/logout"
      );
      applyState(next);
      setAccountSubTab("profile");
      setReceipt(null);
      showToast("info", "Đã đăng xuất khỏi phiên thẻ.");
    } catch (err) {
      showToast(
        "error",
        err instanceof ApiError ? err.message : "Không thể đăng xuất."
      );
    } finally {
      setBusy(false);
    }
  }

  async function handleSaveProfile(
    payload: {
      customerId: string;
      fullName: string;
      dob: string;
      idNumber: string;
    },
    avatarFile: File | null
  ) {
    let nextState = await apiRequest<KioskState>(
      "customer",
      "POST",
      "/api/info",
      payload
    );

    if (avatarFile) {
      nextState = await uploadAvatar("customer", avatarFile);
      setAvatarVersion((v) => v + 1);
    }

    applyState(nextState);
    showToast(
      "success",
      avatarFile
        ? "Đã lưu thông tin cá nhân và ảnh đại diện lên thẻ."
        : "Đã cập nhật thông tin cá nhân thành công."
    );
  }

  async function handleRent(vehicleId: string, batterySerial: string) {
    const next = await apiRequest<KioskState>(
      "customer",
      "POST",
      "/api/rental/rent",
      { vehicleId, batterySerial }
    );
    applyState(next);
    setReceipt(null);
    showToast("success", `Đã nhận xe ${vehicleId}. Chúc bạn di chuyển an toàn!`);
  }

  async function handleReturn(dockLocked: boolean, dockBatterySerial: string) {
    const res = await apiRequest<ReturnVehicleResponse>(
      "customer",
      "POST",
      "/api/rental/return",
      { dockLocked, dockBatterySerial }
    );
    applyState(res.state);
    setReceipt(res.receipt);
    showToast("success", "Trả xe và thanh toán thành công!");
  }

  async function handleSwapBattery(
    oldBatterySerial: string,
    newBatterySerial: string,
    returnedSoc: number
  ) {
    const res = await apiRequest<SwapBatteryResponse>(
      "customer",
      "POST",
      "/api/rental/swap-battery",
      { oldBatterySerial, newBatterySerial, returnedSoc }
    );
    applyState(res.state);
    showToast(
      "success",
      res.earnedPoints > 0
        ? `Đổi pin thành công sang ${res.newBatterySerial}! Cộng +${res.earnedPoints} Eco-Points.`
        : res.dailyLimitReached
          ? `Đổi pin thành công sang ${res.newBatterySerial} (đã đạt tối đa 3 lần nhận thưởng hôm nay, +0 Eco-Points).`
          : `Đổi pin thành công sang ${res.newBatterySerial} (Pin trả ${res.returnedSoc}% ngoài mức 15%–50%, +0 Eco-Points).`
    );
  }

  async function handleRedeemPoints(points: number) {
    const res = await apiRequest<RedeemPointsResponse>(
      "customer",
      "POST",
      "/api/rental/redeem-points",
      { points }
    );
    applyState(res.state);
    showToast(
      "success",
      `Đã đổi ${res.transaction.pointsRedeemed} Eco-Points sang +${res.transaction.creditedVnd.toLocaleString("vi-VN")} đ vào ví (Mã GD #${res.transaction.txCounter}).`
    );
  }

  const card = state?.card ?? null;
  const info = state?.info ?? null;
  const rental = state?.rental ?? null;
  const fleet = state?.fleet ?? [];

  const activeSim = state?.simCards?.find(
    (s) => s.slotId === state.activeSlotId
  );
  const isBlockedByStaff =
    !state?.connected &&
    (Boolean(state?.blockedBy) || Boolean(activeSim?.busyByOther));

  // Status strip labels
  const cardStatusText = isBlockedByStaff
    ? "Đang dùng tại Quầy Nhân Viên"
    : !state?.connected
      ? "Chưa cắm thẻ"
      : !card?.isIssued
        ? "Thẻ chưa kích hoạt"
        : `Đã kết nối (${card.cardUid})`;

  const authStatusText = !state?.connected
    ? "Chưa đăng nhập"
    : !card?.isIssued
      ? "Cần phát hành thẻ"
      : !card.hasPin
        ? "Chưa tạo mã PIN"
        : card.pinLocked
          ? "Thẻ đang bị khóa"
          : card.authenticated
            ? info?.fullName || "Đã đăng nhập"
            : "Chờ nhập mã PIN";

  const tripStatusText =
    state?.connected && card?.authenticated && rental?.renting
      ? `Đang thuê ${rental.vehicleId}`
      : "Chưa có chuyến đi";

  return (
    <div className="min-h-screen bg-[#F5F7F9] pb-14">
      <XanhHeader scopeLabel="Trạm Khách Hàng">
        <CardConnectionBar
          state={state}
          selectedReader={selectedReader}
          onSelectReader={setSelectedReader}
          onChangeMode={(mode) => void handleChangeMode(mode)}
          onSelectSim={(slotId) => void handleSelectSim(slotId)}
          onConnect={() => void handleConnect()}
          onDisconnect={() => void handleDisconnect()}
          showAddCard={false}
          busy={busy}
        />
      </XanhHeader>

      <main className="mx-auto max-w-6xl px-4 pt-6 sm:px-6">
        {/* Compact Customer Status Strip */}
        <section
          aria-label="Trạng thái nhanh"
          className="mb-6 grid grid-cols-1 gap-3 sm:grid-cols-3"
        >
          <div className="flex items-center gap-3 rounded-2xl border border-[#E2E8F0] bg-white px-4 py-3 shadow-2xs">
            <span
              className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-xl ${
                state?.connected
                  ? "bg-[#E6F8F7] text-[#00B5AD]"
                  : isBlockedByStaff
                    ? "bg-[#FFFBEB] text-[#F59E0B]"
                    : "bg-[#F5F7F9] text-[#64748B]"
              }`}
            >
              <CreditCard className="h-4 w-4" />
            </span>
            <div className="min-w-0">
              <p className="text-[11px] font-medium text-[#64748B]">Thẻ</p>
              <p className="truncate text-xs font-bold text-[#0F172A]">
                {cardStatusText}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-3 rounded-2xl border border-[#E2E8F0] bg-white px-4 py-3 shadow-2xs">
            <span
              className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-xl ${
                card?.authenticated
                  ? "bg-[#ECFDF5] text-[#10B981]"
                  : card?.pinLocked
                    ? "bg-[#FEF2F2] text-[#EF4444]"
                    : "bg-[#F5F7F9] text-[#64748B]"
              }`}
            >
              <UserCheck className="h-4 w-4" />
            </span>
            <div className="min-w-0">
              <p className="text-[11px] font-medium text-[#64748B]">Đăng nhập</p>
              <p className="truncate text-xs font-bold text-[#0F172A]">
                {authStatusText}
              </p>
            </div>
          </div>

          <div className="flex items-center gap-3 rounded-2xl border border-[#E2E8F0] bg-white px-4 py-3 shadow-2xs">
            <span
              className={`flex h-9 w-9 shrink-0 items-center justify-center rounded-xl ${
                rental?.renting
                  ? "bg-[#E6F8F7] text-[#00B5AD]"
                  : "bg-[#F5F7F9] text-[#64748B]"
              }`}
            >
              <Bike className="h-4 w-4" />
            </span>
            <div className="min-w-0">
              <p className="text-[11px] font-medium text-[#64748B]">Chuyến đi</p>
              <p className="truncate text-xs font-bold text-[#0F172A]">
                {tripStatusText}
              </p>
            </div>
          </div>
        </section>

        {/* Main Navigation Tabs (hidden when card is busy at Staff counter) */}
        {!isBlockedByStaff && (
          <nav
            aria-label="Chức năng chính"
            className="mb-6 flex items-center gap-2 border-b border-[#E2E8F0] pb-3"
          >
            <button
              type="button"
              onClick={() => setMainTab("account")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                mainTab === "account"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <User className="h-4 w-4" />
              <span>Tài khoản</span>
            </button>

            <button
              type="button"
              onClick={() => setMainTab("rental")}
              className={`inline-flex items-center gap-2 rounded-xl px-4 py-2 text-sm font-semibold transition ${
                mainTab === "rental"
                  ? "bg-[#00B5AD] text-white shadow-xs"
                  : "bg-white text-[#475569] ring-1 ring-[#E2E8F0] hover:bg-[#F0FBFA] hover:text-[#007F79]"
              }`}
            >
              <Bike className="h-4 w-4" />
              <span>Thuê &amp; Trả xe</span>
            </button>
          </nav>
        )}

        {/* Main Content Area */}
        {loading ? (
          <div className="flex flex-col items-center justify-center rounded-2xl border border-[#E2E8F0] bg-white py-16 text-center shadow-xs">
            <Loader2 className="h-8 w-8 animate-spin text-[#00B5AD]" />
            <p className="mt-3 text-sm font-medium text-[#475569]">
              Đang tải thông tin trạm Xanh-SM...
            </p>
          </div>
        ) : isBlockedByStaff ? (
          <div className="mx-auto max-w-xl rounded-2xl border border-[#F59E0B]/40 bg-white p-8 text-center shadow-xs">
            <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-[#FFFBEB] text-[#F59E0B]">
              <AlertTriangle className="h-7 w-7" />
            </div>
            <h2 className="mt-4 text-lg font-bold text-[#0F172A]">
              Thẻ đang được xử lý tại Quầy Nhân Viên
            </h2>
            <p className="mt-2 text-sm leading-relaxed text-[#475569]">
              Nhân viên Xanh-SM đang thao tác với thẻ thành viên này. Vui lòng chờ giây lát cho đến khi quầy hoàn tất rồi bấm kiểm tra lại.
            </p>
            <button
              type="button"
              disabled={busy}
              onClick={() => void fetchState(false)}
              className="mt-6 inline-flex h-10 items-center gap-2 rounded-xl bg-[#00B5AD] px-5 text-sm font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-60"
            >
              <RefreshCw className="h-4 w-4" />
              <span>Kiểm tra lại</span>
            </button>
          </div>
        ) : !state?.connected ? (
          <div className="mx-auto max-w-2xl rounded-3xl border border-[#E2E8F0] bg-white p-8 text-center shadow-xs sm:p-10">
            <div className="mx-auto flex h-16 w-16 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#00B5AD]">
              <Bike className="h-8 w-8" />
            </div>
            <h1 className="mt-5 text-2xl font-bold tracking-tight text-[#0F172A]">
              Chào mừng đến với Trạm Xanh-SM
            </h1>
            <p className="mx-auto mt-2 max-w-md text-sm leading-relaxed text-[#475569]">
              Cắm thẻ thành viên để xem thông tin cá nhân, cập nhật ảnh đại diện và thuê xe điện nhanh chóng chỉ trong vài giây.
            </p>

            <div className="mt-7 grid grid-cols-1 gap-3 text-left sm:grid-cols-3">
              <div className="rounded-2xl border border-[#E2E8F0] bg-[#F5F7F9]/70 p-4">
                <span className="inline-flex h-7 w-7 items-center justify-center rounded-lg bg-[#E6F8F7] text-xs font-bold text-[#007F79]">
                  1
                </span>
                <p className="mt-2.5 text-xs font-bold text-[#0F172A]">
                  Cắm thẻ thành viên
                </p>
                <p className="mt-1 text-[11px] text-[#64748B]">
                  Chọn thẻ ở thanh trên hoặc đặt thẻ vào đầu đọc.
                </p>
              </div>
              <div className="rounded-2xl border border-[#E2E8F0] bg-[#F5F7F9]/70 p-4">
                <span className="inline-flex h-7 w-7 items-center justify-center rounded-lg bg-[#E6F8F7] text-xs font-bold text-[#007F79]">
                  2
                </span>
                <p className="mt-2.5 text-xs font-bold text-[#0F172A]">
                  Xác thực mã PIN
                </p>
                <p className="mt-1 text-[11px] text-[#64748B]">
                  Nhập mã PIN bảo mật của riêng bạn để mở khóa phiên.
                </p>
              </div>
              <div className="rounded-2xl border border-[#E2E8F0] bg-[#F5F7F9]/70 p-4">
                <span className="inline-flex h-7 w-7 items-center justify-center rounded-lg bg-[#E6F8F7] text-xs font-bold text-[#007F79]">
                  3
                </span>
                <p className="mt-2.5 text-xs font-bold text-[#0F172A]">
                  Thuê &amp; Trả xe điện
                </p>
                <p className="mt-1 text-[11px] text-[#64748B]">
                  Chọn xe có sẵn tại trạm và nhận ưu đãi tự động theo hạng thẻ.
                </p>
              </div>
            </div>

            <button
              type="button"
              disabled={
                busy ||
                (state?.mode === "pcsc" && (state?.readers?.length ?? 0) === 0)
              }
              onClick={() => void handleConnect()}
              className="mt-7 inline-flex h-12 items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-7 text-sm font-semibold text-white shadow-sm transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-50"
            >
              {busy ? (
                <>
                  <Loader2 className="h-4 w-4 animate-spin" />
                  <span>Đang kết nối...</span>
                </>
              ) : (
                <>
                  <Plug className="h-4 w-4" />
                  <span>Cắm thẻ để bắt đầu</span>
                </>
              )}
            </button>
          </div>
        ) : !card?.isIssued ? (
          <div className="mx-auto max-w-xl rounded-2xl border border-[#E2E8F0] bg-white p-8 text-center shadow-xs">
            <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#00B5AD]">
              <Info className="h-7 w-7" />
            </div>
            <h2 className="mt-4 text-lg font-bold text-[#0F172A]">
              Thẻ chưa được phát hành
            </h2>
            <p className="mt-2 text-sm leading-relaxed text-[#475569]">
              Thẻ này hiện là thẻ trắng và chưa gắn thông tin thành viên. Vui lòng mang thẻ đến quầy nhân viên Xanh-SM để đăng ký và phát hành thẻ.
            </p>
            <button
              type="button"
              disabled={busy}
              onClick={() => void fetchState(false)}
              className="mt-6 inline-flex h-10 items-center gap-2 rounded-xl border border-[#E2E8F0] bg-white px-5 text-sm font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:bg-[#F0FBFA] hover:text-[#007F79] disabled:opacity-60"
            >
              <RefreshCw className="h-4 w-4" />
              <span>Làm mới trạng thái</span>
            </button>
          </div>
        ) : mainTab === "rental" ? (
          <RentalPanel
            card={card}
            rental={rental}
            fleet={fleet}
            availableBatteries={state?.availableBatteries ?? []}
            chipTxLogs={state?.chipTxLogs ?? []}
            receipt={receipt}
            busy={busy}
            onGoToAccount={() => setMainTab("account")}
            onRefresh={() => fetchState(false)}
            onRent={handleRent}
            onReturn={handleReturn}
            onSwapBattery={handleSwapBattery}
            onRedeemPoints={handleRedeemPoints}
            onCloseReceipt={() => setReceipt(null)}
          />
        ) : !card.authenticated ? (
          <PinAuthPanel
            key={`${card.cardUid}-${card.hasPin}`}
            card={card}
            busy={busy}
            onCreatePin={handleCreatePin}
            onVerifyPin={handleVerifyPin}
          />
        ) : (
          <div className="space-y-5">
            {/* Account Sub-tabs */}
            <div className="inline-flex rounded-xl border border-[#E2E8F0] bg-white p-1 shadow-2xs">
              <button
                type="button"
                onClick={() => setAccountSubTab("profile")}
                className={`inline-flex items-center gap-1.5 rounded-lg px-4 py-2 text-xs font-semibold transition ${
                  accountSubTab === "profile"
                    ? "bg-[#E6F8F7] text-[#007F79]"
                    : "text-[#475569] hover:text-[#0F172A]"
                }`}
              >
                <ShieldCheck className="h-3.5 w-3.5" />
                <span>Thông tin cá nhân</span>
              </button>
              <button
                type="button"
                onClick={() => setAccountSubTab("change-pin")}
                className={`inline-flex items-center gap-1.5 rounded-lg px-4 py-2 text-xs font-semibold transition ${
                  accountSubTab === "change-pin"
                    ? "bg-[#E6F8F7] text-[#007F79]"
                    : "text-[#475569] hover:text-[#0F172A]"
                }`}
              >
                <KeyRound className="h-3.5 w-3.5" />
                <span>Đổi mã PIN</span>
              </button>
            </div>

            {accountSubTab === "profile" ? (
              <MemberProfilePanel
                card={card}
                info={info}
                avatarVersion={avatarVersion}
                busy={busy}
                onRefresh={() => fetchState(false)}
                onLogout={handleLogout}
                onSaveProfile={handleSaveProfile}
              />
            ) : (
              <ChangePinPanel busy={busy} onChangePin={handleChangePin} />
            )}
          </div>
        )}
      </main>

      <Toast toast={toast} onClose={closeToast} />
    </div>
  );
}
