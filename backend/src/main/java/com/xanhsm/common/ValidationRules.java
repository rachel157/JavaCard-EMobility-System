package com.xanhsm.common;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.Period;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Map;
import java.util.regex.Pattern;

public final class ValidationRules {

    private static final Pattern CUSTOMER_CODE_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{3,20}$");
    private static final Pattern FULL_NAME_PATTERN = Pattern.compile("^[\\p{L}\\p{M}\\s]+$");
    private static final Pattern ID_NUMBER_PATTERN = Pattern.compile("^(\\d{9}|\\d{12})$");
    private static final Pattern PIN_PATTERN = Pattern.compile("^\\d{4,8}$");
    private static final Pattern PUK_PATTERN = Pattern.compile("^\\d{8}$");
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.]{4,30}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^0\\d{9,10}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private static final DateTimeFormatter DOB_FORMATTER = DateTimeFormatter.ofPattern("dd/MM/uuuu")
            .withResolverStyle(ResolverStyle.STRICT);

    private static final int MAX_CUSTOMER_CODE_BYTES = 20;
    private static final int MAX_FULL_NAME_BYTES = 64;
    private static final int MIN_AGE = 16;
    private static final int MAX_AGE = 100;

    private static final String ERR_CUSTOMER_CODE =
            "Mã khách hàng từ 3–20 ký tự, chỉ gồm chữ, số, dấu - hoặc _.";
    private static final String ERR_FULL_NAME_FORMAT =
            "Vui lòng nhập họ tên hợp lệ (chỉ gồm chữ cái và khoảng trắng).";
    private static final String ERR_FULL_NAME_TOO_LONG =
            "Họ tên quá dài để lưu trên thẻ.";
    private static final String ERR_DOB =
            "Ngày sinh không hợp lệ (định dạng DD/MM/YYYY, từ 16 tuổi trở lên).";
    private static final String ERR_ID_NUMBER =
            "Số CCCD / GPLX phải gồm 9 hoặc 12 chữ số.";
    private static final String ERR_PIN =
            "Mã PIN phải gồm 4 đến 8 chữ số.";
    private static final String ERR_PUK =
            "Mã mở khóa (PUK) phải gồm đúng 8 chữ số.";
    private static final String ERR_USERNAME =
            "Tên đăng nhập từ 4–30 ký tự, không dấu, không khoảng trắng.";
    private static final String ERR_PASSWORD =
            "Mật khẩu phải có ít nhất 6 ký tự.";
    private static final String ERR_CUSTOMER_PASSWORD =
            "Mật khẩu phải có ít nhất 8 ký tự, gồm cả chữ cái và chữ số.";
    private static final String ERR_ACTIVATION_CODE =
            "Vui lòng nhập mã kích hoạt được cấp tại quầy khi phát hành thẻ.";
    private static final String ERR_PHONE =
            "Số điện thoại không hợp lệ (gồm 10–11 chữ số, bắt đầu bằng 0).";
    private static final String ERR_EMAIL =
            "Địa chỉ email không hợp lệ.";

    private ValidationRules() {
    }

    public static String checkCustomerCode(String v) {
        if (v == null || !CUSTOMER_CODE_PATTERN.matcher(v).matches()
                || v.getBytes(StandardCharsets.UTF_8).length > MAX_CUSTOMER_CODE_BYTES) {
            return ERR_CUSTOMER_CODE;
        }
        return null;
    }

    public static void validateCustomerCode(String v) {
        String err = checkCustomerCode(v);
        if (err != null) {
            throw new FieldValidationException("customerCode", err);
        }
    }

    public static void validateCustomerCode(String field, String v, Map<String, String> errors) {
        String err = checkCustomerCode(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkFullName(String v) {
        if (v == null) {
            return ERR_FULL_NAME_FORMAT;
        }
        String trimmed = v.trim();
        if (trimmed.length() < 2 || !FULL_NAME_PATTERN.matcher(trimmed).matches()) {
            return ERR_FULL_NAME_FORMAT;
        }
        if (trimmed.getBytes(StandardCharsets.UTF_8).length > MAX_FULL_NAME_BYTES) {
            return ERR_FULL_NAME_TOO_LONG;
        }
        return null;
    }

    public static void validateFullName(String v) {
        String err = checkFullName(v);
        if (err != null) {
            throw new FieldValidationException("fullName", err);
        }
    }

    public static void validateFullName(String field, String v, Map<String, String> errors) {
        String err = checkFullName(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkDob(String v) {
        if (v == null || v.trim().isEmpty()) {
            return ERR_DOB;
        }
        try {
            LocalDate dob = LocalDate.parse(v.trim(), DOB_FORMATTER);
            LocalDate today = LocalDate.now();
            if (dob.isAfter(today)) {
                return ERR_DOB;
            }
            int age = Period.between(dob, today).getYears();
            if (age < MIN_AGE || age > MAX_AGE) {
                return ERR_DOB;
            }
            return null;
        } catch (DateTimeParseException ex) {
            return ERR_DOB;
        }
    }

    public static void validateDob(String v) {
        String err = checkDob(v);
        if (err != null) {
            throw new FieldValidationException("dob", err);
        }
    }

    public static void validateDob(String field, String v, Map<String, String> errors) {
        String err = checkDob(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkIdNumber(String v) {
        if (v == null || !ID_NUMBER_PATTERN.matcher(v.trim()).matches()) {
            return ERR_ID_NUMBER;
        }
        return null;
    }

    public static void validateIdNumber(String v) {
        String err = checkIdNumber(v);
        if (err != null) {
            throw new FieldValidationException("idNumber", err);
        }
    }

    public static void validateIdNumber(String field, String v, Map<String, String> errors) {
        String err = checkIdNumber(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkPin(String v) {
        if (v == null || !PIN_PATTERN.matcher(v).matches()) {
            return ERR_PIN;
        }
        return null;
    }

    public static void validatePin(String v) {
        String err = checkPin(v);
        if (err != null) {
            throw new FieldValidationException("pin", err);
        }
    }

    public static void validatePin(String field, String v, Map<String, String> errors) {
        String err = checkPin(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkPuk(String v) {
        if (v == null || !PUK_PATTERN.matcher(v).matches()) {
            return ERR_PUK;
        }
        return null;
    }

    public static void validatePuk(String v) {
        String err = checkPuk(v);
        if (err != null) {
            throw new FieldValidationException("puk", err);
        }
    }

    public static void validatePuk(String field, String v, Map<String, String> errors) {
        String err = checkPuk(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkUsername(String v) {
        if (v == null || !USERNAME_PATTERN.matcher(v).matches()) {
            return ERR_USERNAME;
        }
        return null;
    }

    public static void validateUsername(String v) {
        String err = checkUsername(v);
        if (err != null) {
            throw new FieldValidationException("username", err);
        }
    }

    public static void validateUsername(String field, String v, Map<String, String> errors) {
        String err = checkUsername(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkPassword(String v) {
        if (v == null || v.length() < 6) {
            return ERR_PASSWORD;
        }
        return null;
    }

    public static void validatePassword(String v) {
        String err = checkPassword(v);
        if (err != null) {
            throw new FieldValidationException("password", err);
        }
    }

    public static void validatePassword(String field, String v, Map<String, String> errors) {
        String err = checkPassword(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    /**
     * Chính sách mật khẩu tài khoản ứng dụng khách hàng (B1-3): >= 8 ký tự, có ít nhất 1 chữ cái và 1 chữ số.
     * Frontend phản chiếu cùng quy tắc trong lib/validation.ts.
     */
    public static String checkCustomerPassword(String v) {
        if (v == null || v.length() < 8 || v.length() > 128) {
            return ERR_CUSTOMER_PASSWORD;
        }
        boolean hasLetter = false;
        boolean hasDigit = false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (Character.isLetter(c)) {
                hasLetter = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            }
        }
        return (hasLetter && hasDigit) ? null : ERR_CUSTOMER_PASSWORD;
    }

    public static void validateCustomerPassword(String field, String v, Map<String, String> errors) {
        String err = checkCustomerPassword(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkActivationCode(String v) {
        if (v == null || v.trim().length() < 8 || v.trim().length() > 32) {
            return ERR_ACTIVATION_CODE;
        }
        return null;
    }

    public static void validateActivationCode(String field, String v, Map<String, String> errors) {
        String err = checkActivationCode(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkPhone(String v) {
        if (v == null || !PHONE_PATTERN.matcher(v.trim()).matches()) {
            return ERR_PHONE;
        }
        return null;
    }

    public static void validatePhone(String field, String v, Map<String, String> errors) {
        String err = checkPhone(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static String checkOptionalEmail(String v) {
        if (v == null || v.trim().isEmpty()) {
            return null;
        }
        String trimmed = v.trim();
        if (trimmed.length() > 120 || !EMAIL_PATTERN.matcher(trimmed).matches()) {
            return ERR_EMAIL;
        }
        return null;
    }

    public static void validateOptionalEmail(String field, String v, Map<String, String> errors) {
        String err = checkOptionalEmail(v);
        if (err != null) {
            errors.put(field, err);
        }
    }

    public static void throwIfErrors(Map<String, String> errors) {
        if (errors != null && !errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
    }
}
