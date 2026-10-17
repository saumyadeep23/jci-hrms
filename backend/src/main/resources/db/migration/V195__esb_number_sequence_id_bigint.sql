-- Align the prototype's integer sequence key with the ESB entity Long key.
ALTER TABLE esb_number_sequence
    ALTER COLUMN id TYPE BIGINT USING id::BIGINT;
