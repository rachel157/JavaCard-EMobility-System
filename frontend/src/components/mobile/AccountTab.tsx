"use client";

import React, { useEffect, useState } from "react";
import {
  AlertCircle,
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  CreditCard,
  Eye,
  EyeOff,
  KeyRound,
  Loader2,
  Lock,
  LogOut,
  Pencil,
  ShieldCheck,
  User,
} from "lucide-react";
import { AvatarUploader } from "@/components/AvatarUploader";
import { ApiError, apiRequest, uploadCustomerAvatar } from "@/lib/api";
import {
  validateDob,
  validateFullName,
  validateOptionalEmail,
  validateCustomerPassword,
  validatePhone,
} from "@/lib/validation";
import type { CustomerAppOverview } from "@/types/kiosk";
import { formatCardUid, formatDateTime } from "./formatters";

interface AccountTabProps {
  overview: CustomerAppOverview;
  avatarVersion: number;
  onOverviewUpdated: (updated: CustomerAppOverview) => void;
  onLogout: () => Promise<void>;
}

export function AccountTab({
  overview,
  avatarVersion,
  onOverviewUpdated,
  onLogout,
}: AccountTabProps) {
  const { profile, cards } = overview;

  // Avatar upload state
  const [uploadingAvatar, setUploadingAvatar] = useState(false);
  const [avatarError, setAvatarError] = useState<string | null>(null);
  const [avatarSuccess, setAvatarSuccess] = useState<string | null>(null);

  // Profile edit state (defaults to read-only view mode)
  const [editingProfile, setEditingProfile] = useState(false);
  const [fullName, setFullName] = useState(profile.fullName);
  const [dob, setDob] = useState(profile.dob);
  const [phone, setPhone] = useState(profile.phone ?? "");
  const [email, setEmail] = useState(profile.email ?? "");
  const [profileFieldErrors, setProfileFieldErrors] = useState<
    Record<string, string>
  >({});
  const [profileError, setProfileError] = useState<string | null>(null);
  const [profileSuccess, setProfileSuccess] = useState<string | null>(null);
  const [savingProfile, setSavingProfile] = useState(false);

  // Change password state (collapsible)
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

  // Logout state
  const [loggingOut, setLoggingOut] = useState(false);

  useEffect(() => {
    if (!editingProfile) {
      setFullName(profile.fullName);
      setDob(profile.dob);
      setPhone(profile.phone ?? "");
      setEmail(profile.email ?? "");
    }
  }, [profile, editingProfile]);

  function startEditingProfile() {
    setFullName(profile.fullName);
    setDob(profile.dob);
    setPhone(profile.phone ?? "");
    setEmail(profile.email ?? "");
    setProfileFieldErrors({});
    setProfileError(null);
    setProfileSuccess(null);
    setEditingProfile(true);
  }

  function cancelEditingProfile() {
    setFullName(profile.fullName);
    setDob(profile.dob);
    setPhone(profile.phone ?? "");
    setEmail(profile.email ?? "");
    setProfileFieldErrors({});
    setProfileError(null);
    setEditingProfile(false);
  }

  function clearProfileFieldError(field: string) {
    setProfileFieldErrors((prev) => {
      if (!prev[field]) return prev;
      const next = { ...prev };
      delete next[field];
      return next;
    });
  }

  async function handleSaveProfile(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setProfileError(null);
    setProfileSuccess(null);

    const errors: Record<string, string> = {};
    const nameErr = validateFullName(fullName);
    if (nameErr) errors.fullName = nameErr;
    const dobErr = validateDob(dob);
    if (dobErr) errors.dob = dobErr;
    const phoneErr = validatePhone(phone);
    if (phoneErr) errors.phone = phoneErr;
    const emailErr = validateOptionalEmail(email);
    if (emailErr) errors.email = emailErr;

    if (Object.keys(errors).length > 0) {
      setProfileFieldErrors(errors);
      return;
    }

    setProfileFieldErrors({});
    setSavingProfile(true);
    try {
      const updated = await apiRequest<CustomerAppOverview>(
        "customer",
        "PUT",
        "/api/customer/profile",
        {
          fullName: fullName.trim(),
          dob: dob.trim(),
          phone: phone.trim(),
          email: email.trim() || null,
        }
      );
      onOverviewUpdated(updated);
      setEditingProfile(false);
      setProfileSuccess("Đã cập nhật thông tin cá nhân thành công.");
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
          setProfileFieldErrors(err.fieldErrors);
        }
        setProfileError(err.message);
      } else {
        setProfileError("Không thể cập nhật hồ sơ. Vui lòng thử lại.");
      }
    } finally {
      setSavingProfile(false);
    }
  }

  function clearPasswordFieldError(field: string) {
    setPasswordFieldErrors((prev) => {
      if (!prev[field]) return prev;
      const next = { ...prev };
      delete next[field];
      return next;
    });
  }

  async function handleChangePassword(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setPasswordError(null);
    setPasswordSuccess(null);

    const errors: Record<string, string> = {};
    // Current password: presence only (legacy accounts may predate the 8+ letter/digit rule).
    if (!oldPassword) errors.oldPassword = "Vui lòng nhập mật khẩu hiện tại.";
    const newErr = validateCustomerPassword(newPassword);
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
        "customer",
        "POST",
        "/api/customer/change-password",
        {
          oldPassword,
          newPassword,
        }
      );
      setOldPassword("");
      setNewPassword("");
      setConfirmPassword("");
      setPasswordSuccess("Đã đổi mật khẩu ứng dụng thành công.");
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

  async function handleAvatarSelect(file: File) {
    setAvatarError(null);
    setAvatarSuccess(null);
    setUploadingAvatar(true);
    try {
      const updated = await uploadCustomerAvatar(file);
      onOverviewUpdated(updated);
      setAvatarSuccess("Đã cập nhật ảnh đại diện thành công.");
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

  async function handleLogoutClick() {
    setLoggingOut(true);
    try {
      await onLogout();
    } finally {
      setLoggingOut(false);
    }
  }

  const currentAvatarUrl =
    profile.avatarUrl ||
    (profile.hasAvatar ? `/api/customer/avatar?v=${avatarVersion}` : null);

  return (
    <div className="space-y-4">
      {/* Avatar Upload Card */}
      <section className="rounded-3xl border border-[#E2E8F0] bg-white p-4 shadow-sm">
        <div className="flex flex-col items-center gap-2 text-center">
          <AvatarUploader
            currentImageUrl={currentAvatarUrl}
            fullName={profile.fullName}
            size="lg"
            uploading={uploadingAvatar}
            onSelect={(file) => void handleAvatarSelect(file)}
          />
          <div>
            <p className="text-sm font-bold text-[#0F172A]">
              {profile.fullName}
            </p>
            <p className="font-mono text-xs text-[#64748B]">
              {profile.customerCode}
            </p>
          </div>
          {avatarSuccess && (
            <p className="flex items-center gap-1 text-xs font-medium text-[#047857]">
              <CheckCircle2 className="h-3.5 w-3.5 shrink-0" />
              <span>{avatarSuccess}</span>
            </p>
          )}
          {avatarError && (
            <p className="flex items-center gap-1 text-xs font-medium text-[#B91C1C]">
              <AlertCircle className="h-3.5 w-3.5 shrink-0" />
              <span>{avatarError}</span>
            </p>
          )}
        </div>
      </section>

      {/* Profile Card (Read-only default -> Editable on button click) */}
      <section className="rounded-3xl border border-[#E2E8F0] bg-white p-4 shadow-sm">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <span className="flex h-9 w-9 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#007F79]">
              <User className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                Thông tin cá nhân
              </h2>
              <p className="text-[11px] text-[#64748B]">
                Hồ sơ thành viên Xanh-SM
              </p>
            </div>
          </div>

          {!editingProfile && (
            <button
              type="button"
              onClick={startEditingProfile}
              className="inline-flex items-center gap-1 rounded-2xl bg-[#E6F8F7] px-3 py-1.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D5F3F1]"
            >
              <Pencil className="h-3.5 w-3.5" />
              Sửa thông tin
            </button>
          )}
        </div>

        {profileSuccess && (
          <div
            role="status"
            className="mt-3 flex items-center gap-2 rounded-2xl border border-[#A7F3D0] bg-[#ECFDF5] px-3 py-2.5 text-xs font-medium text-[#047857]"
          >
            <CheckCircle2 className="h-4 w-4 shrink-0" />
            <span>{profileSuccess}</span>
          </div>
        )}

        {profileError && (
          <div
            role="alert"
            className="mt-3 flex items-start gap-2 rounded-2xl border border-[#FECACA] bg-[#FEF2F2] px-3 py-2.5 text-xs text-[#B91C1C]"
          >
            <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
            <span>{profileError}</span>
          </div>
        )}

        {!editingProfile ? (
          <dl className="mt-4 divide-y divide-[#F1F5F9] text-sm">
            <ProfileRow label="Mã khách hàng" value={profile.customerCode} mono />
            <ProfileRow label="CCCD / GPLX" value={profile.idNumber} mono />
            <ProfileRow label="Họ và tên" value={profile.fullName} />
            <ProfileRow label="Ngày sinh" value={profile.dob} />
            <ProfileRow label="Số điện thoại" value={profile.phone || "Chưa cập nhật"} />
            <ProfileRow label="Email" value={profile.email || "Chưa cập nhật"} />
          </dl>
        ) : (
          <form onSubmit={handleSaveProfile} noValidate className="mt-4 space-y-3">
            {/* Read-only locked identifiers */}
            <div className="grid grid-cols-2 gap-2.5 rounded-2xl bg-[#F8FAFC] p-3">
              <div>
                <p className="text-[11px] font-medium text-[#64748B]">
                  Mã khách hàng
                </p>
                <p className="mt-0.5 font-mono text-xs font-semibold text-[#334155]">
                  {profile.customerCode}
                </p>
              </div>
              <div>
                <p className="text-[11px] font-medium text-[#64748B]">
                  CCCD / GPLX
                </p>
                <p className="mt-0.5 font-mono text-xs font-semibold text-[#334155]">
                  {profile.idNumber}
                </p>
              </div>
            </div>

            <EditField
              id="profile-fullname"
              label="Họ và tên"
              value={fullName}
              onChange={(val) => {
                setFullName(val);
                clearProfileFieldError("fullName");
              }}
              placeholder="Nguyễn Văn An"
              error={profileFieldErrors.fullName}
            />

            <EditField
              id="profile-dob"
              label="Ngày sinh (DD/MM/YYYY)"
              value={dob}
              onChange={(val) => {
                setDob(val);
                clearProfileFieldError("dob");
              }}
              placeholder="15/06/1998"
              error={profileFieldErrors.dob}
            />

            <EditField
              id="profile-phone"
              label="Số điện thoại"
              value={phone}
              onChange={(val) => {
                setPhone(val);
                clearProfileFieldError("phone");
              }}
              placeholder="0912345678"
              inputMode="tel"
              error={profileFieldErrors.phone}
            />

            <EditField
              id="profile-email"
              label="Email (tùy chọn)"
              value={email}
              onChange={(val) => {
                setEmail(val);
                clearProfileFieldError("email");
              }}
              placeholder="email@xanhsm.vn"
              type="email"
              error={profileFieldErrors.email}
            />

            <div className="flex gap-2.5 pt-1">
              <button
                type="button"
                onClick={cancelEditingProfile}
                disabled={savingProfile}
                className="flex-1 rounded-2xl border border-[#E2E8F0] bg-white px-4 py-2.5 text-xs font-semibold text-[#475569] transition hover:bg-[#F8FAFC] disabled:opacity-60"
              >
                Hủy
              </button>
              <button
                type="submit"
                disabled={savingProfile}
                className="flex flex-1 items-center justify-center gap-1.5 rounded-2xl bg-[#00B5AD] px-4 py-2.5 text-xs font-semibold text-white shadow-sm transition hover:bg-[#009B94] disabled:opacity-60"
              >
                {savingProfile && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
                {savingProfile ? "Đang lưu..." : "Lưu thay đổi"}
              </button>
            </div>
          </form>
        )}
      </section>

      {/* Linked Cards Summary List */}
      <section className="rounded-3xl border border-[#E2E8F0] bg-white p-4 shadow-sm">
        <div className="flex items-center gap-2">
          <span className="flex h-9 w-9 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#007F79]">
            <CreditCard className="h-4 w-4" />
          </span>
          <div>
            <h2 className="text-sm font-bold text-[#0F172A]">
              Thẻ thành viên đã liên kết
            </h2>
            <p className="text-[11px] text-[#64748B]">
              {cards.length > 0
                ? `${cards.length} thẻ vật lý gắn với tài khoản`
                : "Chưa liên kết thẻ vật lý"}
            </p>
          </div>
        </div>

        {cards.length === 0 ? (
          <p className="mt-3 rounded-2xl bg-[#F8FAFC] px-3.5 py-3 text-xs leading-relaxed text-[#64748B]">
            Bạn chưa có thẻ vật lý nào. Hãy đến quầy nhân viên Xanh-SM gần nhất
            để nhận thẻ thành viên và liên kết tự động.
          </p>
        ) : (
          <div className="mt-3 space-y-2.5">
            {cards.map((card) => (
              <div
                key={card.cardUid}
                className="rounded-2xl border border-[#E2E8F0] bg-[#F8FAFC] p-3"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-mono text-xs font-bold text-[#0F172A]">
                    {formatCardUid(card.cardUid)}
                  </span>
                  <span className="rounded-full bg-[#E6F8F7] px-2.5 py-0.5 text-[11px] font-semibold text-[#007F79]">
                    {card.tierName} (-{card.discountPercent}%)
                  </span>
                </div>

                <div className="mt-2 flex flex-wrap items-center justify-between gap-2 text-[11px] text-[#64748B]">
                  <span className="inline-flex items-center gap-1 font-medium">
                    {card.status.toUpperCase() === "LOCKED" ? (
                      <>
                        <Lock className="h-3.5 w-3.5 text-[#DC2626]" />
                        <span className="text-[#DC2626]">Thẻ đang bị khóa</span>
                      </>
                    ) : card.pinLocked ? (
                      <>
                        <Lock className="h-3.5 w-3.5 text-[#DC2626]" />
                        <span className="text-[#DC2626]">PIN đang khóa</span>
                      </>
                    ) : card.hasPin ? (
                      <>
                        <ShieldCheck className="h-3.5 w-3.5 text-[#059669]" />
                        <span className="text-[#059669]">PIN hoạt động</span>
                      </>
                    ) : (
                      <span>Chưa kích hoạt PIN</span>
                    )}
                  </span>
                  {card.issuedAt && (
                    <span>Cấp ngày: {formatDateTime(card.issuedAt)}</span>
                  )}
                </div>
              </div>
            ))}
          </div>
        )}
      </section>

      {/* Collapsible Change App Password Card */}
      <section className="overflow-hidden rounded-3xl border border-[#E2E8F0] bg-white shadow-sm">
        <button
          type="button"
          onClick={() => {
            setPasswordOpen((v) => !v);
            setPasswordError(null);
            setPasswordSuccess(null);
          }}
          className="flex w-full items-center justify-between gap-2 p-4 text-left transition hover:bg-[#F8FAFC]"
        >
          <div className="flex items-center gap-2.5">
            <span className="flex h-9 w-9 items-center justify-center rounded-2xl bg-[#E6F8F7] text-[#007F79]">
              <KeyRound className="h-4 w-4" />
            </span>
            <div>
              <h2 className="text-sm font-bold text-[#0F172A]">
                Đổi mật khẩu ứng dụng
              </h2>
              <p className="text-[11px] text-[#64748B]">
                Cập nhật mật khẩu đăng nhập tài khoản App
              </p>
            </div>
          </div>
          <span className="rounded-xl bg-[#F5F7F9] p-1.5 text-[#64748B]">
            {passwordOpen ? (
              <ChevronUp className="h-4 w-4" />
            ) : (
              <ChevronDown className="h-4 w-4" />
            )}
          </span>
        </button>

        {passwordOpen && (
          <form
            onSubmit={handleChangePassword}
            noValidate
            className="space-y-3 border-t border-[#F1F5F9] px-4 pb-4 pt-3.5"
          >
            {passwordSuccess && (
              <div
                role="status"
                className="flex items-center gap-2 rounded-2xl border border-[#A7F3D0] bg-[#ECFDF5] px-3 py-2.5 text-xs font-medium text-[#047857]"
              >
                <CheckCircle2 className="h-4 w-4 shrink-0" />
                <span>{passwordSuccess}</span>
              </div>
            )}

            {passwordError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-2xl border border-[#FECACA] bg-[#FEF2F2] px-3 py-2.5 text-xs text-[#B91C1C]"
              >
                <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
                <span>{passwordError}</span>
              </div>
            )}

            <PasswordInput
              id="app-old-password"
              label="Mật khẩu hiện tại"
              value={oldPassword}
              onChange={(val) => {
                setOldPassword(val);
                clearPasswordFieldError("oldPassword");
              }}
              show={showPasswords}
              onToggleShow={() => setShowPasswords((v) => !v)}
              error={passwordFieldErrors.oldPassword}
            />

            <PasswordInput
              id="app-new-password"
              label="Mật khẩu mới"
              value={newPassword}
              onChange={(val) => {
                setNewPassword(val);
                clearPasswordFieldError("newPassword");
              }}
              show={showPasswords}
              onToggleShow={() => setShowPasswords((v) => !v)}
              error={passwordFieldErrors.newPassword}
            />

            <PasswordInput
              id="app-confirm-password"
              label="Xác nhận mật khẩu mới"
              value={confirmPassword}
              onChange={(val) => {
                setConfirmPassword(val);
                clearPasswordFieldError("confirmPassword");
              }}
              show={showPasswords}
              onToggleShow={() => setShowPasswords((v) => !v)}
              error={passwordFieldErrors.confirmPassword}
            />

            <button
              type="submit"
              disabled={savingPassword}
              className="flex w-full items-center justify-center gap-1.5 rounded-2xl bg-[#00B5AD] px-4 py-2.5 text-xs font-semibold text-white shadow-sm transition hover:bg-[#009B94] disabled:opacity-60"
            >
              {savingPassword && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              {savingPassword ? "Đang cập nhật..." : "Cập nhật mật khẩu"}
            </button>
          </form>
        )}
      </section>

      {/* Logout Button */}
      <button
        type="button"
        onClick={handleLogoutClick}
        disabled={loggingOut}
        className="flex w-full items-center justify-center gap-2 rounded-3xl border border-[#FECACA] bg-white px-4 py-3.5 text-sm font-semibold text-[#DC2626] shadow-sm transition hover:bg-[#FEF2F2] disabled:opacity-60"
      >
        {loggingOut ? (
          <Loader2 className="h-4 w-4 animate-spin" />
        ) : (
          <LogOut className="h-4 w-4" />
        )}
        {loggingOut ? "Đang đăng xuất..." : "Đăng xuất"}
      </button>
    </div>
  );
}

function ProfileRow({
  label,
  value,
  mono = false,
}: {
  label: string;
  value: string;
  mono?: boolean;
}) {
  return (
    <div className="flex items-center justify-between gap-3 py-2.5">
      <dt className="text-xs text-[#64748B]">{label}</dt>
      <dd
        className={`text-right text-xs font-semibold text-[#0F172A] ${
          mono ? "font-mono" : ""
        }`}
      >
        {value}
      </dd>
    </div>
  );
}

function EditField({
  id,
  label,
  value,
  onChange,
  placeholder,
  error,
  type = "text",
  inputMode,
}: {
  id: string;
  label: string;
  value: string;
  onChange: (value: string) => void;
  placeholder: string;
  error?: string;
  type?: string;
  inputMode?: React.HTMLAttributes<HTMLInputElement>["inputMode"];
}) {
  return (
    <div>
      <label
        htmlFor={id}
        className="mb-1 block text-xs font-semibold text-[#334155]"
      >
        {label}
      </label>
      <input
        id={id}
        type={type}
        inputMode={inputMode}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder={placeholder}
        aria-invalid={Boolean(error)}
        className={`w-full rounded-2xl border bg-[#F8FAFC] px-3.5 py-2.5 text-sm text-[#0F172A] outline-none transition focus:bg-white ${
          error
            ? "border-[#EF4444] focus:border-[#EF4444] focus:ring-2 focus:ring-[#EF4444]/15"
            : "border-[#E2E8F0] focus:border-[#00B5AD] focus:ring-2 focus:ring-[#00B5AD]/15"
        }`}
      />
      {error && (
        <p className="mt-1 text-xs font-medium text-[#DC2626]">{error}</p>
      )}
    </div>
  );
}

function PasswordInput({
  id,
  label,
  value,
  onChange,
  show,
  onToggleShow,
  error,
}: {
  id: string;
  label: string;
  value: string;
  onChange: (value: string) => void;
  show: boolean;
  onToggleShow: () => void;
  error?: string;
}) {
  return (
    <div>
      <label
        htmlFor={id}
        className="mb-1 block text-xs font-semibold text-[#334155]"
      >
        {label}
      </label>
      <div className="relative">
        <input
          id={id}
          type={show ? "text" : "password"}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          placeholder="••••••••"
          aria-invalid={Boolean(error)}
          className={`w-full rounded-2xl border bg-[#F8FAFC] py-2.5 pl-3.5 pr-10 text-sm text-[#0F172A] outline-none transition focus:bg-white ${
            error
              ? "border-[#EF4444] focus:border-[#EF4444] focus:ring-2 focus:ring-[#EF4444]/15"
              : "border-[#E2E8F0] focus:border-[#00B5AD] focus:ring-2 focus:ring-[#00B5AD]/15"
          }`}
        />
        <button
          type="button"
          onClick={onToggleShow}
          aria-label={show ? "Ẩn mật khẩu" : "Hiện mật khẩu"}
          className="absolute right-3 top-1/2 -translate-y-1/2 text-[#64748B] hover:text-[#0F172A]"
        >
          {show ? <EyeOff className="h-4 w-4" /> : <Eye className="h-4 w-4" />}
        </button>
      </div>
      {error && (
        <p className="mt-1 text-xs font-medium text-[#DC2626]">{error}</p>
      )}
    </div>
  );
}
