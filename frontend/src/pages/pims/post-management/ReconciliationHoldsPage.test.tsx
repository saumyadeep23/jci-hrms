import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { lookupPost, pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { ReconciliationRequestResponse } from '../../../types/api'
import { ReconciliationHoldsPage } from './ReconciliationHoldsPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = []
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: permissions.length ? { officialEmail: 'hr.pers@jci.example', permissions } : null,
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

const reconRequest = (over: Partial<ReconciliationRequestResponse> = {}): ReconciliationRequestResponse => ({
  id: 3, requestNumber: 'CR-RECON-2026-000001', targetPostId: 20, targetPostCode: 'PC-20',
  targetBusinessPostCode: 'HO-IT-E3-004', targetPostTitle: 'Manager (IT)', status: 'DRAFT', freezeReason: 'AUDIT_HOLD',
  discrepancySummary: null, sourceDocRefs: null, requestedEffectiveDate: null, clearanceReference: null,
  clearanceOrderDate: null, approvedCorrectionDetails: null, submittedBy: 'hr.pers@jci.example',
  submittedAt: '2026-09-25T09:00:00Z', holdReviewedBy: null, holdReviewedAt: null, holdReviewRemarks: null,
  clearanceSubmittedBy: null, clearanceSubmittedAt: null, clearanceReviewedBy: null, clearanceReviewedAt: null,
  clearanceReviewRemarks: null, version: 0, createdAt: '2026-09-25T09:00:00Z', updatedAt: '2026-09-25T09:00:00Z',
  ...over,
})

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW']
})

describe('Reconciliation & Holds — target post selector', () => {
  it('replaces the numeric Target Post ID with a non-abolished-post selector and sends the resolved id', async () => {
    mockApi({
      'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]),
      'GET /v1/recon-requests': pageOf([]),
      'POST /v1/recon-requests': reconRequest(),
    })
    const user = userEvent.setup()
    renderWithProviders(<ReconciliationHoldsPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Hold Request' }))
    expect(screen.queryByText(/Post ID/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Create Draft' })).toBeDisabled()

    await user.click(screen.getByRole('combobox', { name: /target post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      '/v1/post-management/lookups/posts',
      expect.objectContaining({ params: expect.objectContaining({ purpose: 'RECON_HOLD' }) }),
    )

    await user.click(screen.getByRole('button', { name: 'Create Draft' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledTimes(1))
    expect(vi.mocked(apiClient.post).mock.calls[0]).toEqual(['/v1/recon-requests', { targetPostId: 20 }])
  })

  it('cannot create a draft from typed digits alone', async () => {
    mockApi({
      'GET /v1/post-management/lookups/posts': pageOf([]),
      'GET /v1/recon-requests': pageOf([]),
    })
    const user = userEvent.setup()
    renderWithProviders(<ReconciliationHoldsPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Hold Request' }))
    await user.type(screen.getByRole('combobox', { name: /target post/i }), '20{Enter}')

    expect(screen.getByRole('button', { name: 'Create Draft' })).toBeDisabled()
    expect(vi.mocked(apiClient.post)).not.toHaveBeenCalled()
  })
})

describe('Reconciliation & Holds — readable rows', () => {
  it('lists the post title first with its business code, the request number, and IST times', async () => {
    mockApi({ 'GET /v1/recon-requests': pageOf([reconRequest()]) })
    renderWithProviders(<ReconciliationHoldsPage />)

    expect(await screen.findByText('CR-RECON-2026-000001')).toBeInTheDocument()
    expect(screen.getByText('Manager (IT)')).toBeInTheDocument()
    expect(screen.getByText('HO-IT-E3-004')).toBeInTheDocument()
    expect(screen.getByText(/14:30/)).toBeInTheDocument()
  })

  it('shows "Title — CODE" as the target post in the detail panel', async () => {
    mockApi({ 'GET /v1/recon-requests': pageOf([reconRequest()]) })
    const user = userEvent.setup()
    renderWithProviders(<ReconciliationHoldsPage />)

    await user.click(await screen.findByRole('button', { name: 'Details' }))

    expect(screen.getByText('Manager (IT) — HO-IT-E3-004')).toBeInTheDocument()
  })
})
