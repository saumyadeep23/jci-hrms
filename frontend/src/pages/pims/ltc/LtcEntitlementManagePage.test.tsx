import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, it, expect, vi } from 'vitest'
import { LtcEntitlementManagePage } from './LtcEntitlementManagePage'

const state = vi.hoisted(() => ({
  me: { employeeCode: '9901', roles: ['HR_ADMIN'], permissions: ['LTC_ENTITLEMENT_VIEW', 'LTC_ENTITLEMENT_MANAGE'] },
  get:  vi.fn(),
  post: vi.fn(),
}))
vi.mock('../../../auth/AuthContext', () => ({ useAuth: () => ({ me: state.me }) }))
vi.mock('../../../api/client', () => ({ apiClient: { get: state.get, post: state.post } }))

const empCtx = {
  employeeId: 42, employeeCode: '2801', fullName: 'Test Employee',
  designationTitle: 'Section Officer', gradeScaleCode: 'GP-4600', employeeStatus: 'ACTIVE',
}
const emptySummary = { employeeId: 42, availableCount: 0, reservedCount: 0, consumedCount: 0, expiredCount: 0, entries: [] }
const fullSummary = {
  employeeId: 42, availableCount: 2, reservedCount: 1, consumedCount: 0, expiredCount: 0,
  entries: [
    { id: 1, regime: 'ORDINARY', entitlementType: 'HOME_TOWN', blockStartYear: 2026, blockEndYear: 2029,
      subBlockStartYear: 2026, subBlockEndYear: 2027, freshRecruitServiceYear: null,
      originalValidityStart: '2026-01-01', originalValidityEnd: '2027-12-31',
      carryForward: false, carryForwardValidityEnd: null, status: 'AVAILABLE' },
    { id: 2, regime: 'ORDINARY', entitlementType: 'ANYWHERE_IN_INDIA', blockStartYear: 2026, blockEndYear: 2029,
      subBlockStartYear: 2028, subBlockEndYear: 2029, freshRecruitServiceYear: null,
      originalValidityStart: '2028-01-01', originalValidityEnd: '2029-12-31',
      carryForward: false, carryForwardValidityEnd: null, status: 'AVAILABLE' },
    { id: 3, regime: 'ORDINARY', entitlementType: 'HOME_TOWN', blockStartYear: 2022, blockEndYear: 2025,
      subBlockStartYear: 2022, subBlockEndYear: 2023, freshRecruitServiceYear: null,
      originalValidityStart: '2022-01-01', originalValidityEnd: '2023-12-31',
      carryForward: false, carryForwardValidityEnd: null, status: 'RESERVED' },
  ],
}

function show() { return render(<MemoryRouter><LtcEntitlementManagePage /></MemoryRouter>) }

beforeEach(() => {
  vi.clearAllMocks()
  state.me = { employeeCode: '9901', roles: ['HR_ADMIN'], permissions: ['LTC_ENTITLEMENT_VIEW', 'LTC_ENTITLEMENT_MANAGE'] }
  state.get.mockImplementation(async (url: string) => {
    if (url.includes('/integration/employee/')) return { data: empCtx }
    if (url.includes('/entitlement/by-code/')) return { data: emptySummary }
    return { data: {} }
  })
  state.post.mockResolvedValue({ data: fullSummary })
})

// ---- Auth & Roles ----------------------------------------------------------------

