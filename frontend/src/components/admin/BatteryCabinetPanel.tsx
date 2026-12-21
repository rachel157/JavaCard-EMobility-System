"use client";

import React, { useState } from "react";
import {
  AlertCircle,
  BatteryCharging,
  BatteryFull,
  Loader2,
  Plus,
  Wrench,
  Zap,
} from "lucide-react";
import { ApiError } from "@/lib/api";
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
}: BatteryCabinetPanelProps) {
  const [serial, setSerial] = useState("");
  const [soc, setSoc] = useState(100);
  const [stationId, setStationId] = useState<string>(
    stations[0]?.id ? String(stations[0].id) : ""
  );
  const [creating, setCreating] = useState(false);
  const [actingSerial, setActingSerial] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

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
      <div className="overflow-x-auto rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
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
            {batteries.map((b) => {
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
                    <div className="inline-flex items-center gap-1.5">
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
    </div>
  );
}
