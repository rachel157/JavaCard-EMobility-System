package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.LoginRequest;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.security.ClientIpResolver;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.security.JwtService;
import com.xanhsm.security.LoginThrottleService;
import com.xanhsm.security.StaffPrincipal;
import com.xanhsm.service.SecurityAuditService;
import com.xanhsm.service.StaffProfileService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final String ERR_INVALID_CREDENTIALS = "Tên đăng nhập hoặc mật khẩu không chính xác.";

    private final StaffAccountRepository staffAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final StaffProfileService staffProfileService;
    private final LoginThrottleService loginThrottleService;
    private final SecurityAuditService securityAuditService;
    private final ClientIpResolver clientIpResolver;
    private final String dummyHash;

    public AuthController(
            StaffAccountRepository staffAccountRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            StaffProfileService staffProfileService,
            LoginThrottleService loginThrottleService,
            SecurityAuditService securityAuditService,
            ClientIpResolver clientIpResolver
    ) {
        this.staffAccountRepository = staffAccountRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.staffProfileService = staffProfileService;
        this.loginThrottleService = loginThrottleService;
        this.securityAuditService = securityAuditService;
        this.clientIpResolver = clientIpResolver;
        // Băm giả để thời gian phản hồi giống nhau khi tên đăng nhập không tồn tại
        this.dummyHash = passwordEncoder.encode("xanhsm-dummy-password-for-timing");
    }

    @PostMapping("/login")
    @Transactional // R2-5: có thể băm lại mật khẩu (rehash)
    public ResponseEntity<ApiResponse<Map<String, Object>>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse response
    ) {
        String username = request.username().trim();
        String ip = clientIpResolver.resolve(httpRequest);
        String userKey = LoginThrottleService.accountKey("staff", username);
        String ipKey = LoginThrottleService.ipKey(ip);
        try {
            loginThrottleService.assertNotLocked(userKey, ipKey);
        } catch (RuntimeException locked) {
            securityAuditService.recordAuth("STAFF", username, "LOGIN_THROTTLED", false, ip, null);
            throw locked;
        }

        Optional<StaffAccount> accountOpt = staffAccountRepository.findByUsername(username);
        // Kiểm tra mật khẩu TRƯỚC khi tiết lộ bất kỳ trạng thái tài khoản nào (B1-3)
        boolean passwordOk = accountOpt
                .map(a -> passwordEncoder.matches(request.password(), a.getPasswordHash()))
                .orElseGet(() -> {
                    passwordEncoder.matches(request.password(), dummyHash);
                    return false;
                });
        if (!passwordOk) {
            boolean nowLocked = loginThrottleService.recordFailure(userKey, ipKey);
            securityAuditService.recordAuth("STAFF", username, "LOGIN_FAILED", false, ip,
                    nowLocked ? "Sai mật khẩu - tạm khóa đăng nhập" : "Sai tên đăng nhập hoặc mật khẩu");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error(ERR_INVALID_CREDENTIALS));
        }

        StaffAccount account = accountOpt.get();
        if (!account.isActive()) {
            securityAuditService.recordAuth("STAFF", username, "LOGIN_FAILED", false, ip, "Tài khoản đã bị khóa");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Tài khoản đã bị khóa."));
        }

        loginThrottleService.recordSuccess(userKey, ipKey);
        securityAuditService.recordAuth("STAFF", username, "LOGIN_SUCCESS", true, ip, account.getRole());
        // R2-5: băm lại mật khẩu cost cũ (vd. 10) lên cost hiện hành (12) khi đăng nhập thành công
        if (passwordEncoder.upgradeEncoding(account.getPasswordHash())) {
            account.setPasswordHash(passwordEncoder.encode(request.password()));
            staffAccountRepository.save(account);
        }

        StaffPrincipal principal = StaffProfileService.toPrincipal(account);
        String token = jwtService.generateToken(principal, account.getTokenVersion());
        ResponseCookie cookie = jwtService.buildCookie(JwtCookieFilter.COOKIE_NAME, token, JwtService.EXPIRATION);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.ok(ApiResponse.ok(staffProfileService.mapProfile(account)));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Boolean>> logout(Authentication authentication, HttpServletResponse response) {
        // Thu hồi mọi token đã cấp của tài khoản (B1-4)
        if (authentication != null && authentication.getPrincipal() instanceof StaffPrincipal principal) {
            staffProfileService.revokeTokens(principal.id());
        }
        ResponseCookie cookie = jwtService.buildCookie(JwtCookieFilter.COOKIE_NAME, "", java.time.Duration.ZERO);
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.ok(ApiResponse.ok(true));
    }

    @GetMapping("/me")
    public ResponseEntity<ApiResponse<Map<String, Object>>> me(Authentication authentication) {
        if (authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof StaffPrincipal principal) {
            return ResponseEntity.ok(ApiResponse.ok(staffProfileService.getProfile(principal.id())));
        }
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error("Chưa đăng nhập."));
    }
}
