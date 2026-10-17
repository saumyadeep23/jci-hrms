import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import { renderWithProviders } from '../../test/renderWithProviders'
import { PimsDashboardPage } from './PimsDashboardPage'
import { apiClient } from '../../api/client'
import { apiError } from '../../test/mockApi'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn() } }))

let perms: string[] = ['POST_MASTER_VIEW']
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: perms.length ? { permissions: perms } : null,
  }),
}))

beforeEach(() => { vi.clearAllMocks(); perms = ['POST_MASTER_VIEW'] })

describe('PIMS workforce summary', () => {
  it('shows totals from the workforce endpoint and a detail link', async () => {
    vi.mocked(apiClient.get).mockResolvedValueOnce({
      data: { businessDate: '2026-10-04', groups: [{ sanctioned: 10, occupied: 6, vacant: 2, reserved: 1, unallocated: 0 }] },
    } as never)
    renderWithProviders(<PimsDashboardPage />)
    expect(await screen.findByText('10')).toBeInTheDocument()
    expect(screen.getByText('Workforce summary')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Open details/i })).toBeInTheDocument()
  })

  it('does not render workforce card when user lacks POST_MASTER_VIEW', () => {
    perms = []
    renderWithProviders(<PimsDashboardPage />)
    expect(screen.queryByText('Workforce summary')).not.toBeInTheDocument()
  })

  it('workforce API is not called when user lacks POST_MASTER_VIEW', () => {
    perms = []
    renderWithProviders(<PimsDashboardPage />)
    // Enabled is false → queryFn never fires → API never called with workforce URL
    expect(vi.mocked(apiClient.get)).not.toHaveBeenCalledWith(
      expect.stringContaining('workforce-planning'), expect.anything(),
    )
  })

  it('shows error message when workforce API fails', async () => {
    vi.mocked(apiClient.get).mockRejectedValueOnce(apiError(503, 'Unavailable'))
    renderWithProviders(<PimsDashboardPage />)
    expect(await screen.findByText(/Workforce summary is unavailable/i)).toBeInTheDocument()
  })

  it('accumulates metrics across multiple groups', async () => {
    vi.mocked(apiClient.get).mockResolvedValueOnce({
      data: {
        businessDate: '2026-10-04',
        groups: [
          { sanctioned: 10, occupied: 6, vacant: 2, reserved: 1, unallocated: 1 },
          { sanctioned: 5, occupied: 3, vacant: 1, reserved: 0, unallocated: 1 },
        ],
      },
    } as never)
    renderWithProviders(<PimsDashboardPage />)
    // 10+5 = 15 sanctioned
    expect(await screen.findByText('15')).toBeInTheDocument()
    // 6+3 = 9 occupied
    expect(screen.getByText('9')).toBeInTheDocument()
  })
})

describe('PIMS analytics workflow pulse', () => {
  it('shows workflow pulse card for POST_MASTER_VIEW', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: { businessDate: '2026-10-04', groups: [{ sanctioned: 10, occupied: 6, vacant: 2, reserved: 1, unallocated: 1 }] } } as never)
      .mockResolvedValueOnce({ data: {
        businessDate: '2026-10-04', calculatedAt: '2026-10-04T06:00:00Z',
        stock: { sanctioned: 10, allocated: 9, occupied: 6, vacant: 2, reserved: 1, unavailable: 1, unallocated: 1, excessSeats: 0, excessIncumbents: 0 },
        recruitment: { openRequisitions: 4, awaitingAppointment: 2, appointedPendingJoining: 1, joined: 8 },
        promotions: { pendingApproval: 2, approvedPendingExecution: 0, executed: 3, failed: 0, expired: 0 },
        separations: { pendingApproval: 1, approved: 0, effective: 1 },
        diagnostics: [],
      } } as never)
    renderWithProviders(<PimsDashboardPage />)

    expect(await screen.findByText('Workflow pulse')).toBeInTheDocument()
    expect(await screen.findByText('Open requisitions')).toBeInTheDocument()
    expect(await screen.findByText('Promotions pending')).toBeInTheDocument()
    expect(await screen.findByText('Separations pending')).toBeInTheDocument()
  })

  it('does not show workflow pulse when user lacks POST_MASTER_VIEW', () => {
    perms = []
    renderWithProviders(<PimsDashboardPage />)
    expect(screen.queryByText('Workflow pulse')).not.toBeInTheDocument()
  })

  it('shows analytics unavailable on API error', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: { businessDate: '2026-10-04', groups: [] } } as never)
      .mockRejectedValueOnce({ isAxiosError: true, response: { status: 503, data: { message: 'Unavailable' } } })
    renderWithProviders(<PimsDashboardPage />)
    expect(await screen.findByText(/Analytics unavailable/i)).toBeInTheDocument()
  })
})
