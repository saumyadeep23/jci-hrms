import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { lookupPost, pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { RosterMappingResponse } from '../../../types/api'
import { RosterRegisterPage } from './RosterRegisterPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { officialEmail: 'auditor@jci.example', permissions: ['POST_ROSTER_VIEW'] } }),
}))

const mapping = (over: Partial<RosterMappingResponse> = {}): RosterMappingResponse => ({
  id: 1, postId: 20, postCode: 'PC-20', businessPostCode: 'HO-IT-E3-004', postTitle: 'Manager (IT)',
  requestId: 3, requestNumber: 'CR-ROSTER-2026-000001', rosterCategory: 'SC', rosterPointReference: 'RP-12',
  liaisonOfficerReference: 'Ms. A. Rao', liaisonOfficerEmployeeId: 8, liaisonOfficerEmployeeCode: '2801',
  liaisonOfficerEmployeeName: 'SAUMYADEEP GHOSH', verifiedOn: '2026-09-01', effectiveFrom: '2026-09-15',
  effectiveTo: null, sourceOrderReference: 'ORD/2026/9', sourceOrderDate: '2026-09-01', approvedBy: 'checker@jci.example',
  approvedAt: '2026-09-25T09:00:00Z', createdAt: '2026-09-25T09:00:00Z',
  ...over,
})

beforeEach(() => {
  vi.clearAllMocks()
})

describe('DoPT Roster Register — post history', () => {
  it('finds a post’s roster history through the business selector rather than a numeric Post ID', async () => {
    mockApi({
      'GET /v1/post-establishment/roster-register': pageOf([]),
      'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]),
      'GET /v1/roster-mapping-requests/history/20': [mapping()],
    })
    const user = userEvent.setup()
    renderWithProviders(<RosterRegisterPage />)

    await user.click(await screen.findByRole('button', { name: 'Post History' }))
    expect(screen.queryByText(/Post ID/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
    expect(screen.getByText('Select a post to view its roster mapping history.')).toBeInTheDocument()

    await user.click(screen.getByRole('combobox', { name: /^post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))

    expect(await screen.findByText('Manager (IT)', { selector: 'td' })).toBeInTheDocument()
    expect(screen.getByText('HO-IT-E3-004', { selector: 'td' })).toBeInTheDocument()
    expect(screen.getByText('2801 — SAUMYADEEP GHOSH')).toBeInTheDocument()
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/roster-mapping-requests/history/20')
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      '/v1/post-management/lookups/posts',
      expect.objectContaining({ params: expect.objectContaining({ purpose: 'HISTORY_ROSTER' }) }),
    )
  })

  it('shows the register title-first with the business code and IST approval time', async () => {
    mockApi({ 'GET /v1/post-establishment/roster-register': pageOf([mapping()]) })
    renderWithProviders(<RosterRegisterPage />)

    expect(await screen.findByText('Manager (IT)')).toBeInTheDocument()
    expect(screen.getByText('HO-IT-E3-004')).toBeInTheDocument()
    expect(screen.getByText('2801 — SAUMYADEEP GHOSH')).toBeInTheDocument()
    expect(screen.getByText(/14:30/)).toBeInTheDocument()
  })
})
