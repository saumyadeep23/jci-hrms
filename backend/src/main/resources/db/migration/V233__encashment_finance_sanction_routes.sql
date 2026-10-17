ALTER TABLE leave_encashment_application
  ADD COLUMN IF NOT EXISTS finance_sanctioned_gross_amount NUMERIC(12,2),
  ADD COLUMN IF NOT EXISTS finance_tds_amount NUMERIC(12,2) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS finance_net_amount NUMERIC(12,2),
  ADD COLUMN IF NOT EXISTS finance_payment_route VARCHAR(30),
  ADD COLUMN IF NOT EXISTS scheduled_payroll_year INTEGER,
  ADD COLUMN IF NOT EXISTS scheduled_payroll_month INTEGER,
  ADD COLUMN IF NOT EXISTS finance_recalled_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS finance_recall_reason VARCHAR(1000);
