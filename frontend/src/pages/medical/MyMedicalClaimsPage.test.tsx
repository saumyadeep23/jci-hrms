import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MyMedicalClaimsPage } from './MyMedicalClaimsPage'
import type { MedicalClaimResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = ['MEDICAL_CLAIM_SUBMIT']
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: { employeeCode: 'EMP-1', employeeId: 1, permissions },
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

function claim(over: Partial<MedicalClaimResponse> = {}): MedicalClaimResponse {
  return {
    id: 10, claimNumber: 'MED/2026/000010', employeeId: 1, employeeCode: 'EMP-1', dependentId: null, dependentName: null,
    totalClaimedAmount: 0, totalAllowedAmount: null, status: 'DRAFT', submissionDate: null, verifiedBy: null, approvedByFinance: null,
    treatmentDescription: null, illnessLocation: null, treatmentStartDate: null, treatmentCompletionDate: null,
    continuingTreatment: false, currentVersion: 0, createdAt: '2026-10-01T00:00:00Z', updatedAt: '2026-10-01T00:00:00Z',
    items: [], billLines: [],
    ...over,
  }
}

beforeEach(() => { vi.clearAllMocks(); permissions = ['MEDICAL_CLAIM_SUBMIT'] })

describe('MED-11: My Medical Claims', () => {
  it('a user without MEDICAL_CLAIM_SUBMIT sees a permission message instead of the workspace', async () => {
    permissions = []
    renderWithProviders(<MyMedicalClaimsPage />)
    expect(await screen.findByText(/do not have permission to use the Medical Bill Workspace/)).toBeInTheDocument()
  })

  it('lists existing claims and opens the selected claim\'s detail panels', async () => {
    mockApi({
      'GET /claims/10/submissions': [],
      'GET /claims/10/documents': [],
      'GET /claims/10/bill-lines': [],
      'GET /claims/10': claim(),
      'GET /claims': [claim()],
      'GET /employees/1/dependents': [],
    })
    const user = userEvent.setup()
    renderWithProviders(<MyMedicalClaimsPage />)

    await user.click(await screen.findByText('MED/2026/000010'))
    expect(await screen.findByText('Treatment Episode')).toBeInTheDocument()
    expect(screen.getByText('Upload and Identify Evidence')).toBeInTheDocument()
    expect(screen.getByText('Itemized Expenses')).toBeInTheDocument()
  })

  it('creates a new draft claim for the selected beneficiary and opens it', async () => {
    mockApi({
      'GET /claims/20/submissions': [],
      'GET /claims/20/documents': [],
      'GET /claims/20/bill-lines': [],
      'GET /claims/20': claim({ id: 20, claimNumber: 'MED/2026/000020', dependentId: 5, dependentName: 'Riya Rao' }),
      'GET /claims': [],
      'GET /employees/1/dependents': [{
        id: 5, employeeId: 1, name: 'Riya Rao', relationship: 'DAUGHTER', dateOfBirth: '2015-01-01',
        isDependent: true, isCoveredMedical: true, gender: 'FEMALE', isDivyang: false, disabilityPercentage: null,
        isMultipleBirthSecondDelivery: false, ceaEligibility: null, createdAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:00:00Z',
      }],
      'POST /claims': claim({ id: 20, claimNumber: 'MED/2026/000020', dependentId: 5, dependentName: 'Riya Rao' }),
    })
    const user = userEvent.setup()
    renderWithProviders(<MyMedicalClaimsPage />)

    await screen.findByText('No medical claims yet. Use the form above to create one.')
    await user.selectOptions(screen.getByLabelText('New claim for'), '5')
    await user.click(screen.getByRole('button', { name: '+ New Draft Claim' }))

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/medical-claims/portal/employee/EMP-1/claims', { dependentId: 5 },
    ))
    expect(await screen.findByRole('heading', { name: 'MED/2026/000020' })).toBeInTheDocument()
  })

  it('shows a confirmation modal before submitting, and submits only after confirming', async () => {
    mockApi({
      'GET /claims/10/submissions': [],
      'GET /claims/10/documents': [],
      'GET /claims/10/bill-lines': [],
      'GET /claims/10': claim({ totalClaimedAmount: 1200 }),
      'GET /claims': [claim({ totalClaimedAmount: 1200 })],
      'GET /employees/1/dependents': [],
      'POST /claims/10/submit': { id: 1, claimId: 10, version: 1, submittedAt: '2026-10-10T00:00:00Z', submittedByEmployeeCode: 'EMP-1', totalClaimedAmount: 1200 },
    })
    const user = userEvent.setup()
    renderWithProviders(<MyMedicalClaimsPage />)

    await user.click(await screen.findByText('MED/2026/000010'))
    await user.click(await screen.findByRole('button', { name: 'Submit Claim' }))

    expect(await screen.findByText(/Submit Claim MED\/2026\/000010/)).toBeInTheDocument()
    expect(apiClient.post).not.toHaveBeenCalled()

    await user.click(screen.getByRole('button', { name: 'Confirm Submission' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/medical-claims/portal/employee/EMP-1/claims/10/submit'))
  })

  it('a submitted claim is read-only: no treatment-episode save button, and editing controls are disabled', async () => {
    mockApi({
      'GET /claims/10/submissions': [{ id: 1, claimId: 10, version: 1, submittedAt: '2026-10-10T00:00:00Z', submittedByEmployeeCode: 'EMP-1', totalClaimedAmount: 1200 }],
      'GET /claims/10/documents': [],
      'GET /claims/10/bill-lines': [],
      'GET /claims/10/admissibility': [],
      'GET /claims/10': claim({ status: 'SUBMITTED', totalClaimedAmount: 1200, submissionDate: '2026-10-10' }),
      'GET /claims': [claim({ status: 'SUBMITTED', totalClaimedAmount: 1200 })],
      'GET /employees/1/dependents': [],
    })
    const user = userEvent.setup()
    renderWithProviders(<MyMedicalClaimsPage />)

    await user.click(await screen.findByText('MED/2026/000010'))
    await screen.findByText('Treatment Episode')
    expect(screen.queryByRole('button', { name: 'Submit Claim' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Save Treatment Episode' })).toBeNull()
    expect(screen.getByText(/can no longer be edited directly/)).toBeInTheDocument()
  })

  it('shows the submitted versions and their admissibility breakdown, distinguishing reference figures from HR decisions', async () => {
    mockApi({
      'GET /submissions/1/admissibility': [
        { id: 1, submissionLineId: 1, itemName: 'MRI Scan', matchedRateMasterId: null, matchedRateMasterVersion: null,
          claimedAmount: 1200, ceilingAmount: null, allowedAmount: null, disallowedAmount: null,
          status: 'NO_RATE_MASTER_MATCH', reasonCode: 'NO_MATCH', hrAllowedAmount: null, hrDecisionReason: null, hrDecidedByEmployeeCode: null },
      ],
      'GET /claims/10/submissions': [{ id: 1, claimId: 10, version: 1, submittedAt: '2026-10-10T00:00:00Z', submittedByEmployeeCode: 'EMP-1', totalClaimedAmount: 1200 }],
      'GET /claims/10/documents': [],
      'GET /claims/10/bill-lines': [],
      'GET /claims/10': claim({ status: 'SUBMITTED', totalClaimedAmount: 1200 }),
      'GET /claims': [claim({ status: 'SUBMITTED', totalClaimedAmount: 1200 })],
      'GET /employees/1/dependents': [],
    })
    const user = userEvent.setup()
    renderWithProviders(<MyMedicalClaimsPage />)

    await user.click(await screen.findByText('MED/2026/000010'))
    await user.click(await screen.findByRole('button', { name: 'View Admissibility' }))

    expect(await screen.findByText('No matching rate found - unresolved')).toBeInTheDocument()
    expect(screen.getByText('Not yet decided')).toBeInTheDocument()
  })
})
