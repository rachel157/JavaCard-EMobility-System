"use client";

import React, { useEffect, useState } from "react";
import { LogOut, UserCircle2 } from "lucide-react";
import type { StaffUser } from "@/types/kiosk";

export interface XanhHeaderProps {
  scopeLabel: string;
  user?: StaffUser | null;
  onOpenProfile?: () => void;
  onLogout?: () => void;
  children?: React.ReactNode;
}

export function XanhHeader({
  scopeLabel,
  user,
  onOpenProfile,
  onLogout,
  children,
}: XanhHeaderProps) {
  const [avatarFailed, setAvatarFailed] = useState(false);

  useEffect(() => {
    setAvatarFailed(false);
  }, [user?.avatarUrl]);

  const roleLabel =
    user?.role === "ADMIN" ? "Quản trị viên" : user ? "Nhân viên" : null;

  return (
    <header className="sticky top-0 z-30 border-b border-[#E2E8F0] bg-white/95 backdrop-blur-sm">
      <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-3 px-4 py-3 sm:px-6">
        <div className="flex items-center gap-3">
          <div className="flex items-center gap-2.5">
            <span
              className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#00B5AD] text-white shadow-sm"
              aria-hidden="true"
            >
              <svg
                width="20"
                height="20"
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
            <div className="leading-tight">
              <span className="block text-lg font-bold tracking-tight text-[#0F172A]">
                Xanh-<span className="text-[#00B5AD]">SM</span>
              </span>
              <span className="block text-[11px] font-medium text-[#64748B]">
                Hệ thống Thuê Xe Điện
              </span>
            </div>
          </div>

          <span className="hidden h-6 w-px bg-[#E2E8F0] sm:inline-block" />

          <span className="inline-flex items-center rounded-full bg-[#E6F8F7] px-3 py-1 text-xs font-semibold text-[#007F79]">
            {scopeLabel}
          </span>
        </div>

        <div className="flex flex-wrap items-center gap-2.5">
          {children}

          {user && (
            <div className="flex items-center gap-2 rounded-xl border border-[#E2E8F0] bg-[#F5F7F9] px-3 py-1.5">
              {onOpenProfile ? (
                <button
                  type="button"
                  onClick={onOpenProfile}
                  title="Chỉnh sửa hồ sơ cá nhân"
                  className="flex items-center gap-2 rounded-lg text-left transition hover:opacity-80"
                >
                  {user.avatarUrl && !avatarFailed ? (
                    // eslint-disable-next-line @next/next/no-img-element
                    <img
                      src={user.avatarUrl}
                      alt={user.fullName}
                      onError={() => setAvatarFailed(true)}
                      className="h-7 w-7 rounded-full border border-[#00B5AD]/30 object-cover"
                    />
                  ) : (
                    <UserCircle2 className="h-6 w-6 text-[#00B5AD]" />
                  )}
                  <div className="leading-tight">
                    <p className="text-xs font-semibold text-[#0F172A]">
                      {user.fullName}
                    </p>
                    {roleLabel && (
                      <p className="text-[10px] font-medium text-[#64748B]">
                        {user.staffCode ? `${user.staffCode} · ${roleLabel}` : roleLabel}
                      </p>
                    )}
                  </div>
                </button>
              ) : (
                <>
                  {user.avatarUrl && !avatarFailed ? (
                    // eslint-disable-next-line @next/next/no-img-element
                    <img
                      src={user.avatarUrl}
                      alt={user.fullName}
                      onError={() => setAvatarFailed(true)}
                      className="h-7 w-7 rounded-full border border-[#00B5AD]/30 object-cover"
                    />
                  ) : (
                    <UserCircle2 className="h-4 w-4 text-[#00B5AD]" />
                  )}
                  <div className="leading-tight">
                    <p className="text-xs font-semibold text-[#0F172A]">
                      {user.fullName}
                    </p>
                    {roleLabel && (
                      <p className="text-[10px] font-medium text-[#64748B]">
                        {roleLabel}
                      </p>
                    )}
                  </div>
                </>
              )}
              {onLogout && (
                <button
                  type="button"
                  onClick={onLogout}
                  className="ml-1 inline-flex items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 py-1 text-xs font-medium text-[#475569] transition hover:border-[#EF4444]/40 hover:bg-[#FEF2F2] hover:text-[#EF4444]"
                >
                  <LogOut className="h-3.5 w-3.5" />
                  <span>Đăng xuất</span>
                </button>
              )}
            </div>
          )}
        </div>
      </div>
    </header>
  );
}
