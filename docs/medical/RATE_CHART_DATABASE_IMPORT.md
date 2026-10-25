# Four-chart medical rate import — 24 October 2026

Imported into the local Docker database `jcihrms` (container `jci-hrms-local-db`).
This is an actual database write, not only a prepared CSV. No Flyway history was modified.

## Application masters

| Source | Pending master records |
| --- | ---: |
| Approved Bed Charge Rate.pdf | 101 |
| Approved package charges.pdf | 453 |
| JCI Medical Book New Rate 2025 - Annex - A & B.pdf | 2,078 |
| Spectacles.pdf | 1 |
| Total | 2,633 |

Every record is `PENDING_REVIEW`, with verified employee **2827 / BITAN BISWAS**
(employee ID 128) as submitting maker, as explicitly instructed by the user.
Undated schedules use **1 October 2026**, confirmed by the user. Spectacles retains
its printed **16 November 2022** effective date and 24-month recurrence reference.
No imported row is active. A different authorized employee must review/approve
appropriate rows using the application's existing maker/checker workflow.

## Source catalogue

`medical_rate_import.source_documents` retains all four original PDFs, file hashes,
page counts and extracted page text. `medical_rate_import.chart_entries` holds
2,285 source entries. Grade expansion accounts for the larger master count.
`medical_rate_import.master_links` connects each generated master to its exact
source row/grade. Master item codes identify source rows, not finalized clinical
codes; consolidation and clinical mapping remain review tasks.

The import scripts are under `docs/medical/rate-import/`. The source catalogue is
an explicit operational import schema, separate from application/Flyway tables.
No other environment automatically receives this import through migrations.

## Verification

- Queried database status, source totals, maker and effective dates after commit.
- Repeated pending-master import: no duplicate records created.
- Compared original PDF content checksums against the stored database bytes: all match.
- Receipt: `rate-import/database-import-receipt.json`.

## Required review before activation

- Units not explicitly established are `UNVERIFIED`; no automatic rate-times-quantity assumption was introduced by this import.
- Tentative categories for extracted hospital charges need verification; a listed hospital charge is not automatically a reimbursable entitlement.
- The third bed-grade label is obscured. Its source rows remain unresolved, with null grade and explicit warning; these must not be activated as universal rates.
- Cardiac director/other scopes use existing board/non-board grade flags; verify business applicability.
- Preserve repeated procedures, conflicting SNRT entries, consultation overlaps and source precedence for checker resolution rather than silently merging them.
- Handwritten bed-chart amendments are preserved in the original source PDF, but were not separately made into active entitlements.
- Recurrence enforcement and other implementation blockers documented in the implementation plan are unaffected.

Database import is complete for the recorded rows. Verification and activation of
usable eligibility masters remain separate steps; employees do not yet receive
these pending rates through ACTIVE-only eligibility lookup.
