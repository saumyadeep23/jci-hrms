# JCI PIMS Scope Compliance Matrix

**Baseline date:** 2026-09-26  
**Authoritative requirements source:** `docs/JCI_PIMS_BRD_Employee_Digital_Record.pdf`, v1.0, 24 September 2026  
**Source approval status:** `DRAFT_FOR_BUSINESS_HR_IT_INFORMATION_SECURITY_REVIEW`  
**Matrix status:** `CURRENT_DOCUMENTED_SCOPE_BASELINE — NOT_A_FINAL_APPROVED_SCOPE`

## Purpose and assessment rules

This is a traceability and readiness baseline, not a remediation plan or a declaration of legal compliance. A BRD statement is marked **Implemented / evidenced** only where the current repository or recorded P2–P6 verification documents support that conclusion. **Partial** means some relevant capability exists but the whole stated requirement is not demonstrated. **Dependency / confirmation** means JCI, HR, Legal, Information Security, infrastructure, or a third party must decide, operate, or attest the control. **Not evidenced** is deliberately not a claim that a capability does not exist outside this repository.

The accompanying [CSV register](PIMS_SCOPE_COMPLIANCE_MATRIX.csv) is the atomic, one-requirement-per-row working register. This Markdown document is its readable assessment and decision record.

## Baseline evidence consulted

| Evidence | What it supports | Limitation |
|---|---|---|
| `docs/pims/P2_EPF_DOCUMENT_LIFECYCLE_IMPLEMENTATION_REPORT.md` | ePF lifecycle, versioning, capabilities, scope/BOLA, audit and 106-test P1/P2 evidence | Historical implementation report; does not substitute for BRD approval. |
| `docs/pims/P3_SECURITY_INGESTION_IMPLEMENTATION_REPORT.md` | admission, durable security intake/events, privacy acknowledgement and P3 evidence | SIEM/SOC operation and DB-backed security-chain integration remain external/identified limitations. |
| `docs/pims/P4_MASTER_IMPLEMENTATION_AND_CLOSURE_REPORT.md` | P4 retention, finite holds, maker/checker disposition, durable purge and verified gates | Backup ageing, operational approvals, VAPT, identity-policy decisions and hosting controls are not claimed. |
| `docs/pims/P6_MASTER_DATA_GOVERNANCE_IMPLEMENTATION_REPORT.md` | domain take-on, permanent locking, governance catalogue, scoped dashboard and 54/54 PG16 smoke | Field-by-field policy matrix is expressly provisional pending business confirmation. |
| `docs/architecture/E_SERVICE_BOOK_SPECIFICATION.md` | current e-Service Book inventory and target boundary | It expressly says **DRAFT — FUTURE IMPLEMENTATION SPECIFICATION / NOT IMPLEMENTED**. |

## Requirement-by-requirement assessment

### Employee Master Data and migrated-data governance

