package com.xanhsm.config;

import com.xanhsm.entity.StaffAccount;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.service.SecurityAuditService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * B1-13: Migration V2 tạo sẵn 2 tài khoản với mật khẩu công khai (admin/Admin@123, nhanvien/Staff@123).
 * Ngoài profile dev, khi khởi động: nếu tài khoản vẫn còn mật khẩu mặc định thì
 *   - đổi sang XANHSM_ADMIN_INITIAL_PASSWORD / XANHSM_STAFF_INITIAL_PASSWORD nếu được cung cấp, hoặc
 *   - vô hiệu hóa tài khoản và ghi cảnh báo.
 * Không sửa migration đã áp dụng.
 */
@Component
@Profile("!dev")
public class DefaultAccountGuard implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DefaultAccountGuard.class);

    /** username -> mật khẩu mặc định do V2__seed_data.sql tạo. */
    public static final Map<String, String> SEEDED_DEFAULTS;

    static {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("admin", "Admin@123");
        m.put("nhanvien", "Staff@123");
        SEEDED_DEFAULTS = java.util.Collections.unmodifiableMap(m);
    }

    private final StaffAccountRepository staffAccountRepository;
    private final PasswordEncoder passwordEncoder;
    private final SecurityAuditService securityAuditService;
    private final boolean enforce;
    private final String adminInitialPassword;
    private final String staffInitialPassword;

    public DefaultAccountGuard(
            StaffAccountRepository staffAccountRepository,
            PasswordEncoder passwordEncoder,
            SecurityAuditService securityAuditService,
            @Value("${xanhsm.security.default-accounts.enforce:true}") boolean enforce,
            @Value("${xanhsm.security.default-accounts.admin-initial-password:}") String adminInitialPassword,
            @Value("${xanhsm.security.default-accounts.staff-initial-password:}") String staffInitialPassword
    ) {
        this.staffAccountRepository = staffAccountRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityAuditService = securityAuditService;
        this.enforce = enforce;
        this.adminInitialPassword = adminInitialPassword;
        this.staffInitialPassword = staffInitialPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!enforce) {
            log.warn("DefaultAccountGuard đang TẮT (xanhsm.security.default-accounts.enforce=false).");
            return;
        }
        enforceDefaults(SEEDED_DEFAULTS);
    }

    /** Trả về số tài khoản đã xử lý (xoay mật khẩu hoặc vô hiệu hóa). */
    @Transactional
    public int enforceDefaults(Map<String, String> defaults) {
        int handled = 0;
        for (Map.Entry<String, String> e : defaults.entrySet()) {
            StaffAccount account = staffAccountRepository.findByUsername(e.getKey()).orElse(null);
            if (account == null || !passwordEncoder.matches(e.getValue(), account.getPasswordHash())) {
                continue;
            }
            String replacement = "ADMIN".equals(account.getRole()) ? adminInitialPassword : staffInitialPassword;
            if (replacement != null && !replacement.isBlank() && !replacement.equals(e.getValue())) {
                if (replacement.length() < 10) {
                    log.warn("Mật khẩu khởi tạo cho '{}' quá ngắn (< 10 ký tự) — vô hiệu hóa tài khoản thay vì dùng.",
                            account.getUsername());
                    deactivate(account);
                } else {
                    account.setPasswordHash(passwordEncoder.encode(replacement));
                    // Tài khoản còn mật khẩu mặc định chỉ có thể bị chính guard này vô hiệu hóa -> kích hoạt lại
                    account.setActive(true);
                    account.bumpTokenVersion();
                    staffAccountRepository.save(account);
                    log.warn("Đã đổi mật khẩu mặc định của tài khoản '{}' sang mật khẩu khởi tạo từ biến môi trường.",
                            account.getUsername());
                    securityAuditService.recordAuth("STAFF", account.getUsername(), "DEFAULT_PASSWORD_ROTATED", true,
                            null, "Đổi mật khẩu mặc định khi khởi động");
                }
            } else {
                deactivate(account);
            }
            handled++;
        }
        return handled;
    }

    private void deactivate(StaffAccount account) {
        if (account.isActive()) {
            account.setActive(false);
            account.bumpTokenVersion();
            staffAccountRepository.save(account);
        }
        log.warn("CẢNH BÁO BẢO MẬT: tài khoản '{}' vẫn dùng mật khẩu mặc định công khai -> ĐÃ VÔ HIỆU HÓA. "
                        + "Đặt XANHSM_ADMIN_INITIAL_PASSWORD / XANHSM_STAFF_INITIAL_PASSWORD rồi khởi động lại để kích hoạt.",
                account.getUsername());
        securityAuditService.recordAuth("STAFF", account.getUsername(), "DEFAULT_PASSWORD_DISABLED", false,
                null, "Vô hiệu hóa tài khoản còn mật khẩu mặc định");
    }
}