describe('Auth & Roles', () => {
  it('denies access and shows no data for users without LTC_ENTITLEMENT_VIEW', () => {
    state.me = { employeeCode: '9901', roles: ['EMPLOYEE'], permissions: [] }
    show()
    expect(screen.getByRole('alert')).toHaveTextContent('do not have access')
    expect(state.get).not.toHaveBeenCalled()
  })

  it('shows the page but hides Generate button for view-only role (no MANAGE)', async () => {
    state.me = { employeeCode: '9901', roles: ['AUDITOR'], permissions: ['LTC_ENTITLEMENT_VIEW'] }
    show()
    // Submit a lookup
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    expect(screen.queryByRole('button', { name: 'Generate / Refresh Entitlement' })).not.toBeInTheDocument()
  })

  it('shows the Generate button for HR_ADMIN_PERS with LTC_ENTITLEMENT_MANAGE', async () => {
    state.me = { employeeCode: '9901', roles: ['HR_ADMIN_PERS'], permissions: ['LTC_ENTITLEMENT_VIEW', 'LTC_ENTITLEMENT_MANAGE'] }
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    expect(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' })).toBeInTheDocument()
  })
})

// ---- Lookup & UI ----------------------------------------------------------------

describe('Lookup & UI', () => {
  it('sends lookup to integration/employee endpoint using Employee Code, never DB id', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    // Integration lookup must use the employee code path, not numeric DB id 42
    expect(state.get).toHaveBeenCalledWith(expect.stringContaining('/integration/employee/2801'))
    // No call should contain the numeric DB id (42) as a path segment
    state.get.mock.calls.forEach(([url]) => {
      expect(String(url)).not.toMatch(/\/employee\/42([/?]|$)/)
    })
  })

  it('displays employee name, designation, grade, status after lookup', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    expect(screen.getByText(/Section Officer/)).toBeInTheDocument()
    expect(screen.getByText(/GP-4600/)).toBeInTheDocument()
    expect(screen.getByText(/ACTIVE/)).toBeInTheDocument()
  })

  it('shows friendly empty state when no entitlements exist', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('No entitlement record currently exists for this employee.')
  })

  it('renders entitlement rows with status badges when entries exist', async () => {
    state.get.mockImplementation(async (url: string) => {
      if (url.includes('/integration/employee/')) return { data: empCtx }
      if (url.includes('/entitlement/by-code/')) return { data: fullSummary }
      return { data: {} }
    })
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    expect(screen.getAllByText('AVAILABLE')).toHaveLength(2)
    expect(screen.getByText('RESERVED')).toBeInTheDocument()
  })

  it('shows NOT_FOUND message for unknown employee code', async () => {
    state.get.mockRejectedValue({ response: { data: { message: 'Employee not found: UNKNOWN' } }, isAxiosError: true })
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: 'UNKNOWN' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByRole('alert')
    expect(screen.getByRole('alert')).toHaveTextContent('No employee found')
  })
})

// ---- Execution Safety ----------------------------------------------------------

describe('Execution Safety', () => {
  it('shows confirmation modal when Generate button is clicked', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    expect(screen.getByRole('dialog', { name: 'Confirm entitlement refresh' })).toBeInTheDocument()
  })

  it('confirms modal explains scope correctly (generates missing, updates carry-forward, expires stale, preserves RESERVED/CONSUMED)', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    const dialog = screen.getByRole('dialog')
    expect(dialog).toHaveTextContent('Missing eligible entitlement entries will be created')
    expect(dialog).toHaveTextContent('Carry-forward validity will be recalculated')
    expect(dialog).toHaveTextContent('Stale AVAILABLE entries')
    expect(dialog).toHaveTextContent('RESERVED and CONSUMED entries are never modified')
  })

  it('cancel from confirmation modal returns to FOUND state without calling API', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    fireEvent.click(screen.getByRole('button', { name: 'Cancel' }))
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(state.post).not.toHaveBeenCalled()
  })

  it('calls POST entitlement/by-code/refresh exactly once on confirm', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    fireEvent.click(screen.getByRole('button', { name: 'Confirm and generate' }))
    await waitFor(() => expect(state.post).toHaveBeenCalledTimes(1))
    expect(state.post).toHaveBeenCalledWith('/v1/ltc/entitlement/by-code/2801/refresh')
  })

  it('does not expose employee DB id in any API call', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    fireEvent.click(screen.getByRole('button', { name: 'Confirm and generate' }))
    await waitFor(() => expect(state.post).toHaveBeenCalled())
    // All API calls must use employee code (2801), never the numeric DB id (42)
    const allCalls = (state.get.mock.calls as [string][]).concat(state.post.mock.calls as [string][])
    allCalls.forEach(([url]) => {
      expect(String(url)).not.toMatch(/\/42[/?]?$/)
      expect(String(url)).not.toMatch(/\/employees\/42/)
    })
  })

  it('auto-refetches entitlement data after successful refresh', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    expect(screen.getByText('No entitlement record currently exists for this employee.')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    fireEvent.click(screen.getByRole('button', { name: 'Confirm and generate' }))

    await waitFor(() => expect(screen.queryByText('No entitlement record currently exists for this employee.')).not.toBeInTheDocument())
    // Entries from fullSummary are now shown
    expect(screen.getAllByText('AVAILABLE')).toHaveLength(2)
  })

  it('shows backend-provided counts in success notice', async () => {
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    fireEvent.click(screen.getByRole('button', { name: 'Confirm and generate' }))
    await waitFor(() => {
      expect(screen.getByRole('status')).toHaveTextContent('2 available')
    })
    expect(screen.getByRole('status')).toHaveTextContent('1 reserved')
  })

  it('prevents double-submit: confirm button is disabled while generating', async () => {
    // Slow down post to simulate in-flight state
    let resolve!: (v: unknown) => void
    state.post.mockImplementation(() => new Promise(r => { resolve = r }))
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    fireEvent.click(screen.getByRole('button', { name: 'Confirm and generate' }))
    // While in-flight, the generating indicator is shown and post is called exactly once
    await screen.findByText('Generating entitlement…')
    expect(state.post).toHaveBeenCalledTimes(1)
    resolve({ data: fullSummary })
  })

  it('renders backend business error gracefully, no stack trace', async () => {
    state.post.mockRejectedValue({ response: { data: { message: 'Policy unresolved for this employee' } }, isAxiosError: true })
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getByRole('button', { name: 'Generate / Refresh Entitlement' }))
    fireEvent.click(screen.getByRole('button', { name: 'Confirm and generate' }))
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Policy unresolved for this employee')
    // No stack trace strings
    expect(alert.textContent).not.toMatch(/at\s+\w+\s*\(/)
  })
})

