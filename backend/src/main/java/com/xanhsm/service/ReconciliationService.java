package com.xanhsm.service;

import com.xanhsm.entity.Card;
import com.xanhsm.entity.CardAuditLog;
import com.xanhsm.entity.WalletTransaction;
import com.xanhsm.repository.CardAuditLogRepository;
import com.xanhsm.repository.CardRepository;
import com.xanhsm.repository.WalletTransactionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * B1-9: Đồng bộ "chip trước - CSDL sau". Khi chip ĐÃ ghi nhận thay đổi giá trị (ví / Eco-Points) nhưng bước
 * xác minh chữ ký hoặc ghi CSDL phía Server thất bại, giao dịch DB chính bị rollback — tuyệt đối không được
 * "lặng lẽ" bỏ qua. Sau khi rollback xong (khóa dòng đã nhả), ta ghi trong một giao dịch MỚI:
 *   - 1 dòng wallet_transactions với status=PENDING_RECONCILIATION và signature_verified phản ánh đúng kết quả xác minh RSA,
 *   - CHỈ phản chiếu số dư / txCounter / Eco-Points từ chip vào bảng cards khi chữ ký RSA biên lai ĐÃ xác minh
 *     (nếu chữ ký sai/chưa xác thực, giữ nguyên số dư DB để chống đầu độc dữ liệu từ phản hồi giả mạo),
 *   - khóa thẻ (LOCKED) chờ nhân viên đối soát,
 *   - nhật ký kiểm toán RECONCILIATION_REQUIRED.
 */
@Service
public class ReconciliationService {

    private static final Logger log = LoggerFactory.getLogger(ReconciliationService.class);

    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_PENDING = "PENDING_RECONCILIATION";
    public static final String STATUS_RESOLVED = "RESOLVED";

    /** Trạng thái gắn với một giao dịch đã arm sau khi chip trả kết quả. */
    public static final class ArmHandle {
        private final AtomicReference<String> reason = new AtomicReference<>(
                "Chip đã ghi nhận giao dịch nhưng Server không ghi được CSDL");
        private final AtomicBoolean signatureVerified = new AtomicBoolean(false);

        public void setReason(String reason) {
            this.reason.set(reason);
        }

        public void markSignatureVerified() {
            this.signatureVerified.set(true);
        }

        public String getReason() {
            return reason.get();
        }

        public boolean isSignatureVerified() {
            return signatureVerified.get();
        }
    }

    /** Dữ liệu chip đã cam kết (đọc từ phản hồi APDU). */
    public record ChipCommit(
            String cardUid,
            String txType,
            long txCounter,
            long amount,
            long balanceBefore,
            long chipBalanceAfter,
            Long chipEcoPointsAfter,
            Instant txTimestamp,
            String serverNonceHex,
            String signatureBase64,
            Long stationId,
            Long actorStaffId,
            String actorRole
    ) {
    }

    private final CardRepository cardRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final CardAuditLogRepository auditLogRepository;
    private final TransactionTemplate requiresNew;

