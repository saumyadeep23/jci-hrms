# Release 5 — Post-to-Sanctioned-Group Assignment

Release 5 is delivered by the unreleased V156 migration.  It does not alter
V153–V155 or any operational database history.

## Rules

- A new post or identity-change request carries either one active sanctioned
  scale group or an explicit unmapped reason (`LEGACY_PENDING`,
  `TEMPORARY_UNALLOCATED`, or `EXEMPT_CADRE`) and a justification.
- An approved group must match the proposed department/RO/DPC scope and allow
  the proposed designation and grade-scale combination.
- Assignments are closed, inclusive business-date intervals.  A reassignment
  ends the previous interval on the preceding date.  PostgreSQL prevents
  overlapping intervals for the same post.
- Assignment occurs only inside approval of the existing post-request
  maker-checker workflow.  There is no direct assignment API or permission.
- Existing posts are not guessed or mass-mapped.  They remain visibly
  unmapped until a maker submits an approved identity-change/reconciliation
  request with a group or an explicit reason.

## Capacity diagnostics

Capacity is evaluated for a supplied business date.  The sanctioned count is
read from the V154 approved as-of timeline; active, occupied and vacant seats
are read from the effective post-to-group interval on the same date.  Historic
leave, payroll, APAR and routing data are not changed.

## Deployment

V156 requires separate approval.  A V155 application deployment must not
enable V156 schema validation or V156-dependent features.  Before deploying
V156, run a backup, Flyway validation, migration, Hibernate validation and
the focused Post Management integration tests.
