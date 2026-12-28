package com.xanhsm;

import com.xanhsm.config.DefaultAccountGuard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Profile dev phải chạy được ngay không cần biến môi trường mới, và khóa dẫn xuất bảo vệ khóa Issuer
 * phải GIỐNG HỆT trước đây (trước kia lấy từ JWT secret) để dữ liệu dev cũ vẫn giải mã được.
 * Dùng CSDL H2 riêng để DemoDataSeeder (dev) không ảnh hưởng các test khác.
 */
@SpringBootTest
@ActiveProfiles("dev")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:xanh_sm_dev_smoke;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "xanhsm.storage.r2.enabled=false"
})
class DevProfileDefaultsTest {

    @Autowired private Environment env;
    @Autowired private ApplicationContext context;
    @Autowired private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Test
    void devProfileStartsWithDevOnlyDefaultsAndKeepsLegacyIssuerKeyDerivation() {
        assertThat(env.getProperty("xanhsm.kiosk.api-key")).isNotBlank();
        assertThat(env.getProperty("xanhsm.cookie.secure", Boolean.class)).isFalse();
        assertThat(env.getProperty("xanhsm.issuer.key-secret")).isEqualTo(env.getProperty("xanhsm.jwt.secret"));
        assertThat(context.getBeansOfType(DefaultAccountGuard.class)).isEmpty();
        // R2-5: mật khẩu nhân viên/khách hàng băm BCrypt cost 12 ngoài profile test; hash cost 10 cũ vẫn hợp lệ
        assertThat(passwordEncoder.encode("Dev@12345")).startsWith("$2a$12$");
        String legacy = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(10).encode("Legacy@123");
        assertThat(passwordEncoder.matches("Legacy@123", legacy)).isTrue();
        assertThat(passwordEncoder.upgradeEncoding(legacy)).isTrue();
        // R2-3: dev có khóa PII mặc định (khác nhau, >= 32 ký tự)
        assertThat(env.getProperty("xanhsm.pii.key-secret")).hasSizeGreaterThanOrEqualTo(32)
                .isNotEqualTo(env.getProperty("xanhsm.pii.index-secret"));
    }
}
