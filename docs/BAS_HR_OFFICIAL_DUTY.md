# HR official-duty attendance regularisation

In BAS Log Import, resolve a pending employee-date using **Official duty (HR regularisation)**. Enter mandatory HR verification remarks (up to 250 characters). The external approval/order reference (up to 200 characters) is optional. The existing BAS_IMPORT_PREPARE permission controls access.

This records full-day official-duty attendance independently of tour approval and TA/DA. It creates no tour, leave application, or synthetic IN/OUT punch. The BAS resolution ledger retains the reference, remarks, HR officer and timestamp. The attendance engine uses that evidence on every recalculation; the existing ON_TOUR attendance code carries full-day payable treatment, with result source HR_OFFICIAL_DUTY and an HR official-duty explanation.

Evidence and the attendance result commit in one transaction. Future dates, conflicting approved/pending leave, and finalised attendance periods/days are rejected. Employee-day and shared payroll-period locks protect the change. Later BAS imports protect the recorded official-duty decision.

No database migration is required. Existing sanctioned-leave resolution remains unchanged.

## UAT

1. Select a pending blank-punch weekday and choose official duty. Verify submission is disabled without remarks; confirm a missing order reference does not prevent submission.
2. Record a verified external order. Confirm the date leaves Pending and appears under Resolved with HR identity, timestamp and the entered reference/remarks.
3. Check the attendance result is a full payable day with HR official-duty remarks. Recalculate and confirm it remains so, without a tour or fabricated punches.
4. Verify approved/pending leave conflicts and finalised periods are rejected without changing the pending row.
5. Verify a repeat resolution is rejected, and a later BAS import protects the official-duty date.

Supporting-document upload is not part of this change; the approval/order reference is optional.
