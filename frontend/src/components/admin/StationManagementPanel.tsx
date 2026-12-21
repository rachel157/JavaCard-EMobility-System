"use client";

import React, { useMemo, useState } from "react";
import {
  CheckCircle2,
  ExternalLink,
  Loader2,
  MapPin,
  Pencil,
  Plus,
  RotateCcw,
  Search,
  X,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import { filterStations, hasActiveFilter } from "@/lib/listFilters";
import type { StationItem } from "@/types/kiosk";

export interface StationUpsertPayload {
  code?: string;
  name: string;
  address: string;
  latitude: number | null;
  longitude: number | null;
  status: string;
}

interface StationManagementPanelProps {
  stations: StationItem[];
  busy: boolean;
  onCreateStation: (payload: StationUpsertPayload) => Promise<void>;
  onUpdateStation: (id: number, payload: StationUpsertPayload) => Promise<void>;
}

export function StationManagementPanel({
  stations,
  busy,
  onCreateStation,
  onUpdateStation,
}: StationManagementPanelProps) {
  const [showCreate, setShowCreate] = useState(false);
  const [code, setCode] = useState("");
  const [name, setName] = useState("");
  const [address, setAddress] = useState("");
  const [lat, setLat] = useState("");
  const [lng, setLng] = useState("");
  const [status, setStatus] = useState("ACTIVE");
  const [createErrors, setCreateErrors] = useState<Record<string, string>>({});
  const [createFormError, setCreateFormError] = useState<string | null>(null);
  const [submittingCreate, setSubmittingCreate] = useState(false);

  const [editing, setEditing] = useState<StationItem | null>(null);
  const [editName, setEditName] = useState("");
  const [editAddress, setEditAddress] = useState("");
  const [editLat, setEditLat] = useState("");
  const [editLng, setEditLng] = useState("");
  const [editStatus, setEditStatus] = useState("ACTIVE");
  const [editErrors, setEditErrors] = useState<Record<string, string>>({});
  const [editFormError, setEditFormError] = useState<string | null>(null);
  const [submittingEdit, setSubmittingEdit] = useState(false);

  const [query, setQuery] = useState("");
  const [statusFilter, setStatusFilter] = useState("ALL");

  const filteredStations = useMemo(
    () => filterStations(stations, { query, status: statusFilter }),
    [stations, query, statusFilter]
  );

  const filterActive = hasActiveFilter({ query, status: statusFilter });

  function clearFilters() {
    setQuery("");
    setStatusFilter("ALL");
  }

  function parseOptionalCoord(
    raw: string,
    min: number,
    max: number,
    label: string
  ): { value: number | null; error?: string } {
    const t = raw.trim();
    if (!t) return { value: null };
    const n = Number(t);
    if (Number.isNaN(n) || n < min || n > max) {
      return { value: null, error: `${label} phải nằm trong khoảng ${min} đến ${max}.` };
    }
    return { value: n };
  }

  async function handleCreateSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    setCreateFormError(null);
    const errs: Record<string, string> = {};
    const c = code.trim().toUpperCase();
    const n = name.trim();
    const a = address.trim();
    if (!/^[A-Z0-9_-]{3,32}$/.test(c)) {
      errs.code = "Mã trạm từ 3–32 ký tự (chữ in hoa, số, dấu - hoặc _).";
    }
    if (n.length < 3 || n.length > 120) {
      errs.name = "Tên trạm phải từ 3 đến 120 ký tự.";
    }
    if (a.length < 5 || a.length > 255) {
      errs.address = "Địa chỉ trạm phải từ 5 đến 255 ký tự.";
    }
    const latParsed = parseOptionalCoord(lat, -90, 90, "Vĩ độ");
    if (latParsed.error) errs.latitude = latParsed.error;
    const lngParsed = parseOptionalCoord(lng, -180, 180, "Kinh độ");
    if (lngParsed.error) errs.longitude = lngParsed.error;

    if (Object.keys(errs).length > 0) {
      setCreateErrors(errs);
      return;
    }

    setCreateErrors({});
    setSubmittingCreate(true);
    try {
      await onCreateStation({
        code: c,
        name: n,
        address: a,
        latitude: latParsed.value,
        longitude: lngParsed.value,
        status,
      });
      setCode("");
      setName("");
      setAddress("");
      setLat("");
      setLng("");
      setStatus("ACTIVE");
      setShowCreate(false);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors) setCreateErrors(err.fieldErrors);
        setCreateFormError(err.message);
      } else {
        setCreateFormError("Không thể thêm trạm mới.");
      }
    } finally {
      setSubmittingCreate(false);
    }
  }

  function startEdit(st: StationItem) {
    setEditing(st);
    setEditName(st.name);
    setEditAddress(st.address);
    setEditLat(st.latitude != null ? String(st.latitude) : "");
    setEditLng(st.longitude != null ? String(st.longitude) : "");
    setEditStatus(st.status);
    setEditErrors({});
    setEditFormError(null);
  }

  async function handleEditSubmit(e: React.FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!editing) return;
    setEditFormError(null);
    const errs: Record<string, string> = {};
    const n = editName.trim();
    const a = editAddress.trim();
    if (n.length < 3 || n.length > 120) {
      errs.name = "Tên trạm phải từ 3 đến 120 ký tự.";
    }
    if (a.length < 5 || a.length > 255) {
      errs.address = "Địa chỉ trạm phải từ 5 đến 255 ký tự.";
    }
    const latParsed = parseOptionalCoord(editLat, -90, 90, "Vĩ độ");
    if (latParsed.error) errs.latitude = latParsed.error;
    const lngParsed = parseOptionalCoord(editLng, -180, 180, "Kinh độ");
    if (lngParsed.error) errs.longitude = lngParsed.error;

    if (Object.keys(errs).length > 0) {
      setEditErrors(errs);
      return;
    }

    setEditErrors({});
    setSubmittingEdit(true);
    try {
      await onUpdateStation(editing.id, {
        name: n,
        address: a,
        latitude: latParsed.value,
        longitude: lngParsed.value,
        status: editStatus,
      });
      setEditing(null);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors) setEditErrors(err.fieldErrors);
        setEditFormError(err.message);
      } else {
        setEditFormError("Không thể cập nhật trạm.");
      }
    } finally {
      setSubmittingEdit(false);
    }
  }

  return (
    <div className="space-y-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="text-base font-bold text-[#0F172A]">
            Danh sách trạm xe điện ({stations.length})
          </h2>
          <p className="text-xs text-[#64748B]">
            Quản lý địa chỉ, tọa độ GPS và trạng thái hoạt động của từng trạm Xanh-SM.
          </p>
        </div>
        <button
          type="button"
          disabled={busy}
          onClick={() => {
            setShowCreate((v) => !v);
            setCreateErrors({});
            setCreateFormError(null);
          }}
          className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-60"
        >
          <Plus className="h-4 w-4" />
          <span>{showCreate ? "Đóng biểu mẫu" : "Thêm trạm mới"}</span>
        </button>
      </div>

      {showCreate && (
        <form
          onSubmit={handleCreateSubmit}
          noValidate
          className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs space-y-4"
        >
          <h3 className="text-sm font-bold text-[#0F172A]">Thêm trạm Xanh-SM mới</h3>
          {createFormError && (
            <div className="rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-2.5 text-xs font-medium text-[#991B1B]">
              {createFormError}
            </div>
          )}
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Mã trạm
              </label>
              <input
                type="text"
                value={code}
                onChange={(e) => setCode(e.target.value)}
                placeholder="VD: ST-HN-06"
                className="h-10 w-full rounded-xl border border-[#E2E8F0] px-3 text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {createErrors.code && (
                <p className="mt-1 text-xs text-[#EF4444]">{createErrors.code}</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Tên trạm
              </label>
              <input
                type="text"
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="VD: Trạm Xanh-SM Bách Khoa"
                className="h-10 w-full rounded-xl border border-[#E2E8F0] px-3 text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {createErrors.name && (
                <p className="mt-1 text-xs text-[#EF4444]">{createErrors.name}</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Trạng thái
              </label>
              <select
                value={status}
                onChange={(e) => setStatus(e.target.value)}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              >
                <option value="ACTIVE">Đang hoạt động</option>
                <option value="INACTIVE">Tạm ngưng</option>
              </select>
            </div>
            <div className="sm:col-span-2 lg:col-span-1">
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Địa chỉ
              </label>
              <input
                type="text"
                value={address}
                onChange={(e) => setAddress(e.target.value)}
                placeholder="Số nhà, đường, quận/huyện..."
                className="h-10 w-full rounded-xl border border-[#E2E8F0] px-3 text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {createErrors.address && (
                <p className="mt-1 text-xs text-[#EF4444]">{createErrors.address}</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Vĩ độ (Latitude)
              </label>
              <input
                type="text"
                value={lat}
                onChange={(e) => setLat(e.target.value)}
                placeholder="VD: 21.0073"
                className="h-10 w-full rounded-xl border border-[#E2E8F0] px-3 font-mono text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {createErrors.latitude && (
                <p className="mt-1 text-xs text-[#EF4444]">{createErrors.latitude}</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Kinh độ (Longitude)
              </label>
              <input
                type="text"
                value={lng}
                onChange={(e) => setLng(e.target.value)}
                placeholder="VD: 105.8431"
                className="h-10 w-full rounded-xl border border-[#E2E8F0] px-3 font-mono text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {createErrors.longitude && (
                <p className="mt-1 text-xs text-[#EF4444]">{createErrors.longitude}</p>
              )}
            </div>
          </div>
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setShowCreate(false)}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-4 text-xs font-semibold text-[#475569] hover:bg-[#F8FAFC]"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={submittingCreate}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white hover:bg-[#009B94] disabled:opacity-60"
            >
              {submittingCreate && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              <span>Lưu trạm mới</span>
            </button>
          </div>
        </form>
      )}

      {editing && (
        <form
          onSubmit={handleEditSubmit}
          noValidate
          className="rounded-2xl border border-[#00B5AD]/40 bg-[#F0FBFA] p-5 shadow-xs space-y-4"
        >
          <div className="flex items-center justify-between">
            <h3 className="text-sm font-bold text-[#0F172A]">
              Chỉnh sửa trạm {editing.code}
            </h3>
            <button
              type="button"
              onClick={() => setEditing(null)}
              className="rounded-lg p-1 text-[#64748B] hover:bg-white"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
          {editFormError && (
            <div className="rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-2.5 text-xs font-medium text-[#991B1B]">
              {editFormError}
            </div>
          )}
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-3">
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Tên trạm
              </label>
              <input
                type="text"
                value={editName}
                onChange={(e) => setEditName(e.target.value)}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {editErrors.name && (
                <p className="mt-1 text-xs text-[#EF4444]">{editErrors.name}</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Địa chỉ
              </label>
              <input
                type="text"
                value={editAddress}
                onChange={(e) => setEditAddress(e.target.value)}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {editErrors.address && (
                <p className="mt-1 text-xs text-[#EF4444]">{editErrors.address}</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Trạng thái
              </label>
              <select
                value={editStatus}
                onChange={(e) => setEditStatus(e.target.value)}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              >
                <option value="ACTIVE">Đang hoạt động</option>
                <option value="INACTIVE">Tạm ngưng</option>
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Vĩ độ (Latitude)
              </label>
              <input
                type="text"
                value={editLat}
                onChange={(e) => setEditLat(e.target.value)}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 font-mono text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {editErrors.latitude && (
                <p className="mt-1 text-xs text-[#EF4444]">{editErrors.latitude}</p>
              )}
            </div>
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Kinh độ (Longitude)
              </label>
              <input
                type="text"
                value={editLng}
                onChange={(e) => setEditLng(e.target.value)}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 font-mono text-xs text-[#0F172A] outline-none focus:border-[#00B5AD]"
              />
              {editErrors.longitude && (
                <p className="mt-1 text-xs text-[#EF4444]">{editErrors.longitude}</p>
              )}
            </div>
          </div>
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={() => setEditing(null)}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-4 text-xs font-semibold text-[#475569] hover:bg-[#F8FAFC]"
            >
              Hủy
            </button>
            <button
              type="submit"
              disabled={submittingEdit}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white hover:bg-[#009B94] disabled:opacity-60"
            >
              {submittingEdit && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              <span>Lưu thay đổi</span>
            </button>
          </div>
        </form>
      )}

      <div className="overflow-hidden rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[#E2E8F0] bg-[#F8FAFC] px-4 py-3">
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative min-w-[200px] sm:w-72">
              <Search className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
              <input
                type="text"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                placeholder="Tìm mã trạm, tên trạm, địa chỉ..."
                className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
              />
            </div>

            <select
              aria-label="Lọc trạng thái trạm"
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            >
              <option value="ALL">Tất cả trạng thái</option>
              <option value="ACTIVE">Hoạt động</option>
              <option value="INACTIVE">Tạm ngưng</option>
            </select>
          </div>

          <div className="flex items-center gap-2">
            <span className="text-xs font-medium text-[#64748B]">
              Hiển thị <strong className="text-[#0F172A]">{filteredStations.length}</strong> / {stations.length}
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

        {filteredStations.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            Không tìm thấy trạm nào khớp với bộ lọc hiện tại.
          </div>
        ) : (
        <div className="overflow-x-auto">
          <table className="min-w-full divide-y divide-[#E2E8F0] text-left text-xs">
            <thead className="bg-[#F8FAFC] text-[11px] font-semibold uppercase tracking-wider text-[#64748B]">
              <tr>
                <th className="px-4 py-3">Mã trạm</th>
                <th className="px-4 py-3">Tên &amp; Địa chỉ</th>
                <th className="px-4 py-3">Tọa độ GPS</th>
                <th className="px-4 py-3">Trạng thái</th>
                <th className="px-4 py-3 text-right">Thao tác</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#E2E8F0]">
              {filteredStations.map((st) => {
                const isActive = st.status === "ACTIVE";
                const hasCoords = st.latitude != null && st.longitude != null;
                return (
                  <tr key={st.id} className="hover:bg-[#F8FAFC]">
                    <td className="whitespace-nowrap px-4 py-3 font-mono font-bold text-[#0F172A]">
                      {st.code}
                    </td>
                    <td className="px-4 py-3">
                      <p className="font-semibold text-[#0F172A]">{st.name}</p>
                      <p className="mt-0.5 text-[#64748B]">{st.address}</p>
                    </td>
                    <td className="whitespace-nowrap px-4 py-3 font-mono text-[#475569]">
                      {hasCoords ? (
                        <a
                          href={`https://www.google.com/maps/search/?api=1&query=${st.latitude},${st.longitude}`}
                          target="_blank"
                          rel="noopener noreferrer"
                          className="inline-flex items-center gap-1 text-[#007F79] hover:underline"
                        >
                          <MapPin className="h-3 w-3" />
                          <span>
                            {st.latitude}, {st.longitude}
                          </span>
                          <ExternalLink className="h-3 w-3" />
                        </a>
                      ) : (
                        <span className="text-[#94A3B8]">Chưa đặt</span>
                      )}
                    </td>
                    <td className="whitespace-nowrap px-4 py-3">
                      <span
                        className={`inline-flex items-center gap-1 rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                          isActive
                            ? "bg-[#ECFDF5] text-[#059669]"
                            : "bg-[#F1F5F9] text-[#64748B]"
                        }`}
                      >
                        <CheckCircle2 className="h-3 w-3" />
                        {isActive ? "Hoạt động" : "Tạm ngưng"}
                      </span>
                    </td>
                    <td className="whitespace-nowrap px-4 py-3 text-right">
                      <button
                        type="button"
                        onClick={() => startEdit(st)}
                        className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79]"
                      >
                        <Pencil className="h-3 w-3" />
                        <span>Sửa</span>
                      </button>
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
