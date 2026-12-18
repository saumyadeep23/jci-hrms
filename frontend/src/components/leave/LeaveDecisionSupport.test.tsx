import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveDecisionSupport } from './LeaveDecisionSupport'
import type { LeaveApplicationResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const app = { id: 50, employeeId: 5, employeeCode: 'EMP-5', leaveTypeId: 1, leaveTypeCode: 'COMMUTED', startDate: '2027-03-01', endDate: '2027-03-05', totalDays: 5, reason: 'medical treatment',
  commutedCategory: 'MEDICAL', medicalDocumentId: 9, medicalVerificationStatus: 'PENDING', fitnessDocumentId: null } as unknown as LeaveApplicationResponse
const entry = (id: number, date: string, delta: number, source: string) => ({ id, employeeId: 5, employeeCode: 'EMP-5', leaveTypeId: 1, leaveTypeCode: 'EL', entryDate: date, deltaDays: delta, description: 'x', source, relatedDailyAttendanceId: null, relatedLeaveApplicationId: null, createdAt: '' })
const ledger = [entry(2, '2026-11-10', -6, 'EL_AVAILMENT_DEBIT'), entry(1, '2026-07-01', 15, 'EL_SEMI_ANNUAL_ACCRUAL')]

beforeEach(() => vi.clearAllMocks())

describe('Workbench decision support', () => {
  it('separates the PENDING current application from SANCTIONED track-record rows', async () => {
    mockApi({ 'GET /v1/leaves/50/applicant-ledger': ledger })
    renderWithProviders(<LeaveDecisionSupport application={app} />)
    expect(screen.getByText(/PENDING - not a confirmed absence/)).toBeInTheDocument()
    expect(screen.getByText(/medical treatment/)).toBeInTheDocument()
    expect(await screen.findAllByText('SANCTIONED')).toHaveLength(2)
    expect(screen.getByText(/EL Availed \(Leave Debit\)/)).toBeInTheDocument()
    expect(screen.getByText('-6')).toBeInTheDocument()
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/leaves/50/applicant-ledger')
  })

  it('says plainly that unit availability / overlapping absence are loaded separately in the review drawer', async () => {
    mockApi({ 'GET /v1/leaves/50/applicant-ledger': [] })
    renderWithProviders(<LeaveDecisionSupport application={app} />)
    expect(screen.getByTestId('unit-availability-unavailable')).toHaveTextContent(/available to the current assignee in the workbench review drawer/)
    expect(await screen.findByText(/No sanctioned ledger entries yet/)).toBeInTheDocument()
  })

  it('degrades gracefully when the applicant ledger is outside the officer scope', async () => {
    mockApi({ 'GET /v1/leaves/50/applicant-ledger': apiError(403, 'forbidden') })
    renderWithProviders(<LeaveDecisionSupport application={app} />)
    expect(await screen.findByText(/ledger could not be loaded/)).toBeInTheDocument()
  })

  it('exposes Commuted Leave medical evidence with verification actions; Reject needs remarks', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/leaves/50/applicant-ledger': [], 'POST /leave-applications/50/medical-verification': {} })
    renderWithProviders(<LeaveDecisionSupport application={app} />)
    expect(screen.getByText(/Medical certificate: document attached/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reject' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Verify' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-applications/50/medical-verification', { approved: true, remarks: null }))
  })

  it('shows no evidence section for ordinary leave', async () => {
    mockApi({ 'GET /v1/leaves/50/applicant-ledger': [] })
    renderWithProviders(<LeaveDecisionSupport application={{ ...app, commutedCategory: null, medicalDocumentId: null } as LeaveApplicationResponse} />)
    expect(screen.queryByText(/Evidence/)).toBeNull()
  })
})


