# Post Hierarchy: Identity Change — Release 2

**Status:** Implemented 2026-10-01  
**Migration:** None — V152 (Release 1) already covers both `CREATE_POST` and `IDENTITY_CHANGE`  
**Scope:** Hierarchy-link assignment via the Post Identity Change maker-checker workflow

---

## 1. What this is

Release 1 (V152) added three proposed hierarchy-link fields to `post_creation_requests`:

| Column | Purpose |
|---|---|
| `proposed_operational_reporting_post_id` | Operational reporting parent (FK → `post_master`) |
| `proposed_administrative_reporting_post_id` | Administrative reporting parent (optional) |
| `proposed_accepting_authority_post_id` | Accepting-authority parent (optional) |

Because `post_creation_requests` stores both `CREATE_POST` and `IDENTITY_CHANGE` requests in the same table, these fields apply to both request types with no additional migration. Release 2 completes validation, tests, and frontend UX for Identity Change specifically.

---

## 2. Business rules

### 2.1 Mandatory Operational Reporting

Every active post **must** have an operational reporting post assigned, except the effective Head of Organisation post (identified via `post_authority_configuration`, never designation text).

- For `CREATE_POST`: enforced at form submission (frontend blocks) and at approval (validator).  
- For `IDENTITY_CHANGE`: enforced at **approval time only**. The frontend allows submission without an operational reporting post so that the Head of Organisation's identity can be changed without nominating a parent.

### 2.2 Head of Organisation terminal rule

The Head of Organisation post is the hierarchy terminus. When approving an Identity Change request for the HoO post:

- All three hierarchy links (operational, administrative, accepting) **must be null**.
- Any non-null link on the HoO post throws `MasterDataValidationException` with message containing `terminus`.

The HoO is identified from `post_authority_configuration` with type `HEAD_OF_ORGANISATION` and `effective_to IS NULL`. This check runs first in `PostHierarchyLinkValidator.validateAtApproval()`.

### 2.3 Self-references

A post cannot name itself as its own operational, administrative, or accepting parent. This is checked at submit time (`PostHierarchyLinkValidator.validate()`) for `IDENTITY_CHANGE` only (CREATE_POST has no existing id).

### 2.4 Cycle detection

Direct and indirect cycles are detected independently for each hierarchy type at approval time. The validator walks the proposed parent's existing chain and throws if the subject post's id appears within 50 hops.

### 2.5 Same post across multiple links

The same target post may be used for two or all three hierarchy links simultaneously.

### 2.6 Administrative and Accepting are optional

Both `proposedAdministrativeReportingPostId` and `proposedAcceptingAuthorityPostId` may be null for any request type.

---

## 3. Approval workflow

1. **Submit** (`PostCreationRequestService.submit()`): resolves the three proposed posts by id, runs `validate()` (self-reference check for IDENTITY_CHANGE), stores the links on `post_creation_requests`. The existing post's hierarchy is **not touched**.

2. **Approve** (`PostCreationRequestService.approveIdentityChange()`):
   - Calls `validateAtApproval()`: HoO terminal rule → cycle detection → mandatory operational reporting.
   - Applies hierarchy links to the `PostMaster` row (alongside all other proposed identity fields).
   - Closes the prior `post_master_version` row and creates a new effective version.
   - Records a `post_audit_event` with before/after snapshots including all three hierarchy ids.

3. **Reject / Withdraw / Return**: the `PostMaster` hierarchy is not touched. The request reaches a terminal state without altering approved data.

---

## 4. Effective-dating and versioning

- Hierarchy changes are applied at the request's `effectiveFrom` date.
- A prior `post_master_version` row is closed (`effective_to = effectiveFrom − 1 day`) and a new version is created.
- Historical version rows are never rewritten; they preserve the hierarchy that was effective at each past date.
- Future-dated approvals do not alter hierarchy for earlier business dates (historic version rows are retained).

---

## 5. Compatibility with immutable snapshots

