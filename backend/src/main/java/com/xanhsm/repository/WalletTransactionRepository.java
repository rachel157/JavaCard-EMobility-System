package com.xanhsm.repository;

import com.xanhsm.entity.WalletTransaction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface WalletTransactionRepository extends JpaRepository<WalletTransaction, Long> {

    List<WalletTransaction> findTop20ByCardUidOrderByCreatedAtDesc(String cardUid);
}
