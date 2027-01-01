"use client";

import React, { useEffect, useState } from "react";
import {
  Activity,
  Banknote,
  ChevronLeft,
  ChevronRight,
  CreditCard,
  Download,
  History,
  Loader2,
  RotateCcw,
  Route,
  Search,
} from "lucide-react";
import { downloadCsv } from "@/lib/csvExport";
import { hasActiveFilter } from "@/lib/listFilters";
import type { AuditLogItem, TripsReport } from "@/types/kiosk";

export interface TripsFilterState {
  q: string;
  status: string;
  from: string;
  to: string;
}

export interface AuditFilterState {
  q: string;
  action: string;
  role: string;
  from: string;
  to: string;
}

export const DEFAULT_TRIPS_FILTER: TripsFilterState = {
  q: "",
  status: "ALL",
  from: "",
  to: "",
};

export const DEFAULT_AUDIT_FILTER: AuditFilterState = {
  q: "",
  action: "ALL",
  role: "ALL",
  from: "",
  to: "",
};

const AUDIT_ACTION_OPTIONS: Array<{ value: string; label: string }> = [
  { value: "ISSUE_CARD", label: "Phát hành thẻ" },
  { value: "OVERWRITE_CARD", label: "Ghi đè / Cấp lại thẻ" },
  { value: "RESTORE_VIRTUAL_CARD", label: "Khôi phục phôi thẻ ảo" },
  { value: "UNBLOCK_PIN", label: "Mở khóa PIN" },
  { value: "RESET_PUK", label: "Cấp lại mã PUK" },
  { value: "CHANGE_TIER", label: "Đổi gói thành viên" },
  { value: "LOCK_CARD", label: "Khóa thẻ" },
  { value: "UNLOCK_CARD", label: "Mở khóa thẻ" },
  { value: "DELETE_CARD", label: "Thu hồi / Xóa thẻ" },
  { value: "TOPUP", label: "Nạp tiền ví thẻ" },
  { value: "RENT", label: "Nhận xe điện" },
  { value: "RETURN", label: "Trả xe điện" },
  { value: "SWAP_BATTERY", label: "Đổi pin nhanh" },
  { value: "REDEEM_ECO", label: "Đổi Eco-Points sang ví" },
  { value: "CREATE_VEHICLE", label: "Thêm xe mới" },
  { value: "UPDATE_VEHICLE", label: "Cập nhật xe" },
  { value: "TRANSFER_VEHICLE", label: "Điều chuyển xe liên trạm" },
  { value: "FORCE_CLOSE_VEHICLE", label: "Đóng cưỡng chế chuyến" },
  { value: "CREATE_BATTERY", label: "Thêm pin vào tủ sạc" },
  { value: "CHARGE_BATTERY", label: "Sạc đầy pin (100%)" },
  { value: "UPDATE_BATTERY_STATUS", label: "Cập nhật trạng thái pin" },
  { value: "TRANSFER_BATTERY", label: "Điều chuyển pin liên trạm" },
  { value: "CREATE_STATION", label: "Thêm trạm mới" },
  { value: "UPDATE_STATION", label: "Cập nhật trạm" },
  { value: "CREATE_STAFF", label: "Tạo nhân sự" },
  { value: "UPDATE_STAFF", label: "Cập nhật thông tin nhân sự" },
  { value: "RESET_STAFF_PASSWORD", label: "Đặt lại mật khẩu nhân sự" },
  { value: "UPDATE_STAFF_STATUS", label: "Khóa / Mở tài khoản nhân sự" },
];

export interface TripsAndAuditPanelProps {
  tripsReport: TripsReport | null;
  auditLogs: AuditLogItem[];
  tripsLoading?: boolean;
  auditLoading?: boolean;
  tripsFilter?: TripsFilterState;
  auditFilter?: AuditFilterState;
  onTripsPageChange?: (page: number) => void;
  onTripsFilterChange?: (next: TripsFilterState) => void;
  onAuditFilterChange?: (next: AuditFilterState) => void;
}

function formatVnd(amount: number | null | undefined): string {
  const value = amount ?? 0;
  return `${value.toLocaleString("vi-VN")} đ`;
}

function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return "—";
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return d.toLocaleString("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  });
}

