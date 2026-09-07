# Change: report the snapshot boundary from the query API

Status: implemented and verified on `session-4/start`.
Base: `e5ca211dfa0c30f676691b121dd3b802bb53b057`.
Implementation: `028d9bbb0d07ca4194486f0a8a96ec06ebb77c14`.

This card records the change that was accepted for homework 3 and already made. It is the
contract the code implements today. It is not an assignment.

## Behaviour we change

Before this change `snapshotId` was input-only. A client could pin a traversal to
`id <= snapshotId`, but nothing told it which boundary to pin to, so a first request sent
without `snapshotId` was bounded by nothing and the client had to invent a boundary.

After this change the query resolves exactly one boundary S per request and reports it:

- A request without `snapshotId` determines S once and serves its own page at S — S is not
  something the client discovers only on the next request.
- The response carries `snapshotId=S`, so the client can repeat S on the following pages.
- A request that carries `snapshotId` uses that value unchanged.

## Behaviour we keep

- `actor`, `from`, `to`, `action`, `outcome`, `page`, `size` keep their meaning, their
  defaults (`page=0`, `size=50`, capped at `200`) and their combinations.
- A blank `actor` is still dropped, so `?actor=` still behaves like no filter.
- Invalid `action`/`outcome` still return `400` naming the offending parameter.
- Order stays `recordedAt DESC, id DESC` — total, because `id` is unique.
- `content`, `page`, `size` and `totalElements` keep their names, types and meaning.
- The journal stays append-only; the query path stays read-only.

## Input and output of the new contract

Request: unchanged. `snapshotId` remains an optional `long` query parameter.

Response: the previous body plus one field.

```json
{
  "content": [],
  "page": 0,
  "size": 50,
  "totalElements": 0,
  "snapshotId": 0
}
```

How S is determined:

| Request | S |
| --- | --- |
| `snapshotId` absent, journal non-empty | highest `id` in the whole journal, taken **before** user filters |
| `snapshotId` absent, journal empty | `0` |
| `snapshotId` present (including `0`) | exactly the value supplied |

Given S, `content` and `totalElements` are both computed over the same filters **and** the
same `id <= S` restriction. Repeating the same filters, the same `size` and the same S on
the following pages continues the same traversal: `content` advances while S and
`totalElements` stay put.

S is global on purpose. It is the maximum id of the journal, not of the filtered result, so
two traversals started at the same moment under different filters share one boundary. A
filter that matches nothing still returns the global S with `content: []` and
`totalElements: 0`.

**Origin of these three fallback decisions** — the global-maximum rule, `S=0` for an empty
journal, and the empty-filtered-result rule: *a fallback-example rule set when preparing
session 4.* They are not a decision taken by the homework-3 cohort and not an outcome of the
homework-3 discussion. If a separately confirmed owner decision contradicts them, that
decision wins and this card must be corrected.

## What is not in this change

- No `snapshotToken`, no opaque cursor, no keyset pagination.
- No new parameter, no renamed or removed field, no change to filter semantics.
- No change to dependencies, Java or Gradle versions, CI, migrations, the schema, the
  triggers, the write path or access policy.
- No neighbouring refactor.

## What S is and is not

S is an **upper bound on identifiers**. `id` comes from a monotonically increasing sequence,
so bounding by `id` is bounding by insertion order — exactly the boundary offset pagination
needs and `recorded_at` cannot give.

S is **not** a copy of the database, **not** an MVCC snapshot, and **not** a guarantee about
arbitrary overlapping concurrent transactions. The verified boundary is narrower and precise:
*a record created after the first GET has completed gets an id greater than S, so it does not
enter that traversal.*

The gap is concrete, and worth stating rather than glossing over. An id is drawn from
`audit_events_id_seq` inside the appending transaction, but the row only becomes visible when
that transaction commits. So an append that takes id 100 and has not yet committed, while a
later append commits id 101, leaves a reader that sees S=101 serving a page without row 100 —
and row 100 becomes visible on a later page of the same traversal. That is a narrow race
window, not the general case the change addresses, and nothing here claims to close it.
Closing it would need a different mechanism (a commit-ordered boundary or a real transaction
snapshot) and is out of scope.

S must never be derived from the last row of a page, nor from an event's position in the
sort order. It is fixed by the first request of a traversal and repeated verbatim afterwards.
An empty page returned for a supplied S still reports that same S.

## Executable checks

`src/test/java/com/example/auditlog/query/SnapshotBoundaryContractIT.java` — HTTP layer
through MockMvc against PostgreSQL in Testcontainers:

- `firstRequestWithoutSnapshotIdReportsTheBoundaryItRead`
- `repeatingTheReportedBoundaryExcludesAnEventAppendedMidTraversal`
- `theBoundaryHoldsWhenTheActorFilterAlsoMatchesTheAppendedEvent`
- `theBoundaryIsGlobalAndNotNarrowedByTheActorFilter`
- `anEmptyResultAndAnEmptyPageStillReportTheBoundary`
- `anExplicitZeroBoundaryIsUsedAndReportedUnchanged`

`src/test/java/com/example/auditlog/application/query/QueryAuditEventServiceTest.java` —
application layer, for the case an integration test cannot reach because the database is
seeded:

- `anEmptyJournalResolvesTheBoundaryToZero`
- `anAbsentBoundaryIsTakenFromTheHighestIdentifierInTheJournal`
- `anExplicitBoundaryIsUsedAsGivenAndNeverRecomputed`
- `anExplicitZeroBoundaryIsNotTreatedAsAMissingParameter`

Still guarding the earlier contract, unchanged in substance:

- `src/test/java/com/example/auditlog/query/PaginationWindowShiftIT.java` — a client-supplied
  `snapshotId` still works, and `recordedAt DESC, id DESC` still holds for equal timestamps.
- `QueryAuditEventIT`, `QueryAuditEventFilterIT`, `QueryCharacterizationIT` — filters,
  combinations and validation.
- `arch/QueryPathReadOnlyRuleTest` — the query path stays off the write path.

Results and the commands that produced them: `.training/session-4/baseline-verification.md`.

## When the agent must stop

Stop and ask instead of proceeding if any of these is true:

- Delivering the contract seems to require touching migrations, the schema, the append-only
  triggers, the write path, dependencies, the Java or Gradle version, or CI.
- An existing test has to be deleted or weakened to go green.
- The fallback decisions above collide with a separately confirmed owner decision.
- S looks derivable only from a page's last row or from an event's position in the sort
  order — that is not the contract, and code that does it is wrong even when tests pass.
- A change would rename or remove `content`, `page`, `size` or `totalElements`, or alter
  what an existing filter means.
- `.specs/api/query-api.md` and this card disagree and it is unclear which is authoritative.
