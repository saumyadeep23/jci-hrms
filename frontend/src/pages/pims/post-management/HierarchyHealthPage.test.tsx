import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { HierarchyHealthPage } from './HierarchyHealthPage'
import type { PostHierarchyDiagnosticsResponse, PostHierarchyPreviewResponse } from '../../../types/api'

vi.mock('../../../api/client', () => ({
  apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() },
}))

let permissions: string[] = []
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: permissions.length ? { officialEmail: 'hr@jci.gov', permissions } : null,
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

const cleanDiagnostics = (): PostHierarchyDiagnosticsResponse => ({
  scannedAt: '2026-10-01T10:00:00Z',
  totalActiveScanned: 42,
  issueCount: 0,
  issues: [],
})

const dirtyDiagnostics = (): PostHierarchyDiagnosticsResponse => ({
  scannedAt: '2026-10-01T10:00:00Z',
  totalActiveScanned: 42,
  issueCount: 2,
  issues: [
    {
      postId: 1,
      postCode: 'PC-001',
      title: 'Finance Manager',
      issueCode: 'CYCLE_DETECTED',
      detail: 'Post participates in a cycle.',
      relatedPostId: null,
      relatedPostTitle: null,
    },
    {
      postId: 5,
      postCode: 'PC-005',
      title: 'Asst Finance',
      issueCode: 'MISSING_OP_REPORTING',
      detail: 'Active post has no operational reporting parent.',
      relatedPostId: null,
      relatedPostTitle: null,
    },
  ],
})

const previewResponse = (): PostHierarchyPreviewResponse => ({
  requestId: 7,
  requestNumber: 'PCRQ-2026-000007',
  requestType: 'IDENTITY_CHANGE',
  requestStatus: 'PENDING_APPROVAL',
  subjectPostId: 5,
  subjectPostCode: 'PC-005',
  subjectPostTitle: 'Finance Director (proposed)',
  currentOpReportingPostId: 1,
  currentOpReportingPostTitle: 'Managing Director',
  currentAdminReportingPostId: null,
  currentAdminReportingPostTitle: null,
  currentAcceptingPostId: null,
  currentAcceptingPostTitle: null,
  proposedOpReportingPostId: 2,
  proposedOpReportingPostTitle: 'Deputy MD',
  proposedAdminReportingPostId: null,
  proposedAdminReportingPostTitle: null,
  proposedAcceptingPostId: null,
  proposedAcceptingPostTitle: null,
  hasActiveIncumbent: true,
  incumbentEmployeeCode: 'EMP-042',
  affectedDescendantCount: 1,
  affectedDescendants: [{ postId: 10, postCode: 'PC-010', title: 'Finance Officer' }],
  routingImpactWarnings: ['Operational reporting parent will change.'],
})

beforeEach(() => {
  permissions = ['POST_REQUEST_VIEW']
  vi.mocked(apiClient.get).mockReset()
})

describe('HierarchyHealthPage', () => {
  it('shows clean hierarchy message when no issues', async () => {
    vi.mocked(apiClient.get).mockResolvedValue({ data: cleanDiagnostics() })

    renderWithProviders(<HierarchyHealthPage />)

    await waitFor(() =>
      expect(screen.getByText(/All 42 active posts have a clean hierarchy/)).toBeTruthy(),
    )
  })

  it('shows issue count and issue table when issues exist', async () => {
    vi.mocked(apiClient.get).mockResolvedValue({ data: dirtyDiagnostics() })

    renderWithProviders(<HierarchyHealthPage />)

    await waitFor(() => expect(screen.getByText('CYCLE_DETECTED')).toBeTruthy())
    expect(screen.getByText('MISSING_OP_REPORTING')).toBeTruthy()
    expect(screen.getByText('PC-001')).toBeTruthy()
    expect(screen.getByText('Finance Manager')).toBeTruthy()
  })

  it('reports unresolved posting even when reporting links are intact', async () => {
    const data = cleanDiagnostics()
    data.issueCount = 1
    data.issues = [{ postId: 30, postCode: 'HO-01003-E3-0006', title: 'MGR-O/M-07',
      issueCode: 'CURRENT_POSTING_NOT_RESOLVED', detail: 'No office or DPC is assigned to this post.',
      relatedPostId: null, relatedPostTitle: null }]
    vi.mocked(apiClient.get).mockResolvedValue({ data })
    renderWithProviders(<HierarchyHealthPage />)
    expect(await screen.findByText('CURRENT_POSTING_NOT_RESOLVED')).toBeTruthy()
    expect(screen.getByText('No office or DPC is assigned to this post.')).toBeTruthy()
    expect(screen.queryByText(/have a clean hierarchy/)).toBeNull()
  })

  it('loads hierarchy impact preview on request id input', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: cleanDiagnostics() })
      .mockResolvedValueOnce({ data: previewResponse() })

    renderWithProviders(<HierarchyHealthPage />)

    await waitFor(() => screen.getByLabelText('Request ID for preview'))
    await user.type(screen.getByLabelText('Request ID for preview'), '7')
    await user.click(screen.getByRole('button', { name: /preview/i }))

    await waitFor(() => expect(screen.getByText('PCRQ-2026-000007')).toBeTruthy())
    expect(screen.getByText('EMP-042')).toBeTruthy()
    expect(screen.getByText(/Operational reporting parent will change/)).toBeTruthy()
  })

  it('shows immutability notice in preview panel', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: cleanDiagnostics() })
      .mockResolvedValueOnce({ data: previewResponse() })

    renderWithProviders(<HierarchyHealthPage />)

    await waitFor(() => screen.getByLabelText('Request ID for preview'))
    await user.type(screen.getByLabelText('Request ID for preview'), '7')
    await user.click(screen.getByRole('button', { name: /preview/i }))

    await waitFor(() => expect(screen.getByText(/immutable snapshot/i, { selector: 'strong' })).toBeTruthy())
  })

  it('shows affected descendants count', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: cleanDiagnostics() })
      .mockResolvedValueOnce({ data: previewResponse() })

    renderWithProviders(<HierarchyHealthPage />)

    await waitFor(() => screen.getByLabelText('Request ID for preview'))
    await user.type(screen.getByLabelText('Request ID for preview'), '7')
    await user.click(screen.getByRole('button', { name: /preview/i }))

    await waitFor(() => expect(screen.getByText(/1 direct operational reporting/)).toBeTruthy())
  })
})
