import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { PostIncumbencyResponse, PostMasterResponse } from '../../../types/api'
import { PostRegisterPage } from './PostRegisterPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { officialEmail: 'auditor@jci.example', permissions: ['POST_MASTER_VIEW'] } }),
}))

const post = (over: Partial<PostMasterResponse> = {}): PostMasterResponse =>
  ({
    id: 20, postCode: 'PC-20', postNumber: '1000000004', businessPostCode: 'HO-IT-E3-004', legacyPostCode: 'LEG-IT-4',
    title: 'Manager (IT)', departmentName: 'IT', designationTitle: 'E3', roName: null, dpcName: null,
    vacancyStatus: 'FROZEN', isBudgeted: true, active: true, activeReconciliationRequestId: 99,
    createdAt: '2026-09-25T09:00:00Z', updatedAt: '2026-09-25T09:00:00Z',
    ...over,
  }) as PostMasterResponse

const incumbency: PostIncumbencyResponse = {
  id: 1, postId: 20, postCode: 'PC-20', employeeId: 8, employeeCode: '2801', employeeName: 'SAUMYADEEP GHOSH',
  postTitle: 'Manager (IT)', businessPostCode: 'HO-IT-E3-004', assignmentType: 'SUBSTANTIVE',
  startDate: '2024-01-01', endDate: null, orderReference: null, active: true,
  createdAt: '2026-09-25T09:00:00Z', updatedAt: '2026-09-25T09:00:00Z',
}

beforeEach(() => {
  vi.clearAllMocks()
  mockApi({
    'GET /v1/posts/20/incumbency-history': [incumbency],
    'GET /v1/posts': pageOf([post()]),
  })
})

describe('Post Register — business references', () => {
  it('leads with the post title, then business code and post number', async () => {
    renderWithProviders(<PostRegisterPage />)

    await screen.findByText('Manager (IT)')
    const headers = screen.getAllByRole('columnheader').map((h) => h.textContent)
    expect(headers.slice(1, 4)).toEqual(['Post Title', 'Business Code', 'Post Number'])
  })

  it('opens the post named by a ?post=<business code> deep link - never by internal id - and shows the incumbent as "CODE — NAME"', async () => {
    renderWithProviders(<PostRegisterPage />, '/?post=HO-IT-E3-004')

    expect(await screen.findByText('2801 — SAUMYADEEP GHOSH')).toBeInTheDocument()
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      '/v1/posts',
      expect.objectContaining({ params: expect.objectContaining({ search: 'HO-IT-E3-004' }) }),
    )
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/posts/20/incumbency-history')
  })

  it('ignores a legacy ?postId= link instead of interpreting an internal id', async () => {
    renderWithProviders(<PostRegisterPage />, '/?postId=20')

    await screen.findByText('Manager (IT)')
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalled())
    expect(vi.mocked(apiClient.get)).not.toHaveBeenCalledWith('/v1/posts/20/incumbency-history')
  })

  it('never renders a numeric reconciliation request id, even when the API supplies one', async () => {
    renderWithProviders(<PostRegisterPage />, '/?post=HO-IT-E3-004')

    await screen.findByText(/FROZEN — Under Audit Review/)
    expect(screen.queryByText(/reconciliation request ID/i)).not.toBeInTheDocument()
    expect(screen.queryByText('99')).not.toBeInTheDocument()
  })

  it('advertises search by incumbent, department and designation', () => {
    renderWithProviders(<PostRegisterPage />)

    expect(screen.getByRole('textbox', { name: 'Search posts' })).toHaveAttribute('placeholder', expect.stringMatching(/incumbent/))
  })
})
