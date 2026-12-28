package com.xanhsm.service;

import com.xanhsm.entity.Customer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * B1-11: Mã kích hoạt ứng dụng khách hàng dùng 1 lần, sinh khi phát hành / ghi đè thẻ.
 * 10 ký tự ngẫu nhiên (SecureRandom, bảng chữ không gây nhầm lẫn: bỏ 0/O/1/I) ~ 50 bit,
 * lưu BCrypt (cost 12), hết hạn sau 7 ngày, chỉ trả về cho nhân viên đúng 1 lần (issuedActivationCodeOnce).
 */
@Service
public class ActivationCodeService {

    public static final Duration VALIDITY = Duration.ofDays(7);
    public static final int CODE_LENGTH = 10;
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final PasswordEncoder secretCodeEncoder;

    public ActivationCodeService(@Qualifier("secretCodeEncoder") PasswordEncoder secretCodeEncoder) {
        this.secretCodeEncoder = secretCodeEncoder;
    }

    /**
     * Cấp mã kích hoạt mới cho khách hàng CHƯA kích hoạt ứng dụng (ghi đè mã cũ nếu có).
     * Trả về null nếu khách hàng đã có tài khoản ứng dụng (không cần kích hoạt nữa).
     */
    public String issueFor(Customer customer) {
        if (customer.getPasswordHash() != null && !customer.getPasswordHash().isBlank()) {
            customer.setActivationCodeHash(null);
            customer.setActivationCodeExpiresAt(null);
            return null;
        }
        String code = generate();
        customer.setActivationCodeHash(secretCodeEncoder.encode(code));
        customer.setActivationCodeExpiresAt(Instant.now().plus(VALIDITY));
        return code;
    }

    public boolean matches(Customer customer, String rawCode) {
        if (customer == null || rawCode == null) {
            return false;
        }
        String hash = customer.getActivationCodeHash();
        Instant exp = customer.getActivationCodeExpiresAt();
        if (hash == null || hash.isBlank() || exp == null || Instant.now().isAfter(exp)) {
            return false;
        }
        return secretCodeEncoder.matches(normalize(rawCode), hash);
    }

    public static String normalize(String rawCode) {
        return rawCode == null ? "" : rawCode.trim().replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
    }

    static String generate() {
        char[] out = new char[CODE_LENGTH];
        for (int i = 0; i < CODE_LENGTH; i++) {
            out[i] = ALPHABET[SECURE_RANDOM.nextInt(ALPHABET.length)];
        }
        return new String(out);
    }
}
