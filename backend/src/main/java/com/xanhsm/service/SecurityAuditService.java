package com.xanhsm.service;

import com.xanhsm.entity.AuthAuditLog;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.repository.AuthAuditLogRepository;
import com.xanhsm.repository.CardAuditLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ghi nhật ký an ninh trong giao dịch RIÊNG (REQUIRES_NEW) để bản ghi vẫn còn khi nghiệp vụ chính bị rollback
 * (đăng nhập sai, vượt hạn mức nạp tiền, giao dịch cần đối soát...).
 */
@Service
public class SecurityAuditService {

    private static final Logger log = LoggerFactory.getLogger(SecurityAuditService.class);

    private final AuthAuditLogRepository authAuditLogRepository;
    private final CardAuditLogRepository cardAuditLogRepository;

    public SecurityAuditService(
            AuthAuditLogRepository authAuditLogRepository,
            CardAuditLogRepository cardAuditLogRepository
    ) {
        this.authAuditLogRepository = authAuditLogRepository;
        this.cardAuditLogRepository = cardAuditLogRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordAuth(String principalType, String identifier, String action, boolean success, String ip, String details) {
        try {
            AuthAuditLog entry = new AuthAuditLog();
            entry.setPrincipalType(principalType);
            entry.setIdentifier(truncate(identifier, 120));
            entry.setAction(action);
            entry.setSuccess(success);
            entry.setIpAddress(truncate(ip, 64));
            entry.setDetails(details);
            authAuditLogRepository.save(entry);
        } catch (RuntimeException ex) {
            log.warn("Không thể ghi nhật ký đăng nhập: {}", ex.getMessage());
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordCardEvent(String cardUid, Long actorStaffId, String actorRole, String action, String details) {
        CardAuditLog entry = new CardAuditLog();
        entry.setCardUid(cardUid != null && !cardUid.isEmpty() ? cardUid : null);
        entry.setActorStaffId(actorStaffId);
        entry.setActorRole(actorRole != null ? actorRole : "SYSTEM");
        entry.setAction(action);
        entry.setDetails(details);
        cardAuditLogRepository.save(entry);
    }

    private static String truncate(String v, int max) {
        if (v == null) {
            return null;
        }
        return v.length() > max ? v.substring(0, max) : v;
    }
}
