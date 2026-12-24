"use client";

import React, { useEffect, useState } from "react";
import {
  AlertTriangle,
  CheckCircle2,
  Copy,
  Download,
  KeyRound,
  Loader2,
  RotateCcw,
  Search,
  ShieldCheck,
  Wallet,
  XCircle,
} from "lucide-react";
import { downloadCsv } from "@/lib/csvExport";
import { hasActiveFilter } from "@/lib/listFilters";
import type {
  AdminSecurityCenterData,
  AdminWalletAuditData,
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
}: SecurityAndWalletPanelProps) {
  const [draft, setDraft] = useState<WalletAuditFilterState>(walletFilter);
  const [copiedFp, setCopiedFp] = useState(false);

  useEffect(() => {
    setDraft(walletFilter);
  }, [walletFilter]);

  const issuer = securityData?.issuerKey;
  const sensitiveLogs = securityData?.recentSensitiveLogs ?? [];
  const summary = walletAudit?.summary;
  const txs = walletAudit?.transactions ?? [];
  const filterActive = hasActiveFilter({ ...walletFilter });

  function applyFilter(next: WalletAuditFilterState) {
    setDraft(next);
    onWalletFilterChange(next);
  }

  async function handleCopyFingerprint() {
    if (!issuer?.fingerprintSha256) return;
    try {
      await navigator.clipboard.writeText(issuer.fingerprintSha256);
      setCopiedFp(true);
      setTimeout(() => setCopiedFp(false), 1800);
    } catch {
      // ignore clipboard errors in non-HTTPS environments
    }
  }

  function handleExportWalletCsv() {
    downloadCsv(
      `xanhsm-giao-dich-vi-rsa-${new Date().toISOString().slice(0, 10)}.csv`,
      [
        "Thời gian",
        "Mã thẻ",
        "Khách hàng",
        "Trạm",
        "Loại GD",
        "TX Counter",
        "Số tiền (VND)",
        "Số dư trước",
        "Số dư sau",
        "Nonce (Hex)",
        "Xác thực RSA",
        "Trạng thái",
      ],
      txs.map((t) => [
        formatDateTime(t.txTimestamp),
        t.cardUid,
        t.customerName ?? "",
        t.stationName ?? "",
        formatTxType(t.txType).label,
        t.txCounter,
        t.amount,
        t.balanceBefore,
        t.balanceAfter,
        t.serverNonceHex,
        t.signatureVerified ? "Hợp lệ" : "Không hợp lệ",
        t.status ?? "COMPLETED",
      ])
    );
  }

  return (
    <div className="space-y-6">
      {/* Section 1: Issuer RSA-1024 Key & Sensitive Operations */}
      <section className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#E2E8F0] pb-4">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <ShieldCheck className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                Trung tâm Bảo mật — Khóa Issuer RSA-1024
              </h2>
              <p className="text-xs text-[#64748B]">
                Khóa công khai nạp trên EEPROM chip để xác thực lệnh quản trị (Mở khóa PIN, Đổi hạng, Nạp tiền 2 chiều). Private Key chỉ lưu mã hóa AES-256-GCM tại Server.
              </p>
            </div>
          </div>
        </div>

        {issuer ? (
          <div className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <div className="rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] p-3">
              <p className="text-[11px] font-medium text-[#64748B]">Định danh khóa</p>
              <p className="mt-1 font-mono text-xs font-bold text-[#0F172A]">
                {issuer.keyName}
              </p>
              <p className="mt-0.5 text-[11px] text-[#007F79]">
                {issuer.algorithm}-{issuer.keySizeBits} · {issuer.signatureAlgorithm}
              </p>
            </div>

            <div className="rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] p-3">
              <p className="text-[11px] font-medium text-[#64748B]">Bảo vệ Private Key</p>
              <p className="mt-1 text-xs font-bold text-[#059669]">
                {issuer.storageProtection}
              </p>
              <p className="mt-0.5 text-[11px] text-[#64748B]">
                Không lưu PUK / Private Key trên chip
              </p>
            </div>

            <div className="rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] p-3 sm:col-span-2">
              <div className="flex items-center justify-between gap-2">
                <p className="text-[11px] font-medium text-[#64748B]">
                  SHA-256 Fingerprint (Public Key)
                </p>
                <button
                  type="button"
                  onClick={() => void handleCopyFingerprint()}
                  className="inline-flex items-center gap-1 rounded-md border border-[#E2E8F0] bg-white px-2 py-0.5 text-[10px] font-semibold text-[#475569] hover:border-[#00B5AD] hover:text-[#007F79]"
                >
                  <Copy className="h-3 w-3" />
                  <span>{copiedFp ? "Đã sao chép" : "Sao chép"}</span>
                </button>
              </div>
              <p className="mt-1 break-all font-mono text-[11px] font-semibold text-[#0F172A]">
                {issuer.fingerprintSha256}
              </p>
            </div>
          </div>
        ) : (
          <p className="mt-4 text-xs text-[#64748B]">Đang tải thông tin khóa bảo mật...</p>
        )}

        {/* Recent Sensitive Logs */}
        <div className="mt-5">
          <h3 className="mb-2.5 flex items-center gap-1.5 text-xs font-bold text-[#0F172A]">
            <AlertTriangle className="h-3.5 w-3.5 text-[#D97706]" />
            <span>Thao tác nhạy cảm gần nhất ({sensitiveLogs.length})</span>
          </h3>
          {sensitiveLogs.length === 0 ? (
            <p className="rounded-xl border border-[#E2E8F0] bg-[#F8FAFC] px-4 py-3 text-xs text-[#64748B]">
              Chưa ghi nhận thao tác nhạy cảm nào (RESET_PUK, OVERWRITE_CARD, FORCE_CLOSE_VEHICLE, LOCK_CARD...).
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
                        <span className="inline-flex items-center gap-1 rounded-full bg-[#FFFBEB] px-2 py-0.5 font-mono text-[10px] font-semibold text-[#B45309]">
                          <KeyRound className="h-3 w-3" />
                          {log.action}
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

      {/* Section 2: Wallet & RSA Transaction Reconciliation */}
      <section className="overflow-hidden rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
        <div className="flex flex-wrap items-center justify-between gap-2.5 border-b border-[#E2E8F0] px-5 py-4">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Wallet className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                Đối soát Giao dịch Ví &amp; Chữ ký số RSA-1024 ({txs.length})
              </h2>
              <p className="text-xs text-[#64748B]">
                Kiểm chứng toàn bộ giao dịch nạp tiền, thanh toán cước và quy đổi Eco-Points có chữ ký RSA từ chip.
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
            <p className="text-[11px] text-[#64748B]">Chữ ký RSA hợp lệ</p>
            <p className="text-sm font-bold text-[#0F172A]">
              <span className="text-[#059669]">{summary?.verifiedCount ?? 0}</span> /{" "}
              {summary?.totalCount ?? 0}
              {(summary?.failedCount ?? 0) > 0 && (
                <span className="ml-1.5 text-xs text-[#DC2626]">
                  ({summary?.failedCount} lỗi)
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
              placeholder="Tìm mã thẻ, khách hàng, nonce..."
              className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
            />
          </div>

          <select
            aria-label="Lọc loại giao dịch ví"
            value={draft.txType}
            onChange={(e) => applyFilter({ ...draft, txType: e.target.value })}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          >
            <option value="ALL">Tất cả loại GD</option>
            <option value="TOPUP">Nạp tiền ví</option>
            <option value="PAY_RENTAL">Thanh toán cước</option>
            <option value="REDEEM_ECO">Đổi Eco-Points</option>
            <option value="ECO_REWARD">Thưởng Eco-Points (đổi pin)</option>
          </select>

          <select
            aria-label="Lọc trạng thái chữ ký RSA"
            value={draft.verified}
            onChange={(e) => applyFilter({ ...draft, verified: e.target.value })}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          >
            <option value="ALL">Tất cả chữ ký</option>
            <option value="true">RSA Hợp lệ</option>
            <option value="false">RSA Không hợp lệ</option>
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
            <table className="w-full min-w-[980px] text-left text-xs">
              <thead>
                <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
                  <th className="px-4 py-3">Thời gian</th>
                  <th className="px-4 py-3">Thẻ / Khách hàng</th>
                  <th className="px-4 py-3">Loại GD</th>
                  <th className="px-4 py-3 text-right">Số tiền</th>
                  <th className="px-4 py-3 text-right">Số dư sau GD</th>
                  <th className="px-4 py-3">Counter / Nonce</th>
                  <th className="px-4 py-3">Chữ ký RSA</th>
                  <th className="px-4 py-3">Trạng thái</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[#E2E8F0]">
                {txs.map((t) => {
                  const typeMeta = formatTxType(t.txType);
                  const statusMeta = formatTxStatus(t.status);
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
                        <div>TX #{t.txCounter}</div>
                        <div className="text-[10px] text-[#94A3B8]">
                          {t.serverNonceHex}
                        </div>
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
                            Không hợp lệ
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
