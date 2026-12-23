"use client";

import React, { useMemo, useState } from "react";
import {
  AlertCircle,
  Check,
  Edit3,
  KeyRound,
  Loader2,
  Lock,
  RotateCcw,
  Search,
  ShieldCheck,
  Unlock,
  UserPlus,
  Users,
  X,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import { filterStaff, hasActiveFilter } from "@/lib/listFilters";
import {
  validateFullName,
  validatePassword,
  validateUsername,
} from "@/lib/validation";
import type { StaffAccountItem, StationItem } from "@/types/kiosk";

export interface CreateStaffPayload {
  username: string;
  password: string;
  fullName: string;
  role: "STAFF" | "ADMIN";
  stationId: number | null;
}

export interface UpdateStaffPayload {
  fullName: string;
  role: "STAFF" | "ADMIN";
  stationId: number | null;
}

export interface StaffManagementPanelProps {
  staffList: StaffAccountItem[];
  stations: StationItem[];
  currentUserId: number;
  busy?: boolean;
  onCreateStaff: (payload: CreateStaffPayload) => Promise<void>;
  onToggleStaffStatus: (id: number, active: boolean) => Promise<void>;
  onUpdateStaff?: (id: number, payload: UpdateStaffPayload) => Promise<void>;
  onResetStaffPassword?: (id: number, newPassword: string) => Promise<void>;
}

export function StaffManagementPanel({
  staffList,
  stations,
  currentUserId,
  busy = false,
  onCreateStaff,
  onToggleStaffStatus,
  onUpdateStaff,
  onResetStaffPassword,
}: StaffManagementPanelProps) {
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [fullName, setFullName] = useState("");
  const [role, setRole] = useState<"STAFF" | "ADMIN">("STAFF");
  const [stationId, setStationId] = useState<string>(
    stations[0]?.id ? String(stations[0].id) : ""
  );

  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);
  const [togglingId, setTogglingId] = useState<number | null>(null);
  const [rowActionError, setRowActionError] = useState<string | null>(null);

  const [editingStaffId, setEditingStaffId] = useState<number | null>(null);
  const [editFullName, setEditFullName] = useState("");
  const [editRole, setEditRole] = useState<"STAFF" | "ADMIN">("STAFF");
  const [editStationId, setEditStationId] = useState("");

  const [resetPwStaffId, setResetPwStaffId] = useState<number | null>(null);
  const [resetPwValue, setResetPwValue] = useState("");

  function startEditStaff(item: StaffAccountItem) {
    setResetPwStaffId(null);
    setRowActionError(null);
    setEditingStaffId(item.id);
    setEditFullName(item.fullName);
    setEditRole(item.role);
    setEditStationId(item.stationId != null ? String(item.stationId) : "");
  }

  async function saveEditStaff(item: StaffAccountItem) {
    if (!onUpdateStaff) return;
    const nameErr = validateFullName(editFullName);
    if (nameErr) {
      setRowActionError(nameErr);
      return;
    }
    if (editRole === "STAFF" && !editStationId) {
      setRowActionError("Vui lòng chọn trạm phụ trách cho nhân viên quầy.");
      return;
    }
    setRowActionError(null);
    setTogglingId(item.id);
    try {
      await onUpdateStaff(item.id, {
        fullName: editFullName.trim(),
        role: editRole,
        stationId: editStationId ? Number(editStationId) : null,
      });
      setEditingStaffId(null);
    } catch (err) {
      setRowActionError(
        err instanceof ApiError ? err.message : "Không thể cập nhật nhân sự."
      );
    } finally {
      setTogglingId(null);
    }
  }

  async function confirmResetPassword(item: StaffAccountItem) {
    if (!onResetStaffPassword) return;
    const passErr = validatePassword(resetPwValue);
    if (passErr) {
      setRowActionError(passErr);
      return;
    }
    setRowActionError(null);
    setTogglingId(item.id);
    try {
      await onResetStaffPassword(item.id, resetPwValue);
      setResetPwStaffId(null);
      setResetPwValue("");
    } catch (err) {
      setRowActionError(
        err instanceof ApiError ? err.message : "Không thể đặt lại mật khẩu."
      );
    } finally {
      setTogglingId(null);
    }
  }

  const [query, setQuery] = useState("");
  const [roleFilter, setRoleFilter] = useState("ALL");
  const [stationFilter, setStationFilter] = useState("ALL");
  const [activeFilter, setActiveFilter] = useState("ALL");

  const filteredStaff = useMemo(
    () =>
      filterStaff(staffList, {
        query,
        role: roleFilter,
        stationId: stationFilter,
        active: activeFilter,
      }),
    [staffList, query, roleFilter, stationFilter, activeFilter]
  );

  const filterActive = hasActiveFilter({
    query,
    role: roleFilter,
    stationId: stationFilter,
    active: activeFilter,
  });

  function clearFilters() {
    setQuery("");
    setRoleFilter("ALL");
    setStationFilter("ALL");
    setActiveFilter("ALL");
  }

  function clearError(field: string) {
    setFieldErrors((prev) => {
      if (!prev[field]) return prev;
      const next = { ...prev };
      delete next[field];
      return next;
    });
  }

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);

    const errors: Record<string, string> = {};
    const userErr = validateUsername(username);
    if (userErr) errors.username = userErr;

    const passErr = validatePassword(password);
    if (passErr) errors.password = passErr;

    const nameErr = validateFullName(fullName);
    if (nameErr) errors.fullName = nameErr;

    if (role === "STAFF" && !stationId) {
      errors.stationId = "Vui lòng chọn trạm phụ trách cho nhân viên quầy.";
    }

    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors({});
    setCreating(true);
    try {
      await onCreateStaff({
        username: username.trim(),
        password,
        fullName: fullName.trim(),
        role,
        stationId: stationId ? Number(stationId) : null,
      });
      setUsername("");
      setPassword("");
      setFullName("");
      setRole("STAFF");
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors) setFieldErrors(err.fieldErrors);
        setFormError(err.message);
      } else {
        setFormError("Không thể tạo tài khoản nhân sự.");
      }
    } finally {
      setCreating(false);
    }
  }

  async function handleToggle(item: StaffAccountItem) {
    setTogglingId(item.id);
    try {
      await onToggleStaffStatus(item.id, !item.active);
    } finally {
      setTogglingId(null);
    }
  }

  return (
    <div className="space-y-6">
      {/* Create staff form */}
      <section className="rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xs">
        <div className="flex items-center gap-3 border-b border-[#E2E8F0] pb-4">
          <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
            <UserPlus className="h-5 w-5" />
          </span>
          <div>
            <h2 className="text-sm font-bold text-[#0F172A]">
              Tạo tài khoản nhân viên / quản trị viên
            </h2>
            <p className="text-xs text-[#64748B]">
              Cấp quyền đăng nhập cho nhân sự vận hành trạm Xanh-SM.
            </p>
          </div>
        </div>

        <form onSubmit={handleSubmit} noValidate className="mt-5">
          {formError && (
            <div
              role="alert"
              className="mb-4 flex items-start gap-2 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-4 py-3 text-xs font-medium text-[#991B1B]"
            >
              <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
              <span>{formError}</span>
            </div>
          )}

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-5">
            <div>
              <label
                htmlFor="staff-username"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Tên đăng nhập *
              </label>
              <input
                id="staff-username"
                type="text"
                value={username}
                disabled={busy || creating}
                placeholder="nhanvien2"
                onChange={(e) => {
                  setUsername(e.target.value);
                  clearError("username");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3 text-xs text-[#0F172A] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.username
                    ? "border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {fieldErrors.username && (
                <p className="mt-1 text-[11px] font-medium text-[#EF4444]">
                  {fieldErrors.username}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="staff-password"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Mật khẩu *
              </label>
              <input
                id="staff-password"
                type="password"
                value={password}
                disabled={busy || creating}
                placeholder="Tối thiểu 6 ký tự"
                onChange={(e) => {
                  setPassword(e.target.value);
                  clearError("password");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3 text-xs text-[#0F172A] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.password
                    ? "border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {fieldErrors.password && (
                <p className="mt-1 text-[11px] font-medium text-[#EF4444]">
                  {fieldErrors.password}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="staff-fullname"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Họ và tên *
              </label>
              <input
                id="staff-fullname"
                type="text"
                value={fullName}
                disabled={busy || creating}
                placeholder="Trần Minh Quân"
                onChange={(e) => {
                  setFullName(e.target.value);
                  clearError("fullName");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3 text-xs text-[#0F172A] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.fullName
                    ? "border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {fieldErrors.fullName && (
                <p className="mt-1 text-[11px] font-medium text-[#EF4444]">
                  {fieldErrors.fullName}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="staff-role"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Vai trò *
              </label>
              <select
                id="staff-role"
                value={role}
                disabled={busy || creating}
                onChange={(e) => {
                  const nextRole = e.target.value === "ADMIN" ? "ADMIN" : "STAFF";
                  setRole(nextRole);
                  clearError("stationId");
                  if (nextRole === "ADMIN") {
                    setStationId("");
                  } else if (!stationId && stations[0]?.id) {
                    setStationId(String(stations[0].id));
                  }
                }}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none disabled:opacity-60"
              >
                <option value="STAFF">Nhân viên (STAFF)</option>
                <option value="ADMIN">Quản trị viên (ADMIN)</option>
              </select>
            </div>

            <div>
              <label
                htmlFor="staff-station"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Trạm phụ trách {role === "STAFF" ? "*" : ""}
              </label>
              <select
                id="staff-station"
                value={stationId}
                disabled={busy || creating}
                onChange={(e) => {
                  setStationId(e.target.value);
                  clearError("stationId");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3 text-xs text-[#0F172A] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.stationId
                    ? "border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              >
                {role === "ADMIN" ? (
                  <option value="">Toàn hệ thống</option>
                ) : (
                  <option value="">-- Chọn trạm phụ trách --</option>
                )}
                {stations.map((s) => (
                  <option key={s.id} value={String(s.id)}>
                    {s.name}
                  </option>
                ))}
              </select>
              {fieldErrors.stationId && (
                <p className="mt-1 text-[11px] font-medium text-[#EF4444]">
                  {fieldErrors.stationId}
                </p>
              )}
            </div>
          </div>

          <div className="mt-4">
            <button
              type="submit"
              disabled={busy || creating}
              className="inline-flex h-10 items-center gap-2 rounded-xl bg-[#00B5AD] px-5 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-60"
            >
              {creating ? (
                <>
                  <Loader2 className="h-4 w-4 animate-spin" />
                  <span>Đang tạo tài khoản...</span>
                </>
              ) : (
                <>
                  <UserPlus className="h-4 w-4" />
                  <span>Tạo tài khoản</span>
                </>
              )}
            </button>
          </div>
        </form>
      </section>

      {/* Staff list table */}
      <section className="rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-2.5 border-b border-[#E2E8F0] px-5 py-4">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Users className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                Danh sách tài khoản nhân sự ({staffList.length})
              </h2>
              <p className="text-xs text-[#64748B]">
                Quản lý trạng thái hoạt động và phân quyền các tài khoản vận hành.
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <span className="text-xs font-medium text-[#64748B]">
              Hiển thị <strong className="text-[#0F172A]">{filteredStaff.length}</strong> / {staffList.length}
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

        <div className="flex flex-wrap items-center gap-2 border-b border-[#E2E8F0] bg-[#F8FAFC] px-5 py-3">
          <div className="relative min-w-[200px] flex-1 sm:max-w-xs">
            <Search className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Tìm tài khoản, mã NV, họ tên..."
              className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
            />
          </div>

          <select
            aria-label="Lọc vai trò nhân sự"
            value={roleFilter}
            onChange={(e) => setRoleFilter(e.target.value)}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          >
            <option value="ALL">Tất cả vai trò</option>
            <option value="ADMIN">Quản trị viên</option>
            <option value="STAFF">Nhân viên</option>
          </select>

          {stations.length > 0 && (
            <select
              aria-label="Lọc nhân sự theo trạm"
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
            aria-label="Lọc trạng thái tài khoản"
            value={activeFilter}
            onChange={(e) => setActiveFilter(e.target.value)}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          >
            <option value="ALL">Tất cả trạng thái</option>
            <option value="ACTIVE">Đang hoạt động</option>
            <option value="LOCKED">Đã khóa</option>
          </select>
        </div>

        {rowActionError && (
          <div className="mx-5 mt-3 flex items-center gap-2 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-2.5 text-xs font-medium text-[#991B1B]">
            <AlertCircle className="h-4 w-4 shrink-0" />
            <span>{rowActionError}</span>
          </div>
        )}

        {filteredStaff.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            Không tìm thấy tài khoản nào khớp với bộ lọc hiện tại.
          </div>
        ) : (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[700px] text-left text-xs">
            <thead>
              <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
                <th className="px-4 py-3">Tài khoản</th>
                <th className="px-4 py-3">Họ và tên</th>
                <th className="px-4 py-3">Vai trò</th>
                <th className="px-4 py-3">Trạm</th>
                <th className="px-4 py-3">Trạng thái</th>
                <th className="px-4 py-3 text-right">Thao tác</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#E2E8F0]">
              {filteredStaff.map((item) => {
                const isSelf = item.id === currentUserId;
                const isEditingRow = editingStaffId === item.id;
                const isResettingPw = resetPwStaffId === item.id;
                return (
                  <tr
                    key={item.id}
                    className="transition hover:bg-[#F5F7F9]/60"
                  >
                    <td className="px-4 py-3 font-mono font-semibold text-[#0F172A]">
                      <div className="flex items-center gap-2.5">
                        {item.avatarUrl ? (
                          // eslint-disable-next-line @next/next/no-img-element
                          <img
                            src={item.avatarUrl}
                            alt={item.fullName}
                            className="h-8 w-8 shrink-0 rounded-full border border-[#00B5AD]/30 object-cover"
                          />
                        ) : (
                          <span className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full border border-[#00B5AD]/25 bg-[#E6F8F7] font-sans text-[11px] font-bold text-[#007F79]">
                            {item.fullName.trim().slice(0, 2).toUpperCase()}
                          </span>
                        )}
                        <div className="min-w-0">
                          <div>
                            {item.username}
                            {isSelf && (
                              <span className="ml-2 rounded-full bg-[#E6F8F7] px-2 py-0.5 font-sans text-[10px] font-semibold text-[#007F79]">
                                Bạn
                              </span>
                            )}
                          </div>
                          {item.staffCode && (
                            <div className="text-[11px] font-normal text-[#64748B]">
                              {item.staffCode}
                            </div>
                          )}
                        </div>
                      </div>
                    </td>
                    <td className="px-4 py-3 font-medium text-[#0F172A]">
                      {isEditingRow ? (
                        <input
                          type="text"
                          value={editFullName}
                          onChange={(e) => setEditFullName(e.target.value)}
                          className="h-8 w-44 rounded-lg border border-[#00B5AD] bg-white px-2 text-xs text-[#0F172A] focus:outline-none"
                        />
                      ) : (
                        item.fullName
                      )}
                    </td>
                    <td className="px-4 py-3">
                      {isEditingRow ? (
                        <select
                          value={editRole}
                          disabled={isSelf}
                          onChange={(e) => {
                            const nextRole =
                              e.target.value === "ADMIN" ? "ADMIN" : "STAFF";
                            setEditRole(nextRole);
                            if (nextRole === "ADMIN") setEditStationId("");
                            else if (!editStationId && stations[0]?.id)
                              setEditStationId(String(stations[0].id));
                          }}
                          className="h-8 rounded-lg border border-[#00B5AD] bg-white px-2 text-xs text-[#0F172A] focus:outline-none disabled:opacity-60"
                        >
                          <option value="STAFF">Nhân viên</option>
                          <option value="ADMIN">Quản trị viên</option>
                        </select>
                      ) : item.role === "ADMIN" ? (
                        <span className="inline-flex items-center gap-1 rounded-full bg-[#E6F8F7] px-2.5 py-0.5 text-[11px] font-semibold text-[#007F79]">
                          <ShieldCheck className="h-3 w-3" />
                          Quản trị viên
                        </span>
                      ) : (
                        <span className="inline-flex rounded-full bg-[#F1F5F9] px-2.5 py-0.5 text-[11px] font-semibold text-[#475569]">
                          Nhân viên
                        </span>
                      )}
                    </td>
                    <td className="px-4 py-3 text-[#475569]">
                      {isEditingRow ? (
                        <select
                          value={editStationId}
                          onChange={(e) => setEditStationId(e.target.value)}
                          className="h-8 rounded-lg border border-[#00B5AD] bg-white px-2 text-xs text-[#0F172A] focus:outline-none"
                        >
                          {editRole === "ADMIN" ? (
                            <option value="">Toàn hệ thống</option>
                          ) : (
                            <option value="">-- Chọn trạm --</option>
                          )}
                          {stations.map((s) => (
                            <option key={s.id} value={String(s.id)}>
                              {s.name}
                            </option>
                          ))}
                        </select>
                      ) : (
                        item.stationName || "Toàn hệ thống"
                      )}
                    </td>
                    <td className="px-4 py-3">
                      {item.active ? (
                        <span className="inline-flex rounded-full bg-[#ECFDF5] px-2.5 py-0.5 text-[11px] font-semibold text-[#059669]">
                          Đang hoạt động
                        </span>
                      ) : (
                        <span className="inline-flex rounded-full bg-[#FEF2F2] px-2.5 py-0.5 text-[11px] font-semibold text-[#EF4444]">
                          Đã khóa
                        </span>
                      )}
                    </td>
                    <td className="px-4 py-3 text-right">
                      <div className="inline-flex flex-wrap items-center justify-end gap-1.5">
                        {isEditingRow ? (
                          <>
                            <button
                              type="button"
                              disabled={busy || togglingId === item.id}
                              onClick={() => void saveEditStaff(item)}
                              className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#00B5AD] px-2.5 text-xs font-semibold text-white hover:bg-[#009B94] disabled:opacity-50"
                            >
                              <Check className="h-3.5 w-3.5" />
                              <span>Lưu</span>
                            </button>
                            <button
                              type="button"
                              disabled={busy || togglingId === item.id}
                              onClick={() => {
                                setEditingStaffId(null);
                                setRowActionError(null);
                              }}
                              className="inline-flex h-8 items-center rounded-lg border border-[#E2E8F0] bg-white px-2 text-xs font-semibold text-[#475569]"
                            >
                              <X className="h-3.5 w-3.5" />
                            </button>
                          </>
                        ) : isResettingPw ? (
                          <>
                            <input
                              type="password"
                              value={resetPwValue}
                              placeholder="Mật khẩu mới (≥6)"
                              onChange={(e) => setResetPwValue(e.target.value)}
                              className="h-8 w-36 rounded-lg border border-[#00B5AD] bg-white px-2 text-xs text-[#0F172A] focus:outline-none"
                            />
                            <button
                              type="button"
                              disabled={busy || togglingId === item.id}
                              onClick={() => void confirmResetPassword(item)}
                              className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#00B5AD] px-2.5 text-xs font-semibold text-white hover:bg-[#009B94] disabled:opacity-50"
                            >
                              <Check className="h-3.5 w-3.5" />
                              <span>Đặt MK</span>
                            </button>
                            <button
                              type="button"
                              disabled={busy || togglingId === item.id}
                              onClick={() => {
                                setResetPwStaffId(null);
                                setResetPwValue("");
                                setRowActionError(null);
                              }}
                              className="inline-flex h-8 items-center rounded-lg border border-[#E2E8F0] bg-white px-2 text-xs font-semibold text-[#475569]"
                            >
                              <X className="h-3.5 w-3.5" />
                            </button>
                          </>
                        ) : (
                          <>
                            {onUpdateStaff && (
                              <button
                                type="button"
                                disabled={busy || togglingId !== null}
                                onClick={() => startEditStaff(item)}
                                className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79] disabled:opacity-50"
                              >
                                <Edit3 className="h-3.5 w-3.5" />
                                <span>Sửa</span>
                              </button>
                            )}
                            {onResetStaffPassword && (
                              <button
                                type="button"
                                disabled={busy || togglingId !== null}
                                onClick={() => {
                                  setEditingStaffId(null);
                                  setRowActionError(null);
                                  setResetPwStaffId(item.id);
                                  setResetPwValue("");
                                }}
                                className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#00B5AD]/40 bg-[#F0FBFA] px-2.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-50"
                              >
                                <KeyRound className="h-3.5 w-3.5" />
                                <span>Đặt lại MK</span>
                              </button>
                            )}
                            <button
                              type="button"
                              disabled={busy || isSelf || togglingId === item.id}
                              onClick={() => void handleToggle(item)}
                              title={
                                isSelf
                                  ? "Không thể tự khóa tài khoản đang đăng nhập"
                                  : undefined
                              }
                              className={`inline-flex h-8 items-center gap-1 rounded-lg px-3 text-xs font-semibold transition disabled:cursor-not-allowed disabled:opacity-50 ${
                                item.active
                                  ? "border border-[#EF4444]/30 bg-[#FEF2F2] text-[#EF4444] hover:bg-[#FEE2E2]"
                                  : "border border-[#10B981]/30 bg-[#ECFDF5] text-[#059669] hover:bg-[#D1FAE5]"
                              }`}
                            >
                              {togglingId === item.id ? (
                                <Loader2 className="h-3.5 w-3.5 animate-spin" />
                              ) : item.active ? (
                                <Lock className="h-3.5 w-3.5" />
                              ) : (
                                <Unlock className="h-3.5 w-3.5" />
                              )}
                              <span>{item.active ? "Khóa" : "Mở khóa"}</span>
                            </button>
                          </>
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
      </section>
    </div>
  );
}
