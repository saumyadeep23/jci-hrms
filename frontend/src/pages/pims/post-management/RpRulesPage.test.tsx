import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { RpRulesPage } from './RpRulesPage'
import type {
  RpRuleSetResponse,
  RpRuleSetRequestResponse,
  RpPromotionPathPreviewResponse,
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

const ruleSetPage = () => ({
  content: [
    {
      id: 1,
      ruleSetCode: 'RPRQ-2026-000001',
      title: 'E0 to E1 EXECUTIVE promotion',
      cadre: 'EXECUTIVE',
      departmentId: null,
      departmentName: null,
      roId: null,
      roName: null,
      dpcId: null,
      dpcName: null,
      feederGroupId: 1,
      feederGroupCode: 'SSG-E0',
      feederGroupTitle: 'E0 Group',
      targetGroupId: 2,
      targetGroupCode: 'SSG-E1',
      targetGroupTitle: 'E1 Group',
      promotionMode: 'CROSS_GROUP',
      effectiveFrom: '2026-04-01',
      effectiveTo: null,
      sourceReference: 'ORDER/RP/001',
      remarks: null,
      status: 'ACTIVE',
      version: 1,
      predecessorId: null,
      feederScales: [{ id: 10, scaleCode: 'E0', hierarchyLevel: 1 }],
      targetScales: [{ id: 11, scaleCode: 'E1', hierarchyLevel: 2 }],
      createdAt: '2026-10-01T10:00:00Z',
      updatedAt: '2026-10-01T10:00:00Z',
    } as RpRuleSetResponse,
  ],
  totalElements: 1,
  totalPages: 1,
})

const requestsPage = () => ({
  content: [
    {
      id: 1,
      requestNumber: 'RPRQ-2026-000001',
      requestType: 'CREATE_RULE',
      targetRuleSetId: null,
      targetRuleSetCode: null,
      proposedRuleSetCode: 'RP-E0-E1-001',
      proposedTitle: 'E0 to E1 EXECUTIVE promotion',
      proposedCadre: 'EXECUTIVE',
      proposedFeederGroupId: 1,
      proposedFeederGroupCode: 'SSG-E0',
      proposedTargetGroupId: 2,
      proposedTargetGroupCode: 'SSG-E1',
      proposedPromotionMode: 'CROSS_GROUP',
      proposedEffectiveFrom: '2026-04-01',
      proposedEffectiveTo: null,
      proposedSourceReference: 'ORDER/RP/001',
      proposedRemarks: null,
      status: 'SUBMITTED',
      submittedBy: 'hr_maker',
      submittedAt: '2026-10-01T10:00:00Z',
      reviewedBy: null,
      reviewedAt: null,
      reviewRemarks: null,
      version: 0,
      proposedFeederScales: [],
      proposedTargetScales: [],
      createdAt: '2026-10-01T10:00:00Z',
      updatedAt: '2026-10-01T10:00:00Z',
    } as RpRuleSetRequestResponse,
  ],
  totalElements: 1,
  totalPages: 1,
})

beforeEach(() => {
  permissions = ['POST_RP_VIEW']
  vi.mocked(apiClient.get).mockReset()
  vi.mocked(apiClient.post).mockReset()
})

describe('RpRulesPage', () => {
  it('shows empty-register state when no rules exist', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() =>
      expect(screen.getByText(/No approved R&P promotion rules yet/)).toBeTruthy(),
    )
  })

  it('renders rule code and title in rule register table', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: ruleSetPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => expect(screen.getByText('RPRQ-2026-000001')).toBeTruthy())
    expect(screen.getByText('E0 to E1 EXECUTIVE promotion')).toBeTruthy()
  })

  it('shows feeder and target scale badges', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: ruleSetPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => expect(screen.getByText('E0')).toBeTruthy())
    expect(screen.getByText('E1')).toBeTruthy()
  })

  it('shows one-step rule notice in header', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() =>
      expect(screen.getByText(/E0 may only be promoted to E1/)).toBeTruthy(),
    )
  })

  it('shows configuration-only notice', async () => {
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() =>
      expect(screen.getByText(/eligibility screening and selection are not yet automated/i)).toBeTruthy(),
    )
  })

  it('switches to requests tab and shows request number', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: requestsPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))

    await waitFor(() => expect(screen.getByText('RPRQ-2026-000001')).toBeTruthy())
    expect(screen.getByText('hr_maker')).toBeTruthy()
  })

  it('shows checker buttons (approve/reject/return) for SUBMITTED request with POST_RP_APPROVE', async () => {
    permissions = ['POST_RP_VIEW', 'POST_RP_APPROVE']
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: requestsPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))

    await waitFor(() => expect(screen.getByText('Approve')).toBeTruthy())
    expect(screen.getByText('Reject')).toBeTruthy()
    expect(screen.getByText('Return')).toBeTruthy()
  })

  it('does not show checker buttons when user has only POST_RP_VIEW', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: requestsPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))

    await waitFor(() => expect(screen.queryByText('Approve')).toBeNull())
  })

  it('shows inline remarks dialog when checker clicks Approve', async () => {
    permissions = ['POST_RP_VIEW', 'POST_RP_APPROVE']
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: requestsPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))
    await waitFor(() => screen.getByText('Approve'))
    await user.click(screen.getByText('Approve'))

    await waitFor(() =>
      expect(screen.getByText(/Confirm approve/i)).toBeTruthy(),
    )
  })

  it('calls approve endpoint on Confirm approve', async () => {
    permissions = ['POST_RP_VIEW', 'POST_RP_APPROVE']
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValue({ data: emptyPage() })
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: requestsPage() })
    vi.mocked(apiClient.post).mockResolvedValueOnce({ data: {} })
    vi.mocked(apiClient.get).mockResolvedValue({ data: emptyPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))
    await waitFor(() => screen.getByText('Approve'))
    await user.click(screen.getByText('Approve'))
    await waitFor(() => screen.getByText(/Confirm approve/i))
    await user.click(screen.getByText(/Confirm approve/i))

    await waitFor(() =>
      expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith(
        expect.stringContaining('/approve'),
        expect.any(Object),
      ),
    )
  })

  it('shows resubmit button for RETURNED request when user has POST_RP_SUBMIT', async () => {
    permissions = ['POST_RP_VIEW', 'POST_RP_SUBMIT']
    const user = userEvent.setup()
    const returnedPage = {
      content: [
        {
          ...requestsPage().content[0],
          status: 'RETURNED' as const,
          reviewRemarks: 'Missing source reference',
        } as RpRuleSetRequestResponse,
      ],
      totalElements: 1,
      totalPages: 1,
    }
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: returnedPage })
    vi.mocked(apiClient.post).mockResolvedValueOnce({ data: {} })
    vi.mocked(apiClient.get).mockResolvedValue({ data: emptyPage() })

    renderWithProviders(<RpRulesPage />)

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

  it('shows RETURNED badge and review remarks', async () => {
    const user = userEvent.setup()
    const returnedPage = {
      content: [
        {
          ...requestsPage().content[0],
          status: 'RETURNED' as const,
          reviewRemarks: 'Missing source reference',
        } as RpRuleSetRequestResponse,
      ],
      totalElements: 1,
      totalPages: 1,
    }
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: returnedPage })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText(/Requests \(1\)/))
    await user.click(screen.getByText(/Requests \(1\)/))

    await waitFor(() => expect(screen.getByText('RETURNED')).toBeTruthy())
    expect(screen.getByText('Missing source reference')).toBeTruthy()
  })

  it('navigates to preview tab and shows input fields', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.get)
      .mockResolvedValueOnce({ data: emptyPage() })
      .mockResolvedValueOnce({ data: emptyPage() })

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText('Promotion Preview'))
    await user.click(screen.getByText('Promotion Preview'))

    expect(screen.getByPlaceholderText('e.g. 1')).toBeTruthy()
    expect(screen.getByText('Check Path')).toBeTruthy()
  })

  it('calls preview endpoint and shows result', async () => {
    const user = userEvent.setup()

    const previewResult: RpPromotionPathPreviewResponse = {
      pathExists: true,
      ruleSetCode: 'RP-E0-E1-001',
      ruleSetTitle: 'E0 to E1 EXECUTIVE promotion',
      ruleEffectiveFrom: '2026-04-01',
      ruleEffectiveTo: null,
      promotionMode: 'CROSS_GROUP',
      targetScalePermitted: true,
      targetGroupSanctionedCount: 10,
      targetGroupSeatsActive: 7,
      targetGroupSeatsVacant: 3,
      rejectionReasons: [],
    }
    vi.mocked(apiClient.get).mockImplementation((url: string) => Promise.resolve({
      data: url.includes('/preview') ? previewResult : url.includes('/lookups/') ? [] : emptyPage(),
    }))

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText('Promotion Preview'))
    await user.click(screen.getByText('Promotion Preview'))

    const feederInput = screen.getByPlaceholderText('e.g. 1')
    const targetInput = screen.getByPlaceholderText('e.g. 2')
    await user.type(feederInput, '1')
    await user.type(targetInput, '2')
    await user.click(screen.getByText('Check Path'))

    await waitFor(() => expect(screen.getByText('Path Exists')).toBeTruthy())
    expect(screen.getByText('RP-E0-E1-001')).toBeTruthy()
    expect(screen.getByText(/10 sanctioned/)).toBeTruthy()
  })

  it('sends the selected department as an exact preview scope', async () => {
    const user = userEvent.setup()
    const previewResult: RpPromotionPathPreviewResponse = {
      pathExists: true, ruleSetCode: 'RP-DEPT-001', ruleSetTitle: 'Department rule',
      ruleEffectiveFrom: '2026-01-01', ruleEffectiveTo: null, promotionMode: 'CROSS_GROUP',
      targetScalePermitted: true, targetGroupSanctionedCount: 1,
      targetGroupSeatsActive: 0, targetGroupSeatsVacant: 1, rejectionReasons: [],
    }
    vi.mocked(apiClient.get).mockImplementation((url: string) => Promise.resolve({
      data: url.includes('/preview') ? previewResult
        : url.includes('/lookups/departments') ? [{ id: 12, label: 'Finance' }]
        : url.includes('/lookups/') ? [] : emptyPage(),
    }))

    renderWithProviders(<RpRulesPage />)
    await user.click(await screen.findByText('Promotion Preview'))
    await user.type(screen.getByPlaceholderText('e.g. 1'), '101')
    await user.type(screen.getByPlaceholderText('e.g. 2'), '102')
    await user.selectOptions(screen.getByLabelText('Department scope'), '12')
    await user.click(screen.getByText('Check Path'))

    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      expect.stringContaining('feederGroupId=101&targetGroupId=102&departmentId=12'),
    ))
  })

  it('shows No Approved Path when preview returns pathExists=false', async () => {
    const user = userEvent.setup()

    const noPathResult: RpPromotionPathPreviewResponse = {
      pathExists: false,
      ruleSetCode: null,
      ruleSetTitle: null,
      ruleEffectiveFrom: null,
      ruleEffectiveTo: null,
      promotionMode: null,
      targetScalePermitted: false,
      targetGroupSanctionedCount: 0,
      targetGroupSeatsActive: 0,
      targetGroupSeatsVacant: 0,
      rejectionReasons: ['No active R&P rule for this promotion path on the requested date.'],
    }
    vi.mocked(apiClient.get).mockImplementation((url: string) => Promise.resolve({
      data: url.includes('/preview') ? noPathResult : url.includes('/lookups/') ? [] : emptyPage(),
    }))

    renderWithProviders(<RpRulesPage />)

    await waitFor(() => screen.getByText('Promotion Preview'))
    await user.click(screen.getByText('Promotion Preview'))

    const feederInput = screen.getByPlaceholderText('e.g. 1')
    const targetInput = screen.getByPlaceholderText('e.g. 2')
    await user.type(feederInput, '1')
    await user.type(targetInput, '3')
    await user.click(screen.getByText('Check Path'))

    await waitFor(() => expect(screen.getByText('No Approved Path')).toBeTruthy())
    expect(screen.getByText(/No active R&P rule/)).toBeTruthy()
  })
})
