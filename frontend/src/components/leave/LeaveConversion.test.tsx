import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveConversionInbox, LeaveConversionPanel } from './LeaveConversion'
import { friendlyReason } from '../../lib/leavePolicy'
import type { LeaveApplicationResponse, LeaveConversionView, LeavePolicyCategory } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const app = { id: 90, employeeId: 5, leaveTypeId: 2, leaveTypeCode: 'EL', status: 'APPROVED' } as unknown as LeaveApplicationResponse
const cat = (id: number, code: string, name: string, applicable = true): LeavePolicyCategory => ({ leaveTypeId: id, code, name, applicable, reasonCode: null, message: null, accountingMode: 'BALANCE', payConsequence: 'PAID',
  payrollIntegrationPending: false, entitlement: null, limits: null, usage: null, sourceClause: null, policyNote: null, authorityConfirmed: true, fields: [], documents: [] })
const categories = [cat(2, 'EL', 'Earned Leave'), cat(3, 'HPL', 'Half Pay Leave'), cat(4, 'RH', 'Restricted Holiday'), cat(5, 'MATERNITY', 'Maternity Leave', false)]
const row = (over: Partial<LeaveConversionView> = {}): LeaveConversionView => ({ id: 1, originalApplicationId: 90, originalLeaveType: 'EL', targetLeaveTypeCode: 'HPL', targetLeaveTypeName: 'Half Pay Leave', status: 'PENDING', reason: 'medical',
  startDate: '2026-08-01', endDate: '2026-08-03', returnDate: '2026-08-04', deadline: '2026-09-03', requestedAt: '2026-08-05T00:00:00Z', employeeCode: 'EMP-5', employeeName: 'Asha Rao', assignedToName: 'Director Finance', decidedAt: null,
  decisionRemarks: null, newApplicationId: null, payrollAdjustmentPending: false, ...over })

beforeEach(() => vi.clearAllMocks())

describe('Leave conversion - employee', () => {
  it('offers only applicable, convertible categories and requests the conversion for the original application', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /leave-conversions/mine': [], 'GET /leave-applications/policy/eligibility': categories, 'POST /leave-conversions': {} })
    renderWithProviders(<LeaveConversionPanel application={app} employeeId={5} />)
    const select = await screen.findByLabelText(/Convert to/)
    await waitFor(() => expect(screen.getAllByRole('option').length).toBeGreaterThan(1))
    const options = screen.getAllByRole('option').map((o) => o.textContent)
    expect(options.join('|')).toContain('HPL - Half Pay Leave')
    expect(options.join('|')).not.toContain('RH'); expect(options.join('|')).not.toContain('MATERNITY'); expect(options.join('|')).not.toContain('EL - Earned')
    expect(screen.getByRole('button', { name: 'Request conversion' })).toBeDisabled()
    await user.selectOptions(select, '3')
    await user.type(screen.getByLabelText('Reason'), 'medical grounds')
    await user.click(screen.getByRole('button', { name: 'Request conversion' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/leave-conversions', { originalApplicationId: 90, targetLeaveTypeId: 3, reason: 'medical grounds', categoryDetails: null, evidenceDocuments: {} }))
  })

  it('shows the request with its original authority and payroll flag instead of a new form while one is live; a pending request can be withdrawn', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /leave-conversions/mine': [row({ payrollAdjustmentPending: true })], 'GET /leave-applications/policy/eligibility': categories, 'POST /leave-conversions/1/cancel': {} })
    renderWithProviders(<LeaveConversionPanel application={app} employeeId={5} />)
    expect(await screen.findByText(/decided by Director Finance \(original sanctioning authority\)/)).toBeInTheDocument()
    expect(screen.getByText('Payroll adjustment pending')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Request conversion' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Withdraw request' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/leave-conversions/1/cancel'))
  })

  it('renders nothing for a leave that is not sanctioned and has no conversion history', () => {
    mockApi({ 'GET /leave-conversions/mine': [], 'GET /leave-applications/policy/eligibility': categories })
    renderWithProviders(<LeaveConversionPanel application={{ ...app, status: 'PENDING_APPROVAL' }} employeeId={5} />)
    expect(screen.queryByText(/Convert this leave/)).not.toBeInTheDocument()
  })

  it('explains a rejected request in business words (window expired)', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /leave-conversions/mine': [], 'GET /leave-applications/policy/eligibility': categories, 'POST /leave-conversions': apiError(400, 'CONVERSION_WINDOW_EXPIRED: the application had to be made within 30 calendar days') })
    renderWithProviders(<LeaveConversionPanel application={app} employeeId={5} />)
    const select = await screen.findByLabelText(/Convert to/)
    await waitFor(() => expect(screen.getAllByRole('option').length).toBeGreaterThan(1))
    await user.selectOptions(select, '3')
    await user.type(screen.getByLabelText('Reason'), 'late')
    await user.click(screen.getByRole('button', { name: 'Request conversion' }))
    expect(await screen.findByText(/A conversion must be applied for within 30 calendar days/)).toBeInTheDocument()
  })
})

describe('Leave conversion - original sanctioning authority', () => {
  it('lists the requests for the authority; Reject needs remarks; Approve posts the decision', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /leave-conversions/awaiting-my-decision': [row()], 'POST /leave-conversions/1/approve': {} })
    renderWithProviders(<LeaveConversionInbox />)
    expect(await screen.findByText(/EMP-5 · Asha Rao: EL → Half Pay Leave/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reject' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Approve conversion' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/leave-conversions/1/approve', { remarks: null }))
  })

  it('renders nothing when there is nothing to decide or the caller is not an authority', async () => {
    mockApi({ 'GET /leave-conversions/awaiting-my-decision': [] })
    const { container } = renderWithProviders(<LeaveConversionInbox />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    await waitFor(() => expect(container).toBeEmptyDOMElement())
  })
})

describe('reason messages', () => {
  it('uses the exact Educational Leave wording', () => {
    expect(friendlyReason('EDUCATIONAL_RESIDUAL_SERVICE_BELOW_3_YEARS', 'raw')).toBe('Validation Failed: Applicant has less than 3 years of residual service prior to retirement at 58 years (Clause 6.3(b)).')
    expect(friendlyReason('LND_EXCEEDS_FUTURE_HPL_ACCRUAL', 'raw')).toMatch(/superannuation at 58/)
  })
})
