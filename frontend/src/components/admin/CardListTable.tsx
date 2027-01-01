"use client";

import React, { useMemo, useState } from "react";
import {
  Cpu,
  CreditCard,
  KeyRound,
  Lock,
  Plug,
  RotateCcw,
  Search,
  ShieldCheck,
  Trash2,
  Unlock,
} from "lucide-react";
import { filterCards, hasActiveFilter } from "@/lib/listFilters";
import type { IssuedCardRecord, StationItem } from "@/types/kiosk";

export interface CardListTableProps {
  cards: IssuedCardRecord[];
  stations?: StationItem[];
  currentUid?: string;
  avatarVersion?: number;
  busy?: boolean;
  showStationColumn?: boolean;
  onResetPuk?: (cardUid: string, staffPassword: string) => Promise<void>;
  onPlugCard?: (cardUid: string) => void;
  onRestoreVirtualCard?: (cardUid: string, pin: string) => Promise<void>;
  onLockCard?: (cardUid: string) => Promise<void>;
  onUnlockCard?: (cardUid: string) => Promise<void>;
  onDeleteCard?: (cardUid: string) => Promise<void>;
}

function getInitials(name?: string): string {
  const cleaned = (name ?? "").trim();
  if (!cleaned) return "KH";
  const parts = cleaned.split(/\s+/);
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

function CardAvatarThumb({
  cardUid,
  fullName,
  hasAvatar,
  avatarUrl,
  avatarVersion,
}: {
  cardUid: string;
  fullName: string;
  hasAvatar: boolean;
  avatarUrl?: string | null;
  avatarVersion: number;
}) {
  const [failed, setFailed] = useState(false);

  if ((avatarUrl || hasAvatar) && !failed) {
    return (
      // eslint-disable-next-line @next/next/no-img-element
      <img
        src={
          avatarUrl ||
          `/api/staff/cards/${encodeURIComponent(cardUid)}/avatar?v=${avatarVersion}`
        }
        alt={`Ảnh của ${fullName}`}
        onError={() => setFailed(true)}
        className="h-9 w-9 shrink-0 rounded-full border border-[#00B5AD]/30 object-cover"
      />
    );
  }

  return (
    <span className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-[#00B5AD]/25 bg-[#E6F8F7] text-xs font-bold text-[#007F79]">
      {getInitials(fullName)}
    </span>
  );
}

export function CardListTable({
  cards,
  stations = [],
  currentUid = "",
  avatarVersion = 1,
  busy = false,
  showStationColumn = false,
  onResetPuk,
  onPlugCard,
  onRestoreVirtualCard,
  onLockCard,
  onUnlockCard,
  onDeleteCard,
}: CardListTableProps) {
  const [query, setQuery] = useState("");
  const [statusFilter, setStatusFilter] = useState("ALL");
  const [tierFilter, setTierFilter] = useState("ALL");
  const [pinFilter, setPinFilter] = useState("ALL");
  const [stationFilter, setStationFilter] = useState("ALL");
  const [pendingResetCard, setPendingResetCard] =
    useState<IssuedCardRecord | null>(null);
  const [resetPassword, setResetPassword] = useState("");
  const [resetError, setResetError] = useState<string | null>(null);
  const [pendingDeleteCard, setPendingDeleteCard] =
    useState<IssuedCardRecord | null>(null);
  const [pendingRestoreCard, setPendingRestoreCard] =
    useState<IssuedCardRecord | null>(null);
  const [restorePin, setRestorePin] = useState("123456");
  const [restoreError, setRestoreError] = useState<string | null>(null);
  const [mutatingUid, setMutatingUid] = useState<string | null>(null);

  async function handleConfirmRestoreVirtual(event: React.FormEvent) {
    event.preventDefault();
    if (!pendingRestoreCard || !onRestoreVirtualCard) return;
    const trimmed = restorePin.trim();
    if (trimmed !== "" && !/^\d{6}$/.test(trimmed)) {
      setRestoreError("Mã PIN tạm phải gồm đúng 6 chữ số (hoặc để trống để khách tự tạo PIN).");
      return;
    }
    setRestoreError(null);
    setMutatingUid(pendingRestoreCard.cardUid);
    try {
      await onRestoreVirtualCard(pendingRestoreCard.cardUid, trimmed);
      setPendingRestoreCard(null);
      setRestorePin("123456");
    } catch (err) {
      setRestoreError(
        err instanceof Error ? err.message : "Không thể khôi phục phôi thẻ ảo."
      );
    } finally {
      setMutatingUid(null);
    }
  }

  async function handleConfirmResetPuk(event: React.FormEvent) {
    event.preventDefault();
    if (!pendingResetCard || !onResetPuk) return;
    if (!resetPassword.trim()) {
      setResetError("Vui lòng nhập mật khẩu tài khoản của bạn để xác nhận.");
      return;
    }
    setResetError(null);
    setMutatingUid(pendingResetCard.cardUid);
    try {
      await onResetPuk(pendingResetCard.cardUid, resetPassword);
      setPendingResetCard(null);
      setResetPassword("");
    } catch (err) {
      setResetError(
        err instanceof Error ? err.message : "Không thể cấp lại PUK."
      );
    } finally {
      setMutatingUid(null);
    }
  }

  const filteredCards = useMemo(
    () =>
      filterCards(cards, {
        query,
        status: statusFilter,
        tier: tierFilter,
        pinState: pinFilter,
        stationId: stationFilter,
      }),
    [cards, query, statusFilter, tierFilter, pinFilter, stationFilter]
  );

  const filterActive = hasActiveFilter({
    query,
    status: statusFilter,
    tier: tierFilter,
    pinState: pinFilter,
    stationId: stationFilter,
  });

  function clearFilters() {
    setQuery("");
    setStatusFilter("ALL");
    setTierFilter("ALL");
    setPinFilter("ALL");
    setStationFilter("ALL");
  }

  async function handleLockToggle(card: IssuedCardRecord) {
    const isLocked = card.status === "LOCKED";
    const handler = isLocked ? onUnlockCard : onLockCard;
    if (!handler) return;
    setMutatingUid(card.cardUid);
    try {
      await handler(card.cardUid);
    } finally {
      setMutatingUid(null);
    }
  }

  async function handleConfirmDelete() {
    if (!pendingDeleteCard || !onDeleteCard) return;
    const uid = pendingDeleteCard.cardUid;
    setMutatingUid(uid);
    try {
      await onDeleteCard(uid);
      setPendingDeleteCard(null);
    } finally {
      setMutatingUid(null);
    }
  }

  const rowActionDisabled = busy || mutatingUid !== null;

  return (
    <section className="rounded-2xl border border-[#E2E8F0] bg-white shadow-xs">
      <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#E2E8F0] px-5 py-4">
        <div className="flex items-center gap-2.5">
          <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-[#E6F8F7] text-[#00B5AD]">
            <CreditCard className="h-4 w-4" />
          </span>
          <div>
            <h2 className="text-sm font-bold text-[#0F172A]">
              Danh sách thẻ đã phát hành ({cards.length})
            </h2>
            <p className="text-xs text-[#64748B]">
              Tra cứu chủ thẻ, trạng thái hoạt động/PIN, khóa thẻ hoặc thu hồi xóa thẻ.
            </p>
          </div>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          <span className="text-xs font-medium text-[#64748B]">
            Hiển thị <strong className="text-[#0F172A]">{filteredCards.length}</strong> / {cards.length}
          </span>
          {filterActive && (
            <button
              type="button"
              onClick={clearFilters}
              className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-semibold text-[#475569] transition hover:border-[#00B5AD] hover:text-[#007F79]"
            >
              <RotateCcw className="h-3.5 w-3.5" />
              <span>Xóa bộ lọc</span>
            </button>
          )}
        </div>
      </div>

      <div className="flex flex-wrap items-center gap-2 border-b border-[#E2E8F0] bg-[#F8FAFC] px-5 py-3">
        <div className="relative min-w-[200px] flex-1 sm:max-w-xs">
          <Search className="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-[#64748B]" />
          <input
            type="text"
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Tìm theo tên, mã KH, mã thẻ..."
            className="h-9 w-full rounded-xl border border-[#E2E8F0] bg-white pr-3 pl-9 text-xs text-[#0F172A] transition placeholder:text-[#94A3B8] focus:border-[#00B5AD] focus:outline-none"
          />
        </div>

        {showStationColumn && stations.length > 0 && (
          <select
            aria-label="Lọc theo trạm"
            value={stationFilter}
            onChange={(e) => setStationFilter(e.target.value)}
            className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
          >
            <option value="ALL">Tất cả trạm</option>
            {stations.map((s) => (
              <option key={s.id} value={String(s.id)}>
                {s.name}
              </option>
            ))}
          </select>
        )}

        <select
          aria-label="Lọc trạng thái thẻ"
          value={statusFilter}
          onChange={(e) => setStatusFilter(e.target.value)}
          className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
        >
          <option value="ALL">Tất cả trạng thái</option>
          <option value="ACTIVE">Đang hoạt động</option>
          <option value="LOCKED">Đã khóa thẻ</option>
        </select>

        <select
          aria-label="Lọc hạng thẻ"
          value={tierFilter}
          onChange={(e) => setTierFilter(e.target.value)}
          className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
        >
          <option value="ALL">Tất cả hạng</option>
          <option value="0">Thường</option>
          <option value="1">Vé tháng</option>
          <option value="2">VIP</option>
        </select>

        <select
          aria-label="Lọc trạng thái PIN"
          value={pinFilter}
          onChange={(e) => setPinFilter(e.target.value)}
          className="h-9 rounded-xl border border-[#E2E8F0] bg-white px-3 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
        >
          <option value="ALL">Tất cả PIN</option>
          <option value="SET">Đã đặt PIN</option>
          <option value="UNSET">Chưa đặt PIN</option>
          <option value="LOCKED">Bị khóa PIN</option>
        </select>
      </div>

      {pendingResetCard && (
        <form
          onSubmit={handleConfirmResetPuk}
          className="flex flex-wrap items-center justify-between gap-3 border-b border-[#00B5AD]/35 bg-[#F0FBFA] px-5 py-3.5 text-xs"
        >
          <div className="min-w-0 flex-1">
            <p className="font-semibold text-[#007F79]">
              Cấp lại mã PUK mới cho thẻ{" "}
              <span className="font-mono font-bold">{pendingResetCard.cardUid}</span>{" "}
              ({pendingResetCard.fullName})
            </p>
            <p className="mt-0.5 text-[11px] text-[#475569]">
              Mã PUK cũ sẽ bị vô hiệu hóa ngay. Nhập mật khẩu đăng nhập của bạn để xác nhận (hệ thống sẽ lưu nhật ký):
            </p>
            {resetError && (
              <p className="mt-1 text-[11px] font-semibold text-[#DC2626]">{resetError}</p>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <input
              type="password"
              value={resetPassword}
              disabled={mutatingUid !== null}
              placeholder="Mật khẩu tài khoản"
              onChange={(e) => {
                setResetPassword(e.target.value);
                setResetError(null);
              }}
              className="h-8 w-44 rounded-lg border border-[#CBD5E1] bg-white px-2.5 text-xs text-[#0F172A] focus:border-[#00B5AD] focus:outline-none"
            />
            <button
              type="submit"
              disabled={mutatingUid !== null}
              className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#00B5AD] px-3 text-xs font-semibold text-white transition hover:bg-[#009B94] disabled:opacity-60"
            >
              <KeyRound className="h-3.5 w-3.5" />
              <span>Cấp PUK mới</span>
            </button>
            <button
              type="button"
              disabled={mutatingUid !== null}
              onClick={() => {
                setPendingResetCard(null);
                setResetPassword("");
                setResetError(null);
              }}
              className="inline-flex h-8 items-center rounded-lg border border-[#E2E8F0] bg-white px-3 text-xs font-semibold text-[#475569] hover:bg-[#F5F7F9]"
            >
              Hủy
            </button>
          </div>
        </form>
      )}

      {pendingRestoreCard && (
        <form
          onSubmit={handleConfirmRestoreVirtual}
          className="flex flex-wrap items-center justify-between gap-3 border-b border-[#6366F1]/30 bg-[#EEF2FF] px-5 py-3.5 text-xs"
        >
          <div className="min-w-0 flex-1">
            <p className="font-semibold text-[#3730A3]">
              Khôi phục phôi thẻ ảo cho{" "}
              <span className="font-mono font-bold">{pendingRestoreCard.cardUid}</span>{" "}
              ({pendingRestoreCard.fullName})
            </p>
            <p className="mt-0.5 text-[11px] text-[#475569]">
              Tạo lại chip ảo jCardSim từ CSDL (giữ nguyên mã thẻ, hạng{" "}
              <strong>{pendingRestoreCard.tierName}</strong>, số dư ví{" "}
              <strong>{(pendingRestoreCard.walletBalance ?? 0).toLocaleString("vi-VN")}₫</strong>{" "}
              và cấp khóa RSA mới). Nhập PIN tạm 6 số để nạp sẵn hồ sơ & ảnh dùng ngay tại Kiosk, hoặc để trống nếu muốn khách tự tạo PIN mới:
            </p>
            {restoreError && (
              <p className="mt-1 text-[11px] font-semibold text-[#DC2626]">{restoreError}</p>
            )}
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <input
              type="text"
              inputMode="numeric"
              maxLength={6}
              value={restorePin}
              disabled={mutatingUid !== null}
              placeholder="123456 (hoặc trống)"
              onChange={(e) => {
                setRestorePin(e.target.value.replace(/\D/g, "").slice(0, 6));
                setRestoreError(null);
              }}
              className="h-8 w-40 rounded-lg border border-[#C7D2FE] bg-white px-2.5 font-mono text-xs text-[#0F172A] focus:border-[#4F46E5] focus:outline-none"
            />
            <button
              type="submit"
              disabled={mutatingUid !== null}
              className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#4F46E5] px-3 text-xs font-semibold text-white transition hover:bg-[#4338CA] disabled:opacity-60"
            >
              <Cpu className="h-3.5 w-3.5" />
              <span>Khôi phục ngay</span>
            </button>
            <button
              type="button"
              disabled={mutatingUid !== null}
              onClick={() => {
                setPendingRestoreCard(null);
                setRestorePin("123456");
                setRestoreError(null);
              }}
              className="inline-flex h-8 items-center rounded-lg border border-[#E2E8F0] bg-white px-3 text-xs font-semibold text-[#475569] hover:bg-[#F5F7F9]"
            >
              Hủy
            </button>
          </div>
        </form>
      )}

      {pendingDeleteCard && (
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[#EF4444]/30 bg-[#FEF2F2] px-5 py-3.5 text-xs">
          <p className="font-medium text-[#991B1B]">
            Xác nhận xóa (thu hồi) thẻ{" "}
            <span className="font-mono font-bold">
              {pendingDeleteCard.cardUid}
            </span>{" "}
            của <strong>{pendingDeleteCard.fullName}</strong>? Thẻ sẽ bị vô hiệu
            hóa và ẩn khỏi danh sách nhưng vẫn giữ lịch sử chuyến đi.
          </p>
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={mutatingUid !== null}
              onClick={() => void handleConfirmDelete()}
              className="inline-flex h-8 items-center gap-1 rounded-lg bg-[#EF4444] px-3 text-xs font-semibold text-white transition hover:bg-[#DC2626] disabled:opacity-60"
            >
              <Trash2 className="h-3.5 w-3.5" />
              <span>Xác nhận xóa</span>
            </button>
            <button
              type="button"
              disabled={mutatingUid !== null}
              onClick={() => setPendingDeleteCard(null)}
              className="inline-flex h-8 items-center rounded-lg border border-[#E2E8F0] bg-white px-3 text-xs font-semibold text-[#475569] hover:bg-[#F5F7F9]"
            >
              Hủy
            </button>
          </div>
        </div>
      )}

      {filteredCards.length === 0 ? (
        <div className="px-6 py-12 text-center text-sm text-[#64748B]">
          {cards.length === 0
            ? "Chưa có thẻ thành viên nào được phát hành tại quầy này."
            : "Không tìm thấy thẻ phù hợp với từ khóa tìm kiếm."}
        </div>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[960px] text-left text-xs">
            <thead>
              <tr className="border-b border-[#E2E8F0] bg-[#F5F7F9]/70 text-[11px] font-semibold uppercase tracking-wide text-[#64748B]">
                <th className="px-4 py-3">Khách hàng</th>
                <th className="px-4 py-3">Mã thẻ</th>
                <th className="px-4 py-3">Mã KH</th>
                {showStationColumn && <th className="px-4 py-3">Quầy phát hành</th>}
                <th className="px-4 py-3">Gói</th>
                <th className="px-4 py-3">Trạng thái thẻ</th>
                <th className="px-4 py-3">PIN</th>
                <th className="px-4 py-3">Mã PUK</th>
                <th className="px-4 py-3 text-right">Thao tác</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-[#E2E8F0]">
              {filteredCards.map((c) => {
                const isPluggedOnAdmin =
                  c.heldBySide === "admin" ||
                  (Boolean(currentUid) && currentUid === c.cardUid);
                const isHeldByCustomer = c.heldBySide === "customer";
                const isCardLocked = c.status === "LOCKED";

                const cardStatusBadge = isCardLocked ? (
                  <span className="inline-flex items-center gap-1 rounded-full bg-[#FEF2F2] px-2.5 py-0.5 text-[11px] font-semibold text-[#DC2626]">
                    <Lock className="h-3 w-3" />
                    Đã khóa
                  </span>
                ) : (
                  <span className="inline-flex rounded-full bg-[#ECFDF5] px-2.5 py-0.5 text-[11px] font-semibold text-[#059669]">
                    Hoạt động
                  </span>
                );

                const pinBadge = c.pinLocked ? (
                  <span className="inline-flex rounded-full bg-[#FEF2F2] px-2.5 py-0.5 text-[11px] font-semibold text-[#EF4444]">
                    Khóa PIN
                  </span>
                ) : !c.hasPin ? (
                  <span className="inline-flex rounded-full bg-[#FFFBEB] px-2.5 py-0.5 text-[11px] font-semibold text-[#D97706]">
                    Chưa đặt PIN
                  </span>
                ) : (
                  <span className="inline-flex rounded-full bg-[#ECFDF5] px-2.5 py-0.5 text-[11px] font-semibold text-[#059669]">
                    OK ({c.pinTries}/3)
                  </span>
                );

                return (
                  <tr
                    key={c.cardUid}
                    className={`transition hover:bg-[#F5F7F9]/60 ${
                      isPluggedOnAdmin ? "bg-[#E6F8F7]/40" : ""
                    }`}
                  >
                    <td className="px-4 py-3">
                      <div className="flex items-center gap-2.5">
                        <CardAvatarThumb
                          key={`${c.cardUid}-${c.avatarUrl ?? ""}-${avatarVersion}`}
                          cardUid={c.cardUid}
                          fullName={c.fullName}
                          hasAvatar={c.hasAvatar}
                          avatarUrl={c.avatarUrl}
                          avatarVersion={avatarVersion}
                        />
                        <div className="min-w-0">
                          <p className="truncate font-semibold text-[#0F172A]">
                            {c.fullName}
                          </p>
                          <p className="text-[11px] text-[#64748B]">
                            CCCD: {c.idNumber}
                            {typeof c.walletBalance === "number"
                              ? ` · Ví: ${c.walletBalance.toLocaleString("vi-VN")}₫`
                              : ""}
                          </p>
                        </div>
                      </div>
                    </td>
                    <td className="px-4 py-3 font-mono font-semibold text-[#0F172A]">
                      <div>{c.cardUid}</div>
                      {c.hasPublicKey && (
                        <span className="mt-0.5 inline-flex items-center gap-1 text-[10px] font-sans font-semibold text-[#007F79]">
                          <ShieldCheck className="h-3 w-3" />
                          Đã bảo mật
                        </span>
                      )}
                    </td>
                    <td className="px-4 py-3 font-medium text-[#475569]">
                      {c.customerId}
                    </td>
                    {showStationColumn && (
                      <td className="px-4 py-3 text-[#475569]">
                        {c.stationName || "—"}
                      </td>
                    )}
                    <td className="px-4 py-3">
                      <span
                        className={`inline-flex rounded-full px-2.5 py-0.5 text-[11px] font-semibold ${
                          c.tier === 2
                            ? "bg-[#E6F8F7] text-[#007F79]"
                            : c.tier === 1
                              ? "bg-[#EFF6FF] text-[#1D4ED8]"
                              : "bg-[#F1F5F9] text-[#475569]"
                        }`}
                      >
                        {c.tierName}
                      </span>
                    </td>
                    <td className="px-4 py-3">{cardStatusBadge}</td>
                    <td className="px-4 py-3">{pinBadge}</td>
                    <td className="px-4 py-3">
                      <span className="inline-flex items-center gap-1 rounded-full bg-[#F1F5F9] px-2.5 py-0.5 text-[11px] font-semibold text-[#475569]">
                        <ShieldCheck className="h-3 w-3 text-[#00B5AD]" />
                        Lưu an toàn
                      </span>
                    </td>
                    <td className="px-4 py-3 text-right">
                      <div className="inline-flex flex-wrap items-center justify-end gap-1.5">
                        {onResetPuk && (
                          <button
                            type="button"
                            disabled={rowActionDisabled}
                            onClick={() => {
                              setPendingDeleteCard(null);
                              setPendingResetCard(c);
                              setResetPassword("");
                              setResetError(null);
                            }}
                            className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#00B5AD]/40 bg-[#E6F8F7] px-2.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-60"
                          >
                            <KeyRound className="h-3.5 w-3.5" />
                            <span>Cấp lại PUK</span>
                          </button>
                        )}
                        {isPluggedOnAdmin ? (
                          <span className="inline-flex rounded-lg bg-[#E6F8F7] px-2 py-1 text-[11px] font-semibold text-[#007F79]">
                            Đang cắm
                          </span>
                        ) : isHeldByCustomer ? (
                          <span className="inline-flex rounded-lg border border-[#F59E0B]/40 bg-[#FFFBEB] px-2 py-1 text-[11px] font-semibold text-[#B45309]">
                            Ở trạm khách
                          </span>
                        ) : c.inTray && onPlugCard ? (
                          <button
                            type="button"
                            disabled={rowActionDisabled}
                            onClick={() => onPlugCard(c.cardUid)}
                            className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#00B5AD]/40 bg-[#E6F8F7] px-2.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-60"
                          >
                            <Plug className="h-3.5 w-3.5" />
                            <span>Cắm thẻ</span>
                          </button>
                        ) : !c.inTray && onRestoreVirtualCard ? (
                          <button
                            type="button"
                            disabled={rowActionDisabled}
                            onClick={() => {
                              setPendingDeleteCard(null);
                              setPendingResetCard(null);
                              setPendingRestoreCard(c);
                              setRestorePin("123456");
                              setRestoreError(null);
                            }}
                            title="Khôi phục lại phôi chip ảo jCardSim từ dữ liệu CSDL"
                            className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#6366F1]/40 bg-[#EEF2FF] px-2.5 text-xs font-semibold text-[#4338CA] transition hover:bg-[#E0E7FF] disabled:opacity-60"
                          >
                            <Cpu className="h-3.5 w-3.5" />
                            <span>Khôi phục phôi ảo</span>
                          </button>
                        ) : null}

                        {(onLockCard || onUnlockCard) && (
                          <button
                            type="button"
                            disabled={rowActionDisabled}
                            onClick={() => void handleLockToggle(c)}
                            className={`inline-flex h-8 items-center gap-1 rounded-lg border px-2.5 text-xs font-semibold transition disabled:opacity-60 ${
                              isCardLocked
                                ? "border-[#10B981]/40 bg-[#ECFDF5] text-[#059669] hover:bg-[#D1FAE5]"
                                : "border-[#F59E0B]/40 bg-[#FFFBEB] text-[#B45309] hover:bg-[#FEF3C7]"
                            }`}
                          >
                            {isCardLocked ? (
                              <>
                                <Unlock className="h-3.5 w-3.5" />
                                <span>Mở khóa</span>
                              </>
                            ) : (
                              <>
                                <Lock className="h-3.5 w-3.5" />
                                <span>Khóa</span>
                              </>
                            )}
                          </button>
                        )}

                        {onDeleteCard && (
                          <button
                            type="button"
                            disabled={rowActionDisabled}
                            onClick={() => setPendingDeleteCard(c)}
                            className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#EF4444]/35 bg-[#FEF2F2] px-2.5 text-xs font-semibold text-[#DC2626] transition hover:bg-[#FEE2E2] disabled:opacity-60"
                          >
                            <Trash2 className="h-3.5 w-3.5" />
                            <span>Xóa</span>
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
