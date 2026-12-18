ALTER TABLE travel_claims ADD COLUMN finance_sanction_detail JSONB;
COMMENT ON COLUMN travel_claims.finance_sanction_detail IS
    'Finance line-wise sanction, difference remarks, mandatory checking declaration and reconciled payment totals.';
