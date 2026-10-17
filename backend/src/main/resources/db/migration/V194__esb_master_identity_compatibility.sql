-- ESB identity fields absent from the original master prototype.
ALTER TABLE esb_master ADD COLUMN IF NOT EXISTS service_book_number VARCHAR(40) NOT NULL DEFAULT 'MIGRATED/0000';
ALTER TABLE esb_master ADD COLUMN IF NOT EXISTS joining_year INTEGER NOT NULL DEFAULT 1900;
