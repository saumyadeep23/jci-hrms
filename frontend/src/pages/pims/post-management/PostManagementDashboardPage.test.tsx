import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, fireEvent } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { apiError, mockApi } from '../../../test/mockApi'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { PostManagementDashboardPage } from './PostManagementDashboardPage'
import type { PostManagementDashboardResponse, PostMasterResponse, ReconciliationRequestResponse } from '../../../types/api'
import type { EstablishmentAnalyticsResponse } from './EstablishmentAnalyticsPanel'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = []
let officialEmail = 'hr.pers@jci.example'
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: permissions.length ? { officialEmail, permissions } : null,
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

const dashboard = (over: Partial<PostManagementDashboardResponse> = {}): PostManagementDashboardResponse => ({
  totalSanctioned: 120, occupied: 85, vacant: 25, frozen: 8, abolished: 2,
  pendingCreationRequests: 3, pendingReconApprovals: 1, ...over,
})

const post = (over: Partial<PostMasterResponse> & { id: number }): PostMasterResponse =>
  ({
    postCode: `PC${over.id}`, title: `Post ${over.id}`,
    departmentName: 'Admin Dept', vacancyStatus: 'VACANT',
    designationId: 1, designationName: 'Officer', payScaleId: null, payScaleName: null,
    payBandId: null, payBandName: null, gradePayId: null, gradePayName: null,
    isSanctioned: true, sanctionedDate: '2024-01-01', createdAt: '2024-01-01T06:00:00Z',
    updatedAt: '2024-01-01T06:00:00Z',
    postNumber: `PN${over.id}`, businessPostCode: `BPC${over.id}`, legacyPostCode: `LPC${over.id}`,
    activeReconciliationRequestId: null, sanctionOrder: null, abolishedDate: null,
    ...over,
  } as PostMasterResponse)

const frozenPost = (id: number): PostMasterResponse =>
  post({ id, vacancyStatus: 'FROZEN', postCode: `FRZ${id}`, title: `Frozen Post ${id}`, businessPostCode: `BFPC${id}` })

const reconReq = (over: Partial<ReconciliationRequestResponse> & { id: number }): ReconciliationRequestResponse =>
  ({
    requestNumber: `RR-${over.id}`, status: 'SUBMITTED',
    targetPostId: 10, targetPostCode: 'PC10', targetPostTitle: 'Target Post',
    initiatorEmployeeId: 5, initiatorEmployeeCode: 'EMP-5', initiatorName: 'Asha Rao',
    submittedAt: '2026-09-25T09:00:00Z', holdApprovedAt: null, holdApprovedById: null,
    holdRejectedAt: null, holdRejectedById: null, holdRejectionRemarks: null,
    clearanceSubmittedAt: null, clearanceApprovedAt: null, clearanceApprovedById: null,
    clearedAt: null, clearedById: null, withdrawnAt: null, withdrawnById: null,
    expectedVersion: 1, remarks: null, clearanceRemarks: null, evidence: [],
    ...over,
  } as ReconciliationRequestResponse)

const emptyPage = <T,>(): { content: T[]; totalElements: number; totalPages: number; number: number; size: number; first: boolean; last: boolean } =>
  ({ content: [], totalElements: 0, totalPages: 0, number: 0, size: 10, first: true, last: true })

const page = <T,>(items: T[]) =>
  ({ content: items, totalElements: items.length, totalPages: 1, number: 0, size: 10, first: true, last: true })

beforeEach(() => { vi.clearAllMocks(); permissions = []; officialEmail = 'hr.pers@jci.example' })

describe('Post Management Dashboard — metrics', () => {
  it('renders all 7 summary cards with values from the dashboard endpoint', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': page([]),
      'GET /v1/recon-requests': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)

    expect(await screen.findByText('120')).toBeInTheDocument()  // totalSanctioned
    expect(screen.getByText('85')).toBeInTheDocument()          // occupied
    expect(screen.getByText('25')).toBeInTheDocument()          // vacant
    expect(screen.getByText('8')).toBeInTheDocument()           // frozen
    expect(screen.getByText('2')).toBeInTheDocument()           // abolished
    expect(screen.getByText('3')).toBeInTheDocument()           // pendingCreationRequests
    expect(screen.getByText('1')).toBeInTheDocument()           // pendingReconApprovals
  })

  it('shows — for metric values while loading', () => {
    permissions = ['POST_MASTER_VIEW']
    // No mockApi call — queries will remain pending
    vi.mocked(apiClient.get).mockReturnValue(new Promise(() => {}))
    renderWithProviders(<PostManagementDashboardPage />)
    // Before data arrives, SummaryCard renders — with 'undefined' → '—'
    expect(screen.getAllByText('—').length).toBeGreaterThanOrEqual(7)
  })

  it('shows an error state when dashboard API fails', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': apiError(403, 'Forbidden'),
      'GET /v1/posts': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText(/Check POST_MASTER_VIEW permission/)).toBeInTheDocument()
  })
})

