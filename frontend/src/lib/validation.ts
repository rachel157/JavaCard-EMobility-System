const utf8Encoder = new TextEncoder();

function utf8ByteLength(value: string): number {
  return utf8Encoder.encode(value).length;
}

const CUSTOMER_CODE_REGEX = /^[A-Za-z0-9_-]{3,20}$/;
const FULL_NAME_REGEX = /^[\p{L}\s]+$/u;
const DOB_REGEX = /^(\d{2})\/(\d{2})\/(\d{4})$/;
const ID_NUMBER_REGEX = /^(\d{9}|\d{12})$/;
const PIN_REGEX = /^\d{4,8}$/;
const PUK_REGEX = /^\d{8}$/;
const USERNAME_REGEX = /^[a-zA-Z0-9_.]{4,30}$/;
const PHONE_REGEX = /^0\d{9,10}$/;
const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

const ALLOWED_AVATAR_TYPES = new Set([
  "image/jpeg",
  "image/jpg",
  "image/png",
  "image/webp",
]);

const MAX_AVATAR_BYTES = 5 * 1024 * 1024;

export function validateCustomerCode(v: string): string | null {
  const trimmed = (v ?? "").trim();
  if (!CUSTOMER_CODE_REGEX.test(trimmed) || utf8ByteLength(trimmed) > 20) {
    return "Mã khách hàng từ 3–20 ký tự, chỉ gồm chữ, số, dấu - hoặc _.";
  }
  return null;
}

export function validateFullName(v: string): string | null {
  const trimmed = (v ?? "").trim();
  if (trimmed.length < 2 || !FULL_NAME_REGEX.test(trimmed)) {
    return "Vui lòng nhập họ tên hợp lệ (chỉ gồm chữ cái và khoảng trắng).";
  }
  if (utf8ByteLength(trimmed) > 64) {
    return "Họ tên quá dài để lưu trên thẻ.";
  }
  return null;
}

export function validateDob(v: string, now: Date = new Date()): string | null {
  const trimmed = (v ?? "").trim();
  const match = DOB_REGEX.exec(trimmed);
  if (!match) {
    return "Ngày sinh không hợp lệ (định dạng DD/MM/YYYY, từ 16 tuổi trở lên).";
  }

  const day = Number(match[1]);
  const month = Number(match[2]);
  const year = Number(match[3]);

  if (month < 1 || month > 12 || day < 1 || day > 31) {
    return "Ngày sinh không hợp lệ (định dạng DD/MM/YYYY, từ 16 tuổi trở lên).";
  }

  const candidate = new Date(year, month - 1, day);
  if (
    candidate.getFullYear() !== year ||
    candidate.getMonth() !== month - 1 ||
    candidate.getDate() !== day
  ) {
    return "Ngày sinh không hợp lệ (định dạng DD/MM/YYYY, từ 16 tuổi trở lên).";
  }

  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  if (candidate > today) {
    return "Ngày sinh không hợp lệ (định dạng DD/MM/YYYY, từ 16 tuổi trở lên).";
  }

  let age = today.getFullYear() - year;
  const monthDiff = today.getMonth() - (month - 1);
  if (monthDiff < 0 || (monthDiff === 0 && today.getDate() < day)) {
    age--;
  }

  if (age < 16 || age > 100) {
    return "Ngày sinh không hợp lệ (định dạng DD/MM/YYYY, từ 16 tuổi trở lên).";
  }

  return null;
}

export function validateIdNumber(v: string): string | null {
  const trimmed = (v ?? "").trim();
  if (!ID_NUMBER_REGEX.test(trimmed)) {
    return "Số CCCD / GPLX phải gồm 9 hoặc 12 chữ số.";
  }
  return null;
}

export function validatePin(v: string): string | null {
  const value = v ?? "";
  if (!PIN_REGEX.test(value)) {
    return "Mã PIN phải gồm 4 đến 8 chữ số.";
  }
  return null;
}

