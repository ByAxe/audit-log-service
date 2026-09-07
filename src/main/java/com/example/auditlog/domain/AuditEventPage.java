package com.example.auditlog.domain;

import java.util.List;

/**
 * A page of audit events. {@code snapshotId} is the boundary this page was read at: the value the
 * client pinned, or the one the read side resolved for it. It is {@code null} only when the search
 * matched nothing, because then there is no boundary to report.
 */
public record AuditEventPage(
    List<AuditEvent> content, int page, int size, long totalElements, Long snapshotId) {

  public AuditEventPage {
    content = List.copyOf(content);
  }
}

