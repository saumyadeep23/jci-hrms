import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { PersonalFileDocumentsPanel } from './PersonalFileDocumentsPanel'
import type { PersonalFileCapabilities, PersonalFileDocument, PersonalFileVersion } from '../../types/personalFile'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

const NONE: PersonalFileCapabilities = { canViewMetadata: true, canPreview: false, canDownload: false, canVerify: false, canReject: false, canUploadReplacement: false, canViewVersionHistory: false }
const CHAIN = '11111111-1111-1111-1111-111111111111'
const doc = (over: Partial<PersonalFileDocument> = {}): PersonalFileDocument => ({
  id: 11, documentTypeCode: 'ID_PROOF', documentTypeName: 'Identity proof', title: 'Identity proof', originalFilename: 'id.pdf', mimeType: 'application/pdf', fileSizeBytes: 100,
  confidentiality: 'RESTRICTED_HR', documentDate: null, effectiveDate: null, expiryDate: null, uploadedAt: '2026-09-01T10:00:00Z', verified: true, verificationStatus: 'VERIFIED',
  entityVersion: 7, logicalDocumentId: CHAIN, versionNumber: 1, currentVersion: true, supersededAt: null, lifecycleState: 'CURRENT_VERIFIED', replacementPending: false, capabilities: NONE, ...over,
})
const v1 = (caps: Partial<PersonalFileCapabilities> = {}, over: Partial<PersonalFileDocument> = {}) => doc({ capabilities: { ...NONE, ...caps }, ...over })
const v2Pending = (caps: Partial<PersonalFileCapabilities> = {}) => doc({ id: 12, versionNumber: 2, entityVersion: 3, verified: false, verificationStatus: 'PENDING', currentVersion: false, lifecycleState: 'PENDING_REPLACEMENT', replacementPending: true, capabilities: { ...NONE, ...caps } })
const history: PersonalFileVersion[] = [
  { id: 13, logicalDocumentId: CHAIN, versionNumber: 3, documentTypeName: 'Identity proof', title: 'x', originalFilename: 'v3.pdf', uploadedAt: '2026-09-20T10:00:00Z', uploadedByEmployeeCode: 'E1', verificationStatus: 'REJECTED', lifecycleState: 'REJECTED', currentVersion: false, supersededAt: null, decidedByEmployeeCode: 'E2', decidedAt: '2026-09-21T10:00:00Z', decisionRemarks: 'illegible scan', entityVersion: 2, capabilities: NONE },
  { id: 12, logicalDocumentId: CHAIN, versionNumber: 2, documentTypeName: 'Identity proof', title: 'x', originalFilename: 'v2.pdf', uploadedAt: '2026-09-10T10:00:00Z', uploadedByEmployeeCode: 'E1', verificationStatus: 'VERIFIED', lifecycleState: 'CURRENT_VERIFIED', currentVersion: true, supersededAt: null, decidedByEmployeeCode: 'E2', decidedAt: '2026-09-11T10:00:00Z', decisionRemarks: null, entityVersion: 4, capabilities: NONE },
  { id: 11, logicalDocumentId: CHAIN, versionNumber: 1, documentTypeName: 'Identity proof', title: 'x', originalFilename: 'v1.pdf', uploadedAt: '2026-09-01T10:00:00Z', uploadedByEmployeeCode: 'E1', verificationStatus: 'VERIFIED', lifecycleState: 'SUPERSEDED', currentVersion: false, supersededAt: '2026-09-11T10:00:00Z', decidedByEmployeeCode: 'E2', decidedAt: '2026-09-02T10:00:00Z', decisionRemarks: null, entityVersion: 8, capabilities: NONE },
]

beforeEach(() => vi.clearAllMocks())

