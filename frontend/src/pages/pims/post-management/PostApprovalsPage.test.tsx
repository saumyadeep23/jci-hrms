import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockApi } from '../../../test/mockApi'
import { pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { PostCreationRequestResponse, ReconciliationRequestResponse } from '../../../types/api'
import { PostApprovalsPage } from './PostApprovalsPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { officialEmail: 'checker@jci.example', permissions: ['POST_REQUEST_APPROVE'] } }),
}))

const creation = {
  id: 184, requestNumber: 'TMP-POST-2026-000184', requestType: 'CREATE_POST', status: 'PENDING_APPROVAL',
  proposedTitle: 'Manager (IT)', submittedBy: 'maker@jci.example', submittedAt: '2026-09-25T09:00:00Z', version: 2,
} as PostCreationRequestResponse

const recon = {
  id: 1, requestNumber: 'CR-RECON-2026-000001', targetPostId: 20, targetPostCode: 'PC-20',
  targetBusinessPostCode: 'HO-IT-E3-004', targetPostTitle: 'Manager (IT)', status: 'SUBMITTED',
  submittedBy: 'maker@jci.example', submittedAt: '2026-09-25T09:00:00Z', version: 1,
} as ReconciliationRequestResponse

beforeEach(() => {
  vi.clearAllMocks()
  mockApi({
    'GET /v1/post-requests': pageOf([creation]),
    'GET /v1/recon-requests': (cfg?: { params?: Record<string, unknown> }) =>
      pageOf(cfg?.params?.status === 'SUBMITTED' ? [recon] : []),
  })
})

describe('Post Approvals — business request numbers', () => {
  it('confirms a post-creation approval with the request number, not the internal id', async () => {
    const user = userEvent.setup()
    renderWithProviders(<PostApprovalsPage />)

    await user.click(await screen.findByRole('button', { name: 'Approve' }))

    expect(screen.getByText('Confirm: Approve request TMP-POST-2026-000184')).toBeInTheDocument()
    expect(screen.queryByText(/#184/)).not.toBeInTheDocument()
  })

  it('confirms a reconciliation rejection with the request number and lists the post title first with its business code', async () => {
    const user = userEvent.setup()
    renderWithProviders(<PostApprovalsPage />)

    await user.click(await screen.findByRole('button', { name: /Reconciliation \/ Hold/ }))
    expect(await screen.findByText('Manager (IT)')).toBeInTheDocument()
    expect(screen.getByText('HO-IT-E3-004')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Reject' }))

    expect(screen.getByText('Confirm: Reject request CR-RECON-2026-000001')).toBeInTheDocument()
    expect(screen.queryByText(/#1\b/)).not.toBeInTheDocument()
  })
})
