import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MedicalRateMasterAdminPage } from './MedicalRateMasterAdminPage'
import type { MedicalRateMasterResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

let permissions: string[] = []
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({ hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)) }),
}))

function rate(over: Partial<MedicalRateMasterResponse> = {}): MedicalRateMasterResponse {
  return {
    id: 1, category: 'CONSULTATION', itemCode: 'CONS-GEN', itemName: 'General Consultation', gradeScaleId: null,
    gradeScaleCode: null, unit: 'per visit', rateAmount: 500, recurrenceMonths: null, conditions: null,
    providerConditions: null, sourceDocument: 'HQ Circular 12/2026', sourcePage: '3', amendmentReference: null,
    effectiveFrom: '2026-01-01', effectiveTo: null, status: 'PENDING_REVIEW', version: 1,
    submittedById: 1, submittedByCode: 'HR-1', submittedAt: '2026-10-01T00:00:00Z',
    reviewedById: null, reviewedByCode: null, reviewedAt: null, reviewRemarks: null,
    supersededById: null, supersededAt: null,
    ...over,
  }
}

beforeEach(() => { vi.clearAllMocks(); permissions = [] })

describe('MED-1: Policy & Rate Master admin workflow', () => {
  it('a view-only user sees pending rates but no submit/approve/reject actions', async () => {
    permissions = ['MEDICAL_RATE_MASTER_VIEW']
    mockApi({ 'GET /rate-masters': { content: [rate()] } })
    renderWithProviders(<MedicalRateMasterAdminPage />)

    expect(await screen.findByText(/General Consultation/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: '+ Submit New Rate' })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Approve' })).toBeNull()
  })

  it('a maker can submit a new rate only once every required field (including source document) is filled', async () => {
    permissions = ['MEDICAL_RATE_MASTER_VIEW', 'MEDICAL_RATE_MASTER_SUBMIT']
    mockApi({
      'GET /rate-masters': { content: [] },
      'POST /rate-masters': rate(),
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalRateMasterAdminPage />)

    await user.click(await screen.findByRole('button', { name: '+ Submit New Rate' }))
    const submitButton = screen.getByRole('button', { name: 'Submit for Review' })
    expect(submitButton).toBeDisabled()

    await user.type(screen.getByLabelText('Item Code *'), 'CONS-GEN')
    await user.type(screen.getByLabelText('Item Name *'), 'General Consultation')
    await user.type(screen.getByLabelText('Unit *'), 'per visit')
    await user.type(screen.getByLabelText('Rate Amount *'), '500')
    expect(submitButton).toBeDisabled() // source document and effective-from still missing

    await user.type(screen.getByLabelText('Source Document *'), 'HQ Circular 12/2026')
    await user.type(screen.getByLabelText('Effective From *'), '01-01-2026')
    expect(submitButton).not.toBeDisabled()
    await user.click(submitButton)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalled())
  })

  it('a checker can approve a pending rate', async () => {
    permissions = ['MEDICAL_RATE_MASTER_VIEW', 'MEDICAL_RATE_MASTER_APPROVE']
    mockApi({ 'GET /rate-masters': { content: [rate()] }, 'POST /approve': rate({ status: 'ACTIVE' }) })
    const user = userEvent.setup()
    renderWithProviders(<MedicalRateMasterAdminPage />)

    await user.click(await screen.findByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/medical/rate-masters/1/approve', { remarks: null }))
  })

  it('a rejection requires a reason', async () => {
    permissions = ['MEDICAL_RATE_MASTER_VIEW', 'MEDICAL_RATE_MASTER_APPROVE']
    mockApi({ 'GET /rate-masters': { content: [rate()] }, 'POST /reject': rate({ status: 'REJECTED' }) })
    const user = userEvent.setup()
    renderWithProviders(<MedicalRateMasterAdminPage />)

    await user.click(await screen.findByRole('button', { name: 'Reject' }))
    const confirm = screen.getByRole('button', { name: 'Confirm Reject' })
    expect(confirm).toBeDisabled()
    await user.type(screen.getByLabelText('Rejection reason'), 'Source document not found')
    expect(confirm).not.toBeDisabled()
    await user.click(confirm)

    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(
      '/v1/medical/rate-masters/1/reject', { remarks: 'Source document not found' },
    ))
  })

  it('viewing history shows prior versions without altering the currently displayed status', async () => {
    permissions = ['MEDICAL_RATE_MASTER_VIEW']
    mockApi({
      'GET /rate-masters/history': [rate({ version: 1, status: 'SUPERSEDED' }), rate({ version: 2, status: 'ACTIVE' })],
      'GET /rate-masters': { content: [rate({ status: 'ACTIVE', version: 2 })] },
    })
    const user = userEvent.setup()
    renderWithProviders(<MedicalRateMasterAdminPage />)

    await user.click(await screen.findByRole('button', { name: 'View History' }))
    expect(await screen.findByRole('heading', { name: /History: CONS-GEN/ })).toBeInTheDocument()
    expect(screen.getByText(/v1 ·/)).toBeInTheDocument()
    expect(screen.getByText(/v2 ·/)).toBeInTheDocument()
  })
})