    public ReconciliationService(
            CardRepository cardRepository,
            WalletTransactionRepository walletTransactionRepository,
            CardAuditLogRepository auditLogRepository,
            PlatformTransactionManager transactionManager
    ) {
        this.cardRepository = cardRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.auditLogRepository = auditLogRepository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Gọi NGAY sau khi chip trả về thành công. Nếu giao dịch DB hiện tại kết thúc bằng rollback, bản ghi đối soát
     * sẽ được lưu. Gọi {@link ArmHandle#markSignatureVerified()} ngay khi chữ ký RSA biên lai đã được xác minh hợp lệ.
     */
    public ArmHandle armAfterChipCommit(ChipCommit commit) {
        ArmHandle handle = new ArmHandle();
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            log.error("Không có giao dịch đang hoạt động để theo dõi đối soát chip cho thẻ {}", commit.cardUid());
            return handle;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    try {
                        recordPending(commit, handle.getReason(), handle.isSignatureVerified());
                    } catch (RuntimeException ex) {
                        log.error("KHÔNG ghi được bản ghi đối soát cho thẻ {} ({}): {}",
                                commit.cardUid(), commit.txType(), ex.getMessage(), ex);
                    }
                }
            }
        });
        return handle;
    }

    public void recordPending(ChipCommit c, String reason) {
        recordPending(c, reason, false);
    }

    public void recordPending(ChipCommit c, String reason, boolean signatureVerified) {
        requiresNew.executeWithoutResult(txStatus -> {
            Card card = cardRepository.findByCardUid(c.cardUid()).orElse(null);
            if (card == null) {
                log.error("Đối soát: không tìm thấy thẻ {} trong CSDL", c.cardUid());
                return;
            }
            // ECO_REWARD (đổi pin): "balance" trong biên lai là tổng Eco-Points, ví VND không đổi
            boolean ecoReward = KioskService.TX_TYPE_ECO_REWARD.equals(c.txType());
            long dbBalanceBefore = ecoReward ? card.getEcoPoints() : card.getWalletBalance();
            // Chỉ cập nhật bản sao số dư/txCounter/Eco-Points trên bảng cards khi chữ ký RSA biên lai ĐÃ xác minh.
            // Biên lai chưa xác thực tuyệt đối không được ghi đè số dư DB (chống đầu độc số dư).
            if (signatureVerified) {
                if (!ecoReward) {
                    card.setWalletBalance(c.chipBalanceAfter());
                }
                card.setTxCounter(c.txCounter());
                if (c.chipEcoPointsAfter() != null) {
                    card.setEcoPoints(c.chipEcoPointsAfter());
                }
            }
            card.setStatus("LOCKED");
            cardRepository.save(card);

            WalletTransaction tx = new WalletTransaction();
            tx.setCardUid(c.cardUid());
            tx.setCustomerId(card.getCustomer().getId());
            tx.setStationId(c.stationId());
            tx.setActorStaffId(c.actorStaffId());
            tx.setTxType(c.txType());
            tx.setTxCounter(c.txCounter());
            tx.setAmount((int) Math.min(Integer.MAX_VALUE, Math.max(0L, c.amount())));
            tx.setBalanceBefore(c.balanceBefore());
            tx.setBalanceAfter(c.chipBalanceAfter());
            tx.setTxTimestamp(c.txTimestamp() != null ? c.txTimestamp() : Instant.now());
            tx.setServerNonceHex(c.serverNonceHex() != null ? c.serverNonceHex() : "");
            tx.setRsaSignatureBase64(c.signatureBase64() != null ? c.signatureBase64() : "");
            tx.setSignatureVerified(signatureVerified);
            tx.setStatus(STATUS_PENDING);
            walletTransactionRepository.save(tx);

            String unit = ecoReward ? " Eco-Points" : " VND";
            String balanceNote = signatureVerified
                    ? " (số dư DB " + dbBalanceBefore + " -> số dư chip đã xác thực " + c.chipBalanceAfter() + unit + ")"
                    : " (biên lai chưa xác thực báo " + c.chipBalanceAfter() + unit + "; giữ nguyên số dư DB " + dbBalanceBefore + unit + ")";

            CardAuditLog entry = new CardAuditLog();
            entry.setCardUid(c.cardUid());
            entry.setActorStaffId(c.actorStaffId());
            entry.setActorRole(c.actorRole() != null ? c.actorRole() : "SYSTEM");
            entry.setAction("RECONCILIATION_REQUIRED");
            entry.setDetails("Cần đối soát " + c.txType() + " TX #" + c.txCounter() + ": " + reason
                    + balanceNote + ". Thẻ đã bị khóa chờ nhân viên kiểm tra.");
            auditLogRepository.save(entry);
        });
        log.warn("Đã khóa thẻ {} và ghi PENDING_RECONCILIATION (verified={}) cho {} TX #{}",
                c.cardUid(), signatureVerified, c.txType(), c.txCounter());
    }
}
