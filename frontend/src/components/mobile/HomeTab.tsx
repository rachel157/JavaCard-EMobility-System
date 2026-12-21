"use client";

import React, { useEffect, useState } from "react";
import {
  Bike,
  Clock,
  CreditCard,
  Lock,
  MapPin,
  PiggyBank,
  Route,
  ShieldCheck,
  Sparkles,
} from "lucide-react";
import type { CustomerAppOverview } from "@/types/kiosk";
import {
  formatCardUid,
  formatElapsedTimer,
  formatVnd,
  getInitials,
} from "./formatters";

interface HomeTabProps {
  overview: CustomerAppOverview;
  avatarVersion: number;
  onGoToStations: () => void;
  onGoToTrips: () => void;
}

export function HomeTab({
  overview,
  avatarVersion,
  onGoToStations,
  onGoToTrips,
}: HomeTabProps) {
  const { profile, cards, activeRental, stats } = overview;
  const primaryCard =
    cards.find((c) => c.status.toUpperCase() === "ACTIVE") ?? cards[0] ?? null;

  const [avatarFailed, setAvatarFailed] = useState(false);
  const [nowMs, setNowMs] = useState(() => Date.now());

  useEffect(() => {
    setAvatarFailed(false);
  }, [profile.hasAvatar, profile.avatarUrl, avatarVersion]);

  useEffect(() => {
    if (!activeRental) return;
    setNowMs(Date.now());
    const timer = window.setInterval(() => {
      setNowMs(Date.now());
    }, 1000);
    return () => window.clearInterval(timer);
  }, [activeRental]);

  const isCardLocked =
    primaryCard?.status.toUpperCase() === "LOCKED";
  const pinStatusText = !primaryCard
    ? "Chưa có thẻ vật lý"
    : isCardLocked
      ? "Thẻ đang bị khóa"
      : primaryCard.pinLocked
        ? "PIN đang bị khóa"
        : primaryCard.hasPin
          ? "PIN đã kích hoạt"
          : "Chưa đặt mã PIN";

  return (
    <div className="space-y-4">
      {/* Greeting + Circular Avatar */}
      <div className="flex items-center justify-between gap-3 rounded-3xl border border-[#E2E8F0] bg-white p-4 shadow-sm">
        <div className="min-w-0">
          <p className="text-xs font-medium text-[#64748B]">Xin chào,</p>
          <h2 className="truncate text-lg font-bold text-[#0F172A]">
            {profile.fullName}
          </h2>
          <p className="mt-0.5 text-xs text-[#64748B]">
            Mã KH:{" "}
            <span className="font-semibold text-[#007F79]">
              {profile.customerCode}
            </span>
          </p>
        </div>

        <div className="relative h-14 w-14 shrink-0 overflow-hidden rounded-full bg-[#E6F8F7] ring-2 ring-[#00B5AD]/30">
          {(profile.avatarUrl || profile.hasAvatar) && !avatarFailed ? (
            // eslint-disable-next-line @next/next/no-img-element
            <img
              src={profile.avatarUrl || `/api/customer/avatar?v=${avatarVersion}`}
              alt={profile.fullName}
              onError={() => setAvatarFailed(true)}
              className="h-full w-full object-cover"
            />
          ) : (
            <div className="flex h-full w-full items-center justify-center text-base font-bold text-[#007F79]">
              {getInitials(profile.fullName)}
            </div>
          )}
        </div>
      </div>

      {/* Sleek Xanh-SM Digital Member Card */}
      <div className="relative overflow-hidden rounded-[26px] bg-gradient-to-br from-[#00C4BB] via-[#00B5AD] to-[#007F79] p-5 text-white shadow-md">
        <div
          className="pointer-events-none absolute -right-12 -top-12 h-44 w-44 rounded-full bg-white/10"
          aria-hidden="true"
        />
        <div
          className="pointer-events-none absolute -bottom-14 -left-10 h-36 w-36 rounded-full bg-white/10"
          aria-hidden="true"
        />

        <div className="relative flex items-start justify-between gap-3">
          <div>
            <p className="text-[11px] font-semibold uppercase tracking-widest text-white/80">
              Thẻ Thành Viên Điện Tử
            </p>
            <p className="mt-0.5 text-xl font-bold tracking-tight">Xanh-SM</p>
          </div>

          <div className="flex flex-col items-end gap-1">
            <span className="inline-flex items-center gap-1 rounded-full bg-white/20 px-3 py-1 text-xs font-bold backdrop-blur-sm">
              <Sparkles className="h-3.5 w-3.5" />
              {primaryCard ? primaryCard.tierName : "Thành viên App"}
            </span>
            {primaryCard && (
              <span className="text-[11px] font-semibold text-white/90">
                Ưu đãi -{primaryCard.discountPercent}%
              </span>
            )}
          </div>
        </div>

        <div className="relative mt-6 flex items-end justify-between gap-3">
          <div>
            <p className="text-[11px] uppercase tracking-wider text-white/75">
              Mã thẻ vật lý
            </p>
            <p className="mt-1 font-mono text-base font-semibold tracking-wider">
              {primaryCard
                ? formatCardUid(primaryCard.cardUid)
                : "Chưa liên kết thẻ vật lý"}
            </p>
          </div>
          {primaryCard && typeof primaryCard.walletBalance === "number" && (
            <div className="text-right">
              <p className="text-[10px] uppercase tracking-wider text-white/75">
                Số dư ví thẻ
              </p>
              <p className="mt-0.5 text-base font-extrabold tracking-tight">
                {formatVnd(primaryCard.walletBalance)}
              </p>
            </div>
          )}
        </div>

        <div className="relative mt-5 flex items-center justify-between border-t border-white/20 pt-3.5 text-xs">
          <div className="flex items-center gap-1.5 text-white/95">
            {isCardLocked || primaryCard?.pinLocked ? (
              <Lock className="h-3.5 w-3.5 text-amber-200" />
            ) : (
              <ShieldCheck className="h-3.5 w-3.5 text-emerald-200" />
            )}
            <span className="font-medium">{pinStatusText}</span>
          </div>
          <div className="flex items-center gap-1 text-white/85">
            <CreditCard className="h-3.5 w-3.5" />
            <span>{cards.length} thẻ</span>
          </div>
        </div>
      </div>

      {/* Active Trip Banner */}
      {activeRental && (
        <button
          type="button"
          onClick={onGoToTrips}
          className="w-full rounded-3xl border border-[#00B5AD]/35 bg-[#E6F8F7] p-4 text-left shadow-sm transition hover:bg-[#D9F4F2]"
        >
          <div className="flex items-center justify-between gap-2">
            <span className="inline-flex items-center gap-1.5 rounded-full bg-[#00B5AD] px-2.5 py-1 text-[11px] font-bold text-white">
              <span className="h-1.5 w-1.5 animate-pulse rounded-full bg-white" />
              Đang trong chuyến đi
            </span>
            <span className="inline-flex items-center gap-1 font-mono text-sm font-bold text-[#007F79]">
              <Clock className="h-4 w-4" />
              {formatElapsedTimer(activeRental.checkoutAt, nowMs)}
            </span>
          </div>

          <div className="mt-3 flex items-center justify-between gap-3">
            <div className="min-w-0">
              <p className="flex items-center gap-1.5 text-sm font-bold text-[#0F172A]">
                <Bike className="h-4 w-4 shrink-0 text-[#007F79]" />
                <span className="truncate">
                  {activeRental.vehicleModel || "Xe điện Xanh-SM"} •{" "}
                  {activeRental.vehicleId}
                </span>
              </p>
              {activeRental.startStationName && (
                <p className="mt-1 flex items-center gap-1 truncate text-xs text-[#475569]">
                  <MapPin className="h-3.5 w-3.5 shrink-0 text-[#007F79]" />
                  Nhận tại: {activeRental.startStationName}
                </p>
              )}
            </div>
          </div>
        </button>
      )}

      {/* Quick Stats */}
      <div className="grid grid-cols-2 gap-3">
        <div className="rounded-3xl border border-[#E2E8F0] bg-white p-4 shadow-sm">
          <div className="flex h-9 w-9 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#007F79]">
            <Route className="h-4 w-4" />
          </div>
          <p className="mt-3 text-xs font-medium text-[#64748B]">
            Tổng chuyến đi
          </p>
          <p className="mt-1 text-2xl font-bold text-[#0F172A]">
            {stats.totalTrips}
          </p>
          <p className="mt-0.5 text-[11px] text-[#64748B]">
            {stats.completedTrips} chuyến hoàn thành
          </p>
        </div>

        <div className="rounded-3xl border border-[#E2E8F0] bg-white p-4 shadow-sm">
          <div className="flex h-9 w-9 items-center justify-center rounded-2xl bg-[#ECFDF5] text-[#059669]">
            <PiggyBank className="h-4 w-4" />
          </div>
          <p className="mt-3 text-xs font-medium text-[#64748B]">
            Đã tiết kiệm
          </p>
          <p className="mt-1 text-xl font-bold text-[#00B5AD]">
            {formatVnd(stats.totalSaved)}
          </p>
          <p className="mt-0.5 text-[11px] text-[#64748B]">
            Chi tiêu: {formatVnd(stats.totalSpent)}
          </p>
        </div>
      </div>

      {/* Quick Action CTA */}
      <div className="rounded-3xl border border-[#E2E8F0] bg-white p-4 shadow-sm">
        <div className="flex items-center justify-between gap-3">
          <div>
            <h3 className="text-sm font-bold text-[#0F172A]">
              Tìm xe điện gần bạn
            </h3>
            <p className="mt-0.5 text-xs text-[#64748B]">
              Xem nhanh tình trạng pin và xe sẵn sàng tại các trạm.
            </p>
          </div>
          <button
            type="button"
            onClick={onGoToStations}
            className="shrink-0 rounded-2xl bg-[#00B5AD] px-3.5 py-2 text-xs font-semibold text-white transition hover:bg-[#009B94]"
          >
            Xem trạm
          </button>
        </div>
      </div>
    </div>
  );
}
