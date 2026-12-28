"use client";

import React, { useMemo, useState } from "react";
import {
  AlertCircle,
  ArrowRightLeft,
  BatteryCharging,
  Bike,
  Check,
  Edit3,
  Loader2,
  Plus,
  RotateCcw,
  Search,
  X,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import { filterVehicles, hasActiveFilter } from "@/lib/listFilters";
import type {
  AdminVehicleItem,
  StationItem,
  VehicleItem,
} from "@/types/kiosk";

export interface VehicleUpsertPayload {
  vehicleId: string;
  stationId: number | null;
  model: string;
  batterySerial: string;
  batterySoc: number;
  status: string;
}

export interface FleetTableProps {
  vehicles: Array<VehicleItem | AdminVehicleItem>;
  stations?: StationItem[];
  isAdmin?: boolean;
  canManage?: boolean;
  fixedStationId?: number | null;
  fixedStationName?: string | null;
  busy?: boolean;
  onCreateVehicle?: (payload: VehicleUpsertPayload) => Promise<void>;
  onUpdateVehicle?: (
    vehicleId: string,
    payload: VehicleUpsertPayload
  ) => Promise<void>;
  onTransferVehicle?: (
    vehicleId: string,
    targetStationId: number
  ) => Promise<void>;
}

function getStatusBadge(status: string) {
  switch (status) {
    case "AVAILABLE":
      return (
        <span className="inline-flex rounded-full bg-[#ECFDF5] px-2.5 py-0.5 text-[11px] font-semibold text-[#059669]">
          Sẵn sàng
        </span>
      );
    case "RENTED":
      return (
        <span className="inline-flex rounded-full bg-[#E6F8F7] px-2.5 py-0.5 text-[11px] font-semibold text-[#007F79]">
          Đang thuê
        </span>
      );
    case "MAINTENANCE":
      return (
        <span className="inline-flex rounded-full bg-[#FFFBEB] px-2.5 py-0.5 text-[11px] font-semibold text-[#D97706]">
          Bảo trì
        </span>
      );
    default:
      return (
        <span className="inline-flex rounded-full bg-[#F1F5F9] px-2.5 py-0.5 text-[11px] font-semibold text-[#475569]">
          {status}
        </span>
      );
  }
}

function validateVehicleForm(values: {
  vehicleId: string;
  model: string;
  batterySerial: string;
  batterySoc: string;
}): Record<string, string> {
  const errors: Record<string, string> = {};
  const vid = values.vehicleId.trim();
  const model = values.model.trim();
  const bat = values.batterySerial.trim();
  const soc = Number(values.batterySoc);

  if (!vid || vid.length > 20) {
    errors.vehicleId = "Mã xe không hợp lệ (từ 1 đến 20 ký tự).";
  }
  if (!model || model.length > 100) {
    errors.model = "Vui lòng nhập tên dòng xe.";
  }
  if (!bat || bat.length > 20) {
    errors.batterySerial = "Mã pin không hợp lệ (từ 1 đến 20 ký tự).";
  }
  if (
    values.batterySoc.trim() === "" ||
    Number.isNaN(soc) ||
    !Number.isInteger(soc) ||
    soc < 0 ||
    soc > 100
  ) {
    errors.batterySoc = "Mức pin phải là số nguyên từ 0 đến 100%.";
  }
  return errors;
}

export function FleetTable({
  vehicles,
  stations = [],
  isAdmin = false,
  canManage,
  fixedStationId = null,
  fixedStationName = null,
  busy = false,
  onCreateVehicle,
  onUpdateVehicle,
  onTransferVehicle,
}: FleetTableProps) {
  const manageEnabled = canManage ?? isAdmin;
  const hasFixedStation = fixedStationId !== null && fixedStationId !== undefined;
  const [showAddForm, setShowAddForm] = useState(false);
  const [newVehicleId, setNewVehicleId] = useState("");
  const [newStationId, setNewStationId] = useState<string>(
    stations[0]?.id ? String(stations[0].id) : ""
  );
  const [newModel, setNewModel] = useState("");
  const [newBatterySerial, setNewBatterySerial] = useState("");
  const [newBatterySoc, setNewBatterySoc] = useState("100");
  const [addFieldErrors, setAddFieldErrors] = useState<Record<string, string>>(
    {}
  );
  const [addFormError, setAddFormError] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);

  const [editingId, setEditingId] = useState<string | null>(null);
  const [editStationId, setEditStationId] = useState<string>("");
  const [editModel, setEditModel] = useState("");
  const [editBatterySerial, setEditBatterySerial] = useState("");
  const [editBatterySoc, setEditBatterySoc] = useState("100");
  const [editStatus, setEditStatus] = useState("AVAILABLE");
  const [editFieldErrors, setEditFieldErrors] = useState<
    Record<string, string>
  >({});
  const [editFormError, setEditFormError] = useState<string | null>(null);
  const [savingId, setSavingId] = useState<string | null>(null);
  const [transferringId, setTransferringId] = useState<string | null>(null);
  const [transferStationId, setTransferStationId] = useState<string>("");

  function startTransfer(v: VehicleItem | AdminVehicleItem) {
    const others = stations.filter((s) => s.id !== v.stationId);
    setTransferringId(v.vehicleId);
    setTransferStationId(others[0]?.id ? String(others[0].id) : "");
    setEditFormError(null);
  }

  async function confirmTransfer(vehicleId: string) {
    if (!onTransferVehicle || !transferStationId) return;
    setEditFormError(null);
    setSavingId(vehicleId);
    try {
      await onTransferVehicle(vehicleId, Number(transferStationId));
      setTransferringId(null);
    } catch (err) {
      setEditFormError(
        err instanceof ApiError ? err.message : "Không thể điều chuyển xe."
      );
    } finally {
      setSavingId(null);
    }
  }

  const [query, setQuery] = useState("");
  const [stationFilter, setStationFilter] = useState("ALL");
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [socFilter, setSocFilter] = useState("ALL");

  const filteredVehicles = useMemo(
    () =>
      filterVehicles(vehicles, {
        query,
        stationId: stationFilter,
        status: statusFilter,
        socRange: socFilter,
      }),
    [vehicles, query, stationFilter, statusFilter, socFilter]
  );

  const filterActive = hasActiveFilter({
    query,
    stationId: stationFilter,
    status: statusFilter,
    socRange: socFilter,
  });

  function clearFilters() {
    setQuery("");
    setStationFilter("ALL");
    setStatusFilter("ALL");
    setSocFilter("ALL");
  }

  function startEdit(v: VehicleItem | AdminVehicleItem) {
    setEditingId(v.vehicleId);
    setEditStationId(v.stationId != null ? String(v.stationId) : "");
    setEditModel(v.model);
    setEditBatterySerial(v.batterySerial);
    setEditBatterySoc(String(v.batterySoc));
    setEditStatus(v.status === "RENTED" ? "AVAILABLE" : v.status);
    setEditFieldErrors({});
    setEditFormError(null);
  }

  function cancelEdit() {
    setEditingId(null);
    setEditFieldErrors({});
    setEditFormError(null);
  }

  async function handleCreateSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!onCreateVehicle) return;
    setAddFormError(null);

    const errors = validateVehicleForm({
      vehicleId: newVehicleId,
      model: newModel,
      batterySerial: newBatterySerial,
      batterySoc: newBatterySoc,
    });
    if (Object.keys(errors).length > 0) {
      setAddFieldErrors(errors);
      return;
    }

    setAddFieldErrors({});
    setCreating(true);
    try {
      const resolvedStationId = hasFixedStation
        ? fixedStationId
        : newStationId
          ? Number(newStationId)
          : stations[0]?.id ?? null;
      await onCreateVehicle({
        vehicleId: newVehicleId.trim(),
        stationId: resolvedStationId,
        model: newModel.trim(),
        batterySerial: newBatterySerial.trim(),
        batterySoc: Number(newBatterySoc),
        status: "AVAILABLE",
      });
      setNewVehicleId("");
      setNewModel("");
      setNewBatterySerial("");
      setNewBatterySoc("100");
      setShowAddForm(false);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors) setAddFieldErrors(err.fieldErrors);
        setAddFormError(err.message);
      } else {
        setAddFormError("Không thể thêm xe mới. Vui lòng thử lại.");
      }
    } finally {
      setCreating(false);
    }
  }

  async function handleSaveEdit(vehicleId: string) {
    if (!onUpdateVehicle) return;
    setEditFormError(null);

    const errors = validateVehicleForm({
      vehicleId,
      model: editModel,
      batterySerial: editBatterySerial,
      batterySoc: editBatterySoc,
    });
    if (Object.keys(errors).length > 0) {
      setEditFieldErrors(errors);
      return;
    }

    setEditFieldErrors({});
    setSavingId(vehicleId);
    try {
      await onUpdateVehicle(vehicleId, {
        vehicleId,
        stationId: hasFixedStation
          ? fixedStationId
          : editStationId
            ? Number(editStationId)
            : null,
        model: editModel.trim(),
        batterySerial: editBatterySerial.trim(),
        batterySoc: Number(editBatterySoc),
        status: editStatus,
      });
      setEditingId(null);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors) setEditFieldErrors(err.fieldErrors);
        setEditFormError(err.message);
      } else {
        setEditFormError("Không thể cập nhật thông tin xe.");
      }
    } finally {
      setSavingId(null);
    }
  }

  async function handleReleaseRented(v: VehicleItem | AdminVehicleItem) {
    if (!onUpdateVehicle) return;
    const confirmed = window.confirm(
      `Xác nhận đóng cưỡng chế xe ${v.vehicleId} về Sẵn sàng?\n\nLưu ý: Thao tác này chỉ cập nhật trạng thái xe trên hệ thống — thẻ của khách vẫn giữ trạng thái đang thuê cho tới khi được xử lý tại Quầy Nhân viên.`
    );
    if (!confirmed) return;
    setEditFormError(null);
    setSavingId(v.vehicleId);
    try {
      await onUpdateVehicle(v.vehicleId, {
        vehicleId: v.vehicleId,
        stationId: v.stationId ?? null,
        model: v.model,
        batterySerial: v.batterySerial,
        batterySoc: v.batterySoc,
        status: "AVAILABLE",
      });
    } catch (err) {
      setEditFormError(
        err instanceof ApiError
          ? err.message
          : "Không thể thu hồi xe về trạng thái sẵn sàng."
      );
    } finally {
      setSavingId(null);
    }
  }

  const actionBusy = busy || creating || savingId !== null;

  return (
    <section className="space-y-4">
      <div className="rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#E2E8F0] px-5 py-4">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Bike className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                {isAdmin
                  ? `Quản lý đội xe toàn hệ thống (${vehicles.length})`
                  : fixedStationName
                    ? `Quản lý đội xe — ${fixedStationName} (${vehicles.length})`
                    : `Quản lý đội xe tại trạm (${vehicles.length})`}
              </h2>
              <p className="text-xs text-[#64748B]">
                {manageEnabled
                  ? "Thêm xe mới, cập nhật tình trạng pin/bảo trì hoặc thu hồi xe về trạng thái sẵn sàng."
                  : "Theo dõi nhanh trạng thái pin và tình hình thuê xe tại trạm."}
              </p>
            </div>
          </div>

          {manageEnabled && onCreateVehicle && (
            <button
              type="button"
              disabled={actionBusy}
              onClick={() => {
                setShowAddForm((prev) => !prev);
                setAddFormError(null);
                setAddFieldErrors({});
                if (!newStationId && stations[0]?.id) {
                  setNewStationId(String(stations[0].id));
                }
              }}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-60"
            >
              {showAddForm ? (
                <>
                  <X className="h-3.5 w-3.5" />
                  <span>Đóng biểu mẫu</span>
                </>
              ) : (
                <>
                  <Plus className="h-3.5 w-3.5" />
                  <span>Thêm xe mới</span>
                </>
              )}
            </button>
          )}
        </div>

        {manageEnabled && showAddForm && (
          <form
            onSubmit={handleCreateSubmit}
            noValidate
            className="border-b border-[#E2E8F0] bg-[#F5F7F9]/60 px-5 py-5"
          >
            <h3 className="text-xs font-bold uppercase tracking-wide text-[#007F79]">
              Thêm xe điện mới
            </h3>

            {addFormError && (
              <div
                role="alert"
                className="mt-3 flex items-start gap-2 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-2.5 text-xs font-medium text-[#991B1B]"
              >
                <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                <span>{addFormError}</span>
              </div>
            )}

            <div className="mt-4 grid grid-cols-1 gap-3.5 sm:grid-cols-2 lg:grid-cols-5">
              <div>
                <label
                  htmlFor="add-vehicle-id"
                  className="mb-1 block text-xs font-semibold text-[#0F172A]"
                >
                  Mã xe *
                </label>
                <input
                  id="add-vehicle-id"
                  type="text"
                  value={newVehicleId}
                  disabled={creating}
                  placeholder="VD: EV-05"
                  onChange={(e) => {
                    setNewVehicleId(e.target.value);
                    setAddFieldErrors((p) => ({ ...p, vehicleId: "" }));
                  }}
                  className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                />
                {addFieldErrors.vehicleId && (
                  <p className="mt-1 text-[11px] font-medium text-[#EF4444]">
                    {addFieldErrors.vehicleId}
                  </p>
                )}
              </div>

              <div>
                <label
                  htmlFor="add-vehicle-station"
                  className="mb-1 block text-xs font-semibold text-[#0F172A]"
                >
                  Trạm
                </label>
                {hasFixedStation ? (
                  <div className="flex h-9 items-center rounded-xl border border-[#E2E8F0] bg-[#F1F5F9] px-3 text-xs font-medium text-[#475569]">
                    {fixedStationName || `Trạm #${fixedStationId}`}
                  </div>
                ) : stations.length === 0 ? (
                  <div className="flex h-9 items-center rounded-xl border border-[#E2E8F0] bg-[#F1F5F9] px-3 text-xs font-medium text-[#475569]">
                    Trạm mặc định
                  </div>
                ) : (
                  <select
                    id="add-vehicle-station"
                    value={newStationId}
                    disabled={creating}
                    onChange={(e) => setNewStationId(e.target.value)}
                    className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                  >
                    {stations.map((s) => (
                      <option key={s.id} value={String(s.id)}>
                        {s.name}
                      </option>
                    ))}
                  </select>
                )}
              </div>

              <div>
                <label
                  htmlFor="add-vehicle-model"
                  className="mb-1 block text-xs font-semibold text-[#0F172A]"
                >
                  Dòng xe *
                </label>
                <input
                  id="add-vehicle-model"
                  type="text"
                  value={newModel}
                  disabled={creating}
                  placeholder="VinFast Feliz S"
                  onChange={(e) => {
                    setNewModel(e.target.value);
                    setAddFieldErrors((p) => ({ ...p, model: "" }));
                  }}
                  className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                />
                {addFieldErrors.model && (
                  <p className="mt-1 text-[11px] font-medium text-[#EF4444]">
                    {addFieldErrors.model}
                  </p>
                )}
              </div>

              <div>
                <label
                  htmlFor="add-vehicle-battery"
                  className="mb-1 block text-xs font-semibold text-[#0F172A]"
                >
                  Mã pin *
                </label>
                <input
                  id="add-vehicle-battery"
                  type="text"
                  value={newBatterySerial}
                  disabled={creating}
                  placeholder="BAT-1005"
                  onChange={(e) => {
                    setNewBatterySerial(e.target.value);
                    setAddFieldErrors((p) => ({ ...p, batterySerial: "" }));
                  }}
                  className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                />
                {addFieldErrors.batterySerial && (
                  <p className="mt-1 text-[11px] font-medium text-[#EF4444]">
                    {addFieldErrors.batterySerial}
                  </p>
                )}
              </div>

              <div>
                <label
                  htmlFor="add-vehicle-soc"
                  className="mb-1 block text-xs font-semibold text-[#0F172A]"
                >
                  Mức pin (%) *
                </label>
                <input
                  id="add-vehicle-soc"
                  type="number"
                  min={0}
                  max={100}
                  value={newBatterySoc}
                  disabled={creating}
                  onChange={(e) => {
                    setNewBatterySoc(e.target.value);
                    setAddFieldErrors((p) => ({ ...p, batterySoc: "" }));
                  }}
                  className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                />
                {addFieldErrors.batterySoc && (
                  <p className="mt-1 text-[11px] font-medium text-[#EF4444]">
                    {addFieldErrors.batterySoc}
                  </p>
                )}
              </div>
            </div>

            <div className="mt-4 flex items-center gap-2">
              <button
                type="submit"
                disabled={creating}
                className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-60"
              >
                {creating ? (
                  <>
                    <Loader2 className="h-3.5 w-3.5 animate-spin" />
                    <span>Đang lưu...</span>
                  </>
                ) : (
                  <>
                    <Check className="h-3.5 w-3.5" />
                    <span>Lưu xe mới</span>
                  </>
                )}
              </button>
              <button
                type="button"
                disabled={creating}
                onClick={() => setShowAddForm(false)}
                className="inline-flex h-9 items-center rounded-xl border border-[#E2E8F0] bg-white px-4 text-xs font-semibold text-[#475569] transition hover:bg-[#F5F7F9]"
              >
                Hủy
              </button>
            </div>
          </form>
        )}

        {editFormError && (
          <div className="mx-5 mt-4 flex items-start gap-2 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-2.5 text-xs font-medium text-[#991B1B]">
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
            <span>{editFormError}</span>
          </div>
        )}

        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#E2E8F0] bg-[#F8FAFC] px-5 py-3">
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative min-w-[200px] sm:w-64">
              <Search className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Tìm mã xe, dòng xe, mã pin..."
                className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
              />
            </div>

            {isAdmin && stations.length > 0 && (
              <select
                aria-label="Lọc xe theo trạm"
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
              aria-label="Lọc trạng thái xe"
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            >
              <option value="ALL">Tất cả trạng thái</option>
              <option value="AVAILABLE">Sẵn sàng</option>
              <option value="RENTED">Đang thuê</option>
              <option value="MAINTENANCE">Bảo trì</option>
            </select>

            <select
              aria-label="Lọc mức pin xe"
              value={socFilter}
              onChange={(e) => setSocFilter(e.target.value)}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            >
              <option value="ALL">Tất cả mức pin</option>
              <option value="LOW">Pin yếu (&lt;30%)</option>
              <option value="MID">Trung bình (30–89%)</option>
              <option value="HIGH">Pin đầy (≥90%)</option>
            </select>
          </div>

          <div className="flex items-center gap-2">
            <span className="text-xs font-medium text-[#64748B]">
              Hiển thị <strong className="text-[#0F172A]">{filteredVehicles.length}</strong> / {vehicles.length}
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

        {vehicles.length === 0 ? (
          <div className="px-6 py-12 text-center text-sm text-[#64748B]">
            Chưa có xe điện nào trong danh sách.
          </div>
        ) : filteredVehicles.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            Không tìm thấy xe nào khớp với bộ lọc hiện tại.
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[780px] text-left text-xs">
              <thead>
                <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
                  <th className="px-4 py-3">Mã xe</th>
                  <th className="px-4 py-3">Dòng xe</th>
                  {isAdmin && <th className="px-4 py-3">Trạm</th>}
                  <th className="px-4 py-3">Mã pin &amp; Dung lượng</th>
                  <th className="px-4 py-3">Trạng thái</th>
                  <th className="px-4 py-3">Khách đang giữ</th>
                  {manageEnabled && <th className="px-4 py-3 text-right">Thao tác</th>}
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E2E8F0]">
                {filteredVehicles.map((v) => {
                  const isEditing = manageEnabled && editingId === v.vehicleId;
                  const holderName =
                    "rentedByName" in v && v.rentedByName
                      ? v.rentedByName
                      : null;
                  const holderUid =
                    ("rentedByUid" in v ? v.rentedByUid : null) ||
                    v.currentCardUid ||
                    null;
                  const soc = Math.max(0, Math.min(100, v.batterySoc ?? 0));
                  const barColor =
                    soc >= 50
                      ? "bg-[#10B981]"
                      : soc >= 20
                        ? "bg-[#F59E0B]"
                        : "bg-[#EF4444]";

                  if (isEditing) {
                    return (
                      <tr key={v.vehicleId} className="bg-[#E6F8F7]/40">
                        <td className="px-4 py-3 font-mono font-bold text-[#0F172A]">
                          {v.vehicleId}
                        </td>
                        <td className="px-4 py-3">
                          <input
                            type="text"
                            value={editModel}
                            onChange={(e) => setEditModel(e.target.value)}
                            className="h-8 w-full min-w-[130px] rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs focus:border-[#00B5AD] focus:outline-none"
                          />
                          {editFieldErrors.model && (
                            <p className="mt-0.5 text-[10px] text-[#EF4444]">
                              {editFieldErrors.model}
                            </p>
                          )}
                        </td>
                        {isAdmin && (
                          <td className="px-4 py-3">
                            <select
                              value={editStationId}
                              onChange={(e) => setEditStationId(e.target.value)}
                              className="h-8 w-full min-w-[120px] rounded-lg border border-[#E2E8F0] bg-white px-2 text-xs focus:border-[#00B5AD] focus:outline-none"
                            >
                              {stations.map((s) => (
                                <option key={s.id} value={String(s.id)}>
                                  {s.name}
                                </option>
                              ))}
                            </select>
                          </td>
                        )}
                        <td className="px-4 py-3">
                          <div className="flex items-center gap-1.5">
                            <input
                              type="text"
                              value={editBatterySerial}
                              onChange={(e) =>
                                setEditBatterySerial(e.target.value)
                              }
                              className="h-8 w-24 rounded-lg border border-[#E2E8F0] bg-white px-2 font-mono text-xs focus:border-[#00B5AD] focus:outline-none"
                            />
                            <input
                              type="number"
                              min={0}
                              max={100}
                              value={editBatterySoc}
                              onChange={(e) =>
                                setEditBatterySoc(e.target.value)
                              }
                              className="h-8 w-16 rounded-lg border border-[#E2E8F0] bg-white px-2 text-xs focus:border-[#00B5AD] focus:outline-none"
                            />
                            <span className="text-[11px] text-[#64748B]">%</span>
                          </div>
                          {(editFieldErrors.batterySerial ||
                            editFieldErrors.batterySoc) && (
                            <p className="mt-0.5 text-[10px] text-[#EF4444]">
                              {editFieldErrors.batterySerial ||
                                editFieldErrors.batterySoc}
                            </p>
                          )}
                        </td>
                        <td className="px-4 py-3">
                          <select
                            value={editStatus}
                            onChange={(e) => setEditStatus(e.target.value)}
                            className="h-8 rounded-lg border border-[#E2E8F0] bg-white px-2 text-xs focus:border-[#00B5AD] focus:outline-none"
                          >
                            <option value="AVAILABLE">Sẵn sàng</option>
                            <option value="MAINTENANCE">Bảo trì</option>
                          </select>
                        </td>
                        <td className="px-4 py-3 text-[#64748B]">—</td>
                        <td className="px-4 py-3 text-right">
                          <div className="inline-flex items-center gap-1.5">
                            <button
                              type="button"
                              disabled={savingId === v.vehicleId}
                              onClick={() => void handleSaveEdit(v.vehicleId)}
                              className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#00B5AD] px-2.5 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-60"
                            >
                              {savingId === v.vehicleId ? (
                                <Loader2 className="h-3.5 w-3.5 animate-spin" />
                              ) : (
                                <Check className="h-3.5 w-3.5" />
                              )}
                              <span>Lưu</span>
                            </button>
                            <button
                              type="button"
                              onClick={cancelEdit}
                              className="inline-flex h-8 items-center rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] hover:bg-[#F5F7F9]"
                            >
                              Hủy
                            </button>
                          </div>
                        </td>
                      </tr>
                    );
                  }

                  return (
                    <tr
                      key={v.vehicleId}
                      className="transition hover:bg-[#F5F7F9]/60"
                    >
                      <td className="px-4 py-3 font-mono font-bold text-[#0F172A]">
                        {v.vehicleId}
                      </td>
                      <td className="px-4 py-3 font-medium text-[#0F172A]">
                        {v.model}
                      </td>
                      {isAdmin && (
                        <td className="px-4 py-3 text-[#475569]">
                          {v.stationName || "—"}
                        </td>
                      )}
                      <td className="px-4 py-3">
                        <div className="flex items-center gap-2.5">
                          <span className="font-mono text-[11px] font-semibold text-[#475569]">
                            {v.batterySerial}
                          </span>
                          <div className="flex items-center gap-1.5">
                            <div className="h-2 w-16 overflow-hidden rounded-full bg-[#E2E8F0]">
                              <div
                                className={`h-full rounded-full ${barColor}`}
                                style={{ width: `${soc}%` }}
                              />
                            </div>
                            <span className="inline-flex items-center gap-0.5 text-[11px] font-semibold text-[#0F172A]">
                              <BatteryCharging className="h-3 w-3 text-[#00B5AD]" />
                              {soc}%
                            </span>
                          </div>
                        </div>
                      </td>
                      <td className="px-4 py-3">{getStatusBadge(v.status)}</td>
                      <td className="px-4 py-3 text-[#475569]">
                        {holderName ? (
                          <div>
                            <p className="font-semibold text-[#0F172A]">
                              {holderName}
                            </p>
                            {holderUid && (
                              <p className="font-mono text-[10px] text-[#64748B]">
                                {holderUid}
                              </p>
                            )}
                          </div>
                        ) : holderUid ? (
                          <span className="font-mono font-medium text-[#0F172A]">
                            {holderUid}
                          </span>
                        ) : (
                          <span className="text-[#94A3B8]">—</span>
                        )}
                      </td>
                      {manageEnabled && (
                        <td className="px-4 py-3 text-right">
                          <div className="inline-flex flex-wrap items-center justify-end gap-1.5">
                            {v.status === "RENTED" && (
                              <button
                                type="button"
                                disabled={actionBusy}
                                onClick={() => void handleReleaseRented(v)}
                                className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#F59E0B]/40 bg-[#FFFBEB] px-2.5 text-xs font-semibold text-[#B45309] transition hover:bg-[#FEF3C7] disabled:opacity-60"
                              >
                                {savingId === v.vehicleId ? (
                                  <Loader2 className="h-3.5 w-3.5 animate-spin" />
                                ) : (
                                  <RotateCcw className="h-3.5 w-3.5" />
                                )}
                                <span>Thu hồi / Đặt lại sẵn sàng</span>
                              </button>
                            )}
                            {onTransferVehicle && stations.length > 1 && v.status !== "RENTED" && (
                              transferringId === v.vehicleId ? (
                                <div className="inline-flex items-center gap-1">
                                  <select
                                    aria-label="Chọn trạm đích cho xe"
                                    value={transferStationId}
                                    disabled={actionBusy}
                                    onChange={(e) => setTransferStationId(e.target.value)}
                                    className="h-8 rounded-lg border border-[#00B5AD] bg-white px-2 text-xs text-[#0F172A] focus:outline-none"
                                  >
                                    {stations
                                      .filter((s) => s.id !== v.stationId)
                                      .map((s) => (
                                        <option key={s.id} value={String(s.id)}>
                                          {s.name}
                                        </option>
                                      ))}
                                  </select>
                                  <button
                                    type="button"
                                    disabled={actionBusy || !transferStationId}
                                    onClick={() => void confirmTransfer(v.vehicleId)}
                                    className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#00B5AD] px-2.5 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-50"
                                  >
                                    {savingId === v.vehicleId ? (
                                      <Loader2 className="h-3.5 w-3.5 animate-spin" />
                                    ) : (
                                      <Check className="h-3.5 w-3.5" />
                                    )}
                                    <span>Chuyển</span>
                                  </button>
                                  <button
                                    type="button"
                                    disabled={actionBusy}
                                    onClick={() => setTransferringId(null)}
                                    className="inline-flex h-8 items-center rounded-lg border border-[#E2E8F0] bg-white px-2 text-xs font-semibold text-[#475569] hover:bg-[#F5F7F9]"
                                  >
                                    <X className="h-3.5 w-3.5" />
                                  </button>
                                </div>
                              ) : (
                                <button
                                  type="button"
                                  disabled={actionBusy}
                                  onClick={() => startTransfer(v)}
                                  className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#00B5AD]/40 bg-[#F0FBFA] px-2.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-60"
                                >
                                  <ArrowRightLeft className="h-3.5 w-3.5" />
                                  <span>Chuyển trạm</span>
                                </button>
                              )
                            )}
                            <button
                              type="button"
                              disabled={actionBusy}
                              onClick={() => startEdit(v)}
                              className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79] disabled:opacity-60"
                            >
                              <Edit3 className="h-3.5 w-3.5" />
                              <span>Sửa</span>
                            </button>
                          </div>
                        </td>
                      )}
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </section>
  );
}
