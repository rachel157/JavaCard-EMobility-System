import test from "node:test";
import assert from "node:assert/strict";
import {
  normalizeActivationCode,
  validateActivationCode,
  validateAvatarFile,
  validateCustomerPassword,
  validateCustomerCode,
  validateDob,
  validateFullName,
  validateIdNumber,
  validateNewPinDifferent,
  validateOptionalDob,
  validateOptionalEmail,
  validateOptionalPhone,
  validatePassword,
  validatePhone,
  validatePin,
  validatePinConfirm,
  validatePuk,
  validateUsername,
} from "./validation.ts";
import { formatCardUid } from "../components/mobile/formatters.ts";

test("validateCustomerCode accepts valid codes and rejects invalid ones", () => {
  assert.equal(validateCustomerCode("KH-001"), null);
  assert.equal(validateCustomerCode("USER_2026"), null);
  assert.equal(validateCustomerCode("abc"), null);
  assert.equal(validateCustomerCode("12345678901234567890"), null);

  assert.ok(validateCustomerCode("ab"));
  assert.ok(validateCustomerCode("123456789012345678901"));
  assert.ok(validateCustomerCode("KH 001"));
  assert.ok(validateCustomerCode("KH@001"));
  assert.ok(validateCustomerCode("Khách01"));
});

test("validateFullName accepts Vietnamese names and enforces length and characters", () => {
  assert.equal(validateFullName("Nguyễn Văn An"), null);
  assert.equal(validateFullName("Trần Thị Bích Ngọc"), null);
  assert.equal(validateFullName("  Lê Minh  "), null);

  assert.ok(validateFullName("A"));
  assert.ok(validateFullName("   "));
  assert.ok(validateFullName("Nguyễn Văn 123"));
  assert.ok(validateFullName("Nguyễn_Văn_An"));
  // Exceeds 64 bytes in UTF-8
  const longVietnamese = "Nguyễn Thị Phương Thảo Hoàng Gia Bảo Minh Anh Khang Việt Nam";
  assert.equal(validateFullName(longVietnamese), "Họ tên quá dài để lưu trên thẻ.");
});

test("validateDob blocks impossible dates, future dates, and out-of-range ages", () => {
  const fixedNow = new Date(2026, 5, 15); // 15/06/2026

  assert.equal(validateDob("15/06/2010", fixedNow), null); // exact 16
  assert.equal(validateDob("29/02/2000", fixedNow), null); // leap year
  assert.equal(validateDob("01/01/1995", fixedNow), null);
  assert.equal(validateDob("15/06/1926", fixedNow), null); // exact 100

  assert.ok(validateDob("31/02/2000", fixedNow));
  assert.ok(validateDob("30/02/2000", fixedNow));
  assert.ok(validateDob("29/02/2001", fixedNow));
  assert.ok(validateDob("31/04/2000", fixedNow));
  assert.ok(validateDob("2000-01-01", fixedNow));
  assert.ok(validateDob("16/06/2010", fixedNow)); // 15 years old
  assert.ok(validateDob("16/06/2026", fixedNow)); // future
  assert.ok(validateDob("15/06/1925", fixedNow)); // 101 years old
});

test("validateIdNumber accepts 9 or 12 digits only", () => {
  assert.equal(validateIdNumber("123456789"), null);
  assert.equal(validateIdNumber("001099012345"), null);

  assert.ok(validateIdNumber("12345678"));
  assert.ok(validateIdNumber("1234567890"));
  assert.ok(validateIdNumber("00109901234A"));
  assert.ok(validateIdNumber(""));
});

test("validatePin, validatePinConfirm, and validateNewPinDifferent", () => {
  assert.equal(validatePin("1234"), null);
  assert.equal(validatePin("12345678"), null);
  assert.ok(validatePin("123"));
  assert.ok(validatePin("123456789"));
  assert.ok(validatePin("12a4"));

  assert.equal(validatePinConfirm("123456", "123456"), null);
  assert.ok(validatePinConfirm("123456", "654321"));

  assert.equal(validateNewPinDifferent("1234", "5678"), null);
  assert.ok(validateNewPinDifferent("1234", "1234"));
});

test("validatePuk requires exact 8 digits", () => {
  assert.equal(validatePuk("12345678"), null);
  assert.ok(validatePuk("1234567"));
  assert.ok(validatePuk("123456789"));
  assert.ok(validatePuk("1234abcd"));
});

