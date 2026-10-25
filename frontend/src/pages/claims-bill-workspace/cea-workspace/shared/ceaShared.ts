import type { CeaClaimDocumentType, CeaClaimStatus, CeaClaimType } from '../../../../types/api'

export function formatInr(value: number | null | undefined): string {
  return value != null ? `₹${value.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}` : '—'
}

export const CLAIM_TYPE_LABELS: Record<CeaClaimType, string> = {
  CEA: 'Children Education Allowance (CEA)',
  HOSTEL_SUBSIDY: 'Hostel Subsidy',
}

export const DOCUMENT_TYPE_LABELS: Record<CeaClaimDocumentType, string> = {
  SCHOOL_CERTIFICATE: 'School / Bonafide Certificate',
  FEE_RECEIPT: 'Fee Receipt',
  HOSTEL_CERTIFICATE: 'Hostel Certificate',
  OTHER: 'Other Supporting Document',
}

export const DOCUMENT_TYPE_OPTIONS: CeaClaimDocumentType[] = ['SCHOOL_CERTIFICATE', 'FEE_RECEIPT', 'HOSTEL_CERTIFICATE', 'OTHER']

/** Matches UploadCategoryPolicy's CEA_CLAIM_DOCUMENT rule server-side (DOC_OR_IMAGE_MIME_TYPES, 10 MB). Client-side mirror only - the server re-validates (including file-signature, not just extension) regardless. */
export const ALLOWED_DOCUMENT_MIME_TYPES = ['application/pdf', 'image/jpeg', 'image/png']
export const MAX_DOCUMENT_SIZE_BYTES = 10 * 1024 * 1024

export function STATUS_TONE(status: CeaClaimStatus): 'neutral' | 'success' | 'warning' | 'danger' | 'brand' {
  switch (status) {
    case 'DISBURSED':
      return 'success'
    case 'BILL_PASSED':
      return 'brand'
    case 'VERIFIED':
      return 'warning'
    case 'REJECTED':
      return 'danger'
    default:
      return 'neutral'
  }
}

export const STATUS_LABELS: Record<CeaClaimStatus, string> = {
  SUBMITTED: 'Awaiting HR Verification',
  VERIFIED: 'Awaiting Finance Sanction',
  BILL_PASSED: 'Sanctioned - Awaiting Payroll',
  DISBURSED: 'Disbursed',
  REJECTED: 'Rejected',
}

export function currentAcademicYear(): string {
  const now = new Date()
  const startYear = now.getMonth() >= 3 ? now.getFullYear() : now.getFullYear() - 1 // April onward = new academic year
  return `${startYear}-${startYear + 1}`
}

/** Current academic year plus the previous and next, for the workspace's academic-year filter. */
export function academicYearOptions(): string[] {
  const current = currentAcademicYear()
  const startYear = Number(current.split('-')[0])
  return [`${startYear - 1}-${startYear}`, current, `${startYear + 1}-${startYear + 2}`]
}

/** The derived role label the backend attaches to an action-trail entry, for role-aware styling. */
export function actionRoleTone(actorRole: string): 'neutral' | 'success' | 'warning' | 'danger' | 'brand' {
  if (actorRole === 'HR Officer') return 'warning'
  if (actorRole === 'Finance Officer') return 'brand'
  if (actorRole === 'System') return 'success'
  return 'neutral'
}
