-- Preserve compatibility with the manually-created POST-01 audit register.
--
-- Some established databases retain post_number as a NOT NULL audit identifier, while a clean
-- POST-02 database obtains post_audit_event from V140 without that legacy column.  The JPA event
-- mapping writes the number from the associated PostMaster; this additive column keeps both
-- shapes valid without changing or deleting historical audit rows.

ALTER TABLE post_audit_event
    ADD COLUMN IF NOT EXISTS post_number VARCHAR(10);

-- Backfill only rows that have no retained number, from their linked post.  Existing legacy audit
-- values remain untouched; orphaned historical events remain representable because the column is
-- intentionally not made stricter on clean databases.
UPDATE post_audit_event event
SET post_number = post.post_number
FROM post_master post
WHERE event.post_number IS NULL
  AND event.post_id = post.id
  AND post.post_number IS NOT NULL;
