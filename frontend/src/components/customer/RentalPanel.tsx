"use client";

import React, { useEffect, useMemo, useState } from "react";
import {
  AlertCircle,
  ArrowLeftRight,
  BatteryCharging,
  Bike,
  CheckCircle2,
  Clock,
  Cpu,
  Leaf,
  Loader2,
  Lock,
  Receipt,
  RefreshCw,
  ShieldCheck,
  X,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import type {
  BatteryItem,
  CardStatus,
  ChipTxLogItem,
  RentalReceipt,
  RentalState,
  VehicleItem,
} from "@/types/kiosk";

export interface RentalPanelProps {
  card: CardStatus | null;
  rental: RentalState | null;
  fleet: VehicleItem[];
  availableBatteries?: BatteryItem[];
  chipTxLogs?: ChipTxLogItem[];
  receipt: RentalReceipt | null;
  busy?: boolean;
  onGoToAccount: () => void;
  onRefresh: () => Promise<void>;
  onRent: (vehicleId: string, batterySerial: string) => Promise<void>;
  onReturn: (dockLocked: boolean, dockBatterySerial: string) => Promise<void>;
  onSwapBattery: (
    oldBatterySerial: string,
    newBatterySerial: string,
    returnedSoc: number
  ) => Promise<void>;
  onRedeemPoints: (points: number) => Promise<void>;
  onCloseReceipt: () => void;
}

function formatVnd(amount: number): string {
  return `${Math.round(amount).toLocaleString("vi-VN")} đ`;
}

function formatDuration(totalSeconds: number): string {
  const safe = Math.max(0, Math.floor(totalSeconds));
  const hours = Math.floor(safe / 3600);
  const minutes = Math.floor((safe % 3600) / 60);
  const seconds = safe % 60;
  if (hours > 0) {
    return `${hours} giờ ${minutes} phút ${seconds} giây`;
  }
  return `${minutes} phút ${seconds} giây`;
}

function formatCheckoutTime(checkoutTs: number): string {
  if (!checkoutTs || checkoutTs <= 0) return "—";
  const date = new Date(checkoutTs * 1000);
  return date.toLocaleString("vi-VN", {
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit",
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
  });
}

function getVehicleStatusMeta(status: string): {
  label: string;
  badgeClass: string;
} {
  const upper = (status || "").toUpperCase();
  if (upper === "AVAILABLE") {
    return {
      label: "Sẵn sàng",
      badgeClass: "bg-[#ECFDF5] text-[#065F46] border-[#10B981]/30",
    };
  }
  if (upper === "RENTED") {
    return {
      label: "Đang được thuê",
      badgeClass: "bg-[#FFFBEB] text-[#B45309] border-[#F59E0B]/35",
    };
  }
  return {
    label: "Bảo trì",
    badgeClass: "bg-[#FEF2F2] text-[#991B1B] border-[#EF4444]/30",
  };
}

function getBatteryColor(soc: number): string {
  if (soc >= 60) return "bg-[#10B981]";
  if (soc >= 30) return "bg-[#F59E0B]";
  return "bg-[#EF4444]";
}

export function RentalPanel({
  card,
  rental,
  fleet,
  availableBatteries = [],
  chipTxLogs = [],
  receipt,
  busy = false,
  onGoToAccount,
  onRefresh,
  onRent,
  onReturn,
  onSwapBattery,
  onRedeemPoints,
  onCloseReceipt,
}: RentalPanelProps) {
  const isAuthenticated = Boolean(card?.authenticated);
  const isRenting = Boolean(rental?.renting);

  const [dockLocked, setDockLocked] = useState(true);
  const [selectedBattery, setSelectedBattery] = useState(
    rental?.batterySerial ?? ""
  );
  const [rentingVehicleId, setRentingVehicleId] = useState<string | null>(null);
  const [returning, setReturning] = useState(false);
  const [swapping, setSwapping] = useState(false);
  const [redeeming, setRedeeming] = useState(false);
  const [showRedeem, setShowRedeem] = useState(false);
  const [redeemPointsInput, setRedeemPointsInput] = useState("10");
  const [swapOldBattery, setSwapOldBattery] = useState(
    rental?.batterySerial ?? ""
  );
  const [swapNewBattery, setSwapNewBattery] = useState("");
  const [swapSoc, setSwapSoc] = useState(20);
  const [actionError, setActionError] = useState<string | null>(null);
  const [nowSec, setNowSec] = useState(() => Math.floor(Date.now() / 1000));

  useEffect(() => {
    if (rental?.renting && rental.batterySerial) {
      setSelectedBattery(rental.batterySerial);
      setSwapOldBattery(rental.batterySerial);
      setDockLocked(true);
      setActionError(null);
    }
  }, [rental?.renting, rental?.batterySerial, rental?.vehicleId]);

  useEffect(() => {
    if (availableBatteries.length > 0 && !availableBatteries.some((b) => b.batterySerial === swapNewBattery)) {
      setSwapNewBattery(availableBatteries[0].batterySerial);
    }
  }, [availableBatteries, swapNewBattery]);

  useEffect(() => {
    if (!isRenting) return;
    setNowSec(Math.floor(Date.now() / 1000));
    const timer = window.setInterval(() => {
      setNowSec(Math.floor(Date.now() / 1000));
    }, 1000);
    return () => window.clearInterval(timer);
  }, [isRenting, rental?.checkoutTs]);

  const batteryOptions = useMemo(() => {
    const unique = new Set<string>();
    if (rental?.batterySerial) {
      unique.add(rental.batterySerial);
    }
    for (const v of fleet) {
      if (v.batterySerial) {
        unique.add(v.batterySerial);
      }
    }
    return Array.from(unique);
  }, [fleet, rental?.batterySerial]);

  if (!isAuthenticated) {
    return (
      <div className="mx-auto max-w-lg rounded-2xl border border-[#E2E8F0] bg-white p-8 text-center shadow-xs">
        <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#00B5AD]">
          <Lock className="h-7 w-7" />
        </div>
        <h2 className="mt-4 text-lg font-bold text-[#0F172A]">
          Đăng nhập để thuê và trả xe
        </h2>
        <p className="mt-1.5 text-sm text-[#475569]">
          Vui lòng xác thực mã PIN thẻ thành viên tại mục Tài khoản để bắt đầu chuyến đi cùng Xanh-SM.
        </p>
        <button
          type="button"
          onClick={onGoToAccount}
          className="mt-5 inline-flex h-10 items-center justify-center rounded-xl bg-[#00B5AD] px-5 text-sm font-semibold text-white shadow-xs transition hover:bg-[#009B94]"
        >
          Đăng nhập ngay
        </button>
      </div>
    );
  }

  const elapsedSec =
    isRenting && rental?.checkoutTs
      ? Math.max(0, nowSec - rental.checkoutTs)
      : 0;

  async function handleRentVehicle(vehicle: VehicleItem) {
    setActionError(null);
    setRentingVehicleId(vehicle.vehicleId);
    try {
      await onRent(vehicle.vehicleId, vehicle.batterySerial);
    } catch (err) {
      if (err instanceof ApiError) {
        setActionError(err.message);
      } else {
        setActionError("Không thể thuê xe lúc này. Vui lòng thử lại.");
      }
    } finally {
      setRentingVehicleId(null);
    }
  }

  async function handleReturnSubmit(event: React.FormEvent) {
    event.preventDefault();
    setActionError(null);
    setReturning(true);
    try {
      await onReturn(dockLocked, selectedBattery);
    } catch (err) {
      if (err instanceof ApiError) {
        setActionError(err.message);
      } else {
        setActionError("Không thể hoàn tất trả xe. Vui lòng kiểm tra lại.");
      }
    } finally {
      setReturning(false);
    }
  }

  async function handleSwapSubmit(event: React.FormEvent) {
    event.preventDefault();
    setActionError(null);
    setSwapping(true);
    try {
      await onSwapBattery(swapOldBattery.trim(), swapNewBattery.trim(), swapSoc);
      setSwapNewBattery("");
    } catch (err) {
      if (err instanceof ApiError) {
        setActionError(err.message);
      } else {
        setActionError("Không thể đổi pin lúc này. Vui lòng kiểm tra lại.");
      }
    } finally {
      setSwapping(false);
    }
  }

  async function handleRedeemSubmit(event: React.FormEvent) {
    event.preventDefault();
    setActionError(null);
    const pts = Number(redeemPointsInput);
    if (!Number.isInteger(pts) || pts <= 0) {
      setActionError("Vui lòng nhập số Eco-Points hợp lệ (> 0).");
      return;
    }
    setRedeeming(true);
    try {
      await onRedeemPoints(pts);
      setShowRedeem(false);
    } catch (err) {
      if (err instanceof ApiError) {
        setActionError(err.message);
      } else {
        setActionError("Không thể đổi Eco-Points lúc này.");
      }
    } finally {
      setRedeeming(false);
    }
  }

  const ecoPoints = card?.ecoPoints ?? 0;
  const isDisabled =
    busy || returning || swapping || redeeming || rentingVehicleId !== null;

  return (
    <div className="space-y-5">
      {/* Receipt Card after returning */}
      {receipt && (
        <div className="rounded-2xl border-2 border-[#00B5AD]/40 bg-white p-5 shadow-sm sm:p-6">
          <div className="flex items-start justify-between gap-3 border-b border-[#E2E8F0] pb-4">
            <div className="flex items-center gap-3">
              <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#ECFDF5] text-[#10B981]">
                <Receipt className="h-5 w-5" />
              </div>
              <div>
                <h3 className="text-base font-bold text-[#0F172A]">
                  Biên lai chuyến đi Xanh-SM
                </h3>
                <p className="text-xs text-[#065F46]">
                  Trả xe thành công — cảm ơn bạn đã đồng hành cùng Xanh-SM!
                </p>
              </div>
            </div>
            <button
              type="button"
              onClick={onCloseReceipt}
              className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-3 text-xs font-semibold text-[#475569] transition hover:bg-[#F5F7F9] hover:text-[#0F172A]"
            >
              <X className="h-3.5 w-3.5" />
              <span>Đóng</span>
            </button>
          </div>

          <div className="mt-4 grid grid-cols-1 gap-3 text-sm sm:grid-cols-2">
            <div className="flex items-center justify-between rounded-xl bg-[#F5F7F9] px-4 py-2.5">
              <span className="text-[#475569]">Mã xe điện</span>
              <span className="font-semibold text-[#0F172A]">
                {receipt.vehicleId}
              </span>
            </div>
            <div className="flex items-center justify-between rounded-xl bg-[#F5F7F9] px-4 py-2.5">
              <span className="text-[#475569]">Mã pin</span>
              <span className="font-semibold text-[#0F172A]">
                {receipt.batterySerial}
              </span>
            </div>
            <div className="flex items-center justify-between rounded-xl bg-[#F5F7F9] px-4 py-2.5">
              <span className="text-[#475569]">Thời gian đi</span>
              <span className="font-semibold text-[#0F172A]">
                {formatDuration(receipt.durationSec)}
              </span>
            </div>
            <div className="flex items-center justify-between rounded-xl bg-[#F5F7F9] px-4 py-2.5">
              <span className="text-[#475569]">Số phút tính cước</span>
              <span className="font-semibold text-[#0F172A]">
                {receipt.billedMinutes} phút
              </span>
            </div>
            <div className="flex items-center justify-between rounded-xl bg-[#F5F7F9] px-4 py-2.5">
              <span className="text-[#475569]">Giá gốc</span>
              <span className="font-semibold text-[#0F172A]">
                {formatVnd(receipt.grossFee)}
              </span>
            </div>
            <div className="flex items-center justify-between rounded-xl bg-[#F5F7F9] px-4 py-2.5">
              <span className="text-[#475569]">
                Ưu đãi hạng {receipt.tierName} ({receipt.discountPercent}%)
              </span>
              <span className="font-semibold text-[#10B981]">
                -{formatVnd(receipt.discountAmount)}
              </span>
            </div>
          </div>

          <div className="mt-4 flex items-center justify-between rounded-xl bg-[#E6F8F7] px-4 py-3.5">
            <span className="text-sm font-bold text-[#007F79]">
              Tổng thanh toán
            </span>
            <span className="text-xl font-bold text-[#00B5AD]">
              {formatVnd(receipt.finalFee)}
            </span>
          </div>

          {typeof receipt.newBalance === "number" && (
            <div className="mt-3 flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[#10B981]/30 bg-[#ECFDF5] px-4 py-2.5 text-xs">
              <div className="flex items-center gap-2 text-[#065F46]">
                <ShieldCheck className="h-4 w-4 shrink-0 text-[#10B981]" />
                <span className="font-semibold">
                  {receipt.signatureVerified !== false
                    ? "Giao dịch đã được xác thực"
                    : "Chưa xác thực giao dịch"}
                </span>
                {receipt.txCounter !== undefined && (
                  <span className="rounded bg-white/80 px-1.5 py-0.5 font-mono text-[11px]">
                    Mã GD #{receipt.txCounter}
                  </span>
                )}
              </div>
              <span className="font-bold text-[#065F46]">
                Số dư còn lại: {formatVnd(receipt.newBalance)}
              </span>
            </div>
          )}
        </div>
      )}

      {/* Trip Status Summary Card */}
      <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex flex-wrap items-center gap-2.5">
            <span
              className={`inline-flex items-center gap-1.5 rounded-full border px-3 py-1 text-xs font-semibold ${
                isRenting
                  ? "border-[#00B5AD]/35 bg-[#E6F8F7] text-[#007F79]"
                  : "border-[#10B981]/30 bg-[#ECFDF5] text-[#065F46]"
              }`}
            >
              <Bike className="h-3.5 w-3.5" />
              <span>{isRenting ? "Đang trong chuyến đi" : "Sẵn sàng thuê xe"}</span>
            </span>

            {card && (
              <span className="inline-flex items-center gap-1 rounded-full border border-[#E2E8F0] bg-[#F5F7F9] px-3 py-1 text-xs font-semibold text-[#475569]">
                <ShieldCheck className="h-3.5 w-3.5 text-[#00B5AD]" />
                <span>
                  Hạng {card.tierName}
                  {card.discountPercent > 0
                    ? ` • Ưu đãi ${card.discountPercent}%`
                    : " • Giá chuẩn"}
                </span>
              </span>
            )}

            {card && typeof card.walletBalance === "number" && (
              <span
                className={`inline-flex items-center gap-1 rounded-full border px-3 py-1 text-xs font-bold ${
                  card.walletBalance < 10000
                    ? "border-[#F59E0B]/40 bg-[#FFFBEB] text-[#B45309]"
                    : "border-[#00B5AD]/35 bg-[#E6F8F7] text-[#007F79]"
                }`}
              >
                <span>Ví thẻ: {formatVnd(card.walletBalance)}</span>
              </span>
            )}

            {card && (
              <span className="inline-flex items-center gap-1.5 rounded-full border border-[#10B981]/35 bg-[#ECFDF5] px-3 py-1 text-xs font-bold text-[#065F46]">
                <Leaf className="h-3.5 w-3.5 text-[#10B981]" />
                <span>Eco-Points: {ecoPoints.toLocaleString("vi-VN")} điểm</span>
                {ecoPoints > 0 && (
                  <button
                    type="button"
                    disabled={isDisabled}
                    onClick={() => {
                      setRedeemPointsInput(String(ecoPoints));
                      setShowRedeem((prev) => !prev);
                      setActionError(null);
                    }}
                    className="ml-1 rounded-full bg-[#10B981] px-2 py-0.5 text-[11px] font-semibold text-white transition hover:bg-[#059669] disabled:opacity-50"
                  >
                    Đổi sang ví
                  </button>
                )}
              </span>
            )}
          </div>

          <button
            type="button"
            disabled={isDisabled}
            onClick={() => void onRefresh()}
            className="inline-flex h-8 items-center gap-1.5 rounded-lg border border-[#E2E8F0] bg-white px-3 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:bg-[#F0FBFA] hover:text-[#007F79] disabled:opacity-60"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            <span>Làm mới</span>
          </button>
        </div>

        {showRedeem && ecoPoints > 0 && (
          <form
            onSubmit={handleRedeemSubmit}
            className="mt-4 flex flex-wrap items-end gap-3 rounded-xl border border-[#10B981]/35 bg-[#ECFDF5]/60 p-3.5"
          >
            <div className="min-w-[160px] flex-1">
              <label
                htmlFor="redeem-eco-points"
                className="mb-1 block text-xs font-semibold text-[#065F46]"
              >
                Số Eco-Points muốn đổi (1 điểm = 500 đ)
              </label>
              <input
                id="redeem-eco-points"
                type="number"
                min={1}
                max={ecoPoints}
                value={redeemPointsInput}
                disabled={isDisabled}
                onChange={(e) => setRedeemPointsInput(e.target.value)}
                className="h-9 w-full rounded-lg border border-[#10B981]/40 bg-white px-3 text-sm font-semibold text-[#0F172A] focus:border-[#059669] focus:outline-none"
              />
            </div>
            <div className="text-xs font-semibold text-[#065F46]">
              Quy đổi:{" "}
              <span className="text-sm font-bold text-[#059669]">
                +{formatVnd(Math.max(0, Number(redeemPointsInput) || 0) * 500)}
              </span>
            </div>
            <button
              type="submit"
              disabled={isDisabled}
              className="inline-flex h-9 items-center gap-1.5 rounded-lg bg-[#10B981] px-4 text-xs font-semibold text-white transition hover:bg-[#059669] disabled:opacity-60"
            >
              {redeeming ? (
                <Loader2 className="h-3.5 w-3.5 animate-spin" />
              ) : (
                <Leaf className="h-3.5 w-3.5" />
              )}
              <span>Đổi sang ví</span>
            </button>
          </form>
        )}

        <div className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-3">
          <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
            <p className="text-xs font-medium text-[#64748B]">Mã xe điện</p>
            <p className="mt-1 text-sm font-bold text-[#0F172A]">
              {isRenting && rental?.vehicleId ? rental.vehicleId : "—"}
            </p>
          </div>
          <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
            <p className="text-xs font-medium text-[#64748B]">Mã pin</p>
            <p className="mt-1 text-sm font-bold text-[#0F172A]">
              {isRenting && rental?.batterySerial ? rental.batterySerial : "—"}
            </p>
          </div>
          <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
            <p className="text-xs font-medium text-[#64748B]">Giờ nhận xe</p>
            <p className="mt-1 text-sm font-bold text-[#0F172A]">
              {isRenting && rental?.checkoutTs
                ? formatCheckoutTime(rental.checkoutTs)
                : "—"}
            </p>
          </div>
        </div>
      </div>

      {actionError && (
        <div className="flex items-start gap-2.5 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] p-3.5 text-sm text-[#991B1B]">
          <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[#EF4444]" />
          <span>{actionError}</span>
        </div>
      )}

      {/* Renting View vs Fleet Selection View */}
      {isRenting ? (
        <div className="space-y-5">
          {/* Quick Battery Swap Card */}
          <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs sm:p-6">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2.5">
                <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#ECFDF5] text-[#10B981]">
                  <ArrowLeftRight className="h-4 w-4" />
                </span>
                <div>
                  <h3 className="text-sm font-bold text-[#0F172A]">
                    Đổi pin nhanh tại trạm
                  </h3>
                  <p className="text-xs text-[#64748B]">
                    Đổi pin khi còn ≤ 80% • Thưởng +10 Eco-Points khi pin trả 15%–50% (tối đa 3 lần/ngày, cách nhau 5 phút) • Tủ sạc có {availableBatteries.length} pin sẵn sàng
                  </p>
                </div>
              </div>
            </div>

            <form
              onSubmit={handleSwapSubmit}
              className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-3"
            >
              <div>
                <label
                  htmlFor="swap-old-battery"
                  className="mb-1 block text-xs font-semibold text-[#0F172A]"
                >
                  Mã seri pin cũ
                </label>
                <input
                  id="swap-old-battery"
                  type="text"
                  required
                  value={swapOldBattery}
                  disabled={isDisabled}
                  onChange={(e) => {
                    setSwapOldBattery(e.target.value);
                    setActionError(null);
                  }}
                  className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-sm font-medium text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                />
              </div>

              <div>
                <label
                  htmlFor="swap-new-battery"
                  className="mb-1 block text-xs font-semibold text-[#0F172A]"
                >
                  Chọn pin mới đầy trong tủ sạc
                </label>
                {availableBatteries.length > 0 ? (
                  <select
                    id="swap-new-battery"
                    value={swapNewBattery}
                    disabled={isDisabled}
                    onChange={(e) => {
                      setSwapNewBattery(e.target.value);
                      setActionError(null);
                    }}
                    className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-sm font-medium text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                  >
                    {availableBatteries.map((b) => (
                      <option key={b.batterySerial} value={b.batterySerial}>
                        {b.batterySerial} ({b.soc}% · {b.cycleCount} chu kỳ)
                      </option>
                    ))}
                  </select>
                ) : (
                  <input
                    id="swap-new-battery"
                    type="text"
                    required
                    placeholder="Tủ sạc đang hết pin đầy (≥90%)"
                    value={swapNewBattery}
                    disabled={isDisabled}
                    onChange={(e) => {
                      setSwapNewBattery(e.target.value);
                      setActionError(null);
                    }}
                    className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-sm font-medium text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                  />
                )}
              </div>

              <div>
                <label
                  htmlFor="swap-returned-soc"
                  className="mb-1 flex items-center justify-between text-xs font-semibold text-[#0F172A]"
                >
                  <span>Pin trả lại: {swapSoc}%</span>
                  <span
                    className={
                      swapSoc > 80
                        ? "text-[#EF4444]"
                        : swapSoc >= 15 && swapSoc <= 50
                          ? "text-[#10B981]"
                          : "text-[#D97706]"
                    }
                  >
                    {swapSoc > 80
                      ? "Trên 80% (chưa cần đổi)"
                      : swapSoc >= 15 && swapSoc <= 50
                        ? "+10 Eco-Points"
                        : swapSoc < 15
                          ? "0 điểm (<15%)"
                          : "0 điểm (>50%)"}
                  </span>
                </label>
                <input
                  id="swap-returned-soc"
                  type="range"
                  min={0}
                  max={100}
                  value={swapSoc}
                  disabled={isDisabled}
                  onChange={(e) => setSwapSoc(Number(e.target.value))}
                  className="mt-2 h-2 w-full cursor-pointer accent-[#10B981]"
                />
              </div>

              <div className="sm:col-span-3">
                <button
                  type="submit"
                  disabled={isDisabled || !swapNewBattery.trim()}
                  className="inline-flex h-10 w-full items-center justify-center gap-2 rounded-xl bg-[#10B981] px-4 text-sm font-semibold text-white shadow-xs transition hover:bg-[#059669] disabled:cursor-not-allowed disabled:opacity-50"
                >
                  {swapping ? (
                    <>
                      <Loader2 className="h-4 w-4 animate-spin" />
                      <span>Đang xử lý đổi pin...</span>
                    </>
                  ) : (
                    <>
                      <ArrowLeftRight className="h-4 w-4" />
                      <span>Xác nhận đổi pin</span>
                    </>
                  )}
                </button>
              </div>
            </form>
          </div>

          <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs sm:p-6">
          <div className="flex flex-wrap items-center justify-between gap-3 rounded-xl bg-[#E6F8F7] px-4 py-3.5">
            <div className="flex items-center gap-2.5 text-[#007F79]">
              <Clock className="h-5 w-5 text-[#00B5AD]" />
              <span className="text-sm font-semibold">Thời gian chuyến đi</span>
            </div>
            <span className="text-base font-bold text-[#0F172A]">
              Đã thuê: {formatDuration(elapsedSec)}
            </span>
          </div>

          <form onSubmit={handleReturnSubmit} className="mt-5 space-y-4">
            <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 p-4 space-y-4">
              <label className="flex cursor-pointer items-start gap-3">
                <input
                  type="checkbox"
                  checked={dockLocked}
                  disabled={isDisabled}
                  onChange={(e) => {
                    setDockLocked(e.target.checked);
                    setActionError(null);
                  }}
                  className="mt-0.5 h-4 w-4 rounded border-[#CBD5E1] accent-[#00B5AD]"
                />
                <span className="text-sm font-medium text-[#0F172A]">
                  Xác nhận xe đã khóa vào trạm
                  <span className="mt-0.5 block text-xs font-normal text-[#64748B]">
                    Đảm bảo xe được đặt đúng vị trí khóa an toàn tại trạm trước khi thanh toán.
                  </span>
                </span>
              </label>

              <div>
                <label
                  htmlFor="return-battery-select"
                  className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
                >
                  Mã pin trên xe trả
                </label>
                <select
                  id="return-battery-select"
                  value={selectedBattery}
                  disabled={isDisabled}
                  onChange={(e) => {
                    setSelectedBattery(e.target.value);
                    setActionError(null);
                  }}
                  className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-sm font-medium text-[#0F172A] focus:border-[#00B5AD] focus:outline-none disabled:opacity-60"
                >
                  {batteryOptions.map((serial) => (
                    <option key={serial} value={serial}>
                      {serial}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <button
              type="submit"
              disabled={isDisabled}
              className="inline-flex h-11 w-full items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-5 text-sm font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-60"
            >
              {returning ? (
                <>
                  <Loader2 className="h-4 w-4 animate-spin" />
                  <span>Đang hoàn tất trả xe...</span>
                </>
              ) : (
                <>
                  <CheckCircle2 className="h-4 w-4" />
                  <span>Trả xe & Thanh toán</span>
                </>
              )}
            </button>
          </form>
        </div>
        </div>
      ) : (
        <div className="space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div>
              <h3 className="text-base font-bold text-[#0F172A]">
                Chọn xe điện tại trạm
              </h3>
              <p className="text-xs text-[#64748B]">
                Giá cước chuẩn: <strong className="text-[#0F172A]">400 đ / phút</strong>
                {card && card.discountPercent > 0
                  ? ` • Tự động áp dụng ưu đãi ${card.discountPercent}% cho hạng ${card.tierName}`
                  : " • Ưu đãi tự động theo hạng thẻ thành viên"}
              </p>
            </div>
          </div>

          {fleet.length === 0 ? (
            <div className="rounded-2xl border border-[#E2E8F0] bg-white p-8 text-center text-sm text-[#64748B] shadow-xs">
              Hiện chưa có xe điện nào tại trạm. Vui lòng thử làm mới sau ít phút.
            </div>
          ) : (
            <div className="grid grid-cols-1 gap-4 md:grid-cols-2 lg:grid-cols-3">
              {fleet.map((vehicle) => {
                const statusMeta = getVehicleStatusMeta(vehicle.status);
                const isAvailable =
                  (vehicle.status || "").toUpperCase() === "AVAILABLE";
                const isThisRenting = rentingVehicleId === vehicle.vehicleId;
                const soc = Math.max(0, Math.min(100, vehicle.batterySoc ?? 0));

                return (
                  <div
                    key={vehicle.vehicleId}
                    className="flex flex-col justify-between rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs transition hover:border-[#00B5AD]/50"
                  >
                    <div>
                      <div className="flex items-start justify-between gap-2">
                        <div>
                          <h4 className="text-sm font-bold text-[#0F172A]">
                            {vehicle.model}
                          </h4>
                          <p className="mt-0.5 text-xs font-semibold text-[#007F79]">
                            {vehicle.vehicleId}
                          </p>
                        </div>
                        <span
                          className={`inline-flex shrink-0 items-center rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${statusMeta.badgeClass}`}
                        >
                          {statusMeta.label}
                        </span>
                      </div>

                      <div className="mt-4 space-y-2">
                        <div className="flex items-center justify-between text-xs">
                          <span className="inline-flex items-center gap-1 font-medium text-[#475569]">
                            <BatteryCharging className="h-3.5 w-3.5 text-[#00B5AD]" />
                            <span>Dung lượng pin</span>
                          </span>
                          <span className="font-bold text-[#0F172A]">{soc}%</span>
                        </div>
                        <div className="h-2 w-full overflow-hidden rounded-full bg-[#E2E8F0]">
                          <div
                            className={`h-full rounded-full transition-all ${getBatteryColor(soc)}`}
                            style={{ width: `${soc}%` }}
                          />
                        </div>
                        <p className="text-[11px] text-[#64748B]">
                          Mã pin:{" "}
                          <span className="font-semibold text-[#475569]">
                            {vehicle.batterySerial}
                          </span>
                        </p>
                      </div>
                    </div>

                    <div className="mt-5 border-t border-[#E2E8F0] pt-4">
                      <div className="mb-3 flex items-center justify-between text-xs text-[#64748B]">
                        <span>Giá cước</span>
                        <span className="font-semibold text-[#0F172A]">
                          400 đ / phút
                        </span>
                      </div>
                      <button
                        type="button"
                        disabled={!isAvailable || isDisabled}
                        onClick={() => void handleRentVehicle(vehicle)}
                        className="inline-flex h-10 w-full items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:bg-[#E2E8F0] disabled:text-[#64748B]"
                      >
                        {isThisRenting ? (
                          <>
                            <Loader2 className="h-4 w-4 animate-spin" />
                            <span>Đang nhận xe...</span>
                          </>
                        ) : isAvailable ? (
                          <span>Thuê xe này</span>
                        ) : (
                          <span>{statusMeta.label}</span>
                        )}
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}

      {/* On-Card EEPROM 5-Transaction Circular Log */}
      <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Cpu className="h-4 w-4" />
            </span>
            <div>
              <h3 className="text-sm font-bold text-[#0F172A]">
                5 giao dịch gần nhất trên thẻ
              </h3>
              <p className="text-xs text-[#64748B]">
                Lưu trực tiếp trên thẻ thành viên
              </p>
            </div>
          </div>
          <span className="inline-flex items-center rounded-full border border-[#00B5AD]/35 bg-[#E6F8F7] px-2.5 py-0.5 text-[11px] font-semibold text-[#007F79]">
            Lưu trên thẻ ({chipTxLogs.length}/5)
          </span>
        </div>

        {chipTxLogs.length === 0 ? (
          <p className="mt-4 rounded-xl bg-[#F5F7F9] px-4 py-3 text-xs text-[#64748B]">
            Chưa có giao dịch ví điện tử nào trên thẻ.
          </p>
        ) : (
          <div className="mt-4 overflow-x-auto">
            <table className="w-full text-left text-xs">
              <thead>
                <tr className="border-b border-[#E2E8F0] text-[#64748B]">
                  <th className="pb-2 pr-3 font-semibold">Mã GD</th>
                  <th className="pb-2 pr-3 font-semibold">Loại giao dịch</th>
                  <th className="pb-2 pr-3 text-right font-semibold">Số tiền</th>
                  <th className="pb-2 pr-3 text-right font-semibold">Số dư sau GD</th>
                  <th className="pb-2 text-right font-semibold">Thời gian</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#F1F5F9]">
                {chipTxLogs.map((log) => {
                  const isDebit = log.txType === "PAY_RENTAL";
                  const label =
                    log.txType === "TOPUP"
                      ? "Nạp tiền tại quầy"
                      : log.txType === "PAY_RENTAL"
                        ? "Thanh toán thuê xe"
                        : log.txType === "REDEEM_ECO"
                          ? "Đổi Eco-Points sang ví"
                          : log.txType === "ECO_REWARD"
                            ? "Thưởng Eco-Points (đổi pin)"
                            : log.txType;
                  const isPoints = log.txType === "ECO_REWARD";
                  const fmt = (v: number) =>
                    isPoints ? `${v.toLocaleString("vi-VN")} điểm` : formatVnd(v);
                  return (
                    <tr key={log.txCounter} className="text-[#0F172A]">
                      <td className="py-2.5 pr-3 font-mono font-semibold text-[#475569]">
                        #{log.txCounter}
                      </td>
                      <td className="py-2.5 pr-3 font-medium">{label}</td>
                      <td
                        className={`py-2.5 pr-3 text-right font-bold ${
                          isDebit ? "text-[#DC2626]" : "text-[#059669]"
                        }`}
                      >
                        {isDebit ? "-" : "+"}
                        {fmt(log.amount)}
                      </td>
                      <td className="py-2.5 pr-3 text-right font-semibold">
                        {fmt(log.balanceAfter)}
                      </td>
                      <td className="py-2.5 text-right text-[#64748B]">
                        {formatCheckoutTime(log.timestamp)}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
