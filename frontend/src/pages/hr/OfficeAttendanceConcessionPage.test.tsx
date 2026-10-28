import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { OfficeAttendanceConcessionPage } from './OfficeAttendanceConcessionPage'

const show = vi.fn()
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn(), delete: vi.fn() } }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show }) }))

const concession = { id: 41, attendanceDate: '2026-10-25', status: 'DRAFT', fullDayRelaxation: true, revisedStartTime: null, revisedEndTime: null, lateGraceMinutes: 0, earlyDepartureGraceMinutes: 0, evidenceReference: null, createdByEmployeeCode: '2801', createdByEmployeeName: 'HR Admin', createdAt: '2026-10-25T10:30:00Z', targets: [{ targetType: 'OFFICE', targetId: 3 }] }

beforeEach(() => { vi.clearAllMocks() })

describe('OfficeAttendanceConcessionPage', () => {
  it('creates an immutable draft with office coverage and approves it', async () => {
    mockApi({
      'GET /regional-offices': { content: [{ id: 3, code: 'HO', name: 'Head Office', officeType: 'HEAD_OFFICE' }] },
      'GET /dpcs': { content: [] },
      'GET /attendance/office-concessions': [],
      'POST /attendance/office-concessions/41/approve': { concession: { ...concession, status: 'APPROVED' }, recalculatedEmployees: 2 },
      'POST /attendance/office-concessions': concession,
    })
    const user = userEvent.setup()
    renderWithProviders(<OfficeAttendanceConcessionPage />)
    await screen.findByRole('button', { name: 'Add coverage' })
    await screen.findByRole('option', { name: /Head Office/ })
    await user.selectOptions(screen.getAllByRole('combobox')[1], '3')
    await user.click(screen.getByRole('button', { name: 'Add coverage' }))
    await user.click(screen.getByRole('checkbox', { name: /Full-day relaxation/ }))
    await user.click(screen.getByRole('button', { name: 'Create immutable draft' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/attendance/office-concessions', expect.objectContaining({ fullDayRelaxation: true, targets: [{ targetType: 'OFFICE', targetId: 3 }] })))
    expect(await screen.findByRole('button', { name: 'Approve draft #41' })).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Approve draft #41' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/attendance/office-concessions/41/approve'))
  })

  it('shows delivery failures and retries them without changing the concession', async () => {
    mockApi({
      'GET /regional-offices': { content: [] }, 'GET /dpcs': { content: [] },
      'GET /attendance/office-concessions/41/email-deliveries': [{ employee_code: '2801', full_name: 'A Employee', email_address: 'a@example.test', status: 'FAILED', attempts: 2, last_error: 'Mailbox rejected', sent_at: null }],
      'GET /attendance/office-concessions': [{ ...concession, status: 'APPROVED' }],
      'POST /attendance/office-concessions/41/retry-email-failures': { retried: 1 },
    })
    const user = userEvent.setup(); renderWithProviders(<OfficeAttendanceConcessionPage />)
    await user.click(await screen.findByRole('button', { name: 'Review email delivery' }))
    expect(await screen.findByText('Mailbox rejected')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Retry failed emails' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/attendance/office-concessions/41/retry-email-failures'))
  })
})
