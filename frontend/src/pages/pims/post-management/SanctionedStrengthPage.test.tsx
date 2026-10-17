import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { SanctionedStrengthPage } from './SanctionedStrengthPage'
import type {
  SanctionedStrengthGroupResponse,
  SanctionedStrengthRequestResponse,
} from '../../../types/api'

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

const emptyPage = <T,>(): { content: T[]; totalElements: number; totalPages: number } => ({
  content: [],
  totalElements: 0,
  totalPages: 0,
})

const groupsPage = () => ({
  content: [
    {
      id: 1,
      groupCode: 'SSG-001',
      title: 'HR Executive Group',
      cadre: 'EXECUTIVE',
      departmentId: null,
      departmentName: null,
      roId: null,
      roName: null,
      dpcId: null,
      dpcName: null,
      sanctionedNumber: 10,
      effectiveFrom: '2026-04-01',
      sourceReference: 'ORDER/001',
      remarks: null,
      status: 'ACTIVE',
      version: 1,
      gradeScales: [{ id: 5, scaleCode: 'E3', description: 'E3' }],
      allowedCombinations: [],
      createdAt: '2026-10-01T10:00:00Z',
      updatedAt: '2026-10-01T10:00:00Z',
    } as SanctionedStrengthGroupResponse,
  ],
  totalElements: 1,
  totalPages: 1,
})

const requestsPage = () => ({
  content: [
    {
      id: 1,
      requestNumber: 'SSRQ-2026-000001',
      requestType: 'CREATE_GROUP',
      targetGroupId: null,
      targetGroupCode: null,
      proposedGroupCode: 'SSG-001',
      proposedTitle: 'HR Executive Group',
      proposedCadre: 'EXECUTIVE',
      proposedDepartmentId: null,
      proposedRoId: null,
      proposedDpcId: null,
      proposedSanctionedNumber: 10,
      proposedEffectiveFrom: '2026-04-01',
      proposedSourceReference: 'ORDER/001',
      proposedRemarks: null,
      proposedGradeScaleIds: [5],
      status: 'SUBMITTED',
      submittedBy: 'hr_maker',
      submittedAt: '2026-10-01T10:00:00Z',
      reviewedBy: null,
      reviewedAt: null,
      reviewRemarks: null,
      version: 0,
      createdAt: '2026-10-01T10:00:00Z',
    } as SanctionedStrengthRequestResponse,
  ],
  totalElements: 1,
  totalPages: 1,
})

beforeEach(() => {
  permissions = ['POST_ESTABLISHMENT_VIEW']
  vi.mocked(apiClient.get).mockReset()
})

describe('SanctionedStrengthPage', () => {
  it('lets a checker approve with the current request version', async () => {
    permissions = ['POST_ESTABLISHMENT_VIEW', 'POST_ESTABLISHMENT_APPROVE']
    vi.mocked(apiClient.get).mockResolvedValueOnce({ data: emptyPage() }).mockResolvedValueOnce({ data: requestsPage() }).mockResolvedValue({ data: emptyPage() })
    vi.mocked(apiClient.post).mockReset().mockResolvedValue({ data: {} })
    const user = userEvent.setup()
    renderWithProviders(<SanctionedStrengthPage />)
    await user.click(await screen.findByText('Requests (1)'))
    await user.click(screen.getByRole('button', { name: 'Approve' }))
    await user.click(screen.getByRole('button', { name: 'Confirm approve' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/post-management/sanctioned-strength/requests/1/approve', { expectedVersion: 0, remarks: '' }))
  })
  it('does not offer group creation to a read-only viewer', async () => {
    vi.mocked(apiClient.get).mockResolvedValue({ data: emptyPage() })
    renderWithProviders(<SanctionedStrengthPage />)
    await screen.findByText('No sanctioned scale groups have been approved yet.')
    expect(screen.queryByText('New sanctioned group')).toBeNull()
  })
  it('uses client-relative paths without duplicating the API base prefix', async () => {
    vi.mocked(apiClient.get).mockResolvedValue({ data: emptyPage() })
    renderWithProviders(<SanctionedStrengthPage />)
    await waitFor(() => {
      expect(apiClient.get).toHaveBeenCalledWith('/v1/post-management/sanctioned-strength/groups?size=1000')
      expect(apiClient.get).toHaveBeenCalledWith('/v1/post-management/sanctioned-strength/requests?size=1000')
    })
  })

  it('shows empty state when no groups exist', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<SanctionedStrengthPage />)

    await waitFor(() =>
      expect(screen.getByText(/No sanctioned scale groups have been approved yet/)).toBeTruthy(),
    )
  })

  it('shows group code and title in table', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: groupsPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<SanctionedStrengthPage />)

    await waitFor(() => expect(screen.getByText('SSG-001')).toBeTruthy())
    expect(screen.getByText('HR Executive Group')).toBeTruthy()
    expect(screen.getByText('10')).toBeTruthy()
  })

  it('shows grade scale badges for a group', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: groupsPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<SanctionedStrengthPage />)

    await waitFor(() => expect(screen.getByText('E3')).toBeTruthy())
  })

  it('explains separate post assignment', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: groupsPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<SanctionedStrengthPage />)

    await waitFor(() =>
      expect(screen.getByText(/Individual posts are assigned to approved groups separately/)).toBeTruthy(),
    )
  })

  it('shows RETURNED badge for returned requests', async () => {
    const user = userEvent.setup()
    const returnedPage = () => ({
      content: [
        {
          ...requestsPage().content[0],
          status: 'RETURNED' as const,
          reviewRemarks: 'Needs correction',
        } as SanctionedStrengthRequestResponse,
      ],
      totalElements: 1,
      totalPages: 1,
    })
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: returnedPage() })

    renderWithProviders(<SanctionedStrengthPage />)
    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))

    await waitFor(() => expect(screen.getByText('RETURNED')).toBeTruthy())
    expect(screen.getByText('Needs correction')).toBeTruthy()
  })

  it('shows resubmit button for RETURNED request when user has SUBMIT permission', async () => {
    permissions = ['POST_ESTABLISHMENT_VIEW', 'POST_ESTABLISHMENT_SUBMIT']
    const user = userEvent.setup()
    const returnedPage = () => ({
      content: [
        {
          ...requestsPage().content[0],
          status: 'RETURNED' as const,
          reviewRemarks: 'Needs correction',
        } as SanctionedStrengthRequestResponse,
      ],
      totalElements: 1,
      totalPages: 1,
    })
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: returnedPage() })
    vi.mocked(apiClient.post).mockResolvedValueOnce({ data: {} })
    vi.mocked(apiClient.get).mockResolvedValue({ data: emptyPage() })

    renderWithProviders(<SanctionedStrengthPage />)
    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))

    await waitFor(() => screen.getByText('Resubmit'))
    await user.click(screen.getByText('Resubmit'))
    await waitFor(() =>
      expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith(
        expect.stringContaining('/resubmit'),
      ),
    )
  })

  it('shows requests in requests tab', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: requestsPage() })

    renderWithProviders(<SanctionedStrengthPage />)

    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))

    await waitFor(() => expect(screen.getByText('SSRQ-2026-000001')).toBeTruthy())
    expect(screen.getByText('hr_maker')).toBeTruthy()
  })
})
