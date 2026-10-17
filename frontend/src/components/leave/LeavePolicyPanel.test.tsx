import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeavePolicyPanel } from './LeavePolicyPanel'
import { LeavePolicyFields, LeavePolicyInfo } from './LeavePolicyFields'
import { buildCategoryDetails, friendlyReason, missingRequired, splitReason } from '../../lib/leavePolicy'
import type { LeaveApplicationResponse, LeavePolicyCategory, LeavePolicyField } from '../../types/api'

let permissions: string[] = []
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)), hasRole: () => false }) }))

const base = { id: 70, employeeId: 5, employeeCode: 'EMP-5', leaveTypeId: 3, leaveTypeCode: 'PATERNITY', startDate: '2027-03-01', endDate: '2027-03-15', totalDays: 15, reason: 'birth', status: 'PENDING_APPROVAL',
  accountingMode: 'NON_DEBIT', payConsequence: 'PAID', payrollIntegrationPending: false, policyClause: 'Policy 4.2.4(a)', personnelClearanceRequired: false, personnelCleared: false } as unknown as LeaveApplicationResponse
const view = (status: 'PENDING' | 'VERIFIED' | null) => ({
  requirements: [{ evidenceType: 'BIRTH_CERTIFICATE', description: 'Certificate of the child date of birth', requiredAt: 'SANCTION', satisfied: status !== null }],
  attached: status ? [{ id: 4, applicationId: 70, evidenceType: 'BIRTH_CERTIFICATE', documentId: 9, submittedBy: 5, verificationStatus: status, verifiedBy: null, remarks: null }] : [],
})

beforeEach(() => { vi.clearAllMocks(); permissions = [] })

