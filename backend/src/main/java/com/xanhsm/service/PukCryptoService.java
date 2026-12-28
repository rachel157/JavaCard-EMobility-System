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
 * Mã hóa/Giải mã mã PUK lưu trong PostgreSQL bằng AES-256-GCM với khóa riêng dẫn xuất cho từng thẻ:
 *   K_PUK(cardUid) = SHA-256(ServerSecret || ":" || cardUid)
 *   AAD = cardUid (chống đánh tráo bản mã giữa các thẻ trong DB).
 */
@Service
public class PukCryptoService {

    private static final String PREFIX = "enc:";
    private static final int GCM_IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final String serverSecret;

    public PukCryptoService(
            @Value("${xanhsm.puk.secret:${xanhsm.jwt.secret}}") String serverSecret
    ) {
        this.serverSecret = serverSecret;
    }

    public String encryptPuk(String cardUid, String plainPuk) {
        if (plainPuk == null || plainPuk.isBlank()) {
            return plainPuk;
        }
        if (plainPuk.startsWith(PREFIX)) {
            return plainPuk;
        }
        try {
            SecretKeySpec key = derivePerCardKey(cardUid);
            byte[] iv = new byte[GCM_IV_LEN];
            SECURE_RANDOM.nextBytes(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            if (cardUid != null && !cardUid.isBlank()) {
                cipher.updateAAD(cardUid.getBytes(StandardCharsets.UTF_8));
            }
            byte[] ciphertext = cipher.doFinal(plainPuk.getBytes(StandardCharsets.UTF_8));

            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể xử lý mã mở khóa (PUK). Vui lòng thử lại.", ex);
        }
    }

    public String decryptPuk(String cardUid, String storedPuk) {
        if (storedPuk == null || storedPuk.isBlank()) {
            return storedPuk;
        }
        if (!storedPuk.startsWith(PREFIX)) {
            // Tương thích ngược với bản ghi cũ chưa mã hóa (nếu có)
            return storedPuk;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(storedPuk.substring(PREFIX.length()));
            if (combined.length <= GCM_IV_LEN) {
                throw new IllegalStateException("Dữ liệu mã mở khóa (PUK) không hợp lệ.");
            }
            byte[] iv = new byte[GCM_IV_LEN];
            byte[] ciphertext = new byte[combined.length - GCM_IV_LEN];
            System.arraycopy(combined, 0, iv, 0, GCM_IV_LEN);
            System.arraycopy(combined, GCM_IV_LEN, ciphertext, 0, ciphertext.length);

            SecretKeySpec key = derivePerCardKey(cardUid);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_BITS, iv));
            if (cardUid != null && !cardUid.isBlank()) {
                cipher.updateAAD(cardUid.getBytes(StandardCharsets.UTF_8));
            }
            byte[] plain = cipher.doFinal(ciphertext);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Không thể đọc thông tin mở khóa cho thẻ " + cardUid + ".", ex);
        }
    }

    private SecretKeySpec derivePerCardKey(String cardUid) throws Exception {
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        String material = serverSecret + ":" + (cardUid == null ? "" : cardUid.trim());
        byte[] keyBytes = sha256.digest(material.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(keyBytes, "AES");
    }
}
