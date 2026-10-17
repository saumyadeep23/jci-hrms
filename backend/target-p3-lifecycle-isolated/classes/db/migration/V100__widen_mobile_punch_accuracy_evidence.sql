-- Browser-provided geolocation accuracy is attendance evidence. NUMERIC(6,2)
-- overflowed for a valid degraded reading of 1,000,000 metres and caused the
-- punch transaction to fail with PostgreSQL SQLSTATE 22003. An unconstrained
-- NUMERIC preserves the measurement exactly; it does not define an attendance
-- policy threshold or make an inaccurate position acceptable.
ALTER TABLE mobile_punches
    ALTER COLUMN accuracy_meters TYPE NUMERIC;