describe('Post Management Dashboard — frozen seats panel', () => {
  it('shows frozen seats panel for POST_MASTER_VIEW holder with FROZEN warning text', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard({ frozen: 1 }),
      'GET /v1/posts': page([frozenPost(7)]),
    })
    renderWithProviders(<PostManagementDashboardPage />)

    expect(await screen.findByText(/Frozen Seats/i)).toBeInTheDocument()
    expect(screen.getByText(/Frozen Post 7/)).toBeInTheDocument()
    expect(screen.getByText(/BFPC7/)).toBeInTheDocument()
    expect(screen.getByText(/incumbency assignments are blocked/i)).toBeInTheDocument()
  })

  it('hides frozen seats panel entirely when user lacks POST_MASTER_VIEW', async () => {
    permissions = ['POST_REQUEST_APPROVE']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/recon-requests': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(screen.queryByText(/Frozen Seats/i)).not.toBeInTheDocument()
  })

  it('shows no frozen posts message when list is empty', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard({ frozen: 0 }),
      'GET /v1/posts': page([]),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText(/No frozen seats/i)).toBeInTheDocument()
  })
})

describe('Post Management Dashboard — pending reconciliation panel', () => {
  it('shows recon panel for POST_REQUEST_VIEW holder with SUBMITTED request details', async () => {
    permissions = ['POST_MASTER_VIEW', 'POST_REQUEST_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard({ pendingReconApprovals: 1 }),
      'GET /v1/posts': emptyPage(),
      'GET /v1/recon-requests': page([reconReq({ id: 42, status: 'SUBMITTED', requestNumber: 'RR-42' })]),
    })
    renderWithProviders(<PostManagementDashboardPage />)

    // Wait for panel heading, then assert request details
    expect(await screen.findByText(/Pending Reconciliation/i)).toBeInTheDocument()
    expect(await screen.findByText('RR-42')).toBeInTheDocument()
    expect(await screen.findByText('HOLD')).toBeInTheDocument()
  })

  it('shows graceful error when V143 is not applied (recon API fails)', async () => {
    permissions = ['POST_MASTER_VIEW', 'POST_REQUEST_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/recon-requests': apiError(500, 'Table not found'),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText(/V143 may not be applied yet/i)).toBeInTheDocument()
  })

  it('shows CLEARANCE badge for CLEARANCE_SUBMITTED recon request', async () => {
    permissions = ['POST_MASTER_VIEW', 'POST_REQUEST_APPROVE']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/recon-requests': page([reconReq({ id: 99, status: 'CLEARANCE_SUBMITTED' })]),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText('CLEARANCE')).toBeInTheDocument()
  })

  it('hides recon panel when user has neither POST_REQUEST_VIEW nor POST_REQUEST_APPROVE', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(screen.queryByText(/Pending Reconciliation/i)).not.toBeInTheDocument()
  })
})

