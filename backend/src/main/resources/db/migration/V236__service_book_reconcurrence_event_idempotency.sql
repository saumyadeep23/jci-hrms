-- A recalled, unpaid EL encashment keeps both its original sanction and its
-- compensating reversal in the e-Service Book.  If Finance subsequently
-- re-concurs the claim, LeaveFinancialRevisionService creates a new payable
-- event for that same application.  The former index keyed only by application
-- id (and arrear revision id), incorrectly rejected that legitimate new
-- sanction entry.
--
-- Keep the exact-once guard, but key an original/re-concurred sanction by its
-- immutable payable event as well.  Arrear entries remain separately keyed by
-- leave_revision_id.  The migration changes no Service Book row or leave data.
DROP INDEX IF EXISTS uq_service_book_leave_source;

CREATE UNIQUE INDEX uq_service_book_leave_source
    ON employee_service_book(
        leave_source_type,
        leave_source_id,
        COALESCE(leave_financial_event_id, 0),
        COALESCE(leave_revision_id, 0)
    )
    WHERE leave_source_type IS NOT NULL;
