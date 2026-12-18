/**
 * Generate a cryptographically secure 8-digit PUK using Web Crypto API
 * with rejection sampling (byte < 250) to avoid modulo bias.
 */
export function generateSecurePuk(): string {
  const digits: string[] = [];
  const buf = new Uint8Array(16);
  while (digits.length < 8) {
    globalThis.crypto.getRandomValues(buf);
    for (let i = 0; i < buf.length && digits.length < 8; i++) {
      if (buf[i] < 250) {
        digits.push(String(buf[i] % 10));
      }
    }
  }
  return digits.join("");
}
