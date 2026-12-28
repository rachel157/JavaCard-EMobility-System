package com.xanhsm.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Locale;

/**
 * B1-3: Chống dò mật khẩu (in-memory). Sau {@code maxFailures} lần sai LIÊN TIẾP theo từng khóa
 * (tên đăng nhập / định danh, và theo IP) -> khóa {@code lockMinutes} phút, trả HTTP 429.
 * Đồng hồ có thể thay thế trong kiểm thử ({@link #useClock(java.time.Clock)}).
 */
@Service
public class LoginThrottleService extends AttemptThrottle {

    public static final String MSG_LOCKED_PREFIX = "Bạn đã nhập sai quá nhiều lần. Vui lòng thử lại sau ";

    public LoginThrottleService(
            @Value("${xanhsm.security.login.max-failures:5}") int maxFailures,
            @Value("${xanhsm.security.login.lock-minutes:5}") int lockMinutes
    ) {
        super(maxFailures, Duration.ofMinutes(Math.max(1, lockMinutes)), MSG_LOCKED_PREFIX);
    }

    public static String accountKey(String scope, String identifier) {
        String id = identifier == null ? "" : identifier.trim().toLowerCase(Locale.ROOT);
        return scope + ":" + id;
    }

    public static String ipKey(String ip) {
        return "ip:" + (ip == null ? "unknown" : ip);
    }
}
