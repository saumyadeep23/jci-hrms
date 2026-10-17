-- V146 made middle_name/last_name optional and installed the null-safe name trigger.
-- Repair rows that existed before that trigger so SQL views/reports also never display a literal "null".
UPDATE employees
SET full_name = concat_ws(' ', NULLIF(btrim(first_name), ''), NULLIF(btrim(middle_name), ''), NULLIF(btrim(last_name), ''))
WHERE full_name IS DISTINCT FROM concat_ws(' ', NULLIF(btrim(first_name), ''), NULLIF(btrim(middle_name), ''), NULLIF(btrim(last_name), ''));
