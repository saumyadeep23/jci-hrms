# JCI HRMS — AWS Production Deployment Checklist

Prepared: 23 October 2026

Scope: React/Vite frontend, Spring Boot/Java 21 backend, ECS Fargate, Application Load Balancer (ALB), RDS PostgreSQL, S3 documents, ECR, and Terraform. Target region: **ap-south-1 (Mumbai)**, as required by the project.

This is a deployment preparation checklist, not a certification of readiness. Source files were reviewed; the AWS account and deployed resources were not inspected. An unchecked item requires verification even if configuration exists in the repository.

For every item, record **owner, status (Pending / In progress / Passed / Blocked / N/A), evidence link, and completion date** in the release tracker. Explain and approve every N/A. Assign named owners before scheduling cutover.

## Vendor-managed delivery model

### Quotation baseline — AWS selected

JCI has selected AWS from WEBSTEP Technologies Private Limited proposal **CRM-1814 dated 16 October 2026**. This records the provider selection, not acceptance of unconfirmed architecture, scope, or commercial terms.

| Quoted item | Amount excluding GST |
|---|---:|
| EC2 application server | INR 7,354/month |
| EC2 database server | INR 7,354/month |
| S3 employee documents/uploads, 1 TB | INR 3,660/month |
| AWS Backup storage, 100 GB | INR 1,758/month |
| Two static public IPv4 addresses | INR 706/month |
| Recurring total | INR 20,832/month; INR 249,984/year |
| One-time managed service cost | INR 60,000 |
| One-time migration cost | INR 35,000 |

At the quotation's stated 18% GST, recurring annual cost is **INR 294,981.12**, one-time charges total **INR 112,100**, and the combined first-year baseline is **INR 407,081.12** including GST. This is arithmetic on the quote, not a validated AWS estimate; usage, tariff and exchange-rate changes are chargeable at actuals. Payment is stated as 100% yearly advance with the work order; clarify treatment of one-time charges. Quote validity is stated as 30 days from issue.

**Resolve before architecture acceptance/work order:**

- [ ] Region: quotation specifies **Hyderabad**, while project infrastructure/documentation requires **Mumbai (ap-south-1)**. Obtain a revised Mumbai quote or a formally approved requirement change, including all deployment configuration impacts.
- [ ] Hosting model: quotation specifies **two EC2 VMs**, each 2 vCPU/4 GB, with a self-managed database VM. Existing project design uses **ECS Fargate and RDS PostgreSQL**. Agree a revised architecture and corresponding price; the two designs must not be treated as equivalent. Adapt the technical checklist after selection.
- [ ] VM details: confirm instance type, CPU architecture, operating system, purchase model, disk type/IOPS, usable disk capacity, and growth plan. The table states 50 GB disk and 250 GB egress for each VM; clarify precisely which transfers and charges this covers.
- [ ] Database isolation: explain the need for two public IPv4 addresses. Require a private database with no public PostgreSQL access; document any other approved use of the second IP.
- [ ] Availability: quote does not specify load balancing, redundant application/database instances, or failover. Obtain the availability/recovery design and incremental cost; agree explicitly if single-server outages are accepted.
- [ ] Management scope: define the service period and deliverables covered by the INR 60,000 one-time managed service charge, including whether ongoing monitoring, OS/PostgreSQL patching, incidents, backups, restore tests, certificate renewals and payroll-window support are included or separately charged.
- [ ] Backup sizing: explain protection of 1 TB of S3 documents plus the database against the quoted 100 GB backup allowance. Specify backup coverage, change assumptions, retention, version protection, RPO/RTO and overage costs; do not assume the figures prove sufficient or insufficient without this design.
- [ ] Complete costing: explicitly include or exclude frontend delivery, DNS/domain, TLS, load balancer, WAF, NAT/endpoints, logs/monitoring, security services, KMS, secret storage, support plan, storage requests/retrieval, data transfer and disaster recovery as applicable. Request an itemized AWS estimate and management-fee breakdown.
- [ ] Commercial control: agree account ownership, JCI billing visibility, usage/spend alerts, approval thresholds for extras, support SLA, acceptance milestones, advance-payment treatment, termination/refund conditions, and exit assistance.

