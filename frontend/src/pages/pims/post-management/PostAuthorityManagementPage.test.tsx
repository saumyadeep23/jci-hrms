import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { lookupPost, pageOf } from '../../../test/postLookupFixtures'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { PostAuthorityConfigurationRequestResponse } from '../../../types/api'
import { PostAuthorityManagementPage } from './PostAuthorityManagementPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

let permissions: string[] = []
let officialEmail = 'hr.pers@jci.example'
vi.mock('../../../auth/AuthContext', () => ({
  useAuth: () => ({
    me: permissions.length ? { officialEmail, permissions } : null,
    hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)),
  }),
}))

const authorityRequest = (over: Partial<PostAuthorityConfigurationRequestResponse> = {}): PostAuthorityConfigurationRequestResponse => ({
  id: 1, requestNumber: 'CR-AUTHORITY-2026-000001', requestType: 'CREATE', authorityType: 'DIRECTOR',
  postId: 20, postCode: 'PC-20', businessPostCode: 'HO-IT-E3-004', postTitle: 'Manager (IT)',
  targetConfigurationId: null, departmentId: null, departmentName: null, regionalOfficeId: null, regionalOfficeName: null,
  dpcId: null, dpcName: null, hodPrecedence: null, effectiveFrom: null, effectiveTo: null,
  sourceReference: null, remarks: null,
  status: 'DRAFT', submittedBy: null, submittedAt: null, reviewedBy: null, reviewedAt: null, reviewRemarks: null,
  version: 0, createdAt: '2026-09-29T09:00:00Z', updatedAt: '2026-09-29T09:00:00Z',
  ...over,
})

function mockRoutes(list: PostAuthorityConfigurationRequestResponse[] = [], overrides: Record<string, unknown> = {}) {
  mockApi({
    'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]),
    'GET /v1/post-management/lookups/departments': [{ id: 10, label: 'HR Division' }],
    'GET /v1/post-management/lookups/regional-offices': [{ id: 20, label: 'Mumbai' }],
    'GET /v1/post-management/lookups/dpcs': [{ id: 30, label: 'Pune DPC' }],
    'GET /v1/authority-configuration-requests': pageOf(list),
    'POST /v1/authority-configuration-requests/1/submit': authorityRequest({ status: 'SUBMITTED' }),
    'POST /v1/authority-configuration-requests/1/approve': authorityRequest({ status: 'APPROVED' }),
    'POST /v1/authority-configuration-requests/1/reject': authorityRequest({ status: 'REJECTED' }),
    'POST /v1/authority-configuration-requests/1/return': authorityRequest({ status: 'RETURNED' }),
    'POST /v1/authority-configuration-requests': authorityRequest(),
    ...overrides,
  })
}

const postCalls = () => vi.mocked(apiClient.post).mock.calls

beforeEach(() => {
  vi.clearAllMocks()
  permissions = ['POST_AUTHORITY_SUBMIT', 'POST_AUTHORITY_VIEW']
  officialEmail = 'hr.pers@jci.example'
})

