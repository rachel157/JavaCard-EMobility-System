"use client";

import React, { useState } from "react";
import {
  BatteryCharging,
  Bike,
  ChevronDown,
  ChevronUp,
  MapPin,
  RefreshCw,
} from "lucide-react";
import type { CustomerStationWithVehicles } from "@/types/kiosk";

interface StationsTabProps {
  stations: CustomerStationWithVehicles[];
  loading: boolean;
  onRefresh: () => void;
}

export function StationsTab({
  stations,
  loading,
  onRefresh,
}: StationsTabProps) {
  const [expandedIds, setExpandedIds] = useState<Record<number, boolean>>(() => {
    const initial: Record<number, boolean> = {};
    if (stations[0]) {
      initial[stations[0].id] = true;
    }
    return initial;
  });

  function toggleStation(id: number) {
    setExpandedIds((prev) => ({
      ...prev,
      [id]: !(prev[id] ?? false),
    }));
  }

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-base font-bold text-[#0F172A]">
            Trạm xe điện Xanh-SM
          </h2>
          <p className="text-xs text-[#64748B]">
            {stations.length} trạm đang hoạt động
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

      {stations.length === 0 ? (
        <div className="rounded-3xl border border-[#E2E8F0] bg-white p-8 text-center shadow-sm">
          <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#007F79]">
            <MapPin className="h-6 w-6" />
          </div>
          <p className="mt-3 text-sm font-semibold text-[#0F172A]">
            Chưa có dữ liệu trạm xe
          </p>
          <p className="mt-1 text-xs text-[#64748B]">
            Vui lòng thử làm mới sau ít phút.
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {stations.map((station, idx) => {
            const isExpanded =
              expandedIds[station.id] ?? (idx === 0 && Object.keys(expandedIds).length === 0);

            return (
              <div
                key={station.id}
                className="overflow-hidden rounded-3xl border border-[#E2E8F0] bg-white shadow-sm"
              >
                <button
                  type="button"
                  onClick={() => toggleStation(station.id)}
                  className="flex w-full items-start justify-between gap-3 p-4 text-left transition hover:bg-[#F8FAFC]"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-2">
                      <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#007F79]">
                        <MapPin className="h-4 w-4" />
                      </span>
                      <div className="min-w-0">
                        <h3 className="truncate text-sm font-bold text-[#0F172A]">
                          {station.name}
                        </h3>
                        <p className="truncate text-xs text-[#64748B]">
                          {station.address}
                        </p>
                      </div>
                    </div>

                    <div className="mt-3 flex items-center gap-2">
                      <span
                        className={`inline-flex items-center gap-1 rounded-full px-2.5 py-1 text-xs font-semibold ${
                          station.availableCount > 0
                            ? "bg-[#E6F8F7] text-[#007F79]"
                            : "bg-[#FEF2F2] text-[#B91C1C]"
                        }`}
                      >
                        <Bike className="h-3.5 w-3.5" />
                        {station.availableCount} / {station.totalCount} xe sẵn sàng
                      </span>
                    </div>
                  </div>

                  <span className="mt-1 rounded-xl bg-[#F5F7F9] p-1.5 text-[#64748B]">
                    {isExpanded ? (
                      <ChevronUp className="h-4 w-4" />
                    ) : (
                      <ChevronDown className="h-4 w-4" />
                    )}
                  </span>
                </button>

                {isExpanded && (
                  <div className="border-t border-[#F1F5F9] bg-[#FAFCFD] px-4 py-3">
                    {station.vehicles.length === 0 ? (
                      <p className="py-2 text-center text-xs text-[#64748B]">
                        Trạm hiện chưa có xe được phân bổ.
                      </p>
                    ) : (
                      <div className="space-y-2.5">
                        {station.vehicles.map((vehicle) => {
                          const soc = Math.max(
                            0,
                            Math.min(100, Math.round(vehicle.batterySoc ?? 0))
                          );
                          const batteryBarColor =
                            soc >= 50
                              ? "bg-[#00B5AD]"
                              : soc >= 25
                                ? "bg-[#F59E0B]"
                                : "bg-[#EF4444]";

                          const statusInfo = getVehicleStatusStyle(vehicle.status);

                          return (
                            <div
                              key={vehicle.vehicleId}
                              className="rounded-2xl border border-[#E2E8F0] bg-white p-3"
                            >
                              <div className="flex items-start justify-between gap-2">
                                <div className="min-w-0">
                                  <p className="truncate text-sm font-semibold text-[#0F172A]">
                                    {vehicle.model}
                                  </p>
                                  <p className="mt-0.5 font-mono text-xs text-[#64748B]">
                                    {vehicle.vehicleId}
                                  </p>
                                </div>
                                <span
                                  className={`shrink-0 rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${statusInfo.className}`}
                                >
                                  {statusInfo.label}
                                </span>
                              </div>

                              <div className="mt-2.5">
                                <div className="mb-1 flex items-center justify-between text-[11px]">
                                  <span className="inline-flex items-center gap-1 font-medium text-[#475569]">
                                    <BatteryCharging className="h-3.5 w-3.5 text-[#007F79]" />
                                    Dung lượng pin
                                  </span>
                                  <span className="font-bold text-[#0F172A]">
                                    {soc}%
                                  </span>
                                </div>
                                <div className="h-2 w-full overflow-hidden rounded-full bg-[#E2E8F0]">
                                  <div
                                    className={`h-full rounded-full transition-all ${batteryBarColor}`}
                                    style={{ width: `${soc}%` }}
                                  />
                                </div>
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}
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

function getVehicleStatusStyle(status: string): {
  label: string;
  className: string;
} {
  const normalized = (status ?? "").toUpperCase();
  if (normalized === "AVAILABLE") {
    return {
      label: "Sẵn sàng",
      className: "bg-[#ECFDF5] text-[#059669]",
    };
  }
  if (normalized === "RENTED") {
    return {
      label: "Đang thuê",
      className: "bg-[#FFFBEB] text-[#D97706]",
    };
  }
  return {
    label: "Bảo trì",
    className: "bg-[#FEF2F2] text-[#DC2626]",
  };
}
