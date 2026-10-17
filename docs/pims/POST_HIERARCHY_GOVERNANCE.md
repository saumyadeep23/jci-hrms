# Post Hierarchy Governance & Diagnostics — Release 3

**Status:** Implemented 2026-10-01  
**Migration:** None — all diagnostics are derived from existing tables  
**API prefix:** `GET /api/v1/post-management/hierarchy/*`  
**Permission:** `POST_REQUEST_VIEW` (read-only; same users who can view post requests)

---

## 1. What this is

Release 3 adds two read-only governance capabilities on top of the V152 hierarchy link columns:

| Capability | Endpoint | Purpose |
|---|---|---|
| **Diagnostics scan** | `GET /hierarchy/diagnostics` | Scans all active posts for hierarchy integrity issues |
| **Impact preview** | `GET /hierarchy/preview/{requestId}` | Immutable-snapshot impact preview for a pending request |

Neither endpoint mutates any data.

---

## 2. Diagnostics scan

### 2.1 What is scanned

Every `PostMaster` row where `active = true` and `deleted_at IS NULL` is checked for the following issues:

| Issue Code | Description | Severity |
|---|---|---|
| `CYCLE_DETECTED` | Post participates in a cycle in the operational reporting chain | Critical |
| `HOO_HAS_PARENT` | The HoO post has a non-null op/admin/accepting parent link | Critical |
| `SELF_REFERENCE_OP` | Post names itself as its own operational reporting parent | Critical |
| `SELF_REFERENCE_ADMIN` | Post names itself as its own administrative reporting parent | Critical |
| `SELF_REFERENCE_ACCEPT` | Post names itself as its own accepting authority | Critical |
| `MISSING_OP_REPORTING` | Active non-HoO post has no operational reporting parent | High |
| `ABOLISHED_TARGET` | A named parent post has been abolished | Medium |
| `INACTIVE_TARGET` | A named parent post is marked inactive (active = false) | Low |
| `VACANT_TARGET` | A named parent post is currently vacant | Informational |

Results are sorted: critical issues first (CYCLE → HOO_HAS_PARENT → SELF_REFERENCE_*), then MISSING_OP_REPORTING, then status issues.

### 2.2 How HoO is identified

The Head of Organisation is identified via `post_authority_configuration` where:
- `authority_type = 'HEAD_OF_ORGANISATION'`
- `effective_to IS NULL`
- `deleted_at IS NULL`
- `effective_from <= today`

Designation text is never used. This matches the submit/approval-time validator in `PostHierarchyLinkValidator`.

### 2.3 Cycle detection algorithm

An in-memory DFS walk on the operational reporting graph (built from loaded post data) identifies all posts that participate in any cycle. Only the operational reporting chain is walked for cycles; admin and accepting-authority chains are not separately cycle-checked (cycles there are structurally rare).

### 2.4 Performance

The scan runs a single JOIN-FETCH query loading all non-deleted posts with their three direct hierarchy parents. This avoids N+1. The HoO config query is one additional call. For typical org sizes (thousands of posts), the scan completes in milliseconds. The scan is **not cached** — it re-runs on every request.

### 2.5 Response shape

```json
{
  "scannedAt": "2026-10-01T10:00:00Z",
  "totalActiveScanned": 320,
  "issueCount": 3,
  "issues": [
    {
      "postId": 42,
      "postCode": "PC-042",
      "title": "Finance Manager",
      "issueCode": "MISSING_OP_REPORTING",
      "detail": "Active post has no operational reporting parent and is not designated as Head of Organisation.",
      "relatedPostId": null,
      "relatedPostTitle": null
    }
  ]
}
```

---

## 3. Impact preview

### 3.1 What is previewed

For any `PostCreationRequest` (CREATE_POST or IDENTITY_CHANGE), the preview shows:

- **Current hierarchy** — the subject post's existing op/admin/accepting parents (null for CREATE_POST)
- **Proposed hierarchy** — the three links frozen at submission time
- **Active incumbent** — whether the subject post has an active substantive incumbent, and their employee code
- **Affected descendants** — direct operational-reporting children of the subject post (up to 10 shown, full count included)
- **Routing impact warnings** — advisory text about downstream effects

### 3.2 Immutability contract

> **The preview is an immutable snapshot.**
> It reflects the proposed hierarchy links as submitted to the request and does **not** recalculate based on any hierarchy changes made after submission.

