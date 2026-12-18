# Head Office below-E1 leave routing

Effective date: 6 November 2026, based on the user's policy direction.

For an active Head Office substantive sanctioned post at E0 or S5-S1
(grade hierarchy levels 10-15), the new standard leave rule is
`HO_BELOW_E1_POST_ACCEPTING_AUTHORITY`, priority 110, all departments.
E1 (level 9), E2 and higher grades retain their existing rules.

The route uses the applicant POST's own configured stages in this order:

1. Operational reporting POST.
2. Administrative reporting POST, if configured.
3. Accepting authority POST, whose effective incumbent is the final sanctioner.

Officers appearing in more than one stage are included once. When that officer
also holds the accepting POST, the officer appears at the final sanction stage.
Each stage uses current effective active incumbency, preferring a substantive
holder, then an additional-charge holder as in existing leave routing.
Inactive, vacant or ambiguous authority posts and self-approval fail closed.
An accepting POST must be explicitly configured; there is no department-rule fallback.

Explicit leave-category authority overrides retain their existing precedence.
New leave submissions select their route and effective rule using the current
India date (Asia/Kolkata), independently of the requested leave start date. The
routing date is saved on every route step. Explicit dated diagnostics still use
their requested diagnostic date. Existing applications keep their saved routes
unless an explicit audited correction is requested.

LV-216 was corrected at the user's request while all three route steps were still
pending and no authority action had occurred. Its route is now Saumyadeep Ghosh
(2801) -> Avik Saha (2808) -> Kaushik Rakshit (2930), routing date 6 November 2026.
The complete old/new route rows are preserved in audit_logs under
LeaveApplicationRoute / 216. Leave dates, current first assignee and balances were
not changed. Other saved applications were not rewritten.

The rule uses routing mode `POST_STRUCTURE`. Its functional-role catalogue entry
is an authority-stage label, not a functional-charge assignment or access grant.
Migration V282 adds this role label and the effective-dated rule using existing
table permissions. It does not change table ownership or access permissions.

Validation: 35 focused tests passed, including actual Spring transaction handling
for bulk diagnostics, POST-stage ordering, duplicate officers, missing/vacant
accepting POSTs, self-approval, the E1 boundary, existing category overrides and
preservation of existing snapshots.

At initial inspection, employees 2865, 2928, 2955 and 2960 had no accepting POST
configured. Their POST structure needs correction before a standard route can resolve.

Deployment note: the first deployment attempted an additional resolver-type
constraint and could not start because the service account did not own the rule
table. The failed migration rolled back; the prior release was restored. The
revised migration uses the existing routing-mode field and needs no schema alteration.
