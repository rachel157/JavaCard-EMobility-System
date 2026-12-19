"use client";

import React, { useEffect, useState } from "react";
import {
  AlertCircle,
  BadgeCheck,
  Calendar,
  Check,
  CreditCard,
  IdCard,
  Loader2,
  LogOut,
  Pencil,
  RefreshCw,
  User,
  X,
} from "lucide-react";
import { AvatarUploader } from "@/components/AvatarUploader";
import { ApiError } from "@/lib/api";
import {
  validateDob,
  validateFullName,
  validateIdNumber,
} from "@/lib/validation";
import type { CardStatus, CustomerInfo } from "@/types/kiosk";

export interface MemberProfilePanelProps {
  card: CardStatus;
  info: CustomerInfo | null;
  avatarVersion: number;
  busy?: boolean;
  onRefresh: () => Promise<void>;
  onLogout: () => Promise<void>;
  onSaveProfile: (
    payload: {
      customerId: string;
      fullName: string;
      dob: string;
      idNumber: string;
    },
    avatarFile: File | null
  ) => Promise<void>;
}

function getInitials(fullName?: string): string {
  const cleaned = (fullName ?? "").trim();
  if (!cleaned) return "KH";
  const parts = cleaned.split(/\s+/);
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

function getTierBadgeStyle(tier: number): string {
  if (tier === 2) {
    return "bg-[#FEF3C7] text-[#92400E] border-[#F59E0B]/40";
  }
  if (tier === 1) {
    return "bg-[#E6F8F7] text-[#007F79] border-[#00B5AD]/35";
  }
  return "bg-[#F1F5F9] text-[#334155] border-[#CBD5E1]";
}

export function MemberProfilePanel({
  card,
  info,
  avatarVersion,
  busy = false,
  onRefresh,
  onLogout,
  onSaveProfile,
}: MemberProfilePanelProps) {
  const [isEditing, setIsEditing] = useState(false);
  const [fullName, setFullName] = useState(info?.fullName ?? "");
  const [dob, setDob] = useState(info?.dob ?? "");
  const [idNumber, setIdNumber] = useState(info?.idNumber ?? "");
  const [selectedAvatarFile, setSelectedAvatarFile] = useState<File | null>(
    null
  );
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const [avatarImgError, setAvatarImgError] = useState(false);

  const avatarUrl =
    card.avatarUrl ||
    (card.hasAvatar
      ? `/api/avatar?uid=${encodeURIComponent(card.cardUid)}&v=${avatarVersion}`
      : null);

  useEffect(() => {
    setAvatarImgError(false);
  }, [card.cardUid, card.hasAvatar, card.avatarUrl, avatarVersion]);

  useEffect(() => {
    setIsEditing(false);
    setSelectedAvatarFile(null);
    setFieldErrors({});
    setFormError(null);
  }, [card.cardUid]);

  function startEdit() {
    setFullName(info?.fullName ?? "");
    setDob(info?.dob ?? "");
    setIdNumber(info?.idNumber ?? "");
    setSelectedAvatarFile(null);
    setFieldErrors({});
    setFormError(null);
    setIsEditing(true);
  }

  function cancelEdit() {
    setFullName(info?.fullName ?? "");
    setDob(info?.dob ?? "");
    setIdNumber(info?.idNumber ?? "");
    setSelectedAvatarFile(null);
    setFieldErrors({});
    setFormError(null);
    setIsEditing(false);
  }

  async function handleSave(event: React.FormEvent) {
    event.preventDefault();
    setFormError(null);

    const nextErrors: Record<string, string> = {};
    const errName = validateFullName(fullName);
    const errDob = validateDob(dob);
    const errId = validateIdNumber(idNumber);

    if (errName) nextErrors.fullName = errName;
    if (errDob) nextErrors.dob = errDob;
    if (errId) nextErrors.idNumber = errId;

    setFieldErrors(nextErrors);
    if (Object.keys(nextErrors).length > 0) {
      return;
    }

    setSaving(true);
    try {
      await onSaveProfile(
        {
          customerId: info?.customerId ?? "",
          fullName: fullName.trim(),
          dob: dob.trim(),
          idNumber: idNumber.trim(),
        },
        selectedAvatarFile
      );
      setSelectedAvatarFile(null);
      setFieldErrors({});
      setIsEditing(false);
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
        } else {
          setFormError(err.message);
        }
      } else {
        setFormError("Không thể lưu thông tin. Vui lòng thử lại.");
      }
    } finally {
      setSaving(false);
    }
  }

  const displayName = info?.fullName || "Thành viên Xanh-SM";
  const tierName = info?.tierName || card.tierName || "Thường";
  const tier = info?.tier ?? card.tier ?? 0;
  const discountPercent = info?.discountPercent ?? card.discountPercent ?? 0;
  const isActionDisabled = busy || saving;

  return (
    <div className="space-y-5">
      {/* Member Summary Card */}
      <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs sm:p-6">
        <div className="flex flex-col gap-5 sm:flex-row sm:items-center sm:justify-between">
          <div className="flex items-center gap-4">
            <div className="relative flex h-20 w-20 shrink-0 items-center justify-center overflow-hidden rounded-full border-2 border-[#00B5AD]/30 bg-[#E6F8F7] text-xl font-bold text-[#007F79] shadow-xs">
              {avatarUrl && !avatarImgError ? (
                // eslint-disable-next-line @next/next/no-img-element
                <img
                  src={avatarUrl}
                  alt={`Ảnh đại diện của ${displayName}`}
                  onError={() => setAvatarImgError(true)}
                  className="h-full w-full object-cover"
                />
              ) : (
                <span>{getInitials(displayName)}</span>
              )}
            </div>

            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-2">
                <h2 className="truncate text-xl font-bold text-[#0F172A]">
                  {displayName}
                </h2>
                <span
                  className={`inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-xs font-semibold ${getTierBadgeStyle(tier)}`}
                >
                  <BadgeCheck className="h-3.5 w-3.5" />
                  <span>{tierName}</span>
                  {discountPercent > 0 && <span>(-{discountPercent}%)</span>}
                </span>
              </div>

              <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-1.5 text-xs text-[#475569]">
                <span className="inline-flex items-center gap-1.5">
                  <CreditCard className="h-3.5 w-3.5 text-[#00B5AD]" />
                  <span>
                    Mã KH:{" "}
                    <strong className="font-semibold text-[#0F172A]">
                      {info?.customerId || "—"}
                    </strong>
                  </span>
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <Calendar className="h-3.5 w-3.5 text-[#00B5AD]" />
                  <span>
                    Ngày sinh:{" "}
                    <strong className="font-semibold text-[#0F172A]">
                      {info?.dob || "—"}
                    </strong>
                  </span>
                </span>
                <span className="inline-flex items-center gap-1.5">
                  <IdCard className="h-3.5 w-3.5 text-[#00B5AD]" />
                  <span>
                    CCCD / GPLX:{" "}
                    <strong className="font-semibold text-[#0F172A]">
                      {info?.idNumber || "—"}
                    </strong>
                  </span>
                </span>
              </div>
            </div>
          </div>

          <div className="flex flex-wrap items-center gap-2 sm:shrink-0">
            <button
              type="button"
              disabled={isActionDisabled}
              onClick={() => void onRefresh()}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#E2E8F0] bg-white px-3.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:bg-[#F0FBFA] hover:text-[#007F79] disabled:opacity-60"
            >
              <RefreshCw className="h-3.5 w-3.5" />
              <span>Làm mới</span>
            </button>
            <button
              type="button"
              disabled={isActionDisabled}
              onClick={() => void onLogout()}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 text-xs font-semibold text-[#EF4444] transition hover:bg-[#FEE2E2] disabled:opacity-60"
            >
              <LogOut className="h-3.5 w-3.5" />
              <span>Đăng xuất</span>
            </button>
          </div>
        </div>
      </div>

      {/* Personal Info Card (View vs Edit Mode) */}
      <div className="rounded-2xl border border-[#E2E8F0] bg-white p-5 shadow-xs sm:p-6">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#E2E8F0] pb-4">
          <div className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
              <User className="h-4 w-4" />
            </div>
            <div>
              <h3 className="text-base font-bold text-[#0F172A]">
                {isEditing ? "Chỉnh sửa thông tin cá nhân" : "Thông tin cá nhân"}
              </h3>
              <p className="text-xs text-[#64748B]">
                {isEditing
                  ? "Cập nhật họ tên, ngày sinh, số giấy tờ và ảnh đại diện lưu trên thẻ."
                  : "Thông tin thành viên được lưu an toàn trên thẻ Xanh-SM."}
              </p>
            </div>
          </div>

          {!isEditing && (
            <button
              type="button"
              disabled={isActionDisabled}
              onClick={startEdit}
              className="inline-flex h-9 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-4 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-60"
            >
              <Pencil className="h-3.5 w-3.5" />
              <span>Sửa thông tin</span>
            </button>
          )}
        </div>

        {!isEditing ? (
          <div className="mt-5 grid grid-cols-1 gap-4 sm:grid-cols-2">
            <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
              <p className="text-xs font-medium text-[#64748B]">Họ và tên</p>
              <p className="mt-1 text-sm font-semibold text-[#0F172A]">
                {info?.fullName || "Chưa cập nhật"}
              </p>
            </div>

            <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
              <p className="text-xs font-medium text-[#64748B]">Mã khách hàng</p>
              <p className="mt-1 text-sm font-semibold text-[#0F172A]">
                {info?.customerId || "—"}
              </p>
            </div>

            <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
              <p className="text-xs font-medium text-[#64748B]">Ngày sinh</p>
              <p className="mt-1 text-sm font-semibold text-[#0F172A]">
                {info?.dob || "Chưa cập nhật"}
              </p>
            </div>

            <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
              <p className="text-xs font-medium text-[#64748B]">CCCD / GPLX</p>
              <p className="mt-1 text-sm font-semibold text-[#0F172A]">
                {info?.idNumber || "Chưa cập nhật"}
              </p>
            </div>

            <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
              <p className="text-xs font-medium text-[#64748B]">Gói thành viên</p>
              <p className="mt-1 text-sm font-semibold text-[#0F172A]">
                {tierName}
                {discountPercent > 0
                  ? ` (Ưu đãi ${discountPercent}% cước thuê xe)`
                  : " (Giá chuẩn)"}
              </p>
            </div>

            <div className="rounded-xl border border-[#E2E8F0] bg-[#F5F7F9]/70 px-4 py-3">
              <p className="text-xs font-medium text-[#64748B]">Ảnh đại diện</p>
              <p className="mt-1 text-sm font-semibold text-[#0F172A]">
                {card.hasAvatar ? "Đã lưu ảnh trên thẻ" : "Chưa có ảnh đại diện"}
              </p>
            </div>
          </div>
        ) : (
          <form onSubmit={handleSave} className="mt-5 space-y-6" noValidate>
            {formError && (
              <div className="flex items-start gap-2.5 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] p-3.5 text-sm text-[#991B1B]">
                <AlertCircle className="mt-0.5 h-4 w-4 shrink-0 text-[#EF4444]" />
                <span>{formError}</span>
              </div>
            )}

            <div className="flex flex-col items-center gap-6 md:flex-row md:items-start">
              <div className="flex w-full flex-col items-center rounded-2xl border border-[#E2E8F0] bg-[#F5F7F9]/70 p-5 md:w-56 md:shrink-0">
                <AvatarUploader
                  key={`${card.cardUid}-${isEditing}`}
                  currentImageUrl={avatarUrl}
                  fullName={fullName || displayName}
                  size="lg"
                  uploading={saving}
                  disabled={isActionDisabled}
                  onSelect={(file) => {
                    setSelectedAvatarFile(file);
                    setFormError(null);
                  }}
                />
                <p className="mt-3 text-center text-[11px] leading-relaxed text-[#64748B]">
                  Hỗ trợ ảnh JPG, PNG hoặc WebP (tối đa 5 MB).
                </p>
                {selectedAvatarFile && (
                  <span className="mt-2 inline-flex items-center gap-1 rounded-full bg-[#E6F8F7] px-2.5 py-0.5 text-[11px] font-semibold text-[#007F79]">
                    <Check className="h-3 w-3" />
                    <span>Đã chọn ảnh mới</span>
                  </span>
                )}
              </div>

              <div className="grid w-full flex-1 grid-cols-1 gap-4 sm:grid-cols-2">
                <div>
                  <label
                    htmlFor="profile-customer-id"
                    className="mb-1.5 block text-xs font-semibold text-[#475569]"
                  >
                    Mã khách hàng
                  </label>
                  <input
                    id="profile-customer-id"
                    type="text"
                    value={info?.customerId ?? ""}
                    readOnly
                    disabled
                    className="h-10 w-full cursor-not-allowed rounded-xl border border-[#E2E8F0] bg-[#F5F7F9] px-3.5 text-sm font-medium text-[#64748B]"
                  />
                  <p className="mt-1 text-[11px] text-[#64748B]">
                    Thông tin cố định theo thẻ thành viên.
                  </p>
                </div>

                <div>
                  <label
                    htmlFor="profile-tier"
                    className="mb-1.5 block text-xs font-semibold text-[#475569]"
                  >
                    Gói thành viên
                  </label>
                  <input
                    id="profile-tier"
                    type="text"
                    value={
                      discountPercent > 0
                        ? `${tierName} (Ưu đãi ${discountPercent}%)`
                        : tierName
                    }
                    readOnly
                    disabled
                    className="h-10 w-full cursor-not-allowed rounded-xl border border-[#E2E8F0] bg-[#F5F7F9] px-3.5 text-sm font-medium text-[#64748B]"
                  />
                  <p className="mt-1 text-[11px] text-[#64748B]">
                    Liên hệ quầy nhân viên để nâng hạng gói.
                  </p>
                </div>

                <div className="sm:col-span-2">
                  <label
                    htmlFor="profile-full-name"
                    className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
                  >
                    Họ và tên <span className="text-[#EF4444]">*</span>
                  </label>
                  <input
                    id="profile-full-name"
                    type="text"
                    value={fullName}
                    disabled={isActionDisabled}
                    onChange={(e) => {
                      setFullName(e.target.value);
                      setFieldErrors((prev) => {
                        const next = { ...prev };
                        delete next.fullName;
                        return next;
                      });
                      setFormError(null);
                    }}
                    placeholder="Ví dụ: Nguyễn Văn An"
                    className={`h-10 w-full rounded-xl border bg-white px-3.5 text-sm font-medium text-[#0F172A] transition focus:outline-none disabled:bg-[#F5F7F9] ${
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
                    htmlFor="profile-dob"
                    className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
                  >
                    Ngày sinh (DD/MM/YYYY) <span className="text-[#EF4444]">*</span>
                  </label>
                  <input
                    id="profile-dob"
                    type="text"
                    value={dob}
                    disabled={isActionDisabled}
                    onChange={(e) => {
                      setDob(e.target.value);
                      setFieldErrors((prev) => {
                        const next = { ...prev };
                        delete next.dob;
                        return next;
                      });
                      setFormError(null);
                    }}
                    placeholder="DD/MM/YYYY"
                    className={`h-10 w-full rounded-xl border bg-white px-3.5 text-sm font-medium text-[#0F172A] transition focus:outline-none disabled:bg-[#F5F7F9] ${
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
                    htmlFor="profile-id-number"
                    className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
                  >
                    CCCD / GPLX <span className="text-[#EF4444]">*</span>
                  </label>
                  <input
                    id="profile-id-number"
                    type="text"
                    inputMode="numeric"
                    value={idNumber}
                    disabled={isActionDisabled}
                    onChange={(e) => {
                      setIdNumber(e.target.value);
                      setFieldErrors((prev) => {
                        const next = { ...prev };
                        delete next.idNumber;
                        return next;
                      });
                      setFormError(null);
                    }}
                    placeholder="9 hoặc 12 chữ số"
                    className={`h-10 w-full rounded-xl border bg-white px-3.5 text-sm font-medium text-[#0F172A] transition focus:outline-none disabled:bg-[#F5F7F9] ${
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
              </div>
            </div>

            <div className="flex flex-wrap items-center justify-end gap-2.5 border-t border-[#E2E8F0] pt-4">
              <button
                type="button"
                disabled={isActionDisabled}
                onClick={cancelEdit}
                className="inline-flex h-10 items-center gap-1.5 rounded-xl border border-[#E2E8F0] bg-white px-4 text-sm font-semibold text-[#475569] transition hover:bg-[#F5F7F9] hover:text-[#0F172A] disabled:opacity-60"
              >
                <X className="h-4 w-4" />
                <span>Hủy</span>
              </button>
              <button
                type="submit"
                disabled={isActionDisabled}
                className="inline-flex h-10 items-center gap-1.5 rounded-xl bg-[#00B5AD] px-5 text-sm font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-60"
              >
                {saving ? (
                  <>
                    <Loader2 className="h-4 w-4 animate-spin" />
                    <span>Đang lưu...</span>
                  </>
                ) : (
                  <>
                    <Check className="h-4 w-4" />
                    <span>Lưu thay đổi</span>
                  </>
                )}
              </button>
            </div>
          </form>
        )}
      </div>
    </div>
  );
}
