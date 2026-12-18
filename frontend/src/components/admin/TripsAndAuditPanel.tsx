"use client";

import React from "react";
import {
  Activity,
  Banknote,
  ChevronLeft,
  ChevronRight,
  CreditCard,
  History,
  Route,
} from "lucide-react";
import type { AuditLogItem, TripsReport } from "@/types/kiosk";

export interface TripsAndAuditPanelProps {
  tripsReport: TripsReport | null;
  auditLogs: AuditLogItem[];
  tripsLoading?: boolean;
  onTripsPageChange?: (page: number) => void;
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
    case "UNBLOCK_PIN":
      return "Mở khóa PIN";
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
    case "RENT":
      return "Nhận xe điện";
    case "RETURN":
      return "Trả xe điện";
    case "CREATE_STATION":
      return "Thêm trạm mới";
    case "UPDATE_STATION":
      return "Cập nhật trạm";
    case "CREATE_STAFF":
      return "Tạo nhân sự";
    case "UPDATE_STAFF_STATUS":
      return "Cập nhật nhân sự";
    case "CREATE_VEHICLE":
      return "Thêm xe mới";
    case "UPDATE_VEHICLE":
      return "Cập nhật xe";
    case "FORCE_CLOSE_VEHICLE":
      return "Đóng cưỡng chế chuyến";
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
  onTripsPageChange,
}: TripsAndAuditPanelProps) {
  const summary = tripsReport?.summary;
  const trips = tripsReport?.trips ?? [];
  const pagination = tripsReport?.pagination;
  const currentPage = pagination?.page ?? 0;
  const totalPages = pagination?.totalPages ?? 1;
  const totalTripsCount = pagination?.totalElements ?? summary?.totalTrips ?? trips.length;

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
        <div className="flex items-center gap-2.5 border-b border-[#E2E8F0] px-5 py-4">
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

        {trips.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            Chưa có chuyến đi nào được ghi nhận.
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
        <div className="flex items-center gap-2.5 border-b border-[#E2E8F0] px-5 py-4">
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

        {auditLogs.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            Chưa có nhật ký thao tác nào.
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
    </div>
  );
}
