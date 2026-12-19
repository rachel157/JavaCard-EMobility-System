"use client";

import React, { useEffect, useState } from "react";
import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Eye,
  EyeOff,
  KeyRound,
  Loader2,
  ShieldCheck,
  User,
  X,
} from "lucide-react";
import { AvatarUploader } from "@/components/AvatarUploader";
import { ApiError, apiRequest, uploadStaffAvatar } from "@/lib/api";
import {
  validateFullName,
  validateOptionalDob,
  validateOptionalEmail,
  validateOptionalPhone,
  validatePassword,
} from "@/lib/validation";
import type { StaffUser } from "@/types/kiosk";

export interface StaffProfileModalProps {
  open: boolean;
  user: StaffUser;
  onClose: () => void;
  onUserUpdated: (updated: StaffUser) => void;
}

export function StaffProfileModal({
  open,
  user,
  onClose,
  onUserUpdated,
}: StaffProfileModalProps) {
  const [fullName, setFullName] = useState(user.fullName);
  const [dob, setDob] = useState(user.dob ?? "");
  const [phone, setPhone] = useState(user.phone ?? "");
  const [email, setEmail] = useState(user.email ?? "");
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [profileError, setProfileError] = useState<string | null>(null);
  const [profileSuccess, setProfileSuccess] = useState<string | null>(null);
  const [savingProfile, setSavingProfile] = useState(false);

  const [uploadingAvatar, setUploadingAvatar] = useState(false);
  const [avatarError, setAvatarError] = useState<string | null>(null);
  const [avatarSuccess, setAvatarSuccess] = useState<string | null>(null);

  const [passwordOpen, setPasswordOpen] = useState(false);
  const [oldPassword, setOldPassword] = useState("");
  const [newPassword, setNewPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [showPasswords, setShowPasswords] = useState(false);
  const [passwordFieldErrors, setPasswordFieldErrors] = useState<
    Record<string, string>
  >({});
  const [passwordError, setPasswordError] = useState<string | null>(null);
  const [passwordSuccess, setPasswordSuccess] = useState<string | null>(null);
  const [savingPassword, setSavingPassword] = useState(false);

  useEffect(() => {
    if (open) {
      setFullName(user.fullName);
      setDob(user.dob ?? "");
      setPhone(user.phone ?? "");
      setEmail(user.email ?? "");
      setFieldErrors({});
      setProfileError(null);
      setProfileSuccess(null);
      setAvatarError(null);
      setAvatarSuccess(null);
      setPasswordError(null);
      setPasswordSuccess(null);
      setPasswordFieldErrors({});
    }
  }, [open, user]);

  if (!open) {
    return null;
  }

  function clearFieldError(field: string) {
    setFieldErrors((prev) => {
      if (!prev[field]) return prev;
      const next = { ...prev };
      delete next[field];
      return next;
    });
  }

  function clearPasswordFieldError(field: string) {
    setPasswordFieldErrors((prev) => {
      if (!prev[field]) return prev;
      const next = { ...prev };
      delete next[field];
      return next;
    });
  }

  async function handleAvatarSelect(file: File) {
    setAvatarError(null);
    setAvatarSuccess(null);
    setUploadingAvatar(true);
    try {
      const updated = await uploadStaffAvatar(file);
      onUserUpdated(updated);
      setAvatarSuccess("Đã cập nhật ảnh đại diện lên Cloudflare R2.");
    } catch (err) {
      setAvatarError(
        err instanceof ApiError
          ? err.message
          : "Không thể tải ảnh đại diện. Vui lòng thử lại."
      );
    } finally {
      setUploadingAvatar(false);
    }
  }

  async function handleSaveProfile(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setProfileError(null);
    setProfileSuccess(null);

    const errors: Record<string, string> = {};
    const nameErr = validateFullName(fullName);
    if (nameErr) errors.fullName = nameErr;
    const dobErr = validateOptionalDob(dob);
    if (dobErr) errors.dob = dobErr;
    const phoneErr = validateOptionalPhone(phone);
    if (phoneErr) errors.phone = phoneErr;
    const emailErr = validateOptionalEmail(email);
    if (emailErr) errors.email = emailErr;

    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors({});
    setSavingProfile(true);
    try {
      const updated = await apiRequest<StaffUser>(
        "admin",
        "PUT",
        "/api/staff/profile",
        {
          fullName: fullName.trim(),
          dob: dob.trim() || null,
          phone: phone.trim() || null,
          email: email.trim() || null,
        }
      );
      onUserUpdated(updated);
      setProfileSuccess("Đã cập nhật hồ sơ cá nhân thành công.");
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
        }
        setProfileError(err.message);
      } else {
        setProfileError("Không thể cập nhật hồ sơ. Vui lòng thử lại.");
      }
    } finally {
      setSavingProfile(false);
    }
  }

  async function handleChangePassword(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPasswordError(null);
    setPasswordSuccess(null);

    const errors: Record<string, string> = {};
    const oldErr = validatePassword(oldPassword);
    if (oldErr) errors.oldPassword = oldErr;
    const newErr = validatePassword(newPassword);
    if (newErr) errors.newPassword = newErr;
    if (!newErr && oldPassword === newPassword) {
      errors.newPassword = "Mật khẩu mới không được trùng với mật khẩu hiện tại.";
    }
    if (confirmPassword !== newPassword) {
      errors.confirmPassword = "Mật khẩu xác nhận không khớp.";
    }

    if (Object.keys(errors).length > 0) {
      setPasswordFieldErrors(errors);
      return;
    }

    setPasswordFieldErrors({});
    setSavingPassword(true);
    try {
      await apiRequest<boolean>(
        "admin",
        "POST",
        "/api/staff/profile/change-password",
        { oldPassword, newPassword }
      );
      setOldPassword("");
      setNewPassword("");
      setConfirmPassword("");
      setPasswordSuccess("Đã đổi mật khẩu tài khoản thành công.");
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
          setPasswordFieldErrors(err.fieldErrors);
        }
        setPasswordError(err.message);
      } else {
        setPasswordError("Không thể đổi mật khẩu. Vui lòng thử lại.");
      }
    } finally {
      setSavingPassword(false);
    }
  }

  const roleLabel = user.role === "ADMIN" ? "Quản trị viên" : "Nhân viên quầy";
  const stationLabel = user.stationName
    ? user.stationCode
      ? `${user.stationName} (${user.stationCode})`
      : user.stationName
    : "Toàn hệ thống";

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-[#0F172A]/50 p-4 backdrop-blur-xs"
      role="dialog"
      aria-modal="true"
      aria-labelledby="staff-profile-modal-title"
    >
      <div className="max-h-[90vh] w-full max-w-lg overflow-y-auto rounded-3xl border border-[#E2E8F0] bg-white shadow-2xl">
        <div className="sticky top-0 z-10 flex items-center justify-between border-b border-[#E2E8F0] bg-white/95 px-6 py-4 backdrop-blur-xs">
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#007F79]">
              <User className="h-4 w-4" />
            </span>
            <div>
              <h2
                id="staff-profile-modal-title"
                className="text-base font-bold text-[#0F172A]"
              >
                Hồ sơ cá nhân
              </h2>
              <p className="text-xs text-[#64748B]">
                Quản lý thông tin tài khoản vận hành Xanh-SM
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label="Đóng"
            className="flex h-8 w-8 items-center justify-center rounded-xl text-[#64748B] transition hover:bg-[#F1F5F9] hover:text-[#0F172A]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="space-y-5 p-6">
          {/* Avatar + Read-only identity */}
          <div className="flex flex-col items-center gap-4 rounded-2xl border border-[#E2E8F0] bg-[#F8FAFC] p-4 sm:flex-row sm:items-start">
            <div className="shrink-0">
              <AvatarUploader
                currentImageUrl={user.avatarUrl}
                fullName={user.fullName}
                size="md"
                uploading={uploadingAvatar}
                onSelect={(file) => void handleAvatarSelect(file)}
              />
            </div>

            <div className="min-w-0 flex-1 space-y-2 text-center sm:text-left">
              <div className="flex flex-wrap items-center justify-center gap-2 sm:justify-start">
                <span className="inline-flex items-center gap-1 rounded-full bg-[#E6F8F7] px-2.5 py-0.5 text-[11px] font-semibold text-[#007F79]">
                  <ShieldCheck className="h-3 w-3" />
                  {roleLabel}
                </span>
                {user.staffCode && (
                  <span className="rounded-full border border-[#E2E8F0] bg-white px-2.5 py-0.5 font-mono text-[11px] font-semibold text-[#334155]">
                    {user.staffCode}
                  </span>
                )}
              </div>

              <div className="grid grid-cols-1 gap-1.5 text-xs">
                <div>
                  <span className="text-[#64748B]">Tên đăng nhập: </span>
                  <span className="font-mono font-semibold text-[#0F172A]">
                    {user.username}
                  </span>
                </div>
                <div>
                  <span className="text-[#64748B]">Trạm phụ trách: </span>
                  <span className="font-semibold text-[#0F172A]">
                    {stationLabel}
                  </span>
                </div>
              </div>

              {avatarSuccess && (
                <p className="flex items-center justify-center gap-1 text-xs font-medium text-[#047857] sm:justify-start">
                  <CheckCircle2 className="h-3.5 w-3.5 shrink-0" />
                  <span>{avatarSuccess}</span>
                </p>
              )}
              {avatarError && (
                <p className="flex items-start justify-center gap-1 text-xs font-medium text-[#B91C1C] sm:justify-start">
                  <AlertCircle className="mt-0.5 h-3.5 w-3.5 shrink-0" />
                  <span>{avatarError}</span>
                </p>
              )}
            </div>
          </div>

          {/* Editable Profile Form */}
          <form onSubmit={handleSaveProfile} noValidate className="space-y-3.5">
            {profileSuccess && (
              <div
                role="status"
                className="flex items-center gap-2 rounded-2xl border border-[#A7F3D0] bg-[#ECFDF5] px-3.5 py-2.5 text-xs font-medium text-[#047857]"
              >
                <CheckCircle2 className="h-4 w-4 shrink-0" />
                <span>{profileSuccess}</span>
              </div>
            )}

            {profileError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-2xl border border-[#FECACA] bg-[#FEF2F2] px-3.5 py-2.5 text-xs text-[#B91C1C]"
              >
                <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                <span>{profileError}</span>
              </div>
            )}

            <div className="grid grid-cols-1 gap-3.5 sm:grid-cols-2">
              <div className="sm:col-span-2">
                <label
                  htmlFor="staff-profile-fullname"
                  className="mb-1 block text-xs font-semibold text-[#334155]"
                >
                  Họ và tên <span className="text-[#EF4444]">*</span>
                </label>
                <input
                  id="staff-profile-fullname"
                  type="text"
                  value={fullName}
                  onChange={(e) => {
                    setFullName(e.target.value);
                    clearFieldError("fullName");
                  }}
                  placeholder="Nguyễn Văn An"
                  className={`w-full rounded-xl border bg-[#F8FAFC] px-3.5 py-2 text-sm text-[#0F172A] outline-none transition focus:bg-white ${
                    fieldErrors.fullName
                      ? "border-[#EF4444] focus:border-[#EF4444]"
                      : "border-[#E2E8F0] focus:border-[#00B5AD]"
                  }`}
                />
                {fieldErrors.fullName && (
                  <p className="mt-1 text-xs font-medium text-[#DC2626]">
                    {fieldErrors.fullName}
                  </p>
                )}
              </div>

              <div>
                <label
                  htmlFor="staff-profile-dob"
                  className="mb-1 block text-xs font-semibold text-[#334155]"
                >
                  Ngày sinh (DD/MM/YYYY)
                </label>
                <input
                  id="staff-profile-dob"
                  type="text"
                  value={dob}
                  onChange={(e) => {
                    setDob(e.target.value);
                    clearFieldError("dob");
                  }}
                  placeholder="15/06/1995"
                  className={`w-full rounded-xl border bg-[#F8FAFC] px-3.5 py-2 text-sm text-[#0F172A] outline-none transition focus:bg-white ${
                    fieldErrors.dob
                      ? "border-[#EF4444] focus:border-[#EF4444]"
                      : "border-[#E2E8F0] focus:border-[#00B5AD]"
                  }`}
                />
                {fieldErrors.dob && (
                  <p className="mt-1 text-xs font-medium text-[#DC2626]">
                    {fieldErrors.dob}
                  </p>
                )}
              </div>

              <div>
                <label
                  htmlFor="staff-profile-phone"
                  className="mb-1 block text-xs font-semibold text-[#334155]"
                >
                  Số điện thoại
                </label>
                <input
                  id="staff-profile-phone"
                  type="tel"
                  value={phone}
                  onChange={(e) => {
                    setPhone(e.target.value);
                    clearFieldError("phone");
                  }}
                  placeholder="0912345678"
                  className={`w-full rounded-xl border bg-[#F8FAFC] px-3.5 py-2 text-sm text-[#0F172A] outline-none transition focus:bg-white ${
                    fieldErrors.phone
                      ? "border-[#EF4444] focus:border-[#EF4444]"
                      : "border-[#E2E8F0] focus:border-[#00B5AD]"
                  }`}
                />
                {fieldErrors.phone && (
                  <p className="mt-1 text-xs font-medium text-[#DC2626]">
                    {fieldErrors.phone}
                  </p>
                )}
              </div>

              <div className="sm:col-span-2">
                <label
                  htmlFor="staff-profile-email"
                  className="mb-1 block text-xs font-semibold text-[#334155]"
                >
                  Email công việc
                </label>
                <input
                  id="staff-profile-email"
                  type="email"
                  value={email}
                  onChange={(e) => {
                    setEmail(e.target.value);
                    clearFieldError("email");
                  }}
                  placeholder="nhanvien@xanhsm.vn"
                  className={`w-full rounded-xl border bg-[#F8FAFC] px-3.5 py-2 text-sm text-[#0F172A] outline-none transition focus:bg-white ${
                    fieldErrors.email
                      ? "border-[#EF4444] focus:border-[#EF4444]"
                      : "border-[#E2E8F0] focus:border-[#00B5AD]"
                  }`}
                />
                {fieldErrors.email && (
                  <p className="mt-1 text-xs font-medium text-[#DC2626]">
                    {fieldErrors.email}
                  </p>
                )}
              </div>
            </div>

            <div className="flex justify-end gap-2 pt-1">
              <button
                type="button"
                onClick={onClose}
                disabled={savingProfile}
                className="rounded-xl border border-[#E2E8F0] bg-white px-4 py-2 text-xs font-semibold text-[#475569] transition hover:bg-[#F8FAFC] disabled:opacity-60"
              >
                Đóng
              </button>
              <button
                type="submit"
                disabled={savingProfile}
                className="inline-flex items-center gap-1.5 rounded-xl bg-[#00B5AD] px-5 py-2 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:opacity-60"
              >
                {savingProfile && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                <span>{savingProfile ? "Đang lưu..." : "Lưu thông tin"}</span>
              </button>
            </div>
          </form>

          {/* Collapsible Change Password */}
          <div className="overflow-hidden rounded-2xl border border-[#E2E8F0]">
            <button
              type="button"
              onClick={() => {
                setPasswordOpen((v) => !v);
                setPasswordError(null);
                setPasswordSuccess(null);
              }}
              className="flex w-full items-center justify-between gap-2 bg-[#F8FAFC] px-4 py-3 text-left transition hover:bg-[#F1F5F9]"
            >
              <div className="flex items-center gap-2">
                <KeyRound className="h-4 w-4 text-[#007F79]" />
                <span className="text-xs font-bold text-[#0F172A]">
                  Đổi mật khẩu đăng nhập
                </span>
              </div>
              {passwordOpen ? (
                <ChevronUp className="h-4 w-4 text-[#64748B]" />
              ) : (
                <ChevronDown className="h-4 w-4 text-[#64748B]" />
              )}
            </button>

            {passwordOpen && (
              <form
                onSubmit={handleChangePassword}
                noValidate
                className="space-y-3 border-t border-[#E2E8F0] p-4"
              >
                {passwordSuccess && (
                  <div
                    role="status"
                    className="flex items-center gap-2 rounded-xl border border-[#A7F3D0] bg-[#ECFDF5] px-3 py-2 text-xs font-medium text-[#047857]"
                  >
                    <CheckCircle2 className="h-4 w-4 shrink-0" />
                    <span>{passwordSuccess}</span>
                  </div>
                )}

                {passwordError && (
                  <div
                    role="alert"
                    className="flex items-start gap-2 rounded-xl border border-[#FECACA] bg-[#FEF2F2] px-3 py-2 text-xs text-[#B91C1C]"
                  >
                    <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                    <span>{passwordError}</span>
                  </div>
                )}

                {[
                  {
                    id: "staff-old-pass",
                    label: "Mật khẩu hiện tại",
                    value: oldPassword,
                    onChange: (v: string) => {
                      setOldPassword(v);
                      clearPasswordFieldError("oldPassword");
                    },
                    error: passwordFieldErrors.oldPassword,
                  },
                  {
                    id: "staff-new-pass",
                    label: "Mật khẩu mới",
                    value: newPassword,
                    onChange: (v: string) => {
                      setNewPassword(v);
                      clearPasswordFieldError("newPassword");
                    },
                    error: passwordFieldErrors.newPassword,
                  },
                  {
                    id: "staff-confirm-pass",
                    label: "Xác nhận mật khẩu mới",
                    value: confirmPassword,
                    onChange: (v: string) => {
                      setConfirmPassword(v);
                      clearPasswordFieldError("confirmPassword");
                    },
                    error: passwordFieldErrors.confirmPassword,
                  },
                ].map((item) => (
                  <div key={item.id}>
                    <label
                      htmlFor={item.id}
                      className="mb-1 block text-xs font-semibold text-[#334155]"
                    >
                      {item.label}
                    </label>
                    <div className="relative">
                      <input
                        id={item.id}
                        type={showPasswords ? "text" : "password"}
                        value={item.value}
                        onChange={(e) => item.onChange(e.target.value)}
                        placeholder="••••••••"
                        className={`w-full rounded-xl border bg-[#F8FAFC] py-2 pl-3.5 pr-10 text-sm text-[#0F172A] outline-none transition focus:bg-white ${
                          item.error
                            ? "border-[#EF4444] focus:border-[#EF4444]"
                            : "border-[#E2E8F0] focus:border-[#00B5AD]"
                        }`}
                      />
                      <button
                        type="button"
                        onClick={() => setShowPasswords((v) => !v)}
                        aria-label={showPasswords ? "Ẩn mật khẩu" : "Hiện mật khẩu"}
                        className="absolute right-3 top-1/2 -translate-y-1/2 text-[#64748B] hover:text-[#0F172A]"
                      >
                        {showPasswords ? (
                          <EyeOff className="h-4 w-4" />
                        ) : (
                          <Eye className="h-4 w-4" />
                        )}
                      </button>
                    </div>
                    {item.error && (
                      <p className="mt-1 text-xs font-medium text-[#DC2626]">
                        {item.error}
                      </p>
                    )}
                  </div>
                ))}

                <button
                  type="submit"
                  disabled={savingPassword}
                  className="flex w-full items-center justify-center gap-1.5 rounded-xl bg-[#0F172A] px-4 py-2 text-xs font-semibold text-white transition hover:bg-[#1E293B] disabled:opacity-60"
                >
                  {savingPassword && (
                    <Loader2 className="h-3.5 w-3.5 animate-spin" />
                  )}
                  <span>
                    {savingPassword ? "Đang cập nhật..." : "Cập nhật mật khẩu"}
                  </span>
                </button>
              </form>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
