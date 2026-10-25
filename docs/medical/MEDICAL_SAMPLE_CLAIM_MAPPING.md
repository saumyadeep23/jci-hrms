# Medical reimbursement: sample claim packet mapping

Reviewed: 23 October 2026. Supplements MEDICAL_REIMBURSEMENT_BASELINE.md.

## Evidence status

Seven user-provided sample packets, totaling 45 scanned pages, were rendered and visually reviewed at overview level. These are examples of claim presentation and scrutiny, not new policy authority. Fine print, handwriting and exact calculations require full-resolution verification before using a sample as a calculation acceptance fixture. No personal diagnoses, addresses, signatures or contact details are transcribed into this design note.

Original directory: C:/Users/Saumyadeep/Downloads/.

| Packet | Pages | Observed structure and useful coverage |
| --- | ---: | --- |
| Suryakanta.pdf | 12 | Claim pp. 1-2; detailed inpatient invoice pp. 3-6; pharmacy invoice p. 7; financial counselling p. 8; referral/prescription pp. 9-10; discharge summary pp. 11-12. Item-level hospital scrutiny and post-discharge medicines. |
| Udayan Sir.pdf | 6 | Claim pp. 1-2; prescription p. 3; consultation receipt p. 4; surgical support/appliance receipt p. 5; pharmacy invoice p. 6. Discounts and consultation adjustments are visible. |
| Debajyoti SIr.pdf | 4 | Claim pp. 1-2; prescription p. 3; pharmacy receipt p. 4. Claimed consultation differs from office scrutiny amount; final payment appears rounded. |
| Amit Sir.pdf | 5 | Claim pp. 1-2; prescription p. 3; consultation receipt p. 4; pharmacy receipt p. 5. Dependent outpatient claim and medicine aggregation. |
| Deepanwita Madam.pdf | 4 | Claim pp. 1-2; prescription p. 3; pharmacy receipt p. 4. Self claim and consultation adjustment. |
| MD Sir.pdf | 10 | Claim pp. 1-2; prescription/follow-up pp. 3-4; consultation p. 5; imaging p. 6; physiotherapy p. 7; laboratory p. 8; pharmacy pp. 9-10. Multiple service categories and repeated purchases within one packet. |
| Niraj Kumar.pdf | 4 | Claim pp. 1-2; Ayurvedic prescription p. 3; itemized medicine receipt p. 4. Parent beneficiary, mixed-script medicine descriptions and visible item exclusion. |

## Claim form mapping

The printed instruction calls for a separate form for each patient/treatment. Model a claim against one beneficiary and one treatment episode; retain multiple providers, consultations and invoices within the episode. Define episode boundaries explicitly for continuing treatment.

| Printed content | Proposed workspace capture |
| --- | --- |
| Employee name, designation, duty/section, monthly pay, residential address | Employee link and dated submission snapshot; distinguish monthly pay from the entitlement pay basis pending policy mapping |
| Patient name, relationship, age; address where illness occurred | Beneficiary link, relationship and age at treatment; illness-location field |
| Disease, treatment period | Treatment description and start/completion dates; continuing-treatment indicator |
| Doctor/specialist name, qualification/designation, registration number, address | One or more practitioner records and qualification/rate category |
| Consultation dates, number, fee per consultation; residence/chamber | Individual consultation events with date, place, fee and evidence link |
| Injection count/date/fee | Individual service lines or a dated quantity register |
| Diagnostics, dental, spectacles, hospital/laboratory | Typed service lines with provider, date and rate/procedure mapping |
| Accommodation, operation, special nurse/ayah | Inpatient details, dated room/day records, surgery and nursing lines; certificates where applicable |
| Medicine name, quantity, price | Medicine lines linked to prescription and receipt; permit original-script text and an optional normalized description |
| Medicine subtotal, total claimed, less advance, net claim | Reconciled totals with corporation advance adjustment tracked separately |
| Dependency, parent income/residence, spouse coverage declaration, other printed certifications | Applicability-aware declarations, dated acknowledgement and supporting evidence; validate wording against policy before making every legacy statement mandatory |
| Enclosures, date and signature | Document manifest, submission timestamp and acknowledgement/signature workflow |
| Office-only expense summary, passed amount in figures/words, signatures/dates | Category-level scrutiny summary, line adjustments, sanction record and printable office section |

## Engineering implications

- Preserve submitted values. Store allowed amounts and deductions separately, with reason, policy reference, reviewer and time; do not overwrite the applicant's claim.
- Record invoice gross, discount, tax and net paid where relevant. The medicine table may aggregate several purchase lines, so distinguish source invoice lines from claim presentation rows.
- Separate exact scrutiny total from passed-for-payment total. Samples show rounding, but they do not establish a universal rounding rule; verify authorization and convention before implementation.
- Hospital deposits shown on invoices are payments to providers, not automatically corporation medical advances. Avoid counting deposits again as expenses or deducting them as corporation advances.
- Classify documents as prescription/referral, consultation receipt, pharmacy invoice, diagnostics bill, appliance receipt, inpatient itemized bill, discharge summary, estimate/counselling, declaration or certificate. Estimates are distinct from evidence of actual expense/payment.
- Allow one document to support several claim lines and several documents to support one line. Retain page references and original files. Support an 'original seen' verification record without assuming an uploaded scan proves original inspection.
- Include prescribed appliances and physiotherapy in the service model, subject to verified policy eligibility and rates.
- Support individual disallowances, such as a non-admissible receipt item, without rejecting the whole bill. Handwritten marks are evidence of a historical decision, not sufficient proof of its policy rationale.
- Invoice identity, beneficiary and treatment dates need reconciliation and duplicate review. Do not infer claim duplicates from a repeated medicine name alone.
- Match the familiar two-page form in an eventual printable claim and scrutiny output; determine signature roles and approval sequence from authorized workflow requirements, not illegible handwritten initials.
- Keep sample packets out of production seed data and public demos. Use synthetic beneficiaries and amounts for automated fixtures, retaining these packet/page references as private review evidence.

## Remaining validation

Verify handwriting and exact arithmetic at full resolution, reconcile deductions to the governing rate documents, establish rounding policy, and confirm digital declaration/signature requirements. These packets do not demonstrate every claim type or prove the full approval chain.

No application behavior, policy rate or live claim record changed during this review.
