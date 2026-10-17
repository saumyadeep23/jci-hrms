# P7 Post Master Implementation Specification

**Status:** Draft for Establishment / HR / IT approval  
**Scope:** GAP-02; BRD PM-001 to PM-014, AC-02 and G1  
**Purpose:** Complete the Post Master capability by extending the existing Post Master and Post Incumbency implementation. This specification does not introduce a second position model or an employee-level `post_id`.

## 1. Outcome

P7 shall make `post_master` the authoritative, effective-dated catalogue of sanctioned seats and `post_incumbency` the authoritative history of who held each seat. It shall preserve the existing employee, transfer, leave, attendance, APAR and release behaviours, while adding only the approved data, controls and integration contracts needed to meet the P7 requirements.

The final implementation must establish these business outcomes:

1. Every sanctioned seat has an approved, stable post code and an auditable sanction lifecycle.
2. A person's current posting is derived from an active incumbency, rather than duplicated on `employees`.
3. Vacancy and sanctioned-strength reporting are derived from the authoritative seat and incumbency data.
4. Occupancy, temporary charge and reporting hierarchy follow one consistent set of rules.
5. Recruitment, transfer/joining, payroll and approval workflows use explicit, tested post contracts.

## 2. Existing implementation to retain and extend

| Existing component | Current business behaviour | P7 treatment |
|---|---|---|
| `PostMaster` / `post_master` | A sanctioned seat with code, title, department, designation, RO, DPC, three reporting-post links, active flag, budget flag and vacancy status. | Retain as the sole seat master; add approved sanction/effective-dating facts here or in a versioned child table. |
| `PostIncumbency` / `post_incumbency` | A temporal employee-to-seat ledger with start/end date, order reference and assignment type. | Retain as the only employee-post mapping. Do not add `employees.post_id`. |
| `PostMasterService` and `/api/v1/posts` | HR Admin CRUD, search, vacant/available picker, status changes, history and soft deletion. | Extend with approved workflow, validation and reporting rules. |
| `PostIncumbencyService` | Creates/ends an incumbency; prevents replacing a substantive holder without evidence of their release. | Retain the release safeguard; centralise all substantive and temporary assignments through it. |
| Employee onboarding and post-assignment flow | A regular employee is placed in a vacant budgeted seat; employee organisation fields are synchronized from that seat. | Retain; make the occupancy update transactionally consistent. |
| Joining report flow | Resolves a destination seat only if department + designation + RO identifies exactly one seat; otherwise leaves the movement intact and records no guessed posting. | Retain the no-guess principle; replace tuple matching with an explicit destination post where the approved movement contract allows it. |
| Employee release flow | Ends the active substantive incumbency and releases the seat. | Retain and test as the standard vacancy-producing lifecycle event. |
| Supervisor resolution | Uses an active substantive post and walks `operational_reporting_post_id`; active HOD role is a first shortcut. | Retain; validate hierarchy changes against approval-routing impact. |

## 3. Canonical data model

### 3.1 Post identity and attached master data

`post_code` identifies a sanctioned seat, not a designation and not an employee. A post is currently linked to:

| Data | Existing relationship | P7 rule |
|---|---|---|
| Department | Mandatory `department_id` | Mandatory for every active post. |
| Designation | Mandatory `designation_id` | Mandatory for every active post. |
| Regional Office | Optional `ro_id` | Required or optional only according to the approved location taxonomy. |
| DPC | Optional `dpc_id` | Must be consistent with its RO when both are provided. |
| Operational reporting post | Optional self-reference | Drives ordinary supervisor routing. Cycles are forbidden. |
| Administrative reporting post | Optional self-reference | Reserved for approved administrative routing. Cycles are forbidden. |
| Accepting-authority post | Optional self-reference | Used only by approved acceptance/routing use cases. Cycles are forbidden. |
| Vacancy state | `VACANT`, `OCCUPIED`, `FROZEN`, `ABOLISHED` | Derived/controlled state; it must never conflict with active incumbency and lifecycle status. |
| Budget status | `is_budgeted` | New substantive appointment is disallowed if unbudgeted. |

