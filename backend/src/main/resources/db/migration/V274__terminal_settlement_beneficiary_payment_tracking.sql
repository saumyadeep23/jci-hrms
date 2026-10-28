-- Payments & Remittance Workspace: closes the per-beneficiary payment gap on terminal settlements.
-- TerminalSettlement.disburse() (unchanged, still the authority for the settlement-level lifecycle)
-- records exactly one payment_reference/date for the whole settlement even though a settlement can
-- have multiple TerminalSettlementBeneficiary rows (NOMINEE/LEGAL_HEIR, deceased-employee case) each
-- with independent bank details and a share. These columns let Remittance track and reconcile each
-- beneficiary's own payment separately, without touching terminal_settlements' own status/lifecycle
-- columns or TerminalSettlementService's existing approve()/disburse()/reverseApproved() methods.
ALTER TABLE terminal_settlement_beneficiaries
    ADD COLUMN payment_status     VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (payment_status IN ('PENDING', 'PAID', 'FAILED')),
    ADD COLUMN payment_reference  VARCHAR(120),
    ADD COLUMN payment_date       DATE;