describe('Post Management Dashboard — IST timestamp display', () => {
  it('formats a UTC instant as dd/mm/yyyy hh:mm in IST (UTC+5:30)', async () => {
    permissions = ['POST_MASTER_VIEW', 'POST_REQUEST_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      // submittedAt: 2026-09-25T09:00:00Z → IST 14:30 on 25/09/2026
      'GET /v1/recon-requests': page([reconReq({ id: 1, status: 'SUBMITTED', submittedAt: '2026-09-25T09:00:00Z' })]),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    // The panel renders "Submitted <formatted-date> IST"
    // UTC 09:00 → IST 14:30
    expect(await screen.findByText(/14:30/)).toBeInTheDocument()
  })

  it('renders — for null/undefined timestamps without throwing', async () => {
    permissions = ['POST_MASTER_VIEW', 'POST_REQUEST_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/recon-requests': page([reconReq({ id: 1, status: 'SUBMITTED', submittedAt: null as unknown as string })]),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    // Should not throw; '—' rendered for null date
    expect(screen.queryByText(/Error/)).not.toBeInTheDocument()
  })
})

describe('Post Management Dashboard — quick actions by permission', () => {
  it('shows "Browse Post Register" only for POST_MASTER_VIEW', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(screen.getByRole('button', { name: /Browse Post Register/i })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /New Post Request/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Review Approvals/i })).not.toBeInTheDocument()
  })

  it('shows "New Post Request" only for POST_REQUEST_SUBMIT', async () => {
    permissions = ['POST_REQUEST_SUBMIT']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/recon-requests': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(screen.getByRole('button', { name: /New Post Request/i })).toBeInTheDocument()
  })

  it('shows "Review Approvals" only for POST_REQUEST_APPROVE', async () => {
    permissions = ['POST_REQUEST_APPROVE']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/recon-requests': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(screen.getByRole('button', { name: /Review Approvals/i })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /New Post Request/i })).not.toBeInTheDocument()
  })

  it('shows "Post Reports" only for POST_REPORT_VIEW', async () => {
    permissions = ['POST_REPORT_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(screen.getByRole('button', { name: /Post Reports/i })).toBeInTheDocument()
  })

  it('HR_ADMIN_PERS (POST_MASTER_VIEW + POST_REQUEST_SUBMIT) does not see Approvals action', async () => {
    permissions = ['POST_MASTER_VIEW', 'POST_REQUEST_SUBMIT']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/recon-requests': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(screen.queryByRole('button', { name: /Review Approvals/i })).not.toBeInTheDocument()
  })
})

describe('Post Management Dashboard — global search', () => {
  it('searches by postNumber, businessPostCode and legacyPostCode and shows all three in results', async () => {
    const user = userEvent.setup()
    permissions = ['POST_MASTER_VIEW']
    const searchResult = post({ id: 5, postNumber: 'PN-SEARCH-001', businessPostCode: 'BPC-SEARCH-001', legacyPostCode: 'LPC-SEARCH-001', title: 'Deputy Director' })
    // Use a function handler to differentiate the frozen-seats call (no search param) from the search call
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': (cfg: { params?: Record<string, unknown> } | undefined) =>
        cfg?.params?.search ? page([searchResult]) : emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    // Wait for frozen panel to load (confirms initial /v1/posts call finished)
    expect(await screen.findByText(/No frozen seats/i)).toBeInTheDocument()

    await user.type(screen.getByPlaceholderText(/Search by post number/i), 'PN-SEARCH-001')
    await user.click(screen.getByRole('button', { name: 'Search' }))

    expect(await screen.findByText('PN-SEARCH-001')).toBeInTheDocument()
    expect(screen.getByText('BPC-SEARCH-001')).toBeInTheDocument()
    expect(screen.getByText('LPC-SEARCH-001')).toBeInTheDocument()
    expect(screen.getByText('Deputy Director')).toBeInTheDocument()

    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/posts', expect.objectContaining({
      params: expect.objectContaining({ search: 'PN-SEARCH-001' }),
    }))
  })

  it('shows empty-results message when search returns nothing', async () => {
    const user = userEvent.setup()
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': page([]),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())

    await user.type(screen.getByPlaceholderText(/Search by post number/i), 'NOTEXIST')
    await user.click(screen.getByRole('button', { name: 'Search' }))

    expect(await screen.findByText(/No posts matched/i)).toBeInTheDocument()
  })

  it('search also triggers on Enter key', async () => {
    const user = userEvent.setup()
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': page([]),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())

    const input = screen.getByPlaceholderText(/Search by post number/i)
    await user.type(input, 'ABC{Enter}')
    await waitFor(() =>
      expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/posts', expect.objectContaining({
        params: expect.objectContaining({ search: 'ABC' }),
      }))
    )
  })
})

// ----------------------------------------------------------------- helpers for workforce tests

