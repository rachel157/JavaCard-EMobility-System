"use client";

import React, { useState } from "react";
import { AlertCircle, CreditCard, Eye, EyeOff, Loader2, Sparkles } from "lucide-react";
import { AvatarUploader } from "@/components/AvatarUploader";
import { ApiError } from "@/lib/api";
import {
  validateCustomerCode,
  validateDob,
  validateFullName,
  validateIdNumber,
  validatePuk,
} from "@/lib/validation";

export interface IssueCardPayload {
  customerId: string;
  tier: number;
  fullName: string;
  dob: string;
  idNumber: string;
  puk: string;
}

export interface CardIssuancePanelProps {
  busy?: boolean;
  onIssue: (payload: IssueCardPayload, avatarFile: File | null) => Promise<void>;
}

function generateRandomPuk(): string {
  const digits = Array.from({ length: 8 }, () =>
    Math.floor(Math.random() * 10).toString()
  );
  return digits.join("");
}

export function CardIssuancePanel({
  busy = false,
  onIssue,
}: CardIssuancePanelProps) {
  const [customerId, setCustomerId] = useState("");
  const [tier, setTier] = useState<number>(0);
  const [fullName, setFullName] = useState("");
  const [dob, setDob] = useState("");
  const [idNumber, setIdNumber] = useState("");
  const [puk, setPuk] = useState("");
  const [showPuk, setShowPuk] = useState(false);
  const [avatarFile, setAvatarFile] = useState<File | null>(null);
  const [avatarPreview, setAvatarPreview] = useState<string | null>(null);

  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  function clearFieldError(field: string) {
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
    const codeErr = validateCustomerCode(customerId);
    if (codeErr) errors.customerId = codeErr;

    const nameErr = validateFullName(fullName);
    if (nameErr) errors.fullName = nameErr;

    const dobErr = validateDob(dob);
    if (dobErr) errors.dob = dobErr;

    const idErr = validateIdNumber(idNumber);
    if (idErr) errors.idNumber = idErr;

    const pukErr = validatePuk(puk);
    if (pukErr) errors.puk = pukErr;

    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      await onIssue(
        {
          customerId: customerId.trim(),
          tier,
          fullName: fullName.trim(),
          dob: dob.trim(),
          idNumber: idNumber.trim(),
          puk: puk.trim(),
        },
        avatarFile
      );
      setCustomerId("");
      setTier(0);
      setFullName("");
      setDob("");
      setIdNumber("");
      setPuk("");
      setAvatarFile(null);
      setAvatarPreview(null);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
        }
        setFormError(err.message);
      } else {
        setFormError("Không thể phát hành thẻ. Vui lòng thử lại.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  const disabled = busy || submitting;

  return (
    <section className="rounded-2xl border border-[#E2E8F0] bg-white p-6 shadow-xs">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#E2E8F0] pb-4">
        <div className="flex items-center gap-3">
          <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
            <CreditCard className="h-5 w-5" />
          </span>
          <div>
            <h2 className="text-base font-bold text-[#0F172A]">
              Phát hành thẻ thành viên mới
            </h2>
            <p className="text-xs text-[#64748B]">
              Điền thông tin khách hàng và mã mở khóa (PUK) để kích hoạt thẻ chưa phát hành.
            </p>
          </div>
        </div>
      </div>

      <form onSubmit={handleSubmit} noValidate className="mt-6">
        {formError && (
          <div
            role="alert"
            className="mb-5 flex items-start gap-2.5 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-4 py-3 text-xs font-medium text-[#991B1B]"
          >
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
            <span>{formError}</span>
          </div>
        )}

        <div className="grid grid-cols-1 gap-6 lg:grid-cols-[200px_1fr]">
          <div className="flex flex-col items-center justify-start rounded-2xl border border-[#E2E8F0] bg-[#F5F7F9]/60 p-5">
            <AvatarUploader
              currentImageUrl={avatarPreview}
              fullName={fullName}
              size="lg"
              uploading={submitting && Boolean(avatarFile)}
              disabled={disabled}
              onSelect={(file, previewUrl) => {
                setAvatarFile(file);
                setAvatarPreview(previewUrl);
              }}
            />
            <p className="mt-3 text-center text-[11px] leading-relaxed text-[#64748B]">
              Ảnh đại diện tùy chọn. Ảnh sẽ tự động lưu lên thẻ ngay sau khi phát hành thành công.
            </p>
          </div>

          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div>
              <label
                htmlFor="issue-customer-id"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Mã khách hàng <span className="text-[#EF4444]">*</span>
              </label>
              <input
                id="issue-customer-id"
                type="text"
                value={customerId}
                disabled={disabled}
                placeholder="VD: KH-001"
                onChange={(e) => {
                  setCustomerId(e.target.value);
                  clearFieldError("customerId");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3.5 text-sm text-[#0F172A] transition placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.customerId
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {fieldErrors.customerId && (
                <p className="mt-1 text-xs font-medium text-[#EF4444]">
                  {fieldErrors.customerId}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="issue-tier"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Gói thành viên <span className="text-[#EF4444]">*</span>
              </label>
              <select
                id="issue-tier"
                value={tier}
                disabled={disabled}
                onChange={(e) => {
                  setTier(Number(e.target.value));
                  clearFieldError("tier");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3.5 text-sm text-[#0F172A] transition focus:outline-none disabled:opacity-60 ${
                  fieldErrors.tier
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              >
                <option value={0}>Thường (0%)</option>
                <option value={1}>Vé tháng (-20%)</option>
                <option value={2}>VIP (-40%)</option>
              </select>
              {fieldErrors.tier && (
                <p className="mt-1 text-xs font-medium text-[#EF4444]">
                  {fieldErrors.tier}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="issue-full-name"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Họ và tên <span className="text-[#EF4444]">*</span>
              </label>
              <input
                id="issue-full-name"
                type="text"
                value={fullName}
                disabled={disabled}
                placeholder="Nguyễn Văn An"
                onChange={(e) => {
                  setFullName(e.target.value);
                  clearFieldError("fullName");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3.5 text-sm text-[#0F172A] transition placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.fullName
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {fieldErrors.fullName && (
                <p className="mt-1 text-xs font-medium text-[#EF4444]">
                  {fieldErrors.fullName}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="issue-dob"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Ngày sinh (DD/MM/YYYY) <span className="text-[#EF4444]">*</span>
              </label>
              <input
                id="issue-dob"
                type="text"
                value={dob}
                disabled={disabled}
                placeholder="15/08/2000"
                onChange={(e) => {
                  setDob(e.target.value);
                  clearFieldError("dob");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3.5 text-sm text-[#0F172A] transition placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.dob
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {fieldErrors.dob && (
                <p className="mt-1 text-xs font-medium text-[#EF4444]">
                  {fieldErrors.dob}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="issue-id-number"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                CCCD / GPLX <span className="text-[#EF4444]">*</span>
              </label>
              <input
                id="issue-id-number"
                type="text"
                inputMode="numeric"
                value={idNumber}
                disabled={disabled}
                placeholder="9 hoặc 12 chữ số"
                onChange={(e) => {
                  setIdNumber(e.target.value);
                  clearFieldError("idNumber");
                }}
                className={`h-10 w-full rounded-xl border bg-white px-3.5 text-sm text-[#0F172A] transition placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.idNumber
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              {fieldErrors.idNumber && (
                <p className="mt-1 text-xs font-medium text-[#EF4444]">
                  {fieldErrors.idNumber}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="issue-puk"
                className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
              >
                Mã mở khóa (PUK) <span className="text-[#EF4444]">*</span>
              </label>
              <div className="flex gap-2">
                <div className="relative min-w-0 flex-1">
                  <input
                    id="issue-puk"
                    type={showPuk ? "text" : "password"}
                    inputMode="numeric"
                    maxLength={8}
                    value={puk}
                    disabled={disabled}
                    placeholder="8 chữ số"
                    onChange={(e) => {
                      setPuk(e.target.value.replace(/\D/g, "").slice(0, 8));
                      clearFieldError("puk");
                    }}
                    className={`h-10 w-full rounded-xl border bg-white pr-9 pl-3.5 font-mono text-sm tracking-wider text-[#0F172A] transition placeholder:font-sans placeholder:tracking-normal placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                      fieldErrors.puk
                        ? "border-[#EF4444] focus:border-[#EF4444]"
                        : "border-[#E2E8F0] focus:border-[#00B5AD]"
                    }`}
                  />
                  <button
                    type="button"
                    aria-label={showPuk ? "Ẩn mã PUK" : "Hiện mã PUK"}
                    onClick={() => setShowPuk((v) => !v)}
                    className="absolute top-1/2 right-2.5 -translate-y-1/2 rounded-md p-1 text-[#64748B] hover:text-[#007F79]"
                  >
                    {showPuk ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
                  </button>
                </div>
                <button
                  type="button"
                  disabled={disabled}
                  onClick={() => {
                    setPuk(generateRandomPuk());
                    clearFieldError("puk");
                  }}
                  className="inline-flex h-10 shrink-0 items-center gap-1.5 rounded-xl border border-[#00B5AD]/40 bg-[#E6F8F7] px-3 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-60"
                >
                  <Sparkles className="h-3.5 w-3.5" />
                  <span>Tạo mã ngẫu nhiên</span>
                </button>
              </div>
              {fieldErrors.puk && (
                <p className="mt-1 text-xs font-medium text-[#EF4444]">
                  {fieldErrors.puk}
                </p>
              )}
            </div>

            <div className="pt-2 sm:col-span-2">
              <button
                type="submit"
                disabled={disabled}
                className="inline-flex h-11 items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-6 text-sm font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-60"
              >
                {submitting ? (
                  <>
                    <Loader2 className="h-4 w-4 animate-spin" />
                    <span>Đang phát hành thẻ...</span>
                  </>
                ) : (
                  <>
                    <CreditCard className="h-4 w-4" />
                    <span>Phát hành thẻ thành viên</span>
                  </>
                )}
              </button>
            </div>
          </div>
        </div>
      </form>
    </section>
  );
}
