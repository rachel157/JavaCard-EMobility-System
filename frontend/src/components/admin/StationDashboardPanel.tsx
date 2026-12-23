"use client";

import React from "react";
import {
  Banknote,
  BatteryCharging,
  Bike,
  CreditCard,
  MapPin,
} from "lucide-react";
import type { AdminDashboardData } from "@/types/kiosk";

export interface StationDashboardPanelProps {
  dashboard: AdminDashboardData | null;
  onNavigateTab?: (tab: "cards" | "fleet" | "batteries" | "trips") => void;
}

function formatVnd(amount: number): string {
  return `${(amount ?? 0).toLocaleString("vi-VN")} đ`;
}

export function StationDashboardPanel({
  dashboard,
  onNavigateTab,
}: StationDashboardPanelProps) {
  const ov = dashboard?.overview;
  const stationRows = dashboard?.stations ?? [];

  return (
    <div className="space-y-6">
      {/* 4 System-Wide KPI Cards */}
      <section className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <button
          type="button"
          onClick={() => onNavigateTab?.("trips")}
          className="rounded-2xl border border-[#E2E8F0] bg-white p-5 text-left shadow-xs transition hover:border-[#00B5AD]/60"
        >
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-[#64748B]">
              Tổng doanh thu
            </p>
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#ECFDF5] text-[#10B981]">
              <Banknote className="h-4 w-4" />
            </span>
          </div>
          <p className="mt-3 text-2xl font-bold text-[#0F172A]">
            {formatVnd(ov?.totalRevenue ?? 0)}
          </p>
          <p className="mt-1 text-[11px] text-[#64748B]">
            {(ov?.totalTrips ?? 0).toLocaleString("vi-VN")} chuyến ·{" "}
            {ov?.activeTrips ?? 0} đang chạy
          </p>
        </button>

        <button
          type="button"
          onClick={() => onNavigateTab?.("fleet")}
          className="rounded-2xl border border-[#E2E8F0] bg-white p-5 text-left shadow-xs transition hover:border-[#00B5AD]/60"
        >
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-[#64748B]">
              Đội xe sẵn sàng
            </p>
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Bike className="h-4 w-4" />
            </span>
          </div>
          <p className="mt-3 text-2xl font-bold text-[#0F172A]">
            {ov?.availableVehicles ?? 0}{" "}
            <span className="text-sm font-medium text-[#64748B]">
              / {ov?.totalVehicles ?? 0} xe
            </span>
          </p>
          <p className="mt-1 text-[11px] text-[#64748B]">
            Đang thuê: {ov?.rentedVehicles ?? 0} · Bảo trì:{" "}
            {ov?.maintenanceVehicles ?? 0}
          </p>
        </button>

        <button
          type="button"
          onClick={() => onNavigateTab?.("batteries")}
          className="rounded-2xl border border-[#E2E8F0] bg-white p-5 text-left shadow-xs transition hover:border-[#00B5AD]/60"
        >
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-[#64748B]">
              Pin tủ sẵn sàng (≥90%)
            </p>
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#FFFBEB] text-[#D97706]">
              <BatteryCharging className="h-4 w-4" />
            </span>
          </div>
          <p className="mt-3 text-2xl font-bold text-[#0F172A]">
            {ov?.availableBatteries ?? 0}{" "}
            <span className="text-sm font-medium text-[#64748B]">
              / {ov?.totalBatteries ?? 0} pin
            </span>
          </p>
          <p className="mt-1 text-[11px] text-[#64748B]">
            Đang sạc: {ov?.chargingBatteries ?? 0} · Gắn xe:{" "}
            {ov?.inUseBatteries ?? 0} · Bảo trì: {ov?.maintenanceBatteries ?? 0}
          </p>
        </button>

        <button
          type="button"
          onClick={() => onNavigateTab?.("cards")}
          className="rounded-2xl border border-[#E2E8F0] bg-white p-5 text-left shadow-xs transition hover:border-[#00B5AD]/60"
        >
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-[#64748B]">
              Thẻ thành viên lưu hành
            </p>
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#EFF6FF] text-[#2563EB]">
              <CreditCard className="h-4 w-4" />
            </span>
          </div>
          <p className="mt-3 text-2xl font-bold text-[#0F172A]">
            {(ov?.activeCards ?? 0).toLocaleString("vi-VN")}
          </p>
          <p className="mt-1 text-[11px] text-[#64748B]">
            Đang khóa: {ov?.lockedCards ?? 0} · Trạm hoạt động:{" "}
            {ov?.activeStations ?? 0}/{ov?.totalStations ?? 0}
          </p>
        </button>
      </section>

      {/* Per-Station KPI Table */}
      <section className="overflow-hidden rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex items-center gap-2.5 border-b border-[#E2E8F0] px-5 py-4">
          <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
            <MapPin className="h-4 w-4" />
          </span>
          <div>
            <h2 className="text-sm font-bold text-[#0F172A]">
              Hiệu suất &amp; Tài sản theo từng trạm ({stationRows.length})
            </h2>
            <p className="text-xs text-[#64748B]">
              Theo dõi tình trạng đội xe, tủ sạc pin, thẻ phát hành và doanh thu theo từng trạm Xanh-SM.
            </p>
          </div>
        </div>

        <div className="overflow-x-auto">
          <table className="w-full min-w-[820px] text-left text-xs">
            <thead>
              <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
                <th className="px-4 py-3">Trạm</th>
                <th className="px-4 py-3">Trạng thái</th>
                <th className="px-4 py-3">Xe (Sẵn sàng / Tổng)</th>
                <th className="px-4 py-3">Pin tủ (Sẵn / Sạc / Bảo trì)</th>
                <th className="px-4 py-3 text-right">Thẻ hoạt động</th>
                <th className="px-4 py-3 text-right">Chuyến đi</th>
                <th className="px-4 py-3 text-right">Doanh thu</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#E2E8F0]">
              {stationRows.map((s) => {
                const isActive = s.status === "ACTIVE";
                return (
                  <tr key={s.stationId} className="hover:bg-[#F8FAFC]">
                    <td className="px-4 py-3">
                      <p className="font-semibold text-[#0F172A]">{s.name}</p>
                      <p className="font-mono text-[11px] text-[#64748B]">
                        {s.code}
                      </p>
                    </td>
                    <td className="px-4 py-3">
                      <span
                        className={`inline-flex rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                          isActive
                            ? "bg-[#ECFDF5] text-[#059669]"
                            : "bg-[#F1F5F9] text-[#64748B]"
                        }`}
                      >
                        {isActive ? "Hoạt động" : "Tạm ngưng"}
                      </span>
                    </td>
                    <td className="px-4 py-3">
                      <span className="font-bold text-[#059669]">
                        {s.vehiclesAvailable}
                      </span>{" "}
                      / {s.vehiclesTotal}
                      {s.vehiclesRented > 0 && (
                        <span className="ml-1.5 text-[11px] text-[#007F79]">
                          ({s.vehiclesRented} đang thuê)
                        </span>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      <span className="font-bold text-[#059669]">
                        {s.batteriesAvailable}
                      </span>{" "}
                      /{" "}
                      <span className="font-semibold text-[#D97706]">
                        {s.batteriesCharging}
                      </span>{" "}
                      /{" "}
                      <span className="font-semibold text-[#DC2626]">
                        {s.batteriesMaintenance}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-right font-semibold text-[#0F172A]">
                      {s.activeCards}
                    </td>
                    <td className="px-4 py-3 text-right text-[#475569]">
                      {s.totalTrips.toLocaleString("vi-VN")}
                    </td>
                    <td className="px-4 py-3 text-right font-bold text-[#0F172A]">
                      {formatVnd(s.revenue)}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
