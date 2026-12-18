package com.xanhsm.security;

import com.xanhsm.repository.StaffAccountRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtCookieFilter extends OncePerRequestFilter {

    public static final String COOKIE_NAME = "xanhsm_token";
    public static final String CUSTOMER_COOKIE_NAME = "xanhsm_customer_token";

    private final JwtService jwtService;
    private final StaffAccountRepository staffAccountRepository;

    public JwtCookieFilter(JwtService jwtService, StaffAccountRepository staffAccountRepository) {
        this.jwtService = jwtService;
        this.staffAccountRepository = staffAccountRepository;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            String path = request.getRequestURI();
            if (path != null && (path.startsWith("/api/customer/") || path.equals("/api/customer")
                    || path.startsWith("/api/customer-auth/"))) {
                String token = extractCookieToken(request, CUSTOMER_COOKIE_NAME);
                if (token != null) {
                    jwtService.parseCustomerToken(token).ifPresent(principal -> {
                        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                                principal,
                                null,
                                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))
                        );
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    });
                }
            } else {
                String token = extractCookieToken(request, COOKIE_NAME);
                if (token != null) {
                    jwtService.parseToken(token).ifPresent(principal -> {
                        if (!staffAccountRepository.existsByIdAndActiveTrue(principal.id())) {
                            return;
                        }
                        SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + principal.role());
                        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                                principal,
                                null,
                                List.of(authority)
                        );
                        SecurityContextHolder.getContext().setAuthentication(auth);
                    });
                }
            }
        }
        filterChain.doFilter(request, response);
    }

    private String extractCookieToken(HttpServletRequest request, String cookieName) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (cookieName.equals(cookie.getName())) {
                String value = cookie.getValue();
                return (value != null && !value.isBlank()) ? value : null;
            }
        }
        return null;
    }
}
