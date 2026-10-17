import { useState } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { lookupPost, pageOf } from '../../test/postLookupFixtures'
import type { PostLookupPurpose, PostLookupResult } from '../../types/api'
import { PostBusinessSelector } from './PostBusinessSelector'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const onChange = vi.fn()

function Harness({ purpose = 'MOVEMENT_DESTINATION_SUBSTANTIVE', incumbentEmployeeId }: { purpose?: PostLookupPurpose; incumbentEmployeeId?: number | null }) {
  const [value, setValue] = useState<PostLookupResult | null>(null)
  return (
    <PostBusinessSelector
      label="Destination Post"
      value={value}
      purpose={purpose}
      incumbentEmployeeId={incumbentEmployeeId}
      required
      debounceMs={0}
      onChange={(v) => {
        onChange(v)
        setValue(v)
      }}
    />
  )
}

function renderSelector(props: Parameters<typeof Harness>[0] = {}) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  return render(
    <QueryClientProvider client={client}>
      <Harness {...props} />
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  vi.clearAllMocks()
})

describe('PostBusinessSelector', () => {
  it('lists eligible seats as soon as it is opened, without typing (paginated, never the whole catalogue)', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([lookupPost()], false) })
    renderSelector()

    await user.click(screen.getByRole('combobox', { name: /destination post/i }))

    expect(await screen.findByRole('option')).toBeInTheDocument()
    expect(apiClient.get).toHaveBeenCalledWith(
      '/v1/post-management/lookups/posts',
      expect.objectContaining({ params: expect.objectContaining({ q: '', purpose: 'MOVEMENT_DESTINATION_SUBSTANTIVE', page: 0, size: 15 }) }),
    )
    expect(await screen.findByText(/More matches exist — keep typing to narrow the list/)).toBeInTheDocument()
  })

  it('displays each option title-first with business code, department / designation and status', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([lookupPost({ incumbent: { employeeCode: '2801', employeeName: 'SAUMYADEEP GHOSH' }, vacancyStatus: 'OCCUPIED' })]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), 'HO-IT')

    const option = await screen.findByRole('option')
    expect(option).toHaveTextContent('Manager (IT)')
    expect(option).toHaveTextContent('HO-IT-E3-004')
    expect(option).toHaveTextContent('IT / E3')
    expect(option).toHaveTextContent('OCCUPIED')
    expect(option).toHaveTextContent('Post No. 1000000004')
    expect(option).toHaveTextContent('Legacy LEG-IT-4')
    expect(option).toHaveTextContent('Incumbent: 2801 — SAUMYADEEP GHOSH')
  })

  it('shows the selected post as "Title — CODE — Department / Designation — STATUS" and passes the record (with its internal id) on', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), 'manager')
    await user.click(await screen.findByRole('option'))

    expect(screen.getByRole('group', { name: /destination post/i })).toHaveTextContent('Manager (IT) — HO-IT-E3-004 — IT / E3 — VACANT')
    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({ id: 20, businessPostCode: 'HO-IT-E3-004' }))
    expect(screen.queryByText(/\b20\b/)).not.toBeInTheDocument()
  })

  it.each([
    ['post number', '1000000004'],
    ['business post code', 'HO-IT-E3-004'],
    ['legacy post code', 'LEG-IT-4'],
    ['title', 'Manager'],
    ['incumbent employee code', '2801'],
  ])('sends a %s search to the server (server-side filtering)', async (_label, term) => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([lookupPost({ incumbent: { employeeCode: '2801', employeeName: 'SAUMYADEEP GHOSH' } })]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), term)

    await waitFor(() =>
      expect(apiClient.get).toHaveBeenCalledWith(
        '/v1/post-management/lookups/posts',
        expect.objectContaining({ params: expect.objectContaining({ q: term }) }),
      ),
    )
    expect(await screen.findByRole('option')).toBeInTheDocument()
  })

  it('confirms an exactly-entered business code with the resolved post', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), 'HO-IT-E3-004')

    expect(await screen.findByText(/Resolved:/)).toHaveTextContent('Resolved: Manager (IT) — HO-IT-E3-004 — IT / E3 — VACANT')
    await user.keyboard('{Enter}')
    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({ id: 20 }))
  })

  it('narrows the source-post lookup to the selected employee and sends the workflow purpose', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([lookupPost({ vacancyStatus: 'OCCUPIED' })]) })
    renderSelector({ purpose: 'MOVEMENT_SOURCE', incumbentEmployeeId: 8 })

    await user.click(screen.getByRole('combobox'))

    await waitFor(() =>
      expect(apiClient.get).toHaveBeenCalledWith(
        '/v1/post-management/lookups/posts',
        expect.objectContaining({ params: expect.objectContaining({ purpose: 'MOVEMENT_SOURCE', incumbentEmployeeId: 8 }) }),
      ),
    )
  })

  it('shows a friendly message when no eligible post matches', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), 'NOPE-1')

    expect(await screen.findByText(/No eligible post found for "NOPE-1"/)).toBeInTheDocument()
  })

  it('shows the eligibility rule for the purpose', () => {
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([]) })
    renderSelector({ purpose: 'ROSTER_MAPPING' })

    expect(screen.getByText('Abolished and frozen seats are not listed.')).toBeInTheDocument()
  })

  it('reports lookup failures accessibly and can retry', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': apiError(403, 'Forbidden') })
    renderSelector()

    await user.click(screen.getByRole('combobox'))

    expect(await screen.findByRole('alert')).toHaveTextContent(/Could not search destination post/)
    expect(screen.getByRole('button', { name: 'Retry' })).toBeInTheDocument()
  })

  it('never turns typed digits into a selection and offers no numeric input', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), '20{Enter}')

    expect(onChange).not.toHaveBeenCalled()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
  })

  it('clearing the selection reports null and returns to the search box', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/posts': pageOf([lookupPost()]) })
    renderSelector()

    await user.click(screen.getByRole('combobox'))
    await user.click(await screen.findByRole('option'))
    await user.click(screen.getByRole('button', { name: /clear selected destination post/i }))

    expect(onChange).toHaveBeenLastCalledWith(null)
    expect(screen.getByRole('combobox')).toHaveValue('')
  })
})