The current master does **not** make pay scale, employment category, recruitment source, cadre policy, sanction order, effective date, abolition order, functional role, or incumbent part of the post-code identity. P7 must add one only where the business owner approves its source, lifecycle and history rule.

### 3.2 Employee mapping

The authoritative relation is:

```text
Employee --< PostIncumbency >-- Post Master
```

An incumbency records `employee_id`, `post_id`, assignment type, start/end date, order reference and active state. The primary assignment type is `SUBSTANTIVE`; `ADDITIONAL_CHARGE`, `ACTING`, and `LOOK_AFTER` are temporary arrangements. A post can have one active substantive holder and may have temporary holders as permitted by policy. Employee department, designation, RO and DPC are synchronized operational attributes, not a replacement for the incumbency ledger.

### 3.3 Functional positions and downstream workflow use

#### Functional positions and functional roles

A functional position is **not** currently a sanctioned Post Master seat. The existing Functional and Statutory Role Management subsystem assigns a time-bound, non-sanctioned functional role to an employee who may already hold a substantive post. Examples include HOD, CISO, CPIO, FAA, BOT Secretary, Hindi Officer, Vigilance Officer and Zonal Manager. An assignment may carry an office, department or zone jurisdiction where the particular role needs one.

This separation is intentional:

```text
Sanctioned seat: PostMaster <- PostIncumbency -> Employee
Functional authority: FunctionalRoleMaster <- EmployeeFunctionalRoleAssignment -> Employee
```

Functional-role assignment must not create, occupy, vacate, rename or alter a sanctioned post. Conversely, a change in substantive incumbent does not automatically transfer a functional role. P7 shall preserve the two models and introduce a sanctioned-post-to-functional-role mapping only for an expressly approved authority use case. Such a mapping identifies the seat that carries an authority; the employee is resolved from the effective incumbent at run time.

#### APAR

APAR has two existing post-related mechanisms:

- `EmployeeApar` persists the appraisee and the named reporting, reviewing and accepting officers, with the lifecycle `DRAFT → SUBMITTED_BY_EMPLOYEE → REPORTED → REVIEWED → ACCEPTED → DISCLOSED → [REPRESENTATION_SUBMITTED] → FINALIZED`.
- The APAR routing matrix derives a candidate chain from the appraisee's active incumbency: operational reporting post for the reporting officer, administrative reporting post for the reviewing officer, and accepting-authority post for the accepting officer. It resolves each officer from the active incumbent of that post.

The matrix is a routing/read model; the `EmployeeApar` initiation service currently accepts officer IDs explicitly. P7 must not assume that a hierarchy change rewrites an already initiated APAR. An APAR cycle/instance needs an approved snapshot rule: normally retain the officers and post references effective at initiation, while later hierarchy changes affect only future routing or an explicitly authorised reassignment workflow. The existing legacy APAR generator also refers to assignment labels `REGULAR`/`OFFICIATING`, which do not match the current Post Incumbency enum; P7 must align this before relying on it for dual-charge APAR generation.

#### Leave sanction and routing

Leave eligibility is separate from sanction routing. The current Leave Sanction Authority Resolver determines a route as of the leave business date by:

1. resolving exactly one active substantive sanctioned post for the applicant;
2. deriving the applicant's controlling RO/HO or DPC posting, department and designation scale/level from that post;
3. selecting one effective, highest-priority leave rule;
4. resolving the competent functional authority either through an active functional-role holder (for example HOD or CVO) or an effective functional-role-to-sanctioned-post mapping; and
5. building the operational reporting-post chain to the sanctioning authority, then storing route steps as a snapshot.

The resolver fails closed when the applicant has no or multiple substantive posts, location/master data is incomplete, rules conflict, a reporting chain is missing/cyclic, or the required authority/incumbent is ambiguous. It prefers a substantive incumbent at an authority post and falls back to an additional-charge incumbent only where the rule permits it. A saved route snapshot is not silently recalculated after subsequent hierarchy, post or functional-role changes.

#### Transfer and promotion

Transfers and promotions are initiated as movement orders and employee movement records. A movement records originating/destination office, DPC, department, designation, pay details and effective information; promotion or transfer-cum-promotion can create a promotion pay fixation for a regular employee.

