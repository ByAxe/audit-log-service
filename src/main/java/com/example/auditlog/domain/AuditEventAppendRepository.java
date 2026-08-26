package com.example.auditlog.domain;

public interface AuditEventAppendRepository {

  long nextId();

  AuditEvent append(AuditEvent auditEvent);
}

