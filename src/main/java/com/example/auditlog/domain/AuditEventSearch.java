package com.example.auditlog.domain;

import java.time.Instant;
import java.util.Optional;

/**
 * A read request against the journal.
 *
 * <p>{@code snapshotId} is always resolved before the search runs: it is either the value the client
 * repeated from an earlier response, or the boundary the service determined for a first request.
 * Every search is therefore bounded by {@code id <= snapshotId}.
 */
public record AuditEventSearch(
    Optional<String> actor,
    Optional<Instant> from,
    Optional<Instant> to,
    Optional<Action> action,
    Optional<Outcome> outcome,
    long snapshotId,
    int page,
    int size) {

  public AuditEventSearch {
    actor = actor == null ? Optional.empty() : actor.filter(value -> !value.isBlank());
    from = from == null ? Optional.empty() : from;
    to = to == null ? Optional.empty() : to;
    action = action == null ? Optional.empty() : action;
    outcome = outcome == null ? Optional.empty() : outcome;
    if (page < 0) {
      throw new IllegalArgumentException("page must be greater than or equal to 0");
    }
    if (size < 1 || size > 200) {
      throw new IllegalArgumentException("size must be between 1 and 200");
    }
  }
}
