import { NextResponse, type NextRequest } from "next/server";

/**
 * Server-side reverse proxy for every /api/* call made by the browser.
 *
 * The backend protects the kiosk endpoints (KioskApiKeyFilter) with a device key
 * sent in the `X-Kiosk-Key` header. That key identifies *this Next.js server*
 * (the kiosk device), so it must never be shipped to the browser:
 *
 *  - it is read from the server-only env var `KIOSK_API_KEY` (no NEXT_PUBLIC_
 *    prefix, not listed in next.config `env`), so it is never inlined into a
 *    client bundle;
 *  - it is added here, on the server, as a *request* header override for the
 *    upstream (proxied) request only. Next.js strips its internal
 *    `x-middleware-*` transport headers before the response goes to the client,
 *    and the backend never echoes request headers back;
 *  - any `X-Kiosk-Key` sent by the client is discarded, so a caller cannot
 *    probe or override the key.
 *
 * The rewrite streams the request body (JSON and multipart avatar uploads) and
 * passes the response status, body and every Set-Cookie header through
 * unchanged, exactly like the previous next.config.ts rewrite did. Next's proxy
 * also appends the client address to X-Forwarded-For, which the backend trusts
 * (last hop only) because this server is in its TRUSTED_PROXIES list.
 *
 * Runs on the Node.js runtime so `process.env` is read at request time from the
 * real server environment (a key change needs a restart, not a rebuild).
 */

const KIOSK_KEY_HEADER = "x-kiosk-key";

/** Must match backend KioskApiKeyFilter. */
const KIOSK_PATH_PREFIXES = [
  "/api/state",
  "/api/info",
  "/api/avatar",
  "/api/card",
  "/api/pin",
  "/api/rental",
];

function isKioskPath(pathname: string): boolean {
  return KIOSK_PATH_PREFIXES.some(
    (prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`)
  );
}

function backendBaseUrl(): string {
  return (process.env.BACKEND_URL || "http://127.0.0.1:8090").replace(/\/+$/, "");
}

let warnedMissingKey = false;

export function middleware(request: NextRequest) {
  const { pathname, search } = request.nextUrl;
  const destination = new URL(`${backendBaseUrl()}${pathname}${search}`);

  const headers = new Headers(request.headers);
  headers.delete(KIOSK_KEY_HEADER);

  if (isKioskPath(pathname)) {
    const kioskKey = process.env.KIOSK_API_KEY;
    if (kioskKey) {
      headers.set(KIOSK_KEY_HEADER, kioskKey);
    } else if (!warnedMissingKey) {
      warnedMissingKey = true;
      console.warn(
        "[xanh-sm] KIOSK_API_KEY is not set on the Next.js server; kiosk API calls will be rejected (401) by the backend."
      );
    }
  }

  return NextResponse.rewrite(destination, { request: { headers } });
}

export const config = {
  matcher: "/api/:path*",
  runtime: "nodejs",
};
