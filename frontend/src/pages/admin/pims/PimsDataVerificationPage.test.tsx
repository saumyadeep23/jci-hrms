import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { apiError, mockApi } from '../../../test/mockApi'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { PimsDataVerificationPage } from './PimsDataVerificationPage'
import { PimsDataGovernancePage } from '../../ess/PimsDataGovernancePage'
import type { PimsDomainView, PimsEmployeeVerificationView, PimsGovernanceMatrix, PimsWorklistPage } from '../../../types/pimsVerification'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const domain = (over: Partial<PimsDomainView> = {}): PimsDomainView => ({
  domain: 'PERSONAL_BIODATA', label: 'Personal / Bio-data', state: 'IN_PROGRESS', version: 3, nilDeclared: false, draftRemarks: null,
  startedAt: '2026-09-20T10:00:00Z', startedById: 7, lastActivityAt: '2026-09-21T10:00:00Z', lastActivityById: 7, verifiedAt: null, verifiedById: null, verificationRemarks: null,
  values: { Name: 'Asha Rao', 'Date of birth': '1990-03-12', PAN: '******234F' }, recordCount: 1, openIssueCount: 0, evidenceRequired: false, evidence: [], readiness: [],
  canStart: false, canSaveDraft: true, canVerify: true,
  governedFields: [{ fieldCode: 'department', domain: 'PERSONAL_BIODATA', label: 'Department', route: 'WORKFLOW_CONTROLLED', implemented: true, serviceSignificant: true, owner: 'Movement' }], ...over,
})
const employeeView = (d: PimsDomainView): PimsEmployeeVerificationView => ({ employeeId: 42, employeeCode: 'E0042', fullName: 'Asha Rao', officeName: 'Head Office', employmentStatus: 'ACTIVE',
  pendingDomains: 6, inProgressDomains: 1, lockedDomains: 1, domains: [d], issues: [] })
const worklist = (over: Partial<PimsWorklistPage> = {}): PimsWorklistPage => ({ content: [{ employeeId: 42, employeeCode: 'E0042', fullName: 'Asha Rao', officeName: 'Head Office', employmentStatus: 'ACTIVE',
  pendingDomains: 7, inProgressDomains: 1, lockedDomains: 0, openIssues: 0, lastActivityAt: null, ageingDays: 0, overallState: 'IN_PROGRESS' }], totalElements: 1, page: 0, size: 20, ...over })

async function openEmployeeDomain(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole('tab', { name: 'Employee Verification' }))
  await user.click(await screen.findByRole('button', { name: 'Open' }))
  await user.click(await screen.findByRole('button', { name: /Personal \/ Bio-data/ }))
}

beforeEach(() => vi.clearAllMocks())

