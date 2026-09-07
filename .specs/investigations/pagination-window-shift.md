# Pagination window shift

## Symptom and boundary

An auditor paging through `GET /api/v1/audit-events` reports seeing the same event twice
in one traversal. The report is easy to misread as data loss, so the first thing this
investigation fixes is the boundary of the problem.

Nothing is removed from the journal. `audit_events` is append-only and the database
triggers installed by `V2__append_only_guard.sql` reject every `UPDATE` and `DELETE`.
Every event visible on page 0 is still readable after the incident.

What moves is the **offset pagination window**, not the stored rows. Pages are addressed
by `page`/`size`, which the read adapter turns into an `OFFSET`/`LIMIT` over a result set
that is recomputed on every request. An append that lands between two page requests
changes that result set, so the same offset no longer points at the same row.

## Control scenario

Traverse two adjacent pages with no concurrent write:

1. `GET /api/v1/audit-events?page=0&size=3`
2. `GET /api/v1/audit-events?page=1&size=3`

`totalElements` is identical in both responses and the two pages share no identifier.
Offset pagination is well-behaved as long as the underlying result set is stable.

## Incident reproduction

Repeat the traversal with a single append in the middle:

1. `GET /api/v1/audit-events?page=0&size=3`
2. `POST /api/v1/audit-events` — one valid event
3. `GET /api/v1/audit-events?page=1&size=3`

`totalElements` grows by one, and the last identifier of page 0 reappears as the first
identifier of page 1. The auditor sees one event twice and skips nothing — the window
slid down by exactly one row.

## Executable evidence

`src/test/java/com/example/auditlog/query/PaginationWindowShiftIT.java` runs every scenario
through the public HTTP API against a real PostgreSQL container.

Characterizing the reported behaviour — both pass against unmodified production code,
because they describe what the service does today:

- `controlTraversalWithoutConcurrentAppendHasNoOverlap`
- `appendBetweenPageRequestsShiftsTheOffsetWindow`

Pinning the fix — both fail without it, and pass with it:

- `snapshotIdPinsTheTraversalWhileTheJournalGrows` — traverses every page with one
  `snapshotId`, and asserts that the bounded `totalElements` never moves, that no
  identifier repeats, that the event appended mid-traversal never appears, and that the
  number of events reached equals the bounded count, so nothing inside the boundary is
  skipped. It also asserts that an unbounded read *does* see the new event, which is what
  separates a pinned traversal from a frozen journal.
- `equalRecordedAtIsOrderedByIdDescending` — writes four rows through `JdbcTemplate` under
  a dedicated actor, two pairs sharing a `recordedAt`, interleaved so that insertion order,
  identifier order and the expected order all differ. Against `recordedAt DESC` alone the
  order within a pair is undefined and the assertion fails; with `recordedAt DESC, id DESC`
  it is exact.

The tests read identifiers and counts out of the responses rather than asserting on seeded
literals, and they assert positively that every identifier from page 0 is still retrievable
after an append. Result: `./gradlew test` is green, 24 tests, 0 skipped.

What this evidence does *not* establish: that a client can obtain a correct `snapshotId`.
The tests choose the boundary themselves, as test setup — see the handoff below.

## Confirmed mechanism

The read path sorts by `recorded_at DESC` and pages with `OFFSET`/`LIMIT`. Appended
events carry `recordedAt = now`, which is newer than everything already stored, so a new
row is inserted at the head of the ordering. Every subsequent row shifts one position
down. The request for `page=1` still asks for `OFFSET 3`, but offset 3 now holds the row
that was at offset 2 when page 0 was served.

The duplicate is the visible symptom of a moving window over a growing result set. It is
not a persistence defect, and it is not caused by the append path writing through the
query path.

## Adjacent risk

Sorting by `recorded_at` alone has a second, independent weakness: the column is not
unique. Two events recorded in the same instant have no defined relative order, so
PostgreSQL may return them in either order between two requests — and an offset boundary
that falls between such rows can duplicate or skip an event even with no concurrent
write at all. The seed data hides this because every seeded `recorded_at` is distinct.

## Owner decision

Session 2 scope: let the client pin the traversal to a fixed upper bound.

- `GET /api/v1/audit-events` accepts an optional `snapshotId`.
- When present, the query is restricted to `id <= snapshotId`, and `totalElements` is
  computed over that same restriction.
- Sorting becomes `recordedAt DESC, id DESC`, which is total because `id` is unique.
  This closes the adjacent risk above independently of `snapshotId`.
- Absent `snapshotId`, filtering behaviour is unchanged.

`id` is a monotonically increasing bigint drawn from `audit_events_id_seq`, so bounding
by `id` is equivalent to bounding by insertion order — which is exactly the boundary that
offset pagination needs and `recorded_at` cannot provide.

The append-only invariant is untouched: this change adds one read-side predicate and one
sort key, and the query path stays read-only.

## Deliberate handoff to Session 3

This change makes a bounded traversal *possible*, not *automatic*.

The API still does not tell a client which boundary it is reading at. A client that wants
a stable traversal has to source a `snapshotId` on its own and repeat it on every page,
and a first request sent without `snapshotId` is bounded by nothing. How the client
learns the effective boundary — and what the API should return so it does not have to
guess — is out of scope here and is handed to Session 3.

## Session 3 outcome

Closed. Every response now reports the boundary it was read at as `snapshotId`: the value the
client pinned, or — when it pinned none — the greatest `id` matching the same filters, resolved
and applied by the read side. A client pins a traversal by repeating the `snapshotId` it received
on page 0. `reportedSnapshotIdKeepsAdjacentPagesDisjointAcrossAnAppend` in
`PaginationWindowShiftIT` is the same incident scenario as above, driven by the reported boundary
instead of one the test chose for itself.