The ECS/RDS items below describe the current project target, not services promised in the quotation. If JCI approves EC2 hosting, replace those items with equivalent tested EC2, operating-system, process supervision, PostgreSQL operations, availability and recovery controls before deployment.

The appointed cloud vendor will set up, deploy, and operate the AWS environment on JCI's behalf. The vendor must provide completion evidence for its responsibilities; JCI retains business acceptance, data ownership, risk acceptance, and final go-live authority. Application code fixes and business validation remain with the application team and JCI unless explicitly included in the vendor's statement of work.

### Responsibility and acceptance matrix

| Deliverable / activity | Execution owner | JCI acceptance owner | Required evidence |
|---|---|---|---|
| AWS account setup, networking, IAM and infrastructure | Cloud vendor | JCI IT/Security | Account inventory, approved architecture, access matrix, reviewed infrastructure plan |
| Domain, DNS, certificates, HTTPS and frontend delivery | Cloud vendor; JCI supplies domain authorization | JCI IT | Domain ownership, routing and HTTPS test results |
| Production builds, application settings and code fixes | Application team; vendor deploys approved artifacts | JCI application owner | Release manifest, configuration checklist, build/test results |
| Database/document migration | Vendor executes approved procedure with application team | JCI HR/Finance and IT | Rehearsal, reconciliation, backup and migration results |
| Security hardening and finding remediation | Vendor for cloud controls; application team for code | JCI Security | Findings register, remediation and independent retest evidence |
| VAPT/audit coordination | Vendor coordinates if contracted; designated auditor performs assessment | JCI Security/compliance owner | Scope, report, retest and required approvals |
| HR/payroll UAT and data validation | JCI business users with application-team support | JCI HR/Payroll/Finance | Signed UAT and reconciliation results |
| Monitoring, backups, patching and incident response | Cloud vendor within agreed service scope | JCI IT/service owner | Dashboards, restore tests, patch records, incident reports |
| Cutover and rollback | Vendor operates cloud; application team supports migrations | JCI release authority | Approved runbook, rehearsal and go/no-go record |
| Billing, capacity and service reporting | Cloud vendor | JCI IT/Finance | AWS cost visibility, budget alerts and monthly service report |
| Exit/transition and operational handover | Cloud vendor | JCI IT | Complete inventory, source/configuration handover and verified access transfer |

Replace team labels with named people and agree dependencies before work starts. Where a vendor subcontracts an activity, record the subcontractor, access scope, and accountable vendor contact.

### Vendor onboarding and contract checklist

- [ ] Agree a statement of work covering setup, staging/production deployment, migration support, ongoing operations, security responsibilities, deliverables, exclusions, acceptance criteria, and change charges.
- [ ] Establish the AWS ownership model. Prefer a JCI-owned account with JCI-controlled root email, recovery methods, MFA, domain ownership, and billing visibility; give the vendor delegated role access. If a vendor-owned account is proposed, approve the ownership, isolation, portability, billing, and exit arrangements before provisioning.
- [ ] Ensure JCI has independent administrative/emergency access and can retrieve its data and backups without depending on one vendor employee. Keep credentials in approved secure storage, not in handover documents.
- [ ] Agree the data-processing/confidentiality terms, approved processing locations, subcontractor approval, access logging, data return/deletion, and incident notification obligations with JCI's designated owners.
- [ ] Define support hours, severity levels, response/restoration targets, escalation contacts, planned maintenance windows, security-incident notification times, and who can authorize disruptive recovery actions. Explicitly cover payroll-period support.
- [ ] Agree measurable availability, backup retention, RPO/RTO, restore-test frequency, patch/vulnerability remediation timelines, capacity thresholds, and reporting frequency. Record dependencies and exclusions for each target.
- [ ] Agree AWS charging arrangements, vendor management fees, licenses, support plans, taxes, budget thresholds, and approval for additional spend or architecture changes. Give JCI access to usage and cost reports.
- [ ] Require individually attributable vendor identities, MFA, least-privilege roles, approved remote access, periodic access reviews, and prompt removal of departing staff. Prohibit shared routine administrator credentials.
- [ ] Define production change approvals, emergency-change procedures, release/rollback authority, evidence retention, and separation between vendor execution and JCI acceptance.
- [ ] Agree delivery milestones: architecture approval, environment readiness, staging rehearsal, security testing, UAT, production cutover, hypercare, and operations acceptance. Tie acceptance to evidence rather than verbal confirmation.
- [ ] Require infrastructure source, deployment workflows, configuration references, architecture diagrams, runbooks, asset inventory, and backup/recovery procedures to be available in JCI-controlled repositories or storage throughout the engagement.
- [ ] Agree an exit plan covering notice period, transition assistance, account/resource transfer where applicable, data/document export, backup usability, key/secret ownership and rotation, access revocation, and confirmed deletion of vendor-held copies after authorized retention.

