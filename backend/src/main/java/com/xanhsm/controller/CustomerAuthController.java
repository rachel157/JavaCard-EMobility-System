package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.CustomerActivateRequest;
import com.xanhsm.dto.CustomerLoginRequest;
import com.xanhsm.dto.CustomerRegisterRequest;
import com.xanhsm.security.ClientIpResolver;
import com.xanhsm.security.CustomerPrincipal;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.security.JwtService;
import com.xanhsm.service.CustomerAppService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customer-auth")
public class CustomerAuthController {

    private final CustomerAppService customerAppService;
    private final JwtService jwtService;
    private final ClientIpResolver clientIpResolver;

    public CustomerAuthController(
            CustomerAppService customerAppService,
            JwtService jwtService,
            ClientIpResolver clientIpResolver
    ) {
        this.customerAppService = customerAppService;
        this.jwtService = jwtService;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/activate")
    public ResponseEntity<ApiResponse<CustomerPrincipal>> activate(
            @RequestBody CustomerActivateRequest req,
            HttpServletRequest httpRequest
    ) {
        return withCustomerCookie(customerAppService.activateFromCard(req, clientIpResolver.resolve(httpRequest)));
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<CustomerPrincipal>> register(@RequestBody CustomerRegisterRequest req) {
        return withCustomerCookie(customerAppService.registerNew(req));
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<CustomerPrincipal>> login(
            @RequestBody CustomerLoginRequest req,
            HttpServletRequest httpRequest
    ) {
        return withCustomerCookie(customerAppService.login(req, clientIpResolver.resolve(httpRequest)));
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Boolean>> logout(Authentication authentication) {
        // Thu hồi mọi token đã cấp (B1-4)
        if (authentication != null && authentication.getPrincipal() instanceof CustomerPrincipal principal) {
            customerAppService.revokeTokens(principal.id());
        }
        ResponseCookie clear = jwtService.buildCookie(JwtCookieFilter.CUSTOMER_COOKIE_NAME, "", java.time.Duration.ZERO);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, clear.toString())
                .body(ApiResponse.ok(Boolean.TRUE));
    }

    private ResponseEntity<ApiResponse<CustomerPrincipal>> withCustomerCookie(CustomerAppService.CustomerAuthResult result) {
        String token = jwtService.generateCustomerToken(result.principal(), result.tokenVersion());
        ResponseCookie cookie = jwtService.buildCookie(JwtCookieFilter.CUSTOMER_COOKIE_NAME, token, JwtService.EXPIRATION);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(ApiResponse.ok(result.principal()));
    }
}
