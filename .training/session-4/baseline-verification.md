# Baseline verification

What was checked on `session-4/start`, with what command, and what actually came back.

Verified revision: `028d9bbb0d07ca4194486f0a8a96ec06ebb77c14` (the implementation commit).
Base it is compared against: `e5ca211dfa0c30f676691b121dd3b802bb53b057`.
Documentation commits added afterwards touch no code.

Environment of these runs: Temurin 21.0.5+11, Gradle wrapper 8.14.4, Docker server 28.3.0,
macOS. Date: 2026-09-07.

## Run summary

| Run | Revision | Command | Result |
| --- | --- | --- | --- |
| Baseline, before any change | `e5ca211` | `./gradlew test` | BUILD SUCCESSFUL in 51s — **24 tests, 0 failures, 0 skipped** |
| After implementation + tests | `028d9bb` | `./gradlew test` | BUILD SUCCESSFUL in 38s — **34 tests, 0 failures, 0 skipped** |
| Sensitivity: injected defect | `028d9bb` + 1 mutation | `./gradlew test` | BUILD FAILED — **6 of 34 failed**, as intended |

Counts are parsed from `build/test-results/test/TEST-*.xml`. `BUILD SUCCESSFUL` on its own,
`NO-SOURCE`, or a run with zero executed tests is not accepted as evidence. Logs:
[`evidence/`](evidence/).

All 24 baseline tests still pass; the 10 added tests are 6 integration and 4 application-level.

## Requirement by requirement

Every command below is run from the repository root.

| # | Requirement | Implemented in | Verification command | Result | Verdict |
| --- | --- | --- | --- | --- | --- |
| 1 | A request without `snapshotId` fixes S once and applies it to its own result | `QueryAuditEventService#resolveSnapshotId` | `./gradlew test --tests 'com.example.auditlog.query.SnapshotBoundaryContractIT.firstRequestWithoutSnapshotIdReportsTheBoundaryItRead'` | boundary equals the newest fixture id; content ordered and bounded by it | PASS |
| 2 | The response returns `snapshotId=S` next to `content`, `page`, `size`, `totalElements` | `api/query/AuditEventPageResponse` | same as 1 | `$.snapshotId` present and correct; other fields unchanged | PASS |
| 3 | A supplied `snapshotId` is used and returned verbatim, `0` included, never recomputed | `QueryAuditEventService#resolveSnapshotId` | `./gradlew test --tests 'com.example.auditlog.query.SnapshotBoundaryContractIT.anExplicitZeroBoundaryIsUsedAndReportedUnchanged' --tests 'com.example.auditlog.application.query.QueryAuditEventServiceTest'` | `S=0` echoed with an empty result; the journal is not consulted when a boundary was supplied | PASS |
| 4 | `content` and `totalElements` share filters and the `id <= S` restriction | `JpaAuditEventReadRepositoryAdapter#specificationFor` | `./gradlew test --tests 'com.example.auditlog.query.SnapshotBoundaryContractIT'` | filtered count and filtered content agree on every page | PASS |
| 5 | Later pages at the same S continue the traversal; content advances, S and `totalElements` hold | `AuditEventPage` + adapter | `./gradlew test --tests 'com.example.auditlog.query.SnapshotBoundaryContractIT.repeatingTheReportedBoundaryExcludesAnEventAppendedMidTraversal'` | 3 fixture events served once each; the event appended after the first GET is excluded; count stable | PASS |
| 6 | Order `recordedAt DESC, id DESC` preserved | adapter `Sort` (unchanged from base) | `./gradlew test --tests 'com.example.auditlog.query.PaginationWindowShiftIT.equalRecordedAtIsOrderedByIdDescending'` | exact order for two pairs sharing a timestamp | PASS |
| 7 | Existing parameters, filters, combinations and validation preserved | no change to filter code | `./gradlew test --tests 'com.example.auditlog.api.QueryAuditEventFilterIT' --tests 'com.example.auditlog.api.QueryAuditEventIT' --tests 'com.example.auditlog.query.QueryCharacterizationIT'` | 11 pre-existing tests pass unchanged | PASS |
| 8 | Absent `snapshotId` → S is the journal-wide maximum id, taken before user filters | `AuditEventReadRepository#maxId` → `findMaxId()` | `./gradlew test --tests 'com.example.auditlog.query.SnapshotBoundaryContractIT.theBoundaryIsGlobalAndNotNarrowedByTheActorFilter'` | with an `actor` filter, S equals the id of a non-matching newer event | PASS |
| 9 | Empty journal → `S=0`; explicit `S=0` → empty result | `EMPTY_JOURNAL_SNAPSHOT_ID` | `./gradlew test --tests 'com.example.auditlog.application.query.QueryAuditEventServiceTest.anEmptyJournalResolvesTheBoundaryToZero'` | resolved boundary is `0` and the search runs with `0` | PASS |
| 10 | Non-empty journal, filter matches nothing → empty content, `totalElements=0`, global S | adapter | `./gradlew test --tests 'com.example.auditlog.query.SnapshotBoundaryContractIT.anEmptyResultAndAnEmptyPageStillReportTheBoundary'` | empty content and count with the global boundary; an empty page echoes its S | PASS |
| 11 | Architectural boundaries hold; the query path stays read-only | package layout | `./gradlew test --tests 'com.example.auditlog.arch.QueryPathReadOnlyRuleTest'` | 2 ArchUnit rules pass | PASS |
| 12 | No change to dependencies, Java/Gradle, CI, migrations, schema, triggers, write path | — | `git diff --stat e5ca211..028d9bb` | only query API, query use case, domain, read port, read adapter and tests | PASS |

Requirement 9's empty-journal half is checked at the application layer on purpose: the
integration database is always seeded by `V3__seed_demo_events.sql`, so an integration test
cannot reach a genuinely empty journal. The other half — an explicit `S=0` — *is* checked
end to end.

## Are the tests actually load-bearing?

A green suite proves nothing unless it can go red. One deliberate mutation was applied to a
throwaway copy: `resolveSnapshotId` was changed to ignore a client-supplied `snapshotId` and
recompute the boundary on every request. 6 of 34 tests failed, across both new test classes
and the pre-existing `PaginationWindowShiftIT`. The mutated copy was deleted and never
reached this branch. See `evidence/03-hw3-suite-sensitivity-must-fail.txt`.

## Limits of this verification

- These results come from **one machine, one run each**, on macOS with Docker Desktop.
  Nothing here says anything about CI or about another operating system.
- Everything is single-threaded and sequential. Nothing was tested under real concurrent
  load, and nothing here proves anything about overlapping transactions. The verified claim
  is only the narrow one: a record created after a GET has completed gets an id above that
  GET's boundary.
- Duplicate-free, gap-free traversal is checked on fixtures of a handful of events, not at
  scale, and not for query performance. `maxId()` adds one `select max(id)` per request that
  arrives without a `snapshotId`; that cost was not measured.
- Negative `snapshotId` values are neither validated nor tested; behaviour is whatever
  `id <= S` gives. This matches the base, which did not validate them either.
- **No human acceptance is recorded here.** Nobody has signed this off. Whether this branch
  is used in the session is the facilitator's call.

## Your own run is UNKNOWN until you make it

A log in `evidence/` is somebody else's run on somebody else's machine. It is not yours.
Until you have run the suite and read your own output, record your result as UNKNOWN rather
than as PASS.
