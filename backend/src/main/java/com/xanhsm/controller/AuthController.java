package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.LoginRequest;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.security.JwtService;
import com.xanhsm.security.StaffPrincipal;
import com.xanhsm.service.StaffProfileService;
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

    private final StaffAccountRepository staffAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final StaffProfileService staffProfileService;

    public AuthController(
            StaffAccountRepository staffAccountRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            StaffProfileService staffProfileService
    ) {
        this.staffAccountRepository = staffAccountRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.staffProfileService = staffProfileService;
    }

    @PostMapping("/login")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponse<Map<String, Object>>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletResponse response
    ) {
        Optional<StaffAccount> accountOpt = staffAccountRepository.findByUsername(request.username().trim());
        if (accountOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Tên đăng nhập hoặc mật khẩu không chính xác."));
        }

        StaffAccount account = accountOpt.get();
        if (!account.isActive()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Tài khoản đã bị khóa."));
        }

        if (!passwordEncoder.matches(request.password(), account.getPasswordHash())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.error("Tên đăng nhập hoặc mật khẩu không chính xác."));
        }

        Long stationId = account.getStation() != null ? account.getStation().getId() : null;
        StaffPrincipal principal = new StaffPrincipal(
                account.getId(),
                account.getUsername(),
                account.getFullName(),
                account.getRole(),
                stationId
        );

        String token = jwtService.generateToken(principal);
        ResponseCookie cookie = ResponseCookie.from(JwtCookieFilter.COOKIE_NAME, token)
                .httpOnly(true)
                .path("/")
                .sameSite("Lax")
                .maxAge(JwtService.EXPIRATION)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

        return ResponseEntity.ok(ApiResponse.ok(staffProfileService.mapProfile(account)));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Boolean>> logout(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(JwtCookieFilter.COOKIE_NAME, "")
                .httpOnly(true)
                .path("/")
                .sameSite("Lax")
                .maxAge(0)
                .build();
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
