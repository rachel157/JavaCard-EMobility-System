"use client";

import React, { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  AlertCircle,
  ArrowLeft,
  Calendar,
  CreditCard,
  Eye,
  EyeOff,
  IdCard,
  KeyRound,
  Loader2,
  Lock,
  Mail,
  Phone,
  Smartphone,
  User,
  UserPlus,
} from "lucide-react";
import { ApiError, apiRequest } from "@/lib/api";
import {
  normalizeActivationCode,
  validateActivationCode,
  validateCustomerCode,
  validateCustomerPassword,
  validateDob,
  validateFullName,
  validateIdNumber,
  validateOptionalEmail,
  validatePhone,
} from "@/lib/validation";

type AuthTab = "login" | "activate" | "register";

export default function CustomerAppLoginPage() {
  const router = useRouter();
  const [activeTab, setActiveTab] = useState<AuthTab>("login");
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  // Login fields
  const [identifier, setIdentifier] = useState("");
  const [loginPassword, setLoginPassword] = useState("");

  // Activate fields
  const [customerCode, setCustomerCode] = useState("");
  const [activateIdNumber, setActivateIdNumber] = useState("");
  const [activationCode, setActivationCode] = useState("");
  const [activatePhone, setActivatePhone] = useState("");
  const [activateEmail, setActivateEmail] = useState("");
  const [activatePassword, setActivatePassword] = useState("");

  // Register fields
  const [fullName, setFullName] = useState("");
  const [dob, setDob] = useState("");
  const [registerIdNumber, setRegisterIdNumber] = useState("");
  const [registerPhone, setRegisterPhone] = useState("");
  const [registerEmail, setRegisterEmail] = useState("");
  const [registerPassword, setRegisterPassword] = useState("");

  function switchTab(next: AuthTab) {
    setActiveTab(next);
    setFormError(null);
    setFieldErrors({});
    setShowPassword(false);
  }

  function clearFieldError(name: string) {
    setFieldErrors((prev) => {
      if (!prev[name]) return prev;
      const next = { ...prev };
      delete next[name];
      return next;
    });
  }

  async function handleLoginSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);

    const errors: Record<string, string> = {};
    if (!identifier.trim()) {
      errors.identifier = "Vui lòng nhập số điện thoại hoặc email.";
    }
    // Login input is only checked for presence: the backend no longer applies the
    // password policy on login so that legacy accounts can still sign in.
    if (!loginPassword) errors.password = "Vui lòng nhập mật khẩu.";

    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      await apiRequest<unknown>("customer", "POST", "/api/customer-auth/login", {
        identifier: identifier.trim(),
        password: loginPassword,
      });
      router.replace("/app");
    } catch (err) {
      handleApiFailure(err, "Không thể đăng nhập. Vui lòng thử lại.");
    } finally {
      setSubmitting(false);
    }
  }

  async function handleActivateSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);

    const errors: Record<string, string> = {};
    const codeErr = validateCustomerCode(customerCode);
    if (codeErr) errors.customerCode = codeErr;
    const idErr = validateIdNumber(activateIdNumber);
    if (idErr) errors.idNumber = idErr;
    const activationErr = validateActivationCode(activationCode);
    if (activationErr) errors.activationCode = activationErr;
    const phoneErr = validatePhone(activatePhone);
    if (phoneErr) errors.phone = phoneErr;
    const emailErr = validateOptionalEmail(activateEmail);
    if (emailErr) errors.email = emailErr;
    const pwdErr = validateCustomerPassword(activatePassword);
    if (pwdErr) errors.password = pwdErr;

    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      await apiRequest<unknown>("customer", "POST", "/api/customer-auth/activate", {
        customerCode: customerCode.trim(),
        idNumber: activateIdNumber.trim(),
        activationCode: normalizeActivationCode(activationCode),
        phone: activatePhone.trim(),
        email: activateEmail.trim() || null,
        password: activatePassword,
      });
      router.replace("/app");
    } catch (err) {
      handleApiFailure(err, "Không thể kích hoạt tài khoản. Vui lòng kiểm tra lại thông tin.");
    } finally {
      setSubmitting(false);
    }
  }

  async function handleRegisterSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);

    const errors: Record<string, string> = {};
    const nameErr = validateFullName(fullName);
    if (nameErr) errors.fullName = nameErr;
    const dobErr = validateDob(dob);
    if (dobErr) errors.dob = dobErr;
    const idErr = validateIdNumber(registerIdNumber);
    if (idErr) errors.idNumber = idErr;
    const phoneErr = validatePhone(registerPhone);
    if (phoneErr) errors.phone = phoneErr;
    const emailErr = validateOptionalEmail(registerEmail);
    if (emailErr) errors.email = emailErr;
    const pwdErr = validateCustomerPassword(registerPassword);
    if (pwdErr) errors.password = pwdErr;

    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      await apiRequest<unknown>("customer", "POST", "/api/customer-auth/register", {
        fullName: fullName.trim(),
        dob: dob.trim(),
        idNumber: registerIdNumber.trim(),
        phone: registerPhone.trim(),
        email: registerEmail.trim() || null,
        password: registerPassword,
      });
      router.replace("/app");
    } catch (err) {
      handleApiFailure(err, "Không thể đăng ký tài khoản. Vui lòng thử lại.");
    } finally {
      setSubmitting(false);
    }
  }

  function handleApiFailure(err: unknown, fallback: string) {
    if (err instanceof ApiError) {
      if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
        setFieldErrors(err.fieldErrors);
      }
      setFormError(err.message);
    } else {
      setFormError(fallback);
    }
  }

  return (
    <div className="mx-auto flex min-h-screen w-full max-w-md flex-col bg-[#F5F7F9] shadow-sm">
      {/* Top gradient hero */}
      <div className="relative overflow-hidden rounded-b-[28px] bg-gradient-to-br from-[#00B5AD] via-[#009B94] to-[#007F79] px-6 pb-8 pt-10 text-white">
        <div
          className="pointer-events-none absolute -right-10 -top-10 h-40 w-40 rounded-full bg-white/10"
          aria-hidden="true"
        />
        <div
          className="pointer-events-none absolute -bottom-12 -left-8 h-32 w-32 rounded-full bg-white/10"
          aria-hidden="true"
        />

        <div className="relative flex items-center gap-3">
          <span
            className="flex h-11 w-11 items-center justify-center rounded-2xl bg-white/20 backdrop-blur-sm"
            aria-hidden="true"
          >
            <svg
              width="22"
              height="22"
              viewBox="0 0 24 24"
              fill="none"
              xmlns="http://www.w3.org/2000/svg"
            >
              <path
                d="M13.5 2.5L5 13.5H11.5L10.5 21.5L19 10.5H12.5L13.5 2.5Z"
                fill="currentColor"
                stroke="currentColor"
                strokeWidth="1.2"
                strokeLinejoin="round"
              />
            </svg>
          </span>
          <div>
            <p className="text-xs font-medium uppercase tracking-wider text-white/80">
              Ứng dụng Khách Hàng
            </p>
            <h1 className="text-2xl font-bold tracking-tight">Xanh-SM</h1>
          </div>
        </div>

        <p className="relative mt-4 text-sm leading-relaxed text-white/90">
          Theo dõi thẻ thành viên, tra cứu trạm xe điện gần bạn và quản lý lịch sử
          chuyến đi mọi lúc, mọi nơi.
        </p>
      </div>

      {/* Main content */}
      <main className="flex-1 px-4 pb-8 pt-5">
        {/* 3 Pill Tabs */}
        <div
          className="grid grid-cols-3 gap-1 rounded-2xl bg-white p-1.5 shadow-sm ring-1 ring-[#E2E8F0]"
          role="tablist"
          aria-label="Chế độ tài khoản"
        >
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === "login"}
            onClick={() => switchTab("login")}
            className={`rounded-xl px-2 py-2.5 text-xs font-semibold transition ${
              activeTab === "login"
                ? "bg-[#00B5AD] text-white shadow-sm"
                : "text-[#475569] hover:bg-[#F5F7F9]"
            }`}
          >
            Đăng nhập
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === "activate"}
            onClick={() => switchTab("activate")}
            className={`rounded-xl px-2 py-2.5 text-xs font-semibold transition ${
              activeTab === "activate"
                ? "bg-[#00B5AD] text-white shadow-sm"
                : "text-[#475569] hover:bg-[#F5F7F9]"
            }`}
          >
            Kích hoạt thẻ
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={activeTab === "register"}
            onClick={() => switchTab("register")}
            className={`rounded-xl px-2 py-2.5 text-xs font-semibold transition ${
              activeTab === "register"
                ? "bg-[#00B5AD] text-white shadow-sm"
                : "text-[#475569] hover:bg-[#F5F7F9]"
            }`}
          >
            Đăng ký mới
          </button>
        </div>

        {/* Form card */}
        <div className="mt-4 rounded-3xl border border-[#E2E8F0] bg-white p-5 shadow-sm">
          {formError && (
            <div
              role="alert"
              className="mb-4 flex items-start gap-2.5 rounded-2xl border border-[#FECACA] bg-[#FEF2F2] px-3.5 py-3 text-xs leading-relaxed text-[#B91C1C]"
            >
              <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
              <span>{formError}</span>
            </div>
          )}

          {activeTab === "login" && (
            <form onSubmit={handleLoginSubmit} noValidate className="space-y-4">
              <div>
                <h2 className="text-base font-bold text-[#0F172A]">
                  Chào mừng trở lại
                </h2>
                <p className="mt-0.5 text-xs text-[#64748B]">
                  Đăng nhập bằng số điện thoại hoặc email đã đăng ký.
                </p>
              </div>

              <InputField
                id="login-identifier"
                label="Số điện thoại hoặc Email"
                value={identifier}
                onChange={(val) => {
                  setIdentifier(val);
                  clearFieldError("identifier");
                }}
                placeholder="0912345678 hoặc email@xanhsm.vn"
                icon={<Smartphone className="h-4 w-4" />}
                error={fieldErrors.identifier}
                autoComplete="username"
              />

              <PasswordField
                id="login-password"
                label="Mật khẩu"
                value={loginPassword}
                onChange={(val) => {
                  setLoginPassword(val);
                  clearFieldError("password");
                }}
                show={showPassword}
                onToggle={() => setShowPassword((v) => !v)}
                placeholder="Nhập mật khẩu"
                error={fieldErrors.password}
                autoComplete="current-password"
              />

              <button
                type="submit"
                disabled={submitting}
                className="flex w-full items-center justify-center gap-2 rounded-2xl bg-[#00B5AD] px-4 py-3 text-sm font-semibold text-white shadow-sm transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-60"
              >
                {submitting && <Loader2 className="h-4 w-4 animate-spin" />}
                {submitting ? "Đang đăng nhập..." : "Đăng nhập"}
              </button>
            </form>
          )}

          {activeTab === "activate" && (
            <form onSubmit={handleActivateSubmit} noValidate className="space-y-3.5">
              <div>
                <h2 className="flex items-center gap-1.5 text-base font-bold text-[#0F172A]">
                  <CreditCard className="h-4 w-4 text-[#00B5AD]" />
                  Kích hoạt từ thẻ thành viên
                </h2>
                <p className="mt-0.5 text-xs text-[#64748B]">
                  Dành cho khách hàng đã được cấp thẻ tại quầy Xanh-SM.
                </p>
              </div>

              <InputField
                id="activate-code"
                label="Mã khách hàng"
                value={customerCode}
                onChange={(val) => {
                  setCustomerCode(val);
                  clearFieldError("customerCode");
                }}
                placeholder="Ví dụ: KH-001"
                icon={<CreditCard className="h-4 w-4" />}
                error={fieldErrors.customerCode}
              />

              <InputField
                id="activate-id"
                label="CCCD / GPLX"
                value={activateIdNumber}
                onChange={(val) => {
                  setActivateIdNumber(val);
                  clearFieldError("idNumber");
                }}
                placeholder="9 hoặc 12 chữ số"
                icon={<IdCard className="h-4 w-4" />}
                error={fieldErrors.idNumber}
                inputMode="numeric"
              />

              <InputField
                id="activate-activation-code"
                label="Mã kích hoạt (nhân viên cấp khi phát hành thẻ)"
                value={activationCode}
                onChange={(val) => {
                  setActivationCode(val.toUpperCase());
                  clearFieldError("activationCode");
                }}
                placeholder="10 ký tự, ví dụ: ABCD2EFGH3"
                icon={<KeyRound className="h-4 w-4" />}
                error={fieldErrors.activationCode}
                autoComplete="one-time-code"
              />

              <InputField
                id="activate-phone"
                label="Số điện thoại"
                value={activatePhone}
                onChange={(val) => {
                  setActivatePhone(val);
                  clearFieldError("phone");
                }}
                placeholder="0912345678"
                icon={<Phone className="h-4 w-4" />}
                error={fieldErrors.phone}
                inputMode="tel"
                autoComplete="tel"
              />

              <InputField
                id="activate-email"
                label="Email (tùy chọn)"
                value={activateEmail}
                onChange={(val) => {
                  setActivateEmail(val);
                  clearFieldError("email");
                }}
                placeholder="email@xanhsm.vn"
                icon={<Mail className="h-4 w-4" />}
                error={fieldErrors.email}
                type="email"
                autoComplete="email"
              />

              <PasswordField
                id="activate-password"
                label="Mật khẩu App"
                value={activatePassword}
                onChange={(val) => {
                  setActivatePassword(val);
                  clearFieldError("password");
                }}
                show={showPassword}
                onToggle={() => setShowPassword((v) => !v)}
                placeholder="Tối thiểu 8 ký tự, gồm chữ và số"
                error={fieldErrors.password}
                autoComplete="new-password"
              />

              <button
                type="submit"
                disabled={submitting}
                className="flex w-full items-center justify-center gap-2 rounded-2xl bg-[#00B5AD] px-4 py-3 text-sm font-semibold text-white shadow-sm transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-60"
              >
                {submitting && <Loader2 className="h-4 w-4 animate-spin" />}
                {submitting ? "Đang kích hoạt..." : "Kích hoạt tài khoản"}
              </button>
            </form>
          )}

          {activeTab === "register" && (
            <form onSubmit={handleRegisterSubmit} noValidate className="space-y-3.5">
              <div>
                <h2 className="flex items-center gap-1.5 text-base font-bold text-[#0F172A]">
                  <UserPlus className="h-4 w-4 text-[#00B5AD]" />
                  Tạo tài khoản mới
                </h2>
                <p className="mt-0.5 text-xs text-[#64748B]">
                  Đăng ký trực tuyến và nhận thẻ vật lý tại bất kỳ quầy Xanh-SM nào.
                </p>
              </div>

              <InputField
                id="register-fullname"
                label="Họ và tên"
                value={fullName}
                onChange={(val) => {
                  setFullName(val);
                  clearFieldError("fullName");
                }}
                placeholder="Nguyễn Văn An"
                icon={<User className="h-4 w-4" />}
                error={fieldErrors.fullName}
                autoComplete="name"
              />

              <InputField
                id="register-dob"
                label="Ngày sinh (DD/MM/YYYY)"
                value={dob}
                onChange={(val) => {
                  setDob(val);
                  clearFieldError("dob");
                }}
                placeholder="15/06/1998"
                icon={<Calendar className="h-4 w-4" />}
                error={fieldErrors.dob}
              />

              <InputField
                id="register-id"
                label="CCCD / GPLX"
                value={registerIdNumber}
                onChange={(val) => {
                  setRegisterIdNumber(val);
                  clearFieldError("idNumber");
                }}
                placeholder="9 hoặc 12 chữ số"
                icon={<IdCard className="h-4 w-4" />}
                error={fieldErrors.idNumber}
                inputMode="numeric"
              />

              <InputField
                id="register-phone"
                label="Số điện thoại"
                value={registerPhone}
                onChange={(val) => {
                  setRegisterPhone(val);
                  clearFieldError("phone");
                }}
                placeholder="0912345678"
                icon={<Phone className="h-4 w-4" />}
                error={fieldErrors.phone}
                inputMode="tel"
                autoComplete="tel"
              />

              <InputField
                id="register-email"
                label="Email (tùy chọn)"
                value={registerEmail}
                onChange={(val) => {
                  setRegisterEmail(val);
                  clearFieldError("email");
                }}
                placeholder="email@xanhsm.vn"
                icon={<Mail className="h-4 w-4" />}
                error={fieldErrors.email}
                type="email"
                autoComplete="email"
              />

              <PasswordField
                id="register-password"
                label="Mật khẩu App"
                value={registerPassword}
                onChange={(val) => {
                  setRegisterPassword(val);
                  clearFieldError("password");
                }}
                show={showPassword}
                onToggle={() => setShowPassword((v) => !v)}
                placeholder="Tối thiểu 8 ký tự, gồm chữ và số"
                error={fieldErrors.password}
                autoComplete="new-password"
              />

              <button
                type="submit"
                disabled={submitting}
                className="flex w-full items-center justify-center gap-2 rounded-2xl bg-[#00B5AD] px-4 py-3 text-sm font-semibold text-white shadow-sm transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-60"
              >
                {submitting && <Loader2 className="h-4 w-4 animate-spin" />}
                {submitting ? "Đang đăng ký..." : "Đăng ký tài khoản"}
              </button>
            </form>
          )}
        </div>

        {/* Link back to Kiosk */}
        <div className="mt-5 text-center">
          <Link
            href="/"
            className="inline-flex items-center gap-1.5 text-xs font-medium text-[#475569] transition hover:text-[#007F79]"
          >
            <ArrowLeft className="h-3.5 w-3.5" />
            Quay lại Trạm Kiosk
          </Link>
        </div>
      </main>
    </div>
  );
}

