"use client";

import React, { useEffect, useState } from "react";
import {
  AlertCircle,
  Award,
  Eye,
  EyeOff,
  KeyRound,
  Loader2,
  RefreshCcw,
  ShieldAlert,
  ShieldCheck,
  Sparkles,
  Unlock,
  UserCheck,
  Wallet,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import { generateSecurePuk } from "@/lib/puk";
import {
  validateDob,
  validateFullName,
  validateIdNumber,
  validatePuk,
} from "@/lib/validation";
import type {
  CardStatus,
  IssuedCardRecord,
  WalletTransactionItem,
} from "@/types/kiosk";

export interface OverwriteCardPayload {
  oldPuk: string;
  customerId?: string;
  fullName: string;
  dob: string;
  idNumber: string;
  tier: number;
  puk: string;
}

export interface CardSupportPanelProps {
  card: CardStatus;
  currentCardRecord: IssuedCardRecord | null;
  stationName?: string | null;
  prefilledPuk?: string;
  prefillVersion?: number;
  busy?: boolean;
  onUnblockPin: (puk: string) => Promise<void>;
  onUpdateTier: (tier: number, puk: string) => Promise<void>;
  onTopUpWallet?: (amount: number, puk: string) => Promise<WalletTransactionItem | void>;
  onOverwriteCard?: (payload: OverwriteCardPayload) => Promise<void>;
}

export function CardSupportPanel({
  card,
  currentCardRecord,
  stationName,
  prefilledPuk,
  prefillVersion = 0,
  busy = false,
  onUnblockPin,
  onUpdateTier,
  onTopUpWallet,
  onOverwriteCard,
}: CardSupportPanelProps) {
  const [showBannerPuk, setShowBannerPuk] = useState(false);
  const [unblockPuk, setUnblockPuk] = useState("");
  const [unblockError, setUnblockError] = useState<string | null>(null);
  const [unblocking, setUnblocking] = useState(false);

  const [newTier, setNewTier] = useState<number>(card.tier);
  const [tierPuk, setTierPuk] = useState("");
  const [tierError, setTierError] = useState<string | null>(null);
  const [updatingTier, setUpdatingTier] = useState(false);

  const [topUpAmount, setTopUpAmount] = useState<string>("50000");
  const [topUpPuk, setTopUpPuk] = useState("");
  const [topUpError, setTopUpError] = useState<string | null>(null);
  const [toppingUp, setToppingUp] = useState(false);
  const [lastTopUpTx, setLastTopUpTx] = useState<WalletTransactionItem | null>(null);

  const [showOverwriteForm, setShowOverwriteForm] = useState(false);
  const [ovFullName, setOvFullName] = useState("");
  const [ovDob, setOvDob] = useState("");
  const [ovIdNumber, setOvIdNumber] = useState("");
  const [ovTier, setOvTier] = useState<number>(0);
  const [ovNewPuk, setOvNewPuk] = useState("");
  const [ovOldPuk, setOvOldPuk] = useState("");
  const [ovFieldErrors, setOvFieldErrors] = useState<Record<string, string>>({});
  const [ovFormError, setOvFormError] = useState<string | null>(null);
  const [overwriting, setOverwriting] = useState(false);

  useEffect(() => {
    setNewTier(card.tier);
  }, [card.cardUid, card.tier]);

  useEffect(() => {
    if (prefilledPuk) {
      setUnblockPuk(prefilledPuk);
      setTierPuk(prefilledPuk);
      setTopUpPuk(prefilledPuk);
      setOvOldPuk(prefilledPuk);
      setUnblockError(null);
      setTierError(null);
      setTopUpError(null);
    }
  }, [prefilledPuk, prefillVersion]);

  function handleQuickFillPuk() {
    if (!currentCardRecord?.puk) return;
    setUnblockPuk(currentCardRecord.puk);
    setTierPuk(currentCardRecord.puk);
    setTopUpPuk(currentCardRecord.puk);
    setOvOldPuk(currentCardRecord.puk);
    setUnblockError(null);
    setTierError(null);
    setTopUpError(null);
  }

  async function handleTopUpSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!onTopUpWallet) return;
    setTopUpError(null);
    const parsedAmount = Number(topUpAmount.replace(/[^\d]/g, ""));
    if (!Number.isFinite(parsedAmount) || parsedAmount < 1000 || parsedAmount % 1000 !== 0) {
      setTopUpError("Số tiền nạp phải từ 1.000₫ trở lên và là bội số của 1.000₫.");
      return;
    }
    const resolvedPuk = (topUpPuk || currentCardRecord?.puk || "").trim();
    if (resolvedPuk) {
      const pukErr = validatePuk(resolvedPuk);
      if (pukErr) {
        setTopUpError(pukErr);
        return;
      }
    }
    setToppingUp(true);
    try {
      const tx = await onTopUpWallet(parsedAmount, resolvedPuk);
      if (tx) setLastTopUpTx(tx);
    } catch (e) {
      setTopUpError(
        e instanceof ApiError ? e.message : "Không thể nạp tiền vào ví thẻ."
      );
    } finally {
      setToppingUp(false);
    }
  }

  async function handleOverwriteSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!onOverwriteCard) return;
    setOvFormError(null);

    const errors: Record<string, string> = {};
    const nameErr = validateFullName(ovFullName);
    if (nameErr) errors.fullName = nameErr;
    const dobErr = validateDob(ovDob);
    if (dobErr) errors.dob = dobErr;
    const idErr = validateIdNumber(ovIdNumber);
    if (idErr) errors.idNumber = idErr;
    const newPukErr = validatePuk(ovNewPuk);
    if (newPukErr) errors.puk = newPukErr;

    const resolvedOldPuk = (ovOldPuk || currentCardRecord?.puk || "").trim();
    const oldPukErr = validatePuk(resolvedOldPuk);
    if (oldPukErr) errors.oldPuk = oldPukErr;

    if (Object.keys(errors).length > 0) {
      setOvFieldErrors(errors);
      return;
    }

    setOvFieldErrors({});
    setOverwriting(true);
    try {
      await onOverwriteCard({
        oldPuk: resolvedOldPuk,
        fullName: ovFullName.trim(),
        dob: ovDob.trim(),
        idNumber: ovIdNumber.trim(),
        tier: ovTier,
        puk: ovNewPuk.trim(),
      });
      setOvFullName("");
      setOvDob("");
      setOvIdNumber("");
      setOvTier(0);
      setOvNewPuk("");
      setOvOldPuk("");
      setShowOverwriteForm(false);
    } catch (e) {
      if (e instanceof ApiError) {
        if (e.fieldErrors) setOvFieldErrors(e.fieldErrors);
        setOvFormError(e.message);
      } else {
        setOvFormError("Không thể ghi đè thẻ. Vui lòng thử lại.");
      }
    } finally {
      setOverwriting(false);
    }
  }

  async function handleUnblockSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const err = validatePuk(unblockPuk);
    if (err) {
      setUnblockError(err);
      return;
    }

    setUnblockError(null);
    setUnblocking(true);
    try {
      await onUnblockPin(unblockPuk.trim());
    } catch (e) {
      setUnblockError(
        e instanceof ApiError
          ? e.message
          : "Không thể mở khóa thẻ. Vui lòng thử lại."
      );
    } finally {
      setUnblocking(false);
    }
  }

  async function handleTierSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const err = validatePuk(tierPuk);
    if (err) {
      setTierError(err);
      return;
    }

    setTierError(null);
    setUpdatingTier(true);
    try {
      await onUpdateTier(newTier, tierPuk.trim());
    } catch (e) {
      setTierError(
        e instanceof ApiError
          ? e.message
          : "Không thể cập nhật gói thành viên. Vui lòng thử lại."
      );
    } finally {
      setUpdatingTier(false);
    }
  }

  const unblockDisabled = busy || unblocking || !card.hasPin || card.pukLocked;
  const tierDisabled = busy || updatingTier || card.pukLocked;

  return (
    <section className="space-y-4">
      {currentCardRecord && (
        <div className="flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-[#00B5AD]/30 bg-[#E6F8F7] px-5 py-4">
          <div className="flex items-center gap-3.5">
            <span className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-white text-[#00B5AD] shadow-2xs">
              <UserCheck className="h-5 w-5" />
            </span>
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-2">
                <p className="text-sm font-bold text-[#0F172A]">
                  {currentCardRecord.fullName}
                </p>
                <span className="rounded-full bg-white px-2.5 py-0.5 text-[11px] font-semibold text-[#007F79]">
                  {currentCardRecord.customerId}
                </span>
                <span className="rounded-full bg-[#00B5AD] px-2.5 py-0.5 text-[11px] font-semibold text-white">
                  {currentCardRecord.tierName}
                </span>
                {currentCardRecord.hasPublicKey && (
                  <span className="inline-flex items-center gap-1 rounded-full bg-white px-2.5 py-0.5 text-[11px] font-semibold text-[#059669]">
                    <ShieldCheck className="h-3 w-3" />
                    RSA-1024 · AES-128
                  </span>
                )}
              </div>
              <p className="mt-1 flex flex-wrap items-center gap-1.5 text-xs text-[#475569]">
                <span>
                  Mã thẻ:{" "}
                  <span className="font-mono font-semibold text-[#0F172A]">
                    {currentCardRecord.cardUid}
                  </span>
                </span>
                <span>·</span>
                <span className="inline-flex items-center gap-1">
                  Mã mở khóa (PUK):{" "}
                  <span className="font-mono font-semibold text-[#007F79]">
                    {showBannerPuk ? currentCardRecord.puk : "••••••••"}
                  </span>
                  <button
                    type="button"
                    aria-label={showBannerPuk ? "Ẩn mã PUK" : "Hiện mã PUK"}
                    onClick={() => setShowBannerPuk((v) => !v)}
                    className="rounded p-0.5 text-[#64748B] hover:text-[#007F79]"
                  >
                    {showBannerPuk ? (
                      <EyeOff className="h-3.5 w-3.5" />
                    ) : (
                      <Eye className="h-3.5 w-3.5" />
                    )}
                  </button>
                </span>
              </p>
            </div>
          </div>

          <button
            type="button"
            disabled={busy || !currentCardRecord.puk}
            onClick={handleQuickFillPuk}
            className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-60"
          >
            <KeyRound className="h-3.5 w-3.5" />
            <span>Điền nhanh mã PUK</span>
          </button>
        </div>
      )}

      {card.pukLocked && (
        <div className="flex items-start gap-2.5 rounded-2xl border border-[#EF4444]/30 bg-[#FEF2F2] px-4 py-3 text-xs font-medium text-[#991B1B]">
          <ShieldAlert className="mt-0.5 h-4 w-4 shrink-0" />
          <span>
            Thẻ này đã hết lượt nhập mã mở khóa (PUK) và bị khóa vĩnh viễn. Vui lòng phát hành thẻ mới cho khách hàng.
          </span>
        </div>
      )}

      <div className="grid grid-cols-1 gap-5 lg:grid-cols-2">
        {/* Card 1: Unblock PIN */}
        <div className="rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xs">
          <div className="flex items-center gap-3">
            <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#FFFBEB] text-[#F59E0B]">
              <Unlock className="h-5 w-5" />
            </span>
            <div>
              <h3 className="text-sm font-bold text-[#0F172A]">
                Mở khóa thẻ (PUK)
              </h3>
              <p className="text-xs text-[#64748B]">
                Mở khóa và đặt lại trạng thái PIN để khách hàng tạo mã PIN mới tại trạm.
              </p>
            </div>
          </div>

          <div className="mt-4 rounded-xl bg-[#F5F7F9] px-3.5 py-2.5 text-xs text-[#475569]">
            Trạng thái PIN hiện tại:{" "}
            <strong
              className={
                card.pinLocked
                  ? "text-[#EF4444]"
                  : !card.hasPin
                    ? "text-[#F59E0B]"
                    : "text-[#10B981]"
              }
            >
              {card.pinLocked
                ? "Đang bị khóa (nhập sai quá số lần quy định)"
                : !card.hasPin
                  ? "Chưa thiết lập mã PIN"
                  : `Đang hoạt động (còn ${card.pinTries} lượt thử)`}
            </strong>
          </div>

          <form onSubmit={handleUnblockSubmit} noValidate className="mt-4 space-y-3">
            <div>
              <label
                htmlFor="support-unblock-puk"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Mã mở khóa (PUK)
              </label>
              <input
                id="support-unblock-puk"
                type="password"
                inputMode="numeric"
                maxLength={8}
                value={unblockPuk}
                disabled={busy || unblocking || card.pukLocked}
                placeholder="Nhập 8 chữ số PUK"
                onChange={(e) => {
                  setUnblockPuk(e.target.value.replace(/\D/g, "").slice(0, 8));
                  setUnblockError(null);
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3.5 font-mono text-sm tracking-wider text-[#0F172A] transition placeholder:font-sans placeholder:tracking-normal placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                  unblockError
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {unblockError && (
                <p className="mt-1 flex items-center gap-1 text-xs font-medium text-[#EF4444]">
                  <AlertCircle className="h-3.5 w-3.5 shrink-0" />
                  <span>{unblockError}</span>
                </p>
              )}
            </div>

            <button
              type="submit"
              disabled={unblockDisabled}
              className="inline-flex h-10 w-full items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-50"
            >
              {unblocking ? (
                <>
                  <Loader2 className="h-4 w-4 animate-spin" />
                  <span>Đang mở khóa...</span>
                </>
              ) : (
                <>
                  <Unlock className="h-4 w-4" />
                  <span>Mở khóa &amp; Đặt lại PIN</span>
                </>
              )}
            </button>
          </form>
        </div>

        {/* Card 2: Change Tier */}
        <div className="rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xs">
          <div className="flex items-center gap-3">
            <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <Award className="h-5 w-5" />
            </span>
            <div>
              <h3 className="text-sm font-bold text-[#0F172A]">
                Đổi gói thành viên
              </h3>
              <p className="text-xs text-[#64748B]">
                Cập nhật hạng thẻ để áp dụng ưu đãi cước thuê xe tự động cho khách hàng.
              </p>
            </div>
          </div>

          <form onSubmit={handleTierSubmit} noValidate className="mt-4 space-y-3">
            <div>
              <label
                htmlFor="support-new-tier"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Hạng mới
              </label>
              <select
                id="support-new-tier"
                value={newTier}
                disabled={tierDisabled}
                onChange={(e) => setNewTier(Number(e.target.value))}
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none disabled:opacity-60"
              >
                <option value={0}>Thường (0%)</option>
                <option value={1}>Vé tháng (-20%)</option>
                <option value={2}>VIP (-40%)</option>
              </select>
            </div>

            <div>
              <label
                htmlFor="support-tier-puk"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Mã mở khóa (PUK)
              </label>
              <input
                id="support-tier-puk"
                type="password"
                inputMode="numeric"
                maxLength={8}
                value={tierPuk}
                disabled={tierDisabled}
                placeholder="Nhập 8 chữ số PUK để xác nhận"
                onChange={(e) => {
                  setTierPuk(e.target.value.replace(/\D/g, "").slice(0, 8));
                  setTierError(null);
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3.5 font-mono text-sm tracking-wider text-[#0F172A] transition placeholder:font-sans placeholder:tracking-normal placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                  tierError
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {tierError && (
                <p className="mt-1 flex items-center gap-1 text-xs font-medium text-[#EF4444]">
                  <AlertCircle className="h-3.5 w-3.5 shrink-0" />
                  <span>{tierError}</span>
                </p>
              )}
            </div>

            <button
              type="submit"
              disabled={tierDisabled}
              className="inline-flex h-10 w-full items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-50"
            >
              {updatingTier ? (
                <>
                  <Loader2 className="h-4 w-4 animate-spin" />
                  <span>Đang cập nhật gói...</span>
                </>
              ) : (
                <>
                  <Award className="h-4 w-4" />
                  <span>Cập nhật gói</span>
                </>
              )}
            </button>
          </form>
        </div>
      </div>

      {onTopUpWallet && (
        <div className="rounded-2xl border border-[#00B5AD]/35 bg-white p-6 shadow-xs">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-3">
              <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
                <Wallet className="h-5 w-5" />
              </span>
              <div>
                <h3 className="text-sm font-bold text-[#0F172A]">
                  Nạp tiền vào ví thẻ (Atomic + Ký số RSA-1024)
                </h3>
                <p className="text-xs text-[#64748B]">
                  Số dư hiện tại trên chip:{" "}
                  <strong className="text-[#007F79]">
                    {(card.walletBalance ?? 0).toLocaleString("vi-VN")} đ
                  </strong>
                  {typeof card.txCounter === "number" ? ` · TX #${card.txCounter}` : ""}
                </p>
              </div>
            </div>
            <div className="flex flex-wrap gap-1.5">
              {[50000, 100000, 200000, 500000].map((preset) => (
                <button
                  key={preset}
                  type="button"
                  disabled={busy || toppingUp || card.pukLocked}
                  onClick={() => {
                    setTopUpAmount(String(preset));
                    setTopUpError(null);
                  }}
                  className={`rounded-lg border px-2.5 py-1 text-xs font-semibold transition ${
                    topUpAmount === String(preset)
                      ? "border-[#00B5AD] bg-[#E6F8F7] text-[#007F79]"
                      : "border-[#E2E8F0] bg-[#F8FAFC] text-[#475569] hover:border-[#00B5AD]"
                  }`}
                >
                  {preset.toLocaleString("vi-VN")}đ
                </button>
              ))}
            </div>
          </div>

          <form onSubmit={handleTopUpSubmit} noValidate className="mt-4 grid grid-cols-1 gap-3 sm:grid-cols-3">
            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Số tiền nạp (VNĐ)
              </label>
              <input
                type="text"
                inputMode="numeric"
                value={topUpAmount}
                disabled={busy || toppingUp || card.pukLocked}
                onChange={(e) => {
                  setTopUpAmount(e.target.value.replace(/[^\d]/g, ""));
                  setTopUpError(null);
                }}
                placeholder="50000"
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 font-mono text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none disabled:opacity-60"
              />
            </div>

            <div>
              <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                Mã PUK (tự động nếu để trống)
              </label>
              <input
                type="password"
                inputMode="numeric"
                maxLength={8}
                value={topUpPuk}
                disabled={busy || toppingUp || card.pukLocked}
                onChange={(e) => {
                  setTopUpPuk(e.target.value.replace(/\D/g, "").slice(0, 8));
                  setTopUpError(null);
                }}
                placeholder="8 chữ số PUK"
                className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 font-mono text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none disabled:opacity-60"
              />
            </div>

            <div className="flex items-end">
              <button
                type="submit"
                disabled={busy || toppingUp || card.pukLocked}
                className="inline-flex h-10 w-full items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-50"
              >
                {toppingUp ? (
                  <>
                    <Loader2 className="h-4 w-4 animate-spin" />
                    <span>Đang nạp...</span>
                  </>
                ) : (
                  <>
                    <Wallet className="h-4 w-4" />
                    <span>Xác nhận nạp tiền</span>
                  </>
                )}
              </button>
            </div>
          </form>

          {topUpError && (
            <p className="mt-2.5 flex items-center gap-1.5 text-xs font-medium text-[#EF4444]">
              <AlertCircle className="h-3.5 w-3.5 shrink-0" />
              <span>{topUpError}</span>
            </p>
          )}

          {lastTopUpTx && lastTopUpTx.cardUid === card.cardUid && (
            <div className="mt-3 flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[#10B981]/30 bg-[#ECFDF5] px-4 py-2.5 text-xs text-[#065F46]">
              <div className="flex items-center gap-2">
                <ShieldCheck className="h-4 w-4 shrink-0 text-[#10B981]" />
                <span className="font-semibold">
                  Nạp +{lastTopUpTx.amount.toLocaleString("vi-VN")}đ thành công · Đã xác thực chữ ký RSA-1024 (TX #{lastTopUpTx.txCounter})
                </span>
              </div>
              <span className="font-bold">
                Số dư mới: {lastTopUpTx.balanceAfter.toLocaleString("vi-VN")}đ
              </span>
            </div>
          )}
        </div>
      )}

      {onOverwriteCard && (
        <div className="rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xs">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <div className="flex items-center gap-3">
              <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#FEF2F2] text-[#DC2626]">
                <RefreshCcw className="h-5 w-5" />
              </span>
              <div>
                <h3 className="text-sm font-bold text-[#0F172A]">
                  Ghi đè / Cấp lại thẻ mới trên phôi cũ
                </h3>
                <p className="text-xs text-[#64748B]">
                  Thu hồi bản ghi thẻ cũ, sinh cặp khóa RSA-1024 mới, mã thẻ mới theo đơn vị/ngày và ghi thông tin chủ thẻ mới lên chip.
                </p>
              </div>
            </div>
            <button
              type="button"
              disabled={busy || overwriting || card.renting || card.pukLocked}
              onClick={() => setShowOverwriteForm((v) => !v)}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#DC2626]/35 bg-[#FEF2F2] px-4 text-xs font-semibold text-[#DC2626] transition hover:bg-[#FEE2E2] disabled:opacity-50"
            >
              <RefreshCcw className="h-3.5 w-3.5" />
              <span>{showOverwriteForm ? "Đóng biểu mẫu ghi đè" : "Ghi đè thẻ này"}</span>
            </button>
          </div>

          {card.renting && (
            <p className="mt-3 text-xs font-medium text-[#B45309]">
              Không thể ghi đè khi thẻ đang trong giao dịch thuê xe chưa hoàn tất.
            </p>
          )}

          {showOverwriteForm && !card.renting && (
            <form onSubmit={handleOverwriteSubmit} noValidate className="mt-5 border-t border-[#E2E8F0] pt-5">
              {ovFormError && (
                <div className="mb-4 flex items-start gap-2 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-2.5 text-xs font-medium text-[#991B1B]">
                  <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                  <span>{ovFormError}</span>
                </div>
              )}

              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
                <div>
                  <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                    Mã KH mới
                  </label>
                  <div className="flex h-10 w-full items-center gap-2 rounded-xl border border-dashed border-[#00B5AD]/40 bg-[#F0FBFA] px-3.5 text-xs font-medium text-[#007F79]">
                    <Sparkles className="h-3.5 w-3.5 shrink-0" />
                    <span className="truncate">
                      {stationName
                        ? `Tự động sinh theo ${stationName}`
                        : "Tự động sinh theo tên trạm"}
                    </span>
                  </div>
                </div>

                <div>
                  <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                    Họ và tên mới *
                  </label>
                  <input
                    type="text"
                    value={ovFullName}
                    disabled={overwriting}
                    placeholder="Nguyễn Văn B"
                    onChange={(e) => {
                      setOvFullName(e.target.value);
                      setOvFieldErrors((p) => ({ ...p, fullName: "" }));
                    }}
                    className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                  />
                  {ovFieldErrors.fullName && (
                    <p className="mt-1 text-xs text-[#EF4444]">{ovFieldErrors.fullName}</p>
                  )}
                </div>

                <div>
                  <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                    Ngày sinh (DD/MM/YYYY) *
                  </label>
                  <input
                    type="text"
                    value={ovDob}
                    disabled={overwriting}
                    placeholder="15/08/2000"
                    onChange={(e) => {
                      setOvDob(e.target.value);
                      setOvFieldErrors((p) => ({ ...p, dob: "" }));
                    }}
                    className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                  />
                  {ovFieldErrors.dob && (
                    <p className="mt-1 text-xs text-[#EF4444]">{ovFieldErrors.dob}</p>
                  )}
                </div>

                <div>
                  <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                    CCCD / GPLX *
                  </label>
                  <input
                    type="text"
                    inputMode="numeric"
                    value={ovIdNumber}
                    disabled={overwriting}
                    placeholder="9 hoặc 12 chữ số"
                    onChange={(e) => {
                      setOvIdNumber(e.target.value);
                      setOvFieldErrors((p) => ({ ...p, idNumber: "" }));
                    }}
                    className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                  />
                  {ovFieldErrors.idNumber && (
                    <p className="mt-1 text-xs text-[#EF4444]">{ovFieldErrors.idNumber}</p>
                  )}
                </div>

                <div>
                  <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                    Gói thành viên mới *
                  </label>
                  <select
                    value={ovTier}
                    disabled={overwriting}
                    onChange={(e) => setOvTier(Number(e.target.value))}
                    className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                  >
                    <option value={0}>Thường (0%)</option>
                    <option value={1}>Vé tháng (-20%)</option>
                    <option value={2}>VIP (-40%)</option>
                  </select>
                </div>

                <div>
                  <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                    Mã PUK mới (8 số) *
                  </label>
                  <div className="flex gap-2">
                    <input
                      type="password"
                      inputMode="numeric"
                      maxLength={8}
                      value={ovNewPuk}
                      disabled={overwriting}
                      placeholder="8 chữ số"
                      onChange={(e) => {
                        setOvNewPuk(e.target.value.replace(/\D/g, "").slice(0, 8));
                        setOvFieldErrors((p) => ({ ...p, puk: "" }));
                      }}
                      className="h-10 min-w-0 flex-1 rounded-xl border border-[#E2E8F0] bg-white px-3 font-mono text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                    />
                    <button
                      type="button"
                      disabled={overwriting}
                      onClick={() => {
                        setOvNewPuk(generateSecurePuk());
                        setOvFieldErrors((p) => ({ ...p, puk: "" }));
                      }}
                      className="inline-flex h-10 shrink-0 items-center gap-1 rounded-xl border border-[#00B5AD]/40 bg-[#E6F8F7] px-2.5 text-xs font-semibold text-[#007F79] hover:bg-[#D1F2F0]"
                    >
                      <Sparkles className="h-3.5 w-3.5" />
                      <span>Ngẫu nhiên</span>
                    </button>
                  </div>
                  {ovFieldErrors.puk && (
                    <p className="mt-1 text-xs text-[#EF4444]">{ovFieldErrors.puk}</p>
                  )}
                </div>

                <div>
                  <label className="mb-1 block text-xs font-semibold text-[#0F172A]">
                    Mã PUK thẻ cũ (xác nhận ghi đè) *
                  </label>
                  <input
                    type="password"
                    inputMode="numeric"
                    maxLength={8}
                    value={ovOldPuk}
                    disabled={overwriting}
                    placeholder="Tự dùng PUK hiện tại nếu để trống"
                    onChange={(e) => {
                      setOvOldPuk(e.target.value.replace(/\D/g, "").slice(0, 8));
                      setOvFieldErrors((p) => ({ ...p, oldPuk: "" }));
                    }}
                    className="h-10 w-full rounded-xl border border-[#E2E8F0] bg-white px-3.5 font-mono text-sm text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
                  />
                  {ovFieldErrors.oldPuk && (
                    <p className="mt-1 text-xs text-[#EF4444]">{ovFieldErrors.oldPuk}</p>
                  )}
                </div>
              </div>

              <div className="mt-4 flex items-center gap-2">
                <button
                  type="submit"
                  disabled={overwriting}
                  className="inline-flex h-10 items-center gap-2 rounded-xl bg-[#DC2626] px-5 text-xs font-semibold text-white transition hover:bg-[#B91C1C] disabled:opacity-60"
                >
                  {overwriting ? (
                    <>
                      <Loader2 className="h-4 w-4 animate-spin" />
                      <span>Đang ghi đè thẻ...</span>
                    </>
                  ) : (
                    <>
                      <RefreshCcw className="h-4 w-4" />
                      <span>Xác nhận ghi đè &amp; cấp mã mới</span>
                    </>
                  )}
                </button>
              </div>
            </form>
          )}
        </div>
      )}
    </section>
  );
}
