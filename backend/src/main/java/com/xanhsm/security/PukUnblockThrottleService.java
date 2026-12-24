package com.xanhsm.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;

/**
 * R2-1: Chống dò PUK tại quầy nhân viên. Đếm số lần nhập sai PUK LIÊN TIẾP theo UID thẻ và theo tài khoản
 * nhân viên; sau {@code maxFailures} (mặc định 5) lần sai -> chức năng mở khóa PIN bị khóa {@code lockMinutes}
 * (mặc định 15) phút cho thẻ đó / nhân viên đó, HTTP 429 — kể cả khi lần sau nhập đúng PUK.
 * Trạng thái lưu trong bộ nhớ (mất khi khởi động lại; một tiến trình backend duy nhất).
 */
@Service
public class PukUnblockThrottleService extends AttemptThrottle {

    public static final String MSG_LOCKED_PREFIX =
            "Đã nhập sai mã PUK quá nhiều lần. Chức năng mở khóa PIN cho thẻ này đang bị tạm khóa, vui lòng thử lại sau ";

    public PukUnblockThrottleService(
            @Value("${xanhsm.security.puk.max-failures:5}") int maxFailures,
            @Value("${xanhsm.security.puk.lock-minutes:15}") int lockMinutes
    ) {
        super(maxFailures, Duration.ofMinutes(Math.max(1, lockMinutes)), MSG_LOCKED_PREFIX);
    }

    public static String cardKey(String cardUid) {
        return "puk-card:" + (cardUid == null ? "" : cardUid.trim().toUpperCase(Locale.ROOT));
    }

    public static String staffKey(Long staffId) {
        return "puk-staff:" + staffId;
    }
}
