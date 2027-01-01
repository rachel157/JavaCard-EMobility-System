package com.xanhsm.repository;

import com.xanhsm.entity.WalletTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long>, JpaSpecificationExecutor<WalletTransaction> {

    List<WalletTransaction> findTop20ByCardUidOrderByCreatedAtDesc(String cardUid);

    List<WalletTransaction> findByCardUidOrderByIdAsc(String cardUid);

    boolean existsByCardUid(String cardUid);

    /** Thẻ còn giao dịch chờ đối soát (chặn ghi đè thẻ khi chưa xử lý). */
    boolean existsByCardUidAndStatus(String cardUid, String status);

    /** Tổng tiền nhân sự đã nạp kể từ mốc thời gian (dùng cho hạn mức nạp/ngày — B1-14). */
    @Query("SELECT COALESCE(SUM(t.amount), 0) FROM WalletTransaction t "
            + "WHERE t.actorStaffId = :staffId AND t.txType = 'TOPUP' AND t.txTimestamp >= :since")
    long sumTopUpByStaffSince(@Param("staffId") Long staffId, @Param("since") Instant since);

    /** Số lần thẻ đã thực sự nhận thưởng Eco-Points (> 0 điểm) kể từ mốc thời gian (hạn mức thưởng/ngày). */
    @Query("SELECT COUNT(t) FROM WalletTransaction t "
            + "WHERE t.cardUid = :cardUid AND t.txType = 'ECO_REWARD' AND t.amount > 0 AND t.txTimestamp >= :since")
    long countEcoRewardsSince(@Param("cardUid") String cardUid, @Param("since") Instant since);
}
