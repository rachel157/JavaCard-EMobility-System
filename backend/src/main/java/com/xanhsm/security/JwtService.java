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
            @Value("${xanhsm.cookie.secure:true}") boolean cookieSecure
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

    /**
     * Claims tối thiểu dùng để nạp lại principal từ CSDL ở mỗi request (B1-4).
     * Vai trò/trạm/trạng thái KHÔNG lấy từ token mà đọc lại từ DB; {@code ver} phải khớp token_version.
     */
    public record TokenRef(long id, int version) {
    }

    public String generateToken(StaffPrincipal principal, int tokenVersion) {
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .subject(principal.username())
                .claim("id", principal.id())
                .claim("ver", tokenVersion)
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

    public String generateCustomerToken(CustomerPrincipal principal, int tokenVersion) {
        Instant now = Instant.now();
        JwtBuilder builder = Jwts.builder()
                .subject(principal.customerCode())
                .claim("id", principal.id())
                .claim("ver", tokenVersion)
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

    public Optional<TokenRef> parseStaffTokenRef(String token) {
        return parseRef(token, false);
    }

    public Optional<TokenRef> parseCustomerTokenRef(String token) {
        return parseRef(token, true);
    }

    private Optional<TokenRef> parseRef(String token, boolean customer) {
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
            Number verNum = claims.get("ver", Number.class);
            String role = claims.get("role", String.class);
            if (idNum == null || verNum == null || role == null) {
                return Optional.empty();
            }
            if (customer != "CUSTOMER".equals(role)) {
                return Optional.empty();
            }
            return Optional.of(new TokenRef(idNum.longValue(), verNum.intValue()));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