| BRD ID | Current assessment | Evidence / dependency |
|---|---|---|
| MD-001 | Partial | Employee record exists; one-authoritative-record rule needs approved employee-code rules and operational migration validation. |
| MD-002 | Partial | Separate employee/document/privacy models are evidenced; complete identifier model requires approved catalogue. |
| MD-003 | Partial | Existing employee fields and P6 governance exist; final approved bio-data catalogue is a BCR. |
| MD-004 | Partial | P6 records derived-field governance; exact derived-classification policy remains BCR. |
| MD-005 | Partial | Contact/self-service routes exist; approved low-risk field policy required. |
| MD-006 | Partial | P6 addresses/governance exist; final geography/PIN integration and permanent-address policy require confirmation. |
| MD-007 | Partial | Restricted governance/evidence mechanisms exist; statutory field policy and evidence rules require HR/legal confirmation. |
| MD-008 | Partial | Governed change architecture exists; bank validation/archive policy and payroll integration require confirmation. |
| MD-009 | Partial | Governed evidence-linked qualification route exists; final catalogue/policy required. |
| MD-010 | Partial | Governance route exists; final composite family/nominee workflow is a BCR. |
| MD-011 | Partial | P6 supports past-service domain; authoritative evidence/verification policy is a BCR. |
| MD-012 | Partial | Current employee/post fields exist; authoritative lifecycle workflow ownership and Post Master completion remain required. |
| MD-013 | Implemented / evidenced | P6 governance-route catalogue and server-side field controls; catalogue content remains provisional BCR. |
| MD-014 | Implemented / evidenced | P6 PENDING → IN_PROGRESS → VERIFIED_LOCKED domain take-on, PG16 smoke 54/54. |
| MD-015 | Implemented / evidenced | Verified-baseline generic-edit protection and governed later-change routing documented/tested by P6. |
| MD-016 | Implemented / evidenced | P6 version/stale protection and PG16 tests recorded. |
| MD-017 | Implemented / evidenced | P6 audit service and take-on/change audit evidence documented. |
| MDV-001 | Implemented / evidenced | P6 migrated provenance model. |
| MDV-002 | Implemented / evidenced | PENDING, IN_PROGRESS and VERIFIED_LOCKED model. |
| MDV-003 | Implemented / evidenced | Explicit PIMS permissions and personnel scope. |
| MDV-004 | Implemented / evidenced | P6 verification workspace. |
| MDV-005 | Implemented / evidenced | Draft correction during IN_PROGRESS. |
| MDV-006 | Implemented / evidenced | Canonical ePF evidence link; no second repository. |
| MDV-007 | Implemented / evidenced | P6 report records independent evidence/data verification decisions. |
| MDV-008 | Implemented / evidenced | Verify-and-lock validations and concurrency checks. |
| MDV-009 | Implemented / evidenced | Server-authenticated verifier/audit context. |
| MDV-010 | Implemented / evidenced | DB-trigger/domain-lock protected baseline. |
| MDV-011 | Implemented / evidenced | No generic unlock; governed routes only. |
| MDV-012 | Implemented / evidenced | Stale-version protection. |
| MDV-013 | Implemented / evidenced | Server-side scope and fail-closed unresolved scope. |
| MDV-014 | Implemented / evidenced | Draft/verification/failure/exception audit. |
| MDV-015 | Implemented / evidenced | Technical role does not imply verification authority. |
| DCR-001 | Partial | Governance model supports current/proposed context; field-route catalogue needs final approval. |
| DCR-002 | Partial | Reasoned request capability is documented; field policy is a BCR. |
| DCR-003 | Partial | Canonical evidence linkage exists; required-evidence matrix is a BCR. |
| DCR-004 | Partial | Privacy acknowledgement exists for ePF intake; per-change declaration configuration requires BCR. |
| DCR-005 | Implemented / evidenced | Maker/checker separation is enforced in P6/P4 governed flows. |
| DCR-006 | Implemented / evidenced | Server-side personnel scope documented/tested. |
| DCR-007 | Partial | Conflict prevention must be confirmed per governed field/domain. |
| DCR-008 | Implemented / evidenced | P6 preserves authoritative state until governed approval. |
| DCR-009 | Partial | Governed approval/audit exists; downstream integration depends on final Service Book/Post workflow ownership. |
| DCR-010 | Implemented / evidenced | Rejection leaves authoritative state unchanged and retains trail. |
| DCR-011 | Implemented / evidenced | Stale protection evidenced in P6. |
| DCR-012 | Implemented / evidenced | Owner/scope access boundary documented. |
| DCR-013 | Implemented / evidenced | BOLA/IDOR controls tested in P2/P6. |
| DCR-014 | Dependency / confirmation | Notification policy/channel/content are not approved in BRD/repository evidence. |
| DCR-015 | Partial | Rule is dependent on approved Service Book event catalogue. |
| DCR-016 | Implemented / evidenced | Canonical ePF evidence reuse. |
| DCR-017 | Implemented / evidenced | Verification/change audit and evidence-chain model. |
| DCR-018 | Dependency / confirmation | Exceptional-correction authority/process is an explicit BRD confirmation. |

### Post Master and e-Service Book

