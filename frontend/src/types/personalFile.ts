/** e-Personal File document lifecycle (P2). Every flag in `capabilities` is computed by the server; the UI only reflects it and never derives authority from roles. */
export type PersonalFileLifecycleState = 'PENDING_INITIAL' | 'PENDING_REPLACEMENT' | 'CURRENT_VERIFIED' | 'SUPERSEDED' | 'REJECTED' | 'VERIFIED'

export interface PersonalFileCapabilities {
  canViewMetadata: boolean
  canPreview: boolean
  canDownload: boolean
  canVerify: boolean
  canReject: boolean
  /** Upload a new version (replacement) of this logical document. */
  canUploadReplacement: boolean
  canViewVersionHistory: boolean
}

export interface PersonalFileDocument {
  id: number
  documentTypeCode: string
  documentTypeName: string
  title: string | null
  originalFilename: string | null
  mimeType: string
  fileSizeBytes: number | null
  confidentiality: string
  documentDate: string | null
  effectiveDate: string | null
  expiryDate: string | null
  uploadedAt: string
  verified: boolean
  verificationStatus: 'PENDING' | 'VERIFIED' | 'REJECTED'
  /** Optimistic-concurrency token echoed back on verify/reject/replace. */
  entityVersion: number
  logicalDocumentId: string | null
  versionNumber: number | null
  currentVersion: boolean
  supersededAt: string | null
  lifecycleState: PersonalFileLifecycleState
  replacementPending: boolean
  capabilities: PersonalFileCapabilities
}

export interface PersonalFileVersion {
  id: number
  logicalDocumentId: string
  versionNumber: number
  documentTypeName: string
  title: string | null
  originalFilename: string | null
  uploadedAt: string
  uploadedByEmployeeCode: string | null
  verificationStatus: 'PENDING' | 'VERIFIED' | 'REJECTED'
  lifecycleState: PersonalFileLifecycleState
  currentVersion: boolean
  supersededAt: string | null
  /** Null unless the caller is HR in scope. */
  decidedByEmployeeCode: string | null
  decidedAt: string | null
  decisionRemarks: string | null
  entityVersion: number
  capabilities: PersonalFileCapabilities
}

export const LIFECYCLE_LABEL: Record<PersonalFileLifecycleState, { label: string; tone: 'success' | 'warning' | 'danger' | 'neutral' | 'brand' }> = {
  CURRENT_VERIFIED: { label: 'Current · Verified', tone: 'success' },
  SUPERSEDED: { label: 'Superseded', tone: 'neutral' },
  PENDING_REPLACEMENT: { label: 'Pending replacement', tone: 'warning' },
  PENDING_INITIAL: { label: 'Pending verification', tone: 'warning' },
  REJECTED: { label: 'Rejected', tone: 'danger' },
  VERIFIED: { label: 'Verified', tone: 'success' },
}
