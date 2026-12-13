"use client";

import React, { useState } from "react";
import { AlertCircle, Eye, EyeOff, KeyRound, Loader2 } from "lucide-react";
import { ApiError } from "@/lib/api";
import {
  validateNewPinDifferent,
  validatePin,
  validatePinConfirm,
} from "@/lib/validation";

export interface ChangePinPanelProps {
  busy?: boolean;
  onChangePin: (oldPin: string, newPin: string) => Promise<void>;
}

function sanitizeDigits(value: string): string {
  return value.replace(/\D/g, "").slice(0, 8);
}

export function ChangePinPanel({
  busy = false,
  onChangePin,
}: ChangePinPanelProps) {
  const [oldPin, setOldPin] = useState("");
  const [newPin, setNewPin] = useState("");
  const [confirmPin, setConfirmPin] = useState("");

  const [showOldPin, setShowOldPin] = useState(false);
  const [showNewPin, setShowNewPin] = useState(false);
  const [showConfirmPin, setShowConfirmPin] = useState(false);

  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const isDisabled = busy || submitting;

  async function handleSubmit(event: React.FormEvent) {
    event.preventDefault();
    setFormError(null);

    const nextErrors: Record<string, string> = {};
    const errOld = validatePin(oldPin);
    const errNewFormat = validatePin(newPin);
    const errNewDiff =
      !errOld && !errNewFormat ? validateNewPinDifferent(oldPin, newPin) : null;
    const errConfirm = validatePinConfirm(newPin, confirmPin);

    if (errOld) nextErrors.oldPin = errOld;
    if (errNewFormat) nextErrors.newPin = errNewFormat;
    else if (errNewDiff) nextErrors.newPin = errNewDiff;
    if (errConfirm) nextErrors.confirmPin = errConfirm;

    setFieldErrors(nextErrors);
    if (Object.keys(nextErrors).length > 0) {
      return;
    }

    setSubmitting(true);
    try {
      await onChangePin(oldPin, newPin);
      setOldPin("");
      setNewPin("");
      setConfirmPin("");
      setFieldErrors({});
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
        } else {
          setFormError(err.message);
        }
      } else {
        setFormError("Không thể đổi mã PIN lúc này. Vui lòng thử lại.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  function clearFieldError(field: string) {
    setFieldErrors((prev) => {
      if (!prev[field]) return prev;
      const next = { ...prev };
      delete next[field];
      return next;
    });
    setFormError(null);
  }

  return (
    <div className="mx-auto max-w-xl rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xs sm:p-7">
      <div className="flex items-center gap-3 border-b border-[#E2E8F0] pb-4">
        <div className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
          <KeyRound className="h-5 w-5" />
        </div>
        <div>
          <h3 className="text-base font-bold text-[#0F172A]">Đổi mã PIN thẻ</h3>
          <p className="text-xs text-[#64748B]">
            Chọn mã PIN mới gồm 4–8 chữ số và không trùng với mã PIN hiện tại.
          </p>
        </div>
      </div>

      <form onSubmit={handleSubmit} className="mt-5 space-y-4" noValidate>
        {formError && (
          <div className="flex items-start gap-2.5 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] p-3.5 text-sm text-[#991B1B]">
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[#EF4444]" />
            <span>{formError}</span>
          </div>
        )}

        <div>
          <label
            htmlFor="change-old-pin"
            className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
          >
            Mã PIN hiện tại
          </label>
          <div className="relative">
            <input
              id="change-old-pin"
              type={showOldPin ? "text" : "password"}
              inputMode="numeric"
              autoComplete="current-password"
              maxLength={8}
              value={oldPin}
              disabled={isDisabled}
              onChange={(e) => {
                setOldPin(sanitizeDigits(e.target.value));
                clearFieldError("oldPin");
              }}
              placeholder="Nhập mã PIN đang sử dụng"
              className={`h-11 w-full rounded-xl border bg-white pr-11 pl-3.5 text-sm font-medium tracking-widest text-[#0F172A] transition focus:outline-none disabled:bg-[#F5F7F9] ${
                fieldErrors.oldPin
                  ? "border-[#EF4444] focus:border-[#EF4444]"
                  : "border-[#E2E8F0] focus:border-[#00B5AD]"
              }`}
            />
            <button
              type="button"
              tabIndex={-1}
              onClick={() => setShowOldPin((v) => !v)}
              aria-label={showOldPin ? "Ẩn mã PIN hiện tại" : "Hiện mã PIN hiện tại"}
              className="absolute top-1/2 right-3 -translate-y-1/2 rounded-md p-1 text-[#64748B] hover:text-[#0F172A]"
            >
              {showOldPin ? (
                <EyeOff className="h-4 w-4" />
              ) : (
                <Eye className="h-4 w-4" />
              )}
            </button>
          </div>
          {fieldErrors.oldPin && (
            <p className="mt-1 text-xs font-medium text-[#EF4444]">
              {fieldErrors.oldPin}
            </p>
          )}
        </div>

        <div>
          <label
            htmlFor="change-new-pin"
            className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
          >
            Mã PIN mới (4–8 chữ số)
          </label>
          <div className="relative">
            <input
              id="change-new-pin"
              type={showNewPin ? "text" : "password"}
              inputMode="numeric"
              autoComplete="new-password"
              maxLength={8}
              value={newPin}
              disabled={isDisabled}
              onChange={(e) => {
                setNewPin(sanitizeDigits(e.target.value));
                clearFieldError("newPin");
              }}
              placeholder="Nhập mã PIN mới"
              className={`h-11 w-full rounded-xl border bg-white pr-11 pl-3.5 text-sm font-medium tracking-widest text-[#0F172A] transition focus:outline-none disabled:bg-[#F5F7F9] ${
                fieldErrors.newPin
                  ? "border-[#EF4444] focus:border-[#EF4444]"
                  : "border-[#E2E8F0] focus:border-[#00B5AD]"
              }`}
            />
            <button
              type="button"
              tabIndex={-1}
              onClick={() => setShowNewPin((v) => !v)}
              aria-label={showNewPin ? "Ẩn mã PIN mới" : "Hiện mã PIN mới"}
              className="absolute top-1/2 right-3 -translate-y-1/2 rounded-md p-1 text-[#64748B] hover:text-[#0F172A]"
            >
              {showNewPin ? (
                <EyeOff className="h-4 w-4" />
              ) : (
                <Eye className="h-4 w-4" />
              )}
            </button>
          </div>
          {fieldErrors.newPin && (
            <p className="mt-1 text-xs font-medium text-[#EF4444]">
              {fieldErrors.newPin}
            </p>
          )}
        </div>

        <div>
          <label
            htmlFor="change-confirm-pin"
            className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
          >
            Nhập lại mã PIN mới
          </label>
          <div className="relative">
            <input
              id="change-confirm-pin"
              type={showConfirmPin ? "text" : "password"}
              inputMode="numeric"
              autoComplete="new-password"
              maxLength={8}
              value={confirmPin}
              disabled={isDisabled}
              onChange={(e) => {
                setConfirmPin(sanitizeDigits(e.target.value));
                clearFieldError("confirmPin");
              }}
              placeholder="Nhập lại mã PIN mới"
              className={`h-11 w-full rounded-xl border bg-white pr-11 pl-3.5 text-sm font-medium tracking-widest text-[#0F172A] transition focus:outline-none disabled:bg-[#F5F7F9] ${
                fieldErrors.confirmPin
                  ? "border-[#EF4444] focus:border-[#EF4444]"
                  : "border-[#E2E8F0] focus:border-[#00B5AD]"
              }`}
            />
            <button
              type="button"
              tabIndex={-1}
              onClick={() => setShowConfirmPin((v) => !v)}
              aria-label={
                showConfirmPin ? "Ẩn mã PIN xác nhận" : "Hiện mã PIN xác nhận"
              }
              className="absolute top-1/2 right-3 -translate-y-1/2 rounded-md p-1 text-[#64748B] hover:text-[#0F172A]"
            >
              {showConfirmPin ? (
                <EyeOff className="h-4 w-4" />
              ) : (
                <Eye className="h-4 w-4" />
              )}
            </button>
          </div>
          {fieldErrors.confirmPin && (
            <p className="mt-1 text-xs font-medium text-[#EF4444]">
              {fieldErrors.confirmPin}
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
              <span>Đang cập nhật...</span>
            </>
          ) : (
            <span>Cập nhật mã PIN</span>
          )}
        </button>
      </form>
    </div>
  );
}