### Vendor evidence pack required before go-live

1. Approved architecture, AWS account/resource inventory, sizing, and cost estimate.
2. Access matrix, security configuration evidence, open-risk register, VAPT/retest evidence, and required approvals.
3. Exact release manifest, deployment/migration runbook, staging rehearsal, and application/business test results.
4. Backup configuration, successful restore-test results, measured recovery targets, and rollback rehearsal.
5. Monitoring dashboards, tested alert routes, support/escalation matrix, and operating runbooks.
6. Signed vendor readiness declaration plus JCI technical, security, and business acceptance.

### Ongoing vendor service review

- [ ] Review availability, incidents, recurring failures, backup success, restore tests, security alerts, patch status, privileged access, capacity, and costs at the agreed frequency.
- [ ] Track overdue findings and service-level breaches with named owners and due dates; retain incident root-cause reports and corrective actions.
- [ ] Recheck contact lists, JCI emergency access, documentation, and exit readiness after material changes and personnel changes.

The remaining technical checklist applies to the vendor-managed environment. The vendor coordinates closure across teams and supplies cloud evidence; JCI approves business outcomes and release acceptance.

## 1. Scope, approvals, and accountability

Suggested owners: Project Manager, HR/Payroll Lead, Information Security.

- [ ] Freeze the release scope and identify enabled modules; obtain HR, payroll, finance, and IT acceptance for the applicable workflows.
- [ ] Record production domain, AWS account, environment, release commit, frontend artifact, backend image digest, database migration version, and configuration version.
- [ ] Agree expected users, concurrent sessions, payroll/import volumes, availability target, recovery time objective (RTO), and recovery point objective (RPO).
- [ ] Confirm approved residency for databases, documents, logs, backups, support exports, and disaster recovery. Resolve any global-service or cross-region processing implications with the data owner.
- [ ] Confirm applicable privacy, employee-record retention, Aadhaar-related, and government hosting obligations with the designated compliance owner. Obtain the project's required MeitY/GI Cloud, IT Security Committee, STQC, and CERT-In empanelled VAPT decisions/evidence; repository notes alone do not establish legal applicability or compliance.
- [ ] Approve deployment window, employee communication, support contacts, incident escalation, rollback decision maker, and go/no-go authority.

## 2. AWS account and infrastructure

Suggested owners: Cloud/DevOps, Security.

