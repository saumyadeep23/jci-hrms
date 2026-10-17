-- Legacy installations use different types for employees.service_book_number.
-- During an employee's first e-Service Book download, the allocator must
-- normalise that legacy value before comparing it to the BIGINT ESB sequence.
-- Without this guard, initial allocation can fail and the PDF endpoint returns
-- HTTP 500.
CREATE OR REPLACE FUNCTION generate_next_esb_number(p_joining_year INTEGER)
RETURNS VARCHAR
LANGUAGE plpgsql
AS $$
DECLARE
    next_number BIGINT;
BEGIN
    IF p_joining_year IS NULL OR p_joining_year NOT BETWEEN 1900 AND 9999 THEN
        RAISE EXCEPTION 'joining year must be a four digit year';
    END IF;

    PERFORM 1 FROM esb_number_sequence WHERE id = 1 FOR UPDATE;

    SELECT GREATEST(
        (SELECT last_allocated_number FROM esb_number_sequence WHERE id = 1),
        COALESCE((SELECT MAX(numeric_sequence) FROM esb_master), 0),
        COALESCE((
            SELECT MAX(CASE
                WHEN service_book_number::TEXT ~ '^[0-9]+$' THEN service_book_number::BIGINT
                ELSE 0
            END)
            FROM employees
        ), 0)
    ) + 1
    INTO next_number;

    UPDATE esb_number_sequence
    SET last_allocated_number = next_number, updated_at = now()
    WHERE id = 1;

    RETURN next_number::VARCHAR || '/' || p_joining_year::VARCHAR;
END;
$$;
