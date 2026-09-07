package com.example.auditlog.application.query;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.auditlog.domain.AuditEventPage;
import com.example.auditlog.domain.AuditEventReadRepository;
import com.example.auditlog.domain.AuditEventSearch;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Covers boundary resolution at the application layer: which boundary the service resolves, and
 * that it hands exactly that boundary to the search it issues.
 *
 * <p><strong>What these tests prove, and what they do not.</strong> The read repository here is a
 * stub. These tests establish that the service resolves the boundary correctly and passes it into
 * the search parameters — nothing more. They say nothing about whether the restriction is really
 * applied in SQL. That the resulting {@code id <= S} predicate actually filters rows in PostgreSQL
 * is established by {@code SnapshotBoundaryContractIT} against a real database.
 *
 * <p>Two things are checked here rather than through HTTP because HTTP cannot reach them: a
 * genuinely empty journal, which the seeded test database never is, and the boundary a first
 * request's own search ran with, which is invisible from outside when S is the journal maximum.
 */
class QueryAuditEventServiceTest {

  @Test
  void anEmptyJournalResolvesTheBoundaryToZero() {
    var repository = new RecordingReadRepository(Optional.empty());
    var service = new QueryAuditEventService(repository);

    var page = service.find(query(null));

    assertThat(page.snapshotId()).as("an empty journal has no identifier to bound at").isZero();
    assertThat(repository.lastSearch.snapshotId())
        .as("the resolved boundary is the one the search ran with")
        .isZero();
  }

  @Test
  void anAbsentBoundaryIsTakenFromTheHighestIdentifierInTheJournal() {
    var repository = new RecordingReadRepository(Optional.of(99L));
    var service = new QueryAuditEventService(repository);

    var page = service.find(query(null));

    assertThat(page.snapshotId()).isEqualTo(99L);
    assertThat(repository.lastSearch.snapshotId()).isEqualTo(99L);
  }

  @Test
  void anExplicitBoundaryIsUsedAsGivenAndNeverRecomputed() {
    var repository = new RecordingReadRepository(Optional.of(99L));
    var service = new QueryAuditEventService(repository);

    var page = service.find(query(7L));

    assertThat(page.snapshotId()).isEqualTo(7L);
    assertThat(repository.lastSearch.snapshotId()).isEqualTo(7L);
    assertThat(repository.maxIdCalls)
        .as("the journal is not consulted when the client already pinned a boundary")
        .isZero();
  }

  @Test
  void anExplicitZeroBoundaryIsNotTreatedAsAMissingParameter() {
    var repository = new RecordingReadRepository(Optional.of(99L));
    var service = new QueryAuditEventService(repository);

    var page = service.find(query(0L));

    assertThat(page.snapshotId()).isZero();
    assertThat(repository.lastSearch.snapshotId()).isZero();
    assertThat(repository.maxIdCalls).isZero();
  }

  private AuditEventQuery query(Long snapshotId) {
    return new AuditEventQuery(null, null, null, null, null, null, null, snapshotId);
  }

  private static final class RecordingReadRepository implements AuditEventReadRepository {

    private final Optional<Long> maxId;
    private AuditEventSearch lastSearch;
    private int maxIdCalls;

    private RecordingReadRepository(Optional<Long> maxId) {
      this.maxId = maxId;
    }

    @Override
    public AuditEventPage find(AuditEventSearch search) {
      lastSearch = search;
      return new AuditEventPage(List.of(), search.page(), search.size(), 0, search.snapshotId());
    }

    @Override
    public Optional<Long> maxId() {
      maxIdCalls++;
      return maxId;
    }
  }
}
