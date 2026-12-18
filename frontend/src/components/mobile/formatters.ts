export function formatVnd(amount: number | null | undefined): string {
  const value = typeof amount === "number" && Number.isFinite(amount) ? amount : 0;
  return `${new Intl.NumberFormat("vi-VN").format(Math.round(value))} đ`;
}

export function formatDuration(durationSec: number | null | undefined): string {
  const total = Math.max(0, Math.floor(durationSec ?? 0));
  const hours = Math.floor(total / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  const seconds = total % 60;
  if (hours > 0) {
    return `${hours}g ${minutes}p`;
  }
  if (minutes > 0) {
    return `${minutes} phút ${seconds} giây`;
  }
  return `${seconds} giây`;
}

export function formatElapsedTimer(isoStart: string | null | undefined, nowMs: number): string {
  if (!isoStart) return "00:00";
  const startMs = Date.parse(isoStart);
  if (Number.isNaN(startMs)) return "00:00";
  const diffSec = Math.max(0, Math.floor((nowMs - startMs) / 1000));
  const hours = Math.floor(diffSec / 3600);
  const minutes = Math.floor((diffSec % 3600) / 60);
  const seconds = diffSec % 60;
  const pad = (n: number) => String(n).padStart(2, "0");
  return hours > 0
    ? `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`
    : `${pad(minutes)}:${pad(seconds)}`;
}

export function formatDateTime(iso: string | null | undefined): string {
  if (!iso) return "—";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "—";
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  }).format(date);
}

export function getInitials(fullName: string | null | undefined): string {
  const parts = (fullName ?? "")
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  if (parts.length === 0) return "SM";
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function formatCardUid(uid: string | null | undefined): string {
  const clean = (uid ?? "").trim().toUpperCase();
  if (!clean) return "—";
  if (clean.includes(" ") || clean.includes(":") || clean.includes("-")) return clean;
  return clean.replace(/(.{4})/g, "$1 ").trim();
}
