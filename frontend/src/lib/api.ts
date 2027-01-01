import type {
  ApiEnvelope,
  CustomerAppOverview,
  KioskSide,
  KioskState,
  StaffSnapshot,
  StaffUser,
} from "@/types/kiosk";

const KIOSK_DEVICE_ERROR_PREFIX = "Thiết bị Kiosk chưa được xác thực";

export class ApiError extends Error {
  status: number;
  fieldErrors?: Record<string, string>;
  /**
   * True when the backend rejected the *kiosk device key* (server misconfiguration:
   * KIOSK_API_KEY missing/wrong on the Next.js server), as opposed to an expired
   * user session. Both are HTTP 401, but only the latter should send the user
   * back to a login page.
   */
  kioskDeviceRejected: boolean;

  constructor(message: string, status: number, fieldErrors?: Record<string, string>) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.fieldErrors = fieldErrors;
    this.kioskDeviceRejected =
      status === 401 && message.startsWith(KIOSK_DEVICE_ERROR_PREFIX);
  }
}

/** 401 caused by an expired/revoked login session (not by the kiosk device key). */
export function isSessionExpired(err: unknown): boolean {
  return err instanceof ApiError && err.status === 401 && !err.kioskDeviceRejected;
}

const SYNC_CHANNEL_NAME = "xanhsm-kiosk-sync";

/**
 * Anti-CSRF marker required by the backend (RequestedWithFilter) on every
 * non-GET /api/** request, including login and multipart uploads. A cross-site
 * form/navigation cannot set a custom header, and a cross-origin fetch that sets
 * it would need a CORS preflight the backend never grants.
 *
 * NOTE: the kiosk device key (X-Kiosk-Key) is NOT set here. It is injected
 * server-side by src/app/api/[...path]/route.ts so it never reaches browser JavaScript.
 */
export const REQUESTED_WITH_HEADER = "X-Requested-With";
export const REQUESTED_WITH_VALUE = "XanhSM";
const DEFAULT_ERROR_MESSAGE = "Không thể kết nối đến hệ thống. Vui lòng thử lại.";

export async function apiRequest<T>(
  side: KioskSide,
  method: string,
  path: string,
  body?: unknown
): Promise<T> {
  const headers: Record<string, string> = {
    "X-Kiosk-Side": side,
  };
  if (method.toUpperCase() !== "GET" && method.toUpperCase() !== "HEAD") {
    headers[REQUESTED_WITH_HEADER] = REQUESTED_WITH_VALUE;
  }

  let payload: string | undefined;
  if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payload = JSON.stringify(body);
  }

  let response: Response;
  try {
    response = await fetch(path, {
      method,
      headers,
      credentials: "include",
      body: payload,
      cache: "no-store",
    });
  } catch {
    throw new ApiError(DEFAULT_ERROR_MESSAGE, 0);
  }

  let envelope: ApiEnvelope<T> | null = null;
  try {
    envelope = (await response.json()) as ApiEnvelope<T>;
  } catch {
    envelope = null;
  }

  if (!response.ok || !envelope || !envelope.ok) {
    const message =
      envelope?.error ||
      fallbackMessageForStatus(response.status, DEFAULT_ERROR_MESSAGE);
    throw new ApiError(message, response.status, envelope?.fieldErrors);
  }

  if (method.toUpperCase() !== "GET") {
    broadcastSync(side, path);
  }

  return envelope.data as T;
}

export async function uploadAvatar(
  side: KioskSide,
  file: File
): Promise<KioskState> {
  const formData = new FormData();
  formData.append("file", file);

  let response: Response;
  try {
    response = await fetch("/api/avatar", {
      method: "POST",
      headers: {
        "X-Kiosk-Side": side,
        [REQUESTED_WITH_HEADER]: REQUESTED_WITH_VALUE,
      },
      credentials: "include",
      body: formData,
      cache: "no-store",
    });
  } catch {
    throw new ApiError(DEFAULT_ERROR_MESSAGE, 0);
  }

  let envelope: ApiEnvelope<KioskState> | null = null;
  try {
    envelope = (await response.json()) as ApiEnvelope<KioskState>;
  } catch {
    envelope = null;
  }

  if (!response.ok || !envelope || !envelope.ok) {
    const message = envelope?.error ||
      fallbackMessageForStatus(response.status, "Không thể tải ảnh đại diện lên thẻ.");
    throw new ApiError(message, response.status, envelope?.fieldErrors);
  }

  broadcastSync(side, "/api/avatar");
  return envelope.data as KioskState;
}

