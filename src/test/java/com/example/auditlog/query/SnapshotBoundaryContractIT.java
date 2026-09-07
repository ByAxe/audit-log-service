package com.example.auditlog.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.auditlog.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
 * Pins the snapshot boundary the query API reports: a first request determines one boundary, serves
 * its own page at that boundary, and hands it back so the client can repeat it for the rest of the
 * traversal.
 *
 * <p>Every expectation is derived from the fixture this class inserts, never from the response under
 * test and never from the demo seed, so the assertions do not depend on which test class ran first.
 * The class writes to the journal, so it releases its context afterwards the way {@code
 * PaginationWindowShiftIT} does.
 *
 * <p>See {@code .specs/changes/pagination-snapshot.md}.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SnapshotBoundaryContractIT {

  /** A traversal of this fixture needs a handful of requests; the cap keeps a defect from hanging. */
  private static final int MAX_PAGE_REQUESTS = 20;

  private static final OffsetDateTime FIRST_AT =
      OffsetDateTime.of(2026, 2, 10, 8, 0, 0, 0, ZoneOffset.UTC);

  @Autowired private MockMvc mockMvc;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void firstRequestWithoutSnapshotIdReportsTheBoundaryItRead() throws Exception {
    var actor = "boundary-reported@example.test";
    var oldest = insertEvent(actor, FIRST_AT);
    var middle = insertEvent(actor, FIRST_AT.plusMinutes(1));
    var newest = insertEvent(actor, FIRST_AT.plusMinutes(2));

    var response = read(request(actor, null, null, null));

    assertThat(response.snapshotId())
        .as("the boundary is the newest identifier in the journal at the time of the request")
        .isEqualTo(newest);
    assertThat(response.ids())
        .as("recordedAt descending, then id descending")
        .containsExactly(newest, middle, oldest);
    assertThat(response.totalElements()).isEqualTo(3);
    // This one scenario cannot show that the boundary was *applied*, and no assertion added
    // here would fix that: on a first request with no writer running concurrently, S is the
    // journal maximum, so `id <= S` and no restriction at all select the same rows. An
    // `id <= S` assertion over this content would pass against an implementation that reports
    // S and ignores it.
    //
    // Other scenarios in this class do settle it over HTTP, because there S is below the
    // maximum: anExplicitZeroBoundaryIsUsedAndReportedUnchanged, and the two traversals that
    // append past the boundary. For this particular request the guarantee comes from
    // QueryAuditEventServiceTest, which reads the boundary the search actually ran with, and
    // structurally from the read adapter, which uses one field both as the `id <= S` predicate
    // and as the value it reports.
  }

  @Test
  void repeatingTheReportedBoundaryExcludesAnEventAppendedMidTraversal() throws Exception {
    var actor = "boundary-traversal@example.test";
    // Inserted newest-recordedAt first, so identifiers ascend while the contract order descends.
    var expectedOrder =
        List.of(
            insertEvent(actor, FIRST_AT.plusMinutes(2)),
            insertEvent(actor, FIRST_AT.plusMinutes(1)),
            insertEvent(actor, FIRST_AT));

    var firstPage = read(request(actor, 0, 1, null));
    var boundary = firstPage.snapshotId();

    var appended = appendEvent(actor);
    assertThat(appended)
        .as("the event appended after the first GET completed lands beyond the boundary")
        .isGreaterThan(boundary);

    var traversed = traverse(actor, boundary, firstPage);

    assertThat(traversed)
        .as("every event inside the boundary is served exactly once, in the contract order")
        .containsExactlyElementsOf(expectedOrder);
    assertThat(traversed).as("the event appended mid-traversal stays out").doesNotContain(appended);
    assertThat(read(request(actor, 0, 50, null)).totalElements())
        .as("a new traversal does see the appended event, so the journal itself kept growing")
        .isEqualTo(firstPage.totalElements() + 1);
  }

  /**
   * The filtered traversal end to end: a first {@code GET actor=A, page=0, size=1} with no
   * {@code snapshotId} reports S; an event for the same actor is appended after that response is
   * served; the remaining pages are read with the same {@code actor} and that same S. Note that
   * {@code request(...)} sends both {@code actor} and {@code snapshotId}, and {@code traverse(...)}
   * checks S and {@code totalElements} on every page — grepping for {@code param("actor"} will not
   * show either.
   */
  @Test
  void theBoundaryHoldsWhenTheActorFilterAlsoMatchesTheAppendedEvent() throws Exception {
    var actor = "boundary-filtered@example.test";
    var other = "boundary-filtered-other@example.test";
    // Inserted newest-recordedAt first, so identifiers ascend while the contract order descends.
    var expectedOrder =
        List.of(
            insertEvent(actor, FIRST_AT.plusMinutes(2)),
            insertEvent(actor, FIRST_AT.plusMinutes(1)),
            insertEvent(actor, FIRST_AT));
    insertEvent(other, FIRST_AT.plusMinutes(3));

    var firstPage = read(request(actor, 0, 1, null));
    var boundary = firstPage.snapshotId();
    assertThat(firstPage.totalElements())
        .as("the filter is applied alongside the boundary")
        .isEqualTo(expectedOrder.size());

    var appended = appendEvent(actor);
    assertThat(appended).isGreaterThan(boundary);

    var traversed = traverse(actor, boundary, firstPage);

    assertThat(traversed)
        .as("the filtered traversal is complete and free of duplicates")
        .containsExactlyElementsOf(expectedOrder);
    assertThat(traversed)
        .as("the appended event matches the actor filter and is still excluded by the boundary")
        .doesNotContain(appended);
  }

  @Test
  void theBoundaryIsGlobalAndNotNarrowedByTheActorFilter() throws Exception {
    var actor = "boundary-global@example.test";
    var other = "boundary-global-other@example.test";
    var newestMatching = insertEvent(actor, FIRST_AT.plusMinutes(1));
    var nonMatchingWithHigherId = insertEvent(other, FIRST_AT.plusMinutes(2));

    var response = read(request(actor, null, null, null));

    assertThat(response.snapshotId())
        .as("the boundary is taken over the whole journal, before the actor filter narrows it")
        .isEqualTo(nonMatchingWithHigherId)
        .isGreaterThan(newestMatching);
    assertThat(response.ids())
        .as("the filter still decides the content")
        .containsExactly(newestMatching);
  }

  @Test
  void anEmptyResultAndAnEmptyPageStillReportTheBoundary() throws Exception {
    var actor = "boundary-empty@example.test";
    var present = insertEvent(actor, FIRST_AT);
    var newestInJournal = insertEvent("boundary-empty-other@example.test", FIRST_AT.plusMinutes(1));

    var noMatches = read(request("boundary-empty-absent@example.test", null, null, null));
    assertThat(noMatches.ids()).isEmpty();
    assertThat(noMatches.totalElements()).isZero();
    assertThat(noMatches.snapshotId())
        .as("a filter that matches nothing still reports the global boundary")
        .isEqualTo(newestInJournal);

    var firstPage = read(request(actor, 0, 1, null));
    assertThat(firstPage.ids()).containsExactly(present);

    var pastTheEnd = read(request(actor, 1, 1, firstPage.snapshotId()));
    assertThat(pastTheEnd.ids()).isEmpty();
    assertThat(pastTheEnd.snapshotId())
        .as("an empty page echoes the boundary it was asked for")
        .isEqualTo(firstPage.snapshotId());
    assertThat(pastTheEnd.totalElements())
        .as("an empty page reports the same count as the rest of the traversal")
        .isEqualTo(firstPage.totalElements());
  }

  @Test
  void anExplicitZeroBoundaryIsUsedAndReportedUnchanged() throws Exception {
    insertEvent("boundary-zero@example.test", FIRST_AT);

    var response = read(request(null, null, null, 0L));

    assertThat(response.snapshotId())
        .as("0 is a boundary the client chose, not a missing parameter to be recomputed")
        .isZero();
    assertThat(response.ids()).as("no identifier is at or below 0").isEmpty();
    assertThat(response.totalElements()).isZero();
  }

  /** Reads pages 1..n at the pinned boundary and returns the whole traversal, first page included. */
  private List<Long> traverse(String actor, long boundary, PageView firstPage) throws Exception {
    var traversed = new ArrayList<>(firstPage.ids());
    for (var page = 1; page < MAX_PAGE_REQUESTS; page++) {
      var next = read(request(actor, page, firstPage.size(), boundary));
      assertThat(next.snapshotId())
          .as("every page of the traversal reports the boundary it was asked for")
          .isEqualTo(boundary);
      assertThat(next.totalElements())
          .as("the count is stable across the traversal")
          .isEqualTo(firstPage.totalElements());
      if (next.ids().isEmpty()) {
        return traversed;
      }
      traversed.addAll(next.ids());
    }
    return fail(
        "traversal did not terminate within " + MAX_PAGE_REQUESTS + " page requests: " + traversed);
  }

  private MockHttpServletRequestBuilder request(
      String actor, Integer page, Integer size, Long snapshotId) {
    var request = get("/api/v1/audit-events");
    if (actor != null) {
      request = request.param("actor", actor);
    }
    if (page != null) {
      request = request.param("page", String.valueOf(page));
    }
    if (size != null) {
      request = request.param("size", String.valueOf(size));
    }
    if (snapshotId != null) {
      request = request.param("snapshotId", String.valueOf(snapshotId));
    }
    return request;
  }

  private PageView read(MockHttpServletRequestBuilder request) throws Exception {
    var body =
        mockMvc
            .perform(request)
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    List<Number> ids = JsonPath.read(body, "$.content[*].id");
    return new PageView(
        ids.stream().map(Number::longValue).toList(),
        ((Number) JsonPath.read(body, "$.totalElements")).longValue(),
        ((Number) JsonPath.read(body, "$.snapshotId")).longValue(),
        ((Number) JsonPath.read(body, "$.size")).intValue());
  }

  private long insertEvent(String actor, OffsetDateTime recordedAt) {
    return jdbcTemplate.queryForObject(
        """
        insert into audit_events (recorded_at, actor, action, resource_type, resource_id, outcome, reason)
        values (?, ?, 'LOGIN', 'session', 's-snapshot', 'ALLOWED', 'snapshot boundary fixture')
        returning id
        """,
        Long.class,
        recordedAt,
        actor);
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
                          "resourceId": "s-snapshot",
                          "outcome": "ALLOWED",
                          "reason": "appended after the first page was served"
                        }
                        """
                            .formatted(actor)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private record PageView(List<Long> ids, long totalElements, long snapshotId, int size) {}
}
