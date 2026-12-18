import { leaveReviewFixture } from '../../test/leaveReviewFixtures'
import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, within, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveApprovalDrawer } from './LeaveApprovalDrawer'
import type { WorkbenchInboxItem } from '../../types/api'
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ employeeId: 1 }) }))
const item: WorkbenchInboxItem = { id: 42, applicationNumber: 'LV-42', applicationType: 'LEAVE', applicantId: 7, applicantCode: 'E7', applicantName: 'Asha Rao', applicantDesignation: 'Manager', applicantPost: null, department: 'Accounts', office: 'HO', leaveTypeCode: 'EL', leaveTypeName: 'Earned Leave', startDate: '2026-11-09', endDate: '2026-11-11', totalDays: 3, workflowStage: 'SUBMITTED', submittedAt: '2026-11-03T10:00:00Z', currentAuthority: null, nextAuthority: null, routeSequence: 1, totalRouteSteps: 1, frozenRoute: [], canForward: false, canSanction: true, canReject: true, linkOfficer: { required: false, state: 'NOT_REQUIRED', employeeId: null, name: null, acknowledged: false, blockedReason: null }, reason: 'Family event', stationAddress: null, stationContact: null, linkedLeaveApplicationId: null }
function fixtures(status = 'PENDING_APPROVAL') { mockApi({ 'GET /leave-applications/42': { id: 42, employeeId: 7, employeeCode: 'E7', status, reason: 'Family event', leaveSession: 'FULL_DAY', leaveTypeCode: 'EL', totalDays: 3, startDate: item.startDate, endDate: item.endDate }, 'GET /v1/leaves/42/routing-history': [], 'GET /v1/leaves/42/applicant-ledger': [], 'GET /v1/leave-workbench/leaves/42/review-context': leaveReviewFixture, 'POST /v1/leaves/42/reject': {}, 'POST /v1/leaves/42/sanction': {} }) }
beforeEach(() => vi.clearAllMocks())
describe('Live leave review drawer', () => {
  it('validates rejection remarks then submits only the real decision payload', async () => {
    fixtures(); const user = userEvent.setup()
    renderWithProviders(<LeaveApprovalDrawer item={item} initialAction="reject" onClose={vi.fn()} />)
    const review = await screen.findByRole('button', { name: 'Review reject' })
    await waitFor(() => expect(screen.getByRole('checkbox', { name: /I have reviewed/ })).toBeEnabled())
    await user.click(screen.getByRole('checkbox', { name: /I have reviewed/ }))
    await waitFor(() => expect(review).toBeEnabled())
    await user.click(review)
    expect(screen.getByText('Enter a reason for rejection.')).toBeInTheDocument()
    expect(apiClient.post).not.toHaveBeenCalled()
    await user.type(screen.getByLabelText('Remarks (required)'), '  Request does not meet the stated requirement.  ')
    await user.click(review)
    await user.click(within(screen.getByRole('dialog', { name: 'Confirm reject' })).getByRole('button', { name: 'Reject' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/leaves/42/reject', { remarks: 'Request does not meet the stated requirement.' }))
    expect(await screen.findByRole('status')).toHaveTextContent('Rejected successfully')
    expect(screen.getByRole('button', { name: 'Done' })).toBeInTheDocument()
  })
  it('preserves remarks after server failure and never reports success', async () => {
    fixtures(); vi.mocked(apiClient.post).mockRejectedValue(new Error('Assignment changed'))
    const user = userEvent.setup(); renderWithProviders(<LeaveApprovalDrawer item={item} onClose={vi.fn()} />)
    await waitFor(() => expect(screen.getByRole('checkbox', { name: /I have reviewed/ })).toBeEnabled())
    await user.click(screen.getByRole('checkbox', { name: /I have reviewed/ }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Review sanction' })).toBeEnabled())
    await user.type(screen.getByLabelText('Remarks (optional)'), 'Reviewed application')
    await user.click(screen.getByRole('button', { name: 'Review sanction' }))
    await user.click(within(screen.getByRole('dialog', { name: 'Confirm sanction' })).getByRole('button', { name: 'Sanction' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Confirm sanction' })).not.toBeInTheDocument())
    expect(screen.getByLabelText('Remarks (optional)')).toHaveValue('Reviewed application')
    expect(screen.queryByText(/Sanctioned successfully/)).not.toBeInTheDocument()
  })
  it('blocks sanction for a stale completed application and hides unavailable permissions', async () => {
    fixtures('APPROVED'); renderWithProviders(<LeaveApprovalDrawer item={item} onClose={vi.fn()} />)
    expect(await screen.findByText(/no longer pending approval/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Review sanction' })).toBeDisabled()
    expect(screen.queryByRole('button', { name: /^Forward$/ })).not.toBeInTheDocument()
    expect(apiClient.post).not.toHaveBeenCalled()
  })
  it('respects Link Officer blocking while allowing rejection', async () => {
    fixtures(); const user = userEvent.setup()
    renderWithProviders(<LeaveApprovalDrawer item={{ ...item, linkOfficer: { ...item.linkOfficer, blockedReason: 'LINK_OFFICER_REQUIRED', state: 'MISSING', required: true } }} onClose={vi.fn()} />)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Review sanction' })).toBeDisabled())
    await screen.findByRole('heading', { name: 'Decision context' })
    await waitFor(() => expect(screen.getByRole('checkbox', { name: /I have reviewed/ })).toBeEnabled())
    await user.click(screen.getByRole('checkbox', { name: /I have reviewed/ }))
    expect(screen.getByRole('button', { name: /^Sanction$/ })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: /^Reject$/ }))
    expect(screen.getByRole('button', { name: 'Review reject' })).toBeEnabled()
  })
  it('prevents every decision before review acknowledgement and after unchecking it', async () => {
    fixtures(); const user = userEvent.setup()
    renderWithProviders(<LeaveApprovalDrawer item={item} onClose={vi.fn()} />)
    const checkbox = await screen.findByRole('checkbox', { name: /I have reviewed/ })
    await waitFor(() => expect(checkbox).toBeEnabled())
    expect(screen.getByRole('button', { name: 'Review sanction' })).toBeDisabled()
    expect(screen.getByRole('button', { name: /^Reject$/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Continue with sanction' })).toBeDisabled()
    expect(apiClient.post).not.toHaveBeenCalled()
    await user.click(checkbox)
    expect(screen.getByRole('button', { name: 'Review sanction' })).toBeEnabled()
    await user.click(checkbox)
    expect(screen.getByRole('button', { name: 'Review sanction' })).toBeDisabled()
    expect(apiClient.post).not.toHaveBeenCalled()
  })
  it('keeps decisions blocked when review context times out', async () => {
    fixtures()
    const original = vi.mocked(apiClient.get).getMockImplementation()!
    vi.mocked(apiClient.get).mockImplementation((url, config) => url === '/v1/leave-workbench/leaves/42/review-context'
      ? Promise.reject(new Error('Review context timed out. Refresh context to retry.')) : original(url, config))
    renderWithProviders(<LeaveApprovalDrawer item={item} onClose={vi.fn()} />)
    await screen.findByText('Decision context unavailable')
    expect(screen.getByRole('checkbox', { name: /I have reviewed/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Review sanction' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Continue with sanction' })).toBeDisabled()
    expect(apiClient.post).not.toHaveBeenCalled()
  })
  it('does not allow acknowledgement or actions when required ledger data fails', async () => {
    fixtures()
    const original = vi.mocked(apiClient.get).getMockImplementation()!
    vi.mocked(apiClient.get).mockImplementation((url, config) => url === '/v1/leaves/42/applicant-ledger' ? Promise.reject(new Error('Forbidden')) : original(url, config))
    renderWithProviders(<LeaveApprovalDrawer item={item} onClose={vi.fn()} />)
    expect(await screen.findByText(/ledger could not be loaded/)).toBeInTheDocument()
    expect(screen.getByRole('checkbox', { name: /I have reviewed/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Review sanction' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Refresh review information' })).toBeEnabled()
    expect(apiClient.post).not.toHaveBeenCalled()
  })})






