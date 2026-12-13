"use client";

import React from "react";
import { CreditCard, Plug, Plus, Unplug, Usb } from "lucide-react";
import type { KioskState } from "@/types/kiosk";

export interface CardConnectionBarProps {
  state: KioskState | null;
  selectedReader?: string;
  onSelectReader?: (reader: string) => void;
  onChangeMode: (mode: "sim" | "pcsc") => void;
  onSelectSim: (slotId: string) => void;
  onConnect: () => void;
  onDisconnect: () => void;
  showAddCard?: boolean;
  onAddCard?: () => void;
  busy?: boolean;
}

export function CardConnectionBar({
  state,
  selectedReader,
  onSelectReader,
  onChangeMode,
  onSelectSim,
  onConnect,
  onDisconnect,
  showAddCard = false,
  onAddCard,
  busy = false,
}: CardConnectionBarProps) {
  const mode = state?.mode ?? "sim";
  const connected = Boolean(state?.connected);
  const simCards = state?.simCards ?? [];
  const readers = state?.readers ?? [];
  const activeSlotId = state?.activeSlotId ?? "";
  const blockedBy = state?.blockedBy ?? "";

  const currentSim = simCards.find((s) => s.slotId === activeSlotId);
  const isBlocked = Boolean(blockedBy) || Boolean(currentSim?.busyByOther);

  return (
    <div className="flex flex-wrap items-center gap-2 rounded-xl border border-[#E2E8F0] bg-[#F5F7F9] px-2.5 py-1.5">
      <div
        className="inline-flex rounded-lg bg-white p-0.5 shadow-xs ring-1 ring-[#E2E8F0]"
        role="group"
        aria-label="Chế độ kết nối thẻ"
      >
        <button
          type="button"
          disabled={busy}
          onClick={() => onChangeMode("sim")}
          className={`inline-flex items-center gap-1 rounded-md px-2.5 py-1 text-xs font-semibold transition ${
            mode === "sim"
              ? "bg-[#00B5AD] text-white shadow-xs"
              : "text-[#475569] hover:text-[#0F172A]"
          } disabled:opacity-60`}
        >
          <CreditCard className="h-3.5 w-3.5" />
          <span>Thẻ ảo</span>
        </button>
        <button
          type="button"
          disabled={busy}
          onClick={() => onChangeMode("pcsc")}
          className={`inline-flex items-center gap-1 rounded-md px-2.5 py-1 text-xs font-semibold transition ${
            mode === "pcsc"
              ? "bg-[#00B5AD] text-white shadow-xs"
              : "text-[#475569] hover:text-[#0F172A]"
          } disabled:opacity-60`}
        >
          <Usb className="h-3.5 w-3.5" />
          <span>Đầu đọc thẻ</span>
        </button>
      </div>

      {mode === "sim" ? (
        <select
          aria-label="Chọn thẻ ảo"
          value={activeSlotId}
          disabled={busy || simCards.length === 0}
          onChange={(e) => onSelectSim(e.target.value)}
          className="h-8 max-w-[240px] rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-medium text-[#0F172A] focus:border-[#00B5AD] focus:outline-none disabled:opacity-60"
        >
          {simCards.length === 0 ? (
            <option value="">Chưa có thẻ</option>
          ) : (
            simCards.map((slot) => (
              <option key={slot.slotId} value={slot.slotId}>
                {slot.label}
              </option>
            ))
          )}
        </select>
      ) : (
        <select
          aria-label="Chọn đầu đọc thẻ"
          value={selectedReader ?? readers[0] ?? ""}
          disabled={busy || readers.length === 0}
          onChange={(e) => onSelectReader?.(e.target.value)}
          className="h-8 max-w-[240px] rounded-lg border border-[#E2E8F0] bg-white px-2.5 text-xs font-medium text-[#0F172A] focus:border-[#00B5AD] focus:outline-none disabled:opacity-60"
        >
          {readers.length === 0 ? (
            <option value="">Không tìm thấy đầu đọc thẻ</option>
          ) : (
            readers.map((reader) => (
              <option key={reader} value={reader}>
                {reader}
              </option>
            ))
          )}
        </select>
      )}

      {connected ? (
        <button
          type="button"
          disabled={busy}
          onClick={onDisconnect}
          className="inline-flex h-8 items-center gap-1.5 rounded-lg border border-[#EF4444]/30 bg-[#FEF2F2] px-3 text-xs font-semibold text-[#EF4444] transition hover:bg-[#FEE2E2] disabled:opacity-60"
        >
          <Unplug className="h-3.5 w-3.5" />
          <span>Rút thẻ</span>
        </button>
      ) : (
        <button
          type="button"
          disabled={busy || isBlocked || (mode === "pcsc" && readers.length === 0)}
          onClick={onConnect}
          title={
            isBlocked
              ? "Thẻ đang được sử dụng ở màn hình khác"
              : undefined
          }
          className="inline-flex h-8 items-center gap-1.5 rounded-lg bg-[#00B5AD] px-3 text-xs font-semibold text-white shadow-xs transition hover:bg-[#009B94] disabled:cursor-not-allowed disabled:opacity-50"
        >
          <Plug className="h-3.5 w-3.5" />
          <span>Cắm thẻ</span>
        </button>
      )}

      {showAddCard && mode === "sim" && onAddCard && (
        <button
          type="button"
          disabled={busy}
          onClick={onAddCard}
          className="inline-flex h-8 items-center gap-1 rounded-lg border border-[#00B5AD]/40 bg-[#E6F8F7] px-2.5 text-xs font-semibold text-[#007F79] transition hover:bg-[#D1F2F0] disabled:opacity-60"
        >
          <Plus className="h-3.5 w-3.5" />
          <span>Thêm thẻ mới</span>
        </button>
      )}
    </div>
  );
}