describe('Leave policy panel', () => {
  it('renders nothing (and asks for nothing) for an application that predates the policy layer', () => {
    renderWithProviders(<LeavePolicyPanel application={{ ...base, accountingMode: null }} mode="self" />)
    expect(screen.queryByTestId('leave-policy-panel')).not.toBeInTheDocument()
    expect(vi.mocked(apiClient.get)).not.toHaveBeenCalled()
  })

  it('shows the accounting and pay consequence in plain words and lists the missing document with an upload control for the applicant', async () => {
    mockApi({ 'GET /leave-applications/70/evidence': view(null) })
    renderWithProviders(<LeavePolicyPanel application={base} mode="self" />)
    expect(await screen.findByText(/Special leave - no balance is debited/)).toBeInTheDocument()
    expect(screen.getByText('Full pay (leave salary)')).toBeInTheDocument()
    expect(await screen.findByText('missing')).toBeInTheDocument()
    expect(screen.getByLabelText(/Upload Child/)).toBeInTheDocument()
  })

  it('uploads the chosen file as the named evidence (multipart) and never offers verification to the applicant', async () => {
    const user = userEvent.setup()
    mockApi({ 'GET /leave-applications/70/evidence': view(null), 'POST /leave-applications/70/evidence/upload': {} })
    renderWithProviders(<LeavePolicyPanel application={base} mode="self" />)
    const input = await screen.findByLabelText(/Upload Child/)
    await user.upload(input, new File(['x'], 'birth.pdf', { type: 'application/pdf' }))
    await user.click(screen.getByRole('button', { name: 'Upload' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalled())
    const [url, form] = vi.mocked(apiClient.post).mock.calls[0]
    expect(url).toBe('/leave-applications/70/evidence/upload')
    expect((form as FormData).get('evidenceType')).toBe('BIRTH_CERTIFICATE')
    expect(screen.queryByRole('button', { name: 'Verify' })).not.toBeInTheDocument()
  })

  it('offers Verify / Reject to a reviewer holding the permission - Reject needs remarks - and hides them otherwise', async () => {
    const user = userEvent.setup()
    permissions = ['LEAVE_EVIDENCE_VERIFY']
    mockApi({ 'GET /leave-applications/70/evidence': view('PENDING'), 'POST /leave-applications/70/evidence/4/verification': {} })
    renderWithProviders(<LeavePolicyPanel application={base} mode="reviewer" />)
    expect(await screen.findByRole('button', { name: 'Verify' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reject' })).toBeDisabled()
    await user.click(screen.getByRole('button', { name: 'Verify' }))
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/leave-applications/70/evidence/4/verification', { approved: true, remarks: null }))
  })

  it('hides the verification actions from a reviewer without the permission', async () => {
    mockApi({ 'GET /leave-applications/70/evidence': view('PENDING') })
    renderWithProviders(<LeavePolicyPanel application={base} mode="reviewer" />)
    expect(await screen.findByText('PENDING')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Verify' })).not.toBeInTheDocument()
  })

  it('shows the Personnel clearance form only to the holder of that permission while clearance is pending', async () => {
    const user = userEvent.setup()
    permissions = ['LEAVE_PERSONNEL_CLEARANCE']
    const app = { ...base, abroadVisit: true, personnelClearanceRequired: true, personnelCleared: false }
    mockApi({ 'GET /leave-applications/70/evidence': { requirements: [], attached: [] }, 'POST /leave-applications/70/personnel-clearance': {} })
    renderWithProviders(<LeavePolicyPanel application={app} mode="reviewer" />)
    expect(await screen.findByText(/Personnel clearance pending/)).toBeInTheDocument()
    const record = screen.getByRole('button', { name: 'Record clearance' })
    expect(record).toBeDisabled()
    await user.type(screen.getByLabelText('Personnel finding'), 'No vigilance case pending')
    await user.click(record)
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/leave-applications/70/personnel-clearance', { remarks: 'No vigilance case pending' }))
  })

  it('lets the applicant record rejoining only for a sanctioned leave that has resumption documents', async () => {
    const user = userEvent.setup()
    const app = { ...base, status: 'APPROVED', leaveTypeCode: 'EDUCATIONAL' }
    mockApi({ 'GET /leave-applications/70/evidence': { requirements: [{ evidenceType: 'STUDY_REPORT', description: 'Report', requiredAt: 'RESUMPTION', satisfied: true }], attached: [] }, 'POST /leave-applications/70/resumption': {} })
    renderWithProviders(<LeavePolicyPanel application={app} mode="self" />)
    const button = await screen.findByRole('button', { name: 'Record rejoining' })
    expect(button).toBeDisabled()
    await user.type(screen.getByLabelText('Date of rejoining duty'), '2027-06-01')
    await user.click(button)
    await waitFor(() => expect(vi.mocked(apiClient.post)).toHaveBeenCalledWith('/leave-applications/70/resumption', { actualResumptionDate: '2027-06-01' }))
  })
})

const category: LeavePolicyCategory = { leaveTypeId: 3, code: 'CCL', name: 'Child Care Leave', applicable: true, reasonCode: null, message: null, accountingMode: 'NON_DEBIT', payConsequence: 'PAID', payrollIntegrationPending: false,
  entitlement: null, limits: 'min 15 days per spell; max 3 spells per year', usage: 'used 15 this year, 15 in service; remaining in service 715', sourceClause: 'Policy 4.2.4(b)', policyNote: null, authorityConfirmed: true,
  fields: [], documents: ['CHILD_ILLNESS_EVIDENCE (submission)'] }

describe('Leave policy category information and fields', () => {
  it('shows entitlement / usage / limits / pay / documents for a non-balance category without inventing a balance', () => {
    renderWithProviders(<LeavePolicyInfo category={category} />)
    expect(screen.getByText(/min 15 days per spell/)).toBeInTheDocument()
    expect(screen.getByText(/remaining in service 715/)).toBeInTheDocument()
    expect(screen.getByText('Special leave - no balance is debited')).toBeInTheDocument()
    expect(screen.getByText(/Evidence of the child/)).toBeInTheDocument()
    expect(screen.queryByText(/balance:/i)).not.toBeInTheDocument()
  })

  it('warns when the competent authority is not yet defined and when Payroll integration is pending', () => {
    renderWithProviders(<LeavePolicyInfo category={{ ...category, authorityConfirmed: false, payrollIntegrationPending: true }} />)
    expect(screen.getByText(/Competent authority not yet defined/)).toBeInTheDocument()
    expect(screen.getByText('Payroll integration pending')).toBeInTheDocument()
  })

  it('renders the backend-described fields and reports changes', async () => {
    const user = userEvent.setup()
    const fields: LeavePolicyField[] = [
      { key: 'ground', label: 'Ground for Special Casual Leave', type: 'select', required: true, options: ['SPORTS_EVENTS', 'ELECTIONS'] },
      { key: 'extremeSituation', label: 'Extreme situation', type: 'boolean', required: false, options: [] },
    ]
    const changes: [string, unknown][] = []
    renderWithProviders(<LeavePolicyFields fields={fields} values={{}} employeeId={5} onChange={(k, v) => changes.push([k, v])} />)
    await user.selectOptions(screen.getByLabelText(/Ground for Special Casual Leave/), 'ELECTIONS')
    await user.click(screen.getByLabelText(/Extreme situation/))
    expect(changes).toEqual([['ground', 'ELECTIONS'], ['extremeSituation', true]])
  })
})

describe('leave policy helpers', () => {
  const fields: LeavePolicyField[] = [
    { key: 'deliveryDate', label: 'Delivery', type: 'date', required: true, options: [] },
    { key: 'childDependentId', label: 'Child', type: 'child', required: true, options: [] },
    { key: 'extremeSituation', label: 'Extreme', type: 'boolean', required: false, options: [] },
  ]
  it('builds details from the described fields only, dropping empty values and unchecked booleans', () => {
    expect(buildCategoryDetails(fields, { deliveryDate: '2027-03-01', childDependentId: '12', extremeSituation: false, stray: 'x' })).toEqual({ deliveryDate: '2027-03-01', childDependentId: 12 })
    expect(buildCategoryDetails(fields, {})).toBeNull()
    expect(missingRequired(fields, { deliveryDate: '2027-03-01' })).toEqual(['Child'])
  })
  it('translates stable reason codes to business wording and splits the backend "CODE: text" message', () => {
    expect(friendlyReason('CAREER_LIMIT_EXCEEDED', 'raw')).toMatch(/entire service/)
    expect(friendlyReason('UNKNOWN', 'raw text')).toBe('raw text')
    expect(splitReason('SPELL_EXCEEDS_MAXIMUM: At most 15 days')).toEqual({ code: 'SPELL_EXCEEDS_MAXIMUM', text: 'At most 15 days' })
    expect(splitReason('plain message')).toEqual({ code: null, text: 'plain message' })
  })
})
