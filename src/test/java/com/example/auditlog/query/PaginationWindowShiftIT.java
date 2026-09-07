package com.example.auditlog.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.auditlog.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Characterizes offset pagination while the journal is being appended to, and pins the snapshot
 * boundary that makes a traversal stable.
 *
 * <p>Every assertion is derived from identifiers and counts read out of the responses, so the
 * scenarios do not depend on the seeded row set or on which test class ran first. The class writes
 * to the journal, so it releases its context afterwards the same way {@code AppendAuditEventIT}
 * does.
 *
 * <p>See {@code .specs/investigations/pagination-window-shift.md}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PaginationWindowShiftIT {

  private static final int PAGE_SIZE = 3;
  private static final int FULL_SCAN_SIZE = 200;

  @Autowired private MockMvc mockMvc;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void controlTraversalWithoutConcurrentAppendHasNoOverlap() throws Exception {
    var firstPage = readPage(0);
    var secondPage = readPage(1);

    assertThat(secondPage.totalElements())
        .as("no append happened between the two page requests")
        .isEqualTo(firstPage.totalElements());
    assertThat(firstPage.ids())
        .as("adjacent pages of a stable result set do not overlap")
        .doesNotContainAnyElementsOf(secondPage.ids());
  }

  @Test
  void appendBetweenPageRequestsShiftsTheOffsetWindow() throws Exception {
    var firstPage = readPage(0);

    var appendedId = appendEvent("window-shift-probe@example.test");

    var secondPage = readPage(1);

    assertThat(appendedId)
        .as("the appended event is the newest row in the journal")
        .isGreaterThan(firstPage.ids().getFirst());
    assertThat(secondPage.totalElements())
        .as("the result set grew by the appended event")
        .isEqualTo(firstPage.totalElements() + 1);

    var repeated = firstPage.ids().stream().filter(secondPage.ids()::contains).toList();
    assertThat(repeated)
        .as("the window slid down by exactly one row, so page 0's last id reappears on page 1")
        .containsExactly(firstPage.ids().getLast());

    assertThat(readAllIds())
        .as("nothing left the journal: every page 0 id is still readable, alongside the new one")
        .containsAll(firstPage.ids())
        .contains(appendedId);
  }

  @Test
  void snapshotIdPinsTheTraversalWhileTheJournalGrows() throws Exception {
    var firstPage = readPage(0);
    var unboundedTotalBefore = firstPage.totalElements();
    // Test setup only: the client picks a boundary it has already read past. The API does not
    // report one — that is Session 3's question.
    var boundary = Collections.max(firstPage.ids());
    var boundedTotalBefore = readPage(0, boundary).totalElements();

    var appendedId = appendEvent("snapshot-boundary-probe@example.test");
    assertThat(appendedId)
        .as("the appended event lands beyond the boundary the client pinned")
        .isGreaterThan(boundary);
    assertThat(readPage(0).totalElements())
        .as("an unbounded read does see the new event")
        .isEqualTo(unboundedTotalBefore + 1);

    var traversed = new ArrayList<Long>();
    for (var page = 0; ; page++) {
      var bounded = readPage(page, boundary);
      assertThat(bounded.totalElements())
          .as("every bounded page reports the count as of the pinned boundary")
          .isEqualTo(boundedTotalBefore);
      if (bounded.ids().isEmpty()) {
        break;
      }
      traversed.addAll(bounded.ids());
    }

    assertThat(traversed).as("no event is served twice").doesNotHaveDuplicates();
    assertThat(traversed).as("the appended event stays outside the traversal").doesNotContain(appendedId);
    assertThat(traversed).as("nothing beyond the boundary leaks in").allMatch(id -> id <= boundary);
    assertThat(traversed)
        .as("every event inside the boundary is reached, so the traversal has no gaps")
        .hasSize((int) boundedTotalBefore);
  }

  @Test
  void reportedSnapshotIdKeepsAdjacentPagesDisjointAcrossAnAppend() throws Exception {
    var firstPage = readPage(0);
    var boundary = firstPage.snapshotId();
    assertThat(boundary)
        .as("the response reports the boundary it read at, so the client never sources one itself")
        .isNotNull();
    assertThat(boundary)
        .as("the reported boundary covers everything page 0 served")
        .isGreaterThanOrEqualTo(Collections.max(firstPage.ids()));

    var appendedId = appendEvent("reported-boundary-probe@example.test");
    assertThat(appendedId)
        .as("the append lands beyond the boundary page 0 reported")
        .isGreaterThan(boundary);

    var secondPage = readPage(1, boundary);

    assertThat(secondPage.ids()).as("page 1 of the pinned traversal is not empty").isNotEmpty();
    assertThat(secondPage.totalElements())
        .as("the pinned boundary holds the count still while the journal grows")
        .isEqualTo(firstPage.totalElements());
    assertThat(secondPage.ids())
        .as("no identifier from page 0 comes back on page 1, and the new event stays out")
        .doesNotContainAnyElementsOf(firstPage.ids())
        .doesNotContain(appendedId);
    assertThat(secondPage.snapshotId())
        .as("the boundary the client pinned is echoed back unchanged")
        .isEqualTo(boundary);
  }

  @Test
  void reportedSnapshotIdIsTheBoundaryOfTheFilteredSet() throws Exception {
    var actor = "filtered-boundary-probe@example.test";
    var recordedAt = OffsetDateTime.of(2026, 2, 10, 8, 0, 0, 0, ZoneOffset.UTC);
    insertRow(actor, recordedAt);
    var newestForActor = insertRow(actor, recordedAt.plusMinutes(1));
    var newestInJournal = appendEvent("filtered-boundary-noise@example.test");
    assertThat(newestInJournal)
        .as("the journal has moved past the filtered set")
        .isGreaterThan(newestForActor);

    var filtered = readPage(get("/api/v1/audit-events").param("actor", actor));

    assertThat(filtered.snapshotId())
        .as("the boundary describes the set the client traverses, not the whole journal")
        .isEqualTo(newestForActor);
    assertThat(filtered.totalElements()).isEqualTo(2);
  }

  @Test
  void anEmptyResultReportsNoBoundary() throws Exception {
    mockMvc
        .perform(get("/api/v1/audit-events").param("actor", "no-such-actor@example.test"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0))
        .andExpect(jsonPath("$.content").isEmpty())
        .andExpect(jsonPath("$.snapshotId").isEmpty());
  }

  @Test
  void equalRecordedAtIsOrderedByIdDescending() {
    var actor = "tie-break-probe@example.test";
    var older = OffsetDateTime.of(2026, 1, 5, 10, 0, 0, 0, ZoneOffset.UTC);
    var newer = OffsetDateTime.of(2026, 1, 5, 11, 0, 0, 0, ZoneOffset.UTC);

    // Interleaved so that insertion order, id order and the expected order all differ.
    var firstOlder = insertRow(actor, older);
    var firstNewer = insertRow(actor, newer);
    var secondOlder = insertRow(actor, older);
    var secondNewer = insertRow(actor, newer);

    assertThat(idsForActor(actor))
        .as("recordedAt descending first, then id descending within each identical timestamp")
        .containsExactly(secondNewer, firstNewer, secondOlder, firstOlder);
  }

  private List<Long> idsForActor(String actor) {
    try {
      return readPage(
              get("/api/v1/audit-events")
                  .param("actor", actor)
                  .param("size", String.valueOf(FULL_SCAN_SIZE)))
          .ids();
    } catch (Exception e) {
      throw new IllegalStateException("failed to read events for actor " + actor, e);
    }
  }

  private Long insertRow(String actor, OffsetDateTime recordedAt) {
    return jdbcTemplate.queryForObject(
        """
        insert into audit_events (recorded_at, actor, action, outcome)
        values (?, ?, 'LOGIN', 'ALLOWED')
        returning id
        """,
        Long.class,
        recordedAt,
        actor);
  }

  private PageSnapshot readPage(int page) throws Exception {
    return readPage(page, null);
  }

  private PageSnapshot readPage(int page, Long snapshotId) throws Exception {
    var request =
        get("/api/v1/audit-events")
            .param("page", String.valueOf(page))
            .param("size", String.valueOf(PAGE_SIZE));
    if (snapshotId != null) {
      request = request.param("snapshotId", String.valueOf(snapshotId));
    }
    return readPage(request);
  }

  private List<Long> readAllIds() throws Exception {
    return readPage(
            get("/api/v1/audit-events")
                .param("page", "0")
                .param("size", String.valueOf(FULL_SCAN_SIZE)))
        .ids();
  }

  private PageSnapshot readPage(MockHttpServletRequestBuilder request) throws Exception {
    var body =
        mockMvc
            .perform(request)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<Number> ids = JsonPath.read(body, "$.content[*].id");
    return new PageSnapshot(
        ids.stream().map(Number::longValue).toList(),
        ((Number) JsonPath.read(body, "$.totalElements")).longValue(),
        reportedSnapshotId(body));
  }

  /**
   * A missing field and a {@code null} field both read as "no boundary reported", so a response
   * that says nothing about the boundary fails as an assertion instead of an exception.
   */
  private Long reportedSnapshotId(String body) {
    try {
      Number reported = JsonPath.read(body, "$.snapshotId");
      return reported == null ? null : reported.longValue();
    } catch (PathNotFoundException e) {
      return null;
    }
  }

  private long appendEvent(String actor) throws Exception {
    var body =
        mockMvc
            .perform(
                post("/api/v1/audit-events")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """
                        {
                          "actor": "%s",
                          "action": "LOGIN",
                          "resourceType": "session",
                          "resourceId": "s-window-shift",
                          "outcome": "ALLOWED",
                          "reason": "appended between page requests"
                        }
                        """
                            .formatted(actor)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private record PageSnapshot(List<Long> ids, long totalElements, Long snapshotId) {}
}
