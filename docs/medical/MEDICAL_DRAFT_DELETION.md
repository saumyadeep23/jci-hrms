# Medical draft deletion — 26 October 2026

Employees can select an own, never-submitted DRAFT and choose **Delete Draft**.
Confirmation explicitly covers all uploaded supporting documents and warns that
the operation cannot be undone. The claim list, selected detail and employee
dashboard are refreshed after successful deletion; a failed request preserves
the draft on screen.

The DELETE portal endpoint uses the existing claim authorization and server-side
ownership checks. A write lock serializes draft edits/deletion with submission.
Non-DRAFT, payment-reserved and previously submitted claims (including returned
drafts with submission history) cannot be deleted through this action.

The claim is soft-deleted for audit. Its supporting medical document links,
employee-document metadata, bill-line evidence links and invoice identity rows
are removed transactionally. This frees the never-submitted invoice for later
legitimate use. Bill-line data remains attached to the deleted claim for audit;
the claim and its evidence endpoints are no longer accessible operationally.
Shared documents are not purged; foreign references prevent deletion and roll
back the transaction.

V276 adds a durable file-cleanup queue containing claim ID, employee code, server
storage key, correlation ID, attempts, failure code and completion timestamp.
Files are purged only after commit, through the existing storage interface.
An immediate cleanup is attempted; incomplete cleanup is retried every minute.
The purge is idempotent and accepts already-absent files on retry. A transaction
rollback never removes the files. Original invoices/prescriptions are not kept
as supporting files for deleted unsubmitted drafts.

No existing operational claim or attachment was deleted while implementing this
feature. Backend deployment/restart must apply V276 before use.

Validation: 23 backend tests passed across portal ownership/state checks, existing submissions, committed linked-attachment removal, rollback protection and cleanup retries. All 10 MyMedicalClaimsPage frontend tests passed; Vite production build passed. Tests used the isolated disposable PostgreSQL database. Live browser walkthrough and operational deployment were not performed.

## MED-12A update — 26 October 2026: generation evidence retention stated explicitly

V277 adds the document-to-draft generation pipeline's own tables
(`medical_claim_draft_generations`, `..._document_results`, `..._lines`,
`..._line_decisions` - see MEDICAL_WORKSPACE_IMPLEMENTATION_PLAN.md's MED-12 entry). Draft
deletion's existing behavior is extended to these tables by the **same rule already in force
above**, stated here explicitly rather than left implicit:

- **Removed** on discard: the stored document files/images themselves (via the existing durable
  purge queue, unchanged), the `medical_claim_documents` metadata rows, and invoice-identity
  reservations (unchanged).
- **Retained** on the soft-deleted claim for audit: the generation run rows, the per-document
  extraction snapshots, and the generation lines - in the same retention class as the bill lines
  already kept today. This content is real, not merely technical metadata: it can include a
  patient name as read off a document, item/medicine descriptions, provider names, and a
  treatment/practitioner narrative. This is the same retention class the claim's own
  `treatmentDescription` and dependent/beneficiary fields already get today (also real content,
  also already retained on a soft-deleted claim after this feature's own deletion flow) - a
  deliberate, consistent choice, not an oversight.

The only schema change needed to support this safely: `source_document_id` on both new generation
tables is `ON DELETE SET NULL` (not `CASCADE`), since the referenced `medical_claim_documents` row
is hard-deleted on discard while the generation evidence referencing it is not; each generation
line/document-result snapshots its own copy of the document type so the record stays meaningful
even after the document metadata row is gone. Verified by a new test,
`MedicalDraftAttachmentDeletionTest.deletionKeepsGenerationEvidenceForAuditWhileStillRemovingTheDocumentAndFile`.
