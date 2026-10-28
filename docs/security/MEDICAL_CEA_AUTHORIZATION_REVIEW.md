# Medical and CEA authorization review — 2026-10-25

This review covers application authorization in the current working tree, including the previously disabled legacy Medical controller. It does not enable that controller, authorize a deployment, replace independent VAPT, or certify the full application. Existing office-scope and attendance work remains separate.

## Findings and implementation

| Surface | Finding | Control implemented |
| --- | --- | --- |
| Legacy `/api/reimbursements/medical` | Flat JWT roles and unrestricted employee/claim IDs allowed another employee's creation, reads, listing and submission. | Creation/submission require authenticated ownership and the Medical submit permission; reads allow ownership or a scoped Medical reviewer permission. Lists apply an SQL scope predicate before pagination. Legacy service entry points also have method-security guards. |
| Legacy dependent and actor fields | A dependent could belong to another employee; actor names came from request fields. | Dependent ownership is validated; HTTP verification/approval attribution uses the authenticated subject. Contract overrides require the scoped HR decision permission. |
| Legacy/modern workflow overlap | Both APIs use the same claim table, allowing an alternate mutation route into modern claims. | Legacy mutations require legacy claim items and version zero. Modern portal submissions cannot be mutated through legacy routes. Existing DF/MD payment gates remain mandatory. |
| Medical Bill Section and Finance | Permissions were checked without office scope, including details, histories and decisions. | Every per-claim route checks the required permission in the target employee's office scope. Reviewer actions cannot act on their own claims. Queues and dashboard counts apply office predicates in SQL. Existing maker/checker and child-line membership checks remain. |
| Medical portal, bill lines, documents, submission versions and PDFs | Services bind children and claims to the employee code, but a broad submit grant could authorize another employee's portal path. | Portal paths now require the authenticated employee's own code plus the submit permission. Existing parent-child lookups remain in place for claim/document/line/version ownership. |
| DF/MD authority history | Any authenticated caller could read another claim's authority history. | Access requires the claimant's own submit permission, a scoped Medical reviewer permission, or the currently resolved DF/MD post holder within that holder's assigned office scope. |
| DF/MD decisions | Real post-holder checks existed, but followed claim-state lookups. | HTTP authorization resolves the actual post holder and checks assigned office scope before service execution. Organization-wide DF/MD dashboards additionally require explicit ALL_JCI scope. Existing service checks remain. General Finance/HR roles do not become DF/MD authority. |
| CEA reviewer routes | Queues, direct reads, histories, documents, register and dashboard were organization-wide for any qualifying permission. | Permission-specific office scope is checked for direct reads/actions/downloads and applied in SQL before queue mapping, document loading, register totals and dashboard totals. Register-view permission retains read-only access in its own scope. |
| CEA rejection | Either HR or Finance decision permission could reject at either stage. | Submitted claims require scoped HR verify permission; verified claims require scoped Finance sanction permission. Self-review is denied. |
| Claims payment inbox and Medical pickup | Alternate billing routes could expose or route other-office Medical/CEA claims. | Medical/CEA inbox rows use the scope of `CLAIMS_BILL_VIEW`; Medical pickup requires scoped `CLAIMS_BILL_PREPARE`. Existing DF/MD readiness checks remain in the payment service. |
| Supplementary bills | Lists and payment actions used flat disbursement permissions, providing an alternate route to Medical/CEA bill details and mutations. | Lists use SQL scope for prepare/authorize permissions; verify/authorize/pay/fail/reverse check the action's permission against the bill employee. Existing payment maker/checker controls remain. This shared protection also applies to other source types in this controller. |
| Global payroll readiness | The shared assessment aggregates organization-wide employee and claim data. | Its HTTP endpoint requires `CLAIMS_BILL_VIEW` at `ALL_JCI`. Scoped callers receive 403 until the full assessment supports office filtering; granting another broad permission cannot satisfy this requirement. |

## Scope semantics

`ClaimAuthorization` reuses the existing DB-backed `RbacSecurity` resolver. An action permission and its office coverage must come from the same applicable grant. `ALL_JCI` spans offices; `OFFICE` covers the exact posting office; `REGION` covers its RO and subordinate offices for non-HO postings; `HO` covers HO for an HO-posted caller. Missing required posting data fails closed. SQL predicates match direct RBAC checks by resolving a target employee's direct RO first, then the DPC's RO. Self-service routes remain bound to the authenticated claimant.

The existing DF/MD workflow authorizes the action through actual effective incumbency rather than a flat RBAC permission. That authority now also requires assigned office coverage for each target claim. Its organization-wide dashboards require explicit ALL_JCI scope as well as effective incumbency. Ordinary HO or Finance roles cannot grant organization-wide claim access.

Direct inaccessible or nonexistent claim IDs produce denial before the controller loads claim details. Scoped collection filters return only the authorized intersection. An explicit other-office CEA register filter yields an empty register with zero totals.

## Verification

`MedicalCeaAuthorizationSecurityIT` uses the real HTTP security chain, DB-backed role assignments, real migrations and disposable Testcontainers PostgreSQL. Only synthetic records are used. The legacy feature flag is deliberately enabled in that isolated test class. Tests cover ownership, forged employee IDs/JWT roles, dependent ownership, all four office scopes, absent posting, self-review, queues, details, histories, nested resources, dashboards/register totals, authority non-holders, payment inbox/pickup and supplementary payment actions.

Verification completed on 2026-10-25:

- Broad Medical/CEA lifecycle run: **175 tests, 0 failures, 0 errors, 0 skipped**. This run preceded the last supplementary-payment and post-authority scope additions.
- Final targeted run on the completed implementation: **145 tests, 0 failures, 0 errors, 0 skipped**, including all **25 HTTP authorization tests**, 6 post-authority scope tests, 33 shared RBAC tests, and the relevant Medical/CEA controller, service, document and payroll-readiness checks.
- A first attempt at the DPC fallback test rejected its synthetic nonnumeric DPC code during fixture setup. The fixture was corrected to the required four-digit format; the final complete targeted run passed.
- PostgreSQL was supplied by Testcontainers with the real migration chain through V271. No live `jcihrms` database or deployed environment was used. The production feature-flag default remains false.

Reproduce the final checks from the repository root:

```powershell
mvn -B -o -f backend/pom.xml '-Dtest=MedicalCeaAuthorizationSecurityIT,ClaimAuthorizationPostAuthorityTest,RbacSecurityTest,MedicalClaimControllerTest,CeaClaimControllerTest,MedicalClaimServiceTest,CeaClaimServiceTest,CeaClaimDocumentServiceTest,PayrollReadinessServiceTest' test
```

The two run counts overlap and must not be added together as a count of unique tests.

## Release limitations and follow-up

- Keep `hrms.features.medical-claims.enabled=false` outside the isolated tests. This is an authorization remediation, not release approval for a duplicate legacy workflow.
- Run the existing V270 pre-deployment assignment/hierarchy audit against the intended deployment database and verify real role assignments and effective postings.
- The global payroll-readiness endpoint now denies non-`ALL_JCI` callers. Fully scoped readiness requires a separate change across its attendance, payroll, loan and employee aggregates.
- TA/DA and leave-encashment rows in the mixed payment-ready inbox, general payroll/report/export routes, and the previously documented export/Post Management gaps remain outside this Medical/CEA review. Do not infer application-wide office isolation from these tests.
- Independent VAPT and deployment/infrastructure validation remain required. Dependency findings, committed dumps, PAN/bank storage protection and other existing readiness blockers are not closed by this work.
