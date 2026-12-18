ALTER TABLE cpf_application ADD COLUMN recovery_start_date date;
ALTER TABLE cpf_loan_applications ADD COLUMN recovery_start_date date;

-- Backlog sanctions retain their historical recovery commencement independently of action timestamps.
UPDATE cpf_application
SET recovery_start_date = (date_trunc('month', sanction_date) + interval '1 month')::date
WHERE sanction_date < (sanctioned_at AT TIME ZONE 'Asia/Kolkata')::date
  AND EXISTS (SELECT 1 FROM cpf_withdrawal_purpose_master p
              JOIN cpf_withdrawal_type_master t ON t.id = p.type_id
              WHERE p.id = cpf_application.purpose_id AND t.is_refundable);

-- For ordinary completed disbursements retain the established next-disbursement-month rule.
UPDATE cpf_application a
SET recovery_start_date = (date_trunc('month', a.disbursed_at AT TIME ZONE 'Asia/Kolkata') + interval '1 month')::date
WHERE a.recovery_start_date IS NULL AND a.disbursed_at IS NOT NULL
  AND EXISTS (SELECT 1 FROM cpf_withdrawal_purpose_master p
              JOIN cpf_withdrawal_type_master t ON t.id = p.type_id
              WHERE p.id = a.purpose_id AND t.is_refundable);

UPDATE cpf_loan_applications l SET recovery_start_date = a.recovery_start_date
FROM cpf_application a WHERE l.cpf_application_id = a.id AND a.recovery_start_date IS NOT NULL;
