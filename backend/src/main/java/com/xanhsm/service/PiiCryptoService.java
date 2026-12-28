package com.xanhsm.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

/**
 * R2-3: Mã hóa dữ liệu cá nhân (PII) của khách hàng ở tầng ứng dụng trước khi ghi CSDL.
 * <ul>
 *   <li>Số CCCD/GPLX ({@code customers.id_number_enc}) và ngày sinh ({@code customers.dob_enc}):
 *       AES-256-GCM, IV 12B ngẫu nhiên mỗi lần ghi, định dạng {@code enc:Base64(IV‖ct‖tag)} (giống SecretBoxService),
 *       K = SHA-256(PII_KEY_SECRET ":" "customer-pii-v1"), AAD = tên cột ("customers.id_number" / "customers.dob").</li>
 *   <li>Chỉ mục mù tất định {@code customers.id_number_hmac} = hex(HMAC-SHA256(PII_INDEX_SECRET, CCCD chuẩn hóa))
 *       dùng cho kiểm tra trùng (UNIQUE) và tra cứu khi kích hoạt App — không cần giải mã toàn bảng.</li>
 * </ul>
 * Hai bí mật tách biệt, mỗi cái ≥ 32 ký tự; thiếu → dừng khởi động (profile dev có giá trị mặc định công khai).
 * {@code full_name} giữ bản rõ có chủ đích (tìm kiếm/lọc theo tên ở cổng quản trị).
 */
@Service
public class PiiCryptoService {

    public static final String CTX_ID_NUMBER = "customers.id_number";
    public static final String CTX_DOB = "customers.dob";
    private static final String KEY_LABEL = "customer-pii-v1";
    private static final int MIN_SECRET_LEN = 32;

    private final SecretKeySpec encKey;
    private final SecretKeySpec indexKey;

    public PiiCryptoService(
            @Value("${xanhsm.pii.key-secret:}") String keySecret,
            @Value("${xanhsm.pii.index-secret:}") String indexSecret
    ) {
        require(keySecret, "xanhsm.pii.key-secret", "PII_KEY_SECRET");
        require(indexSecret, "xanhsm.pii.index-secret", "PII_INDEX_SECRET");
        if (keySecret.equals(indexSecret)) {
            throw new IllegalStateException("PII_KEY_SECRET và PII_INDEX_SECRET phải khác nhau.");
        }
        try {
            byte[] k = MessageDigest.getInstance("SHA-256")
                    .digest((keySecret + ":" + KEY_LABEL).getBytes(StandardCharsets.UTF_8));
            this.encKey = new SecretKeySpec(k, "AES");
            this.indexKey = new SecretKeySpec(indexSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        } catch (Exception ex) {
            throw new IllegalStateException("Không khởi tạo được khóa mã hóa PII.", ex);
        }
    }

    private static void require(String secret, String prop, String env) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("Thiếu cấu hình " + prop + " (biến môi trường " + env
                    + ") để mã hóa dữ liệu cá nhân khách hàng.");
        }
        if (secret.length() < MIN_SECRET_LEN) {
            throw new IllegalStateException(env + " phải dài tối thiểu " + MIN_SECRET_LEN + " ký tự.");
        }
    }

    public String encrypt(String context, String plaintext) {
        if (plaintext == null) {
            return null;
        }
        return SecretBoxService.sealWithKey(encKey, context, plaintext);
    }

    public String decrypt(String context, String sealed) {
        if (sealed == null) {
            return null;
        }
        return SecretBoxService.openWithKey(encKey, context, sealed);
    }

    public static String normalizeIdNumber(String idNumber) {
        return idNumber == null ? null : idNumber.trim().toUpperCase(Locale.ROOT);
    }

    /** Chỉ mục mù tất định cho CCCD (64 ký tự hex); null nếu đầu vào null/rỗng. */
    public String blindIndex(String idNumber) {
        String n = normalizeIdNumber(idNumber);
        if (n == null || n.isEmpty()) {
            return null;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(indexKey);
            return HexFormat.of().formatHex(mac.doFinal(n.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("Không tính được chỉ mục CCCD.", ex);
        }
    }

    /** So khớp CCCD người dùng nhập với chỉ mục đã lưu (thời gian hằng). */
    public boolean matchesIdNumber(String candidate, String storedIndex) {
        String idx = blindIndex(candidate);
        if (idx == null || storedIndex == null) {
            return false;
        }
        return MessageDigest.isEqual(idx.getBytes(StandardCharsets.US_ASCII), storedIndex.getBytes(StandardCharsets.US_ASCII));
    }
}
