import type { NextConfig } from "next";

// All /api/* traffic is proxied to the backend by src/app/api/[...path]/route.ts,
// which strips client Host/X-Kiosk-Key headers and injects the server-only kiosk
// device key (KIOSK_API_KEY). Do NOT add secrets to `env` here.
const nextConfig: NextConfig = {};

export default nextConfig;