export async function uploadCustomerAvatar(
  file: File
): Promise<CustomerAppOverview> {
  const formData = new FormData();
  formData.append("file", file);

  let response: Response;
  try {
    response = await fetch("/api/customer/avatar", {
      method: "POST",
      headers: { [REQUESTED_WITH_HEADER]: REQUESTED_WITH_VALUE },
      credentials: "include",
      body: formData,
      cache: "no-store",
    });
  } catch {
    throw new ApiError(DEFAULT_ERROR_MESSAGE, 0);
  }

  let envelope: ApiEnvelope<CustomerAppOverview> | null = null;
  try {
    envelope = (await response.json()) as ApiEnvelope<CustomerAppOverview>;
  } catch {
    envelope = null;
  }

  if (!response.ok || !envelope || !envelope.ok) {
    const message =
      envelope?.error ||
      fallbackMessageForStatus(response.status, "Không thể tải ảnh đại diện lên hệ thống.");
    throw new ApiError(message, response.status, envelope?.fieldErrors);
  }

  broadcastSync("customer", "/api/customer/avatar");
  return envelope.data as CustomerAppOverview;
}

export async function uploadStaffAvatar(file: File): Promise<StaffUser> {
  const formData = new FormData();
  formData.append("file", file);

  let response: Response;
  try {
    response = await fetch("/api/staff/profile/avatar", {
      method: "POST",
      headers: { [REQUESTED_WITH_HEADER]: REQUESTED_WITH_VALUE },
      credentials: "include",
      body: formData,
      cache: "no-store",
    });
  } catch {
    throw new ApiError(DEFAULT_ERROR_MESSAGE, 0);
  }

  let envelope: ApiEnvelope<StaffUser> | null = null;
  try {
    envelope = (await response.json()) as ApiEnvelope<StaffUser>;
  } catch {
    envelope = null;
  }

  if (!response.ok || !envelope || !envelope.ok) {
    const message =
      envelope?.error ||
      fallbackMessageForStatus(response.status, "Không thể tải ảnh đại diện lên hệ thống.");
    throw new ApiError(message, response.status, envelope?.fieldErrors);
  }

  broadcastSync("admin", "/api/staff/profile/avatar");
  return envelope.data as StaffUser;
}

export async function uploadStaffCardAvatar(
  cardUid: string,
  file: File
): Promise<{ state: KioskState; admin: StaffSnapshot }> {
  const formData = new FormData();
  formData.append("file", file);
  const path = `/api/staff/cards/${encodeURIComponent(cardUid)}/avatar`;

  let response: Response;
  try {
    response = await fetch(path, {
      method: "POST",
      headers: { [REQUESTED_WITH_HEADER]: REQUESTED_WITH_VALUE },
      credentials: "include",
      body: formData,
      cache: "no-store",
    });
  } catch {
    throw new ApiError(DEFAULT_ERROR_MESSAGE, 0);
  }

  let envelope: ApiEnvelope<{ state: KioskState; admin: StaffSnapshot }> | null = null;
  try {
    envelope = (await response.json()) as ApiEnvelope<{
      state: KioskState;
      admin: StaffSnapshot;
    }>;
  } catch {
    envelope = null;
  }

  if (!response.ok || !envelope || !envelope.ok) {
    const message =
      envelope?.error ||
      fallbackMessageForStatus(
        response.status,
        "Không thể lưu ảnh đại diện hồ sơ thẻ."
      );
    throw new ApiError(message, response.status, envelope?.fieldErrors);
  }

  broadcastSync("admin", path);
  return envelope.data as { state: KioskState; admin: StaffSnapshot };
}

/**
 * Used only when the backend did not send a JSON envelope with an `error`
 * (the backend's own messages, e.g. the Vietnamese 429 throttle text, always win).
 */
export function fallbackMessageForStatus(status: number, fallback: string): string {
  switch (status) {
    case 401:
      return "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.";
    case 403:
      return "Bạn không có quyền thực hiện thao tác này.";
    case 429:
      return "Bạn thao tác quá nhiều lần. Vui lòng thử lại sau ít phút.";
    default:
      return fallback;
  }
}

interface SyncMessage {
  from: KioskSide;
  path: string;
  ts: number;
}

export function broadcastSync(from: KioskSide, path: string): void {
  if (typeof window === "undefined" || typeof BroadcastChannel === "undefined") {
    return;
  }
  try {
    const channel = new BroadcastChannel(SYNC_CHANNEL_NAME);
    const msg: SyncMessage = { from, path, ts: Date.now() };
    channel.postMessage(msg);
    channel.close();
  } catch {
    // Ignore environments where BroadcastChannel is restricted
  }
}

export function subscribeSync(
  selfSide: KioskSide,
  onSync: () => void
): () => void {
  if (typeof window === "undefined" || typeof BroadcastChannel === "undefined") {
    return () => {};
  }
  try {
    const channel = new BroadcastChannel(SYNC_CHANNEL_NAME);
    const handler = (event: MessageEvent<SyncMessage>) => {
      const data = event.data;
      if (data && data.from !== selfSide) {
        onSync();
      }
    };
    channel.addEventListener("message", handler);
    return () => {
      channel.removeEventListener("message", handler);
      channel.close();
    };
  } catch {
    return () => {};
  }
}