function formatActionLabel(action: string): string {
  switch (action) {
    case "ISSUE_CARD":
      return "Phát hành thẻ";
    case "OVERWRITE_CARD":
      return "Ghi đè / Cấp lại thẻ";
    case "RESTORE_VIRTUAL_CARD":
      return "Khôi phục phôi thẻ ảo";
    case "UNBLOCK_PIN":
      return "Mở khóa PIN";
    case "RESET_PUK":
      return "Cấp lại mã PUK";
    case "CHANGE_TIER":
    case "UPDATE_TIER":
      return "Đổi gói thành viên";
    case "LOCK_CARD":
      return "Khóa thẻ";
    case "UNLOCK_CARD":
      return "Mở khóa thẻ";
    case "DELETE_CARD":
      return "Thu hồi / Xóa thẻ";
    case "CREATE_PIN":
      return "Tạo mã PIN";
    case "CHANGE_PIN":
      return "Đổi mã PIN";
    case "UPDATE_INFO":
      return "Cập nhật hồ sơ";
    case "UPDATE_AVATAR":
      return "Cập nhật ảnh thẻ";
    case "PROFILE_PUSHED":
      return "Nạp hồ sơ lần đầu xuống chip";
    case "PROFILE_SYNCED":
      return "Đồng bộ hồ sơ xuống chip";
    case "RENT":
      return "Nhận xe điện";
    case "RETURN":
      return "Trả xe điện";
    case "TOPUP":
      return "Nạp tiền ví thẻ";
    case "SWAP_BATTERY":
      return "Đổi pin nhanh";
    case "REDEEM_ECO":
      return "Đổi Eco-Points sang ví";
    case "CREATE_STATION":
      return "Thêm trạm mới";
    case "UPDATE_STATION":
      return "Cập nhật trạm";
    case "CREATE_STAFF":
      return "Tạo nhân sự";
    case "UPDATE_STAFF":
      return "Cập nhật thông tin nhân sự";
    case "RESET_STAFF_PASSWORD":
      return "Đặt lại mật khẩu nhân sự";
    case "UPDATE_STAFF_STATUS":
      return "Khóa / Mở tài khoản nhân sự";
    case "UPDATE_STAFF_PROFILE":
      return "Cập nhật hồ sơ nhân sự";
    case "UPDATE_STAFF_AVATAR":
      return "Cập nhật ảnh đại diện nhân sự";
    case "CHANGE_STAFF_PASSWORD":
      return "Đổi mật khẩu nhân sự";
    case "CREATE_VEHICLE":
      return "Thêm xe mới";
    case "UPDATE_VEHICLE":
      return "Cập nhật xe";
    case "TRANSFER_VEHICLE":
      return "Điều chuyển xe liên trạm";
    case "FORCE_CLOSE_VEHICLE":
      return "Đóng cưỡng chế chuyến";
    case "RECONCILIATION_REQUIRED":
      return "Cảnh báo cần đối soát";
    case "RECONCILIATION_RESOLVED":
      return "Đã chốt đối soát";
    case "CREATE_BATTERY":
      return "Thêm pin vào tủ sạc";
    case "CHARGE_BATTERY":
      return "Sạc đầy pin (100%)";
    case "UPDATE_BATTERY_STATUS":
      return "Cập nhật trạng thái pin";
    case "TRANSFER_BATTERY":
      return "Điều chuyển pin liên trạm";
    default:
      return action;
  }
}

function formatActorRoleLabel(role: string): string {
  switch ((role ?? "").toUpperCase()) {
    case "ADMIN":
      return "Quản trị viên";
    case "STAFF":
      return "Nhân viên";
    case "CUSTOMER":
      return "Khách hàng";
    default:
      return "Hệ thống";
  }
}

