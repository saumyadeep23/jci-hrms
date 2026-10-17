# POST-08: Post-Based Authority Foundation

Status: implemented in the working tree 2026-09-29/30. Migration `V147__post_08_authority_foundation.sql`
is **not applied to the operational `jcihrms` database** — this stays gated behind the same release
approval as V146 (see `docs/pims/EMPLOYEE_PERSONAL_DETAILS_V146.md`). Verification here was done entirely
against per-suite Testcontainers PostgreSQL instances; the `jcihrms` container was never connected to,
migrated, or modified by this work.

## What this is

A generic, effective-dated mechanism for configuring which **sanctioned post** carries a given
organisational authority, for five authority types:

| Type | Scope | Notes |
|---|---|---|
| `HEAD_OF_ORGANISATION` | none (organisation-wide) | exactly one effective configured post |
| `DIRECTOR` | department | one post may cover several departments (one config row per department) |
| `HOD` | department | multiple eligible posts per department, ranked by `hodPrecedence` (lower = senior, evaluated first) |
| `REGIONAL_MANAGER` | regional office | one effective configured post per region |
| `DPC_MANAGER` | DPC | one effective configured post per DPC |

Authority configuration **never stores an employee id**. The holder is always derived, read-only, from
`post_incumbency` as of a business date, via `PostAuthorityResolver` — never from Functional Role
assignments. The existing Liaison Officer mechanism (`LeaveAuthorityPostAssignment` + Functional Role)
is untouched and not consulted by the new resolver.

## Data model

- `post_authority_configuration_requests` — maker-checker workflow row. `request_type` (`CREATE` /
  `DEASSIGN`) shares one table for configuring a new authority post and for end-dating an existing one.
  Lifecycle: `DRAFT → SUBMITTED → APPROVED / REJECTED / RETURNED`, `RETURNED → SUBMITTED` (revise and
  resubmit), `DRAFT/SUBMITTED/RETURNED → WITHDRAWN`.
- `post_authority_configuration` — the landed, effective-dated row, created inside a CREATE request's
  approval transaction. A DEASSIGN request's approval only sets `effective_to` on the target row — it is
  never deleted, so history is always available (`configurations/history/{postId}`).
- DB `CHECK` constraints enforce that only the scope column(s) valid for a row's `authority_type` are
  populated (`ck_authority_config_scope` / `ck_authority_req_scope`), and partial unique indexes enforce
  at most one open-ended configuration per relevant scope key (per authority type; per
  department+precedence for HOD).
- Permissions: `POST_AUTHORITY_VIEW` / `POST_AUTHORITY_SUBMIT` / `POST_AUTHORITY_APPROVE`, granted with
  the same HR_ADMIN_PERS (maker) / HR_ADMIN (checker) / AUDITOR+DIRECTOR+CMD (view) pattern as
  `POST_ROSTER_*` (V144).

## Resolver

`PostAuthorityResolver.resolve(type, scope, businessDate)` never throws for a VACANT or AMBIGUOUS
outcome — it returns a `Resolution` with that status, so the GUI and any future caller can show
Resolved/Vacant/Ambiguous without ever silently choosing an approver. `resolveOrThrow` is the fail-closed
variant for callers that need a holder or a domain error (`PostAuthorityResolutionException`).

Per configured post: prefer exactly one active SUBSTANTIVE incumbent (by `[startDate, endDate]` covering
the business date); if none, allow exactly one active ACTING or ADDITIONAL_CHARGE incumbent (LOOK_AFTER
is never eligible); otherwise fail closed (`NO_ELIGIBLE_INCUMBENT`, `DUPLICATE_SUBSTANTIVE_INCUMBENT`, or
`AMBIGUOUS_TEMPORARY_CHARGE`).

For HOD, configured posts are walked in ascending `hodPrecedence` order: VACANT continues to the next
post; RESOLVED or AMBIGUOUS stops immediately (a broken senior post is never silently skipped past).
Authority therefore moves automatically as posts fill or empty, with no re-configuration needed.

Because resolution is purely per-scope via `post_incumbency`, one employee can validly resolve as the
authority holder for several departments/regions/DPCs simply by holding the SUBSTANTIVE incumbency of
each configured post — no special-casing is needed in the resolver or the schema.

## API / GUI

`PostAuthorityConfigurationController` under `/api/v1/authority-configuration-requests`: maker
submit/withdraw, checker approve/reject/return, list/detail, the landed-configuration register (filters:
authority type, department, regional office, DPC, post, current holder), history, and a non-mutating
`/resolve` preview. `PostAuthorityManagementPage.tsx` under Post Management uses business selectors only
(no numeric post/employee ids), conditional scope fields per authority type, and a resolution-status
badge (Resolved/Vacant/Ambiguous).

## Compatibility

No existing workflow routing (leave, APAR, attendance, DOA) was changed - only the non-mutating preview
endpoint was added. Existing Functional Role assignments (MD/Director/HoD/RM roles) remain intact but are
not consulted by `PostAuthorityResolver`.
