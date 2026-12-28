import type { NextConfig } from "next";

// All /api/* traffic is proxied to the backend by src/middleware.ts, which also
// injects the server-only kiosk device key (KIOSK_API_KEY). Do NOT add the key
// (or anything secret) to `env` here: values in `env` are inlined into client
// bundles.
const nextConfig: NextConfig = {};

export default nextConfig;
