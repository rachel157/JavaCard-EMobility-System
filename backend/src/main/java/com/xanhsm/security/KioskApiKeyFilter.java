package com.xanhsm.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

/**
 * B1-1: Các endpoint Kiosk (đầu đọc thẻ) chỉ nhận request từ thiết bị Kiosk có khóa {@code X-Kiosk-Key}.
 * So sánh thời gian hằng (so SHA-256 bằng MessageDigest.isEqual) để không lộ độ dài/tiền tố khóa.
 * Khóa do Next.js server chèn vào request proxy — không bao giờ xuống JavaScript của trình duyệt.
 */
public class KioskApiKeyFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Kiosk-Key";

    private static final List<String> EXACT_PATHS = List.of("/api/state", "/api/info", "/api/avatar");
    private static final List<String> PREFIX_PATHS = List.of("/api/card/", "/api/pin/", "/api/rental/");

    private final byte[] expectedDigest;
    private final SecurityErrorWriter errorWriter;

    public KioskApiKeyFilter(String apiKey, SecurityErrorWriter errorWriter) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "Thiếu cấu hình xanhsm.kiosk.api-key (biến môi trường KIOSK_API_KEY) cho thiết bị Kiosk.");
        }
        if (apiKey.trim().length() < 16) {
            throw new IllegalStateException("KIOSK_API_KEY phải dài tối thiểu 16 ký tự.");
        }
        this.expectedDigest = sha256(apiKey.trim());
        this.errorWriter = errorWriter;
    }

    public static boolean isKioskPath(String path) {
        if (path == null) {
            return false;
        }
        if (EXACT_PATHS.contains(path)) {
            return true;
        }
        for (String prefix : PREFIX_PATHS) {
            if (path.startsWith(prefix) || path.equals(prefix.substring(0, prefix.length() - 1))) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (isKioskPath(path) && !"OPTIONS".equalsIgnoreCase(request.getMethod())) {
            String provided = request.getHeader(HEADER);
            if (provided == null || !MessageDigest.isEqual(expectedDigest, sha256(provided.trim()))) {
                errorWriter.write(response, HttpServletResponse.SC_UNAUTHORIZED,
                        "Thiết bị Kiosk chưa được xác thực (thiếu hoặc sai khóa thiết bị).");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
