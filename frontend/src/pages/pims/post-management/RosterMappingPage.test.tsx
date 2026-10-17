import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { lookupEmployee, lookupPost, pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { RosterMappingRequestResponse } from '../../../types/api'
import { RosterMappingPage } from './RosterMappingPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = []
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: permissions.length ? { officialEmail: 'hr.pers@jci.example', permissions } : null,
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

const rosterRequest = (over: Partial<RosterMappingRequestResponse> = {}): RosterMappingRequestResponse => ({
  id: 1, requestNumber: 'CR-ROSTER-2026-000001', postId: 20, postCode: 'PC-20', businessPostCode: 'HO-IT-E3-004',
  postTitle: 'Manager (IT)', rosterCategory: null, rosterPointReference: null, liaisonOfficerReference: null,
  liaisonOfficerEmployeeId: null, liaisonOfficerEmployeeCode: null, liaisonOfficerEmployeeName: null,
  verifiedOn: null, effectiveFrom: null, sourceOrderReference: null, sourceOrderDate: null, remarks: null,
  status: 'DRAFT', submittedBy: null, submittedAt: null, reviewedBy: null, reviewedAt: null, reviewRemarks: null,
  version: 0, createdAt: '2026-09-25T09:00:00Z', updatedAt: '2026-09-25T09:00:00Z',
  ...over,
})

function mockRoutes(list: RosterMappingRequestResponse[] = []) {
  mockApi({
    'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee()]),
    'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]),
    'GET /v1/roster-mapping-requests': pageOf(list),
    'POST /v1/roster-mapping-requests/1/submit': rosterRequest({ status: 'SUBMITTED' }),
    'POST /v1/roster-mapping-requests': rosterRequest(),
  })
}

const postCalls = () => vi.mocked(apiClient.post).mock.calls

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['POST_ROSTER_SUBMIT', 'POST_ROSTER_VIEW']
})

describe('DoPT Roster Mapping — target post selector', () => {
  it('replaces the numeric Target Post ID with a roster-eligible post selector and sends the resolved id', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<RosterMappingPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Request' }))
    expect(screen.queryByText(/Post ID/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
    const createButton = screen.getByRole('button', { name: 'Create Draft' })
    expect(createButton).toBeDisabled()

    await user.click(screen.getByRole('combobox', { name: /target post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))

    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      '/v1/post-management/lookups/posts',
      expect.objectContaining({ params: expect.objectContaining({ purpose: 'ROSTER_MAPPING' }) }),
    )
    expect(screen.getByRole('group', { name: /target post/i })).toHaveTextContent('Manager (IT) — HO-IT-E3-004 — IT / E3 — VACANT')

    await user.click(createButton)
    await waitFor(() => expect(postCalls()).toHaveLength(1))
    expect(postCalls()[0]).toEqual(['/v1/roster-mapping-requests', null, { params: { postId: 20 } }])
  })
})

describe('DoPT Roster Mapping — liaison officer selector', () => {
  async function openDraftForSubmission() {
    mockRoutes([rosterRequest()])
    const user = userEvent.setup()
    renderWithProviders(<RosterMappingPage />)
    await user.click(await screen.findByRole('button', { name: /CR-ROSTER-2026-000001/ }))
    await user.click(screen.getByRole('button', { name: /Fill & Submit/ }))
    return user
  }

  it('offers a Liaison Officer selector limited to LIAISON_OFFICER holders instead of an Employee ID box', async () => {
    const user = await openDraftForSubmission()

    expect(screen.queryByText(/Employee ID/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
    await user.type(screen.getByRole('combobox', { name: /liaison officer/i }), '2801')
    await user.click(await screen.findByRole('option', { name: /2801 — SAUMYADEEP GHOSH/ }))

    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      '/v1/post-management/lookups/employees',
      expect.objectContaining({ params: expect.objectContaining({ purpose: 'LIAISON_OFFICER' }) }),
    )
    expect(screen.getByRole('group', { name: /liaison officer/i })).toHaveTextContent('2801 — SAUMYADEEP GHOSH')
  })

  it('submits the internal id of the selected Liaison Officer, and the request post id it already carries', async () => {
    const user = await openDraftForSubmission()

    await user.type(screen.getByRole('combobox', { name: /liaison officer/i }), '2801')
    await user.click(await screen.findByRole('option', { name: /2801/ }))
    await user.click(screen.getByRole('button', { name: 'Submit for Approval' }))

    await waitFor(() => expect(postCalls()).toHaveLength(1))
    expect(postCalls()[0][0]).toBe('/v1/roster-mapping-requests/1/submit')
    expect(postCalls()[0][1]).toEqual(expect.objectContaining({ liaisonOfficerEmployeeId: 8, targetPostId: 20 }))
  })

  it('submits no Liaison Officer id when none was selected (server validation is the final control)', async () => {
    const user = await openDraftForSubmission()

    await user.click(screen.getByRole('button', { name: 'Submit for Approval' }))

    await waitFor(() => expect(postCalls()).toHaveLength(1))
    expect(postCalls()[0][1]).toEqual(expect.objectContaining({ liaisonOfficerEmployeeId: null }))
  })
})

describe('DoPT Roster Mapping — readable history', () => {
  it('shows the post title first with its business code, the validated liaison officer as "CODE — NAME", and IST times', async () => {
    mockRoutes([
      rosterRequest({
        status: 'SUBMITTED', rosterCategory: 'SC', liaisonOfficerReference: 'Ms. A. Rao, Liaison Officer',
        liaisonOfficerEmployeeId: 8, liaisonOfficerEmployeeCode: '2801', liaisonOfficerEmployeeName: 'SAUMYADEEP GHOSH',
        submittedBy: 'someone.else@jci.example', submittedAt: '2026-09-25T09:00:00Z',
      }),
    ])
    const user = userEvent.setup()
    renderWithProviders(<RosterMappingPage />)

    const row = await screen.findByRole('button', { name: /CR-ROSTER-2026-000001/ })
    expect(row).toHaveTextContent('Manager (IT) — HO-IT-E3-004')
    await user.click(row)

    expect(screen.getAllByText('Manager (IT) — HO-IT-E3-004').length).toBeGreaterThan(0)
    expect(screen.getByText('Validated employee: 2801 — SAUMYADEEP GHOSH')).toBeInTheDocument()
    // 2026-09-25T09:00:00Z is 14:30 IST
    expect(screen.getAllByText(/14:30/).length).toBeGreaterThan(0)
  })
})
