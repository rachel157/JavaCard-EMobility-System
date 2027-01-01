export const KIOSK_KEY_HEADER = "x-kiosk-key";

/** Must match backend KioskApiKeyFilter. */
const KIOSK_PATH_PREFIXES = [
  "/api/state",
  "/api/info",
  "/api/avatar",
  "/api/card",
  "/api/pin",
  "/api/rental",
];

const STRIPPED_REQUEST_HEADERS = new Set([
  "host",
  "connection",
  "keep-alive",
  "proxy-authenticate",
  "proxy-authorization",
  "te",
  "trailer",
  "transfer-encoding",
  "upgrade",
  "content-length",
  "accept-encoding",
  KIOSK_KEY_HEADER,
]);

const STRIPPED_RESPONSE_HEADERS = new Set([
  "set-cookie",
  "content-encoding",
  "content-length",
  "transfer-encoding",
  "connection",
  "keep-alive",
]);

export function isKioskPath(pathname: string): boolean {
  return KIOSK_PATH_PREFIXES.some(
    (prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`)
  );
}

export function resolveBackendBaseUrl(rawUrl?: string): string {
  const trimmed = (rawUrl ?? "").trim().replace(/\/+$/, "");
  return trimmed || "http://127.0.0.1:8090";
}

export function buildUpstreamHeaders(
  incoming: Headers,
  pathname: string,
  kioskApiKey?: string
): Headers {
  const headers = new Headers();
  incoming.forEach((value, key) => {
    const lower = key.toLowerCase();
    if (!STRIPPED_REQUEST_HEADERS.has(lower) && !lower.startsWith("x-vercel-")) {
      headers.append(key, value);
    }
  });

  if (isKioskPath(pathname)) {
    const trimmedKey = (kioskApiKey ?? "").trim();
    if (trimmedKey) {
      headers.set(KIOSK_KEY_HEADER, trimmedKey);
    }
  }
  return headers;
}

export function copyUpstreamResponseHeaders(upstreamHeaders: Headers): Headers {
  const out = new Headers();
  upstreamHeaders.forEach((value, key) => {
    if (!STRIPPED_RESPONSE_HEADERS.has(key.toLowerCase())) {
      out.append(key, value);
    }
  });

  const setCookies =
    typeof upstreamHeaders.getSetCookie === "function"
      ? upstreamHeaders.getSetCookie()
      : [];
  if (setCookies.length > 0) {
    for (const cookie of setCookies) {
      out.append("set-cookie", cookie);
    }
  } else {
    const single = upstreamHeaders.get("set-cookie");
    if (single) {
      out.append("set-cookie", single);
    }
  }
  return out;
}
