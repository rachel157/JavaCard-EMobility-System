"use client";

import React, { useMemo, useState } from "react";
import {
  AlertCircle,
  ArrowRightLeft,
  BatteryCharging,
  BatteryFull,
  Check,
  Loader2,
  Plus,
  RotateCcw,
  Search,
  Wrench,
  X,
  Zap,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import { filterBatteries, hasActiveFilter } from "@/lib/listFilters";
import type { BatteryItem, StationItem } from "@/types/kiosk";

export interface BatteryCabinetPanelProps {
  batteries: BatteryItem[];
  stations?: StationItem[];
  showStationSelect?: boolean;
  busy?: boolean;
  onCreateBattery: (payload: {
    batterySerial: string;
    stationId?: number | null;
    soc: number;
  }) => Promise<void>;
  onChargeFull: (batterySerial: string) => Promise<void>;
  onToggleMaintenance: (
    batterySerial: string,
    maintenance: boolean
  ) => Promise<void>;
  onTransferBattery?: (
    batterySerial: string,
    targetStationId: number
  ) => Promise<void>;
}

function getBatteryStatusMeta(status: string) {
  switch ((status || "").toUpperCase()) {
    case "AVAILABLE":
      return {
        label: "Sẵn sàng đổi",
        cls: "bg-[#ECFDF5] text-[#059669] border-[#10B981]/30",
      };
    case "CHARGING":
      return {
        label: "Đang sạc",
        cls: "bg-[#FFFBEB] text-[#B45309] border-[#F59E0B]/35",
      };
    case "IN_USE":
      return {
        label: "Đang gắn xe",
        cls: "bg-[#EFF6FF] text-[#1D4ED8] border-[#3B82F6]/30",
      };
    default:
      return {
        label: "Bảo trì",
        cls: "bg-[#FEF2F2] text-[#DC2626] border-[#EF4444]/30",
      };
  }
}

export function BatteryCabinetPanel({
  batteries,
  stations = [],
  showStationSelect = false,
  busy = false,
  onCreateBattery,
  onChargeFull,
  onToggleMaintenance,
  onTransferBattery,
}: BatteryCabinetPanelProps) {
  const [serial, setSerial] = useState("");
  const [soc, setSoc] = useState(100);
  const [stationId, setStationId] = useState<string>(
    stations[0]?.id ? String(stations[0].id) : ""
  );
  const [creating, setCreating] = useState(false);
  const [actingSerial, setActingSerial] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [transferSerial, setTransferSerial] = useState<string | null>(null);
  const [transferTargetId, setTransferTargetId] = useState<string>("");

  function startTransferBattery(b: BatteryItem) {
    const others = stations.filter((s) => s.id !== b.stationId);
    setTransferSerial(b.batterySerial);
    setTransferTargetId(others[0]?.id ? String(others[0].id) : "");
    setError(null);
  }

  const [query, setQuery] = useState("");
  const [stationFilter, setStationFilter] = useState("ALL");
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [nearLimitOnly, setNearLimitOnly] = useState(false);

  const filteredBatteries = useMemo(
    () =>
      filterBatteries(batteries, {
        query,
        stationId: stationFilter,
        status: statusFilter,
        nearLimitOnly,
      }),
    [batteries, query, stationFilter, statusFilter, nearLimitOnly]
  );

  const filterActive = hasActiveFilter({
    query,
    stationId: stationFilter,
    status: statusFilter,
    nearLimitOnly,
  });

  function clearFilters() {
    setQuery("");
    setStationFilter("ALL");
    setStatusFilter("ALL");
    setNearLimitOnly(false);
  }

  const countAvailable = batteries.filter((b) => b.status === "AVAILABLE").length;
  const countCharging = batteries.filter((b) => b.status === "CHARGING").length;
  const countInUse = batteries.filter((b) => b.status === "IN_USE").length;
  const countMaint = batteries.filter((b) => b.status === "MAINTENANCE").length;

  async function handleCreate(e: React.FormEvent) {
    e.preventDefault();
    if (!serial.trim()) {
      setError("Vui lòng nhập mã seri pin (VD: BAT-CAB-0007).");
      return;
    }
    setError(null);
    setCreating(true);
    try {
      await onCreateBattery({
        batterySerial: serial.trim(),
        stationId: showStationSelect && stationId ? Number(stationId) : undefined,
        soc,
      });
      setSerial("");
      setSoc(100);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Không thể thêm pin mới.");
    } finally {
      setCreating(false);
    }
  }

  async function runAction(targetSerial: string, fn: () => Promise<void>) {
    setError(null);
    setActingSerial(targetSerial);
    try {
      await fn();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Thao tác pin thất bại.");
    } finally {
      setActingSerial(null);
    }
  }

  const disabled = busy || creating || actingSerial !== null;

  return (
    <div className="space-y-5">
      <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
        <div className="rounded-2xl border border-[#10B981]/30 bg-[#ECFDF5]/60 px-4 py-3">
          <p className="text-[11px] font-medium text-[#065F46]">Sẵn sàng đổi (≥90%)</p>
          <p className="mt-0.5 text-lg font-bold text-[#059669]">{countAvailable}</p>
        </div>
        <div className="rounded-2xl border border-[#F59E0B]/30 bg-[#FFFBEB]/60 px-4 py-3">
          <p className="text-[11px] font-medium text-[#92400E]">Đang sạc trong tủ</p>
          <p className="mt-0.5 text-lg font-bold text-[#D97706]">{countCharging}</p>
        </div>
        <div className="rounded-2xl border border-[#3B82F6]/25 bg-[#EFF6FF]/60 px-4 py-3">
          <p className="text-[11px] font-medium text-[#1E40AF]">Đang gắn trên xe</p>
          <p className="mt-0.5 text-lg font-bold text-[#2563EB]">{countInUse}</p>
        </div>
        <div className="rounded-2xl border border-[#EF4444]/25 bg-[#FEF2F2]/60 px-4 py-3">
          <p className="text-[11px] font-medium text-[#991B1B]">Bảo trì / Quá chu kỳ</p>
          <p className="mt-0.5 text-lg font-bold text-[#DC2626]">{countMaint}</p>
        </div>
      </div>

      {/* Add battery form */}
      <form
        onSubmit={handleCreate}
        className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs"
      >
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#E2E8F0] pb-3">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <BatteryCharging className="h-4 w-4" />
            </span>
            <div>
              <h3 className="text-sm font-bold text-[#0F172A]">
                Thêm pin mới vào tủ sạc
              </h3>
              <p className="text-xs text-[#64748B]">
                Tiêu chí Sẵn sàng (AVAILABLE): trong tủ trạm ACTIVE · pin ≥ 90% · không bảo trì · &lt; 1.000 chu kỳ.
              </p>
            </div>
          </div>
        </div>

        <div className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-4">
          <div>
            <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
              Mã seri pin *
            </label>
            <input
              type="text"
              maxLength={20}
              value={serial}
              disabled={disabled}
              placeholder="VD: BAT-CAB-0007"
              onChange={(e) => {
                setSerial(e.target.value);
                setError(null);
              }}
              className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            />
          </div>

          {showStationSelect && (
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Trạm tủ sạc
              </label>
              <select
                value={stationId}
                disabled={disabled}
                onChange={(e) => setStationId(e.target.value)}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
              >
                {stations.map((s) => (
                  <option key={s.id} value={s.id}>
                    {s.name} ({s.code})
                  </option>
                ))}
              </select>
            </div>
          )}

          <div>
            <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
              Dung lượng ban đầu ({soc}%)
            </label>
            <input
              type="number"
              min={0}
              max={100}
              value={soc}
              disabled={disabled}
              onChange={(e) =>
                setSoc(Math.max(0, Math.min(100, Number(e.target.value) || 0)))
              }
              className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            />
          </div>

          <div className="flex items-end">
            <button
              type="submit"
              disabled={disabled}
              className="inline-flex h-10 w-full items-center justify-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-60"
            >
              {creating ? (
                <Loader2 className="h-4 w-4 animate-spin" />
              ) : (
                <Plus className="h-4 w-4" />
              )}
              <span>Thêm vào tủ</span>
            </button>
          </div>
        </div>

        {error && (
          <p className="mt-3 flex items-center gap-1.5 text-xs font-medium text-[#DC2626]">
            <AlertCircle className="h-3.5 w-3.5 shrink-0" />
            <span>{error}</span>
          </p>
        )}
      </form>

      {/* Battery cabinet table */}
      <div className="overflow-hidden rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#E2E8F0] bg-[#F8FAFC] px-4 py-3">
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative min-w-[200px] sm:w-64">
              <Search className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Tìm mã seri pin, mã xe..."
                className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
              />
            </div>

            {showStationSelect && stations.length > 0 && (
              <select
                aria-label="Lọc pin theo trạm"
                value={stationFilter}
                onChange={(e) => setStationFilter(e.target.value)}
                className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
              >
                <option value="ALL">Tất cả trạm</option>
                {stations.map((s) => (
                  <option key={s.id} value={String(s.id)}>
                    {s.name}
                  </option>
                ))}
              </select>
            )}

            <select
              aria-label="Lọc trạng thái pin"
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            >
              <option value="ALL">Tất cả trạng thái</option>
              <option value="AVAILABLE">Sẵn sàng đổi</option>
              <option value="CHARGING">Đang sạc</option>
              <option value="IN_USE">Đang gắn xe</option>
              <option value="MAINTENANCE">Bảo trì</option>
            </select>

            <label className="inline-flex h-9 cursor-pointer items-center gap-1.5 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs font-medium text-[#0F172A]">
              <input
                type="checkbox"
                checked={nearLimitOnly}
                onChange={(e) => setNearLimitOnly(e.target.checked)}
                className="h-3.5 w-3.5 accent-[#00B5AD]"
              />
              <span>Gần ngưỡng chu kỳ (≥900)</span>
            </label>
          </div>

          <div className="flex items-center gap-2">
            <span className="text-xs font-medium text-[#64748B]">
              Hiển thị <strong className="text-[#0F172A]">{filteredBatteries.length}</strong> / {batteries.length}
            </span>
            {filterActive && (
              <button
                type="button"
                onClick={clearFilters}
                className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79]"
              >
                <RotateCcw className="h-3.5 w-3.5" />
                <span>Xóa bộ lọc</span>
              </button>
            )}
          </div>
        </div>

        {filteredBatteries.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            {batteries.length === 0
              ? "Chưa có pin nào trong kho."
              : "Không tìm thấy pin nào khớp với bộ lọc hiện tại."}
          </div>
        ) : (
        <div className="overflow-x-auto">
        <table className="w-full min-w-[760px] text-left text-xs">
          <thead>
            <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
              <th className="px-4 py-3">Mã seri pin</th>
              <th className="px-4 py-3">Trạm</th>
              <th className="px-4 py-3">Dung lượng</th>
              <th className="px-4 py-3">Trạng thái</th>
              <th className="px-4 py-3">Xe đang gắn</th>
              <th className="px-4 py-3">Chu kỳ</th>
              <th className="px-4 py-3 text-right">Thao tác</th>
            </tr>
          </thead>
          <tbody className="divide-y divide-[#E2E8F0]">
            {filteredBatteries.map((b) => {
              const meta = getBatteryStatusMeta(b.status);
              const isInUse = b.status === "IN_USE";
              const isMaint = b.status === "MAINTENANCE";
              const canCharge = !isInUse && !isMaint && b.soc < 100;
              return (
                <tr key={b.batterySerial} className="hover:bg-[#F8FAFC]">
                  <td className="px-4 py-3 font-mono font-bold text-[#0F172A]">
                    {b.batterySerial}
                  </td>
                  <td className="px-4 py-3 text-[#475569]">
                    {b.stationName || "—"}
                  </td>
                  <td className="px-4 py-3 font-semibold text-[#0F172A]">
                    <span className="inline-flex items-center gap-1">
                      <BatteryFull className="h-3.5 w-3.5 text-[#10B981]" />
                      {b.soc}%
                    </span>
                  </td>
                  <td className="px-4 py-3">
                    <span
                      className={`inline-flex rounded-full border px-2.5 py-0.5 text-[11px] font-semibold ${meta.cls}`}
                    >
                      {meta.label}
                    </span>
                  </td>
                  <td className="px-4 py-3 font-mono text-[#475569]">
                    {b.vehicleId || "Trong tủ"}
                  </td>
                  <td className="px-4 py-3 text-[#475569]">
                    {b.cycleCount} / 1.000
                  </td>
                  <td className="px-4 py-3 text-right">
                    <div className="inline-flex flex-wrap items-center justify-end gap-1.5">
                      {canCharge && (
                        <button
                          type="button"
                          disabled={disabled}
                          onClick={() =>
                            void runAction(b.batterySerial, () =>
                              onChargeFull(b.batterySerial)
                            )
                          }
                          className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#10B981] px-2.5 text-xs font-semibold text-white transition hover:bg-[#059669] disabled:opacity-50"
                        >
                          <Zap className="h-3.5 w-3.5" />
                          <span>Sạc đầy 100%</span>
                        </button>
                      )}
                      {onTransferBattery && stations.length > 1 && !isInUse && (
                        transferSerial === b.batterySerial ? (
                          <div className="inline-flex items-center gap-1">
                            <select
                              aria-label="Chọn trạm đích cho pin"
                              value={transferTargetId}
                              disabled={disabled}
                              onChange={(e) => setTransferTargetId(e.target.value)}
                              className="h-8 rounded-lg border border-[#00B5AD] bg-white px-2 text-xs text-[#0F172A] focus:outline-none"
                            >
                              {stations
                                .filter((s) => s.id !== b.stationId)
                                .map((s) => (
                                  <option key={s.id} value={String(s.id)}>
                                    {s.name}
                                  </option>
                                ))}
                            </select>
                            <button
                              type="button"
                              disabled={disabled || !transferTargetId}
                              onClick={() =>
                                void runAction(b.batterySerial, async () => {
                                  await onTransferBattery(
                                    b.batterySerial,
                                    Number(transferTargetId)
                                  );
                                  setTransferSerial(null);
                                })
                              }
                              className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#00B5AD] px-2.5 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-50"
                            >
                              <Check className="h-3.5 w-3.5" />
                              <span>Chuyển</span>
                            </button>
                            <button
                              type="button"
                              disabled={disabled}
                              onClick={() => setTransferSerial(null)}
                              className="inline-flex h-8 items-center rounded-lg border border-[#E2E8F0] bg-white px-2 text-xs font-semibold text-[#475569] hover:bg-[#F5F7F9]"
                            >
                              <X className="h-3.5 w-3.5" />
                            </button>
                          </div>
                        ) : (
                          <button
                            type="button"
                            disabled={disabled}
                            onClick={() => startTransferBattery(b)}
                            className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#00B5AD]/40 bg-[#F0FBFA] px-2.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-50"
                          >
                            <ArrowRightLeft className="h-3.5 w-3.5" />
                            <span>Chuyển trạm</span>
                          </button>
                        )
                      )}
                      {!isInUse && (
                        <button
                          type="button"
                          disabled={disabled}
                          onClick={() =>
                            void runAction(b.batterySerial, () =>
                              onToggleMaintenance(b.batterySerial, !isMaint)
                            )
                          }
                          className={`inline-flex h-8 items-center gap-1 rounded-lg border px-2.5 text-xs font-semibold transition disabled:opacity-50 ${
                            isMaint
                              ? "border-[#00B5AD]/40 bg-[#E6F8F7] text-[#007F79] hover:bg-[#D1F2F0]"
                              : "border-[#F59E0B]/40 bg-[#FFFBEB] text-[#B45309] hover:bg-[#FEF3C7]"
                          }`}
                        >
                          <Wrench className="h-3.5 w-3.5" />
                          <span>{isMaint ? "Mở lại" : "Bảo trì"}</span>
                        </button>
                      )}
                    </div>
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