On approved joining, the current flow derives a destination post only when destination Department + Designation + Regional Office matches exactly one `PostMaster`. It then closes the employee's active incumbency, creates a new substantive incumbency at the destination and synchronizes employee department, designation, RO and DPC. If the match is zero or many posts, joining, service-book and payroll lifecycle work completes but post mapping is skipped and logged for manual reconciliation. The movement record itself currently carries no `postId`.

P7 shall add an explicit effective destination `postId` to transfer, promotion and transfer-cum-promotion contracts. It shall validate vacancy, budget, freeze/hold state, effective date and relief of the source seat before joining approval; create the new incumbency atomically; and retain the movement order and pay-fixation history. A promotion changes designation/pay according to its movement order, but it must not be treated as a post change until the approved destination seat is explicit and effective.

## 4. P7 delivery requirements

### 4.1 Post-code and sanction governance (PM-001 to PM-003)

Before build, Establishment shall approve the code grammar, issuer, reuse policy, migration treatment and examples for HO, RO and DPC posts. P7 shall then:

- validate codes against the approved grammar and retain uniqueness among non-deleted posts;
- capture sanction authority, sanction order/reference, sanctioned date, effective-from date, source document reference and sanctioned strength context;
- make a post version effective-dated when any sanctioned fact changes, preserving the historical version that prior incumbencies and documents refer to;
- prohibit silent reassignment of a code to a materially different sanctioned seat.

The design decision is required: either version `post_master` itself or add a `post_sanction_versions` child table. The selected option must support an as-of-date answer without rewriting past incumbency history.

### 4.2 Status, vacancy and conflict controls (PM-004, PM-006 to PM-009)

P7 shall define one lifecycle state machine and enforce it in the service layer and database:

```text
Sanctioned vacant -> Occupied -> Vacant
       |                |
       +-> Frozen <----+
       +-> Abolished (only when no active incumbent)
```

- `FROZEN`, `ABOLISHED`, or unbudgeted posts cannot receive a new incumbency.
- A substantive appointment must be atomic: validate the destination, close/reject the prior substantive appointment as policy requires, create the new row and recalculate seat occupancy in one transaction.
- Replacement of a substantive occupant must keep the existing released-movement safeguard. A new appointment must not silently evict a person with no recorded release.
- Additional charge, acting and look-after appointments shall use the existing ledger and must not displace the substantive occupant.
- P7 must enforce the approved rule for an employee holding more than one substantive seat. The recommended default is at most one active substantive incumbency per employee, while permitting separately approved temporary charges.

**Required remediation:** the existing database trigger checks `assignment_type = 'REGULAR'`, but the valid application types use `SUBSTANTIVE` as the primary assignment. P7 must align the trigger/constraints and the Java services around the approved primary-assignment term, or deliberately remove the trigger and make a single transactional service/database procedure authoritative. The two mechanisms must not disagree.

### 4.3 Hierarchy and authority controls (PM-010)

Keep the three existing hierarchy fields separate. The operational hierarchy is currently consumed for supervisor resolution; administrative and accepting hierarchies must not be given new workflow meaning without written ownership.

P7 shall provide an impact preview for a hierarchy change: affected descendants, current incumbents, and active approval/routing configurations. It shall reject direct and indirect cycles for each hierarchy and preserve the prior hierarchy version for audit.

The impact preview shall distinguish: (a) future leave-route resolution, (b) future APAR-matrix resolution, (c) already snapshotted leave routes, and (d) already initiated APAR instances. It must not retrospectively alter a saved leave-route snapshot or APAR officer assignment without the separately approved reassignment/correction workflow.

### 4.4 Reorganisation, audit and maker/checker (PM-011 to PM-013)

Establishment must approve the change authority and effective-date policy. P7 shall then provide:

- a reorganisation action that supersedes, splits, merges, relocates or abolishes posts without rewriting historical incumbencies;
- a post-specific maker/checker workflow for create, sanction amendment, freeze, unfreeze, abolish, hierarchy change and correction;
- audit records containing actor, action, before/after values, effective date, approval identity, order/reference and reason;
- a correction process that is append-only or produces an explicit correction version; direct destructive editing of historical sanctioned facts is prohibited.

