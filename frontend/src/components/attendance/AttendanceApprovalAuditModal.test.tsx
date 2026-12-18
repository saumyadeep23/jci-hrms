import { beforeEach, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { mockApi, apiError } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { AttendanceApprovalAuditModal } from './AttendanceApprovalAuditModal'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
beforeEach(() => vi.clearAllMocks())
const props = { year: 2026, month: 8, employeeCode: 'EMP-7', date: '2026-08-11', type: 'REGULARIZATION' as const, onClose: vi.fn() }

it('explains when a missed punch has no submitted request', async () => {
  mockApi({ 'GET /attendance/periods/2026/8/approval-audit': [] })
  renderWithProviders(<AttendanceApprovalAuditModal {...props} />)
  expect(await screen.findByText(/No regularization request has been submitted/)).toBeInTheDocument()
})

it('flags unassigned pending requests without inventing an officer or audit trail', async () => {
  mockApi({ 'GET /attendance/periods/2026/8/approval-audit': [{ id: 1, status: 'PENDING', stage: null, from: props.date, to: props.date, pendingWith: null, designation: null, events: [] }] })
  renderWithProviders(<AttendanceApprovalAuditModal {...props} />)
  expect(await screen.findByText(/No officer assigned/)).toBeInTheDocument()
  expect(screen.getByText(/No recorded audit events/)).toBeInTheDocument()
})

it('shows an access error and allows retry rather than claiming no request exists', async () => {
  mockApi({ 'GET /attendance/periods/2026/8/approval-audit': apiError(403, 'Access denied') })
  renderWithProviders(<AttendanceApprovalAuditModal {...props} />)
  expect(await screen.findByRole('button', { name: 'Retry' })).toBeInTheDocument()
  expect(screen.queryByText(/No regularization request/)).not.toBeInTheDocument()
})
