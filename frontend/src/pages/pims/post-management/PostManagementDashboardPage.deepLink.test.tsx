import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { mockApi } from '../../../test/mockApi'
import { pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { PostMasterResponse } from '../../../types/api'
import { PostManagementDashboardPage } from './PostManagementDashboardPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { officialEmail: 'auditor@jci.example', permissions: ['POST_MASTER_VIEW'] } }),
}))

const navigate = vi.fn()
vi.mock('react-router-dom', async (importOriginal) => ({
  ...(await importOriginal<typeof import('react-router-dom')>()),
  useNavigate: () => navigate,
}))

const result = {
  id: 20, postCode: 'PC-20', postNumber: '1000000004', businessPostCode: 'HO-IT-E3-004', legacyPostCode: 'LEG-IT-4',
  title: 'Manager (IT)', departmentName: 'IT', designationTitle: 'E3', vacancyStatus: 'VACANT',
} as PostMasterResponse

beforeEach(() => {
  vi.clearAllMocks()
  mockApi({
    'GET /v1/post-management/dashboard': { totalSanctioned: 1, occupied: 0, vacant: 1, frozen: 0, abolished: 0, pendingCreationRequests: 0, pendingReconApprovals: 0 },
    'GET /v1/posts': (cfg?: { params?: Record<string, unknown> }) => (cfg?.params?.search ? pageOf([result]) : pageOf([])),
  })
})

describe('Post Management Dashboard — deep links', () => {
  it('opens a search result in the Post Register by business code, not by internal id', async () => {
    const user = userEvent.setup()
    renderWithProviders(<PostManagementDashboardPage />)

    await user.type(screen.getByLabelText('Global post search'), 'manager{Enter}')
    await user.click(await screen.findByText('Manager (IT)'))

    expect(navigate).toHaveBeenCalledWith('/pims/post-management/register?post=HO-IT-E3-004')
  })

  it('lists results title-first', async () => {
    const user = userEvent.setup()
    renderWithProviders(<PostManagementDashboardPage />)

    await user.type(screen.getByLabelText('Global post search'), 'manager{Enter}')
    await screen.findByText('Manager (IT)')

    expect(screen.getAllByRole('columnheader').map((h) => h.textContent).slice(0, 3)).toEqual(['Post Title', 'Business Code', 'Post Number'])
  })
})
