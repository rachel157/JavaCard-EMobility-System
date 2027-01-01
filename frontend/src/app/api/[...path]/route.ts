import { NextResponse, type NextRequest } from "next/server";
import {
  buildUpstreamHeaders,
  copyUpstreamResponseHeaders,
  isKioskPath,
  resolveBackendBaseUrl,
} from "@/lib/backendProxy";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

let warnedMissingKey = false;

async function proxyToBackend(request: NextRequest): Promise<Response> {
  const { pathname, search } = request.nextUrl;
  const baseUrl = resolveBackendBaseUrl(process.env.BACKEND_URL);

  let destination: URL;
  try {
    destination = new URL(`${baseUrl}${pathname}${search}`);
  } catch {
    console.error(
      `[xanh-sm] Invalid BACKEND_URL configuration while proxying ${pathname}.`
    );
    return NextResponse.json(
      {
        ok: false,
        error:
          "Cấu hình BACKEND_URL trên máy chủ Frontend không hợp lệ. Vui lòng kiểm tra biến môi trường.",
      },
      { status: 502 }
    );
  }

  const kioskKey = process.env.KIOSK_API_KEY;
  if (isKioskPath(pathname) && !kioskKey && !warnedMissingKey) {
    warnedMissingKey = true;
    console.warn(
      "[xanh-sm] KIOSK_API_KEY is not set on the Next.js server; kiosk API calls will be rejected (401) by the backend."
    );
  }

  const headers = buildUpstreamHeaders(request.headers, pathname, kioskKey);
  const method = request.method.toUpperCase();
  const hasBody = method !== "GET" && method !== "HEAD";

  let body: ArrayBuffer | undefined;
  if (hasBody) {
    const raw = await request.arrayBuffer();
    if (raw.byteLength > 0) {
      body = raw;
    }
  }

  let upstream: Response;
  try {
    upstream = await fetch(destination, {
      method,
      headers,
      body,
      redirect: "manual",
      cache: "no-store",
    });
  } catch (err) {
    const reason = err instanceof Error ? err.message : String(err);
    console.error(
      `[xanh-sm] Upstream proxy error for ${method} ${pathname} -> ${destination.origin}: ${reason}`
    );
    return NextResponse.json(
      {
        ok: false,
        error:
          "Không thể kết nối tới máy chủ Backend. Nếu hệ thống vừa khởi động lại, vui lòng thử lại sau vài giây.",
      },
      { status: 502 }
    );
  }

  const responseHeaders = copyUpstreamResponseHeaders(upstream.headers);
  if (method === "HEAD" || upstream.status === 204 || upstream.status === 304) {
    return new NextResponse(null, {
      status: upstream.status,
      headers: responseHeaders,
    });
  }

  const payload = await upstream.arrayBuffer();
  return new NextResponse(payload, {
    status: upstream.status,
    headers: responseHeaders,
  });
}

export const GET = proxyToBackend;
export const POST = proxyToBackend;
export const PUT = proxyToBackend;
export const PATCH = proxyToBackend;
export const DELETE = proxyToBackend;
export const HEAD = proxyToBackend;
export const OPTIONS = proxyToBackend;
