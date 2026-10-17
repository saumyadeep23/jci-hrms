# Post Establishment: Sanctioned Scale Group Foundation — Release 4

**Status:** Implemented 2026-10-01  
**Migrations:** V153 (`V153__post_r4_sanctioned_scale_groups.sql`), V154 (`V154__sanctioned_strength_as_of_history_and_return.sql`)  
**API prefix:** `/api/v1/post-management/sanctioned-strength`  
**Permissions:** `POST_ESTABLISHMENT_VIEW`, `POST_ESTABLISHMENT_SUBMIT`, `POST_ESTABLISHMENT_APPROVE`

---

## 1. What this is

Release 4 introduces the **Sanctioned Scale Group** concept to Post Management.
A sanctioned scale group is an HR-policy record that captures the organisation's
**approved (sanctioned) seat count** for a given cadre/scope, spanning one or more grade scales.

| Concept | Description |
|---|---|
| **Sanctioned number** | The approved capacity: how many posts of this cadre/scope are authorised |
| **Cadre scope** | BOARD, EXECUTIVE, or STAFF (the existing `Cadre` enum) |
| **Organisation scope** | At most one of: department, regional office, DPC — or org-wide (all null) |
| **Grade scale membership** | One or more `GradeScaleMaster` rows that belong to the group |
| **Allowed combinations** | Permitted (designation, grade scale) pairs for posts in this group |

> **Important — Release 4 constraint:** Individual `PostMaster` seats are **not** linked to a
> sanctioned group in this release. That mapping is the first task of Release 5. As a result,
> **no authoritative vacancy count is available**. The UI shows "Mapping: pending R5" next to
> every sanctioned number.

---

## 2. Maker-checker workflow

Release 4 uses the same four-action maker-checker shape as POST-08:

| Action | Request type | Maker permission | Checker permission |
|---|---|---|---|
| Create a new group | `CREATE_GROUP` | POST_ESTABLISHMENT_SUBMIT | POST_ESTABLISHMENT_APPROVE |
| Amend group fields | `AMEND_GROUP` | POST_ESTABLISHMENT_SUBMIT | POST_ESTABLISHMENT_APPROVE |
| Activate an inactive group | `ACTIVATE_GROUP` | POST_ESTABLISHMENT_SUBMIT | POST_ESTABLISHMENT_APPROVE |
| Deactivate an active group | `DEACTIVATE_GROUP` | POST_ESTABLISHMENT_SUBMIT | POST_ESTABLISHMENT_APPROVE |

Rules enforced in service logic:
- Self-approval is blocked (submitter ≠ reviewer).
- Only one active (SUBMITTED) request per target group at a time.
- GROUP codes must be unique across the organisation; once approved, the code is immutable.
- Sanctioned number must be ≥ 0.
- At most one scope dimension (department, RO, or DPC) may be set; org-wide groups have all null.
- Combination grade scale must be a member of the group's grade scale set.

### Returned requests

A checker may return a submitted request with mandatory correction remarks.  The maker may
resubmit the same request number; rejection remains terminal and requires a fresh request.
Returned requests do not alter approved group data.

### As-of sanctioned count

V154 records an immutable approved-count interval when a CREATE_GROUP or AMEND_GROUP request
is approved.  Each later effective date closes the preceding interval, so an as-of read can
answer the sanctioned count applicable on a given date without deriving historic state from
mutable current group fields.  The functional business identity remains **Cadre enum +
Department scope + Group code**; the BOARD/EXECUTIVE/STAFF enum is unchanged.

---

## 3. Data model

### 3.1 `sanctioned_scale_groups` — approved state

| Column | Notes |
|---|---|
| `group_code` | Business key; unique; immutable after approval |
| `cadre` | BOARD / EXECUTIVE / STAFF |
| `department_id`, `ro_id`, `dpc_id` | At most one non-null (scope exclusivity CHECK) |
| `sanctioned_number` | Approved capacity ≥ 0 |
| `effective_from` | Date the sanction takes effect |
| `source_reference` | Order/circular/government sanction reference |
| `status` | ACTIVE / INACTIVE |
| `version` | Optimistic lock |

### 3.2 `sanctioned_scale_group_grade_scales`

One row per (group, grade scale) membership pair. `UNIQUE(group_id, grade_scale_id)`.

### 3.3 `sanctioned_scale_group_allowed_combinations`

One row per permitted (group, designation, grade scale) combination.
`UNIQUE(group_id, designation_id, grade_scale_id)`.

### 3.4 `sanctioned_scale_group_requests` — maker-checker

All workflow rows. Approved requests are the durable audit trail.

### 3.5 `sanctioned_scale_group_request_grade_scales` and `_request_combinations`

Proposed grade-scale memberships and allowed combinations for a pending request.

---

## 4. REST API

