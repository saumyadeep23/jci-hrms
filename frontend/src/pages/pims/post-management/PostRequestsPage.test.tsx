import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { lookupPost, pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { PostRequestsPage } from './PostRequestsPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = []
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: permissions.length ? { officialEmail: 'hr.pers@jci.example', permissions } : null,
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

function mockRoutes() {
  mockApi({
    'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]),
    'GET /v1/post-requests': pageOf([]),
    'GET /v1/post-management/lookups/departments': [{ id: 1, label: 'IT' }],
    'GET /v1/post-management/lookups/designations': [{ id: 2, label: 'E3' }],
    'GET /v1/post-management/lookups/grade-scales': [{ scaleCode: 'E3', label: 'E3 — E-3 (IDA)' }],
    'GET /v1/post-management/lookups/regional-offices': [{ id: 3, label: 'Kolkata' }],
    'GET /v1/post-management/lookups/dpcs': [{ id: 4, label: 'Siliguri DPC' }],
    'POST /v1/post-requests': { id: 1, requestNumber: 'TMP-POST-2026-000184' },
  })
}

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['POST_REQUEST_SUBMIT', 'POST_REQUEST_VIEW']
})

async function fillCommonFields(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByPlaceholderText(/Proposed post title/), 'Manager (IT) - revised')
  const selectFor = (placeholder: string) => screen.getByText(placeholder).closest('select') as HTMLSelectElement
  await user.selectOptions(await waitFor(() => selectFor('— Select Department —')), '1')
  await user.selectOptions(await waitFor(() => selectFor('— Select Designation —')), '2')
  await user.selectOptions(await waitFor(() => selectFor('— Select Grade —')), 'E3')
  await user.type(document.querySelector('input[type="date"]') as HTMLInputElement, '2026-10-01')
  await user.type(screen.getByPlaceholderText(/Justification/), 'Re-designation approved')
}

describe('Post Requests — master-data choices for HR_ADMIN_PERS (AG-01)', () => {
  it('loads departments, designations, grades, offices and DPCs from the Post Management lookups only', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<PostRequestsPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Request' }))

    expect(await screen.findByRole('option', { name: 'IT' })).toBeInTheDocument()
    expect(await screen.findByRole('option', { name: 'E3' })).toBeInTheDocument()
    expect(await screen.findByRole('option', { name: 'E3 — E-3 (IDA)' })).toBeInTheDocument()
    expect(await screen.findByRole('option', { name: 'Kolkata' })).toBeInTheDocument()
    expect(await screen.findByRole('option', { name: 'Siliguri DPC' })).toBeInTheDocument()
    const urls = vi.mocked(apiClient.get).mock.calls.map((c) => String(c[0]))
    expect(urls.filter((u) => u.startsWith('/v1/post-management/lookups/')).sort()).toEqual(
      expect.arrayContaining([
        '/v1/post-management/lookups/departments',
        '/v1/post-management/lookups/designations',
        '/v1/post-management/lookups/grade-scales',
        '/v1/post-management/lookups/regional-offices',
        '/v1/post-management/lookups/dpcs',
      ]),
    )
    // none of the HR_ADMIN-only master-data administration endpoints are touched
    expect(urls.some((u) => /^\/(departments|v1\/admin\/masters|v1\/master\/|v1\/masters\/)/.test(u))).toBe(false)
  })

  it('does not load any master data until the form is opened', async () => {
    mockRoutes()
    renderWithProviders(<PostRequestsPage />)

    await screen.findByRole('button', { name: '+ New Request' })

    const urls = vi.mocked(apiClient.get).mock.calls.map((c) => String(c[0]))
    expect(urls.some((u) => u.includes('/lookups/'))).toBe(false)
  })
})

describe('Post Requests — identity change target post', () => {
  it('shows no post selector for a new-post request', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<PostRequestsPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Request' }))

    expect(screen.queryByRole('combobox', { name: /target post/i })).not.toBeInTheDocument()
    expect(screen.queryByText(/Post ID/i)).not.toBeInTheDocument()
  })

  it('replaces the numeric Target Post ID with a searchable selector and blocks submission until a post is selected', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<PostRequestsPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Request' }))
    await user.selectOptions(screen.getByDisplayValue('New Post Creation'), 'IDENTITY_CHANGE')
    await fillCommonFields(user)

    expect(screen.queryByText(/Target Post ID/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
    await user.type(screen.getByRole('combobox', { name: /target post/i }), '20')
    expect(screen.getByRole('button', { name: 'Submit Request' })).toBeDisabled()
  })

  it('submits the internal id resolved from the selected seat, using the identity-change eligibility rule', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<PostRequestsPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Request' }))
    await user.selectOptions(screen.getByDisplayValue('New Post Creation'), 'IDENTITY_CHANGE')
    await fillCommonFields(user)
    await user.click(screen.getByRole('combobox', { name: /target post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))
    expect(screen.getByRole('group', { name: /target post/i })).toHaveTextContent('Manager (IT) — HO-IT-E3-004 — IT / E3 — VACANT')
    expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      '/v1/post-management/lookups/posts',
      expect.objectContaining({ params: expect.objectContaining({ purpose: 'IDENTITY_CHANGE' }) }),
    )

    await user.click(screen.getByRole('button', { name: 'Submit Request' }))

    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledTimes(1))
    const [url, body] = vi.mocked(apiClient.post).mock.calls[0]
    expect(url).toBe('/v1/post-requests')
    expect(body).toEqual(expect.objectContaining({ requestType: 'IDENTITY_CHANGE', targetPostId: 20 }))
  })

  it('switching back to a new-post request discards the selected target post', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<PostRequestsPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Request' }))
    await user.selectOptions(screen.getByDisplayValue('New Post Creation'), 'IDENTITY_CHANGE')
    await user.click(screen.getByRole('combobox', { name: /target post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))
    expect(screen.getByRole('group', { name: /target post/i })).toBeInTheDocument()

    await user.selectOptions(screen.getByDisplayValue('Identity Change'), 'CREATE_POST')
    await user.selectOptions(screen.getByDisplayValue('New Post Creation'), 'IDENTITY_CHANGE')

    expect(screen.queryByRole('group', { name: /target post/i })).not.toBeInTheDocument()
    expect(screen.getByRole('combobox', { name: /target post/i })).toBeInTheDocument()
  })
})
