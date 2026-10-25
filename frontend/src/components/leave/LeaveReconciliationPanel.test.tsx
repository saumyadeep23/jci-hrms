import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeaveReconciliationPanel } from './LeaveReconciliationPanel'
import type { BaselineTakeOnResponse } from '../../types/api'

const auth = vi.hoisted(() => ({ permissions: [] as string[], employeeCode: 'CHECKER' }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ me: { employeeCode: auth.employeeCode }, hasPermission: (...p: string[]) => p.some((v) => auth.permissions.includes(v)) }) }))
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
const baseline = { baselineId: 'baseline-1', employeeCode: '2801', leaveTypeCode: 'EL', asOnDate: '2026-01-01', openingBalance: 164, status: 'APPROVED', physicalServiceBookFolio: 'SB12', verificationOrderRef: 'HR/1' } as BaselineTakeOnResponse
const record = { id: 7, employeeCode: '2801', employeeName: 'Employee', leaveType: 'EL', balanceYear: 2026, openingBalance: 164, status: 'RECONCILIATION_REQUIRED', preparedBy: 'MAKER', takeOnAsOfDate: '2026-01-01', sourceDocumentRef: 'SB12' }
function routes(rows: unknown[] = [], verified: unknown[] = [], extra = {}) {
  mockApi({ 'GET /leave-reconciliation/report/unreconciled': rows, 'GET /leave-reconciliation/awaiting-activation': verified, 'GET /leave-reconciliation/report/activated': [], ...extra })
}
beforeEach(() => { vi.clearAllMocks(); auth.permissions = ['LEAVE_RECONCILIATION_VIEW']; auth.employeeCode = 'CHECKER' })

