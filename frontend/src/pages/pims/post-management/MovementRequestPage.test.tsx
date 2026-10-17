import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { lookupEmployee, lookupPost, pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { MovementRequestResponse } from '../../../types/api'
import { MovementRequestPage } from './MovementRequestPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = []
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: permissions.length ? { officialEmail: 'hr.pers@jci.example', permissions } : null,
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

const movement = (over: Partial<MovementRequestResponse> = {}): MovementRequestResponse => ({
  id: 1, requestNumber: 'CR-MVT-2026-000001', movementType: 'TRANSFER', status: 'DRAFT',
  employeeId: 8, employeeCode: '2801', employeeName: 'SAUMYADEEP GHOSH',
  sourcePostId: 5, sourcePostCode: 'PC-5', sourcePostTitle: 'Officer (HR)', sourceBusinessPostCode: 'HO-HR-E2-001',
  destinationPostId: 20, destinationPostCode: 'PC-20', destinationPostTitle: 'Manager (IT)', destinationBusinessPostCode: 'HO-IT-E3-004',
  effectiveDate: null, orderReference: null, orderDate: null, reason: null, remarks: null,
  submittedBy: null, submittedAt: null, reviewedBy: null, reviewedAt: null, reviewRemarks: null,
  version: 0, createdAt: '2026-09-25T09:00:00Z', updatedAt: '2026-09-25T09:00:00Z',
  ...over,
})

const sourcePost = lookupPost({ id: 5, businessPostCode: 'HO-HR-E2-001', title: 'Officer (HR)', departmentName: 'HR', designationTitle: 'E2', vacancyStatus: 'OCCUPIED' })
const destinationPost = lookupPost({ id: 20 })

/** Lookup routes: source suggestion + selector, both destination purposes, and the employee lookup. */
function mockRoutes(requests: MovementRequestResponse[] = []) {
  mockApi({
    'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee({ currentPost: { postId: 5, businessPostCode: 'HO-HR-E2-001', title: 'Officer (HR)' } })]),
    'GET /v1/post-management/lookups/posts': (cfg?: { params?: Record<string, unknown> }) =>
      cfg?.params?.purpose === 'MOVEMENT_SOURCE' ? pageOf([sourcePost]) : pageOf([destinationPost]),
    'GET /v1/movement-requests': pageOf(requests),
    'POST /v1/movement-requests': movement(),
  })
}

const postCalls = () => vi.mocked(apiClient.post).mock.calls

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['POST_MOVEMENT_SUBMIT', 'POST_MOVEMENT_VIEW']
})

describe('Movement Requests — readable identities', () => {
  it('lists employees as "CODE — NAME" and posts as "Title — business code", with IST timestamps and no internal ids', async () => {
    mockRoutes([movement()])
    renderWithProviders(<MovementRequestPage />)

    expect(await screen.findByText('2801 — SAUMYADEEP GHOSH')).toBeInTheDocument()
    expect(screen.getByText('From: Officer (HR) — HO-HR-E2-001')).toBeInTheDocument()
    expect(screen.getByText('To: Manager (IT) — HO-IT-E3-004')).toBeInTheDocument()
    expect(screen.getByText('CR-MVT-2026-000001')).toBeInTheDocument()
    // 2026-09-25T09:00:00Z is 14:30 IST
    expect(screen.getByText(/14:30/)).toBeInTheDocument()
    expect(screen.queryByText(/Employee ID|Post ID/i)).not.toBeInTheDocument()
  })
})