The existing generic audit listener is useful baseline evidence, but it is not by itself approval workflow, sanction evidence, or complete historical versioning.

### 4.5 Cross-engine contracts (PM-014)

| Consumer / producer | P7 contract |
|---|---|
| Recruitment/onboarding | Supply an explicit vacant, budgeted, effective-dated `postId`; onboarding creates the substantive incumbency only after appointment approval. |
| Transfer and joining | Add explicit effective destination `postId` to transfer, joining, promotion and transfer-cum-promotion contracts. Until then, retain current exact-one tuple resolution and log zero/multiple matches as reconciliation exceptions. |
| Payroll | Consume the employee's effective substantive incumbency and its attached organisational masters as of the payroll date; never infer a post from an employee's free-standing department/designation fields. |
| Functional positions | Keep functional roles as a separate, time-bound employee assignment. Use an approved role-to-sanctioned-post mapping only to resolve the incumbent of an authority seat; do not conflate a functional role with occupancy. |
| Leave and attendance | Resolve the applicant's post and hierarchy as of the business date; retain the resulting route as an immutable snapshot. Retain functional-role overrides as a separate authority model and fail closed on missing or ambiguous routing facts. |
| APAR | Use hierarchy-derived candidates for future routing, but retain the officers and post references approved at APAR initiation. Align legacy APAR assignment labels with the canonical incumbency types before enabling automatic dual-charge APAR generation. |
| e-Service Book | Emit/read a post appointment, release, transfer and charge event with post code, title, location, effective date and order reference. Do not duplicate the incumbency ledger. |
| ePF/documents | Store authoritative sanction/appointment documents through the approved document ownership and retention contract; post master retains references, not a duplicate document store. |
| Notifications | Define event names, payload, retry/idempotency, recipient rule and whether notifications occur on request, approval or effective date. |

## 5. Delivery sequence

1. Obtain the decisions in section 6 and publish the approved code/lifecycle matrix.
2. Reconcile existing posts and active incumbencies; report duplicate substantive holdings, stale vacancy states, invalid hierarchy links and ambiguous movement destinations before enabling new constraints.
3. Implement the versioned sanction model, maker/checker workflow and corrected occupancy controls in forward migrations only.
4. Route onboarding, employee post change, movement/joining and release through the same assignment/release contract.
5. Deliver sanctioned-strength, vacancy, occupancy, hierarchy and reconciliation reports.
6. Add consumer contracts and end-to-end tests before enabling the workflow in UAT.

## 6. Decisions required before implementation

| Decision owner | Required decision |
|---|---|
| Establishment / HR | Post-code grammar, sanctioning authority, sanctioned-strength dimensions, effective-dating policy, reuse policy and treatment of legacy posts. |
| Establishment / HR | Definitions of substantive, temporary charge, acting and look-after; whether one employee may hold more than one substantive seat; approval and relief rules. |
| Establishment / HR | Freeze, abolition, reorganisation and correction policy, including how existing incumbents are handled. |
| HR / IT / workflow owner | Maker/checker roles, separation-of-duty rule, emergency correction route and audit retention. |
| Recruitment, transfer, payroll, ALMS, e-Service Book and ePF owners | Payload, authoritative source, effective-date semantics, retry/idempotency and reconciliation owner for each integration. |

## 7. Acceptance evidence

P7 is complete only when the following are demonstrated against a clean database and reconciled migrated data:

- valid post-code creation and rejection of an invalid/duplicate code;
- sanctioned/version history is queryable as of a business date;
- vacancy state agrees with active substantive incumbency for every active post;
- blocked appointment to frozen, abolished or unbudgeted post;
- prevented unrelieved replacement of a substantive incumbent;
- permitted and auditable temporary charge without vacating a substantive seat;
- employee assignment, release and transfer/joining create the expected effective incumbency history;
- no ambiguous movement tuple is silently mapped to a post;
- hierarchy cycle rejection and approval-routing impact preview;
- maker/checker, sanction document reference and audit evidence for each governed change;
- sanctioned-strength/vacancy/reconciliation reports; and
- contract tests for recruitment, movement, payroll, leave/APAR, e-Service Book and document integration.

## 8. Explicit non-goals