const wfPosition = (
  groups: Array<Partial<{
    groupId: number; groupCode: string; sanctioned: number; allocated: number
    occupied: number; vacant: number; reserved: number; unallocated: number
    excessSeats: number; excessIncumbents: number
  }>> = [],
  diagnostics: string[] = [],
) => ({
  businessDate: '2026-10-04',
  groups: groups.map((g, i) => ({
    groupId: g.groupId ?? i + 1, groupCode: g.groupCode ?? `G${i + 1}`,
    sanctioned: g.sanctioned ?? 0, allocated: g.allocated ?? 0,
    occupied: g.occupied ?? 0, vacant: g.vacant ?? 0,
    reserved: g.reserved ?? 0, unallocated: g.unallocated ?? 0,
    excessSeats: g.excessSeats ?? 0, excessIncumbents: g.excessIncumbents ?? 0,
  })),
  diagnostics,
})

const wfForecast = (
  projections: Array<{ employeeId: number; postId: number; expectedDate: string; source: string; status: string; evidence: string | null }> = [],
  diagnostics: string[] = [],
) => ({ from: '2026-10-04', to: '2027-01-02', projections, diagnostics })

describe('Post Management Dashboard — workforce planning section', () => {
  it('renders group codes and counts from workforce position API', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition([
        { groupCode: 'GRADE-A', sanctioned: 8, allocated: 6, occupied: 5, vacant: 2, reserved: 1, unallocated: 0 },
      ]),
      'GET /v1/workforce-planning/forecast': wfForecast(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText('GRADE-A')).toBeInTheDocument()
    expect(screen.getByText('Sanctioned 8')).toBeInTheDocument()
    expect(screen.getByText('Occupied 5')).toBeInTheDocument()
    expect(screen.getByText('Vacant 2')).toBeInTheDocument()
  })

  it('shows excess badge when excessSeats > 0', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition([
        { groupCode: 'OVERSTAFFED', sanctioned: 3, occupied: 5, excessSeats: 2, excessIncumbents: 2 },
      ]),
      'GET /v1/workforce-planning/forecast': wfForecast(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText(/Excess seats 2/)).toBeInTheDocument()
  })

  it('renders diagnostic messages from workforce position API', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition([], ['WARN: Group G3 has no effective assignment']),
      'GET /v1/workforce-planning/forecast': wfForecast(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText(/WARN: Group G3/)).toBeInTheDocument()
  })

  it('shows workforce error state when position API fails', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': apiError(503, 'Service unavailable'),
      'GET /v1/workforce-planning/forecast': wfForecast(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText(/Workforce planning data is unavailable/i)).toBeInTheDocument()
  })

  it('renders 90-day forecast projections', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': wfForecast([
        { employeeId: 1, postId: 10, expectedDate: '2026-11-30', source: 'SUPERANNUATION', status: 'FORECAST', evidence: 'RO-1' },
      ]),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText(/2026-11-30/)).toBeInTheDocument()
    expect(screen.getByText(/SUPERANNUATION/)).toBeInTheDocument()
    expect(screen.getByText(/RO-1/)).toBeInTheDocument()
  })

  it('shows forecast error state when forecast API fails', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': apiError(503, 'Forecast unavailable'),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText(/Forecast data is unavailable/i)).toBeInTheDocument()
  })

  it('business date input refetches workforce position with date param', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition([{ groupCode: 'G1', sanctioned: 3 }]),
      'GET /v1/workforce-planning/forecast': wfForecast(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByText('G1')).toBeInTheDocument()

    const dateInput = screen.getByLabelText('Workforce business date')
    fireEvent.change(dateInput, { target: { value: '2026-09-01' } })

    await waitFor(() =>
      expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
        '/v1/workforce-planning/position',
        expect.objectContaining({ params: expect.objectContaining({ businessDate: '2026-09-01' }) }),
      ),
    )
  })
})

describe('Post Management Dashboard — exception panel permission gating', () => {
  it('exception panel hidden when user has no workforce exception permissions', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': wfForecast(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(screen.queryByText(/Planning exceptions/i)).not.toBeInTheDocument()
  })

  it('exception panel submit form shown with WORKFORCE_PLANNING_EXCEPTION_SUBMIT', async () => {
    permissions = ['POST_MASTER_VIEW', 'WORKFORCE_PLANNING_EXCEPTION_SUBMIT']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': wfForecast(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    expect(await screen.findByLabelText('Finding reference')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Create' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Review remarks')).not.toBeInTheDocument()
  })

  it('exception panel approval controls shown with WORKFORCE_PLANNING_EXCEPTION_APPROVE', async () => {
    permissions = ['POST_MASTER_VIEW', 'WORKFORCE_PLANNING_EXCEPTION_APPROVE']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': wfForecast(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    // canApprove=true but canSubmit=false → the panel renders with only approval controls visible after exception is selected
    // Initially there's no exception in draft → panel still renders the "Planning exceptions" heading
    expect(await screen.findByText(/Planning exceptions/i)).toBeInTheDocument()
  })
})