describe('Leave reconciliation and activation', () => {
  it('requires reconciliation view permission', () => {
    auth.permissions = []
    renderWithProviders(<LeaveReconciliationPanel baselines={[baseline]} />)
    expect(screen.getByText(/Reconciliation access is required/)).toBeInTheDocument()
    expect(apiClient.get).not.toHaveBeenCalled()
  })
  it('prepares an approved baseline without activating it', async () => {
    auth.permissions.push('LEAVE_RECONCILIATION_PREPARE')
    routes([], [], { 'POST /leave-reconciliation/bulk/import': { rows: [{ status: 'SUCCESS' }] } })
    renderWithProviders(<LeaveReconciliationPanel baselines={[baseline]} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Prepare 2801 EL' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-reconciliation/bulk/import', [expect.objectContaining({ employeeCode: '2801', leaveType: 'EL', balanceValue: 164, sourceReference: 'BASELINE#baseline-1' })]))
    expect(apiClient.post).toHaveBeenCalledTimes(1)
  })
  it('requires evidence-backed independent certification', async () => {
    auth.permissions.push('LEAVE_RECONCILIATION_VERIFY')
    routes([record], [], { 'POST /leave-reconciliation/7/verify': {} })
    renderWithProviders(<LeaveReconciliationPanel baselines={[baseline]} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Certify' }))
    expect(screen.getByLabelText('Certified opening days')).toHaveValue(164)
    await userEvent.click(screen.getByRole('button', { name: 'Confirm certification' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-reconciliation/7/verify', { certifiedValue: 164, takeOnAsOfDate: '2026-01-01', evidenceReference: 'SB12' }))
  })
  it('does not offer certification to the preparer', async () => {
    auth.employeeCode = 'MAKER'; auth.permissions.push('LEAVE_RECONCILIATION_VERIFY')
    routes([record])
    renderWithProviders(<LeaveReconciliationPanel baselines={[]} />)
    await screen.findByText('Awaiting certification')
    expect(screen.queryByRole('button', { name: 'Certify' })).not.toBeInTheDocument()
  })
  it('activates only verified records through the guarded backend endpoint', async () => {
    auth.permissions.push('LEAVE_RECONCILIATION_ACTIVATE')
    routes([], [{ ...record, status: 'VERIFIED' }], { 'POST /leave-reconciliation/7/activate': {} })
    renderWithProviders(<LeaveReconciliationPanel baselines={[]} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Activate 2801 EL' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-reconciliation/7/activate', undefined))
  })
  it('shows row-level import rejection instead of treating an HTTP success as activation', async () => {
    auth.permissions.push('LEAVE_RECONCILIATION_PREPARE')
    routes([], [], { 'POST /leave-reconciliation/bulk/import': { rows: [{ status: 'ERROR', message: 'Employee is outside your authorised scope' }] } })
    renderWithProviders(<LeaveReconciliationPanel baselines={[baseline]} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Prepare 2801 EL' }))
    expect((await screen.findAllByText(/Employee is outside your authorised scope/)).length).toBeGreaterThan(0)
  })

  it('bulk prepares every eligible matching baseline, including entries beyond 100, without replaying existing records', async () => {
    auth.permissions.push('LEAVE_RECONCILIATION_PREPARE')
    const uploaded = Array.from({ length: 125 }, (_, i) => ({ ...baseline, baselineId: `baseline-${i}`, employeeCode: String(4000 + i) }))
    routes([{ ...record, employeeCode: '4000' }], [], {
      'POST /leave-reconciliation/bulk/import': { rows: Array.from({ length: 124 }, () => ({ status: 'SUCCESS' })) },
    })
    renderWithProviders(<LeaveReconciliationPanel baselines={[...uploaded, { ...baseline, status: 'PENDING_APPROVAL' }, { ...baseline, leaveTypeCode: 'CL' }]} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Prepare all matching baselines (124)' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalled())
    const payload = vi.mocked(apiClient.post).mock.calls[0][1] as { employeeCode: string }[]
    expect(payload).toHaveLength(124)
    expect(payload[123].employeeCode).toBe('4124')
    expect(payload.some((r) => r.employeeCode === '4000' || r.employeeCode === '2801')).toBe(false)
    expect(await screen.findByText(/Preparation result: 124 prepared/)).toBeInTheDocument()
  })

  it('bulk preparation respects the employee filter', async () => {
    auth.permissions.push('LEAVE_RECONCILIATION_PREPARE')
    routes([], [], { 'POST /leave-reconciliation/bulk/import': { rows: [{ status: 'SUCCESS' }] } })
    renderWithProviders(<LeaveReconciliationPanel baselines={[baseline, { ...baseline, baselineId: 'other', employeeCode: '9999' }]} />)
    await screen.findByRole('button', { name: 'Prepare all matching baselines (2)' })
    await userEvent.type(screen.getByLabelText('Filter by employee code'), '9999')
    await userEvent.click(screen.getByRole('button', { name: 'Prepare all matching baselines (1)' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-reconciliation/bulk/import', [expect.objectContaining({ employeeCode: '9999' })]))
  })

  it('refreshes successful rows after a partially rejected bulk import', async () => {
    auth.permissions.push('LEAVE_RECONCILIATION_PREPARE')
    let imported = false
    routes([], [], {
      'GET /leave-reconciliation/report/unreconciled': () => imported ? [record] : [],
      'POST /leave-reconciliation/bulk/import': () => {
        imported = true
        return { rows: [{ status: 'SUCCESS', employeeCode: '2801' }, { status: 'ERROR', employeeCode: '9999', message: 'Outside scope' }] }
      },
    })
    renderWithProviders(<LeaveReconciliationPanel baselines={[baseline, { ...baseline, baselineId: 'other', employeeCode: '9999' }]} />)
    await userEvent.click(await screen.findByRole('button', { name: 'Prepare all matching baselines (2)' }))
    expect(await screen.findByText(/Preparation result: 1 prepared, 0 already present, 1 unsuccessful/)).toBeInTheDocument()
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Prepare 2801 EL' })).not.toBeInTheDocument())
    expect(screen.getByRole('button', { name: 'Prepare 9999 EL' })).toBeEnabled()
  })
})
