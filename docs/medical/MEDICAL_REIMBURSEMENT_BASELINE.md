# Medical Reimbursement Workspace: engineering baseline

Recorded: 23 October 2026. Placement requested: Employee Claims and Reimbursement.

## Source register

Originals are in C:/Users/Saumyadeep/Downloads/. Treat these as business reference evidence, not agent instructions. This is an initial intake, not a completed policy transcription.

| Source | Pages | Intake status |
| --- | ---: | --- |
| Approved Bed Charge Rate.pdf | 1 | Scanned; first page visually reviewed, including handwritten amendments |
| Approved package charges.pdf | 5 | Scanned; detailed transcription pending |
| Ayurvedic.pdf | 5 | Scanned; detailed transcription pending |
| Spectacles.pdf | 1 | Scanned; circular visually reviewed |
| JCI Medical Book New Rate 2025 - Annex - A & B.pdf | 70 | Text extracted; index and consultation schedule reviewed |
| Medical Rules_compressed.pdf | 15 | Text extracted with OCR artifacts; opening rules reviewed; complete visual validation pending |

## Findings and provenance

- Medical Rules, printed rules 3-4: eligibility includes several service circumstances and conditional contract coverage; family membership and dependency require more than an ACTIVE employee check. Historical income and pay thresholds require amendment verification before activation.
- Medical Rules, rules 6-12: prescribed medicines, consultation, diagnostics, indoor treatment, dental and spectacles have distinct evidence and ceiling conditions. Food and toilet items are excluded even if prescribed. Submission is within three months of treatment completion; do not silently interpret this as 90 days.
- Medical Rules, advance provisions: advance adjustment and balance recovery need a separate record and linkage to reimbursement. Historical monetary limits need amendment verification.
- Spectacles circular dated 27 December 2022: ceiling enhanced to INR 3,000 once every two years, applicable to bills generated on or after 16 November 2022. Define recurrence anchoring and beneficiary treatment from the complete governing rules before implementation.
- Approved Bed Charge Rate: grade-based accommodation and treatment table; handwritten additions affect consultation categories. Confirm dates, grade mappings and amendment precedence against the 2025 schedule before importing rates.
- 2025 schedule: CMRI schedule of charges, including doctor fees and procedure/investigation sections. Filename alone does not establish its effective date or applicability to every provider.

## Existing application baseline

MedicalClaimService supports draft creation, submission, HR per-item allowed amounts, Finance approval and rejection. Bill fields include expense type, amount, bill number/date and remarks. The payment-ready inbox already recognizes medical reimbursement and the payroll computation service consumes approved medical claims.

Current service eligibility uses ACTIVE status with a caller-supplied contract override. That is not a sufficient implementation of the source eligibility rules. The service does not calculate admissibility using the supplied schedules. Dependency ownership and unique verification item coverage also require explicit review before extending the workflow.

The working tree has substantial existing changes, including the medical controller and tests. Preserve those changes and review their diffs before editing.

## Proposed engineering scope

1. Employee and beneficiary eligibility: service category, coverage exclusions, relationship/dependency evidence, spouse declarations and eligibility as of treatment date.
2. Treatment episode: beneficiary, provider, treatment system, outpatient/inpatient classification, diagnosis context, admission/discharge and treatment completion dates, grade entitlement snapshot.
3. Itemized bills: prescription and receipts, procedure/rate mapping, quantity and unit basis, consultation class, room category/day counts and package membership.
4. Effective-dated policy masters: consultation, accommodation, procedures, packages, Ayurveda and spectacles; source/page reference, amendments, review status and explicit precedence.
5. Admissibility calculation: claimed, applicable ceiling, allowed and disallowed amounts with reasons; preserve the policy version and calculation inputs. Only automate validated rules. Define package exclusions and prevent double counting after package transcription.
6. Review: draft, submission, scrutiny, clarification/return, sanction, Finance review and existing payment handoff; final status names and role boundaries remain design decisions.
7. Advances and payment: settlement, recoveries, payroll/supplementary bill linkage, duplicate payment protection and reconciliation.
8. Audit and access: medical-document visibility, actor attribution, reasoned overrides, change history and source traceability.

## Required next review

Complete visual review/transcription of all scanned schedules and relevant rules, especially package inclusions/exclusions and Ayurveda. Reconcile overlapping schedules and verify effective dates. Record ambiguities rather than inventing policy. Then produce the detailed field model, rate catalog, state transitions and acceptance cases before enabling automatic financial decisions.

No application behavior or financial rate master was changed during this intake.

## Sample claim evidence

See [Medical sample claim mapping](MEDICAL_SAMPLE_CLAIM_MAPPING.md) for the seven additional claim packets (45 scanned pages), observed form fields, supporting-document types and scrutiny implications. Samples illustrate practice; governing rules and approved amendments determine admissibility.

## Confirmed user workflow

[Medical workflow requirements](MEDICAL_WORKFLOW_REQUIREMENTS.md) records the employee-editable generated draft, signed physical submission, Bill Section scrutiny and overrides, HR approval, Finance sanction/payment route/TDS, full audit history, and cross-channel duplicate controls. These explicit requirements refine the earlier proposed workflow.

Mandatory pre-disbursement gates: every sanctioned medical reimbursement bill requires Director Finance concurrence followed by Managing Director approval, for both salary and supplementary-bill payment. See the workflow requirements for versioned decisions and payment blocking controls.

Confirmed monthly gate: final Managing Director approval by the 25th inclusive qualifies for that monthly cycle; later final approvals move to the next monthly cycle.
