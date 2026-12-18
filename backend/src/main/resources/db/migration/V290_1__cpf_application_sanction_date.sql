ALTER TABLE cpf_application ADD COLUMN sanction_date date;

-- Keep sanctioned_at as the actual action timestamp, including for backlog entry.
UPDATE cpf_application
SET sanction_date = (sanctioned_at AT TIME ZONE 'Asia/Kolkata')::date
WHERE sanctioned_at IS NOT NULL;
