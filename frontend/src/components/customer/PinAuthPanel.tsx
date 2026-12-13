"use client";

import React, { useState } from "react";
import {
  AlertCircle,
  Delete,
  Eye,
  EyeOff,
  KeyRound,
  Loader2,
  Lock,
  ShieldAlert,
  ShieldCheck,
} from "lucide-react";
import { ApiError } from "@/lib/api";
import { validatePin, validatePinConfirm } from "@/lib/validation";
import type { CardStatus } from "@/types/kiosk";

export interface PinAuthPanelProps {
  card: CardStatus;
  busy?: boolean;
  onCreatePin: (pin: string) => Promise<void>;
  onVerifyPin: (pin: string) => Promise<void>;
}

function sanitizeDigits(value: string): string {
  return value.replace(/\D/g, "").slice(0, 8);
}

export function PinAuthPanel({
  card,
  busy = false,
  onCreatePin,
  onVerifyPin,
}: PinAuthPanelProps) {
  // Create PIN state
  const [newPin, setNewPin] = useState("");
  const [confirmPin, setConfirmPin] = useState("");
  const [showNewPin, setShowNewPin] = useState(false);
  const [showConfirmPin, setShowConfirmPin] = useState(false);
  const [newPinError, setNewPinError] = useState<string | null>(null);
  const [confirmPinError, setConfirmPinError] = useState<string | null>(null);

  // Verify PIN state
  const [pin, setPin] = useState("");
  const [showPin, setShowPin] = useState(false);
  const [verifyError, setVerifyError] = useState<string | null>(null);

  const [submitting, setSubmitting] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const isDisabled = busy || submitting;

  async function handleCreateSubmit(event: React.FormEvent) {
    event.preventDefault();
    setFormError(null);

    const errPin = validatePin(newPin);
    const errConfirm = validatePinConfirm(newPin, confirmPin);
    setNewPinError(errPin);
    setConfirmPinError(errConfirm);

    if (errPin || errConfirm) {
      return;
    }

    setSubmitting(true);
    try {
      await onCreatePin(newPin);
      setNewPin("");
      setConfirmPin("");
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors?.pin) {
          setNewPinError(err.fieldErrors.pin);
        } else {
          setFormError(err.message);
        }
      } else {
        setFormError("Không thể tạo mã PIN lúc này. Vui lòng thử lại.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  async function handleVerifySubmit(event: React.FormEvent) {
    event.preventDefault();
    if (card.pinLocked) return;

    const errPin = validatePin(pin);
    if (errPin) {
      setVerifyError(errPin);
      return;
    }

    setVerifyError(null);
    setSubmitting(true);
    try {
      await onVerifyPin(pin);
      setPin("");
    } catch (err) {
      setPin("");
      if (err instanceof ApiError) {
        setVerifyError(err.message);
      } else {
        setVerifyError("Mã PIN không chính xác. Vui lòng thử lại.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  function handleKeypadDigit(digit: string) {
    if (isDisabled || card.pinLocked) return;
    if (pin.length >= 8) return;
    setVerifyError(null);
    setPin((prev) => prev + digit);
  }

  function handleKeypadBackspace() {
    if (isDisabled || card.pinLocked) return;
    setVerifyError(null);
    setPin((prev) => prev.slice(0, -1));
  }

  function handleKeypadClear() {
    if (isDisabled || card.pinLocked) return;
    setVerifyError(null);
    setPin("");
  }

  if (card.isIssued && !card.hasPin) {
    return (
      <div className="mx-auto max-w-lg rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xs sm:p-8">
        <div className="flex items-start gap-3.5">
          <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
            <ShieldCheck className="h-6 w-6" />
          </div>
          <div>
            <h2 className="text-lg font-bold text-[#0F172A]">
              Tạo mã PIN cho thẻ
            </h2>
            <p className="mt-1 text-sm text-[#475569]">
              Đây là lần đầu sử dụng thẻ. Vui lòng thiết lập mã PIN gồm 4–8 chữ số để kích hoạt thẻ.
            </p>
            <div className="mt-2.5 inline-flex items-center gap-1.5 rounded-full bg-[#E6F8F7] px-3 py-1 text-xs font-semibold text-[#007F79]">
              <span>Hạng thẻ: {card.tierName}</span>
              {card.discountPercent > 0 && (
                <span>• Ưu đãi {card.discountPercent}%</span>
              )}
            </div>
          </div>
        </div>

        <form onSubmit={handleCreateSubmit} className="mt-6 space-y-4" noValidate>
          {formError && (
            <div className="flex items-start gap-2.5 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] p-3.5 text-sm text-[#991B1B]">
              <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[#EF4444]" />
              <span>{formError}</span>
            </div>
          )}

          <div>
            <label
              htmlFor="create-pin-input"
              className="mb-1.5 block text-sm font-semibold text-[#0F172A]"
            >
              Mã PIN mới (4–8 chữ số)
            </label>
            <div className="relative">
              <input
                id="create-pin-input"
                type={showNewPin ? "text" : "password"}
                inputMode="numeric"
                autoComplete="new-password"
                maxLength={8}
                value={newPin}
                disabled={isDisabled}
                onChange={(e) => {
                  setNewPin(sanitizeDigits(e.target.value));
                  setNewPinError(null);
                  setFormError(null);
                }}
                placeholder="Nhập 4–8 chữ số"
                className={`h-11 w-full rounded-xl border bg-white pr-11 pl-3.5 text-sm font-medium tracking-widest text-[#0F172A] transition focus:outline-none disabled:bg-[#F5F7F9] ${
                  newPinError
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              <button
                type="button"
                tabIndex={-1}
                onClick={() => setShowNewPin((v) => !v)}
                aria-label={showNewPin ? "Ẩn mã PIN" : "Hiện mã PIN"}
                className="absolute top-1/2 right-3 -translate-y-1/2 rounded-md p-1 text-[#64748B] hover:text-[#0F172A]"
              >
                {showNewPin ? (
                  <EyeOff className="h-4 w-4" />
                ) : (
                  <Eye className="h-4 w-4" />
                )}
              </button>
            </div>
            {newPinError && (
              <p className="mt-1.5 text-xs font-medium text-[#EF4444]">
                {newPinError}
              </p>
            )}
          </div>

          <div>
            <label
              htmlFor="confirm-pin-input"
              className="mb-1.5 block text-sm font-semibold text-[#0F172A]"
            >
              Nhập lại mã PIN
            </label>
            <div className="relative">
              <input
                id="confirm-pin-input"
                type={showConfirmPin ? "text" : "password"}
                inputMode="numeric"
                autoComplete="new-password"
                maxLength={8}
                value={confirmPin}
                disabled={isDisabled}
                onChange={(e) => {
                  setConfirmPin(sanitizeDigits(e.target.value));
                  setConfirmPinError(null);
                  setFormError(null);
                }}
                placeholder="Nhập lại mã PIN vừa tạo"
                className={`h-11 w-full rounded-xl border bg-white pr-11 pl-3.5 text-sm font-medium tracking-widest text-[#0F172A] transition focus:outline-none disabled:bg-[#F5F7F9] ${
                  confirmPinError
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              <button
                type="button"
                tabIndex={-1}
                onClick={() => setShowConfirmPin((v) => !v)}
                aria-label={showConfirmPin ? "Ẩn mã PIN xác nhận" : "Hiện mã PIN xác nhận"}
                className="absolute top-1/2 right-3 -translate-y-1/2 rounded-md p-1 text-[#64748B] hover:text-[#0F172A]"
              >
                {showConfirmPin ? (
                  <EyeOff className="h-4 w-4" />
                ) : (
                  <Eye className="h-4 w-4" />
                )}
              </button>
            </div>
            {confirmPinError && (
              <p className="mt-1.5 text-xs font-medium text-[#EF4444]">
                {confirmPinError}
              </p>
            )}
          </div>

          <button
            type="submit"
            disabled={isDisabled}
            className="mt-2 inline-flex h-11 w-full items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-5 text-sm font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-60"
          >
            {submitting ? (
              <>
                <Loader2 className="h-4 w-4 animate-spin" />
                <span>Đang kích hoạt...</span>
              </>
            ) : (
              <>
                <KeyRound className="h-4 w-4" />
                <span>Kích hoạt thẻ</span>
              </>
            )}
          </button>
        </form>
      </div>
    );
  }

  const triesBadgeClass = card.pinLocked
    ? "bg-[#FEF2F2] text-[#991B1B] border-[#EF4444]/30"
    : card.pinTries <= 1
      ? "bg-[#FFFBEB] text-[#B45309] border-[#F59E0B]/40"
      : "bg-[#E6F8F7] text-[#007F79] border-[#00B5AD]/30";

  return (
    <div className="mx-auto max-w-md rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xs sm:p-7">
      <div className="flex items-center justify-between gap-3">
        <div className="flex items-center gap-3">
          <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
            <Lock className="h-5 w-5" />
          </div>
          <div>
            <h2 className="text-base font-bold text-[#0F172A]">
              Nhập mã PIN thẻ
            </h2>
            <p className="text-xs text-[#64748B]">
              Xác thực để xem hồ sơ và thuê xe
            </p>
          </div>
        </div>

        <span
          className={`inline-flex shrink-0 items-center rounded-full border px-2.5 py-1 text-xs font-semibold ${triesBadgeClass}`}
        >
          {card.pinLocked ? "Đã khóa thẻ" : `Còn ${card.pinTries} / 3 lượt`}
        </span>
      </div>

      {card.pinLocked && (
        <div className="mt-5 flex items-start gap-3 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] p-4 text-sm text-[#991B1B]">
          <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0 text-[#EF4444]" />
          <div>
            <p className="font-semibold">Thẻ thành viên đã bị khóa</p>
            <p className="mt-1 text-xs leading-relaxed text-[#991B1B]/90">
              Bạn đã nhập sai mã PIN quá số lần quy định. Vui lòng mang thẻ đến quầy nhân viên Xanh-SM để được hỗ trợ mở khóa an toàn.
            </p>
          </div>
        </div>
      )}

      <form onSubmit={handleVerifySubmit} className="mt-5 space-y-4" noValidate>
        <div>
          <label
            htmlFor="verify-pin-input"
            className="mb-1.5 block text-xs font-semibold text-[#475569]"
          >
            Mã PIN (4–8 chữ số)
          </label>
          <div className="relative">
            <input
              id="verify-pin-input"
              type={showPin ? "text" : "password"}
              inputMode="numeric"
              autoComplete="current-password"
              maxLength={8}
              value={pin}
              disabled={isDisabled || card.pinLocked}
              onChange={(e) => {
                setPin(sanitizeDigits(e.target.value));
                setVerifyError(null);
              }}
              placeholder="••••"
              className={`h-12 w-full rounded-xl border bg-[#F5F7F9] pr-11 pl-4 text-center text-lg font-bold tracking-[0.35em] text-[#0F172A] transition focus:bg-white focus:outline-none disabled:cursor-not-allowed disabled:opacity-60 ${
                verifyError
                  ? "border-[#EF4444] focus:border-[#EF4444]"
                  : "border-[#E2E8F0] focus:border-[#00B5AD]"
              }`}
            />
            <button
              type="button"
              tabIndex={-1}
              disabled={card.pinLocked}
              onClick={() => setShowPin((v) => !v)}
              aria-label={showPin ? "Ẩn mã PIN" : "Hiện mã PIN"}
              className="absolute top-1/2 right-3 -translate-y-1/2 rounded-md p-1.5 text-[#64748B] hover:text-[#0F172A] disabled:opacity-40"
            >
              {showPin ? (
                <EyeOff className="h-4 w-4" />
              ) : (
                <Eye className="h-4 w-4" />
              )}
            </button>
          </div>
          {verifyError && (
            <div className="mt-2 flex items-start gap-2 rounded-lg border border-[#EF4444]/30 bg-[#FEF2F2] px-3 py-2 text-xs font-medium text-[#991B1B]">
              <AlertCircle className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[#EF4444]" />
              <span>{verifyError}</span>
            </div>
          )}
        </div>

        <div
          className="grid grid-cols-3 gap-2.5 pt-1"
          role="group"
          aria-label="Bàn phím số nhập mã PIN"
        >
          {["1", "2", "3", "4", "5", "6", "7", "8", "9"].map((digit) => (
            <button
              key={digit}
              type="button"
              disabled={isDisabled || card.pinLocked}
              onClick={() => handleKeypadDigit(digit)}
              className="flex h-12 items-center justify-center rounded-xl border border-[#E2E8F0] bg-white text-lg font-semibold text-[#0F172A] shadow-2xs transition hover:border-[#00B5AD] hover:bg-[#F0FBFA] active:scale-[0.98] disabled:cursor-not-allowed disabled:opacity-50"
            >
              {digit}
            </button>
          ))}

          <button
            type="button"
            disabled={isDisabled || card.pinLocked || pin.length === 0}
            onClick={handleKeypadClear}
            className="flex h-12 items-center justify-center rounded-xl border border-[#E2E8F0] bg-[#F5F7F9] text-sm font-semibold text-[#475569] transition hover:bg-[#E2E8F0]/70 hover:text-[#0F172A] disabled:cursor-not-allowed disabled:opacity-50"
          >
            Xóa
          </button>

          <button
            type="button"
            disabled={isDisabled || card.pinLocked}
            onClick={() => handleKeypadDigit("0")}
            className="flex h-12 items-center justify-center rounded-xl border border-[#E2E8F0] bg-white text-lg font-semibold text-[#0F172A] shadow-2xs transition hover:border-[#00B5AD] hover:bg-[#F0FBFA] active:scale-[0.98] disabled:cursor-not-allowed disabled:opacity-50"
          >
            0
          </button>

          <button
            type="button"
            disabled={isDisabled || card.pinLocked || pin.length === 0}
            onClick={handleKeypadBackspace}
            aria-label="Lùi một chữ số"
            className="flex h-12 items-center justify-center gap-1 rounded-xl border border-[#E2E8F0] bg-[#F5F7F9] text-sm font-semibold text-[#475569] transition hover:bg-[#E2E8F0]/70 hover:text-[#0F172A] disabled:cursor-not-allowed disabled:opacity-50"
          >
            <Delete className="h-4 w-4" />
            <span>Lùi</span>
          </button>
        </div>

        <button
          type="submit"
          disabled={isDisabled || card.pinLocked}
          className="inline-flex h-12 w-full items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-5 text-sm font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-50"
        >
          {submitting ? (
            <>
              <Loader2 className="h-4 w-4 animate-spin" />
              <span>Đang xác thực...</span>
            </>
          ) : (
            <span>Đăng nhập</span>
          )}
        </button>
      </form>
    </div>
  );
}
