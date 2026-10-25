import { apiClient } from '../../../../api/client'
import type {
  CeaClaimActionResponse,
  CeaClaimBillPassRequest,
  CeaClaimDashboardResponse,
  CeaClaimRegisterResponse,
  CeaClaimResponse,
  CeaClaimStatus,
  CeaClaimSubmitRequest,
  CeaClaimType,
  CeaClaimVerifyRequest,
  CeaEligibilityItemResponse,
  CeaProvisionalAdmissibilityResponse,
  DependentResponse,
} from '../../../../types/api'

/** Family Register for the employee a claim under review belongs to - HR Verification highlights the claimed child among these. */
export async function fetchEmployeeDependents(employeeId: number): Promise<DependentResponse[]> {
  return (await apiClient.get<DependentResponse[]>(`/employees/${employeeId}/dependents`)).data
}

/** One staged file awaiting submission - nothing is uploaded to the server until the claim is submitted (see submitCeaClaim). */
export interface StagedCeaDocument {
  key: string
  file: File
  documentType: string
}

/** POST /api/v1/self-service/cea-claims - multipart: the "request" JSON part plus one "files" part and one "documentTypes" param per staged document, in the same order. Atomic: the claim and its evidence are created together. */
export async function submitCeaClaim(request: CeaClaimSubmitRequest, documents: StagedCeaDocument[]): Promise<CeaClaimResponse> {
  const formData = new FormData()
  formData.append('request', new Blob([JSON.stringify(request)], { type: 'application/json' }))
  for (const doc of documents) {
    formData.append('files', doc.file, doc.file.name)
    formData.append('documentTypes', doc.documentType)
  }
  return (
    await apiClient.post<CeaClaimResponse>('/v1/self-service/cea-claims', formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    })
  ).data
}

export async function fetchMyCeaClaims(): Promise<CeaClaimResponse[]> {
  return (await apiClient.get<CeaClaimResponse[]>('/v1/self-service/cea-claims/my-claims')).data
}

export async function fetchMyCeaDashboard(): Promise<CeaClaimDashboardResponse> {
  return (await apiClient.get<CeaClaimDashboardResponse>('/v1/self-service/cea-claims/dashboard')).data
}

export async function fetchMyCeaEligibility(academicYear: string): Promise<CeaEligibilityItemResponse[]> {
  return (await apiClient.get<CeaEligibilityItemResponse[]>('/v1/self-service/cea-claims/eligibility', { params: { academicYear } })).data
}

export async function fetchMyCeaProvisionalAdmissibility(params: {
  dependentId: number
  claimType: CeaClaimType
  periodFrom: string
  periodTo: string
  claimedAmount: number
}): Promise<CeaProvisionalAdmissibilityResponse> {
  return (await apiClient.get<CeaProvisionalAdmissibilityResponse>('/v1/self-service/cea-claims/provisional-admissibility', { params })).data
}

export async function fetchMyCeaClaimHistory(claimId: number): Promise<CeaClaimActionResponse[]> {
  return (await apiClient.get<CeaClaimActionResponse[]>(`/v1/self-service/cea-claims/${claimId}/history`)).data
}

export function myCeaDocumentDownloadUrl(claimId: number, documentId: number): string {
  return `/v1/self-service/cea-claims/${claimId}/documents/${documentId}/download`
}

// ---- Admin (HR Verification / Finance Sanction / Claim Log & Trail / Claim Register / Dashboard) ----

export async function fetchCeaPendingVerification(): Promise<CeaClaimResponse[]> {
  return (await apiClient.get<CeaClaimResponse[]>('/v1/admin/cea-claims/pending-verification')).data
}

export async function fetchCeaPendingBillPassing(): Promise<CeaClaimResponse[]> {
  return (await apiClient.get<CeaClaimResponse[]>('/v1/admin/cea-claims/pending-bill-passing')).data
}

export async function verifyCeaClaim(id: number, request: CeaClaimVerifyRequest): Promise<CeaClaimResponse> {
  return (await apiClient.put<CeaClaimResponse>(`/v1/admin/cea-claims/${id}/verify`, request)).data
}

export async function passBillCeaClaim(id: number, request: CeaClaimBillPassRequest): Promise<CeaClaimResponse> {
  return (await apiClient.put<CeaClaimResponse>(`/v1/admin/cea-claims/${id}/pass-bill`, request)).data
}

export async function rejectCeaClaim(id: number, reason: string): Promise<CeaClaimResponse> {
  return (await apiClient.put<CeaClaimResponse>(`/v1/admin/cea-claims/${id}/reject`, { reason })).data
}

export async function fetchAllCeaClaims(): Promise<CeaClaimResponse[]> {
  return (await apiClient.get<CeaClaimResponse[]>('/v1/admin/cea-claims')).data
}

export async function fetchCeaClaimHistory(claimId: number): Promise<CeaClaimActionResponse[]> {
  return (await apiClient.get<CeaClaimActionResponse[]>(`/v1/admin/cea-claims/${claimId}/history`)).data
}

export function adminCeaDocumentDownloadUrl(claimId: number, documentId: number): string {
  return `/v1/admin/cea-claims/${claimId}/documents/${documentId}/download`
}

export async function fetchCeaDashboard(): Promise<CeaClaimDashboardResponse> {
  return (await apiClient.get<CeaClaimDashboardResponse>('/v1/admin/cea-claims/dashboard')).data
}

export interface CeaRegisterFilters {
  academicYear?: string | null
  regionalOfficeId?: number | null
  status?: CeaClaimStatus | null
  search?: string | null
}

export async function fetchCeaRegister(filters: CeaRegisterFilters): Promise<CeaClaimRegisterResponse> {
  return (
    await apiClient.get<CeaClaimRegisterResponse>('/v1/admin/cea-claims/register', {
      params: {
        academicYear: filters.academicYear || undefined,
        regionalOfficeId: filters.regionalOfficeId ?? undefined,
        status: filters.status || undefined,
        search: filters.search || undefined,
      },
    })
  ).data
}

/** Downloads a document via the given endpoint path and triggers a browser save - same blob-download pattern as TravelClaimPortalPage's document download. */
export async function downloadCeaDocument(path: string, filename: string): Promise<void> {
  const response = await apiClient.get<Blob>(path, { responseType: 'blob' })
  const url = URL.createObjectURL(response.data)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}