describe('e-Personal File document lifecycle panel', () => {
  it('shows the pending replacement NEXT TO the still-current version and never claims V2 replaced V1', async () => {
    mockApi({ 'GET /v1/employees/42/personal-file': [v2Pending(), v1({}, { replacementPending: true })] })
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    const current = await screen.findByTestId('epf-version-11')
    const pending = screen.getByTestId('epf-version-12')
    expect(within(current).getByText('Current · Verified')).toBeInTheDocument()
    expect(within(pending).getByText('Pending replacement')).toBeInTheDocument()
    expect(screen.getByText(/previous verified version remains the current document/i)).toBeInTheDocument()
    // newest version listed first inside the logical document
    const rows = screen.getAllByTestId(/epf-version-/).map((el) => el.getAttribute('data-testid'))
    expect(rows).toEqual(['epf-version-12', 'epf-version-11'])
  })

  it('renders every lifecycle state with a distinct badge: current, superseded, pending replacement, rejected', async () => {
    const rejected = doc({ id: 14, versionNumber: 4, entityVersion: 1, verificationStatus: 'REJECTED', verified: false, currentVersion: false, lifecycleState: 'REJECTED' })
    const superseded = doc({ id: 10, versionNumber: 0, currentVersion: false, lifecycleState: 'SUPERSEDED', supersededAt: '2026-09-11T00:00:00Z' })
    mockApi({ 'GET /v1/employees/42/personal-file': [rejected, v2Pending(), v1(), superseded] })
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    await screen.findByTestId('epf-version-11')
    for (const label of ['Current · Verified', 'Superseded', 'Pending replacement', 'Rejected']) expect(screen.getAllByText(label).length).toBeGreaterThan(0)
  })

  it('offers actions ONLY from server capabilities - a document with no capabilities has no action buttons', async () => {
    mockApi({ 'GET /v1/employees/42/personal-file': [v1()] })
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    await screen.findByTestId('epf-version-11')
    for (const name of ['Upload New Version', 'Version History', 'Verify', 'Reject', 'Preview', 'Download']) expect(screen.queryByRole('button', { name })).not.toBeInTheDocument()
  })

  it('shows Upload New Version and Version History when the server says so, and Verify/Reject only for a decision-eligible version', async () => {
    mockApi({ 'GET /v1/employees/42/personal-file': [v2Pending({ canVerify: true, canReject: true, canViewVersionHistory: true }), v1({ canUploadReplacement: true, canViewVersionHistory: true })] })
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    const pending = await screen.findByTestId('epf-version-12'); const current = screen.getByTestId('epf-version-11')
    expect(within(pending).getByRole('button', { name: 'Verify' })).toBeInTheDocument(); expect(within(pending).getByRole('button', { name: 'Reject' })).toBeInTheDocument()
    expect(within(pending).queryByRole('button', { name: 'Upload New Version' })).not.toBeInTheDocument()
    expect(within(current).getByRole('button', { name: 'Upload New Version' })).toBeInTheDocument(); expect(within(current).queryByRole('button', { name: 'Verify' })).not.toBeInTheDocument()
  })

  it('verifies with the entity version the server issued (server owns actor, time and supersession)', async () => {
    const post = vi.fn(() => ({}))
    mockApi({ 'GET /v1/employees/42/personal-file': [v2Pending({ canVerify: true, canReject: true })], 'POST /v1/employees/42/personal-file/12/verify': post })
    const user = userEvent.setup()
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    await user.click(await screen.findByRole('button', { name: 'Verify' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/v1/employees/42/personal-file/12/verify', { expectedVersion: 3 }))
  })

  it('rejection requires a reason', async () => {
    mockApi({ 'GET /v1/employees/42/personal-file': [v2Pending({ canVerify: true, canReject: true })], 'POST /v1/employees/42/personal-file/12/reject': {} })
    const user = userEvent.setup()
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    await user.click(await screen.findByRole('button', { name: 'Reject' }))
    const confirm = screen.getByRole('button', { name: 'Confirm rejection' })
    expect(confirm).toBeDisabled()
    await user.type(screen.getByLabelText('Rejection reason'), 'not legible')
    await user.click(confirm)
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/v1/employees/42/personal-file/12/reject', { expectedVersion: 3, reason: 'not legible' }))
  })

  it('uploads a new version as multipart to the replacements route after accepting the privacy notice, carrying only server-required fields', async () => {
    mockApi({ 'GET /v1/employees/42/personal-file': [v1({ canUploadReplacement: true })], 'GET /v1/employees/42/personal-file/privacy-notice': { version: 'P3-1', noticeText: 'Test notice', contactText: 'test@example.invalid' }, 'POST /v1/employees/42/personal-file/privacy-notice/acknowledgements': { acknowledgementId: '22222222-2222-2222-2222-222222222222' }, 'POST /v1/employees/42/personal-file/11/replacements': {} })
    const user = userEvent.setup()
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    await user.click(await screen.findByRole('button', { name: 'Upload New Version' }))
    await user.upload(screen.getByLabelText('New version file'), new File(['%PDF-1.4'], 'new.pdf', { type: 'application/pdf' }))
    const submit = screen.getByRole('button', { name: 'Submit new version' })
    expect(submit).toBeDisabled()
    await user.click(screen.getByLabelText('Accept privacy notice'))
    expect(submit).toBeEnabled()
    await user.click(submit)
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalled())
    const [url, form] = vi.mocked(apiClient.post).mock.calls.find(([url]) => url.endsWith('/replacements')) as unknown as [string, FormData]
    expect(url).toBe('/v1/employees/42/personal-file/11/replacements')
    expect([...form.keys()].sort()).toEqual(['expectedVersion', 'file', 'privacyAcknowledgementId'])
    expect(form.get('expectedVersion')).toBe('7')
    expect(form.get('privacyAcknowledgementId')).toBe('22222222-2222-2222-2222-222222222222')
  })

  it('a stale/conflicting decision shows the server message and reloads the list', async () => {
    let listCalls = 0
    mockApi({ 'GET /v1/employees/42/personal-file': () => { listCalls += 1; return [v2Pending({ canVerify: true })] }, 'POST /v1/employees/42/personal-file/12/verify': apiError(409, 'PERSONAL_FILE_STALE_DECISION') })
    const user = userEvent.setup()
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    await user.click(await screen.findByRole('button', { name: 'Verify' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(/STALE_DECISION|changed|conflict/i)
    await waitFor(() => expect(listCalls).toBeGreaterThan(1))
  })

  it('version history lists versions in the server order with state badges and HR decision detail only when provided', async () => {
    mockApi({ 'GET /v1/employees/42/personal-file/11/versions': history, 'GET /v1/employees/42/personal-file': [v1({ canViewVersionHistory: true })] })   // most specific route first (mockApi matches by substring)
    const user = userEvent.setup()
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    await user.click(await screen.findByRole('button', { name: 'Version History' }))
    const panel = await screen.findByLabelText('Version history')
    const items = await within(panel).findAllByTestId(/epf-history-/)
    expect(items.map((i) => i.getAttribute('data-testid'))).toEqual(['epf-history-3', 'epf-history-2', 'epf-history-1'])
    expect(within(items[0]).getByText('Rejected')).toBeInTheDocument(); expect(within(items[1]).getByText('Current · Verified')).toBeInTheDocument(); expect(within(items[2]).getByText('Superseded')).toBeInTheDocument()
    expect(within(items[0]).getByText(/illegible scan/)).toBeInTheDocument()
  })

  it('shows an error state when the list is not permitted, instead of guessing at authority', async () => {
    mockApi({ 'GET /v1/employees/42/personal-file': apiError(403, 'forbidden') })
    renderWithProviders(<PersonalFileDocumentsPanel employeeId={42} />)
    expect(await screen.findByText(/Could not load the e-Personal File documents/)).toBeInTheDocument()
  })
})