This specification does not independently approve a coding scheme, sanctioning policy, organisation restructuring policy, maker/checker authority, or downstream system contract. Those are business decisions required to configure and implement P7; this document prevents their absence from being hidden by a parallel or inferred data model.

## 9. Traceability summary

| Requirement | P7 specification section |
|---|---|
| PM-001 to PM-003 | 4.1 |
| PM-004 | 4.2 |
| PM-005 | 4.1, 4.5 and 7 |
| PM-006 to PM-009 | 3.2 and 4.2 |
| PM-010 | 4.3 |
| PM-011 to PM-013 | 4.4 |
| PM-014 | 4.5 |
| AC-02 / G1 | 7 |

## 10. POST-02 implementation — Post identity and maker-checker creation workflow

**Status:** Implemented (2026-09-27). Flyway migration V140.

### 10.1 What was built

POST-02 covers two use cases from section 4.1 (sanction governance) and 4.4 (maker/checker):

1. **CREATE_POST** — a maker (HR_ADMIN_PERS) proposes a new sanctioned seat; a checker (HR_ADMIN) approves it; on approval the permanent identifiers are allocated and the post is activated.
2. **IDENTITY_CHANGE** — a maker proposes effective-dated changes to an existing post's attributes (title, department, designation, RO, DPC, budget, grade); approval may generate a new `business_post_code` if the code-generating segments change; `post_number` is never altered.

### 10.2 Database objects (V140)

**Section 1 of V140 — idempotent POST-01 guard** (all `ADD COLUMN IF NOT EXISTS` / `CREATE TABLE IF NOT EXISTS`):

| Object | Purpose |
|---|---|
| `post_master.post_number VARCHAR(10)` | Permanent 10-digit immutable operational identifier, allocated from `post_number_seq` on CREATE_POST approval. |
| `post_master.business_post_code VARCHAR(50)` | Searchable composite code `{unit}-{dept.code}-{grade}-{seq:04d}` (e.g. `HO-FIN-E3-0001`). May change on IDENTITY_CHANGE when code-generating segments change; the superseded code is retained in `post_code_history`. |
| `post_master.legacy_post_code VARCHAR(50)` | Manually set; preserved for backward lookup. Never generated by this workflow. |
| `post_master.unit_segment VARCHAR(20)` | Derived from `ro_master.ro_code`; defaults to `HO` when no RO is provided. |
| `post_master.grade_segment VARCHAR(20)` | Validated against `grade_scale_master.scale_code` at submission time. |
| `post_code_history` | Immutable ledger of BUSINESS and LEGACY codes; one row per issued code per post; `is_current=true` for the active code. Codes are never reused. |
| `post_master_version` | Effective-dated JSON snapshot of each approved state of a post. `effective_to` is closed when a new version is approved. |
| `post_audit_event` | Append-only event log: actor, action type, request reference, before/after JSON state, remarks. |

**Section 2 of V140 — POST-02 new objects:**

| Object | Purpose |
|---|---|
| `post_number_seq` | PostgreSQL sequence starting at 1000000001; used by `nextval()` inside the approval transaction. |
| `post_code_sequence_counters` | Per-prefix row (`HO-FIN-E3`) with an incrementing counter; pessimistic-locked during approval to prevent duplicate codes under concurrent approval. |
| `post_creation_requests` | Maker-checker request table. Request type `CREATE_POST` or `IDENTITY_CHANGE`; status `PENDING_APPROVAL`, `APPROVED`, `REJECTED`, `WITHDRAWN`; `@Version` column for optimistic-lock check at approval time. |

### 10.3 Business code format

```
{unit_segment}-{department.code}-{grade_segment}-{seq:04d}

Examples:
  HO-FIN-E3-0001   (Head Office, Finance dept, E3 grade, first post in this prefix)
  RO-MUM-CS-0003   (Mumbai RO, Computer Science dept, CS grade, third post)
```

Segments are not free text:
- **unit_segment** — derived from `ro_master.ro_code`; `HO` when RO is absent.
- **department.code** — from `departments.code`.
- **grade_segment** — validated against `grade_scale_master.scale_code`.

Once issued, a code is never reused. `post_code_history` retains the full lineage.

### 10.4 Maker-checker flow

