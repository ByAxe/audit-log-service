package com.example.auditlog.persistence.append;

import com.example.auditlog.domain.AuditEvent;
import com.example.auditlog.domain.AuditEventAppendRepository;
import com.example.auditlog.persistence.JpaAuditEventEntity;
import com.example.auditlog.persistence.JpaAuditEventRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

@Repository
public class JpaAuditEventAppendRepositoryAdapter implements AuditEventAppendRepository {

  private final JpaAuditEventRepository repository;

  @PersistenceContext private EntityManager entityManager;

  public JpaAuditEventAppendRepositoryAdapter(JpaAuditEventRepository repository) {
    this.repository = repository;
  }

  @Override
  public long nextId() {
    return ((Number)
            entityManager
                .createNativeQuery("select nextval('audit_events_id_seq')")
                .getSingleResult())
        .longValue();
  }

  @Override
  public AuditEvent append(AuditEvent auditEvent) {
    return repository.save(JpaAuditEventEntity.fromDomain(auditEvent)).toDomain();
  }
}

