ALTER TABLE travel_claims ADD COLUMN hr_assessment JSONB;
COMMENT ON COLUMN travel_claims.hr_assessment IS
    'HR line-wise verification/recommendation pinned to a calculation snapshot. Finance remains sanctioning authority.';
