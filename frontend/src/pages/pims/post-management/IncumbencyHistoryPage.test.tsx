import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { apiError, mockApi } from '../../../test/mockApi'
import { lookupEmployee, lookupPost, pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { IncumbencyHistoryResponse } from '../../../types/api'
import { IncumbencyHistoryPage } from './IncumbencyHistoryPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({ me: { officialEmail: 'auditor@jci.example', permissions: ['POST_MOVEMENT_VIEW'] } }),
}))

const incumbency = (over: Partial<IncumbencyHistoryResponse> = {}): IncumbencyHistoryResponse => ({
  id: 1, postId: 20, postCode: 'PC-20', businessPostCode: 'HO-IT-E3-004', postTitle: 'Manager (IT)',
  employeeId: 8, employeeCode: '2801', employeeName: 'SAUMYADEEP GHOSH', assignmentType: 'SUBSTANTIVE',
  startDate: '2024-01-01', endDate: null, orderReference: 'ORD/2024/01', movementRequestId: 77,
  movementRequestNumber: 'CR-MVT-2026-000184', active: true, createdAt: '2026-09-25T09:00:00Z',
  ...over,
})

beforeEach(() => {
  vi.clearAllMocks()
})

describe('Posting History — search by business selectors', () => {
  it('asks the user to pick a post; there is no Post ID / Employee ID box', () => {
    mockApi({})
    renderWithProviders(<IncumbencyHistoryPage />)

    expect(screen.getByText('Select a post to view the posting history.')).toBeInTheDocument()
    expect(screen.queryByText(/Post ID|Employee ID/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
  })

  it('loads a post’s history by the id of the seat the user picked, and shows business identities only', async () => {
    mockApi({
      'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]),
      'GET /v1/post-incumbency/by-post/20': [incumbency()],
    })
    const user = userEvent.setup()
    renderWithProviders(<IncumbencyHistoryPage />)

    await user.click(screen.getByRole('combobox', { name: /^post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))

    expect(await screen.findByText('Manager (IT) — HO-IT-E3-004', { selector: 'p' })).toBeInTheDocument()
    expect(screen.getByText('2801 — SAUMYADEEP GHOSH')).toBeInTheDocument()
    expect(screen.getByText('Movement request: CR-MVT-2026-000184')).toBeInTheDocument()
    expect(screen.queryByText(/#77/)).not.toBeInTheDocument()
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/post-incumbency/by-post/20')
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      '/v1/post-management/lookups/posts',
      expect.objectContaining({ params: expect.objectContaining({ purpose: 'HISTORY_POSTING' }) }),
    )
  })

  it('switches to an employee search using employee code and name', async () => {
    mockApi({
      'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee()]),
      'GET /v1/post-incumbency/by-employee/8': [incumbency()],
    })
    const user = userEvent.setup()
    renderWithProviders(<IncumbencyHistoryPage />)

    await user.click(screen.getByRole('button', { name: 'Employee' }))
    expect(screen.getByText('Select an employee to view the posting history.')).toBeInTheDocument()
    await user.type(screen.getByRole('combobox', { name: /employee/i }), '2801')
    await user.click(await screen.findByRole('option', { name: /2801 — SAUMYADEEP GHOSH/ }))

    expect(await screen.findByText('Movement request: CR-MVT-2026-000184')).toBeInTheDocument()
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/post-incumbency/by-employee/8')
  })

  it('shows a friendly empty state when the selected post has no history (404)', async () => {
    mockApi({
      'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]),
      'GET /v1/post-incumbency/by-post/20': apiError(404, 'Not found'),
    })
    const user = userEvent.setup()
    renderWithProviders(<IncumbencyHistoryPage />)

    await user.click(screen.getByRole('combobox', { name: /^post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))

    expect(await screen.findByText('No incumbency records found for this post.')).toBeInTheDocument()
  })

  it('offers a retry when loading the history fails', async () => {
    mockApi({
      'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]),
      'GET /v1/post-incumbency/by-post/20': apiError(500, 'boom'),
    })
    const user = userEvent.setup()
    renderWithProviders(<IncumbencyHistoryPage />)

    await user.click(screen.getByRole('combobox', { name: /^post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))

    expect(await screen.findByText('Failed to load incumbency history.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument()
  })
})