- [ ] Isolate production from development and staging, preferably through separate AWS accounts; restrict production administrative access and enable MFA for privileged access.
- [ ] Configure root-account protection, emergency access, billing/security contacts, resource tags, budget alerts, and required service quotas.
- [ ] Review a production Terraform plan with `environment=prod`; confirm account, Mumbai region, resource names, sizing, encryption, deletion protection, and absence of unintended replacements/deletions.
- [ ] Move Terraform state to a restricted, encrypted, versioned remote backend with supported locking; separate state by environment. Treat state and saved plans as sensitive because secrets may be present.
- [ ] Verify the two-AZ VPC: public ALB subnets, private ECS/database subnets, private ECS tasks without public IP addresses, and production NAT routing per AZ or approved resilient endpoint-based access.
- [ ] Verify security groups allow only ALB-to-backend and backend-to-database traffic on required ports; no public PostgreSQL, backend, SSH, or RDP exposure.
- [ ] Verify IAM task, execution, CI/CD, and operator roles have least privilege; test Secrets Manager and KMS access separately from application permissions.
- [ ] Enable CloudTrail and the approved security monitoring/configuration controls, with protected log destinations and actionable alerts.

## 3. Domain, HTTPS, and frontend delivery

Suggested owners: Cloud/DevOps, Frontend Lead.

- [ ] Approve the frontend hosting design. If using private S3 with CloudFront, use origin access control, block direct public bucket access, and review residency implications. Do not expose the Vite development server in production.
- [ ] Provision validated certificates for the actual domains. Use the ALB's region for its ACM certificate; if CloudFront is selected, account for its ACM certificate requirement in us-east-1 and obtain the required residency exception/interpretation.
- [ ] Configure HTTPS and HTTP-to-HTTPS redirection; set `acm_certificate_arn` for the ALB. Test certificate chain, expiry monitoring, TLS policy, and intended internal encryption requirements.
- [ ] Verify frontend `/api` routing reaches the backend without localhost addresses, development ports, mixed content, or permissive CORS. Test browser refresh on nested application routes.
- [ ] Verify production security headers and content security policy at the actual frontend serving layer, including static assets; scope CORS to approved origins.
- [ ] Configure sensible cache policies: never cache authenticated APIs or sensitive employee documents in shared caches. Test PWA/service-worker upgrades, logout, stale bundles, and offline handling of HR data.
- [ ] Configure and tune WAF rules and rate limits; test valid uploads, reports, and imports to avoid blocking business traffic.

## 4. Backend configuration and availability

Suggested owners: Backend Lead, Cloud/DevOps.

- [ ] Build and run the approved Java 21 image as a non-root user; verify dependency/base-image security findings and use a traceable immutable release image.
- [ ] Verify production Spring profile, JDBC endpoint, database name, credentials, JWT configuration, token lifetimes, allowed origins, document-storage configuration, and all feature flags.
- [ ] Supply all sensitive configuration through approved secret storage, including JWT/signing material and integration credentials. Remove development defaults and test identities; ensure secrets never enter frontend bundles or logs.
- [ ] Verify DB-backed authentication lockout and logout/token revocation across multiple ECS tasks; validate key consistency, rotation, password reset, and session expiry.
- [ ] Keep medical claims disabled unless its outstanding ownership/authorization issue is fixed, retested, and explicitly released; verify the effective production flag and endpoint behavior.
- [ ] Configure at least two healthy backend tasks distributed across AZs for the agreed production availability target. Size CPU/memory and configure autoscaling, connection limits, and scale-in behavior using load-test results.
- [ ] Test ALB health checks, container readiness, startup grace period, graceful shutdown, deployment failure rollback, and recovery after a task is terminated. Limit public health responses to necessary information.
- [ ] Verify scheduled payroll/attendance/notification jobs run once as intended across replicas, with idempotency, overlap protection, retries, and failure reporting. Review any local caches or filesystem/session dependencies.
- [ ] Verify timezone handling, IST business dates, month/year boundaries, file size limits, report timeouts, and long-running job behavior.

## 5. Database, documents, and migration

Suggested owners: Database Administrator, Backend Lead, HR Data Owner.

