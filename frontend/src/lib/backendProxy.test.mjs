import assert from "node:assert/strict";
import test from "node:test";
import {
  buildUpstreamHeaders,
  copyUpstreamResponseHeaders,
  isKioskPath,
  resolveBackendBaseUrl,
} from "./backendProxy.ts";

test("isKioskPath matches only the 6 kiosk prefixes and ignores staff/admin/auth/customer", () => {
  assert.equal(isKioskPath("/api/state"), true);
  assert.equal(isKioskPath("/api/card/connect"), true);
  assert.equal(isKioskPath("/api/pin/verify"), true);
  assert.equal(isKioskPath("/api/rental/swap-battery"), true);
  assert.equal(isKioskPath("/api/info"), true);
  assert.equal(isKioskPath("/api/avatar"), true);

  assert.equal(isKioskPath("/api/auth/me"), false);
  assert.equal(isKioskPath("/api/staff/cards"), false);
  assert.equal(isKioskPath("/api/admin/wallet-transactions"), false);
  assert.equal(isKioskPath("/api/customer/me"), false);
  assert.equal(isKioskPath("/api/cards"), false);
});

test("resolveBackendBaseUrl trims trailing slashes and falls back to localhost:8090", () => {
  assert.equal(
    resolveBackendBaseUrl("https://xanh-sm-backend.onrender.com///"),
    "https://xanh-sm-backend.onrender.com"
  );
  assert.equal(resolveBackendBaseUrl("  "), "http://127.0.0.1:8090");
  assert.equal(resolveBackendBaseUrl(undefined), "http://127.0.0.1:8090");
});

test("buildUpstreamHeaders strips host/hop-by-hop/spoofed kiosk key and injects real key only for kiosk paths", () => {
  const incoming = new Headers({
    host: "xanh-sm.vercel.app",
    connection: "keep-alive",
    "content-length": "42",
    "accept-encoding": "gzip, deflate, br",
    cookie: "xanhsm_token=abc.def.ghi",
    "x-requested-with": "XanhSM",
    "x-kiosk-side": "customer",
    "x-kiosk-key": "spoofed-client-key",
    "x-forwarded-for": "203.0.113.10",
  });

  const kioskHeaders = buildUpstreamHeaders(incoming, "/api/state", "real-server-key");
  assert.equal(kioskHeaders.get("host"), null);
  assert.equal(kioskHeaders.get("connection"), null);
  assert.equal(kioskHeaders.get("content-length"), null);
  assert.equal(kioskHeaders.get("accept-encoding"), null);
  assert.equal(kioskHeaders.get("x-kiosk-key"), "real-server-key");
  assert.equal(kioskHeaders.get("cookie"), "xanhsm_token=abc.def.ghi");
  assert.equal(kioskHeaders.get("x-requested-with"), "XanhSM");
  assert.equal(kioskHeaders.get("x-kiosk-side"), "customer");
  assert.equal(kioskHeaders.get("x-forwarded-for"), "203.0.113.10");

  const authHeaders = buildUpstreamHeaders(incoming, "/api/auth/me", "real-server-key");
  assert.equal(authHeaders.get("x-kiosk-key"), null);
  assert.equal(authHeaders.get("host"), null);
  assert.equal(authHeaders.get("cookie"), "xanhsm_token=abc.def.ghi");
});

test("copyUpstreamResponseHeaders preserves multiple Set-Cookie headers and strips content-encoding", () => {
  const upstream = new Headers({
    "content-type": "application/json;charset=UTF-8",
    "cache-control": "no-store",
    "content-encoding": "gzip",
    "content-length": "123",
    "transfer-encoding": "chunked",
  });
  upstream.append("set-cookie", "xanhsm_token=aaa; Path=/; HttpOnly; Secure");
  upstream.append("set-cookie", "other_cookie=bbb; Path=/");

  const copied = copyUpstreamResponseHeaders(upstream);
  assert.equal(copied.get("content-type"), "application/json;charset=UTF-8");
  assert.equal(copied.get("cache-control"), "no-store");
  assert.equal(copied.get("content-encoding"), null);
  assert.equal(copied.get("content-length"), null);
  assert.equal(copied.get("transfer-encoding"), null);
  assert.deepEqual(copied.getSetCookie(), [
    "xanhsm_token=aaa; Path=/; HttpOnly; Secure",
    "other_cookie=bbb; Path=/",
  ]);
});
