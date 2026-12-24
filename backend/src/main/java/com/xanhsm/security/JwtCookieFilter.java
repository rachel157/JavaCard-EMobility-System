package com.xanhsm.security;

import com.xanhsm.entity.Customer;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.StaffAccountRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Xác thực cookie JWT. Từ B1-4: mỗi request nạp lại principal từ CSDL (role, trạm, trạng thái active)
 * thay vì tin claim trong token; claim {@code ver} phải trùng token_version hiện tại
 * (đăng xuất / đổi mật khẩu / đổi quyền / đổi trạm / khóa tài khoản đều tăng token_version).
 */
public class JwtCookieFilter extends OncePerRequestFilter {

    public static final String COOKIE_NAME = "xanhsm_token";
    public static final String CUSTOMER_COOKIE_NAME = "xanhsm_customer_token";

    private final JwtService jwtService;
    private final StaffAccountRepository staffAccountRepository;
    private final CustomerRepository customerRepository;

    public JwtCookieFilter(
            JwtService jwtService,
            StaffAccountRepository staffAccountRepository,
            CustomerRepository customerRepository
    ) {
        this.jwtService = jwtService;
        this.staffAccountRepository = staffAccountRepository;
        this.customerRepository = customerRepository;
    }

    public static boolean isCustomerPath(String path) {
        return path != null && (path.startsWith("/api/customer/") || path.equals("/api/customer")
                || path.startsWith("/api/customer-auth/"));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() == null) {
            String path = request.getRequestURI();
            if (isCustomerPath(path)) {
                String token = extractCookieToken(request, CUSTOMER_COOKIE_NAME);
                if (token != null) {
                    jwtService.parseCustomerTokenRef(token).ifPresent(ref -> {
                        Customer customer = customerRepository.findById(ref.id()).orElse(null);
                        if (customer == null || customer.getTokenVersion() != ref.version()
                                || customer.getPasswordHash() == null) {
                            return;
                        }
                        CustomerPrincipal principal = new CustomerPrincipal(
                                customer.getId(), customer.getCustomerCode(), customer.getFullName(), customer.getPhone());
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
                    jwtService.parseStaffTokenRef(token).ifPresent(ref -> {
                        StaffAccount account = staffAccountRepository.findWithStationById(ref.id()).orElse(null);
                        if (account == null || !account.isActive() || account.getTokenVersion() != ref.version()) {
                            return;
                        }
                        StaffPrincipal principal = new StaffPrincipal(
                                account.getId(),
                                account.getUsername(),
                                account.getFullName(),
                                account.getRole(),
                                account.getStation() != null ? account.getStation().getId() : null
                        );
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
