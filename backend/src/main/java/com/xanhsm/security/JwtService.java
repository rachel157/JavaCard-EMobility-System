package com.xanhsm.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

@Service
public class JwtService {

    public static final Duration EXPIRATION = Duration.ofHours(12);

    private final SecretKey signingKey;
    private final boolean cookieSecure;

    public JwtService(
            @Value("${xanhsm.jwt.secret}") String secret,
            @Value("${xanhsm.cookie.secure:false}") boolean cookieSecure
    ) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.cookieSecure = cookieSecure;
    }

    public ResponseCookie buildCookie(String name, String value, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(cookieSecure)
                .path("/")
                .sameSite("Lax")
                .maxAge(maxAge)
                .build();
    }

    public String generateToken(StaffPrincipal principal) {
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .subject(principal.username())
                .claim("id", principal.id())
                .claim("username", principal.username())
                .claim("fullName", principal.fullName())
                .claim("role", principal.role())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(EXPIRATION)))
                .signWith(signingKey, Jwts.SIG.HS256);

        if (principal.stationId() != null) {
            builder.claim("stationId", principal.stationId());
        }
        return builder.compact();
    }

    public Optional<StaffPrincipal> parseToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            Number idNum = claims.get("id", Number.class);
            String username = claims.get("username", String.class);
            String fullName = claims.get("fullName", String.class);
            String role = claims.get("role", String.class);
            Number stationIdNum = claims.get("stationId", Number.class);

            if (idNum == null || username == null || role == null) {
                return Optional.empty();
            }

            Long stationId = stationIdNum != null ? stationIdNum.longValue() : null;
            return Optional.of(new StaffPrincipal(
                    idNum.longValue(),
                    username,
                    fullName,
                    role,
                    stationId
            ));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }

    public String generateCustomerToken(CustomerPrincipal principal) {
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .subject(principal.customerCode())
                .claim("id", principal.id())
                .claim("customerCode", principal.customerCode())
                .claim("fullName", principal.fullName())
                .claim("role", "CUSTOMER")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(EXPIRATION)))
                .signWith(signingKey, Jwts.SIG.HS256);

        if (principal.phone() != null) {
            builder.claim("phone", principal.phone());
        }
        return builder.compact();
    }

    public Optional<CustomerPrincipal> parseCustomerToken(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            Number idNum = claims.get("id", Number.class);
            String customerCode = claims.get("customerCode", String.class);
            String fullName = claims.get("fullName", String.class);
            String role = claims.get("role", String.class);
            String phone = claims.get("phone", String.class);

            if (idNum == null || customerCode == null || !"CUSTOMER".equals(role)) {
                return Optional.empty();
            }

            return Optional.of(new CustomerPrincipal(
                    idNum.longValue(),
                    customerCode,
                    fullName,
                    phone
            ));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
