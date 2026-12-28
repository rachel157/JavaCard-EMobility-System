package com.xanhsm.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * B1-5: Chống CSRF cho xác thực bằng cookie. Mọi request thay đổi trạng thái tới /api/** phải mang header
 * tùy biến {@code X-Requested-With: XanhSM}. Form/ảnh/link chéo trang không thể gắn header tùy biến,
 * còn fetch chéo nguồn có header này sẽ bị CORS preflight chặn (backend không bật CORS).
 */
public class RequestedWithFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Requested-With";
    public static final String EXPECTED_VALUE = "XanhSM";

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final SecurityErrorWriter errorWriter;

    public RequestedWithFilter(SecurityErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.startsWith("/api/") && !SAFE_METHODS.contains(request.getMethod().toUpperCase())) {
            String value = request.getHeader(HEADER);
            if (value == null || !EXPECTED_VALUE.equals(value.trim())) {
                errorWriter.write(response, HttpServletResponse.SC_FORBIDDEN,
                        "Yêu cầu bị từ chối (thiếu header chống CSRF X-Requested-With).");
                return;
            }
        }
        filterChain.doFilter(request, response);
    }
}
