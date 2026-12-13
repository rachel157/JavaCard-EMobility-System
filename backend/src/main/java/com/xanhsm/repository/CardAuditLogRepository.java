package com.xanhsm.repository;

import com.xanhsm.entity.CardAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CardAuditLogRepository extends JpaRepository<CardAuditLog, Long> {

    List<CardAuditLog> findTop100ByOrderByCreatedAtDesc();
}
