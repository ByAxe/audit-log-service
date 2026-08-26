package com.example.auditlog.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface JpaAuditEventRepository
    extends JpaRepository<JpaAuditEventEntity, Long>,
        JpaSpecificationExecutor<JpaAuditEventEntity> {}
