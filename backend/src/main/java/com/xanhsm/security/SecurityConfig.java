package com.xanhsm.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xanhsm.common.ApiResponse;
import jakarta.servlet.http.HttpServletResponse;
import com.xanhsm.repository.CustomerRepository;
import com.xanhsm.repository.StaffAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    /** BCrypt cost dành cho mã bí mật ngắn (PUK 8 số, mã kích hoạt) — B1-12 yêu cầu >= 12. */
    public static final int SECRET_CODE_BCRYPT_COST = 12;

    /** R2-5: BCrypt cost mặc định cho mật khẩu nhân viên/khách hàng (dev/prod = 12; profile test có thể hạ). */
    public static final int PASSWORD_BCRYPT_COST_DEFAULT = 12;

    @Bean
    @Primary
    public PasswordEncoder passwordEncoder(
            @org.springframework.beans.factory.annotation.Value("${xanhsm.security.password.bcrypt-cost:12}") int cost
    ) {
        // Hash cost-10 cũ vẫn xác minh được (cost nằm trong chuỗi hash); upgradeEncoding() báo cần băm lại
        return new BCryptPasswordEncoder(Math.max(4, Math.min(31, cost)));
    }

    @Bean(name = "secretCodeEncoder")
    public PasswordEncoder secretCodeEncoder() {
        return new BCryptPasswordEncoder(SECRET_CODE_BCRYPT_COST);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtService jwtService,
            StaffAccountRepository staffAccountRepository,
            CustomerRepository customerRepository,
            ObjectMapper objectMapper,
            @Value("${xanhsm.kiosk.api-key:}") String kioskApiKey
    ) throws Exception {
        SecurityErrorWriter errorWriter = new SecurityErrorWriter(objectMapper);
        // Không đăng ký các filter này thành bean để Spring Boot không gắn chúng lần nữa vào servlet chain
        KioskApiKeyFilter kioskApiKeyFilter = new KioskApiKeyFilter(kioskApiKey, errorWriter);
        RequestedWithFilter requestedWithFilter = new RequestedWithFilter(errorWriter);
        JwtCookieFilter jwtCookieFilter = new JwtCookieFilter(jwtService, staffAccountRepository, customerRepository);

        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                writeJsonError(response, objectMapper, HttpServletResponse.SC_UNAUTHORIZED,
                                        "Vui lòng đăng nhập để tiếp tục."))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                writeJsonError(response, objectMapper, HttpServletResponse.SC_FORBIDDEN,
                                        "Bạn không có quyền thực hiện thao tác này."))
                )
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers("/api/customer-auth/**").permitAll()
                        .requestMatchers("/api/customer/**").hasRole("CUSTOMER")
                        .requestMatchers(HttpMethod.POST, "/api/card/reset").hasAnyRole("STAFF", "ADMIN")
                        .requestMatchers("/api/staff/**").hasAnyRole("STAFF", "ADMIN")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .requestMatchers(
                                "/api/state",
                                "/api/card/**",
                                "/api/pin/**",
                                "/api/info",
                                "/api/avatar",
                                "/api/rental/**"
                        ).permitAll()
                        .anyRequest().authenticated()
                )
                .addFilterBefore(kioskApiKeyFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(requestedWithFilter, KioskApiKeyFilter.class)
                .addFilterAfter(jwtCookieFilter, RequestedWithFilter.class);

        return http.build();
    }

    private void writeJsonError(
            HttpServletResponse response,
            ObjectMapper objectMapper,
            int status,
            String message
    ) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(ApiResponse.error(message)));
    }
}
