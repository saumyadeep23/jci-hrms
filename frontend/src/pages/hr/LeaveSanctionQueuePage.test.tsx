import { leaveReviewFixture } from '../../test/leaveReviewFixtures'
import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveSanctionQueuePage } from './LeaveSanctionQueuePage'
import type { WorkbenchInboxItem } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ employeeId: 1 }) }))

const item = (over: Partial<WorkbenchInboxItem> & { id: number }): WorkbenchInboxItem => ({
  applicationNumber: `LV-${over.id}`, applicationType: 'LEAVE', applicantPost: 'POST-1', department: 'Accounts', office: 'HO',
  applicantId: 5, applicantCode: 'EMP-5', applicantName: 'Asha Rao', applicantDesignation: 'Manager', leaveTypeCode: 'EL', leaveTypeName: 'Earned Leave',
  startDate: '2027-03-01', endDate: '2027-03-05', totalDays: 5, workflowStage: 'SUBMITTED', submittedAt: '2027-02-20T00:00:00Z',
  currentAuthority: { sequence: 1, name: 'Officer', designation: 'Manager', post: 'POST-1', stepType: 'REPORTING_AUTHORITY', status: 'PENDING' }, nextAuthority: { sequence: 2, name: 'MD', designation: 'MD', post: 'POST-MD', stepType: 'SANCTIONING_AUTHORITY', status: 'PENDING' }, routeSequence: 1, totalRouteSteps: 2, frozenRoute: [], canForward: true, canSanction: false, canReject: true, reason: 'Personal', stationAddress: null, stationContact: null, linkedLeaveApplicationId: null,
  linkOfficer: { required: true, state: 'MISSING', employeeId: null, name: null, acknowledged: false, blockedReason: 'LINK_OFFICER_REQUIRED' }, ...over,
})
const page = (content: WorkbenchInboxItem[], totalElements = content.length) => ({ content, totalElements, totalPages: 1, number: 0, size: 20, first: true, last: true })
const counts = { pending: 3, byStage: { SUBMITTED: 3 }, linkOfficerMissing: 2, linkOfficerRevalidationRequired: 1 }

beforeEach(() => vi.clearAllMocks())

