package com.xanhsm.service;

import com.xanhsm.common.FieldValidationException;
import com.xanhsm.common.ValidationRules;
import com.xanhsm.dto.StaffChangePasswordRequest;
import com.xanhsm.dto.StaffProfileUpdateRequest;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.StaffAccount;
import com.xanhsm.entity.Station;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.StaffAccountRepository;
import com.xanhsm.security.StaffPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class StaffProfileService {

    private final StaffAccountRepository staffAccountRepository;
    private final CardAuditLogRepository auditLogRepository;
    private final PasswordEncoder passwordEncoder;
    private final AvatarImageService avatarImageService;
    private final AvatarStorageService avatarStorageService;

    public StaffProfileService(
            StaffAccountRepository staffAccountRepository,
            CardAuditLogRepository auditLogRepository,
            PasswordEncoder passwordEncoder,
            AvatarImageService avatarImageService,
            AvatarStorageService avatarStorageService
    ) {
        this.staffAccountRepository = staffAccountRepository;
        this.auditLogRepository = auditLogRepository;
        this.passwordEncoder = passwordEncoder;
        this.avatarImageService = avatarImageService;
        this.avatarStorageService = avatarStorageService;
    }

    public record UpdatedStaffProfile(Map<String, Object> profile, StaffPrincipal refreshedPrincipal, int tokenVersion) {
    }

    /** Thu hồi toàn bộ token JWT đã cấp cho tài khoản (đăng xuất mọi nơi) — B1-4. */
    @Transactional
    public void revokeTokens(Long staffId) {
        staffAccountRepository.findById(staffId).ifPresent(account -> {
            account.bumpTokenVersion();
            staffAccountRepository.save(account);
        });
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getProfile(Long staffId) {
        StaffAccount account = findActiveAccount(staffId);
        return mapProfile(account);
    }

    @Transactional
    public UpdatedStaffProfile updateProfile(StaffPrincipal principal, StaffProfileUpdateRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập thông tin cập nhật hồ sơ.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validateFullName("fullName", req.fullName(), errors);

        String dob = normalizeOptional(req.dob());
        if (dob != null) {
            ValidationRules.validateDob("dob", dob, errors);
        }

        String phone = normalizeOptional(req.phone());
        if (phone != null) {
            ValidationRules.validatePhone("phone", phone, errors);
        }

        String email = normalizeOptionalLower(req.email());
        if (email != null) {
            ValidationRules.validateOptionalEmail("email", email, errors);
        }
        ValidationRules.throwIfErrors(errors);

        StaffAccount account = findActiveAccount(principal.id());
        String newFullName = req.fullName().trim();
        boolean fullNameChanged = !newFullName.equals(account.getFullName());

        account.setFullName(newFullName);
        account.setDob(dob);
        account.setPhone(phone);
        account.setEmail(email);
        account.setUpdatedAt(Instant.now());
        account = staffAccountRepository.save(account);

        writeAuditLog(account, "UPDATE_STAFF_PROFILE", "Cập nhật hồ sơ cá nhân (" + account.getUsername() + ")");

        StaffPrincipal refreshedPrincipal = fullNameChanged ? toPrincipal(account) : null;
        return new UpdatedStaffProfile(mapProfile(account), refreshedPrincipal, account.getTokenVersion());
    }

    @Transactional(readOnly = true)
    public byte[] getAvatarBytes(Long staffId) {
        return staffAccountRepository.findById(staffId)
                .map(StaffAccount::getAvatarBytes)
                .filter(b -> b != null && b.length > 0)
                .orElse(null);
    }

    @Transactional
    public Map<String, Object> uploadAvatar(StaffPrincipal principal, MultipartFile file) {
        byte[] cloudBytes = avatarImageService.compressForCloud(file);
        StaffAccount account = findActiveAccount(principal.id());
        String oldAvatarUrl = account.getAvatarUrl();

        if (avatarStorageService.isEnabled()) {
            String newAvatarUrl = avatarStorageService.uploadAvatar(
                    "avatars/staff/" + account.getId(),
                    cloudBytes
            );

            try {
                account.setAvatarUrl(newAvatarUrl);
                account.setAvatarBytes(null);
                account.setUpdatedAt(Instant.now());
                account = staffAccountRepository.save(account);
            } catch (RuntimeException ex) {
                avatarStorageService.deleteByUrl(newAvatarUrl);
                throw ex;
            }

            if (oldAvatarUrl != null && !oldAvatarUrl.equals(newAvatarUrl)) {
                avatarStorageService.deleteByUrl(oldAvatarUrl);
            }
        } else {
            String fallbackUrl = "/api/staff/avatar/" + account.getId() + "?v=" + System.currentTimeMillis();
            account.setAvatarBytes(cloudBytes);
            account.setAvatarUrl(fallbackUrl);
            account.setUpdatedAt(Instant.now());
            account = staffAccountRepository.save(account);
        }

        writeAuditLog(account, "UPDATE_STAFF_AVATAR", "Cập nhật ảnh đại diện cá nhân (" + account.getUsername() + ")");
        return mapProfile(account);
    }

    /**
     * Đổi mật khẩu: tăng token_version để thu hồi các phiên cũ. Trả về token_version mới để cấp lại cookie
     * cho chính phiên hiện tại.
     */
    @Transactional
    public int changePassword(StaffPrincipal principal, StaffChangePasswordRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Vui lòng nhập đầy đủ thông tin đổi mật khẩu.");
        }
        Map<String, String> errors = new LinkedHashMap<>();
        ValidationRules.validatePassword("oldPassword", req.oldPassword(), errors);
        ValidationRules.validatePassword("newPassword", req.newPassword(), errors);
        ValidationRules.throwIfErrors(errors);

        if (req.oldPassword().equals(req.newPassword())) {
            throw new FieldValidationException("newPassword", "Mật khẩu mới không được trùng với mật khẩu hiện tại.");
        }

        StaffAccount account = findActiveAccount(principal.id());
        if (!passwordEncoder.matches(req.oldPassword(), account.getPasswordHash())) {
            throw new FieldValidationException("oldPassword", "Mật khẩu hiện tại không chính xác.");
        }

        account.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        account.bumpTokenVersion();
        account.setUpdatedAt(Instant.now());
        staffAccountRepository.save(account);

        writeAuditLog(account, "CHANGE_STAFF_PASSWORD", "Đổi mật khẩu tài khoản (" + account.getUsername() + ")");
        return account.getTokenVersion();
    }

    public Map<String, Object> mapProfile(StaffAccount account) {
        Station station = account.getStation();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", account.getId());
        m.put("staffCode", account.getStaffCode());
        m.put("username", account.getUsername());
        m.put("fullName", account.getFullName());
        m.put("dob", account.getDob());
        m.put("phone", account.getPhone());
        m.put("email", account.getEmail());
        m.put("avatarUrl", account.getAvatarUrl());
        m.put("role", account.getRole());
        m.put("stationId", station != null ? station.getId() : null);
        m.put("stationCode", station != null ? station.getCode() : null);
        m.put("stationName", station != null ? station.getName() : null);
        return m;
    }

    public static StaffPrincipal toPrincipal(StaffAccount account) {
        Long stationId = account.getStation() != null ? account.getStation().getId() : null;
        return new StaffPrincipal(
                account.getId(),
                account.getUsername(),
                account.getFullName(),
                account.getRole(),
                stationId
        );
    }

    private StaffAccount findActiveAccount(Long staffId) {
        StaffAccount account = staffAccountRepository.findById(staffId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Không tìm thấy tài khoản."));
        if (!account.isActive()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Tài khoản đã bị khóa.");
        }
        return account;
    }

    private void writeAuditLog(StaffAccount account, String action, String details) {
        CardAuditLog log = new CardAuditLog();
        log.setCardUid(null);
        log.setActorStaffId(account.getId());
        log.setActorRole(account.getRole());
        log.setAction(action);
        log.setDetails(details);
        auditLogRepository.save(log);
    }

    private static String normalizeOptional(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizeOptionalLower(String value) {
        String trimmed = normalizeOptional(value);
        return trimmed == null ? null : trimmed.toLowerCase();
    }
}
