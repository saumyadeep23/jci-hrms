import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { apiError, mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { LeavePolicyGovernancePage } from './LeavePolicyGovernancePage'
import type { PolicyCatalogEntry, PolicyProposal, PolicyRule, PolicyRuleVersion } from '../../types/api'

let permissions: string[] = []
const show = vi.fn()
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ hasPermission: (...p: string[]) => p.some((x) => permissions.includes(x)), hasRole: () => false }) }))
vi.mock('../../components/common/ToastProvider', () => ({ useToast: () => ({ show }) }))

const version = (v: number, over: Partial<PolicyRuleVersion> = {}): PolicyRuleVersion => ({
  ruleKey: 'PATERNITY:REGULAR', leaveTypeCode: 'PATERNITY', leaveTypeName: 'Paternity Leave', employmentCategory: 'REGULAR', version: v, effectiveFrom: '2000-01-01', effectiveTo: null, status: 'ACTIVE', lifecycle: 'ACTIVE',
  parameters: [{ key: 'MAX_SPELL_DAYS', label: 'Maximum spell (days)', group: 'Spell / Frequency Limits', description: 'Most days a single application may cover.', value: 15, editable: true }],
  sourceClause: 'Policy 4.2.4(a)', origin: 'MIGRATION_SEED', proposalRef: null, proposedBy: null, approvedBy: null, approvedAt: null, ...over,
})
const rule = (over: Partial<PolicyRule> = {}): PolicyRule => ({ ruleKey: 'PATERNITY:REGULAR', leaveTypeCode: 'PATERNITY', leaveTypeName: 'Paternity Leave', employmentCategory: 'REGULAR', scope: 'JCI-wide / REGULAR employees',
  current: version(1), future: [], openProposal: false, ...over })
const proposal = (over: Partial<PolicyProposal> = {}): PolicyProposal => ({ proposalRef: 'LPC-2026-000001', ruleKey: 'PATERNITY:REGULAR', leaveTypeCode: 'PATERNITY', employmentCategory: 'REGULAR', status: 'PROPOSED', baseVersion: 1, proposedVersion: 2,
  changes: [{ key: 'MAX_SPELL_DAYS', label: 'Maximum spell (days)', currentValue: 15, proposedValue: 10 }], effectiveFrom: '2041-06-03', reason: 'Circular revises the spell', reference: 'JCI/HR/CIR/1',
  proposedBy: 'EMP-MAKER', proposedAt: '2026-09-21T10:00:00Z', decidedBy: null, decidedAt: null, decisionRemarks: null, resultingVersion: null, ...over })
const entry = (over: Partial<PolicyCatalogEntry>): PolicyCatalogEntry => ({ key: 'K', name: 'N', category: 'CODE_INVARIANT', disposition: 'CODE_INVARIANT', group: 'System Control', editable: false, versioned: false, effectiveDated: false, source: 's', rationale: 'r', businessConfirmationRequired: false, ...over })

beforeEach(() => { vi.clearAllMocks(); permissions = [] })