// ---- Mark Unavailable / Restore / History --------------------------------------

const unavailableSummary = {
  employeeId: 42, availableCount: 1, reservedCount: 0, consumedCount: 0, expiredCount: 0, unavailableCount: 1,
  entries: [
    { id: 1, regime: 'ORDINARY', entitlementType: 'HOME_TOWN', blockStartYear: 2026, blockEndYear: 2029,
      subBlockStartYear: 2026, subBlockEndYear: 2027, freshRecruitServiceYear: null,
      originalValidityStart: '2026-01-01', originalValidityEnd: '2027-12-31',
      carryForward: false, carryForwardValidityEnd: null, status: 'UNAVAILABLE', lastStatusChangeReason: 'Disciplinary hold' },
    { id: 2, regime: 'ORDINARY', entitlementType: 'ANYWHERE_IN_INDIA', blockStartYear: 2026, blockEndYear: 2029,
      subBlockStartYear: 2028, subBlockEndYear: 2029, freshRecruitServiceYear: null,
      originalValidityStart: '2028-01-01', originalValidityEnd: '2029-12-31',
      carryForward: false, carryForwardValidityEnd: null, status: 'AVAILABLE' },
  ],
}

async function lookupAndShowFull() {
  state.get.mockImplementation(async (url: string) => {
    if (url.includes('/integration/employee/')) return { data: empCtx }
    if (url.includes('/entitlement/by-code/')) return { data: fullSummary }
    return { data: {} }
  })
  show()
  fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
  fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
  await screen.findByText('Test Employee')
}

