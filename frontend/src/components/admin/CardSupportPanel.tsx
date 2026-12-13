"use client";

import React, { useEffect, useState } from "react";
import {
  AlertCircle,
  Award,
  KeyRound,
  Loader2,
  ShieldAlert,
  Unlock,
  UserCheck,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import { validatePuk } from "@/lib/validation";
import type { CardStatus, IssuedCardRecord } from "@/types/kiosk";

export interface CardSupportPanelProps {
  card: CardStatus;
  currentCardRecord: IssuedCardRecord | null;
  prefilledPuk?: string;
  prefillVersion?: number;
  busy?: boolean;
  onUnblockPin: (puk: string) => Promise<void>;
  onUpdateTier: (tier: number, puk: string) => Promise<void>;
}

export function CardSupportPanel({
  card,
  currentCardRecord,
  prefilledPuk,
  prefillVersion = 0,
  busy = false,
  onUnblockPin,
  onUpdateTier,
}: CardSupportPanelProps) {
  const [unblockPuk, setUnblockPuk] = useState("");
  const [unblockError, setUnblockError] = useState<string | null>(null);
  const [unblocking, setUnblocking] = useState(false);

  const [newTier, setNewTier] = useState<number>(card.tier);
  const [tierPuk, setTierPuk] = useState("");
  const [tierError, setTierError] = useState<string | null>(null);
  const [updatingTier, setUpdatingTier] = useState(false);

  useEffect(() => {
    setNewTier(card.tier);
  }, [card.cardUid, card.tier]);

  useEffect(() => {
    if (prefilledPuk) {
      setUnblockPuk(prefilledPuk);
      setTierPuk(prefilledPuk);
      setUnblockError(null);
      setTierError(null);
    }
  }, [prefilledPuk, prefillVersion]);

  function handleQuickFillPuk() {
    if (!currentCardRecord?.puk) return;
    setUnblockPuk(currentCardRecord.puk);
    setTierPuk(currentCardRecord.puk);
    setUnblockError(null);
    setTierError(null);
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
              </div>
              <p className="mt-1 text-xs text-[#475569]">
                Mã thẻ:{" "}
                <span className="font-mono font-semibold text-[#0F172A]">
                  {currentCardRecord.cardUid}
                </span>{" "}
                · Mã mở khóa (PUK):{" "}
                <span className="font-mono font-semibold text-[#007F79]">
                  {currentCardRecord.puk}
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
                type="text"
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
                type="text"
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
    </section>
  );
}