interface InputFieldProps {
  id: string;
  label: string;
  value: string;
  onChange: (value: string) => void;
  placeholder: string;
  icon: React.ReactNode;
  error?: string;
  type?: string;
  inputMode?: React.HTMLAttributes<HTMLInputElement>["inputMode"];
  autoComplete?: string;
}

function InputField({
  id,
  label,
  value,
  onChange,
  placeholder,
  icon,
  error,
  type = "text",
  inputMode,
  autoComplete,
}: InputFieldProps) {
  return (
    <div>
      <label
        htmlFor={id}
        className="mb-1.5 block text-xs font-semibold text-[#334155]"
      >
        {label}
      </label>
      <div className="relative">
        <span className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-[#94A3B8]">
          {icon}
        </span>
        <input
          id={id}
          type={type}
          inputMode={inputMode}
          autoComplete={autoComplete}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          placeholder={placeholder}
          aria-invalid={Boolean(error)}
          className={`w-full rounded-2xl border bg-[#F8FAFC] py-2.5 pl-10 pr-3.5 text-sm text-[#0F172A] outline-none transition placeholder:text-[#94A3B8] focus:bg-white ${
            error
              ? "border-[#EF4444] focus:border-[#EF4444] focus:ring-2 focus:ring-[#EF4444]/15"
              : "border-[#E2E8F0] focus:border-[#00B5AD] focus:ring-2 focus:ring-[#00B5AD]/15"
          }`}
        />
      </div>
      {error && (
        <p className="mt-1 text-xs font-medium text-[#DC2626]">{error}</p>
      )}
    </div>
  );
}

interface PasswordFieldProps {
  id: string;
  label: string;
  value: string;
  onChange: (value: string) => void;
  show: boolean;
  onToggle: () => void;
  placeholder: string;
  error?: string;
  autoComplete?: string;
}

function PasswordField({
  id,
  label,
  value,
  onChange,
  show,
  onToggle,
  placeholder,
  error,
  autoComplete,
}: PasswordFieldProps) {
  return (
    <div>
      <label
        htmlFor={id}
        className="mb-1.5 block text-xs font-semibold text-[#334155]"
      >
        {label}
      </label>
      <div className="relative">
        <span className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-[#94A3B8]">
          <Lock className="h-4 w-4" />
        </span>
        <input
          id={id}
          type={show ? "text" : "password"}
          autoComplete={autoComplete}
          value={value}
          onChange={(e) => onChange(e.target.value)}
          placeholder={placeholder}
          aria-invalid={Boolean(error)}
          className={`w-full rounded-2xl border bg-[#F8FAFC] py-2.5 pl-10 pr-10 text-sm text-[#0F172A] outline-none transition placeholder:text-[#94A3B8] focus:bg-white ${
            error
              ? "border-[#EF4444] focus:border-[#EF4444] focus:ring-2 focus:ring-[#EF4444]/15"
              : "border-[#E2E8F0] focus:border-[#00B5AD] focus:ring-2 focus:ring-[#00B5AD]/15"
          }`}
        />
        <button
          type="button"
          onClick={onToggle}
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
