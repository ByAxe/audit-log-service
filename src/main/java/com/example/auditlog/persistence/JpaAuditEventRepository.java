package com.example.auditlog.persistence;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

public interface JpaAuditEventRepository
    extends JpaRepository<JpaAuditEventEntity, Long>,
        JpaSpecificationExecutor<JpaAuditEventEntity> {

  @Query("select max(event.id) from JpaAuditEventEntity event")
  Optional<Long> findMaxId();
}
