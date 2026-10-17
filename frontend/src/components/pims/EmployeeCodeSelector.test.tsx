import { useState } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { lookupEmployee, lookupPost, pageOf } from '../../test/postLookupFixtures'
import type { EmployeeLookupPurpose, EmployeeLookupResult } from '../../types/api'
import { EmployeeCodeSelector } from './EmployeeCodeSelector'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const onChange = vi.fn()

function Harness({ purpose = 'MOVEMENT' }: { purpose?: EmployeeLookupPurpose }) {
  const [value, setValue] = useState<EmployeeLookupResult | null>(null)
  return (
    <EmployeeCodeSelector
      value={value}
      purpose={purpose}
      required
      debounceMs={0}
      onChange={(v) => {
        onChange(v)
        setValue(v)
      }}
    />
  )
}

function renderSelector(purpose?: EmployeeLookupPurpose) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } })
  return render(
    <QueryClientProvider client={client}>
      <Harness purpose={purpose} />
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  vi.clearAllMocks()
})

describe('EmployeeCodeSelector', () => {
  it('resolves an employee code and immediately displays the employee name', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee()]) })
    renderSelector()

    await user.type(screen.getByRole('combobox', { name: /employee/i }), '2801')

    expect(await screen.findByRole('option', { name: /2801 — SAUMYADEEP GHOSH/ })).toBeInTheDocument()
    expect(await screen.findByText(/Resolved:/)).toHaveTextContent('Resolved: 2801 — SAUMYADEEP GHOSH')
  })

  it('shows the selection as "CODE — NAME" and hands the resolved record (with its internal id) to the workflow', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee()]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), '2801')
    await user.click(await screen.findByRole('option', { name: /2801 — SAUMYADEEP GHOSH/ }))

    expect(screen.getByRole('group', { name: /employee/i })).toHaveTextContent('2801 — SAUMYADEEP GHOSH')
    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({ id: 8, employeeCode: '2801' }))
    // the internal id is payload plumbing only - never rendered
    expect(screen.queryByText(/\b8\b/)).not.toBeInTheDocument()
  })

  it('searches by name as well as code, sending the purpose to the server', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee()]) })
    renderSelector('LIAISON_OFFICER')

    await user.type(screen.getByRole('combobox'), 'ghosh')

    await waitFor(() =>
      expect(apiClient.get).toHaveBeenCalledWith(
        '/v1/post-management/lookups/employees',
        expect.objectContaining({ params: expect.objectContaining({ q: 'ghosh', purpose: 'LIAISON_OFFICER', size: 15 }) }),
      ),
    )
  })

  it('never lets a raw typed number become a selection or a submitted id', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([]) })
    renderSelector()

    const box = screen.getByRole('combobox')
    await user.type(box, '8{Enter}')
    await user.type(box, '8{Enter}')

    expect(onChange).not.toHaveBeenCalled()
    expect(screen.queryByRole('spinbutton')).not.toBeInTheDocument()
  })

  it('shows a friendly message when the entered employee code cannot be found', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), '9999')

    expect(await screen.findByText(/No employee found with code or name "9999"/)).toBeInTheDocument()
  })

  it('explains the Liaison Officer restriction when nobody matches', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([]) })
    renderSelector('LIAISON_OFFICER')

    await user.type(screen.getByRole('combobox'), '2801')

    expect(await screen.findByText(/LIAISON_OFFICER functional role/)).toBeInTheDocument()
  })

  it('asks for at least two characters and sends nothing before that', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), '2')

    expect(await screen.findByText(/Type at least 2 characters/)).toBeInTheDocument()
    expect(apiClient.get).not.toHaveBeenCalled()
  })

  it('shows a loading state while the search is in flight', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.get).mockReturnValue(new Promise(() => {}) as never)
    renderSelector()

    await user.type(screen.getByRole('combobox'), '2801')

    expect(await screen.findByText('Searching…')).toBeInTheDocument()
  })

  it('shows an error with retry when the lookup fails', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': apiError(500, 'boom') })
    renderSelector()

    await user.type(screen.getByRole('combobox'), '2801')

    expect(await screen.findByRole('alert')).toHaveTextContent(/Could not search employee/)

    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee()]) })
    await user.click(screen.getByRole('button', { name: 'Retry' }))
    expect(await screen.findByRole('option', { name: /2801/ })).toBeInTheDocument()
  })

  it('supports the keyboard: arrows move the highlight, Enter selects, Escape closes', async () => {
    const user = userEvent.setup()
    mockApi({
      'GET /v1/post-management/lookups/employees': pageOf([
        lookupEmployee({ id: 8, employeeCode: '2801', fullName: 'SAUMYADEEP GHOSH' }),
        lookupEmployee({ id: 9, employeeCode: '2802', fullName: 'ASHA RAO' }),
      ]),
    })
    renderSelector()
    const box = screen.getByRole('combobox')

    await user.type(box, '28')
    await screen.findAllByRole('option')
    expect(box).toHaveAttribute('aria-expanded', 'true')
    expect(screen.getAllByRole('option')[0]).toHaveAttribute('aria-selected', 'true')

    await user.keyboard('{ArrowDown}')
    expect(screen.getAllByRole('option')[1]).toHaveAttribute('aria-selected', 'true')
    expect(box.getAttribute('aria-activedescendant')).toBe(screen.getAllByRole('option')[1].id)

    await user.keyboard('{Enter}')
    expect(onChange).toHaveBeenCalledWith(expect.objectContaining({ id: 9, employeeCode: '2802' }))
    expect(screen.getByRole('group', { name: /employee/i })).toHaveTextContent('2802 — ASHA RAO')
  })

  it('Escape closes the results without selecting', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee()]) })
    renderSelector()
    const box = screen.getByRole('combobox')

    await user.type(box, '2801')
    await screen.findByRole('option')
    await user.keyboard('{Escape}')

    expect(box).toHaveAttribute('aria-expanded', 'false')
    expect(onChange).not.toHaveBeenCalled()
  })

  it('clearing the selection returns to an empty search and reports null', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /v1/post-management/lookups/employees': pageOf([lookupEmployee()]) })
    renderSelector()

    await user.type(screen.getByRole('combobox'), '2801')
    await user.click(await screen.findByRole('option'))
    await user.click(screen.getByRole('button', { name: /clear selected employee/i }))

    expect(onChange).toHaveBeenLastCalledWith(null)
    expect(screen.getByRole('combobox')).toHaveValue('')
  })

  it("shows the employee's designation and current post in the option for movements", async () => {
    const user = userEvent.setup()
    mockApi({
      'GET /v1/post-management/lookups/employees': pageOf([
        lookupEmployee({ currentPost: { postId: 20, businessPostCode: lookupPost().businessPostCode, title: 'Manager (IT)' } }),
      ]),
    })
    renderSelector()

    await user.type(screen.getByRole('combobox'), '2801')

    expect(await screen.findByText(/Current post: Manager \(IT\) — HO-IT-E3-004/)).toBeInTheDocument()
  })
})
