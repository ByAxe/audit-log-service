package com.example.auditlog.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.auditlog.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Characterizes offset pagination while the journal is being appended to.
 *
 * <p>Every assertion is derived from identifiers and counts read out of the responses, so the
 * scenarios do not depend on the seeded row set or on which test class ran first. The class appends
 * events, so it releases its context afterwards the same way {@code AppendAuditEventIT} does.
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

  private PageSnapshot readPage(int page) throws Exception {
    return readPage(
        get("/api/v1/audit-events")
            .param("page", String.valueOf(page))
            .param("size", String.valueOf(PAGE_SIZE)));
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
        ((Number) JsonPath.read(body, "$.totalElements")).longValue());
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

  private record PageSnapshot(List<Long> ids, long totalElements) {}
}