| BRD IDs | Current assessment | Evidence / dependency |
|---|---|---|
| PM-001 | Not evidenced | Requires approved post coding scheme and Post Master delivery evidence. |
| PM-002 | Not evidenced | Effective-dated sanctioned-post model is not evidenced as completed. |
| PM-003 | Not evidenced | Sanction/order capture and ePF linkage need Post Master implementation. |
| PM-004 | Not evidenced | Status/occupancy enforcement needs Post Master implementation. |
| PM-005 | Not evidenced | Sanctioned-strength reporting is not evidenced. |
| PM-006 | Partial | Employee lifecycle fields exist; authoritative effective-dated post occupancy is not complete. |
| PM-007 | Not evidenced | Vacancy derivation needs Post Master. |
| PM-008 | Not evidenced | Current-occupancy conflict rule needs Post Master. |
| PM-009 | Not evidenced | Primary/dual-charge occupancy model needs Post Master. |
| PM-010 | Not evidenced | Approved hierarchy model needs Post Master. |
| PM-011 | Not evidenced | Reorganisation history requires Post Master. |
| PM-012 | Not evidenced | Post-specific maker/checker policy and implementation required. |
| PM-013 | Not evidenced | Post audit trail requires Post Master. |
| PM-014 | Dependency / confirmation | Recruitment/payroll/transfer integration contracts are outside proven repository scope. |
| SB-001 | Partial | `EmployeeServiceBook` exists; specification classifies complete legacy replication as future work. |
| SB-002 | Partial | Event model exists; complete approved catalogue/history read model is not evidenced. |
| SB-003 | Partial | Appointment data exists; complete source/event linkage needs approved catalogue. |
| SB-004 | Partial | Confirmation domain exists; e-Service Book event completeness not evidenced. |
| SB-005 | Partial | Transfer/posting lifecycle requires Post Master completion. |
| SB-006 | Partial | Promotion event completeness not evidenced. |
| SB-007 | Partial | Pay event representation exists in inventory; complete requirements are future work. |
| SB-008 | Partial | Leave posting service exists; final service-significant catalogue is a BCR. |
| SB-009 | Dependency / confirmation | Restricted disciplinary/vigilance policy/classification required. |
| SB-010 | Partial | Configurable event support needs approved catalogue. |
| SB-011 | Partial | Separation event representation needs lifecycle/source confirmation. |
| SB-012 | Partial | Source linkage exists in parts; full catalogue coverage is not evidenced. |
| SB-013 | Implemented / evidenced | ePF canonical evidence linkage supports non-duplicated document references. |
| SB-014 | Partial | Specification sets immutable/correction target; complete implementation not evidenced. |
| SB-015 | Partial | Principle documented; end-to-end e-Service Book coverage not evidenced. |
| SB-016 | Dependency / confirmation | Restricted-event policy and implementation require BCR. |
| SB-017 | Partial | ESS Service Book page exists; policy-complete visibility not evidenced. |
| SB-018 | Partial | HR service views exist; scoped category completeness not evidenced. |
| SB-019 | Not evidenced | Controlled PDF/export integrity delivery is not evidenced. |
| SB-020 | Partial | General audit exists; complete Service Book event/export audit is not evidenced. |

### ePF, privacy, identity and security

