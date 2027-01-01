"use client";

import React, { useEffect, useState } from "react";
import {
  AlertTriangle,
  CheckCircle2,
  Download,
  KeyRound,
  Loader2,
  RotateCcw,
  Search,
  ShieldCheck,
  Wallet,
  XCircle,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import { downloadCsv } from "@/lib/csvExport";
import { hasActiveFilter } from "@/lib/listFilters";
import type {
  AdminSecurityCenterData,
  AdminWalletAuditData,
  AdminWalletAuditTx,
} from "@/types/kiosk";

export interface WalletAuditFilterState {
  q: string;
  txType: string;
  verified: string;
  from: string;
  to: string;
}

export const DEFAULT_WALLET_AUDIT_FILTER: WalletAuditFilterState = {
  q: "",
  txType: "ALL",
  verified: "ALL",
  from: "",
  to: "",
};

export interface SecurityAndWalletPanelProps {
  securityData: AdminSecurityCenterData | null;
  walletAudit: AdminWalletAuditData | null;
  walletLoading?: boolean;
  walletFilter: WalletAuditFilterState;
  onWalletFilterChange: (next: WalletAuditFilterState) => void;
  onResolveReconciliation?: (
    txId: number,
    note: string,
    unlockCard: boolean
  ) => Promise<void>;
}

function formatVnd(amount: number | null | undefined): string {
  return `${(amount ?? 0).toLocaleString("vi-VN")} đ`;
}

/** ECO_REWARD (đổi pin): amount / balanceAfter là Eco-Points, không phải VND. */
function formatPoints(points: number | null | undefined): string {
  return `${(points ?? 0).toLocaleString("vi-VN")} điểm`;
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

function formatSensitiveAction(action: string): string {
  switch (action) {
    case "RESET_PUK":
      return "Cấp lại mã PUK";
    case "OVERWRITE_CARD":
      return "Ghi đè / Cấp lại thẻ";
    case "FORCE_CLOSE_VEHICLE":
      return "Đóng cưỡng chế chuyến";
    case "RESET_STAFF_PASSWORD":
      return "Đặt lại mật khẩu nhân sự";
    case "LOCK_CARD":
      return "Khóa thẻ";
    case "DELETE_CARD":
      return "Thu hồi / Xóa thẻ";
    case "UPDATE_STAFF_STATUS":
      return "Khóa / Mở tài khoản nhân sự";
    case "RECONCILIATION_REQUIRED":
      return "Cảnh báo cần đối soát";
    case "RECONCILIATION_RESOLVED":
      return "Đã chốt đối soát";
    default:
      return action;
  }
}

function formatTxType(txType: string): { label: string; cls: string } {
  switch ((txType || "").toUpperCase()) {
    case "TOPUP":
      return { label: "Nạp tiền ví", cls: "bg-[#ECFDF5] text-[#059669]" };
    case "PAY_RENTAL":
      return { label: "Thanh toán cước", cls: "bg-[#EFF6FF] text-[#1D4ED8]" };
    case "REDEEM_ECO":
      return { label: "Đổi Eco-Points", cls: "bg-[#FFFBEB] text-[#B45309]" };
    case "ECO_REWARD":
      return { label: "Thưởng Eco-Points (đổi pin)", cls: "bg-[#F0FDF4] text-[#15803D]" };
    default:
      return { label: txType, cls: "bg-[#F1F5F9] text-[#475569]" };
  }
}

function formatTxStatus(status: string | null | undefined): {
  label: string;
  cls: string;
} {
  const normalized = (status || "COMPLETED").toUpperCase();
  switch (normalized) {
    case "COMPLETED":
      return { label: "Hoàn tất", cls: "bg-[#ECFDF5] text-[#059669]" };
    case "PENDING_RECONCILIATION":
      return {
        label: "Chờ đối soát (thẻ đã khóa)",
        cls: "bg-[#FFFBEB] text-[#B45309]",
      };
    case "RESOLVED":
      return {
        label: "Đã đối soát",
        cls: "bg-[#E6F8F7] text-[#007F79]",
      };
    default:
      return { label: normalized, cls: "bg-[#F1F5F9] text-[#475569]" };
  }
}

export function SecurityAndWalletPanel({
  securityData,
  walletAudit,
  walletLoading = false,
  walletFilter,
  onWalletFilterChange,
  onResolveReconciliation,
}: SecurityAndWalletPanelProps) {
  const [draft, setDraft] = useState<WalletAuditFilterState>(walletFilter);
  const [pendingTx, setPendingTx] = useState<AdminWalletAuditTx | null>(null);
  const [resolveNote, setResolveNote] = useState("");
  const [resolveUnlockCard, setResolveUnlockCard] = useState(false);
  const [resolveError, setResolveError] = useState<string | null>(null);
  const [resolving, setResolving] = useState(false);

  useEffect(() => {
    setDraft(walletFilter);
  }, [walletFilter]);

  function openResolveModal(tx: AdminWalletAuditTx) {
    setPendingTx(tx);
    setResolveNote("");
    // An toàn mặc định: chỉ tick sẵn mở khóa thẻ nếu chữ ký RSA hợp lệ; chữ ký cảnh báo mặc định giữ khóa
    setResolveUnlockCard(tx.signatureVerified);
    setResolveError(null);
  }

  async function handleSubmitResolve(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!pendingTx || !onResolveReconciliation) return;
    const trimmed = resolveNote.trim();
    if (trimmed.length < 3) {
      setResolveError("Vui lòng nhập ghi chú kết quả đối soát (tối thiểu 3 ký tự).");
      return;
    }
    setResolveError(null);
    setResolving(true);
    try {
      await onResolveReconciliation(pendingTx.id, trimmed, resolveUnlockCard);
      setPendingTx(null);
      setResolveNote("");
    } catch (err) {
      setResolveError(
        err instanceof ApiError
          ? err.message
          : "Không thể chốt đối soát giao dịch này. Vui lòng thử lại."
      );
    } finally {
      setResolving(false);
    }
  }

  const sensitiveLogs = securityData?.recentSensitiveLogs ?? [];
  const summary = walletAudit?.summary;
  const txs = walletAudit?.transactions ?? [];
  const filterActive = hasActiveFilter({ ...walletFilter });

  function applyFilter(next: WalletAuditFilterState) {
    setDraft(next);
    onWalletFilterChange(next);
  }

  function handleExportWalletCsv() {
    downloadCsv(
      `xanhsm-giao-dich-vi-${new Date().toISOString().slice(0, 10)}.csv`,
      [
        "Thời gian",
        "Mã thẻ",
        "Khách hàng",
        "Trạm",
        "Loại giao dịch",
        "Mã giao dịch",
        "Số tiền (VND)",
        "Số dư trước",
        "Số dư sau",
        "Trạng thái xác thực",
        "Trạng thái",
      ],
      txs.map((t) => [
        formatDateTime(t.txTimestamp),
        t.cardUid,
        t.customerName ?? "",
        t.stationName ?? "",
        formatTxType(t.txType).label,
        `#${t.txCounter}`,
        t.amount,
        t.balanceBefore,
        t.balanceAfter,
        t.signatureVerified ? "Hợp lệ" : "Cảnh báo",
        t.status ?? "COMPLETED",
      ])
    );
  }

  return (
    <div className="space-y-6">
      {/* Section 1: Sensitive Security Operations */}
      <section className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#E2E8F0] pb-4">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <ShieldCheck className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                Giám sát thao tác nhạy cảm ({sensitiveLogs.length})
              </h2>
              <p className="text-xs text-[#64748B]">
                Theo dõi các thao tác quan trọng như cấp lại PUK, khóa/thu hồi thẻ, đóng cưỡng chế chuyến đi và đặt lại mật khẩu nhân sự.
              </p>
            </div>
          </div>
        </div>

        <div className="mt-4">
          {sensitiveLogs.length === 0 ? (
            <p className="flex items-center gap-2 rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] px-4 py-3 text-xs text-[#64748B]">
              <AlertTriangle className="h-3.5 w-3.5 text-[#D97706]" />
              <span>Chưa ghi nhận thao tác nhạy cảm nào.</span>
            </p>
          ) : (
            <div className="overflow-x-auto rounded-xl border border-[#E2E8F0]">
              <table className="w-full min-w-[680px] text-left text-xs">
                <thead>
                  <tr className="border-b border-[#E2E8F0] bg-[#F8FAFC] text-[11px] font-semibold uppercase text-[#64748B]">
                    <th className="px-3 py-2">Thời gian</th>
                    <th className="px-3 py-2">Người thực hiện</th>
                    <th className="px-3 py-2">Thao tác</th>
                    <th className="px-3 py-2">Mã thẻ</th>
                    <th className="px-3 py-2">Chi tiết</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[#E2E8F0]">
                  {sensitiveLogs.slice(0, 10).map((log) => (
                    <tr key={log.id} className="hover:bg-[#F8FAFC]">
                      <td className="px-3 py-2 whitespace-nowrap text-[#475569]">
                        {formatDateTime(log.createdAt)}
                      </td>
                      <td className="px-3 py-2 font-semibold text-[#0F172A]">
                        {log.actorName}
                      </td>
                      <td className="px-3 py-2">
                        <span className="inline-flex items-center gap-1 rounded-full bg-[#FFFBEB] px-2.5 py-0.5 text-[11px] font-semibold text-[#B45309]">
                          <KeyRound className="h-3 w-3" />
                          {formatSensitiveAction(log.action)}
                        </span>
                      </td>
                      <td className="px-3 py-2 font-mono text-[#475569]">
                        {log.cardUid || "—"}
                      </td>
                      <td className="px-3 py-2 text-[#475569]">{log.details}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      </section>

      {/* Section 2: Wallet Transaction Reconciliation */}
      <section className="overflow-hidden rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-2.5 border-b border-[#E2E8F0] px-5 py-4">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Wallet className="h-4 w-4" />
            </span>
            <div>
              <div className="flex flex-wrap items-center gap-2">
                <h2 className="text-sm font-bold text-[#0F172A]">
                  Đối soát giao dịch ví ({txs.length})
                </h2>
                {(summary?.pendingCount ?? 0) > 0 && (
                  <span className="inline-flex items-center gap-1 rounded-full bg-[#FFFBEB] px-2.5 py-0.5 text-[11px] font-semibold text-[#B45309] ring-1 ring-[#F59E0B]/30">
                    <AlertTriangle className="h-3 w-3" />
                    {summary?.pendingCount} chờ đối soát
                  </span>
                )}
              </div>
              <p className="text-xs text-[#64748B]">
                Theo dõi toàn bộ giao dịch nạp tiền, thanh toán cước và quy đổi điểm thưởng trong hệ thống.
              </p>
            </div>
          </div>

          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={txs.length === 0}
              onClick={handleExportWalletCsv}
              className="inline-flex h-8 items-center gap-1.5 rounded-lg border border-[#00B5AD]/40 bg-[#E6F8F7] px-3 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-50"
            >
              <Download className="h-3.5 w-3.5" />
              <span>Xuất CSV</span>
            </button>
            {filterActive && (
              <button
                type="button"
                disabled={walletLoading}
                onClick={() => applyFilter(DEFAULT_WALLET_AUDIT_FILTER)}
                className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79]"
              >
                <RotateCcw className="h-3.5 w-3.5" />
                <span>Xóa bộ lọc</span>
              </button>
            )}
          </div>
        </div>

        {/* Summary strip */}
        <div className="grid grid-cols-2 gap-3 border-b border-[#E2E8F0] bg-[#F8FAFC]/70 px-5 py-3 sm:grid-cols-4">
          <div>
            <p className="text-[11px] text-[#64748B]">Tổng nạp ví</p>
            <p className="text-sm font-bold text-[#059669]">
              {formatVnd(summary?.totalTopup)}
            </p>
          </div>
          <div>
            <p className="text-[11px] text-[#64748B]">Tổng thanh toán cước</p>
            <p className="text-sm font-bold text-[#1D4ED8]">
              {formatVnd(summary?.totalPaid)}
            </p>
          </div>
          <div>
            <p className="text-[11px] text-[#64748B]">Quy đổi Eco-Points</p>
            <p className="text-sm font-bold text-[#B45309]">
              {formatVnd(summary?.totalRedeem)}
            </p>
          </div>
          <div>
            <p className="text-[11px] text-[#64748B]">Giao dịch hợp lệ</p>
            <p className="text-sm font-bold text-[#0F172A]">
              <span className="text-[#059669]">{summary?.verifiedCount ?? 0}</span> /{" "}
              {summary?.totalCount ?? 0}
              {(summary?.failedCount ?? 0) > 0 && (
                <span className="ml-1.5 text-xs text-[#DC2626]">
                  ({summary?.failedCount} cảnh báo)
                </span>
              )}
            </p>
          </div>
        </div>

        {/* Filter bar */}
        <form
          onSubmit={(e) => {
            e.preventDefault();
            applyFilter(draft);
          }}
          className="flex flex-wrap items-center gap-2 border-b border-[#E2E8F0] bg-[#F8FAFC] px-5 py-3"
        >
          <div className="relative min-w-[200px] flex-1 sm:max-w-xs">
            <Search className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
            <input
              type="text"
              value={draft.q}
              onChange={(e) => setDraft((p) => ({ ...p, q: e.target.value }))}
              placeholder="Tìm mã thẻ, khách hàng..."
              className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
            />
          </div>

          <select
            aria-label="Lọc loại giao dịch ví"
            value={draft.txType}
            onChange={(e) => applyFilter({ ...draft, txType: e.target.value })}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          >
            <option value="ALL">Tất cả loại giao dịch</option>
            <option value="TOPUP">Nạp tiền ví</option>
            <option value="PAY_RENTAL">Thanh toán cước</option>
            <option value="REDEEM_ECO">Đổi Eco-Points</option>
            <option value="ECO_REWARD">Thưởng Eco-Points (đổi pin)</option>
          </select>

          <select
            aria-label="Lọc trạng thái xác thực"
            value={draft.verified}
            onChange={(e) => applyFilter({ ...draft, verified: e.target.value })}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          >
            <option value="ALL">Tất cả trạng thái</option>
            <option value="true">Hợp lệ</option>
            <option value="false">Cảnh báo</option>
          </select>

          <input
            type="date"
            aria-label="Giao dịch từ ngày"
            value={draft.from}
            onChange={(e) => applyFilter({ ...draft, from: e.target.value })}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-2.5 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          />
          <span className="text-xs text-[#64748B]">→</span>
          <input
            type="date"
            aria-label="Giao dịch đến ngày"
            value={draft.to}
            onChange={(e) => applyFilter({ ...draft, to: e.target.value })}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-2.5 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          />

          <button
            type="submit"
            disabled={walletLoading}
            className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-3.5 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-60"
          >
            {walletLoading && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
            <span>Lọc</span>
          </button>
        </form>

        {txs.length === 0 ? (
          <div className="px-6 py-10 text-center text-sm text-[#64748B]">
            {filterActive
              ? "Không tìm thấy giao dịch ví nào khớp với bộ lọc hiện tại."
              : "Chưa có giao dịch ví điện tử nào được ghi nhận."}
          </div>
        ) : (
          <div className="overflow-x-auto">
            <table className="w-full min-w-[920px] text-left text-xs">
              <thead>
                <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
                  <th className="px-4 py-3">Thời gian</th>
                  <th className="px-4 py-3">Thẻ / Khách hàng</th>
                  <th className="px-4 py-3">Loại giao dịch</th>
                  <th className="px-4 py-3 text-right">Số tiền</th>
                  <th className="px-4 py-3 text-right">Số dư sau GD</th>
                  <th className="px-4 py-3">Mã giao dịch</th>
                  <th className="px-4 py-3">Xác thực</th>
                  <th className="px-4 py-3">Trạng thái</th>
                  {onResolveReconciliation && (
                    <th className="px-4 py-3 text-right">Xử lý</th>
                  )}
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E2E8F0]">
                {txs.map((t) => {
                  const typeMeta = formatTxType(t.txType);
                  const statusMeta = formatTxStatus(t.status);
                  const isPending =
                    (t.status || "").toUpperCase() === "PENDING_RECONCILIATION";
                  return (
                    <tr key={t.id} className="hover:bg-[#F8FAFC]">
                      <td className="px-4 py-3 whitespace-nowrap text-[#475569]">
                        {formatDateTime(t.txTimestamp)}
                      </td>
                      <td className="px-4 py-3">
                        <p className="font-mono font-semibold text-[#0F172A]">
                          {t.cardUid}
                        </p>
                        <p className="text-[11px] text-[#64748B]">
                          {t.customerName || "Khách hàng"}
                          {t.stationName ? ` · ${t.stationName}` : ""}
                        </p>
                      </td>
                      <td className="px-4 py-3">
                        <span
                          className={`inline-flex rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${typeMeta.cls}`}
                        >
                          {typeMeta.label}
                        </span>
                      </td>
                      <td className="px-4 py-3 text-right font-bold text-[#0F172A]">
                        {t.txType === "PAY_RENTAL" ? "-" : "+"}
                        {t.txType === "ECO_REWARD" ? formatPoints(t.amount) : formatVnd(t.amount)}
                      </td>
                      <td className="px-4 py-3 text-right font-semibold text-[#475569]">
                        {t.txType === "ECO_REWARD" ? formatPoints(t.balanceAfter) : formatVnd(t.balanceAfter)}
                      </td>
                      <td className="px-4 py-3 font-mono text-[11px] text-[#475569]">
                        #{t.txCounter}
                      </td>
                      <td className="px-4 py-3">
                        {t.signatureVerified ? (
                          <span className="inline-flex items-center gap-1 rounded-full bg-[#ECFDF5] px-2.5 py-0.5 text-[11px] font-semibold text-[#059669]">
                            <CheckCircle2 className="h-3.5 w-3.5" />
                            Hợp lệ
                          </span>
                        ) : (
                          <span className="inline-flex items-center gap-1 rounded-full bg-[#FEF2F2] px-2.5 py-0.5 text-[11px] font-semibold text-[#DC2626]">
                            <XCircle className="h-3.5 w-3.5" />
                            Cảnh báo
                          </span>
                        )}
                      </td>
                      <td className="px-4 py-3">
                        <span
                          className={`inline-flex whitespace-nowrap rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${statusMeta.cls}`}
                        >
                          {statusMeta.label}
                        </span>
                      </td>
                      {onResolveReconciliation && (
                        <td className="px-4 py-3 text-right whitespace-nowrap">
                          {isPending ? (
                            <button
                              type="button"
                              onClick={() => openResolveModal(t)}
                              className="inline-flex items-center gap-1 rounded-lg border border-[#F59E0B]/40 bg-[#FFFBEB] px-2.5 py-1 text-[11px] font-semibold text-[#B45309] transition hover:bg-[#FEF3C7]"
                            >
                              <ShieldCheck className="h-3.5 w-3.5" />
                              <span>Chốt đối soát</span>
                            </button>
                          ) : (
                            <span className="text-[11px] text-[#94A3B8]">—</span>
                          )}
                        </td>
                      )}
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {pendingTx && onResolveReconciliation && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-[#0F172A]/45 p-4"
          role="dialog"
          aria-modal="true"
          aria-labelledby="resolve-reconciliation-title"
        >
          <div className="w-full max-w-lg rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xl">
            <div className="flex items-start justify-between gap-3">
              <div>
                <h3
                  id="resolve-reconciliation-title"
                  className="text-base font-bold text-[#0F172A]"
                >
                  Chốt đối soát giao dịch #{pendingTx.txCounter}
                </h3>
                <p className="mt-1 text-xs text-[#64748B]">
                  Thẻ <span className="font-mono font-semibold text-[#0F172A]">{pendingTx.cardUid}</span>
                  {" · "}
                  {formatTxType(pendingTx.txType).label}
                  {" · "}
                  {pendingTx.txType === "ECO_REWARD"
                    ? formatPoints(pendingTx.amount)
                    : formatVnd(pendingTx.amount)}
                </p>
              </div>
              <button
                type="button"
                disabled={resolving}
                onClick={() => setPendingTx(null)}
                className="rounded-lg px-2 py-1 text-xs font-semibold text-[#64748B] hover:bg-[#F1F5F9] hover:text-[#0F172A]"
              >
                Đóng
              </button>
            </div>

            {!pendingTx.signatureVerified && (
              <div className="mt-4 flex items-start gap-2 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-2.5 text-xs text-[#991B1B]">
                <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
                <span>
                  Biên lai này có trạng thái <strong>Cảnh báo xác thực RSA</strong>. Hãy kiểm tra nhật ký trên chip vật lý trước khi quyết định có mở khóa lại thẻ hay không.
                </span>
              </div>
            )}

            <form onSubmit={handleSubmitResolve} className="mt-4 space-y-4">
              {resolveError && (
                <p
                  role="alert"
                  className="rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-2 text-xs font-medium text-[#991B1B]"
                >
                  {resolveError}
                </p>
              )}

              <div>
                <label
                  htmlFor="resolve-reconciliation-note"
                  className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
                >
                  Ghi chú kết quả đối soát <span className="text-[#EF4444]">*</span>
                </label>
                <textarea
                  id="resolve-reconciliation-note"
                  rows={3}
                  maxLength={300}
                  value={resolveNote}
                  disabled={resolving}
                  onChange={(e) => {
                    setResolveNote(e.target.value);
                    setResolveError(null);
                  }}
                  placeholder="Ví dụ: Đã kiểm tra log EEPROM trên thẻ và phiếu thu tại quầy, khớp số dư thực tế."
                  className="w-full rounded-xl border border-[#E2E8F0] bg-white px-3 py-2 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none disabled:opacity-60"
                />
              </div>

              <label className="flex cursor-pointer items-start gap-2.5 rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] px-3.5 py-2.5 text-xs text-[#0F172A]">
                <input
                  type="checkbox"
                  checked={resolveUnlockCard}
                  disabled={resolving}
                  onChange={(e) => setResolveUnlockCard(e.target.checked)}
                  className="mt-0.5 h-4 w-4 rounded border-[#CBD5E1] accent-[#00B5AD]"
                />
                <span>
                  <strong className="block font-semibold">
                    Mở khóa lại thẻ sau khi chốt đối soát
                  </strong>
                  <span className="text-[11px] text-[#64748B]">
                    Thẻ chỉ được mở khóa nếu không còn giao dịch chờ đối soát nào khác. Bỏ chọn nếu cần giữ khóa để điều tra/thu hồi.
                  </span>
                </span>
              </label>

              <div className="flex items-center justify-end gap-2 pt-1">
                <button
                  type="button"
                  disabled={resolving}
                  onClick={() => setPendingTx(null)}
                  className="inline-flex h-9 items-center rounded-xl border border-[#E2E8F0] bg-white px-4 text-xs font-semibold text-[#475569] hover:bg-[#F8FAFC] disabled:opacity-60"
                >
                  Hủy
                </button>
                <button
                  type="submit"
                  disabled={resolving}
                  className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white hover:bg-[#009B94] disabled:opacity-60"
                >
                  {resolving && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                  <span>Xác nhận chốt đối soát</span>
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
