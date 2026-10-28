-- Payments & Remittance Workspace: maker/checker permissions, reusing the EXISTING FIN_MAKER_DISB/
-- FIN_ADMIN_DISB/FIN_ADMIN disbursement role codes (same architecture as V219/V258/V266) - no new
-- role codes are minted.
--
--   - FIN_MAKER_DISB: views eligible liabilities, prepares/edits draft batches, verifies
--     beneficiaries, submits for authorization. Never authorizes its own batch (enforced in code,
--     not by withholding REMITTANCE_AUTHORIZE alone - a FIN_MAKER_DISB user never holds it anyway).
--   - FIN_ADMIN_DISB: reviews/authorizes/returns, records bank submission, reconciles outcomes,
--     resolves duplicate-payment exceptions, records controlled reversals/recoveries, may export the
--     actionable full-detail bank payment file.
--   - FIN_ADMIN: the same checker authority as FIN_ADMIN_DISB (oversight/escalation, matching how it
--     backs up FIN_ADMIN_DISB on TA5/MED-6/CEA) but deliberately NOT REMITTANCE_PREPARE (not a maker)
--     and NOT REMITTANCE_BANK_FILE_EXPORT (narrower, since it is an oversight role, not an operational
--     disbursement one - see the Payments & Remittance plan's open recommendation on this).

INSERT INTO permissions (code, description) VALUES
    ('REMITTANCE_VIEW',
     'View ready-for-payment liabilities and the masked Payment Register (office/region/HO/ALL_JCI scoped).'),
    ('REMITTANCE_PREPARE',
     'Create/edit draft remittance batches, add/remove items, verify beneficiary details, submit for authorization (maker).'),
    ('REMITTANCE_AUTHORIZE',
     'Authorize or return a submitted remittance batch (checker). Never the batch''s own maker, even if held alongside REMITTANCE_PREPARE.'),
    ('REMITTANCE_BANK_SUBMIT',
     'Record bank submission of an authorized remittance batch (generates the payment advice/export).'),
    ('REMITTANCE_RECONCILE',
     'Record reconciliation outcomes, resubmit an unchanged instruction after a confirmed failure, retry a failed downstream posting.'),
    ('REMITTANCE_REVERSE',
     'Resolve duplicate-payment exceptions and record controlled accounting reversals / confirmed fund recoveries.'),
    ('REMITTANCE_BANK_DETAIL_UNMASK',
     'View unmasked beneficiary bank account/IFSC details on screen.'),
    ('REMITTANCE_BANK_FILE_EXPORT',
     'Export the actionable, full-detail bank payment file (unmasked account numbers/IFSC) for an authorized batch - distinct from the masked register/advice export.')
ON CONFLICT (code) DO NOTHING;

INSERT INTO role_permissions (role_code, permission_code) VALUES
    ('FIN_MAKER_DISB', 'REMITTANCE_VIEW'),
    ('FIN_MAKER_DISB', 'REMITTANCE_PREPARE'),

    ('FIN_ADMIN_DISB', 'REMITTANCE_VIEW'),
    ('FIN_ADMIN_DISB', 'REMITTANCE_AUTHORIZE'),
    ('FIN_ADMIN_DISB', 'REMITTANCE_BANK_SUBMIT'),
    ('FIN_ADMIN_DISB', 'REMITTANCE_RECONCILE'),
    ('FIN_ADMIN_DISB', 'REMITTANCE_REVERSE'),
    ('FIN_ADMIN_DISB', 'REMITTANCE_BANK_DETAIL_UNMASK'),
    ('FIN_ADMIN_DISB', 'REMITTANCE_BANK_FILE_EXPORT'),

    ('FIN_ADMIN', 'REMITTANCE_VIEW'),
    ('FIN_ADMIN', 'REMITTANCE_AUTHORIZE'),
    ('FIN_ADMIN', 'REMITTANCE_BANK_SUBMIT'),
    ('FIN_ADMIN', 'REMITTANCE_RECONCILE'),
    ('FIN_ADMIN', 'REMITTANCE_REVERSE'),
    ('FIN_ADMIN', 'REMITTANCE_BANK_DETAIL_UNMASK')
ON CONFLICT DO NOTHING;