| BRD IDs | Current assessment | Evidence / dependency |
|---|---|---|
| EPF-001–EPF-005 | Implemented / evidenced | Canonical `EmployeeDocument` ePF repository, controlled classification/configuration, provenance and confidentiality mechanisms in P2/P3/P4. |
| EPF-006–EPF-013 | Implemented / evidenced | Explicit scoped verification, no-self-verification, server-owned lifecycle, immutable versioning and replacement/history flow; P2/P3 test evidence. |
| EPF-014–EPF-018 | Implemented / evidenced | Separate capabilities and endpoint reauthorisation/BOLA protections; P2 evidence. |
| EPF-019 | Implemented / evidenced | Encrypted-vault/application-authorisation boundary documented in P2/P4. Key-custody operations remain infrastructure dependent. |
| EPF-020 | Implemented / evidenced | P4 retention/finite-hold/maker-checker/durable purge safeguards; backup age-out is external. |
| EPF-021 | Implemented / evidenced | Lifecycle/security audit evidence in P2/P3/P4. |
| PR-001 | Dependency / confirmation | Approved lawful-purpose register is an explicit pre-production BCR. |
| PR-002 | Partial | Design minimisation is evidenced; approved data catalogue and processing assessment required. |
| PR-003 | Implemented / evidenced | Versioned privacy notice at intake documented in P3/P4. |
| PR-004 | Implemented / evidenced | Acknowledgement is distinguished from consent in privacy intake design. |
| PR-005 | Dependency / confirmation | Employee-rights/grievance operating process is not evidenced. |
| PR-006 | Dependency / confirmation | DPO/designated-contact decision is a legal/HR BCR. |
| PR-007 | Partial | App safeguards are evidenced; backup/DR/key-management operations need infrastructure assurance. |
| PR-008 | Dependency / confirmation | Processor contracts/instructions are organisational procurement/legal controls. |
| PR-009 | Implemented / evidenced | Effective-dated retention policy/revision model in P4; final schedules require approval. |
| PR-010 | Implemented / evidenced | Controlled secure purge, holds and audit evidence in P4; backup lifecycle remains external. |
| PR-011 | Partial | Durable security events exist; SOC incident handling/notification integration not evidenced. |
| PR-012 | Dependency / confirmation | Formal privacy/security review governance before each production change is operational. |
| UID-001 | Dependency / confirmation | Approved lawful Aadhaar use case is explicitly required before enablement. |
| UID-002 | Partial | No core-biometric design claim is recorded; architecture/legal assurance required. |
| UID-003 | Partial | Masking/redaction controls are present; approved UIDAI policy/use cases required. |
| UID-004 | Implemented / evidenced | Sensitive-document admission/redaction/quarantine controls documented in P3. |
| UID-005 | Dependency / confirmation | Separate raw-identity vault/storage class is not evidenced. |
| UID-006 | Dependency / confirmation | Aadhaar-authentication logging is not evidenced because approved authentication use case is absent. |
| UID-007 | Dependency / confirmation | Depends on approved authentication/verification use case. |
| UID-008 | Partial | Explicit ePF scope/RBAC exists; Aadhaar-specific policy/role approval required. |
| SEC-001 | Partial | Secure-code and focused security test evidence exists; formal secure-SDLC/threat-model process requires InfoSec evidence. |
| SEC-002–SEC-004 | Dependency / confirmation | Independent VAPT, remediation acceptance and retest are external pre-production gates. |
| SEC-005 | Partial | Security regression covers RBAC/BOLA/upload paths; independent VAPT scope is still required. |
| SEC-006 | Implemented / evidenced | Explicit permission + scope + resource policy; unresolved scope fails closed. |
| SEC-007 | Dependency / confirmation | MFA/privileged authentication configuration and policy are external. |
| SEC-008 | Partial | Application encrypted-document boundary exists; TLS/key-management hosting assurance required. |
| SEC-009 | Partial | No hard-coded secret design requirement is supported by code review boundary; production secret custody requires infrastructure assurance. |
| SEC-010 | Implemented / evidenced | Synchronous admission/malware fail-closed/quarantine path documented in P3. |
| SEC-011 | Implemented / evidenced | Upload validation/admission controls documented in P3. |
| SEC-012 | Implemented / evidenced | Persistent security events and integrity/hash-chain tests documented in P3. |
| SEC-013 | Dependency / confirmation | CERT-In reporting process/SOC hook is operational infrastructure work. |
| SEC-014 | Dependency / confirmation | NTP configuration/alerting is infrastructure work. |
| SEC-015 | Dependency / confirmation | WORM/tamper-evident long-term log store and India/180-day evidence are not proven. |
| SEC-016 | Dependency / confirmation | Backup, restore, key recovery and BCP require infrastructure execution evidence. |
| SEC-017 | Partial | Test isolation is evidenced; formal environment separation/production-data controls require operational assurance. |
| SEC-018 | Implemented / evidenced | Authorised application paths and no direct storage-key exposure in ePF design. |
| SEC-019 | Dependency / confirmation | Asset/dependency/vulnerability operations need ownership and records. |
| SEC-020 | Dependency / confirmation | VAPT artefacts/release approval are not repository-deliverable. |

### Cross-cutting acceptance, workflow, records and readiness

