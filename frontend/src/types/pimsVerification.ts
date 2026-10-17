/** Mirrors backend PimsDataVerificationDtos (PIMS P6 Master Data Governance). The server is the only authority for state, capabilities and scope. */

export type PimsVerificationDomain =
  | 'PERSONAL_BIODATA' | 'ADDRESS' | 'SOCIAL_STATUTORY' | 'BANK' | 'QUALIFICATION' | 'PAST_SERVICE' | 'FAMILY_NOMINEE' | 'SERVICE_POSTING'

export type PimsVerificationState = 'PENDING' | 'IN_PROGRESS' | 'VERIFIED_LOCKED'

export type PimsGovernanceRoute =
  | 'DIRECT_SELF_UPDATE' | 'CHANGE_REQUEST' | 'RESTRICTED_CHANGE_REQUEST' | 'SPECIALISED_WORKFLOW' | 'WORKFLOW_CONTROLLED'
  | 'SYSTEM_CONTROLLED' | 'VIEW_ONLY' | 'REPORT_DISCREPANCY' | 'PERMANENTLY_LOCKED'

export interface PimsReadinessIssue { code: string; message: string }

export interface PimsEvidenceView {
  linkId: number; documentId: number; category: string; title: string | null
  /** ePF documentary verification - independent of PIMS data verification. */
  documentVerificationStatus: string; currentVersion: boolean; linkedAt: string; linkedById: number
}

export interface PimsIssueView {
  id: number; employeeId: number; domain: PimsVerificationDomain; source: 'HR_REVIEW' | 'EMPLOYEE_DISCREPANCY'; fieldCode: string | null
  description: string; status: 'OPEN' | 'RESOLVED'; raisedById: number; raisedAt: string; resolvedById: number | null; resolvedAt: string | null
  resolutionRemarks: string | null; version: number
}

export interface PimsGovernedFieldView {
  fieldCode: string; domain: PimsVerificationDomain; label: string; route: PimsGovernanceRoute
  implemented: boolean; serviceSignificant: boolean; owner: string
}

export interface PimsDomainView {
  domain: PimsVerificationDomain; label: string; state: PimsVerificationState; version: number | null; nilDeclared: boolean; draftRemarks: string | null
  startedAt: string | null; startedById: number | null; lastActivityAt: string | null; lastActivityById: number | null
  verifiedAt: string | null; verifiedById: number | null; verificationRemarks: string | null
  values: Record<string, string>; recordCount: number; openIssueCount: number; evidenceRequired: boolean
  evidence: PimsEvidenceView[]; readiness: PimsReadinessIssue[]
  canStart: boolean; canSaveDraft: boolean; canVerify: boolean; governedFields: PimsGovernedFieldView[]
}

export interface PimsEmployeeVerificationView {
  employeeId: number; employeeCode: string; fullName: string; officeName: string | null; employmentStatus: string
  pendingDomains: number; inProgressDomains: number; lockedDomains: number; domains: PimsDomainView[]; issues: PimsIssueView[]
}

export interface PimsWorklistRow {
  employeeId: number; employeeCode: string; fullName: string; officeName: string | null; employmentStatus: string
  pendingDomains: number; inProgressDomains: number; lockedDomains: number; openIssues: number
  lastActivityAt: string | null; ageingDays: number; overallState: PimsVerificationState
}

export interface PimsWorklistPage { content: PimsWorklistRow[]; totalElements: number; page: number; size: number }

export interface PimsDashboard {
  totalMigratedEmployees: number
  employeeStates: { pending: number; inProgress: number; verifiedLocked: number }
  domainProgress: { domain: PimsVerificationDomain; label: string; pending: number; inProgress: number; verifiedLocked: number }[]
  exceptions: { openTotal: number; employeesAffected: number; hrRaised: number; employeeDiscrepancies: number }
  pimsEvidenceCoverage: { verificationsStarted: number; withLinkedEvidence: number }
  documentDigitisation: { employeesInScope: number; employeesWithDocuments: number; currentDocuments: number; documentsVerified: number; documentsPending: number; documentsRejected: number }
  dailyProgress: { day: string; started: number; verified: number }[]
  ageing: { bucket: string; inProgressDomains: number }[]
  processing: { verifierId: number; verifierName: string; domainsVerified: number }[]
}

export interface PimsGovernanceMatrix { matrixStatus: string; fields: PimsGovernedFieldView[] }

/** Personal-file list item (subset) used only as the evidence picker - the existing e-Personal File API is reused, never duplicated. */
export interface PimsEpfDocumentOption { id: number; title: string | null; documentTypeName: string | null; verificationStatus: string; currentVersion: boolean }

export const DOMAIN_ORDER: PimsVerificationDomain[] = [
  'PERSONAL_BIODATA', 'ADDRESS', 'SOCIAL_STATUTORY', 'BANK', 'QUALIFICATION', 'PAST_SERVICE', 'FAMILY_NOMINEE', 'SERVICE_POSTING',
]

export const ROUTE_LABEL: Record<PimsGovernanceRoute, string> = {
  DIRECT_SELF_UPDATE: 'You can update this directly',
  CHANGE_REQUEST: 'Change request (HR approval)',
  RESTRICTED_CHANGE_REQUEST: 'Restricted change request (stronger evidence and authority)',
  SPECIALISED_WORKFLOW: 'Specialised governed workflow',
  WORKFLOW_CONTROLLED: 'Changed only by the owning service workflow',
  SYSTEM_CONTROLLED: 'System-controlled / derived',
  VIEW_ONLY: 'View only',
  REPORT_DISCREPANCY: 'Report a discrepancy',
  PERMANENTLY_LOCKED: 'Permanently locked - report a discrepancy',
}
