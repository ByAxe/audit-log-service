package com.example.auditlog.domain;

import java.util.List;

/**
 * One page of a traversal, together with the snapshot boundary it was read at.
 *
 * <p>{@code snapshotId} is the upper bound on event identifiers that produced both {@code content}
 * and {@code totalElements}. Repeating it on the following requests continues this same traversal.
 */
public record AuditEventPage(
    List<AuditEvent> content, int page, int size, long totalElements, long snapshotId) {

  public AuditEventPage {
    content = List.copyOf(content);
  }
}

