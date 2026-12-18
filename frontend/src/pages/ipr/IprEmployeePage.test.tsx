import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { IprEmployeePage } from './IprEmployeePage'
import { apiClient } from '../../api/client'
import type { IprDraft } from './ipr'
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
const draft: IprDraft = { reportingYear: 2025, deadline: '2099-01-31T18:29:00Z', editable: true, version: 0, revision: 0, form: { nilReturn: false, properties: [], declaration: false, nilMovables: true, movableAssets: [], nilLiabilities: true, liabilities: [] }, profile: { employeeId: 1, employeeCode: '2820', name: 'Employee One', designation: 'Manager', department: 'IT', posting: 'Head Office', dateOfBirth: '1990-01-01', dateOfJoining: '2020-01-01', maritalStatus: 'MARRIED', spouseName: 'Spouse One', spouseDob: '1992-01-01', dependents: [{ id: 5, name: 'Child One', relationship: 'DAUGHTER', dateOfBirth: '2020-05-01' }] } }
function mount() {
  const qc = new QueryClient({ defaultOptions: { queries: { retry: false }, mutations: { retry: false } } })
  return render(<QueryClientProvider client={qc}><IprEmployeePage /></QueryClientProvider>)
}
beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(apiClient.get).mockImplementation(async path => ({ data: path === '/ipr/mine' ? [{ reportingYear: 2025, deadline: draft.deadline, status: 'PENDING' }] : structuredClone(draft) }))
  vi.mocked(apiClient.post).mockImplementation(async (_path, data) => ({ data: { ...draft, ...(data as object), version: 1 } }))
})
describe('Employee IPR workflow', () => {
  it('shows HR-sourced personal and family records as read-only', async () => {
    mount(); fireEvent.click(await screen.findByRole('button', { name: 'Fill / edit' }))
    expect(await screen.findByText('Employee One')).toBeTruthy()
    expect(screen.queryByDisplayValue('Employee One')).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: /Spouse & dependents/ }))
    expect(screen.getByText('Spouse One')).toBeTruthy()
    expect(screen.getByText('Child One')).toBeTruthy()
    expect(screen.queryByDisplayValue('Spouse One')).toBeNull()
  })
  it('saves an incomplete draft without sending HR profile fields', async () => {
    mount(); fireEvent.click(await screen.findByRole('button', { name: 'Fill / edit' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Save draft' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/ipr/mine/2025/draft', { version: 0, form: draft.form }))
    expect(await screen.findByText('Draft saved. This is not a submitted return.')).toBeTruthy()
  })
  it('requires a declaration and explicit confirmation before submitting a nil return', async () => {
    mount(); fireEvent.click(await screen.findByRole('button', { name: 'Fill / edit' }))
    fireEvent.click(await screen.findByRole('button', { name: /Property particulars/ }))
    fireEvent.click(screen.getByRole('checkbox', { name: /Nil return/ }))
    fireEvent.click(screen.getByRole('button', { name: /Declaration & preview/ }))
    const submit = screen.getByRole('button', { name: 'Submit annual IPR' })
    expect(submit.hasAttribute('disabled')).toBe(true)
    fireEvent.click(screen.getByRole('checkbox', { name: /I hereby declare/ }))
    fireEvent.click(submit)
    expect(apiClient.post).not.toHaveBeenCalled()
    fireEvent.click(screen.getByRole('button', { name: 'Confirm submission' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/ipr/mine/2025/submit', { version: 0, form: { nilReturn: true, properties: [], declaration: true, nilMovables: true, movableAssets: [], nilLiabilities: true, liabilities: [] } }))
  })
  it('does not offer editing after the collection deadline', async () => {
    vi.mocked(apiClient.get).mockResolvedValue({ data: [{ reportingYear: 2025, deadline: '2020-01-31T00:00:00Z', status: 'DEFAULTED' }] })
    mount(); expect(await screen.findByText('Defaulted')).toBeTruthy()
    expect(screen.queryByRole('button', { name: 'Fill / edit' })).toBeNull()
  })
  it('adds movable assets and liabilities with HR-sourced owners', async () => {
    mount(); fireEvent.click(await screen.findByRole('button', { name: 'Fill / edit' }))
    fireEvent.click(await screen.findByRole('button', { name: /Movable assets/ }))
    fireEvent.click(screen.getByRole('checkbox', { name: /Nil reportable movable assets/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Add movable asset' }))
    expect(screen.getByRole('option', { name: 'Spouse One (Spouse)' })).toBeTruthy()
    fireEvent.change(screen.getByLabelText('Asset category *'), { target: { value: 'BANK_DEPOSIT' } })
    expect(screen.getByLabelText('Institution branch')).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: /Debts & liabilities/ }))
    fireEvent.click(screen.getByRole('checkbox', { name: /Nil reportable liabilities/ }))
    fireEvent.click(screen.getByRole('button', { name: 'Add liability' }))
    expect(screen.getByLabelText('Creditor name and full address *')).toBeTruthy()
    expect(screen.getByRole('option', { name: 'Child One (Daughter)' })).toBeTruthy()
  })
})