describe('Movement Requests — creating a draft with business selectors', () => {
  async function openCreateForm() {
    const user = userEvent.setup()
    renderWithProviders(<MovementRequestPage />)
    await user.click(await screen.findByRole('button', { name: 'New Request' }))
    return user
  }

  it('offers searchable selectors instead of numeric Employee ID / Post ID inputs', async () => {
    mockRoutes()
    await openCreateForm()

    expect(screen.getByRole('combobox', { name: /employee/i })).toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: /destination post/i })).toBeInTheDocument()
    expect(screen.queryByPlaceholderText(/Employee ID|Post ID/i)).not.toBeInTheDocument()
    expect(screen.queryByText(/Employee ID|Post ID/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
  })

  it('cannot create a draft from a typed number: the button stays disabled until real selections are made', async () => {
    mockRoutes()
    const user = await openCreateForm()

    expect(screen.getByRole('button', { name: 'Create Draft' })).toBeDisabled()
    await user.type(screen.getByRole('combobox', { name: /employee/i }), '8')
    await user.type(screen.getByRole('combobox', { name: /destination post/i }), '20')

    expect(screen.getByRole('button', { name: 'Create Draft' })).toBeDisabled()
    expect(postCalls()).toHaveLength(0)
  })

  it('a transfer submits the internal ids resolved from the selected employee, source and destination seats', async () => {
    mockRoutes()
    const user = await openCreateForm()

    await user.selectOptions(screen.getByLabelText('Movement Type'), 'TRANSFER')
    await user.type(screen.getByRole('combobox', { name: /employee/i }), '2801')
    await user.click(await screen.findByRole('option', { name: /2801 — SAUMYADEEP GHOSH/ }))
    // the employee's own substantive seat is suggested as the source
    expect(await screen.findByRole('group', { name: /source post/i })).toHaveTextContent('Officer (HR) — HO-HR-E2-001 — HR / E2 — OCCUPIED')
    expect(screen.getByText(/Current post: Officer \(HR\) — HO-HR-E2-001/)).toBeInTheDocument()

    await user.click(screen.getByRole('combobox', { name: /destination post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))
    await user.click(screen.getByRole('button', { name: 'Create Draft' }))

    await waitFor(() => expect(postCalls()).toHaveLength(1))
    expect(postCalls()[0][0]).toBe('/v1/movement-requests?movementType=TRANSFER&employeeId=8&sourcePostId=5&destinationPostId=20')
  })

  it('a joining needs only an employee and a vacant destination, and asks the server for vacant seats', async () => {
    mockRoutes()
    const user = await openCreateForm()

    expect(screen.queryByRole('combobox', { name: /source post/i })).not.toBeInTheDocument()
    await user.type(screen.getByRole('combobox', { name: /employee/i }), '2801')
    await user.click(await screen.findByRole('option', { name: /2801/ }))
    await user.click(screen.getByRole('combobox', { name: /destination post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))

    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      '/v1/post-management/lookups/posts',
      expect.objectContaining({ params: expect.objectContaining({ purpose: 'MOVEMENT_DESTINATION_SUBSTANTIVE' }) }),
    )
    await user.click(screen.getByRole('button', { name: 'Create Draft' }))
    await waitFor(() => expect(postCalls()).toHaveLength(1))
    expect(postCalls()[0][0]).toBe('/v1/movement-requests?movementType=JOINING_POSTING&employeeId=8&destinationPostId=20')
  })

  it.each(['ACTING', 'ADDITIONAL_CHARGE', 'LOOK_AFTER'])(
    '%s may target an occupied or vacant seat: the destination lookup uses the non-substantive purpose and needs no source',
    async (type) => {
      mockRoutes()
      const user = await openCreateForm()

      await user.selectOptions(screen.getByLabelText('Movement Type'), type)
      await user.click(screen.getByRole('combobox', { name: /destination post/i }))
      await screen.findByRole('option', { name: /Manager \(IT\)/ })

      expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
        '/v1/post-management/lookups/posts',
        expect.objectContaining({ params: expect.objectContaining({ purpose: 'MOVEMENT_DESTINATION_NON_SUBSTANTIVE' }) }),
      )
      expect(screen.queryByRole('combobox', { name: /source post/i })).not.toBeInTheDocument()
    },
  )

  it('a release needs a source seat but no destination', async () => {
    mockRoutes()
    const user = await openCreateForm()

    await user.selectOptions(screen.getByLabelText('Movement Type'), 'RELEASE')

    expect(screen.getByRole('combobox', { name: /source post/i })).toBeInTheDocument()
    expect(screen.queryByRole('combobox', { name: /destination post/i })).not.toBeInTheDocument()
  })

  it('changing the movement type discards a destination that may no longer be eligible', async () => {
    mockRoutes()
    const user = await openCreateForm()

    await user.click(screen.getByRole('combobox', { name: /destination post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))
    expect(screen.getByRole('group', { name: /destination post/i })).toBeInTheDocument()

    await user.selectOptions(screen.getByLabelText('Movement Type'), 'ACTING')

    expect(screen.queryByRole('group', { name: /destination post/i })).not.toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: /destination post/i })).toBeInTheDocument()
  })
})

describe('Movement Requests — submitting a stored draft', () => {
  it('re-sends the ids already resolved on the draft, never typed ones', async () => {
    mockRoutes([movement()])
    const user = userEvent.setup()
    renderWithProviders(<MovementRequestPage />)

    await user.click(await screen.findByRole('button', { name: 'Submit' }))
    expect(screen.getByText(/Transfer · 2801 — SAUMYADEEP GHOSH/)).toBeInTheDocument()
    await user.type(screen.getByLabelText('Effective Date'), '2026-10-01')
    await user.type(screen.getByLabelText('Order Reference'), 'ORD/2026/77')
    await user.type(screen.getByLabelText('Order Date'), '2026-09-28')
    await user.click(screen.getByRole('button', { name: 'Submit for Approval' }))

    await waitFor(() => expect(postCalls()).toHaveLength(1))
    expect(postCalls()[0][0]).toBe('/v1/movement-requests/1/submit')
    expect(postCalls()[0][1]).toEqual(expect.objectContaining({ employeeId: 8, sourcePostId: 5, destinationPostId: 20 }))
  })
})