| Method | Path | Permission | Description |
|---|---|---|---|
| GET | `/groups` | POST_ESTABLISHMENT_VIEW | List/search approved groups (paginated) |
| GET | `/groups/{id}` | POST_ESTABLISHMENT_VIEW | Get one group with grade scales + combinations |
| GET | `/requests` | POST_ESTABLISHMENT_VIEW | List/search requests (paginated) |
| GET | `/requests/{id}` | POST_ESTABLISHMENT_VIEW | Get one request |
| POST | `/requests` | POST_ESTABLISHMENT_SUBMIT | Submit a new request (any type) |
| POST | `/requests/{id}/approve` | POST_ESTABLISHMENT_APPROVE | Approve (blocks self-approval) |
| POST | `/requests/{id}/reject` | POST_ESTABLISHMENT_APPROVE | Reject |
| POST | `/requests/{id}/withdraw` | POST_ESTABLISHMENT_SUBMIT | Withdraw (submitter only) |

---

## 5. RBAC grants (V153)

| Role | Permissions |
|---|---|
| HR_ADMIN_PERS | VIEW + SUBMIT |
| HR_ADMIN | VIEW + APPROVE |
| AUDITOR | VIEW |
| DIRECTOR | VIEW |
| CMD | VIEW |

HR_ADMIN_EST and HR_MAKER_EST do **not** receive POST_ESTABLISHMENT_* — this workflow sits in
Post Management, not the establishment-side scope (same decision as POST_ROSTER_* and POST_AUTHORITY_*).

---

## 6. Frontend

A new **Sanctioned Strength** page at `/pims/post-management/sanctioned-strength`:

- **Tab 1 — Approved Groups**: table of approved groups with group code, title, cadre, sanctioned
  number, effective date, scope, grade scale badges, and status.  Each row shows
  "Mapping: pending R5" below the sanctioned number to make the no-vacancy-count constraint visible.
- **Tab 2 — Requests**: table of all workflow requests with request number, type, target group,
  proposed title, proposed number, submitter, and status badge.

Permission: any of `POST_ESTABLISHMENT_VIEW | POST_ESTABLISHMENT_SUBMIT | POST_ESTABLISHMENT_APPROVE`.

---

## 7. Test coverage

| Suite | Tests | What is verified |
|---|---|---|
| `SanctionedStrengthServiceTest` | 12 | Unit: CREATE_GROUP submit/approve, duplicate code, negative number, self-approval, scope exclusivity, reject, withdraw, not-found |
| `PostSanctionedStrengthControllerTest` | 8 | HTTP layer: permission guard (403 without), list/get groups, submit (201), approve (200), reject |
| `SanctionedStrengthIT` | 9 | Testcontainers: create→approve creates live group; grade scale membership; reject leaves no group; AMEND_GROUP updates number; DEACTIVATE_GROUP sets INACTIVE; duplicate code after approval; self-approval blocks; not-found |
| `SanctionedStrengthPage.test.tsx` | 5 | UI: empty state, group code/title/number in table, grade scale badges, mapping notice, requests tab |
| `SchemaValidationProfileIT` | 4 (updated) | Pin bumped from 151 → 153; Hibernate validate passes against fresh V153 schema |

---

## 8. Design decisions

| # | Decision |
|---|---|
| D1 | **No group_id FK on PostMaster in this release.** The mapping between individual seats and a sanctioned group belongs to Release 5. The constraint is explicit in the requirement. |
| D2 | **No authoritative vacancy count.** Without the seat-to-group mapping, any "occupied" count would be misleading. The UI surfaces "Mapping: pending R5" as a visible notice rather than showing 0 vacancies. |
| D3 | **Approved requests serve as audit trail.** No separate version-snapshot table was added. The `sanctioned_scale_group_requests` table (plus its grade-scale and combination sub-tables) records every approved change with timestamp, submitter, and reviewer. |
| D4 | **Cadre uses the existing `Cadre` enum (BOARD / EXECUTIVE / STAFF).** No new Cadre entity is needed — `GradeScaleMaster` already carries this enum, and the sanctioned group scopes naturally to the same three cadres. |
| D5 | **Combination grade scale must be in the group's grade scale set.** Enforced at submit time in service logic to prevent orphaned combinations. |
| D6 | **Scope exclusivity enforced in service and as a DB CHECK.** At most one of (department, RO, DPC) may be populated. Org-wide groups have all three null. |

---

## 9. Deployment checklist

> **Operational `jcihrms` requires separate, explicit sign-off before any deployment.**

- [ ] Back up operational `jcihrms` before applying V153
- [ ] Apply V153 with `flyway migrate` (all 6 tables + permissions + role grants)
- [ ] Verify `flyway_schema_history` shows V153 as success
- [ ] Deploy updated backend JAR
- [ ] Deploy updated frontend build
- [ ] Smoke test: open Sanctioned Strength page → verify empty state visible
- [ ] Smoke test: submit a CREATE_GROUP request as HR_ADMIN_PERS → verify SUBMITTED in requests tab
- [ ] Smoke test: approve as HR_ADMIN → verify group appears in Approved Groups tab

> The two ALB and NAT gateway items noted in `infra/README.md` are still deferred; no infra changes
> are required for this release.
