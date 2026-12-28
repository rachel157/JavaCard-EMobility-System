package com.xanhsm;

import com.xanhsm.config.DefaultAccountGuard;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.security.KioskApiKeyFilter;
import com.xanhsm.security.SecurityErrorWriter;
import com.xanhsm.service.SecretBoxService;
import com.xanhsm.service.SecurityAuditService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * B1-12 / B1-13 / B1-1: tài khoản mặc định, bí mật Issuer tách khỏi JWT và fail-fast cấu hình.
 */
@SpringBootTest
@ActiveProfiles("test")
class DefaultAccountGuardAndSecretsTest {

    @Autowired private ApplicationContext context;
    @Autowired private StaffAccountRepository staffAccountRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private SecurityAuditService securityAuditService;

    @AfterEach
    void cleanup() {
        staffAccountRepository.findByUsername("probe_default").ifPresent(staffAccountRepository::delete);
    }

    @Test
    void guardIsActiveOutsideDevProfile() {
        assertThat(context.getBeansOfType(DefaultAccountGuard.class)).hasSize(1);
    }

    @Test
    void defaultPasswordAccountIsDeactivatedWhenNoInitialPasswordProvided() {
        StaffAccount acc = probe("Probe@Default1");
        DefaultAccountGuard guard = new DefaultAccountGuard(
                staffAccountRepository, passwordEncoder, securityAuditService, true, "", "");
        int handled = guard.enforceDefaults(Map.of("probe_default", "Probe@Default1"));

        StaffAccount reloaded = staffAccountRepository.findById(acc.getId()).orElseThrow();
        assertThat(handled).isEqualTo(1);
        assertThat(reloaded.isActive()).isFalse();
        assertThat(reloaded.getTokenVersion()).isGreaterThan(acc.getTokenVersion());
    }

    @Test
    void defaultPasswordAccountIsRotatedWhenInitialPasswordProvided() {
        StaffAccount acc = probe("Probe@Default1");
        DefaultAccountGuard guard = new DefaultAccountGuard(
                staffAccountRepository, passwordEncoder, securityAuditService, true, "Admin-Rotated-2026", "Staff-Rotated-2026");
        guard.enforceDefaults(Map.of("probe_default", "Probe@Default1"));

        StaffAccount reloaded = staffAccountRepository.findById(acc.getId()).orElseThrow();
        assertThat(reloaded.isActive()).isTrue();
        assertThat(passwordEncoder.matches("Probe@Default1", reloaded.getPasswordHash())).isFalse();
        assertThat(passwordEncoder.matches("Staff-Rotated-2026", reloaded.getPasswordHash())).isTrue();
    }

    @Test
    void accountWithChangedPasswordIsLeftUntouched() {
        StaffAccount acc = probe("Something-Else-99");
        DefaultAccountGuard guard = new DefaultAccountGuard(
                staffAccountRepository, passwordEncoder, securityAuditService, true, "", "");
        assertThat(guard.enforceDefaults(Map.of("probe_default", "Probe@Default1"))).isZero();
        assertThat(staffAccountRepository.findById(acc.getId()).orElseThrow().isActive()).isTrue();
    }

    @Test
    void issuerKeySecretAndKioskKeyFailFastWhenMissing() {
        assertThatThrownBy(() -> new SecretBoxService("")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SecretBoxService("short")).isInstanceOf(IllegalStateException.class);
        SecurityErrorWriter writer = new SecurityErrorWriter(new ObjectMapper());
        assertThatThrownBy(() -> new KioskApiKeyFilter("", writer)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new KioskApiKeyFilter(null, writer)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void secretBoxRoundTripsAndBindsContext() {
        SecretBoxService box = new SecretBoxService("unit-test-issuer-key-secret-at-least-32-bytes");
        String sealed = box.seal("ISSUER_RSA_1024", "private-key-material");
        assertThat(sealed).startsWith("enc:").doesNotContain("private-key-material");
        assertThat(box.open("ISSUER_RSA_1024", sealed)).isEqualTo("private-key-material");
        assertThatThrownBy(() -> box.open("OTHER_CONTEXT", sealed)).isInstanceOf(IllegalStateException.class);
        SecretBoxService otherKey = new SecretBoxService("another-issuer-key-secret-at-least-32-bytes!!");
        assertThatThrownBy(() -> otherKey.open("ISSUER_RSA_1024", sealed)).isInstanceOf(IllegalStateException.class);
    }

    private StaffAccount probe(String password) {
        StaffAccount acc = new StaffAccount();
        acc.setUsername("probe_default");
        acc.setStaffCode("PRB-DEFAULT");
        acc.setPasswordHash(passwordEncoder.encode(password));
        acc.setFullName("Tài Khoản Mặc Định");
        acc.setRole("STAFF");
        acc.setActive(true);
        return staffAccountRepository.save(acc);
    }
}