This is a deliberate design choice: the request stores a point-in-time proposal. The preview should always show what was proposed, not a recalculated view.

Callers must display the immutability notice (the frontend page does this automatically).

### 3.3 Routing impact warnings

The preview service generates advisory warnings based on:

| Condition | Warning message |
|---|---|
| Op reporting parent would change | Leave route snapshots frozen at submission; future applications use updated hierarchy |
| Subject post has active substantive incumbent | Hierarchy takes effect for future leave and APAR cycles after approval |
| One or more direct children report to this post | Descendant routing chains also affected |

These are informational only — they do not block approval.

### 3.4 Response shape (abbreviated)

```json
{
  "requestId": 7,
  "requestNumber": "PCRQ-2026-000007",
  "requestType": "IDENTITY_CHANGE",
  "requestStatus": "PENDING_APPROVAL",
  "subjectPostId": 5,
  "subjectPostCode": "PC-005",
  "subjectPostTitle": "Finance Director (proposed)",
  "currentOpReportingPostId": 1,
  "currentOpReportingPostTitle": "Managing Director",
  "proposedOpReportingPostId": 2,
  "proposedOpReportingPostTitle": "Deputy MD",
  "hasActiveIncumbent": true,
  "incumbentEmployeeCode": "EMP-042",
  "affectedDescendantCount": 3,
  "affectedDescendants": [
    { "postId": 10, "postCode": "PC-010", "title": "Finance Officer" }
  ],
  "routingImpactWarnings": [
    "Operational reporting parent will change. Leave route snapshots already submitted are frozen..."
  ]
}
```

---

## 4. Frontend

A new **Hierarchy Health** page is accessible at `/pims/post-management/hierarchy-health`.

- **Permission**: `POST_REQUEST_VIEW` (same as the Requests tab)
- **Navigation**: new tab in `PostManagementLayout` after Authority Management
- The diagnostics scan runs automatically on page load and can be refreshed manually.
- The impact preview requires typing a numeric request ID and clicking Preview.
- The immutability notice is displayed prominently in the preview panel.
- Affected descendants are shown in a collapsible section.

---

## 5. Security

Both endpoints use the existing RBAC guard:

```java
@PreAuthorize("@rbac.hasPostManagementPermission(authentication, 'POST_REQUEST_VIEW')")
```

No new permissions are introduced. The `POST_REQUEST_VIEW` permission is granted to any role that can read post requests.

---

## 6. Test coverage

| Suite | Tests | What is verified |
|---|---|---|
| `PostHierarchyDiagnosticServiceTest` | 12 | Unit: all issue codes, cycle detection, HoO terminus, severity ordering |
| `PostHierarchyControllerTest` | 6 | HTTP layer: permission guard (403 without), 200 with permission, 404 for missing preview request |
| `PostHierarchyDiagnosticIT` | 7 | Testcontainers: MISSING_OP_REPORTING, HOO_HAS_PARENT, CYCLE_DETECTED, VACANT_TARGET; scannedAt populated; active/inactive count |
| `HierarchyHealthPage.test.tsx` | 5 | UI: clean/dirty diagnostics display, preview load, immutability notice, descendants count |

---

## 7. Deployment checklist

> **Operational `jcihrms` requires separate, explicit sign-off before any deployment.**

- No migration required (all data is derived from existing V152 schema)
- Deploy updated backend JAR
- Deploy updated frontend build
- Smoke test: open Hierarchy Health page → verify diagnostics scan shows issueCount
- Smoke test: enter a known request ID in the preview panel → verify current/proposed hierarchy displays

---

## 8. Design decisions

| # | Decision |
|---|---|
| D1 | **Only operational reporting cycles are detected.** Cycles in the admin and accepting-authority chains would require separate graph walks and are structurally rare. If needed, a future release can extend `detectCycleParticipants()` to walk those chains too. |
| D2 | **VACANT_TARGET is informational, not blocking.** A post may legitimately report to a currently-vacant seat (e.g. during a hiring transition). The diagnostic flags it for awareness, not as a critical error. |
| D3 | **Impact preview does not recalculate routing.** This avoids any dependency on the leave/APAR resolution stack in a read-only diagnostic call, and correctly conveys that the request is a frozen snapshot. |
| D4 | **Descendants list is capped at 10 in the response.** The full count is always returned. The frontend shows "... and N more" when count > 10. |