describe('PIMS Data Verification workspace', () => {
  it('asks the server for the worklist with filters (scope is server-side) and never re-filters rows client-side', async () => {
    mockApi({ 'GET /regional-offices': { content: [{ id: 1, name: 'Head Office' }] }, 'GET /v1/pims/data-verification/worklist': worklist() })
    const user = userEvent.setup()
    renderWithProviders(<PimsDataVerificationPage />)
    // Overview needs the dashboard; an unmocked call would reject and show the error state, so switch straight to the worklist.
    await user.click(screen.getByRole('tab', { name: 'Employee Verification' }))
    expect(await screen.findByText(/Asha Rao/)).toBeInTheDocument()
    await user.selectOptions(screen.getByLabelText('Verification state'), 'PENDING')
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/pims/data-verification/worklist', expect.objectContaining({ params: expect.objectContaining({ state: 'PENDING', page: 0, size: 20 }) })))
    expect(screen.getByText(/Region filtering is not offered/)).toBeInTheDocument()
  })

  it('the Exceptions tab requests only rows with open exceptions', async () => {
    mockApi({ 'GET /regional-offices': { content: [] }, 'GET /v1/pims/data-verification/worklist': worklist({ content: [] }) })
    const user = userEvent.setup()
    renderWithProviders(<PimsDataVerificationPage />)
    await user.click(screen.getByRole('tab', { name: 'Exceptions' }))
    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith('/v1/pims/data-verification/worklist', expect.objectContaining({ params: expect.objectContaining({ exceptionState: 'HAS_OPEN' }) })))
    expect(await screen.findByText(/No employees match in your authorised scope/)).toBeInTheDocument()
  })

  it('verification sends only the version, notes and confirmation - never a verifier, timestamp or lock owner', async () => {
    mockApi({ 'GET /regional-offices': { content: [] }, 'GET /v1/pims/data-verification/worklist': worklist(), 'GET /v1/pims/data-verification/employees/42': employeeView(domain()),
      'GET /v1/employees/42/personal-file': apiError(403, 'forbidden'), 'POST /v1/pims/data-verification/employees/42/domains/PERSONAL_BIODATA/verify': domain({ state: 'VERIFIED_LOCKED' }) })
    const user = userEvent.setup()
    renderWithProviders(<PimsDataVerificationPage />)
    await openEmployeeDomain(user)
    expect(await screen.findByText('Asha Rao', { selector: 'dd' })).toBeInTheDocument()
    const verify = screen.getByRole('button', { name: /Verify & permanently lock/ })
    expect(verify).toBeDisabled()                                   // explicit confirmation is required first
    await user.click(screen.getByRole('checkbox', { name: /I confirm the Personal \/ Bio-data data has been reviewed/ }))
    await user.click(verify)
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalled())
    const [url, body] = vi.mocked(apiClient.post).mock.calls[0] as [string, Record<string, unknown>]
    expect(url).toBe('/v1/pims/data-verification/employees/42/domains/PERSONAL_BIODATA/verify')
    expect(Object.keys(body).sort()).toEqual(['confirmed', 'expectedVersion', 'remarks'])
    expect(body.expectedVersion).toBe(3)
  })

  it('shows the server-derived capability: no verify control when canVerify is false, and blockers are listed', async () => {
    mockApi({ 'GET /regional-offices': { content: [] }, 'GET /v1/pims/data-verification/worklist': worklist(),
      'GET /v1/pims/data-verification/employees/42': employeeView(domain({ canVerify: false, readiness: [{ code: 'OPEN_EXCEPTIONS', message: '1 open exception(s)/discrepancy report(s) must be resolved first.' }] })) })
    const user = userEvent.setup()
    renderWithProviders(<PimsDataVerificationPage />)
    await openEmployeeDomain(user)
    expect(await screen.findByLabelText('Verification blockers')).toHaveTextContent('must be resolved first')
    expect(screen.queryByRole('button', { name: /Verify & permanently lock/ })).not.toBeInTheDocument()
  })

  it('a VERIFIED_LOCKED domain offers no draft, evidence-change or verify controls and no unlock', async () => {
    mockApi({ 'GET /regional-offices': { content: [] }, 'GET /v1/pims/data-verification/worklist': worklist(),
      'GET /v1/pims/data-verification/employees/42': employeeView(domain({ state: 'VERIFIED_LOCKED', canSaveDraft: false, canVerify: false, verifiedById: 9, verifiedAt: '2026-09-22T10:00:00Z' })) })
    const user = userEvent.setup()
    renderWithProviders(<PimsDataVerificationPage />)
    await openEmployeeDomain(user)
    expect(await screen.findByText(/permanently protected from ordinary edits/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Save draft|Verify|Unlock|Edit/i })).not.toBeInTheDocument()
    expect(screen.queryByText(/unlock$/i)).not.toBeInTheDocument()
  })

  it('a stale conflict is surfaced to the user and no state is assumed', async () => {
    mockApi({ 'GET /regional-offices': { content: [] }, 'GET /v1/pims/data-verification/worklist': worklist(), 'GET /v1/pims/data-verification/employees/42': employeeView(domain()),
      'GET /v1/employees/42/personal-file': apiError(403, 'forbidden'),
      'PUT /v1/pims/data-verification/employees/42/domains/PERSONAL_BIODATA/draft': apiError(409, 'This verification record has been changed by another user; refresh before continuing.') })
    const user = userEvent.setup()
    renderWithProviders(<PimsDataVerificationPage />)
    await openEmployeeDomain(user)
    await user.click(await screen.findByRole('button', { name: 'Save draft' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/changed by another user/)
    expect(vi.mocked(apiClient.put).mock.calls[0][1]).toEqual({ expectedVersion: 3, nilDeclared: false, remarks: '' })
  })

  it('evidence linking falls back to a document id when the ePF list is not permitted, and posts a reference only', async () => {
    mockApi({ 'GET /regional-offices': { content: [] }, 'GET /v1/pims/data-verification/worklist': worklist(), 'GET /v1/pims/data-verification/employees/42': employeeView(domain()),
      'GET /v1/employees/42/personal-file': apiError(403, 'forbidden'), 'POST /v1/pims/data-verification/employees/42/domains/PERSONAL_BIODATA/evidence': domain() })
    const user = userEvent.setup()
    renderWithProviders(<PimsDataVerificationPage />)
    await openEmployeeDomain(user)
    await user.type(await screen.findByLabelText('Evidence document ID'), '77')
    await user.click(screen.getByRole('button', { name: 'Link evidence' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalled())
    expect(vi.mocked(apiClient.post).mock.calls[0][1]).toEqual({ documentId: 77, expectedVersion: 3 })
    expect(screen.getByText(/PIMS verification and ePF document verification are independent decisions/)).toBeInTheDocument()
  })
})

describe('Employee data governance page', () => {
  const matrix: PimsGovernanceMatrix = { matrixStatus: 'PROVISIONAL_PENDING_JCI_CONFIRMATION', fields: [
    { fieldCode: 'personalEmail', domain: 'PERSONAL_BIODATA', label: 'Personal e-mail', route: 'DIRECT_SELF_UPDATE', implemented: true, serviceSignificant: false, owner: 'ContactSelfService' },
    { fieldCode: 'dateOfBirth', domain: 'PERSONAL_BIODATA', label: 'Date of birth', route: 'REPORT_DISCREPANCY', implemented: false, serviceSignificant: false, owner: 'x' },
    { fieldCode: 'designation', domain: 'SERVICE_POSTING', label: 'Designation', route: 'WORKFLOW_CONTROLLED', implemented: true, serviceSignificant: true, owner: 'Promotion' } ] }

  it('offers discrepancy reporting only for fields the employee cannot change directly, and submits just field + description', async () => {
    mockApi({ 'GET /v1/pims/governance/routes': matrix, 'GET /v1/pims/ess/discrepancies': [], 'POST /v1/pims/ess/discrepancies': {} })
    const user = userEvent.setup()
    renderWithProviders(<PimsDataGovernancePage />)
    const select = await screen.findByLabelText('Which data is wrong?')
    expect(screen.queryByRole('option', { name: 'Personal e-mail' })).not.toBeInTheDocument()
    await user.selectOptions(select, 'dateOfBirth')
    await user.type(screen.getByLabelText('What is wrong?'), 'Recorded date is wrong')
    await user.click(screen.getByRole('button', { name: 'Submit report' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalled())
    expect(vi.mocked(apiClient.post).mock.calls[0]).toEqual(['/v1/pims/ess/discrepancies', { fieldCode: 'dateOfBirth', description: 'Recorded date is wrong' }])
    expect(screen.getByText('Changed only by the owning service workflow')).toBeInTheDocument()
  })
})