describe('Leave policy Rules & Configuration page', () => {
  it('shows current value, version, effective date and the future-version indicator; a viewer gets no propose control', async () => {
    permissions = ['LEAVE_POLICY_VIEW']
    mockApi({ 'GET /leave-policy-governance/rules': [rule({ future: [version(2, { lifecycle: 'FUTURE_EFFECTIVE', effectiveFrom: '2041-06-03', origin: 'GOVERNED_CHANGE', proposalRef: 'LPC-2026-000001', approvedBy: 'EMP-CHECKER', parameters: [{ key: 'MAX_SPELL_DAYS', label: 'Maximum spell (days)', group: 'Spell / Frequency Limits', description: '', value: 10, editable: true }] })] })] })
    renderWithProviders(<LeavePolicyGovernancePage />)
    expect(await screen.findByText(/Paternity Leave/)).toBeInTheDocument()
    expect(screen.getByText('v1 ACTIVE')).toBeInTheDocument()
    expect(screen.getByText('Future v2 from 2041-06-03')).toBeInTheDocument()
    expect(screen.getAllByText('Maximum spell (days)')).toHaveLength(2)                                                 // current version and the approved future version
    expect(screen.getByText('15')).toBeInTheDocument(); expect(screen.getByText('10')).toBeInTheDocument()
    expect(screen.getByText(/Seeded by migration/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Propose change' })).not.toBeInTheDocument()
  })

  it('lets a maker preview a prospective change and only then submit it for approval', async () => {
    permissions = ['LEAVE_POLICY_VIEW', 'LEAVE_POLICY_PROPOSE']
    const preview = { ruleKey: 'PATERNITY:REGULAR', category: 'GOVERNED_CONFIGURATION', scope: 'JCI-wide / REGULAR employees', valid: true, issues: [], changes: [{ key: 'MAX_SPELL_DAYS', label: 'Maximum spell (days)', currentValue: 15, proposedValue: 10 }],
      currentVersion: 1, currentEffectiveFrom: '2000-01-01', currentEffectiveTo: null, proposedVersion: 2, proposedEffectiveFrom: '2041-06-03', prospective: true, historicalRecalculation: false, note: 'Prospective only' }
    mockApi({ 'GET /leave-policy-governance/rules': [rule()], 'POST /leave-policy-governance/preview': preview, 'POST /leave-policy-governance/proposals': proposal() })
    const user = userEvent.setup()
    renderWithProviders(<LeavePolicyGovernancePage />)
    await user.click(await screen.findByRole('button', { name: 'Propose change' }))
    const submit = screen.getByRole('button', { name: 'Submit for approval' })
    expect(submit).toBeDisabled()

    await user.type(screen.getByLabelText('New value'), '10')
    await user.type(screen.getByLabelText(/Effective from/), '03-06-2041')
    await user.type(screen.getByLabelText('Reference'), 'JCI/HR/CIR/1')
    await user.type(screen.getByLabelText('Reason'), 'Circular revises the spell')
    expect(submit).toBeDisabled()                                                                                    // not previewed yet
    await user.click(screen.getByRole('button', { name: 'Preview' }))
    expect(await screen.findByTestId('policy-preview')).toHaveTextContent('Historical recalculation: No')
    expect(screen.getByTestId('policy-preview')).toHaveTextContent('Valid - ready to submit')
    await waitFor(() => expect(submit).toBeEnabled())

    await user.click(submit)
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-policy-governance/proposals', { ruleKey: 'PATERNITY:REGULAR', changes: { MAX_SPELL_DAYS: 10 }, effectiveFrom: '2041-06-03', reason: 'Circular revises the spell', reference: 'JCI/HR/CIR/1' }))
    await waitFor(() => expect(show).toHaveBeenCalledWith(expect.objectContaining({ tone: 'success' })))
  })

  it('shows the server-side validation refusal instead of accepting the change', async () => {
    permissions = ['LEAVE_POLICY_VIEW', 'LEAVE_POLICY_PROPOSE']
    mockApi({ 'GET /leave-policy-governance/rules': [rule()], 'POST /leave-policy-governance/preview': apiError(400, 'VALUE_OUT_OF_RANGE: Maximum spell (days) must be between 1 and 3650') })
    const user = userEvent.setup()
    renderWithProviders(<LeavePolicyGovernancePage />)
    await user.click(await screen.findByRole('button', { name: 'Propose change' }))
    await user.type(screen.getByLabelText('New value'), '99999')
    await user.type(screen.getByLabelText(/Effective from/), '03-06-2041')
    await user.click(screen.getByRole('button', { name: 'Preview' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('VALUE_OUT_OF_RANGE')
    expect(screen.getByRole('button', { name: 'Submit for approval' })).toBeDisabled()
  })

  it('gives a checker the old-versus-proposed comparison and approve / reject (reject needs remarks); a non-checker sees no decision controls', async () => {
    permissions = ['LEAVE_POLICY_VIEW', 'LEAVE_POLICY_APPROVE']
    mockApi({ 'GET /leave-policy-governance/rules': [rule()], 'GET /leave-policy-governance/proposals': [proposal()], 'POST /leave-policy-governance/proposals/LPC-2026-000001/approve': proposal({ status: 'APPROVED', decidedBy: 'EMP-CHECKER', resultingVersion: 2 }),
      'POST /leave-policy-governance/proposals/LPC-2026-000001/reject': proposal({ status: 'REJECTED', decidedBy: 'EMP-CHECKER' }) })
    const user = userEvent.setup()
    renderWithProviders(<LeavePolicyGovernancePage />)
    await user.click(screen.getByRole('button', { name: 'Proposals & Approvals' }))
    expect(await screen.findByText(/LPC-2026-000001/)).toBeInTheDocument()
    const comparison = screen.getByRole('table', { name: 'Old versus proposed values' })
    expect(comparison).toHaveTextContent('15')
    expect(comparison).toHaveTextContent('10')
    expect(screen.getByText(/Proposed by EMP-MAKER/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reject' })).toBeDisabled()
    await user.type(screen.getByLabelText('Remarks for LPC-2026-000001'), 'Not authorised')
    await user.click(screen.getByRole('button', { name: 'Reject' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-policy-governance/proposals/LPC-2026-000001/reject', { remarks: 'Not authorised' }))
    await user.click(screen.getByRole('button', { name: 'Approve' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/leave-policy-governance/proposals/LPC-2026-000001/approve', { remarks: 'Not authorised' }))
  })

  it('offers no decision controls to a viewer who is not a checker', async () => {
    permissions = ['LEAVE_POLICY_VIEW', 'LEAVE_POLICY_PROPOSE']
    mockApi({ 'GET /leave-policy-governance/proposals': [proposal()] })
    const user = userEvent.setup()
    renderWithProviders(<LeavePolicyGovernancePage />)
    await user.click(screen.getByRole('button', { name: 'Proposals & Approvals' }))
    expect(await screen.findByText(/LPC-2026-000001/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Approve' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reject' })).not.toBeInTheDocument()
  })

  it('presents code invariants as SYSTEM CONTROL / READ ONLY with no edit controls', async () => {
    permissions = ['LEAVE_POLICY_VIEW']
    mockApi({ 'GET /leave-policy-governance/catalog': [
      entry({ key: 'APPEND_ONLY_LEDGER', name: 'Append-only Leave ledger' }),
      entry({ key: 'CL_ANNUAL_ENTITLEMENT', name: 'Casual Leave annual entitlement (8)', category: 'GOVERNED_CONFIGURATION', disposition: 'READ_ONLY_POLICY_VALUE', businessConfirmationRequired: true }),
      entry({ key: 'MAX_SPELL_DAYS', name: 'Maximum spell (days)', category: 'GOVERNED_CONFIGURATION', disposition: 'CONFIGURABLE_NOW', editable: true }),
    ] })
    const user = userEvent.setup()
    renderWithProviders(<LeavePolicyGovernancePage />)
    await user.click(screen.getByRole('button', { name: 'System Controls (read only)' }))
    expect(await screen.findByText('SYSTEM CONTROL / READ ONLY')).toBeInTheDocument()
    expect(screen.getByText('Append-only Leave ledger')).toBeInTheDocument()
    expect(screen.getByText('Business confirmation required')).toBeInTheDocument()
    expect(screen.queryByText('Maximum spell (days)')).not.toBeInTheDocument()          // editable settings live under Governed Settings, not here
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /edit|disable|toggle|save/i })).not.toBeInTheDocument()
  })

  it('lists the audit trail with maker, checker, old and new values', async () => {
    permissions = ['LEAVE_POLICY_VIEW']
    mockApi({ 'GET /leave-policy-governance/audit': [{ proposalRef: 'LPC-2026-000001', ruleKey: 'PATERNITY:REGULAR', category: 'GOVERNED_CONFIGURATION', action: 'APPROVED', statusAfter: 'APPROVED', previousVersion: 1, newVersion: 2,
      previousSnapshot: { MAX_SPELL_DAYS: 15 }, newSnapshot: { MAX_SPELL_DAYS: 10 }, changedFields: ['MAX_SPELL_DAYS'], effectiveFrom: '2041-06-03', proposedBy: 'EMP-MAKER', proposedAt: '2026-09-21T10:00:00Z', decidedBy: 'EMP-CHECKER',
      actionAt: '2026-09-21T11:00:00Z', reason: 'Circular', reference: 'JCI/HR/CIR/1', scope: 'JCI-wide / REGULAR employees', correlationId: 'LPC-2026-000001' }] })
    const user = userEvent.setup()
    renderWithProviders(<LeavePolicyGovernancePage />)
    await user.click(screen.getByRole('button', { name: 'Audit Trail' }))
    expect(await screen.findByText('EMP-MAKER / EMP-CHECKER')).toBeInTheDocument()
    expect(screen.getByText(/MAX_SPELL_DAYS: 15/)).toBeInTheDocument()
  })
})
