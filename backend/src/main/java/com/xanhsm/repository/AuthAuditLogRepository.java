package com.xanhsm.repository;

import com.xanhsm.entity.AuthAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuthAuditLogRepository extends JpaRepository<AuthAuditLog, Long> {

    List<AuthAuditLog> findByIdentifierOrderByIdDesc(String identifier);

    boolean existsByIdentifierAndAction(String identifier, String action);
}
