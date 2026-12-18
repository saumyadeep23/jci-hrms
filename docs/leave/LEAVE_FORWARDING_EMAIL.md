# Leave forwarding email

Successful `LeaveApplicationService.forward` queues one notification for the next officer resolved by the configured authority route. A combined application produces one email listing all its segments. The requested officer supplied by a client is not used to select the recipient.

The HTML email includes the applicant name/code, application references, leave types, dates in DD-MM-YYYY, days, sessions, forwarding officer and remarks. It links to `/leave-approvals` using the configured `HRMS_PUBLIC_URL`. Leave reasons and supporting documents are not included. User-supplied content is HTML-escaped.

Migration V292 creates `leave_forwarding_email_queue`. Queue insertion and forwarding share a transaction; rollback leaves no message to send. The scheduled dispatcher processes one committed row per minute, with row locking across application instances. The interval can be configured through `hrms.leave.forwarding-email.poll-ms`.

The recipient's official email is preferred, falling back to personal email. Missing addresses are recorded as `NO_ADDRESS`. SMTP failures retry every five minutes, up to five attempts, then become `FAILED`. With the logging-only mail provider, rows remain `PENDING`. Configure the existing SMTP provider, including `HRMS_SMTP_PASSWORD`, for delivery. Scheduling must be enabled.

Operational inspection (do not export email bodies or addresses to general logs):

```sql
SELECT id, application_id, status, attempts, created_at, next_attempt_at, sent_at
FROM leave_forwarding_email_queue
ORDER BY id DESC;
```

After correcting an address or SMTP issue, an administrator can explicitly requeue the affected `NO_ADDRESS`/`FAILED` row with a verified recipient and reset attempts. Existing forwarding history is not backfilled automatically.

`SENT` means accepted by the configured mail provider, not confirmed mailbox delivery. A process/database failure after SMTP acceptance but before the queue update commits can cause a duplicate message on retry. Authentication and current-assignee checks still apply when opening the workbench.

Validation covers combined email content and escaping, recipient fallback, missing addresses, suppression, successful dispatch, failed-delivery retry, and wiring to the resolved forwarding assignment. No mail is sent by unit tests.
