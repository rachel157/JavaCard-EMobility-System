"use client";

import React, { useMemo, useState } from "react";
import {
  BatteryCharging,
  Bike,
  ChevronDown,
  ChevronUp,
  ExternalLink,
  Loader2,
  LocateFixed,
  MapPin,
  Navigation,
  RefreshCw,
  Search,
} from "lucide-react";
import type { CustomerStationWithVehicles } from "@/types/kiosk";

interface StationsTabProps {
  stations: CustomerStationWithVehicles[];
  loading: boolean;
  userCoords: { lat: number; lng: number } | null;
  onLocate: (coords: { lat: number; lng: number }) => void;
  onRefresh: () => void;
}

export function StationsTab({
  stations,
  loading,
  userCoords,
  onLocate,
  onRefresh,
}: StationsTabProps) {
  const [expandedIds, setExpandedIds] = useState<Record<number, boolean>>({});
  const [searchQuery, setSearchQuery] = useState("");
  const [onlyAvailable, setOnlyAvailable] = useState(false);
  const [locating, setLocating] = useState(false);
  const [geoError, setGeoError] = useState<string | null>(null);

  function toggleStation(id: number) {
    setExpandedIds((prev) => ({
      ...prev,
      [id]: !(prev[id] ?? false),
    }));
  }

  function handleRequestLocation() {
    setGeoError(null);
    if (typeof navigator === "undefined" || !navigator.geolocation) {
      setGeoError("Trình duyệt của bạn không hỗ trợ định vị vị trí.");
      return;
    }
    setLocating(true);
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setLocating(false);
        onLocate({
          lat: pos.coords.latitude,
          lng: pos.coords.longitude,
        });
      },
      (err) => {
        setLocating(false);
        if (err.code === err.PERMISSION_DENIED) {
          setGeoError(
            "Bạn đã từ chối quyền vị trí. Hãy bật quyền định vị trong trình duyệt để tìm trạm gần nhất."
          );
        } else {
          setGeoError("Không thể xác định vị trí lúc này. Vui lòng thử lại.");
        }
      },
      { enableHighAccuracy: true, timeout: 10000, maximumAge: 60000 }
    );
  }

  const filteredStations = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    return stations.filter((st) => {
      if (onlyAvailable && st.availableCount <= 0) return false;
      if (!q) return true;
      return (
        st.name.toLowerCase().includes(q) ||
        st.address.toLowerCase().includes(q) ||
        st.code.toLowerCase().includes(q)
      );
    });
  }, [stations, searchQuery, onlyAvailable]);

  return (
    <div className="space-y-4">
      <div className="flex items-center justify-between gap-2">
        <div>
          <h2 className="text-base font-bold text-[#0F172A]">
            Trạm xe điện Xanh-SM
          </h2>
          <p className="text-xs text-[#64748B]">
            {filteredStations.length} trạm{" "}
            {userCoords ? "· Đã sắp xếp gần bạn nhất" : "đang hoạt động"}
          </p>
        </div>
        <div className="flex items-center gap-1.5">
          <button
            type="button"
            onClick={handleRequestLocation}
            disabled={locating || loading}
            className="inline-flex items-center gap-1.5 rounded-2xl bg-[#00B5AD] px-3 py-2 text-xs font-semibold text-white shadow-sm transition hover:bg-[#009B94] disabled:opacity-60"
          >
            {locating ? (
              <Loader2 className="h-3.5 w-3.5 animate-spin" />
            ) : (
              <LocateFixed className="h-3.5 w-3.5" />
            )}
            <span>{userCoords ? "Định vị lại" : "Gần tôi"}</span>
          </button>
          <button
            type="button"
            onClick={onRefresh}
            disabled={loading}
            aria-label="Làm mới danh sách trạm"
            className="inline-flex items-center justify-center rounded-2xl border border-[#E2E8F0] bg-white p-2 text-[#334155] shadow-sm transition hover:bg-[#F8FAFC] disabled:opacity-60"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
          </button>
        </div>
      </div>

      {/* Search & Filter */}
      <div className="flex items-center gap-2">
        <div className="relative flex-1">
          <Search className="pointer-events-none absolute top-1/2 left-3 h-3.5 w-3.5 -translate-y-1/2 text-[#94A3B8]" />
          <input
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder="Tìm tên hoặc địa chỉ trạm..."
            className="h-9 w-full rounded-2xl border border-[#E2E8F0] bg-white pr-3 pl-8 text-xs text-[#0F172A] outline-none transition focus:border-[#00B5AD] focus:ring-2 focus:ring-[#00B5AD]/20"
          />
        </div>
        <button
          type="button"
          onClick={() => setOnlyAvailable((v) => !v)}
          className={`h-9 shrink-0 rounded-2xl px-3 text-xs font-semibold transition ${
            onlyAvailable
              ? "bg-[#E6F8F7] text-[#007F79] ring-1 ring-[#00B5AD]/40"
              : "border border-[#E2E8F0] bg-white text-[#475569] hover:bg-[#F8FAFC]"
          }`}
        >
          Còn xe
        </button>
      </div>

      {geoError && (
        <div
          role="alert"
          className="rounded-2xl border border-[#F59E0B]/40 bg-[#FFFBEB] px-3.5 py-2.5 text-xs font-medium text-[#92400E]"
        >
          {geoError}
        </div>
      )}

      {filteredStations.length === 0 ? (
        <div className="rounded-3xl border border-[#E2E8F0] bg-white p-8 text-center shadow-sm">
          <div className="mx-auto flex h-12 w-12 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#007F79]">
            <MapPin className="h-6 w-6" />
          </div>
          <p className="mt-3 text-sm font-semibold text-[#0F172A]">
            Không tìm thấy trạm phù hợp
          </p>
          <p className="mt-1 text-xs text-[#64748B]">
            Thử xóa bộ lọc hoặc bấm làm mới để xem tất cả trạm.
          </p>
        </div>
      ) : (
        <div className="space-y-3">
          {filteredStations.map((station, idx) => {
            const isExpanded =
              expandedIds[station.id] ??
              (idx === 0 && Object.keys(expandedIds).length === 0);
            const hasDistance =
              station.distanceKm !== null && station.distanceKm !== undefined;
            const isNearest = Boolean(userCoords && hasDistance && idx === 0);
            const hasCoords =
              station.latitude !== null && station.longitude !== null;

            return (
              <div
                key={station.id}
                className={`overflow-hidden rounded-3xl border bg-white shadow-sm ${
                  isNearest ? "border-[#00B5AD]/60" : "border-[#E2E8F0]"
                }`}
              >
                <div className="p-4">
                  <button
                    type="button"
                    onClick={() => toggleStation(station.id)}
                    className="flex w-full items-start justify-between gap-3 text-left"
                  >
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center gap-2">
                        <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#007F79]">
                          <MapPin className="h-4 w-4" />
                        </span>
                        <div className="min-w-0">
                          <div className="flex items-center gap-1.5">
                            <h3 className="truncate text-sm font-bold text-[#0F172A]">
                              {station.name}
                            </h3>
                            {isNearest && (
                              <span className="shrink-0 rounded-full bg-[#00B5AD] px-2 py-0.5 text-[10px] font-bold text-white">
                                Gần nhất
                              </span>
                            )}
                          </div>
                          <p className="truncate text-xs text-[#64748B]">
                            {station.address}
                          </p>
                        </div>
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

                  <div className="mt-3 flex flex-wrap items-center justify-between gap-2">
                    <div className="flex flex-wrap items-center gap-1.5">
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
                      {hasDistance && (
                        <span className="inline-flex items-center gap-1 rounded-full bg-[#F1F5F9] px-2.5 py-1 text-xs font-semibold text-[#334155]">
                          <Navigation className="h-3 w-3 text-[#00B5AD]" />
                          Cách {station.distanceKm!.toLocaleString("vi-VN")} km
                        </span>
                      )}
                    </div>

                    {hasCoords && (
                      <a
                        href={`https://www.google.com/maps/dir/?api=1&destination=${station.latitude},${station.longitude}`}
                        target="_blank"
                        rel="noopener noreferrer"
                        className="inline-flex items-center gap-1 rounded-xl border border-[#00B5AD]/35 bg-[#F0FBFA] px-2.5 py-1 text-xs font-semibold text-[#007F79] transition hover:bg-[#E6F8F7]"
                      >
                        <span>Chỉ đường</span>
                        <ExternalLink className="h-3 w-3" />
                      </a>
                    )}
                  </div>
                </div>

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
