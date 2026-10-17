import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { PayrollReadinessPage } from './PayrollReadinessPage'
import type { PayrollReadinessResponse, ReadinessItem } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

beforeEach(() => { vi.clearAllMocks() })

function item(over: Partial<ReadinessItem> = {}): ReadinessItem {
  return {
    code: 'SOME_CHECK',
    category: 'Attendance',
    status: 'READY',
    label: 'All good',
    detail: 'Nothing to see here.',
    affectedEmployeeCount: null,
    expectedTotal: null,
    drillDownUrl: null,
    ...over,
  }
}

function response(items: ReadinessItem[], calculationAllowed: boolean): PayrollReadinessResponse {
  return { cycleYear: 2026, cycleMonth: 8, items, calculationAllowed }
}

describe('Payroll Readiness checklist', () => {
  it('groups items into Blocker/Warning/Ready/Not Applicable sections and blocks proceeding on a blocker', async () => {
    mockApi({
      'GET /v1/claims-bill/payroll-readiness': response(
        [
          item({ code: 'ATTENDANCE_PERIOD_NOT_FINALISED', status: 'BLOCKER', label: 'Attendance period not finalised', drillDownUrl: '/attendance/periods?year=2026&month=8' }),
          item({ code: 'ACTIVE_EMPLOYEES_NO_PAY_FIXATION', status: 'WARNING', label: 'Active employees missing a current pay fixation', affectedEmployeeCount: 2 }),
          item({ code: 'DA_RATE_MASTER', status: 'READY', label: 'DA rate configured for every scale type in use' }),
          item({ code: 'NPS_PRAN_PREREQUISITES', status: 'NOT_APPLICABLE', label: 'NPS / PRAN prerequisites' }),
        ],
        false,
      ),
    })

    renderWithProviders(<PayrollReadinessPage />)

    expect(await screen.findByText('Attendance period not finalised')).toBeInTheDocument()
    expect(screen.getByText('Active employees missing a current pay fixation')).toBeInTheDocument()
    expect(screen.getByText('2 employee(s)')).toBeInTheDocument()
    expect(screen.getByText('DA rate configured for every scale type in use')).toBeInTheDocument()
    expect(screen.getByText('NPS / PRAN prerequisites')).toBeInTheDocument()

    // Blocked: no "Proceed to Bill Preparation" link, just the resolve-first message.
    expect(screen.getByText('Blocked')).toBeInTheDocument()
    expect(screen.queryByText('Proceed to Bill Preparation')).not.toBeInTheDocument()

    // The attendance drill-down is the corrected route (a real page + query params), not the old dead link.
    const attendanceLinks = screen.getAllByRole('link', { name: 'View' })
    expect(attendanceLinks.some((a) => a.getAttribute('href') === '/attendance/periods?year=2026&month=8')).toBe(true)
  })

  it('allows proceeding, preserving the selected cycle in the link, when there is no blocker', async () => {
    mockApi({
      'GET /v1/claims-bill/payroll-readiness': response(
        [item({ code: 'ATTENDANCE_PERIOD_NOT_FINALISED', status: 'READY', label: 'Attendance period finalised' })],
        true,
      ),
    })

    renderWithProviders(<PayrollReadinessPage />)

    const proceed = await screen.findByText('Proceed to Bill Preparation')
    expect(proceed.closest('a')).toHaveAttribute('href', '/claims-bill-workspace/payroll-batches?cycleYear=2026&cycleMonth=8')
  })
})