- **Leave route snapshots** (`leave_application_route_step`): stored at application time, never recalculated after a hierarchy change. A hierarchy change affects only future leave applications.
- **Initiated APAR records** (`employee_apar`): officer names/ids are frozen at initiation. A hierarchy change affects only future APAR cycles.

---

## 6. Validator design

`PostHierarchyLinkValidator` (Spring `@Service`, `@Transactional(readOnly = true)`):

| Method | When called | What it checks |
|---|---|---|
| `validate(type, targetPost, op, admin, accepting)` | Submit time | Self-reference for IDENTITY_CHANGE; noop for CREATE_POST (no id yet) |
| `validateAtApproval(subjectPostId, op, admin, accepting)` | Approval time | HoO terminal rule → cycle detection → mandatory operational reporting |

Both `CREATE_POST` and `IDENTITY_CHANGE` use the same validator.

---

## 7. Frontend (PostRequestsPage)

- The form shows all three hierarchy selectors (`PostBusinessSelector` with `HIERARCHY_LINK` purpose) for both request types.
- **Operational Reporting** is shown as required (`*`) for `CREATE_POST`. For `IDENTITY_CHANGE` the label reads "required unless Head of Organisation" and the submit button is not blocked by a missing operational reporting post.
- The request list table includes a "Op. Reporting" column showing the proposed operational reporting post title.
- Self-selection is not prevented client-side (only caught at backend submit time for IDENTITY_CHANGE).

---

## 8. Test coverage

| Suite | Tests | What is verified |
|---|---|---|
| `PostHierarchyLinkValidatorTest` | 16 | Self-reference, cycle detection, HoO terminal rule (all links null passes; any non-null throws), non-HoO mandatory opPost |
| `PostCreationRequestServiceTest` | 12 | Mock-level service: submit/approve/reject/withdraw flows |
| `PostCreationRequestControllerTest` | 11 | HTTP layer: permissions and response shape |
| `PostManagementRbacControllerTest` | 18 | RBAC enforcement |
| `PostHierarchyLinkIT` | 3 | CREATE_POST hierarchy — submit persists links; null opPost allowed at submit |
| `PostIdentityChangeHierarchyIT` | 8 | IDENTITY_CHANGE submit/approve/reject/versioning; null opPost for non-HoO throws at approval; HoO with all-null passes; reject leaves PostMaster unchanged |

---

## 9. Production deployment checklist

> **Operational `jcihrms` requires separate, explicit sign-off before any migration or deployment.**

For Release 1 + 2 combined:

- [ ] V147 (`post_authority_configuration`) applied to `jcihrms` (required for HoO terminal rule enforcement)
- [ ] V152 (`post_creation_requests` hierarchy columns) applied to `jcihrms`
- [ ] Application deployed with updated `PostHierarchyLinkValidator`, `PostCreationRequestService`, and frontend
- [ ] Smoke test: submit a CREATE_POST request with an operational reporting post → approve → verify PostMaster shows the link
- [ ] Smoke test: submit an IDENTITY_CHANGE request for the HoO with all hierarchy links null → approve → verify passes
- [ ] Smoke test: submit an IDENTITY_CHANGE for a non-HoO post with null operational reporting → reject at approval with clear error

---

## 10. Unresolved business decisions

| # | Decision |
|---|---|
| B1 | **Future-dated hierarchy and routing**: leave and APAR currently resolve routing as-of-today. If a future-dated hierarchy change should affect applications submitted between approval date and effective date, an as-of-date resolver upgrade is needed. |
| B2 | **HoO transition**: when the HoO post changes (via PostAuthorityConfiguration), existing IDENTITY_CHANGE requests in flight that reference the old HoO may require a policy decision on whether to auto-reject or allow approval. |
| B3 | **Cycle detection across Identity Change chains**: if post A is being changed to report to B, and post B has a pending IDENTITY_CHANGE to report to A, the approval of either could create a cycle. Currently only the approved post hierarchy is walked at approval time. |
