package com.xanhsm.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * "Hộp bí mật" AES-256-GCM phía Server dùng để niêm phong dữ liệu bí mật lưu trong CSDL
 * (hiện tại: khóa riêng Issuer RSA trong bảng system_keys).
 *   K(context) = SHA-256(ISSUER_KEY_SECRET || ":" || context)
 *   AAD        = context (chống đánh tráo bản mã giữa các bản ghi).
 * Khóa gốc lấy từ thuộc tính riêng {@code xanhsm.issuer.key-secret} (env ISSUER_KEY_SECRET),
 * KHÔNG dùng chung với bí mật ký JWT. Thiếu cấu hình -> dừng khởi động (fail fast).
 * (Trước đây lớp này tên là PukCryptoService dù thẻ/CSDL không còn lưu PUK dạng giải mã được.)
 */
@Service
public class SecretBoxService {

    private static final String PREFIX = "enc:";
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final int MIN_SECRET_LEN = 32;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final String serverSecret;

    public SecretBoxService(
            @Value("${xanhsm.issuer.key-secret:}") String serverSecret
    ) {
        if (serverSecret == null || serverSecret.isBlank()) {
            throw new IllegalStateException(
                    "Thiếu cấu hình xanhsm.issuer.key-secret (biến môi trường ISSUER_KEY_SECRET) để bảo vệ khóa Issuer.");
        }
        if (serverSecret.length() < MIN_SECRET_LEN) {
            throw new IllegalStateException(
                    "ISSUER_KEY_SECRET phải dài tối thiểu " + MIN_SECRET_LEN + " ký tự.");
        }
        this.serverSecret = serverSecret;
    }

    public String seal(String context, String plaintext) {
        if (plaintext == null || plaintext.isBlank()) {
            return plaintext;
        }
        if (plaintext.startsWith(PREFIX)) {
            return plaintext;
        }
        try {
            return sealWithKey(deriveKey(context), context, plaintext);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể mã hóa dữ liệu bí mật để lưu trữ.", ex);
        }
    }

    public String open(String context, String sealed) {
        if (sealed == null || sealed.isBlank()) {
            return sealed;
        }
        if (!sealed.startsWith(PREFIX)) {
            throw new IllegalStateException("Dữ liệu bí mật trong CSDL chưa được mã hóa — từ chối sử dụng.");
        }
        try {
            return openWithKey(deriveKey(context), context, sealed);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể giải mã dữ liệu bí mật (" + context + ").", ex);
        }
    }

    /** AES-256-GCM: {@code "enc:" + Base64(IV12 ‖ ciphertext ‖ tag16)}, AAD = context. Dùng chung với PiiCryptoService. */
    static String sealWithKey(SecretKeySpec key, String context, String plaintext) {
        try {
            byte[] iv = new byte[GCM_IV_LEN];
            SECURE_RANDOM.nextBytes(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            if (context != null && !context.isBlank()) {
                cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            }
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể mã hóa dữ liệu bí mật để lưu trữ.", ex);
        }
    }

    static String openWithKey(SecretKeySpec key, String context, String sealed) {
        if (sealed == null || !sealed.startsWith(PREFIX)) {
            throw new IllegalStateException("Dữ liệu bí mật trong CSDL chưa được mã hóa — từ chối sử dụng.");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(sealed.substring(PREFIX.length()));
            if (combined.length <= GCM_IV_LEN) {
                throw new IllegalStateException("Dữ liệu mã hóa không hợp lệ.");
            }
            byte[] iv = new byte[GCM_IV_LEN];
            byte[] ciphertext = new byte[combined.length - GCM_IV_LEN];
            System.arraycopy(combined, 0, iv, 0, GCM_IV_LEN);
            System.arraycopy(combined, GCM_IV_LEN, ciphertext, 0, ciphertext.length);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            if (context != null && !context.isBlank()) {
                cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            }
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (IllegalStateException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể giải mã dữ liệu bí mật (" + context + ").", ex);
        }
    }

    static boolean isSealed(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    private SecretKeySpec deriveKey(String context) throws Exception {
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        String material = serverSecret + ":" + (context == null ? "" : context.trim());
        byte[] keyBytes = sha256.digest(material.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(keyBytes, "AES");
    }
}
