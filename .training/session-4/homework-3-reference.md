# Homework 3 — result handover

You are picking up someone else's finished work. This page is the handover: what was
decided, where it lives, and how it was checked. It replaces homework 3 for anyone who did
not complete it. It is not a homework submission, and it is not attributed to any
participant — the implementation was prepared while setting up session 4.

## Revisions

| | |
| --- | --- |
| Base (session 3 start) | `e5ca211dfa0c30f676691b121dd3b802bb53b057` |
| Implementation + tests | `028d9bbb0d07ca4194486f0a8a96ec06ebb77c14` |
| Branch | `session-4/start` |

## What was decided

`GET /api/v1/audit-events` resolves exactly one snapshot boundary S per request and returns
it as `snapshotId`, alongside the unchanged `content`, `page`, `size` and `totalElements`.

1. No `snapshotId` in the request → S is determined once and already applied to that same
   response.
2. `snapshotId` supplied → that exact value is used and returned, `0` included. It is never
   recomputed mid-traversal.
3. `content` and `totalElements` share the same filters and the same `id <= S` restriction.
4. Repeating the filters, the `size` and S on later pages continues the same traversal:
   `content` advances, S and `totalElements` do not.
5. Order remains `recordedAt DESC, id DESC`.
6. Every pre-existing parameter, filter, combination and validation behaviour is untouched.

Three fallback decisions — **set when preparing session 4, not taken by the homework-3
cohort**:

- No `snapshotId` → S is the maximum id across the whole journal, taken *before* user
  filters. So S is global: a filtered query still reports the journal-wide boundary.
- Empty journal → `S=0`. An explicit `S=0` yields an empty result, and later events never
  join that traversal.
- Non-empty journal, filter matches nothing → empty `content`, `totalElements=0`, global S.

What the boundary does **not** mean: it is not a database copy, not an MVCC snapshot, and
not a guarantee covering arbitrary concurrent transactions. The verified statement is
narrow: a record created after the first GET has completed receives an id greater than S,
so it stays out of that traversal.

Full card, including where the agent must stop: [`.specs/changes/pagination-snapshot.md`](../../.specs/changes/pagination-snapshot.md).

## Files changed by `028d9bb`

Production code — query API, query use case, domain, read port, read adapter only:

| File | Change |
| --- | --- |
| `api/query/AuditEventPageResponse.java` | response carries `snapshotId` |
| `application/query/QueryAuditEventService.java` | resolves S: supplied value, else journal maximum, else `0` |
| `domain/AuditEventPage.java` | page carries the boundary it was read at |
| `domain/AuditEventSearch.java` | `snapshotId` is a resolved `long`, no longer optional |
| `domain/AuditEventReadRepository.java` | read port gains `maxId()` |
| `persistence/JpaAuditEventRepository.java` | `findMaxId()` query |
| `persistence/query/JpaAuditEventReadRepositoryAdapter.java` | implements `maxId()`; `id <= S` now always applies |

Untouched: the append path, migrations, schema, the append-only triggers, dependencies,
Java and Gradle versions, CI, `AuditEventQueryController` (it already passed `snapshotId`
through), and `.specs/api/query-api.md` — see the README for why that last one still
describes the old response.

Tests:

| File | Change |
| --- | --- |
| `query/SnapshotBoundaryContractIT.java` | new — 6 HTTP-level checks of the contract |
| `application/query/QueryAuditEventServiceTest.java` | new — 4 checks, including the empty journal |
| `query/PaginationWindowShiftIT.java` | one comment rewritten; **no assertion changed** |

The comment in `PaginationWindowShiftIT` used to say the API reports no boundary and that
this was session 3's question. It now says the test deliberately supplies its own
`snapshotId`, and points at `SnapshotBoundaryContractIT` for the reported one. The test still
passes a client-chosen boundary, which the contract still supports, so its assertions stand.

## Checks

Results, commands and limits: [`baseline-verification.md`](baseline-verification.md).
Raw logs: [`evidence/`](evidence/).