describe('Sanction / Forwarding Workbench inbox', () => {
  it('renders the signed-in officer inbox with counts and Link Officer readiness, from the Workbench API (not the HR-wide list)', async () => {
    mockApi({
      'GET /v1/leave-workbench/inbox/counts': counts,
      'GET /v1/leave-workbench/inbox': page([
        item({ id: 11 }),
        item({ id: 12, totalDays: 2, linkOfficer: { required: false, state: 'NOT_REQUIRED', employeeId: null, name: null, acknowledged: false, blockedReason: null } }),
        item({ id: 13, linkOfficer: { required: true, state: 'ACTIVE', employeeId: 9, name: 'Ravi Kumar', acknowledged: true, blockedReason: null } }),
      ]),
    })
    renderWithProviders(<LeaveSanctionQueuePage />)
    expect(await screen.findByText(/#11 · EMP-5/)).toBeInTheDocument()
    expect(screen.getByText('Link Officer needed').nextSibling).toHaveTextContent('2')
    expect(screen.getByText('Revalidation needed').nextSibling).toHaveTextContent('1')
    expect(screen.getByText(/REQUIRED - none designated/)).toBeInTheDocument()
    expect(screen.getByText(/not required \(3 days or less\)/)).toBeInTheDocument()
    expect(screen.getByText(/Ravi Kumar \(acknowledged\)/)).toBeInTheDocument()
    const urls = vi.mocked(apiClient.get).mock.calls.map((c) => c[0])
    expect(urls).toContain('/v1/leave-workbench/inbox')
    expect(urls).not.toContain('/leave-applications')
  })

  it('blocks Forward and Sanction (but not Reject or Link Officer) while a >3-day application has no valid Link Officer', async () => {
    mockApi({ 'GET /v1/leave-workbench/inbox/counts': counts, 'GET /v1/leave-workbench/inbox': page([item({ id: 11 })]) })
    renderWithProviders(<LeaveSanctionQueuePage />)
    await screen.findByText(/#11/)
    expect(screen.queryByRole('button', { name: 'Forward' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Sanction' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reject' })).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Link Officer' })).toBeEnabled()
  })

  it('sends the search, leave-type and Link-Officer-missing filters to the backend and resets to page 0', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/leave-workbench/inbox/counts': counts, 'GET /v1/leave-workbench/inbox': page([item({ id: 11 })]) })
    renderWithProviders(<LeaveSanctionQueuePage />)
    await screen.findByText(/#11/)
    await user.click(screen.getByLabelText(/Link Officer missing only/))
    await user.type(screen.getByLabelText('Search applicant'), 'asha')
    await user.type(screen.getByLabelText('Leave type code'), 'EL')
    await waitFor(() => {
      const last = vi.mocked(apiClient.get).mock.calls.filter((c) => c[0] === '/v1/leave-workbench/inbox').at(-1)!
      expect(last[1]).toMatchObject({ params: { search: 'asha', leaveType: 'EL', linkOfficerMissing: true, page: 0, size: 20 } })
    })
  })

  it('pages through a long inbox using the backend page parameter', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/leave-workbench/inbox/counts': counts, 'GET /v1/leave-workbench/inbox': page([item({ id: 11 })], 45) })
    renderWithProviders(<LeaveSanctionQueuePage />)
    await screen.findByText(/45 application\(s\)/)
    await user.click(screen.getByRole('button', { name: 'Next' }))
    await waitFor(() => {
      const last = vi.mocked(apiClient.get).mock.calls.filter((c) => c[0] === '/v1/leave-workbench/inbox').at(-1)!
      expect(last[1]).toMatchObject({ params: { page: 1 } })
    })
  })

  it('Forward has no employee picker - the next desk is the frozen route - and posts only remarks', async () => {
    const user = userEvent.setup()
    mockApi({
      'GET /v1/leave-workbench/inbox/counts': counts,
      'GET /v1/leave-workbench/inbox': page([item({ id: 12, totalDays: 2, linkOfficer: { required: false, state: 'NOT_REQUIRED', employeeId: null, name: null, acknowledged: false, blockedReason: null } })]),
      'GET /leave-applications/12': { id: 12, employeeId: 5, employeeCode: 'EMP-5', leaveTypeCode: 'EL', startDate: '2027-03-01', endDate: '2027-03-05', totalDays: 2, reason: 'Personal', status: 'PENDING_APPROVAL', leaveSession: 'FULL_DAY' },
      'GET /v1/leaves/12/routing-history': [],
      'GET /v1/leaves/12/applicant-ledger': [],
      'GET /v1/leave-workbench/leaves/12/review-context': leaveReviewFixture,
      'POST /v1/leaves/12/forward': {},
    })
    renderWithProviders(<LeaveSanctionQueuePage />)
    await screen.findByText(/#12/)
    await user.click(screen.getByRole('button', { name: 'View details' }))
    const dialog = await screen.findByRole('dialog', { name: 'Leave application review' })
    expect(within(dialog).queryByPlaceholderText(/Search by employee/)).toBeNull()
    expect(within(dialog).getByText('Next authority · frozen proper-channel route')).toBeInTheDocument()
    await waitFor(() => expect(within(dialog).getByRole('checkbox', { name: /I have reviewed/ })).toBeEnabled())
    expect(within(dialog).getByRole('button', { name: 'Review forward' })).toBeDisabled()
    await user.click(within(dialog).getByRole('checkbox', { name: /I have reviewed/ }))
    await user.click(within(dialog).getByRole('button', { name: 'Review forward' }))
    const confirmation = screen.getByRole('dialog', { name: 'Confirm forward' })
    await user.click(within(confirmation).getByRole('button', { name: 'Forward' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/leaves/12/forward', { remarks: null }))
  })
})