export function TripsAndAuditPanel({
  tripsReport,
  auditLogs,
  tripsLoading = false,
  auditLoading = false,
  tripsFilter = DEFAULT_TRIPS_FILTER,
  auditFilter = DEFAULT_AUDIT_FILTER,
  onTripsPageChange,
  onTripsFilterChange,
  onAuditFilterChange,
}: TripsAndAuditPanelProps) {
  const [tripDraft, setTripDraft] = useState<TripsFilterState>(tripsFilter);
  const [auditDraft, setAuditDraft] = useState<AuditFilterState>(auditFilter);

  useEffect(() => {
    setTripDraft(tripsFilter);
  }, [tripsFilter]);

  useEffect(() => {
    setAuditDraft(auditFilter);
  }, [auditFilter]);

  const summary = tripsReport?.summary;
  const trips = tripsReport?.trips ?? [];
  const pagination = tripsReport?.pagination;
  const currentPage = pagination?.page ?? 0;
  const totalPages = pagination?.totalPages ?? 1;
  const totalTripsCount = pagination?.totalElements ?? summary?.totalTrips ?? trips.length;

  const tripFilterActive = hasActiveFilter({ ...tripsFilter });
  const auditFilterActive = hasActiveFilter({ ...auditFilter });

  function applyTripFilter(next: TripsFilterState) {
    setTripDraft(next);
    onTripsFilterChange?.(next);
  }

  function applyAuditFilter(next: AuditFilterState) {
    setAuditDraft(next);
    onAuditFilterChange?.(next);
  }

  return (
    <div className="space-y-6">
      {/* 3 KPI Summary Cards */}
      <section className="grid grid-cols-1 gap-4 sm:grid-cols-3">
        <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs">
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-[#64748B]">
              Tổng chuyến đi
            </p>
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Route className="h-4 w-4" />
            </span>
          </div>
          <p className="mt-3 text-2xl font-bold text-[#0F172A]">
            {(summary?.totalTrips ?? 0).toLocaleString("vi-VN")}
          </p>
          <p className="mt-1 text-[11px] text-[#64748B]">
            Hoàn tất: {summary?.completedTrips ?? 0} · Đang chạy:{" "}
            {summary?.activeTrips ?? 0}
          </p>
        </div>

        <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs">
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-[#64748B]">
              Tổng doanh thu (VND)
            </p>
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#ECFDF5] text-[#10B981]">
              <Banknote className="h-4 w-4" />
            </span>
          </div>
          <p className="mt-3 text-2xl font-bold text-[#0F172A]">
            {formatVnd(summary?.totalRevenue ?? 0)}
          </p>
          <p className="mt-1 text-[11px] text-[#64748B]">
            Tổng cước sau ưu đãi hạng thành viên
          </p>
        </div>

        <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs">
          <div className="flex items-center justify-between">
            <p className="text-xs font-semibold text-[#64748B]">
              Thẻ đang hoạt động
            </p>
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#EFF6FF] text-[#2563EB]">
              <CreditCard className="h-4 w-4" />
            </span>
          </div>
          <p className="mt-3 text-2xl font-bold text-[#0F172A]">
            {(summary?.activeCards ?? 0).toLocaleString("vi-VN")}
          </p>
          <p className="mt-1 text-[11px] text-[#64748B]">
            Số thẻ thành viên đang lưu hành
          </p>
        </div>
      </section>

      {/* Table 1: Trips & Receipts */}
      <section className="rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-2.5 border-b border-[#E2E8F0] px-5 py-4">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <History className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                Lịch sử chuyến đi &amp; Biên lai ({totalTripsCount.toLocaleString("vi-VN")})
              </h2>
              <p className="text-xs text-[#64748B]">
                Chi tiết các lượt thuê/trả xe và doanh thu biên lai trong hệ thống.
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <span className="text-xs font-medium text-[#64748B]">
              Hiển thị <strong className="text-[#0F172A]">{trips.length}</strong> /{" "}
              {totalTripsCount.toLocaleString("vi-VN")}
            </span>
            <button
              type="button"
              disabled={trips.length === 0}
              onClick={() =>
                downloadCsv(
                  `xanhsm-chuyen-di-${new Date().toISOString().slice(0, 10)}.csv`,
                  [
                    "Khách hàng",
                    "Mã thẻ",
                    "Mã xe",
                    "Mã pin",
                    "Nhận xe",
                    "Trả xe",
                    "Thời lượng (phút)",
                    "Giảm giá (%)",
                    "Cước thanh toán (VND)",
                    "Trạng thái",
                  ],
                  trips.map((t) => [
                    t.customerName ?? "",
                    t.cardUid,
                    t.vehicleId,
                    t.batterySerial,
                    formatDateTime(t.checkoutAt),
                    formatDateTime(t.returnAt),
                    t.billedMinutes ?? "",
                    t.discountPercent ?? 0,
                    t.finalFee ?? 0,
                    t.status === "COMPLETED"
                      ? "Hoàn tất"
                      : t.status === "FORCE_CLOSED"
                        ? "Đóng cưỡng chế"
                        : "Đang thuê",
                  ])
                )
              }
              className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#00B5AD]/40 bg-[#E6F8F7] px-2.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-50"
            >
              <Download className="h-3.5 w-3.5" />
              <span>Xuất CSV</span>
            </button>
            {tripFilterActive && (
              <button
                type="button"
                disabled={tripsLoading}
                onClick={() => applyTripFilter(DEFAULT_TRIPS_FILTER)}
                className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79] disabled:opacity-50"
              >
                <RotateCcw className="h-3.5 w-3.5" />
                <span>Xóa bộ lọc</span>
              </button>
            )}
          </div>
        </div>

        {onTripsFilterChange && (
          <form
            onSubmit={(e) => {
              e.preventDefault();
              applyTripFilter(tripDraft);
            }}
            className="flex flex-wrap items-center gap-2 border-b border-[#E2E8F0] bg-[#F8FAFC] px-5 py-3"
          >
            <div className="relative min-w-[200px] flex-1 sm:max-w-xs">
              <Search className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
              <input
                type="text"
                value={tripDraft.q}
                onChange={(e) => setTripDraft((p) => ({ ...p, q: e.target.value }))}
                placeholder="Tìm khách hàng, mã thẻ, mã xe..."
                className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
              />
            </div>

            <select
              aria-label="Lọc trạng thái chuyến đi"
              value={tripDraft.status}
              onChange={(e) => applyTripFilter({ ...tripDraft, status: e.target.value })}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            >
              <option value="ALL">Tất cả trạng thái</option>
              <option value="COMPLETED">Hoàn tất</option>
              <option value="ACTIVE">Đang thuê</option>
              <option value="FORCE_CLOSED">Đóng cưỡng chế</option>
            </select>

            <input
              type="date"
              aria-label="Chuyến đi từ ngày"
              value={tripDraft.from}
              onChange={(e) => applyTripFilter({ ...tripDraft, from: e.target.value })}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-2.5 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            />
            <span className="text-xs text-[#64748B]">→</span>
            <input
              type="date"
              aria-label="Chuyến đi đến ngày"
              value={tripDraft.to}
              onChange={(e) => applyTripFilter({ ...tripDraft, to: e.target.value })}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-2.5 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            />

            <button
              type="submit"
              disabled={tripsLoading}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-3.5 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-60"
            >
              {tripsLoading && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              <span>Lọc</span>
            </button>
          </form>
        )}

        {trips.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            {tripFilterActive
              ? "Không tìm thấy chuyến đi nào khớp với bộ lọc hiện tại."
              : "Chưa có chuyến đi nào được ghi nhận."}
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[840px] text-left text-xs">
              <thead>
                <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
                  <th className="px-4 py-3">Khách hàng / Mã thẻ</th>
                  <th className="px-4 py-3">Xe &amp; Pin</th>
                  <th className="px-4 py-3">Nhận xe</th>
                  <th className="px-4 py-3">Trả xe</th>
                  <th className="px-4 py-3">Thời lượng</th>
                  <th className="px-4 py-3 text-right">Cước thanh toán</th>
                  <th className="px-4 py-3">Trạng thái</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E2E8F0]">
                {trips.map((t) => (
                  <tr
                    key={t.id}
                    className="transition hover:bg-[#F5F7F9]/60"
                  >
                    <td className="px-4 py-3">
                      <p className="font-semibold text-[#0F172A]">
                        {t.customerName || "Khách hàng"}
                      </p>
                      <p className="font-mono text-[11px] text-[#64748B]">
                        {t.cardUid}
                      </p>
                    </td>
                    <td className="px-4 py-3">
                      <p className="font-mono font-semibold text-[#0F172A]">
                        {t.vehicleId}
                      </p>
                      <p className="font-mono text-[11px] text-[#64748B]">
                        {t.batterySerial}
                      </p>
                    </td>
                    <td className="px-4 py-3 text-[#475569]">
                      {formatDateTime(t.checkoutAt)}
                    </td>
                    <td className="px-4 py-3 text-[#475569]">
                      {formatDateTime(t.returnAt)}
                    </td>
                    <td className="px-4 py-3 text-[#475569]">
                      {t.billedMinutes != null ? `${t.billedMinutes} phút` : "—"}
                    </td>
                    <td className="px-4 py-3 text-right">
                      {t.finalFee != null ? (
                        <div>
                          <p className="font-bold text-[#0F172A]">
                            {formatVnd(t.finalFee)}
                          </p>
                          {(t.discountPercent ?? 0) > 0 && (
                            <p className="text-[10px] font-medium text-[#007F79]">
                              Giảm {t.discountPercent}%
                            </p>
                          )}
                        </div>
                      ) : (
                        <span className="text-[#94A3B8]">—</span>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      {t.status === "COMPLETED" ? (
                        <span className="inline-flex rounded-full bg-[#ECFDF5] px-2.5 py-0.5 text-[11px] font-semibold text-[#059669]">
                          Hoàn tất
                        </span>
                      ) : t.status === "FORCE_CLOSED" ? (
                        <span className="inline-flex rounded-full bg-[#FFFBEB] px-2.5 py-0.5 text-[11px] font-semibold text-[#B45309]">
                          Đóng cưỡng chế
                        </span>
                      ) : (
                        <span className="inline-flex rounded-full bg-[#E6F8F7] px-2.5 py-0.5 text-[11px] font-semibold text-[#007F79]">
                          Đang thuê
                        </span>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}

        {totalPages > 1 && onTripsPageChange && (
          <div className="flex items-center justify-between border-t border-[#E2E8F0] px-5 py-3 text-xs text-[#475569]">
            <span>
              Trang {currentPage + 1} / {totalPages} ({totalTripsCount.toLocaleString("vi-VN")} chuyến)
            </span>
            <div className="flex items-center gap-2">
              <button
                type="button"
                disabled={tripsLoading || currentPage <= 0}
                onClick={() => onTripsPageChange(currentPage - 1)}
                className="inline-flex items-center gap-1 rounded-lg border border-[#CBD5E1] bg-white px-2.5 py-1.5 font-medium text-[#0F172A] transition hover:bg-[#F8FAFC] disabled:cursor-not-allowed disabled:opacity-40"
              >
                <ChevronLeft className="h-3.5 w-3.5" />
                Trước
              </button>
              <button
                type="button"
                disabled={tripsLoading || currentPage + 1 >= totalPages}
                onClick={() => onTripsPageChange(currentPage + 1)}
                className="inline-flex items-center gap-1 rounded-lg border border-[#CBD5E1] bg-white px-2.5 py-1.5 font-medium text-[#0F172A] transition hover:bg-[#F8FAFC] disabled:cursor-not-allowed disabled:opacity-40"
              >
                Sau
                <ChevronRight className="h-3.5 w-3.5" />
              </button>
            </div>
          </div>
        )}
      </section>

      {/* Table 2: Audit Logs */}
      <section className="rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-2.5 border-b border-[#E2E8F0] px-5 py-4">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Activity className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                Nhật ký thao tác hệ thống ({auditLogs.length})
              </h2>
              <p className="text-xs text-[#64748B]">
                Ghi nhận các thao tác phát hành thẻ, mở khóa, đổi gói và quản trị hệ thống.
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <span className="text-xs font-medium text-[#64748B]">
              Hiển thị <strong className="text-[#0F172A]">{auditLogs.length}</strong> bản ghi
            </span>
            <button
              type="button"
              disabled={auditLogs.length === 0}
              onClick={() =>
                downloadCsv(
                  `xanhsm-nhat-ky-he-thong-${new Date().toISOString().slice(0, 10)}.csv`,
                  ["Thời gian", "Người thực hiện", "Vai trò", "Thao tác", "Mã thẻ", "Chi tiết"],
                  auditLogs.map((l) => [
                    formatDateTime(l.createdAt),
                    l.actorName,
                    formatActorRoleLabel(l.actorRole),
                    formatActionLabel(l.action),
                    l.cardUid ?? "",
                    l.details,
                  ])
                )
              }
              className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#00B5AD]/40 bg-[#E6F8F7] px-2.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-50"
            >
              <Download className="h-3.5 w-3.5" />
              <span>Xuất CSV</span>
            </button>
            {auditFilterActive && (
              <button
                type="button"
                disabled={auditLoading}
                onClick={() => applyAuditFilter(DEFAULT_AUDIT_FILTER)}
                className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79] disabled:opacity-50"
              >
                <RotateCcw className="h-3.5 w-3.5" />
                <span>Xóa bộ lọc</span>
              </button>
            )}
          </div>
        </div>

        {onAuditFilterChange && (
          <form
            onSubmit={(e) => {
              e.preventDefault();
              applyAuditFilter(auditDraft);
            }}
            className="flex flex-wrap items-center gap-2 border-b border-[#E2E8F0] bg-[#F8FAFC] px-5 py-3"
          >
            <div className="relative min-w-[200px] flex-1 sm:max-w-xs">
              <Search className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
              <input
                type="text"
                value={auditDraft.q}
                onChange={(e) => setAuditDraft((p) => ({ ...p, q: e.target.value }))}
                placeholder="Tìm mã thẻ, người thực hiện, chi tiết..."
                className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
              />
            </div>

            <select
              aria-label="Lọc loại thao tác"
              value={auditDraft.action}
              onChange={(e) => applyAuditFilter({ ...auditDraft, action: e.target.value })}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            >
              <option value="ALL">Tất cả thao tác</option>
              {AUDIT_ACTION_OPTIONS.map((opt) => (
                <option key={opt.value} value={opt.value}>
                  {opt.label}
                </option>
              ))}
            </select>

            <select
              aria-label="Lọc vai trò thực hiện"
              value={auditDraft.role}
              onChange={(e) => applyAuditFilter({ ...auditDraft, role: e.target.value })}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            >
              <option value="ALL">Tất cả vai trò</option>
              <option value="ADMIN">Quản trị viên</option>
              <option value="STAFF">Nhân viên</option>
              <option value="CUSTOMER">Khách hàng</option>
            </select>

            <input
              type="date"
              aria-label="Nhật ký từ ngày"
              value={auditDraft.from}
              onChange={(e) => applyAuditFilter({ ...auditDraft, from: e.target.value })}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-2.5 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            />
            <span className="text-xs text-[#64748B]">→</span>
            <input
              type="date"
              aria-label="Nhật ký đến ngày"
              value={auditDraft.to}
              onChange={(e) => applyAuditFilter({ ...auditDraft, to: e.target.value })}
              className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-2.5 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            />

            <button
              type="submit"
              disabled={auditLoading}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-3.5 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-60"
            >
              {auditLoading && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              <span>Lọc</span>
            </button>
          </form>
        )}

        {auditLogs.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            {auditFilterActive
              ? "Không tìm thấy nhật ký nào khớp với bộ lọc hiện tại."
              : "Chưa có nhật ký thao tác nào."}
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[760px] text-left text-xs">
              <thead>
                <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
                  <th className="px-4 py-3">Thời gian</th>
                  <th className="px-4 py-3">Người thực hiện</th>
                  <th className="px-4 py-3">Thao tác</th>
                  <th className="px-4 py-3">Mã thẻ</th>
                  <th className="px-4 py-3">Chi tiết</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E2E8F0]">
                {auditLogs.map((log) => (
                  <tr
                    key={log.id}
                    className="transition hover:bg-[#F5F7F9]/60"
                  >
                    <td className="px-4 py-3 whitespace-nowrap text-[#475569]">
                      {formatDateTime(log.createdAt)}
                    </td>
                    <td className="px-4 py-3">
                      <p className="font-semibold text-[#0F172A]">
                        {log.actorName}
                      </p>
                      <p className="text-[10px] font-medium text-[#64748B]">
                        {formatActorRoleLabel(log.actorRole)}
                      </p>
                    </td>
                    <td className="px-4 py-3">
                      <span className="inline-flex rounded-full bg-[#F1F5F9] px-2.5 py-0.5 text-[11px] font-semibold text-[#0F172A]">
                        {formatActionLabel(log.action)}
                      </span>
                    </td>
                    <td className="px-4 py-3 font-mono text-[#475569]">
                      {log.cardUid || "—"}
                    </td>
                    <td className="px-4 py-3 text-[#475569]">{log.details}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
