import type {
  ApiEnvelope,
  CustomerAppOverview,
  KioskSide,
  KioskState,
  StaffUser,
} from "@/types/kiosk";

export class ApiError extends Error {
  status: number;
  fieldErrors?: Record<string, string>;

  constructor(message: string, status: number, fieldErrors?: Record<string, string>) {
    super(message);
    this.name = "ApiError";
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

const SYNC_CHANNEL_NAME = "xanhsm-kiosk-sync";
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
      (response.status === 401
        ? "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại."
        : response.status === 403
          ? "Bạn không có quyền thực hiện thao tác này."
          : DEFAULT_ERROR_MESSAGE);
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
    const message = envelope?.error || "Không thể tải ảnh đại diện lên thẻ.";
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
      envelope?.error || "Không thể tải ảnh đại diện lên hệ thống.";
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
      envelope?.error || "Không thể tải ảnh đại diện lên Cloudflare R2.";
    throw new ApiError(message, response.status, envelope?.fieldErrors);
  }

  broadcastSync("admin", "/api/staff/profile/avatar");
  return envelope.data as StaffUser;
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