```
Maker (HR_ADMIN_PERS)
  POST /api/v1/post-requests        → 201 PENDING_APPROVAL
                                      temporary request_number assigned (PCRQ-{year}-{seq:06d})
                                      no post_number or business_post_code consumed

Checker (HR_ADMIN)
  POST /api/v1/post-requests/{id}/approve
    → for CREATE_POST: allocates post_number, allocates business_post_code,
        inserts PostMaster (active), PostCodeHistory (BUSINESS, current=true),
        PostMasterVersion (v1), PostAuditEvent (CREATE_POST_APPROVED)
    → for IDENTITY_CHANGE: updates post attributes, optionally reallocates
        business_post_code (if unit/dept/grade changed), closes prior code
        history row, closes prior version, inserts new version and audit event
  POST /api/v1/post-requests/{id}/reject → REJECTED (no identifiers allocated)

Maker (HR_ADMIN_PERS)
  POST /api/v1/post-requests/{id}/withdraw → WITHDRAWN (own request only)
```

**Self-approval prevention:** `submittedBy` stores the JWT subject (username) at submission. On approval, the approver's JWT subject is compared; identical subjects throw `BusinessRuleViolationException`.

**Concurrency safety:**
- `post_number`: allocated from `post_number_seq` via `SELECT nextval(...)` — inherently safe.
- `business_post_code`: the counter row is locked with `SELECT FOR UPDATE` (pessimistic write lock) before incrementing. If the row does not yet exist it is created inside the same lock scope via `saveAndFlush`.
- `PostCreationRequest.version` (`@Version`) is compared against `PostApprovalRequestDto.expectedVersion` before approval; mismatch throws `ConcurrencyConflictException`.

### 10.5 API endpoints

| Method | Path | Role | Description |
|---|---|---|---|
| `POST` | `/api/v1/post-requests` | `HR_ADMIN_PERS` | Submit CREATE_POST or IDENTITY_CHANGE request |
| `GET` | `/api/v1/post-requests` | `HR_ADMIN` | List/search requests (filterable by status, type, submitter, request number) |
| `GET` | `/api/v1/post-requests/{id}` | `HR_ADMIN`, `HR_ADMIN_PERS` | Get a single request |
| `POST` | `/api/v1/post-requests/{id}/approve` | `HR_ADMIN` | Approve (triggers full allocation side-effects) |
| `POST` | `/api/v1/post-requests/{id}/reject` | `HR_ADMIN` | Reject (no side-effects) |
| `POST` | `/api/v1/post-requests/{id}/withdraw` | `HR_ADMIN_PERS` | Withdraw own pending request |
| `GET` | `/api/v1/posts/by-number` | `HR_ADMIN` | Lookup by permanent `post_number` |
| `GET` | `/api/v1/posts/by-business-code` | `HR_ADMIN` | Lookup by `business_post_code` |
| `GET` | `/api/v1/posts/by-legacy-code` | `HR_ADMIN` | Lookup by `legacy_post_code` |

### 10.6 Deliberate assumptions (POST-01 schema was manually applied)

The POST-01 migration was applied directly to the production database and was not tracked as a Flyway file. The exact column names were not available from a migration file. The following assumptions were made and encoded in V140 (Section 1) using `IF NOT EXISTS` guards so that test databases (Testcontainers, clean Flyway apply) also work:

| Assumption | Rationale |
|---|---|
| `post_master` column names are `post_number`, `business_post_code`, `legacy_post_code`, `unit_segment`, `grade_segment` | Standard snake_case of the Java field names; consistent with all other columns in this table. |
| `post_code_history.code_type` values are `'BUSINESS'` and `'LEGACY'` (uppercase strings, not an enum) | Matches the check constraint in the V140 DDL and the application code; avoids a Postgres enum type that would require extra migration steps on change. |
| `post_code_history` has a partial unique index on `(post_id) WHERE code_type = 'BUSINESS' AND is_current = true` | Enforces the "at most one current BUSINESS code per post" invariant at the database level. |

If the actual POST-01 column names differ, update the entity field `@Column(name=...)` annotations and the V140 `IF NOT EXISTS` guards. The application will detect mismatches at startup via Hibernate `ddl-auto: validate`.