test("validateAvatarFile checks MIME type and 5MB cap", () => {
  assert.equal(validateAvatarFile({ type: "image/jpeg", size: 1024 }), null);
  assert.equal(validateAvatarFile({ type: "image/png", size: 5 * 1024 * 1024 }), null);
  assert.equal(validateAvatarFile({ type: "image/webp", size: 2048 }), null);

  assert.ok(validateAvatarFile(null));
  assert.ok(validateAvatarFile({ type: "image/gif", size: 1024 }));
  assert.ok(validateAvatarFile({ type: "application/pdf", size: 1024 }));
  assert.ok(validateAvatarFile({ type: "image/jpeg", size: 0 }));
  assert.ok(validateAvatarFile({ type: "image/jpeg", size: 5 * 1024 * 1024 + 1 }));
});

test("validateUsername and validatePassword", () => {
  assert.equal(validateUsername("staff.hn01"), null);
  assert.equal(validateUsername("admin_01"), null);
  assert.ok(validateUsername("abc"));
  assert.ok(validateUsername("staff hn"));
  assert.ok(validateUsername("nhânviên"));

  assert.equal(validatePassword("123456"), null);
  assert.equal(validatePassword("Staff@2026"), null);
  assert.ok(validatePassword("12345"));
  assert.ok(validatePassword(""));
});

test("validateOptionalDob and validateOptionalPhone allow blank and validate non-blank", () => {
  const fixedNow = new Date(2026, 5, 15);
  assert.equal(validateOptionalDob("", fixedNow), null);
  assert.equal(validateOptionalDob("   ", fixedNow), null);
  assert.equal(validateOptionalDob("15/06/1995", fixedNow), null);
  assert.ok(validateOptionalDob("31/02/2000", fixedNow));

  assert.equal(validateOptionalPhone(""), null);
  assert.equal(validateOptionalPhone("   "), null);
  assert.equal(validateOptionalPhone("0912345678"), null);
  assert.ok(validateOptionalPhone("12345"));
});

test("validatePhone accepts 10-11 digits starting with 0", () => {
  assert.equal(validatePhone("0912345678"), null);
  assert.equal(validatePhone("01234567890"), null);
  assert.equal(validatePhone("  0987654321  "), null);

  assert.equal(
    validatePhone("9123456789"),
    "Số điện thoại không hợp lệ (gồm 10–11 chữ số, bắt đầu bằng 0)."
  );
  assert.ok(validatePhone("091234567"));
  assert.ok(validatePhone("012345678901"));
  assert.ok(validatePhone("091234567a"));
  assert.ok(validatePhone(""));
});

test("validateOptionalEmail allows empty values and validates non-empty emails", () => {
  assert.equal(validateOptionalEmail(""), null);
  assert.equal(validateOptionalEmail("   "), null);
  assert.equal(validateOptionalEmail("khachhang@xanhsm.vn"), null);
  assert.equal(validateOptionalEmail("user.name+01@example.co.uk"), null);

  assert.equal(validateOptionalEmail("invalid-email"), "Địa chỉ email không hợp lệ.");
  assert.ok(validateOptionalEmail("user@domain"));
  assert.ok(validateOptionalEmail("@domain.com"));
  assert.ok(validateOptionalEmail("user @domain.com"));
});

test("formatCardUid preserves structured hyphenated UIDs and formats raw hex UIDs", () => {
  assert.equal(formatCardUid("ST01-261218-0001"), "ST01-261218-0001");
  assert.equal(formatCardUid("XSM00001"), "XSM0 0001");
  assert.equal(formatCardUid(""), "—");
});

test("validateCustomerPassword requires 8+ chars with at least one letter and one digit", () => {
  assert.equal(validateCustomerPassword("abc12345"), null);
  assert.equal(validateCustomerPassword("Matkhau2026"), null);
  assert.equal(validateCustomerPassword("Mậtkhẩu9x"), null);

  const msg = "Mật khẩu phải có ít nhất 8 ký tự, gồm cả chữ cái và chữ số.";
  assert.equal(validateCustomerPassword("abc1234"), msg);
  assert.equal(validateCustomerPassword("12345678"), msg);
  assert.equal(validateCustomerPassword("abcdefgh"), msg);
  assert.equal(validateCustomerPassword("!!!!@@@@"), msg);
  assert.equal(validateCustomerPassword(""), msg);
  assert.equal(validateCustomerPassword("a1".repeat(64) + "x"), msg);
  assert.equal(validateCustomerPassword("a1".repeat(64)), null);
});

test("validateActivationCode accepts 10-char codes from the issued alphabet", () => {
  assert.equal(validateActivationCode("ABCDEFGH23"), null);
  assert.equal(validateActivationCode("abcde-fgh23"), null);
  assert.equal(normalizeActivationCode(" abcde fgh-23 "), "ABCDEFGH23");

  assert.ok(validateActivationCode(""));
  assert.ok(validateActivationCode("ABCDEFGH2"));
  assert.ok(validateActivationCode("ABCDEFGH0O"));
  assert.ok(validateActivationCode("ABCDEFGH1I"));
});
