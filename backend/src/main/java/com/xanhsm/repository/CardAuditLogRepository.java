package com.xanhsm.repository;

import com.xanhsm.entity.CardAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.List;
import java.util.Optional;

public interface CardAuditLogRepository extends JpaRepository<CardAuditLog, Long>, JpaSpecificationExecutor<CardAuditLog> {

    List<CardAuditLog> findTop100ByOrderByCreatedAtDesc();

    Optional<CardAuditLog> findFirstByCardUidAndActionOrderByCreatedAtDesc(String cardUid, String action);

    boolean existsByCardUidAndAction(String cardUid, String action);

    boolean existsByActionAndDetails(String action, String details);
}
