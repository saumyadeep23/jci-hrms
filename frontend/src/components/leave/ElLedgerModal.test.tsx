import { describe, expect, it, vi } from 'vitest'
import { render, screen, within } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { ElLedgerModal, isSupersededMigrationOpening } from './ElLedgerModal'
import type { LeaveLedgerEntryResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn() } }))

it.each([
  { employeeId: 2857, label: 'BARNALI BASUMATARY', opening: 79, held: 20, available: 59 },
  { employeeId: 2817, label: 'BIJAY SAHOO', opening: 219, held: 45, available: 174 },
])('uses employee $employeeId balances even when the reviewer unified pool is cached', async ({ employeeId, label, opening, held, available }) => {
  vi.clearAllMocks()
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  client.setQueryData(['leave-balances-mine', new Date().getFullYear()], [{
    leaveTypeCode: 'EL', authorityState: 'UNIFIED_ACTIVE', creditedDays: 164,
    usedDays: 0, reservedDays: 0, unifiedAvailableDays: 164,
  }])
  vi.mocked(apiClient.get).mockImplementation(async (url) => {
    if (url === `/v1/leave-entitlement-balance/by-employee/${employeeId}`) return { data: [{
      leaveTypeCode: 'EL', currentBalance: opening, separateAccountCurrent: 0, availedDays: 0, encashedDays: 0,
    }] }
    if (url === '/leave-ledger-entries') return { data: [entry(1, 'BASELINE_TAKEON', '2026-10-01', opening)] }
    if (url === `/v1/admin/leave/encashment/by-employee/${employeeId}`) return { data: [{
      id: 28, applicationDate: '2026-11-05', elDaysClaimed: held,
      withdrawnAt: null, hrApprovalStatus: 'PENDING', financeApprovalStatus: 'PENDING',
    }] }
    throw new Error(`Unexpected request: ${url}`)
  })
  render(<QueryClientProvider client={client}>
    <ElLedgerModal employeeId={employeeId} employeeLabel={`${employeeId} · ${label}`} onClose={() => {}} />
  </QueryClientProvider>)

  const main = await screen.findByText('Main EL Credit')
  expect(main.parentElement).toHaveTextContent(opening.toFixed(2))
  expect(screen.getByText('Under Process (Hold)').parentElement).toHaveTextContent(held.toFixed(2))
  expect(screen.getByText('Available after hold').parentElement).toHaveTextContent(available.toFixed(2))
  expect(screen.queryByText('Available (single statutory pool)')).not.toBeInTheDocument()
  expect(screen.queryByText('164.00')).not.toBeInTheDocument()
  expect(within(screen.getByRole('table')).getByText(available.toFixed(2))).toBeInTheDocument()
  expect(apiClient.get).toHaveBeenCalledWith('/leave-ledger-entries', {
    params: { employeeId, leaveTypeCode: 'EL' },
  })
  expect(apiClient.get).not.toHaveBeenCalledWith('/leave-balances/mine', expect.anything())
})

function entry(id: number, source: LeaveLedgerEntryResponse['source'], entryDate = '2026-10-01', deltaDays = 311): LeaveLedgerEntryResponse {
  return {
    id, employeeId: 111, employeeCode: '2808', leaveTypeId: 1, leaveTypeCode: 'EL', entryDate, deltaDays, source,
    description: '', relatedDailyAttendanceId: null, relatedLeaveApplicationId: null, createdAt: '2026-10-01T00:00:00Z',
  }
}

describe('EL ledger opening entries', () => {
  it('excludes only a legacy migration opening that duplicates the same certified baseline', () => {
    const baseline = entry(1, 'BASELINE_TAKEON')
    const duplicateMigration = entry(2, 'MIGRATION_OPENING_BALANCE')
    const entries = [baseline, duplicateMigration]

    expect(isSupersededMigrationOpening(baseline, entries)).toBe(false)
    expect(isSupersededMigrationOpening(duplicateMigration, entries)).toBe(true)
  })

  it('retains a migration opening when it is not the same baseline credit', () => {
    const baseline = entry(1, 'BASELINE_TAKEON')
    const distinctMigration = entry(2, 'MIGRATION_OPENING_BALANCE', '2026-10-02')

    expect(isSupersededMigrationOpening(distinctMigration, [baseline, distinctMigration])).toBe(false)
  })
})
