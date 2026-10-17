-- EL Encashment: employee-initiated withdrawal, pre-sanction only.
-- The 50% maximum-encashment ceiling (rule E3) is enforced in LeaveEncashmentService.apply() against
-- the authoritative available EL balance at application time - it needs no new column, so this
-- migration only adds what withdrawal (rules E7/E8) genuinely requires.
ALTER TABLE leave_encashment_application ADD COLUMN withdrawn_at timestamptz;
ALTER TABLE leave_encashment_application ADD COLUMN withdrawal_reason varchar(500);

-- DB-level backstop (belt-and-braces alongside the application-level check in
-- LeaveEncashmentService.withdraw()): an application can only be marked withdrawn while both gates
-- are still PENDING - once HR or Finance has decided it, it's a sanction or a rejection, not a
-- pending request, and there is no unilateral employee undo.
ALTER TABLE leave_encashment_application ADD CONSTRAINT ck_leave_encashment_withdrawal_pre_sanction
    CHECK (withdrawn_at IS NULL OR (hr_approval_status = 'PENDING' AND finance_approval_status = 'PENDING'));
