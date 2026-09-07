package com.example.auditlog.domain;

import java.util.Optional;

public interface AuditEventReadRepository {

  AuditEventPage find(AuditEventSearch search);

  /**
   * Highest identifier currently visible in the journal, ignoring every query filter, or empty when
   * the journal holds no events.
   */
  Optional<Long> maxId();
}

