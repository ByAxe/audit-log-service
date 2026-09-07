# Baseline verification

What was checked on `session-4/start`, with what command, and what actually came back.

Verified revision: `028d9bbb0d07ca4194486f0a8a96ec06ebb77c14` — the implementation commit, and
the last commit on this branch that changes production code. `git diff 028d9bb -- src/main`
is empty at the branch tip.
Base it is compared against: `e5ca211dfa0c30f676691b121dd3b802bb53b057`.
Later commits add documentation and remove one test assertion (see the review section below).
The full suite was re-run after each of them, from a clean clone, with the same result.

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
| 1 | A request without `snapshotId` fixes S once and applies it to its own result | `QueryAuditEventService#resolveSnapshotId` | `./gradlew test --tests 'com.example.auditlog.query.SnapshotBoundaryContractIT.firstRequestWithoutSnapshotIdReportsTheBoundaryItRead' --tests 'com.example.auditlog.application.query.QueryAuditEventServiceTest'` | reported boundary equals the newest fixture id; the search demonstrably runs with that boundary — see the note below on why only the application layer can show this | PASS |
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

### Why requirement 1 is pinned at the application layer

For a first request, S is the journal maximum — so restricting to `id <= S` and not
restricting at all return exactly the same rows. No HTTP-level assertion can tell the two
apart in a sequential test, and an integration test that asserts `id <= S` over the content
would pass against an implementation that reports the boundary and ignores it. That half of
the contract is therefore pinned by `QueryAuditEventServiceTest`, which inspects the boundary
the search actually ran with, and structurally by the read adapter, which uses one field both
as the `id <= S` predicate and as the value it reports. An earlier draft of
`SnapshotBoundaryContractIT` carried the vacuous assertion; it was removed and replaced by a
comment saying why, rather than left in place looking like proof.

## Verification by another agent

An agent that had not seen the authoring session was given only the contract, the revision,
and the code and tests, and asked to judge each requirement independently and to try to break
the tests. It ran the suite and nine deliberate mutations of the implementation.

**Its verdict: all ten requirements HOLD.** Seven of the nine mutations were killed by the
HTTP-level integration tests, several by 4 to 13 tests at once — for example, reversing the
`id` tie-break killed 1 test, reversing `recordedAt` killed 13, computing S from the filtered
rows instead of the whole journal killed 3, and dropping `id <= S` from the count query killed
4. It also proved the empty-journal path against real PostgreSQL by rewriting the boundary
query so `max(id)` returns SQL `NULL`, and confirmed the code resolves that to `0` with no
exception.

Concerns it raised, and what was done:

| Concern | Response |
| --- | --- |
| One assertion in `SnapshotBoundaryContractIT` was vacuous — it would pass against an implementation that reported S and never applied it | Accepted. The assertion was removed and the reason documented; see the note above. |
| The boundary is not a true snapshot: a concurrent append that draws an id but commits late can still slide the window | Accepted as a real and unclosed gap. It is now spelled out in the change card and in the limits below. The change never claimed to close it. |
| `.specs/api/query-api.md` now contradicts the shipped behaviour | **Deliberate** — that document is the session-4 exercise. The reviewer was not told this. The README says so and names the change card as authoritative meanwhile. |
| `SnapshotBoundaryContractIT` references `.specs/changes/pagination-snapshot.md`, which did not exist | Correct for the revision the reviewer was given, which predates the documentation commit. The file exists at the branch tip. |
| Seed-dependent tests survive only because every writing test class carries `@DirtiesContext`, and this is undocumented and order-fragile | Accurate and pre-existing. The new test class follows the same convention and its own assertions are seed-independent. Not changed — reworking the suite's isolation is outside this change. |
| Empty `snapshotId=`, negative values and non-numeric values are untested; `page`/`size` validation is untested | Accurate and pre-existing on the base. Left alone: this change was not permitted to alter validation behaviour. |
| One extra `select max(id)` per request that arrives without a `snapshotId` | Known; unmeasured. Noted in the limits below. |

No human acceptance is recorded anywhere in this document.

## Limits of this verification

- These results come from **one machine, one run each**, on macOS with Docker Desktop.
  Nothing here says anything about CI or about another operating system.
- Everything is single-threaded and sequential. Nothing was tested under real concurrent
  load, and nothing here proves anything about overlapping transactions. The verified claim
  is only the narrow one: a record created after a GET has completed gets an id above that
  GET's boundary. The known unclosed case is concrete: an append draws its id from the
  sequence inside its transaction but becomes visible only at commit, so an append holding a
  lower id can commit after a reader has already fixed a higher S — and that row then appears
  later in the same traversal. No test simulates this, and the change does not close it.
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