export function validatePinConfirm(pin: string, confirm: string): string | null {
  if ((pin ?? "") !== (confirm ?? "")) {
    return "Mã PIN xác nhận không khớp.";
  }
  return null;
}

export function validateNewPinDifferent(oldPin: string, newPin: string): string | null {
  if ((oldPin ?? "") === (newPin ?? "")) {
    return "Mã PIN mới không được trùng với mã PIN hiện tại.";
  }
  return null;
}

export function validatePuk(v: string): string | null {
  const value = (v ?? "").trim();
  if (!PUK_REGEX.test(value)) {
    return "Mã mở khóa (PUK) phải gồm đúng 8 chữ số.";
  }
  return null;
}

export function validateAvatarFile(
  file: { type: string; size: number } | null
): string | null {
  if (!file) {
    return "Chỉ hỗ trợ ảnh JPG, PNG hoặc WebP (tối đa 5 MB).";
  }
  const normalizedType = (file.type ?? "").toLowerCase();
  if (
    !ALLOWED_AVATAR_TYPES.has(normalizedType) ||
    file.size <= 0 ||
    file.size > MAX_AVATAR_BYTES
  ) {
    return "Chỉ hỗ trợ ảnh JPG, PNG hoặc WebP (tối đa 5 MB).";
  }
  return null;
}

export function validateUsername(v: string): string | null {
  const trimmed = (v ?? "").trim();
  if (!USERNAME_REGEX.test(trimmed)) {
    return "Tên đăng nhập từ 4–30 ký tự, không dấu, không khoảng trắng.";
  }
  return null;
}

export function validatePassword(v: string): string | null {
  const value = v ?? "";
  if (value.length < 6) {
    return "Mật khẩu phải có ít nhất 6 ký tự.";
  }
  return null;
}

/**
 * Customer app password policy (mirrors backend ValidationRules.checkCustomerPassword):
 * 8–128 characters, at least one letter and at least one digit.
 * Used for register, activation and the new password on change-password.
 * Login input is NOT checked with this rule so legacy accounts can still sign in.
 */
export function validateCustomerPassword(v: string): string | null {
  const value = v ?? "";
  if (
    value.length < 8 ||
    value.length > 128 ||
    !/\p{L}/u.test(value) ||
    !/\p{Nd}/u.test(value)
  ) {
    return "Mật khẩu phải có ít nhất 8 ký tự, gồm cả chữ cái và chữ số.";
  }
  return null;
}

/** Activation code issued once by staff: 10 chars from A–Z2–9 (no 0/O/1/I). */
const ACTIVATION_CODE_REGEX = /^[A-HJ-NP-Z2-9]{10}$/;

export function normalizeActivationCode(v: string): string {
  return (v ?? "").replace(/[\s-]/g, "").toUpperCase();
}

export function validateActivationCode(v: string): string | null {
  if (!ACTIVATION_CODE_REGEX.test(normalizeActivationCode(v))) {
    return "Mã kích hoạt gồm 10 ký tự (chữ in hoa và số) do nhân viên cấp khi phát hành thẻ.";
  }
  return null;
}

export function validatePhone(v: string): string | null {
  const trimmed = (v ?? "").trim();
  if (!PHONE_REGEX.test(trimmed)) {
    return "Số điện thoại không hợp lệ (gồm 10–11 chữ số, bắt đầu bằng 0).";
  }
  return null;
}

export function validateOptionalDob(
  v: string,
  now: Date = new Date()
): string | null {
  const trimmed = (v ?? "").trim();
  if (!trimmed) {
    return null;
  }
  return validateDob(trimmed, now);
}

export function validateOptionalPhone(v: string): string | null {
  const trimmed = (v ?? "").trim();
  if (!trimmed) {
    return null;
  }
  return validatePhone(trimmed);
}

export function validateOptionalEmail(v: string): string | null {
  const trimmed = (v ?? "").trim();
  if (!trimmed) {
    return null;
  }
  if (trimmed.length > 120 || !EMAIL_REGEX.test(trimmed)) {
    return "Địa chỉ email không hợp lệ.";
  }
  return null;
}