- [ ] Verify supported PostgreSQL version, RDS Multi-AZ, encryption/KMS permissions, deletion protection, storage headroom/autoscaling, maintenance windows, and application-to-database TLS with certificate verification.
- [ ] Replace broad database access with a least-privilege application account; define a separate controlled migration identity where needed.
- [ ] Rehearse the exact Flyway migrations on a production-like restored database. Validate checksums, duration, locks, compatibility with old/new application versions, and failure recovery; prevent competing migration executions.
- [ ] Inventory source databases and document locations. Reconcile employee counts/IDs, reporting hierarchies, leave balances, payroll year-to-date values, loans, PF/CPF balances, bank details, and document links as applicable.
- [ ] Approve a migration mapping and exception register; obtain HR/finance sign-off on control totals and representative employee records. Restrict and encrypt transfer files.
- [ ] Ensure durable documents use S3 or another approved persistent store rather than ephemeral Fargate disk. Test existing local-file migration, upload/download/delete, restart survival, and access authorization.
- [ ] Verify S3 public-access blocks, encryption, versioning, TLS-only access, scoped IAM, short-lived download access, upload validation, and retention/lifecycle rules, including noncurrent versions.
- [ ] Resolve the recorded field-level encryption/key-management decision for sensitive identifiers and financial fields; verify masking, privileged access audit trails, and absence of full sensitive values in logs/exports.
- [ ] Resolve the recorded repository database-dump and potentially sensitive artifact review; document containment, authorized cleanup, and credential rotation if exposure is confirmed. Exclude dumps and secrets from release artifacts.

## 6. Security and business validation

Suggested owners: QA, Security, HR/Payroll/Finance Leads.

- [ ] Execute backend verification, frontend production build/lint/tests, integration tests, and migration tests; retain results against the exact release commit.
- [ ] Perform runtime VAPT on the release candidate and production-like AWS configuration; close and retest release-blocking findings. Reconcile the existing VAPT register and remediation summary with current evidence.
- [ ] Test access as employee, manager, HR, payroll, finance, and administrator. Attempt cross-employee access, identifier manipulation, unauthorized exports, and access to another user's documents.
- [ ] Complete UAT for enabled modules: employee lifecycle/service book, attendance, leave, approvals, payroll/payslips, PF/CPF, loans, claims, and reports as applicable.
- [ ] Reconcile payroll calculations and payment/export totals with approved reference results; verify dual control and prevent duplicate finalization or payment-file generation.
- [ ] Load-test expected peaks including payroll processing, report exports, bulk imports, and document uploads; record acceptable response times, error rates, memory, and database connection use.
- [ ] Validate configured email/SMS/SSO/attendance/bank or statutory integrations, including production credentials, endpoint allowlists, callbacks, retries, delivery failures, and duplicate protection. Use controlled recipients during rehearsal.

## 7. Backups, monitoring, and operating procedures

Suggested owners: Cloud Operations, DBA, Support.

- [ ] Approve database backup/PITR retention and document backup coverage against RPO/RTO. The current Terraform database retention is seven days; confirm whether that meets business requirements.
- [ ] Restore database and documents into an isolated environment and run application checks. Measure recovery time and data loss; document KMS/secret/configuration recovery and authorized access to restored data.
- [ ] Document and rehearse recovery for database failure, AZ loss, accidental deletion, compromised credentials, and application/schema failure. Approve a recovery design compatible with the Mumbai residency constraint; Multi-AZ alone is not a backup or regional disaster recovery plan.
- [ ] Configure dashboards and alerts for ALB errors/latency/unhealthy targets, ECS task failures/CPU/memory, RDS capacity/connections/storage, failed jobs, backup failures, and integration failures.
- [ ] Verify log redaction, correlation IDs, retention, protected HR audit trails, and administrative access records. Ensure monitoring can distinguish a reachable application from failing payroll or approval workflows.
- [ ] Test alert delivery to named responders and provide runbooks for restart, scaling, secret rotation, user access incidents, database restore, and vendor escalation.

## 8. Release pipeline and rollback

Suggested owners: DevOps, Release Manager, DBA.

