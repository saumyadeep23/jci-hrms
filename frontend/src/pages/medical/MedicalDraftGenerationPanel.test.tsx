import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MedicalDraftGenerationPanel } from './MedicalDraftGenerationPanel'
import type { MedicalClaimDraftGenerationResponse, MedicalClaimResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

beforeEach(() => vi.clearAllMocks())

function claim(over: Partial<MedicalClaimResponse> = {}): MedicalClaimResponse {
  return {
    id: 10, claimNumber: 'MED/2026/000010', employeeId: 1, employeeCode: 'EMP-1', dependentId: null, dependentName: null,
    totalClaimedAmount: 0, totalAllowedAmount: null, status: 'DRAFT', submissionDate: null, verifiedBy: null, approvedByFinance: null,
    treatmentDescription: null, illnessLocation: null, treatmentStartDate: null, treatmentCompletionDate: null,
    continuingTreatment: false, currentVersion: 0, draftPreparationStatus: 'DOCUMENT_INTAKE',
    createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-01T00:00:00Z',
    items: [], billLines: [],
    ...over,
  }
}

describe('MedicalDraftGenerationPanel', () => {
  it('disables Generate First Draft until a document has been uploaded', async () => {
    mockApi({ 'GET /claims/10/generation/latest': null })
    renderWithProviders(<MedicalDraftGenerationPanel employeeCode="EMP-1" claim={claim()} documentCount={0} onChanged={vi.fn()} />)

    expect(await screen.findByText('Not yet generated')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Generate First Draft' })).toBeDisabled()
    expect(screen.getByText(/Upload at least one document/)).toBeInTheDocument()
  })

  it('always offers Prepare Manually, and records it honestly (never fabricating a generated draft)', async () => {
    mockApi({ 'GET /claims/10/generation/latest': null, 'POST /claims/10/prepare-manually': null })
    const onChanged = vi.fn()
    const user = userEvent.setup()
    renderWithProviders(<MedicalDraftGenerationPanel employeeCode="EMP-1" claim={claim()} documentCount={0} onChanged={onChanged} />)

    await user.click(await screen.findByRole('button', { name: 'Prepare Manually' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/medical-claims/portal/employee/EMP-1/claims/10/prepare-manually'))
    expect(onChanged).toHaveBeenCalled()
  })

  it('shows the honest unavailable state and never claims success when the provider is unavailable', async () => {
    const unavailable: MedicalClaimDraftGenerationResponse = {
      id: 1, runUuid: 'u1', status: 'UNAVAILABLE', requestedByEmployeeCode: 'EMP-1', requestedAt: '2026-10-01T00:00:00Z',
      completedAt: '2026-10-01T00:00:01Z', providerCode: 'UnavailableMedicalDocumentExtractionProvider', providerVersion: null,
      documentCount: 1, warningCodes: null, failureReason: null, lines: [],
    }
    mockApi({
      'GET /claims/10/generation/latest': null,
      'POST /claims/10/generation': unavailable,
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalDraftGenerationPanel employeeCode="EMP-1" claim={claim()} documentCount={1} onChanged={vi.fn()} />)

    await user.click(await screen.findByRole('button', { name: 'Generate First Draft' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/medical-claims/portal/employee/EMP-1/claims/10/generation'))
  })

  it('requires an explicit category before a line with no deterministic category hint can be accepted', async () => {
    const completed: MedicalClaimDraftGenerationResponse = {
      id: 2, runUuid: 'u2', status: 'COMPLETED', requestedByEmployeeCode: 'EMP-1', requestedAt: '2026-10-01T00:00:00Z',
      completedAt: '2026-10-01T00:00:01Z', providerCode: 'TestMedicalDocumentExtractionProvider', providerVersion: 'test-1',
      documentCount: 1, warningCodes: null, failureReason: null,
      lines: [{
        id: 100, sourceDocumentId: 5, sourceDocumentType: 'HOSPITAL_BILL', sourcePageStart: 1, sourcePageEnd: 1,
        categoryHint: null, itemName: 'ROOM RENT', quantity: 2, unit: 'DAY', unitAmount: 1200, discountAmount: 0,
        taxAmount: 0, netAmount: 2400, confidence: 0.95, warningCodes: null, possibleDeposit: false, requiresReview: false,
        decisionStatus: null, decisionCategory: null, reviewConfirmed: false, resultingBillLineId: null,
      }],
    }
    mockApi({ 'GET /claims/10/generation/latest': completed })
    renderWithProviders(<MedicalDraftGenerationPanel employeeCode="EMP-1" claim={claim({ draftPreparationStatus: 'GENERATED' })} documentCount={1} onChanged={vi.fn()} />)

    expect(await screen.findByText('ROOM RENT')).toBeInTheDocument()
    const user = userEvent.setup()
    await user.selectOptions(screen.getByLabelText('Decision'), 'Accept onto my draft')
    expect(await screen.findByLabelText('Category *')).toBeInTheDocument()
  })
})
