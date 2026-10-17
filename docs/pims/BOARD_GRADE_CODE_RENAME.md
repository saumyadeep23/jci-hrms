# Board grade code change — 5 October 2026

Approved mapping: E8 → BLC-D; E9 → BLC-C.

Migration: `V173_1__rename_board_grade_codes.sql` (Flyway 173.1). This isolates the nomenclature change from the separate V174 LTC release.

Updates pay-scale and grade-scale codes, designation references, employment-category and pay-fixation references, contractual/outsourced code references and optional Oracle staging values. Numeric scale IDs, pay values, cadre and hierarchy levels remain unchanged. ID-based foreign keys need no remapping.

Historical audit snapshots retain their original labels, as agreed. Migration history and this document record the nomenclature transition. Existing code-based foreign keys are deferred within the migration transaction, validated, then restored to their original non-deferrable state.

The authority resolver recognizes both new labels and legacy labels for compatibility. The grade-master screen displays the new board nomenclature. Historical migrations are not rewritten.

Disposable test: `BoardGradeRenameIT` checks mapping, unchanged IDs/pay/hierarchy, unchanged audit evidence and restoration of a real code foreign key.

Operational deployment: Flyway 173.1 SUCCESS. Pay-scale IDs 10/8 resolve to BLC-D/BLC-C; grade-scale IDs 2/1 resolve to BLC-D/BLC-C. Post-deployment database-wide text/JSON inspection found old codes only in the 24 agreed historical `audit_logs.after_state` records. Pay and grade row fingerprints (excluding renamed labels) and audit fingerprints match the pre-deployment values. All four original scale-code foreign keys remain non-deferrable. V174 was not deployed.