- [ ] Add protected staging/production deployment workflows. The inspected workflow targets the dev ECS cluster/service; verify production ECR repository names against Terraform outputs rather than copying development values.
- [ ] Include frontend changes, infrastructure changes, database migrations, and production configuration in release controls. The inspected backend workflow does not deliver the frontend.
- [ ] Use tightly scoped GitHub OIDC trust, protected branches/environments, production approvals, deployment concurrency controls, and no long-lived AWS keys.
- [ ] Promote the same tested backend/frontend artifacts through staging and production; retain image digests, previous task definition, frontend release, and deployment evidence.
- [ ] Rehearse rollback. Distinguish application rollback from schema/data recovery; use backward-compatible migrations or an approved recovery procedure. Define how to preserve/reconcile writes accepted after cutover if a restore becomes necessary.
- [ ] Set measurable rollback triggers, observation duration, decision deadline, and responsible approver; verify the previous release remains deployable.

## 9. Cutover sequence

Suggested owners: Release Manager coordinating all teams.

- [ ] Confirm all mandatory gates are passed, owners are available, changes are frozen, and user communication is issued.
- [ ] Capture recoverable pre-release database/document backups and record the recovery point; confirm restore evidence is available.
- [ ] Pause affected writes, scheduled jobs, integrations, and legacy processing as required; take the final delta and reconcile counts/totals.
- [ ] Execute the approved migration and deploy the approved backend/frontend/configuration; verify ECS stability and health before admitting users.
- [ ] Switch DNS/routing as planned; verify resolution, HTTPS, API routing, login, role permissions, one complete approval workflow, document access, and a representative report/payslip.
- [ ] Obtain HR/payroll and technical acceptance, re-enable jobs/integrations in a controlled order, and verify no duplicate processing.
- [ ] Monitor during the agreed observation period; invoke rollback if thresholds are exceeded, or record go-live approval and communicate availability.

## 10. Post-deployment and handover

Suggested owners: Operations, Support, HR/Payroll Lead.

- [ ] Maintain an agreed hypercare period with named responders; review errors, security events, delayed jobs, user issues, and capacity daily.
- [ ] Verify the first production backup succeeds and the next restore test is scheduled; verify retention and audit capture in production.
- [ ] Reconcile the first payroll/business cycle, approvals, exports, and integration results; obtain business sign-off.
- [ ] Hand over architecture, environment inventory, approved configuration references, dashboards, runbooks, recovery evidence, support ownership, and access procedures.
- [ ] Remove temporary access/test accounts and migration files according to approved retention rules; review actual AWS spend and optimize after stability is demonstrated.

## Go/no-go record

| Approval | Named approver | Evidence / date | Decision |
|---|---|---|---|
| HR and payroll UAT/data reconciliation | | | |
| Security, VAPT and compliance gates | | | |
| AWS infrastructure, HTTPS and availability | | | |
| Migration, backup restore and rollback rehearsal | | | |
| Operations monitoring and support readiness | | | |
| Final release authorization | | | |

**Go-live gate:** Every applicable mandatory item has evidence and owner acceptance; no unresolved release-blocking security/data-integrity issue remains; migration, recovery, monitoring, and rollback are demonstrated. Any proposed exception requires documented risk ownership and the relevant approval and cannot override a mandatory legal or organizational requirement.

## Basis and references

Project sources reviewed: `README.md`, `CLAUDE.md`, `docs/DEPLOYMENT.md`, `infra/main.tf`, `.github/workflows/ci-cd.yml`, `frontend/package.json`, `backend/pom.xml`, and `VAPT_READINESS_REPORT.md` including its remediation-status section. Readiness notes may be historical; validate current behavior before closing an item.

- [AWS Well-Architected Framework](https://docs.aws.amazon.com/wellarchitected/latest/framework/) — architecture and operational review baseline.
- [AWS Security Checklist](https://d1.awsstatic.com/whitepapers/Security/AWS_Security_Checklist.pdf) — account isolation, identity, secrets, and security monitoring.
- [AWS Reliability: Back up data](https://docs.aws.amazon.com/wellarchitected/latest/reliability-pillar/back-up-data.html) — backup coverage, encryption, automation, and recovery testing.
