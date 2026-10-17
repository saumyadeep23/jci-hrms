import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LinkOfficerDialog } from './LinkOfficerDialog'
import type { LinkOfficerCandidate } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const cand = (over: Partial<LinkOfficerCandidate> & { employeeId: number; name: string }): LinkOfficerCandidate => ({
  employeeCode: `E-${over.employeeId}`, designation: 'Officer', post: null, departmentName: 'Accounts', officeName: null, eligible: true, availability: 'AVAILABLE',
  blockers: [], warnings: [], leaveConflicts: [], overlappingLinkOfficerAssignments: [], ...over,
})
const target = { id: 50, applicantName: 'Asha Rao', applicantCode: 'EMP-5', startDate: '2027-03-01', endDate: '2027-03-05', totalDays: 5 }
const candidates = [
  cand({ employeeId: 1, name: 'Available Person' }),
  cand({ employeeId: 2, name: 'Cautious Person', availability: 'CAUTION', warnings: ['PENDING_LEAVE_OVERLAP'], leaveConflicts: [{ applicationId: 77, status: 'PENDING_APPROVAL', leaveType: 'CL', from: '2027-03-02', to: '2027-03-03' }] }),
  cand({ employeeId: 3, name: 'Blocked Person', eligible: false, availability: 'UNAVAILABLE', blockers: ['SANCTIONED_LEAVE_OVERLAP'], leaveConflicts: [{ applicationId: 78, status: 'APPROVED', leaveType: 'EL', from: '2027-03-01', to: '2027-03-04' }] }),
]

beforeEach(() => {
  vi.clearAllMocks()
  mockApi({ 'GET /v1/leave-workbench/leaves/50/link-officer/candidates': candidates, 'POST /v1/leave-workbench/leaves/50/link-officer': {} })
})

describe('Link Officer dialog', () => {
  it('lists the backend candidates with availability and conflict detail, and pre-selects nobody', async () => {
    renderWithProviders(<LinkOfficerDialog application={target} onClose={() => {}} />)
    expect(await screen.findByText('Available Person')).toBeInTheDocument()
    expect(screen.getByText('AVAILABLE')).toBeInTheDocument()
    expect(screen.getByText('CAUTION')).toBeInTheDocument()
    expect(screen.getByText('UNAVAILABLE')).toBeInTheDocument()
    expect(screen.getByText(/On sanctioned leave during this period/)).toBeInTheDocument()
    expect(screen.getByText(/Leave #77 CL/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Designate Link Officer' })).toBeDisabled()
    expect(screen.queryByText(/Designate .* as Link Officer/)).toBeNull()
  })

  it('states that the Link Officer is separate from the sanction route and has no authority', async () => {
    renderWithProviders(<LinkOfficerDialog application={target} onClose={() => {}} />)
    await screen.findByText('Available Person')
    expect(screen.getByText(/part of the sanction route/)).toBeInTheDocument()
    expect(screen.getByText(/nothing is pre-selected/)).toBeInTheDocument()
  })

  it('does not allow selecting a candidate on sanctioned leave', async () => {
    renderWithProviders(<LinkOfficerDialog application={target} onClose={() => {}} />)
    await screen.findByText('Blocked Person')
    const row = screen.getByText('Blocked Person').closest('tr')!
    expect(row.querySelector('button')).toBeDisabled()
  })

  it('requires an explicit, recorded acknowledgement of warnings, then posts the choice with acceptWarnings', async () => {
    const user = userEvent.setup()
    const onClose = vi.fn()
    renderWithProviders(<LinkOfficerDialog application={target} onClose={onClose} />)
    const row = (await screen.findByText('Cautious Person')).closest('tr')!
    await user.click(row.querySelector('button')!)
    const designate = screen.getByRole('button', { name: 'Designate Link Officer' })
    expect(designate).toBeDisabled()
    await user.click(screen.getByRole('checkbox'))
    expect(designate).toBeEnabled()
    await user.type(screen.getByPlaceholderText(/Optional note/), 'covers the desk')
    await user.click(designate)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/leave-workbench/leaves/50/link-officer', { linkOfficerEmployeeId: 2, remarks: 'covers the desk', acceptWarnings: true }))
    await waitFor(() => expect(onClose).toHaveBeenCalled())
  })

  it('an available candidate needs no warning acknowledgement', async () => {
    const user = userEvent.setup()
    renderWithProviders(<LinkOfficerDialog application={target} onClose={() => {}} />)
    const row = (await screen.findByText('Available Person')).closest('tr')!
    await user.click(row.querySelector('button')!)
    expect(screen.queryByRole('checkbox')).toBeNull()
    await user.click(screen.getByRole('button', { name: 'Designate Link Officer' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith(expect.any(String), expect.objectContaining({ linkOfficerEmployeeId: 1, acceptWarnings: false })))
  })

  it('shows the backend refusal instead of failing silently', async () => {
    const user = userEvent.setup()
    mockApi({
      'GET /v1/leave-workbench/leaves/50/link-officer/candidates': candidates,
      'POST /v1/leave-workbench/leaves/50/link-officer': apiError(409, 'LINK_OFFICER_UNAVAILABLE: SANCTIONED_LEAVE_OVERLAP'),
    })
    renderWithProviders(<LinkOfficerDialog application={target} onClose={() => {}} />)
    const row = (await screen.findByText('Available Person')).closest('tr')!
    await user.click(row.querySelector('button')!)
    await user.click(screen.getByRole('button', { name: 'Designate Link Officer' }))
    expect(await screen.findByText(/LINK_OFFICER_UNAVAILABLE|Could not designate/)).toBeInTheDocument()
  })
})
