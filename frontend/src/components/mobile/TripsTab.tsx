"use client";

import React from "react";
import {
  Bike,
  Clock,
  MapPin,
  Receipt,
  RefreshCw,
  Route,
  Sparkles,
} from "lucide-react";
import type { CustomerAppTrip } from "@/types/kiosk";
import {
  formatDateTime,
  formatDuration,
  formatVnd,
} from "./formatters";

interface TripsTabProps {
  trips: CustomerAppTrip[];
  loading: boolean;
  onRefresh: () => void;
}

export function TripsTab({ trips, loading, onRefresh }: TripsTabProps) {
  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-base font-bold text-[#0F172A]">
            Lịch sử chuyến đi
          </h2>
          <p className="text-xs text-[#64748B]">
            {trips.length} chuyến đi được ghi nhận
          </p>
        </div>
        <button
          type="button"
          onClick={onRefresh}
          disabled={loading}
          className="inline-flex items-center gap-1.5 rounded-2xl border border-[#E2E8F0] bg-white px-3 py-2 text-xs font-semibold text-[#334155] shadow-sm transition hover:bg-[#F8FAFC] disabled:opacity-60"
        >
          <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
          Làm mới
        </button>
      </div>

      {trips.length === 0 ? (
        <div className="rounded-3xl border border-[#E2E8F0] bg-white px-6 py-10 text-center shadow-sm">
          <div className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#007F79]">
            <Route className="h-7 w-7" />
          </div>
          <h3 className="mt-4 text-sm font-bold text-[#0F172A]">
            Bạn chưa có chuyến đi nào
          </h3>
          <p className="mt-1.5 text-xs leading-relaxed text-[#64748B]">
            Quẹt thẻ thành viên tại trạm Xanh-SM để bắt đầu hành trình xanh đầu
            tiên của bạn.
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {trips.map((trip) => {
            const statusUpper = (trip.status ?? "").toUpperCase();
            const isActive = statusUpper === "ACTIVE";
            const isForceClosed = statusUpper === "FORCE_CLOSED";
            const saved = trip.discountAmount ?? 0;

            return (
              <div
                key={trip.id}
                className="rounded-3xl border border-[#E2E8F0] bg-white p-4 shadow-sm"
              >
                {/* Header: Vehicle + Status pill */}
                <div className="flex items-start justify-between gap-2">
                  <div className="flex items-center gap-2.5 min-w-0">
                    <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#007F79]">
                      <Bike className="h-5 w-5" />
                    </span>
                    <div className="min-w-0">
                      <p className="truncate text-sm font-bold text-[#0F172A]">
                        {trip.vehicleModel || "Xe điện Xanh-SM"}
                      </p>
                      <p className="font-mono text-xs text-[#64748B]">
                        {trip.vehicleId}
                      </p>
                    </div>
                  </div>

                  <span
                    className={`shrink-0 rounded-full px-2.5 py-1 text-[11px] font-semibold ${
                      isActive
                        ? "bg-[#E6F8F7] text-[#007F79]"
                        : isForceClosed
                          ? "bg-[#FFFBEB] text-[#B45309]"
                          : "bg-[#ECFDF5] text-[#059669]"
                    }`}
                  >
                    {isActive
                      ? "Đang thuê"
                      : isForceClosed
                        ? "Đóng cưỡng chế"
                        : "Hoàn thành"}
                  </span>
                </div>

                {/* Stations & Time */}
                <div className="mt-3.5 space-y-2 rounded-2xl bg-[#F8FAFC] p-3 text-xs">
                  <div className="flex items-start gap-2">
                    <MapPin className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[#00B5AD]" />
                    <div className="min-w-0 flex-1">
                      <span className="text-[#64748B]">Điểm nhận: </span>
                      <span className="font-semibold text-[#0F172A]">
                        {trip.startStationName || "Trạm Xanh-SM"}
                      </span>
                      <p className="text-[11px] text-[#64748B]">
                        {formatDateTime(trip.checkoutAt)}
                      </p>
                    </div>
                  </div>

                  {!isActive && (
                    <div className="flex items-start gap-2 border-t border-[#E2E8F0] pt-2">
                      <MapPin className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[#059669]" />
                      <div className="min-w-0 flex-1">
                        <span className="text-[#64748B]">Điểm trả: </span>
                        <span className="font-semibold text-[#0F172A]">
                          {trip.endStationName || trip.startStationName || "Trạm Xanh-SM"}
                        </span>
                        <p className="text-[11px] text-[#64748B]">
                          {formatDateTime(trip.returnAt)}
                        </p>
                      </div>
                    </div>
                  )}
                </div>

                {/* Fee Breakdown */}
                {isActive ? (
                  <div className="mt-3 flex items-center justify-between text-xs text-[#475569]">
                    <span className="inline-flex items-center gap-1">
                      <Clock className="h-3.5 w-3.5 text-[#007F79]" />
                      Chuyến đi đang diễn ra
                    </span>
                    <span className="font-semibold text-[#007F79]">
                      Tính cước khi trả xe
                    </span>
                  </div>
                ) : isForceClosed && trip.finalFee == null ? (
                  <div className="mt-3 border-t border-[#F1F5F9] pt-3 text-xs text-[#92400E]">
                    Phiên thuê đã được quản trị viên đóng cưỡng chế.
                  </div>
                ) : (
                  <div className="mt-3.5 space-y-1.5 border-t border-[#F1F5F9] pt-3 text-xs">
                    <div className="flex items-center justify-between text-[#475569]">
                      <span className="inline-flex items-center gap-1">
                        <Clock className="h-3.5 w-3.5 text-[#64748B]" />
                        Thời lượng
                      </span>
                      <span className="font-medium text-[#0F172A]">
                        {formatDuration(trip.durationSec)}
                        {trip.billedMinutes != null
                          ? ` (${trip.billedMinutes} phút tính cước)`
                          : ""}
                      </span>
                    </div>

                    <div className="flex items-center justify-between text-[#475569]">
                      <span className="inline-flex items-center gap-1">
                        <Receipt className="h-3.5 w-3.5 text-[#64748B]" />
                        Giá gốc
                      </span>
                      <span className="font-medium text-[#0F172A]">
                        {formatVnd(trip.grossFee)}
                      </span>
                    </div>

                    {saved > 0 && (
                      <div className="flex items-center justify-between text-[#059669]">
                        <span className="inline-flex items-center gap-1">
                          <Sparkles className="h-3.5 w-3.5" />
                          Ưu đãi thành viên
                          {trip.discountPercent ? ` (-${trip.discountPercent}%)` : ""}
                        </span>
                        <span className="font-semibold">
                          -{formatVnd(saved)}
                        </span>
                      </div>
                    )}

                    <div className="flex items-center justify-between border-t border-dashed border-[#E2E8F0] pt-2">
                      <span className="text-xs font-bold text-[#0F172A]">
                        Thành tiền
                      </span>
                      <span className="text-base font-bold text-[#00B5AD]">
                        {formatVnd(trip.finalFee)}
                      </span>
                    </div>
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