| BRD item | Current assessment | Evidence / dependency |
|---|---|---|
| Workflow & integration §16 | Partial | ePF and some lifecycle links exist; authoritative Post Master, payroll, leave, recruitment and notification contracts remain integration scope. |
| Data quality & reconciliation §17 | Partial | P6 domain validation/dashboard/exception work exists; duplicate post/occupancy and full reconciliation await Post Master/integration completion. |
| Audit & records §18 | Partial | ePF, P6 and security audit flows are evidenced; VAPT and complete operational record retention require external governance. |
| Retention & disposition §19 | Implemented / evidenced | P4 safeguards satisfy application-layer controlled disposition; backup ageing/key destruction are infrastructure dependencies. |
| Reporting & dashboards §20 | Partial | P6 dashboard and ePF/admin views exist; Post, Service Book, VAPT and full cross-domain reports remain scope work. |
| AC-01 | Partial | P6 controls support it; final employee-code/legacy migration operational assurance required. |
| AC-02 | Not evidenced | Depends on Post Master delivery. |
| AC-03 | Partial | Requires Post Master and complete Service Book delivery. |
| AC-04 | Implemented / evidenced | ePF evidence lifecycle is separated from authoritative master changes. |
| AC-05 | Implemented / evidenced | Scoped no-self-verification. |
| AC-06 | Implemented / evidenced | BOLA/IDOR endpoint reauthorisation tested. |
| AC-07 | Implemented / evidenced | No implicit SYSTEM_ADMIN content/business authority. |
| AC-08 | Implemented / evidenced | Pending replacement cannot displace current verified version. |
| AC-09 | Partial | Redaction controls exist; approved Aadhaar policy/raw-vault decision pending. |
| AC-10 | Implemented / evidenced | Versioned notice available at upload/intake. |
| AC-11 | Implemented / evidenced | Admission scanner fail-closed/quarantine requirement addressed in P3. |
| AC-12 | Dependency / confirmation | NTP, WORM/India retention operations not proven. |
| AC-13 | Dependency / confirmation | Independent VAPT/retest/release policy remains required. |
| AC-14 | Implemented / evidenced | P4 controlled review/purge/hold/audit path. |
| AC-15 | Partial | P6/ePF/security audit supports traceability; full post/service source chain awaits remaining scope. |
| AC-MDV-01–AC-MDV-06 | Implemented / evidenced | P6 lifecycle/domain locks/technical-role denial verified. |
| AC-DCR-01–AC-DCR-04 | Partial | P6 governed-route principles support them; final field-by-field workflow approval needed. |
| AC-DCR-05–AC-DCR-08 | Partial | Scope/BOLA/evidence principles implemented; Post/Service Book ownership and final route catalogue pending. |
| G1 | Not ready | Master-data core/take-on is delivered, but approved field/post catalogues, Post Master and integration need completion. |
| G2 | Not ready | e-Service Book full catalogue, correction/confidentiality/export and views are future implementation scope. |
| G3 | Ready at application baseline | P2–P4 ePF capabilities and gates are evidenced; hosting/operational dependencies remain. |
| G4 | Not ready | App controls exist, but lawful basis, DPO, Aadhaar, rights/grievance and policy confirmation are pending. |
| G5 | Not ready | Internal regression evidence is strong; independent VAPT and formal closure are pending. |
| G6 | Ready at application baseline | V137/V138 frozen and clean PG16/Flyway evidence recorded; production-equivalent operational sign-off still required. |
| G7 | Not ready | HR/Establishment/IT/InfoSec business sign-off is explicitly outstanding. |

## Scope gaps and UAT position

The baseline distinguishes three categories, expanded in [the known-gap register](PIMS_SCOPE_KNOWN_GAP_REGISTER.md):

1. **UAT blockers / entry conditions:** approval of core catalogues and policies, Service Book/Post Master scope decision, VAPT, hosting/backup/logging/SOC evidence, and required business sign-offs.
2. **Accepted application baseline:** P2–P4 ePF lifecycle, privacy admission, security intake/event persistence, P4 retention/hold/disposition/purge, and P6 migrated-data governance are implemented and verified to the recorded gates.
3. **External or business dependencies:** lawful basis/DPO/Aadhaar decisions, retention schedules, hold/purge authority, processor governance, identity vault, MFA, SIEM/CERT-In/NTP/WORM/DR, integration contracts and notification policy.

## Integrity and safety record

No source remediation was performed for this audit. The recorded P4 closure evidence reports V137 and V138 unchanged, zero shared-database writes, and zero writes to employee 2801. This report does not re-run or supersede those verification gates.

## Formal status

`SCOPE_COMPLIANCE_MATRIX = BASELINED`  
`SCOPE_APPROVAL_STATUS = PENDING_BUSINESS_HR_IT_INFORMATION_SECURITY_REVIEW`  
`P5_PRE_UAT_READINESS = NOT_STARTED_BY_THIS_AUDIT`  
`UAT_ENTRY_DECISION = PENDING_GAP_RECONCILIATION_AND_REQUIRED_APPROVALS`
