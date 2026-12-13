package com.xanhsm.controller;

import com.xanhsm.common.ApiResponse;
import com.xanhsm.dto.CustomerActivateRequest;
import com.xanhsm.dto.CustomerLoginRequest;
import com.xanhsm.dto.CustomerRegisterRequest;
import com.xanhsm.security.CustomerPrincipal;
import com.xanhsm.security.JwtCookieFilter;
import com.xanhsm.security.JwtService;
import com.xanhsm.service.CustomerAppService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/customer-auth")
public class CustomerAuthController {

    private final CustomerAppService customerAppService;
    private final JwtService jwtService;

    public CustomerAuthController(CustomerAppService customerAppService, JwtService jwtService) {
        this.customerAppService = customerAppService;
        this.jwtService = jwtService;
    }

    @PostMapping("/activate")
    public ResponseEntity<ApiResponse<CustomerPrincipal>> activate(@RequestBody CustomerActivateRequest req) {
        CustomerPrincipal principal = customerAppService.activateFromCard(req);
        return withCustomerCookie(principal);
    }

    @PostMapping("/register")
    public ResponseEntity<ApiResponse<CustomerPrincipal>> register(@RequestBody CustomerRegisterRequest req) {
        CustomerPrincipal principal = customerAppService.registerNew(req);
        return withCustomerCookie(principal);
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<CustomerPrincipal>> login(@RequestBody CustomerLoginRequest req) {
        CustomerPrincipal principal = customerAppService.login(req);
        return withCustomerCookie(principal);
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Boolean>> logout() {
        ResponseCookie clear = ResponseCookie.from(JwtCookieFilter.CUSTOMER_COOKIE_NAME, "")
                .httpOnly(true)
                .path("/")
                .sameSite("Lax")
                .maxAge(0)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, clear.toString())
                .body(ApiResponse.ok(Boolean.TRUE));
    }

    private ResponseEntity<ApiResponse<CustomerPrincipal>> withCustomerCookie(CustomerPrincipal principal) {
        String token = jwtService.generateCustomerToken(principal);
        ResponseCookie cookie = ResponseCookie.from(JwtCookieFilter.CUSTOMER_COOKIE_NAME, token)
                .httpOnly(true)
                .path("/")
                .sameSite("Lax")
                .maxAge(JwtService.EXPIRATION)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(ApiResponse.ok(principal));
    }
}
