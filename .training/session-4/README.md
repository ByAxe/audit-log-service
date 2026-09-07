# Session 4 — Specification as portable context

Read this first. A few minutes is enough.

## Where you are starting from

This branch already contains a finished homework 3. If you did not complete it, you lose
nothing: the result was prepared for you, and these documents replace it.

`GET /api/v1/audit-events` now resolves one snapshot boundary S per request and returns it
as `snapshotId`, alongside the unchanged `content`, `page`, `size` and `totalElements`. A
first request without `snapshotId` fixes S and already applies it; repeating S on the
following pages continues the same traversal while the journal keeps growing underneath it.

The three documents that replace the homework:

| Document | What it gives you |
| --- | --- |
| [`.specs/changes/pagination-snapshot.md`](../../.specs/changes/pagination-snapshot.md) | The accepted contract: what changed, what was kept, the boundary rule, what is out of scope, the checks, and when an agent must stop |
| [`homework-3-reference.md`](homework-3-reference.md) | The handover: revisions, decisions, changed files, links to the tests |
| [`baseline-verification.md`](baseline-verification.md) | Requirement-by-requirement checks, commands, actual results and the limits of them |

Raw logs sit in [`evidence/`](evidence/). The implementation is
`028d9bbb0d07ca4194486f0a8a96ec06ebb77c14`.

## `.specs/api/query-api.md` is deliberately out of date

The API contract document still describes the old response, the one without `snapshotId`.
That is on purpose and it is part of your exercise — you update it once you have verified
and accepted the behaviour.

**Until then, the authoritative contract is
[`.specs/changes/pagination-snapshot.md`](../../.specs/changes/pagination-snapshot.md), not
`query-api.md`.** The working code is correct and matches the card; only the document
lags.

## Start your own branch

```bash
git fetch origin && git switch -c session-4/<your-name> origin/session-4/start
```

Check you are where you think you are. Record the SHA your branch starts at, confirm the
homework-3 implementation is in your history, and confirm nothing is already modified:

```bash
git rev-parse HEAD && git merge-base --is-ancestor 028d9bbb0d07ca4194486f0a8a96ec06ebb77c14 HEAD && echo "homework-3 implementation present" && git status --short
```

The first line is your starting point — write it down, you will quote it later. `git status`
must print nothing.

## Check your environment

```bash
java -version && ./gradlew --version && docker info --format 'docker {{.ServerVersion}}'
```

You need Java 21 and a running Docker daemon — the integration tests start PostgreSQL 16 in
Testcontainers. If Docker is not running, nothing below will work.

Run one of the base tests:

```bash
./gradlew test --tests 'com.example.auditlog.query.SnapshotBoundaryContractIT.repeatingTheReportedBoundaryExcludesAnEventAppendedMidTraversal'
```

Then the whole suite — expect 34 tests, 0 failures, 0 skipped:

```bash
./gradlew test
```

Read the count out of the report, not off the `BUILD SUCCESSFUL` line — a green build that
ran nothing is not a pass. The HTML report is at `build/reports/tests/test/index.html`, and
the raw counts are in `build/test-results/test/TEST-*.xml`:

```bash
grep -ho 'tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' build/test-results/test/TEST-*.xml
```

**If you have not run the tests yourself, your result is UNKNOWN.** A log someone handed you
is their run, not yours. Do not write PASS on the strength of this repository's evidence
files.

## What you do in this session

1. **Assemble a package** from the sources above — the change card, the implementation, the
   tests, the verification — into a context another agent can act on without you.
2. **Check that package** against the code as it actually is. Anything you cannot support
   from the repository does not belong in it.
3. **Hand the task to a fresh agent**, giving it only that package: no explanation from you,
   no session history. What survives that handover is the real specification.
4. **Add the missing test.** One combined regression test does not exist yet:
   - three starting events for `actor=A` sharing one `recordedAt`;
   - one event for `actor=B` that the filter must exclude;
   - a first `GET` with `actor=A`, `page=0`, `size=1` and no `snapshotId`;
   - a new `actor=A` event created after that GET completes, with an id above S;
   - the remaining pages read with the same `actor=A`, the same `size=1`, and that S;
   - assert every original A id is returned exactly once, ordered `recordedAt DESC, id DESC`;
   - assert B and the new A event are absent, `totalElements` holds, and every response
     returns the same S.

   **Read the nearest existing test first.**
   `SnapshotBoundaryContractIT.theBoundaryHoldsWhenTheActorFilterAlsoMatchesTheAppendedEvent`
   already covers the filter, `size=1`, the first GET without `snapshotId`, the append after
   it, and the remaining pages at the reported S. It differs in one element: its three A
   events carry *distinct* `recordedAt` values, so `recordedAt DESC` alone fixes their order
   and the `id DESC` tie-break never has to do anything. Your version gives the three A events
   **one shared `recordedAt`**, which is the only arrangement where the tie-break, the filter,
   the boundary and a concurrent append are all load-bearing in the same traversal. The
   tie-break itself is tested alone by
   `PaginationWindowShiftIT.equalRecordedAtIsOrderedByIdDescending`, on a single unpaginated
   request with no boundary and no append.

   So this is a one-element gap, not a blank page — say so when you describe it, and do not
   claim the filtered-and-bounded traversal is untested.

   The behaviour the test describes **already works** — you are pinning working behaviour, so
   it may well pass the first time you run it. That is the expected outcome, not a sign you
   wrote it wrong. Do not change working code to make a new test fail.

Where the specification turns out to be thinner than you thought, that is the finding — not
a detour.
