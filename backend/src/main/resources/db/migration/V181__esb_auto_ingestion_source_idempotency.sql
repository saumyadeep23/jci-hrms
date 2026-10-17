-- One approved source transaction can legitimately create entries in two Parts (promotion: III and IV).
DROP INDEX uq_esb_ledger_source;
CREATE UNIQUE INDEX uq_esb_ledger_source_part ON esb_event_ledger(esb_master_id, part_number, source_module, source_transaction_id)
    WHERE source_module IS NOT NULL AND source_transaction_id IS NOT NULL;
