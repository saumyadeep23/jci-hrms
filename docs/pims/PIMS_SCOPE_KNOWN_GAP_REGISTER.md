# JCI PIMS Known Gap Register — Scope Baseline

**Status:** `BASELINED — NO_REMEDIATION_AUTHORISED`  
**Source:** BRD v1.0 dated 2026-09-24 and repository evidence reviewed 2026-09-26.

| ID | Gap / dependency | BRD traceability | Classification | UAT impact | Required owner / decision |
|---|---|---|---|---|---|
| GAP-01 | Final Employee Master field catalogue, mandatory rules and governance routes are not approved. | MD-003–MD-013, §23, §31 | HR/BCR | UAT scenario data cannot be finalised without it. | HR / Personnel |
| GAP-02 | Approved Post Master coding, sanctioned-strength authority, workflows and integrations are not delivered/evidenced. | PM-001–PM-014, AC-02, G1 | Scope delivery gap | Blocks Post Master and related occupancy UAT. | Establishment / HR / IT |
| GAP-03 | Full e-Service Book replication remains a future specification, not an implemented scope. | SB-001–SB-020, G2 | Scope delivery gap | Blocks full Service Book UAT and dependent DCR postings. | HR / Establishment / IT |
| GAP-04 | Final Service Book event catalogue and restricted-event classification are not approved. | SB-008–SB-020, §23 | HR/BCR | Blocks policy-complete workflow and access testing. | HR / Establishment |
| GAP-05 | Lawful basis/purpose register, data-rights/grievance process and DPO/contact decision are outstanding. | PR-001, PR-005–PR-006, §23 | Legal/HR dependency | Blocks privacy-compliance sign-off. | Legal / HR / DPO decision-maker |
| GAP-06 | Aadhaar use cases, raw-vault decision and UIDAI-specific obligations are not approved. | UID-001–UID-008, §23 | Legal/security dependency | Sensitive-identity UAT must remain disabled/controlled until decided. | Legal / InfoSec / HR |
| GAP-07 | Independent VAPT, remediation/retest and release evidence are not available. | SEC-002–SEC-005, SEC-020, AC-13, G5 | Security assurance dependency | Production readiness blocker; may be a controlled UAT entry condition per policy. | CISO / IT / qualified auditor |
| GAP-08 | MFA, secret custody, NTP, WORM/180-day log retention, SIEM/CERT-In runbook, backup/DR and environment controls need operational evidence. | SEC-007–SEC-009, SEC-013–SEC-017 | Infrastructure/SOC dependency | Blocks operational compliance sign-off. | IT Operations / CISO / SOC |
| GAP-09 | Processor contracts and cloud/scanner/email/SMS handling instructions are not evidenced. | PR-008 | Procurement/legal dependency | Must be resolved before production personal-data processing. | Procurement / Legal / CISO |
| GAP-10 | Final document matrix, retention schedules, employee-access policy, hold governance and secure-purge authority are pending. | EPF-002, EPF-020, PR-009–PR-010, §23 | HR/legal BCR | P4 mechanisms are ready; approved policies are needed to operate them. | HR / Records / Legal |
| GAP-11 | Backup ageing / cryptographic erasure and production vault key custody are outside app-level P4 evidence. | §19, SEC-008, SEC-016 | Infrastructure dependency | Needs operational acceptance before production. | IT Operations / CISO |
| GAP-12 | Integration contracts for payroll, recruitment, leave, notifications and authoritative lifecycle events are incomplete/not evidenced. | PM-014, SB-008, §16, DCR-014–DCR-015 | Integration dependency | Limits cross-system UAT coverage. | HRMS integration owners |

## UAT handling

No ordinary gap has been remediated or waived by this register. At P5, each entry must be marked one of: `UAT_BLOCKER`, `ACCEPTED_FOR_CONTROLLED_UAT`, `EXTERNAL_DEPENDENCY_WITH_OWNER`, or `POST_UAT_REMEDIATION_CANDIDATE`, with an approving authority and evidence reference. Until then, this is a discovery baseline only.

## P5 consolidated handling fields

| GAP_ID | Source | Requirement | Current status | Type | Affected phase | Security impact | Data-integrity impact | Blocks P6 | Blocks P7/P8/P9 | Blocks eventual UAT | Expected treatment |
|---|---|---|---|---|---|---|---|---|---|---|---|
| GAP-01 | Scope matrix | Final field catalogue/routes | Pending approval | Business configuration | To be scheduled | Medium | Medium | No | Planning required | Yes | BUSINESS_CONFIGURATION |
| GAP-02 | Scope matrix | Post Master | Not evidenced complete | Scope delivery | To be scheduled | Low | High | No | Planning required | Yes | P7 |
| GAP-03 | Scope matrix | Full e-Service Book | Future specification | Scope delivery | To be scheduled | Medium | High | No | Planning required | Yes | P7 |
| GAP-04 | Scope matrix | Service Book catalogue/classification | Pending approval | Business configuration | To be scheduled | Medium | Medium | No | Planning required | Yes | BUSINESS_CONFIGURATION |
| GAP-05 | Scope matrix | Lawful purpose/rights/DPO | Pending | Legal/HR | To be scheduled | High | Medium | No | Planning required | Yes | PRE_UAT_BLOCKER |
| GAP-06 | Scope matrix | Aadhaar policy/raw vault | Pending | Legal/security | To be scheduled | High | Medium | No | Planning required | Yes | PRE_UAT_BLOCKER |
| GAP-07 | P4/P5 | Independent VAPT and retest | Pending | Security assurance | To be scheduled | High | Medium | No | Planning required | Yes | PRE_UAT_BLOCKER |
| GAP-08 | P4/P5 | MFA, SIEM, NTP, WORM, DR | Pending | Production infrastructure | To be scheduled | High | High | No | Planning required | Yes | PRODUCTION_INFRASTRUCTURE |
| GAP-09 | Scope matrix | Processor governance | Pending | Procurement/legal | To be scheduled | High | Medium | No | Planning required | Yes | PRE_UAT_BLOCKER |
| GAP-10 | P4/scope matrix | Retention, hold and purge operating policy | Pending | Business configuration | To be scheduled | Medium | High | No | Planning required | Yes | BUSINESS_CONFIGURATION |
| GAP-11 | P4 | Backup ageing/key custody | Pending | Production infrastructure | To be scheduled | High | High | No | Planning required | Yes | PRODUCTION_INFRASTRUCTURE |
| GAP-12 | Scope matrix | External lifecycle/notification contracts | Pending | Integration | To be scheduled | Medium | High | No | Planning required | Yes | P8 |