// ─────────────────────────────────────────────────────────────────────────────
// Release 14: Integrated Establishment Analytics panel
// ─────────────────────────────────────────────────────────────────────────────

const analytics = (over: Partial<EstablishmentAnalyticsResponse> = {}): EstablishmentAnalyticsResponse => ({
  businessDate: '2026-10-04',
  calculatedAt: '2026-10-04T06:00:00Z',
  stock: { sanctioned: 50, allocated: 48, occupied: 35, vacant: 12, reserved: 1, unavailable: 2, unallocated: 2, excessSeats: 0, excessIncumbents: 0 },
  recruitment: { openRequisitions: 3, awaitingAppointment: 2, appointedPendingJoining: 1, joined: 10 },
  promotions: { pendingApproval: 2, approvedPendingExecution: 1, executed: 5, failed: 0, expired: 1 },
  separations: { pendingApproval: 1, approved: 0, effective: 2 },
  diagnostics: [],
  ...over,
} as EstablishmentAnalyticsResponse)

describe('Post Management Dashboard — integrated establishment analytics panel', () => {
  it('renders stock, recruitment, promotions and separations for POST_MASTER_VIEW', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': wfForecast(),
      'GET /v1/establishment/analytics': analytics(),
    })
    renderWithProviders(<PostManagementDashboardPage />)

    expect(await screen.findByText(/Integrated Establishment Analytics/i)).toBeInTheDocument()
    expect(await screen.findByText('Stock')).toBeInTheDocument()
    expect(await screen.findByText('Recruitment')).toBeInTheDocument()
    expect(await screen.findByText('Promotions')).toBeInTheDocument()
    expect(await screen.findByText('Separations')).toBeInTheDocument()
  })

  it('shows analytics business date', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': wfForecast(),
      'GET /v1/establishment/analytics': analytics({ businessDate: '2026-10-04' }),
    })
    renderWithProviders(<PostManagementDashboardPage />)

    expect(await screen.findByText(/as of 2026-10-04/i)).toBeInTheDocument()
  })

  it('shows diagnostics section when anomalies exist', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': wfForecast(),
      'GET /v1/establishment/analytics': analytics({
        diagnostics: [{ code: 'OCCUPIED_WITHOUT_INCUMBENCY', postId: 42, detail: 'Post 42 is OCCUPIED but has no active incumbency row' }],
      }),
    })
    renderWithProviders(<PostManagementDashboardPage />)

    expect(await screen.findByText(/Diagnostics \(1\)/i)).toBeInTheDocument()
    expect(await screen.findByText(/OCCUPIED_WITHOUT_INCUMBENCY/)).toBeInTheDocument()
  })

  it('shows error state when analytics API fails', async () => {
    permissions = ['POST_MASTER_VIEW']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/posts': emptyPage(),
      'GET /v1/workforce-planning/position': wfPosition(),
      'GET /v1/workforce-planning/forecast': wfForecast(),
      'GET /v1/establishment/analytics': apiError(403, 'Forbidden'),
    })
    renderWithProviders(<PostManagementDashboardPage />)

    expect(await screen.findByText(/Establishment analytics unavailable/i)).toBeInTheDocument()
  })

  it('analytics panel not rendered when user lacks POST_MASTER_VIEW', async () => {
    permissions = ['POST_REQUEST_APPROVE']
    mockApi({
      'GET /v1/post-management/dashboard': dashboard(),
      'GET /v1/recon-requests': emptyPage(),
    })
    renderWithProviders(<PostManagementDashboardPage />)
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())

    expect(screen.queryByText(/Integrated Establishment Analytics/i)).not.toBeInTheDocument()
    expect(vi.mocked(apiClient.get)).not.toHaveBeenCalledWith(
      expect.stringContaining('establishment/analytics'), expect.anything(),
    )
  })
})
