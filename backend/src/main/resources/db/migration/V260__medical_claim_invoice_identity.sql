-- V260: MED-9 - Medical Bill Workspace: Duplicate Invoice Prevention
--
-- Canonical invoice identity = normalized(provider name) + normalized(invoice number) + document
-- date - deliberately NOT the amount (see MedicalInvoiceIdentityService's own javadoc: including
-- amount in the key let a changed amount silently build a different key and bypass detection,
-- exactly the fraud vector this table exists to catch) - reserved via a transactional unique
-- constraint on canonical_key, the same "insert-or-fetch inside one transaction"
-- idempotent-reservation idiom as ClaimSupplementaryBillService.createFor's idempotency_key
-- (V204), applied here to invoice identity instead of payment idempotency. The amount column
-- below is retained as corroborating evidence surfaced in the collision message, not as part of
-- the match key. A second claim (or the same claim's second document) cannot reserve the same
-- invoice identity; MedicalInvoiceIdentityService surfaces this as a clear "already claimed
-- elsewhere" error (naming both amounts when they differ) rather than silently allowing
-- double-counting.
--
-- Reservation happens only once an invoice_number is actually known (at MedicalClaimDocument.identify()
-- time) - a document with no recorded invoice number is NOT reserved and NOT deduplicated; this is a
-- documented gap (MEDICAL_WORKFLOW_REQUIREMENTS.md itself notes "exact file hashes... are not
-- sufficient" and leaves "partial invoice claims" as a future design decision), not a silent exception.
--
-- Release (invoice identity freed for legitimate reuse, e.g. a corrected invoice number, or a
-- rejected claim) is explicit and auditable (released_at + release_reason) - never inferred from a
-- timeout, and never performed once a claim has reached APPROVED_BY_FINANCE
-- (MEDICAL_WORKFLOW_REQUIREMENTS.md: "Paid invoice claims cannot be released for reuse").
--
-- NOT applied to operational jcihrms.
-- Flyway head after this migration: V260.
-- ============================================================================

CREATE TABLE medical_invoice_identities (
    id                      BIGSERIAL       PRIMARY KEY,

    canonical_key            VARCHAR(500)    NOT NULL,

    claim_document_id         BIGINT          NOT NULL UNIQUE
        REFERENCES medical_claim_documents(id) ON DELETE CASCADE,

    issuer_provider_name       VARCHAR(200)    NOT NULL,
    invoice_number              VARCHAR(100)    NOT NULL,
    document_date                DATE            NOT NULL,
    amount                        NUMERIC(12,2)   NOT NULL,

    reserved_at                   TIMESTAMPTZ     NOT NULL DEFAULT now(),

    released_at                   TIMESTAMPTZ,
    release_reason                 TEXT
);

-- Partial unique index (not a plain UNIQUE constraint): a released row must free its canonical_key
-- for legitimate reuse (e.g. a corrected invoice number) - mirrors MED-1's "at most one ACTIVE row"
-- partial-unique-index pattern (V253). Only currently-reserved (released_at IS NULL) rows compete.
CREATE UNIQUE INDEX uq_medical_invoice_identity_canonical_key_reserved
    ON medical_invoice_identities(canonical_key) WHERE released_at IS NULL;

CREATE INDEX ix_medical_invoice_identities_claim_document ON medical_invoice_identities(claim_document_id);

COMMENT ON TABLE medical_invoice_identities IS
    'MED-9: one row reserves one canonical invoice identity across the whole system (every '
    'employee, every claim) - the unique constraint on canonical_key IS the duplicate-invoice '
    'guard. released_at/release_reason record an explicit, auditable release (e.g. a rejected '
    'claim or a corrected invoice number) - never inferred, never performed once paid.';