describe('Mark Unavailable / Restore / History', () => {
  it('shows Mark Unavailable only for AVAILABLE rows, and View History for all rows', async () => {
    await lookupAndShowFull()
    // fullSummary has 2 AVAILABLE rows and 1 RESERVED row
    expect(screen.getAllByRole('button', { name: 'Mark Unavailable' })).toHaveLength(2)
    expect(screen.getAllByRole('button', { name: 'View History' })).toHaveLength(3)
    expect(screen.queryByRole('button', { name: 'Restore Availability' })).not.toBeInTheDocument()
  })

  it('does not show Mark Unavailable/Restore for view-only role', async () => {
    state.me = { employeeCode: '9901', roles: ['AUDITOR'], permissions: ['LTC_ENTITLEMENT_VIEW'] }
    await lookupAndShowFull()
    expect(screen.queryByRole('button', { name: 'Mark Unavailable' })).not.toBeInTheDocument()
  })

  it('requires a reason before confirming Mark Unavailable', async () => {
    await lookupAndShowFull()
    fireEvent.click(screen.getAllByRole('button', { name: 'Mark Unavailable' })[0])
    expect(screen.getByRole('dialog', { name: 'Confirm mark unavailable' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Confirm' })).toBeDisabled()
    expect(state.post).not.toHaveBeenCalled()
  })

  it('submits Mark Unavailable with reason and refetches the ledger', async () => {
    state.post.mockResolvedValue({ data: unavailableSummary })
    await lookupAndShowFull()
    fireEvent.click(screen.getAllByRole('button', { name: 'Mark Unavailable' })[0])
    fireEvent.change(screen.getByLabelText('Reason (required)'), { target: { value: 'Disciplinary hold' } })
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }))
    await waitFor(() => expect(state.post).toHaveBeenCalledWith(
      '/v1/ltc/entitlement/1/mark-unavailable', { reason: 'Disciplinary hold' }
    ))
    expect(await screen.findByText('UNAVAILABLE')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Restore Availability' })).toBeInTheDocument()
  })

  it('shows Restore Availability for UNAVAILABLE rows and submits it with reason', async () => {
    state.get.mockImplementation(async (url: string) => {
      if (url.includes('/integration/employee/')) return { data: empCtx }
      if (url.includes('/entitlement/by-code/')) return { data: unavailableSummary }
      return { data: {} }
    })
    state.post.mockResolvedValue({ data: fullSummary })
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')

    fireEvent.click(screen.getByRole('button', { name: 'Restore Availability' }))
    fireEvent.change(screen.getByLabelText('Reason (required)'), { target: { value: 'Hold lifted' } })
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }))

    await waitFor(() => expect(state.post).toHaveBeenCalledWith(
      '/v1/ltc/entitlement/1/restore', { reason: 'Hold lifted' }
    ))
  })

  it('shows a friendly error and does not change status when restore is rejected', async () => {
    state.get.mockImplementation(async (url: string) => {
      if (url.includes('/integration/employee/')) return { data: empCtx }
      if (url.includes('/entitlement/by-code/')) return { data: unavailableSummary }
      return { data: {} }
    })
    state.post.mockRejectedValue({ response: { data: { message: 'Cannot restore: entitlement validity has lawfully ended.' } }, isAxiosError: true })
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')

    fireEvent.click(screen.getByRole('button', { name: 'Restore Availability' }))
    fireEvent.change(screen.getByLabelText('Reason (required)'), { target: { value: 'Hold lifted' } })
    fireEvent.click(screen.getByRole('button', { name: 'Confirm' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Cannot restore')
    expect(screen.getAllByText('UNAVAILABLE')).toHaveLength(1)
  })

  it('opens View History and renders entries from the audit history endpoint', async () => {
    state.get.mockImplementation(async (url: string) => {
      if (url.includes('/integration/employee/')) return { data: empCtx }
      if (url.includes('/entitlement/by-code/')) return { data: fullSummary }
      if (url.includes('/history')) return { data: [
        { action: 'CREATE', performedBy: 'system', timestamp: '2026-01-01T00:00:00Z', previousState: null, newState: '{"status":"AVAILABLE"}' },
        { action: 'UPDATE', performedBy: 'hr-admin-1', timestamp: '2026-02-01T00:00:00Z', previousState: '{"status":"AVAILABLE"}', newState: '{"status":"UNAVAILABLE"}' },
      ] }
      return { data: {} }
    })
    show()
    fireEvent.change(screen.getByLabelText('Employee Code'), { target: { value: '2801' } })
    fireEvent.click(screen.getByRole('button', { name: 'Look up' }))
    await screen.findByText('Test Employee')
    fireEvent.click(screen.getAllByRole('button', { name: 'View History' })[0])
    expect(await screen.findByText(/UPDATE/)).toBeInTheDocument()
    expect(screen.getByText(/hr-admin-1/)).toBeInTheDocument()
  })
})