describe('Post Authority Management — create + submit', () => {
  it('creates a DIRECTOR configuration draft via the post selector and submits it with a department and effective date', async () => {
    mockRoutes()
    const user = userEvent.setup()
    renderWithProviders(<PostAuthorityManagementPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Request' }))
    // Authority type defaults to Director; no numeric employee/post id is ever asked for.
    expect(screen.queryByText(/post id/i)).not.toBeInTheDocument()

    await user.click(screen.getByRole('combobox', { name: /^post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))

    const createButton = screen.getByRole('button', { name: 'Create Draft' })
    await user.click(createButton)

    await waitFor(() => expect(postCalls()).toHaveLength(1))
    expect(postCalls()[0]).toEqual([
      '/v1/authority-configuration-requests',
      null,
      { params: { authorityType: 'DIRECTOR', requestType: 'CREATE', postId: 20, targetConfigurationId: undefined } },
    ])

    // onSuccess opens the submit form directly.
    await user.selectOptions(screen.getByLabelText(/department/i), '10')
    await user.type(screen.getByLabelText(/effective from/i), '2026-01-01')
    await user.type(screen.getByLabelText(/source \/ order reference/i), 'ORDER/2026/1')
    await user.click(screen.getByRole('button', { name: 'Submit for Approval' }))

    await waitFor(() => expect(postCalls()).toHaveLength(2))
    expect(postCalls()[1][0]).toBe('/v1/authority-configuration-requests/1/submit')
    expect(postCalls()[1][1]).toMatchObject({ departmentId: 10, effectiveFrom: '2026-01-01', sourceReference: 'ORDER/2026/1' })
  })

  it('shows HoD precedence for an HoD draft and submits its value', async () => {
    mockRoutes([], {
      'POST /v1/authority-configuration-requests': authorityRequest({ authorityType: 'HOD' }),
    })
    const user = userEvent.setup()
    renderWithProviders(<PostAuthorityManagementPage />)

    await user.click(await screen.findByRole('button', { name: '+ New Request' }))
    await user.selectOptions(screen.getByLabelText(/authority type/i), 'HOD')
    await user.click(screen.getByRole('combobox', { name: /^post/i }))
    await user.click(await screen.findByRole('option', { name: /Manager \(IT\)/ }))
    await user.click(screen.getByRole('button', { name: 'Create Draft' }))

    await user.selectOptions(await screen.findByLabelText(/department/i), '10')
    await user.type(screen.getByLabelText(/hod precedence/i), '1')
    await user.type(screen.getByLabelText(/effective from/i), '2026-01-01')
    await user.type(screen.getByLabelText(/source \/ order reference/i), 'ORDER/2026/2')
    await user.click(screen.getByRole('button', { name: 'Submit for Approval' }))

    await waitFor(() => expect(postCalls()).toHaveLength(2))
    expect(postCalls()[1][1]).toMatchObject({ hodPrecedence: 1 })
  })
})

describe('Post Authority Management — checker actions', () => {
  it('blocks self-approval and shows the reason', async () => {
    permissions = ['POST_AUTHORITY_SUBMIT', 'POST_AUTHORITY_APPROVE', 'POST_AUTHORITY_VIEW']
    const submitted = authorityRequest({ status: 'SUBMITTED', submittedBy: officialEmail, departmentName: 'HR Division', departmentId: 10 })
    mockRoutes([submitted])
    const user = userEvent.setup()
    renderWithProviders(<PostAuthorityManagementPage />)

    await user.click(await screen.findByRole('button', { name: /CR-AUTHORITY-2026-000001/ }))

    expect(await screen.findByText(/self-approval is not permitted/i)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
  })

  it('requires remarks before a return-to-maker action can be confirmed', async () => {
    permissions = ['POST_AUTHORITY_APPROVE', 'POST_AUTHORITY_VIEW']
    const submitted = authorityRequest({ status: 'SUBMITTED', submittedBy: 'someone.else@jci.example' })
    mockRoutes([submitted])
    const user = userEvent.setup()
    renderWithProviders(<PostAuthorityManagementPage />)

    await user.click(await screen.findByRole('button', { name: /CR-AUTHORITY-2026-000001/ }))
    await user.click(await screen.findByRole('button', { name: 'Return to Maker' }))

    const confirmButton = screen.getByRole('button', { name: 'Confirm' })
    expect(confirmButton).toBeDisabled()

    await user.type(screen.getByPlaceholderText(/explain what needs to change/i), 'Please attach the order copy')
    expect(confirmButton).not.toBeDisabled()

    await user.click(confirmButton)
    await waitFor(() => expect(postCalls()).toHaveLength(1))
    expect(postCalls()[0][0]).toBe('/v1/authority-configuration-requests/1/return')
  })
})
