"use client";

import React, { useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import {
  AlertCircle,
  ArrowLeft,
  Eye,
  EyeOff,
  Loader2,
  Lock,
  ShieldCheck,
  User,
} from "lucide-react";
import { ApiError, apiRequest } from "@/lib/api";
import { validatePassword, validateUsername } from "@/lib/validation";
import type { StaffUser } from "@/types/kiosk";

export default function AdminLoginPage() {
  const router = useRouter();
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [showPassword, setShowPassword] = useState(false);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  async function handleSubmit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFormError(null);

    const errors: Record<string, string> = {};
    const usernameErr = validateUsername(username);
    if (usernameErr) errors.username = usernameErr;
    const passwordErr = validatePassword(password);
    if (passwordErr) errors.password = passwordErr;

    if (Object.keys(errors).length > 0) {
      setFieldErrors(errors);
      return;
    }

    setFieldErrors({});
    setSubmitting(true);
    try {
      await apiRequest<StaffUser>("admin", "POST", "/api/auth/login", {
        username: username.trim(),
        password,
      });
      router.replace("/admin");
    } catch (err) {
      if (err instanceof ApiError) {
        if (err.fieldErrors && Object.keys(err.fieldErrors).length > 0) {
          setFieldErrors(err.fieldErrors);
        }
        setFormError(err.message);
      } else {
        setFormError("Không thể đăng nhập. Vui lòng thử lại.");
      }
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="flex min-h-screen flex-col items-center justify-center bg-[#F5F7F9] px-4 py-10">
      <div className="w-full max-w-md rounded-3xl border border-[#E2E8F0] bg-white p-8 shadow-sm">
        <div className="flex flex-col items-center text-center">
          <span
            className="flex h-12 w-12 items-center justify-center rounded-2xl bg-[#00B5AD] text-white shadow-sm"
            aria-hidden="true"
          >
            <svg
              width="24"
              height="24"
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
          <h1 className="mt-4 text-2xl font-bold tracking-tight text-[#0F172A]">
            Xanh-<span className="text-[#00B5AD]">SM</span>
          </h1>
          <span className="mt-2 inline-flex items-center gap-1.5 rounded-full bg-[#E6F8F7] px-3 py-1 text-xs font-semibold text-[#007F79]">
            <ShieldCheck className="h-3.5 w-3.5" />
            Cổng Vận Hành &amp; Quản Trị
          </span>
          <p className="mt-3 text-sm text-[#475569]">
            Đăng nhập bằng tài khoản Nhân viên hoặc Quản trị viên để quản lý thẻ và đội xe.
          </p>
        </div>

        <form onSubmit={handleSubmit} noValidate className="mt-7 space-y-4">
          {formError && (
            <div
              role="alert"
              className="flex items-start gap-2.5 rounded-xl border border-[#EF4444]/30 bg-[#FEF2F2] px-3.5 py-3 text-xs font-medium text-[#991B1B]"
            >
              <AlertCircle className="mt-0.5 h-4 w-4 shrink-0" />
              <span>{formError}</span>
            </div>
          )}

          <div>
            <label
              htmlFor="admin-username"
              className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
            >
              Tên đăng nhập
            </label>
            <div className="relative">
              <User className="pointer-events-none absolute top-1/2 left-3.5 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
              <input
                id="admin-username"
                name="username"
                type="text"
                autoComplete="username"
                value={username}
                onChange={(e) => {
                  setUsername(e.target.value);
                  if (fieldErrors.username) {
                    setFieldErrors((prev) => {
                      const next = { ...prev };
                      delete next.username;
                      return next;
                    });
                  }
                }}
                placeholder="Nhập tên đăng nhập"
                disabled={submitting}
                className={`h-11 w-full rounded-xl border bg-white pr-3.5 pl-10 text-sm text-[#0F172A] transition placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.username
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
            </div>
            {fieldErrors.username && (
              <p className="mt-1 text-xs font-medium text-[#EF4444]">
                {fieldErrors.username}
              </p>
            )}
          </div>

          <div>
            <label
              htmlFor="admin-password"
              className="mb-1.5 block text-xs font-semibold text-[#0F172A]"
            >
              Mật khẩu
            </label>
            <div className="relative">
              <Lock className="pointer-events-none absolute top-1/2 left-3.5 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
              <input
                id="admin-password"
                name="password"
                type={showPassword ? "text" : "password"}
                autoComplete="current-password"
                value={password}
                onChange={(e) => {
                  setPassword(e.target.value);
                  if (fieldErrors.password) {
                    setFieldErrors((prev) => {
                      const next = { ...prev };
                      delete next.password;
                      return next;
                    });
                  }
                }}
                placeholder="Nhập mật khẩu"
                disabled={submitting}
                className={`h-11 w-full rounded-xl border bg-white pr-11 pl-10 text-sm text-[#0F172A] transition placeholder:text-[#94A3B8] focus:outline-none disabled:opacity-60 ${
                  fieldErrors.password
                    ? "border-[#EF4444] focus:border-[#EF4444]"
                    : "border-[#E2E8F0] focus:border-[#00B5AD]"
                }`}
              />
              <button
                type="button"
                onClick={() => setShowPassword((prev) => !prev)}
                aria-label={showPassword ? "Ẩn mật khẩu" : "Hiện mật khẩu"}
                className="absolute top-1/2 right-3 -translate-y-1/2 rounded-md p-1 text-[#64748B] transition hover:text-[#0F172A]"
              >
                {showPassword ? (
                  <EyeOff className="h-4 w-4" />
                ) : (
                  <Eye className="h-4 w-4" />
                )}
              </button>
            </div>
            {fieldErrors.password && (
              <p className="mt-1 text-xs font-medium text-[#EF4444]">
                {fieldErrors.password}
              </p>
            )}
          </div>

          <button
            type="submit"
            disabled={submitting}
            className="mt-2 inline-flex h-11 w-full items-center justify-center gap-2 rounded-xl bg-[#00B5AD] px-5 text-sm font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-60"
          >
            {submitting ? (
              <>
                <Loader2 className="h-4 w-4 animate-spin" />
                <span>Đang đăng nhập...</span>
              </>
            ) : (
              <span>Đăng nhập</span>
            )}
          </button>
        </form>

        <div className="mt-6 border-t border-[#E2E8F0] pt-5 text-center">
          <Link
            href="/"
            className="inline-flex items-center gap-1.5 text-xs font-semibold text-[#007F79] transition hover:text-[#00B5AD]"
          >
            <ArrowLeft className="h-3.5 w-3.5" />
            <span>Quay lại Trạm Khách Hàng</span>
          </Link>
        </div>
      </div>
    </div>
  );
}
