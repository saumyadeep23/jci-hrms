import { beforeEach, describe, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { ExternalOfficerOnboardingPanel } from './ExternalOfficerOnboardingPanel'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('./DocumentUploadField', () => ({ DocumentUploadField: ({ label, onUploaded }: { label: string; onUploaded: (file: { fileS3Key: string }) => void }) => <button type="button" onClick={() => onUploaded({ fileS3Key: 'verified/proof.pdf' })}>{label}</button> }))

const cvo = { id: 'cvo-role', roleCode: 'CHIEF_VIGILANCE_OFFICER', roleName: 'CVO', active: true, managedThroughPostAuthority: false }
beforeEach(() => {
  vi.clearAllMocks()
  mockApi({
    'GET /departments': { content: [{ id: 1, name: 'Vigilance' }] },
    'GET /designations': { content: [{ id: 1, title: 'Director' }] },
    'GET /v1/offices': { content: [{ id: 1, name: 'Head Office' }] },
    'GET /v1/masters/grade-scales': [{ scaleCode: 'E9' }],
    'GET /v1/master/functional-roles': [cvo, { id: 'hod', roleCode: 'HOD', roleName: 'HoD', active: true, managedThroughPostAuthority: true }],
    'GET /v1/post-management/lookups/posts': { content: [{ id: 9, title: 'MD', businessPostCode: 'HO-MD' }] },
    'GET /onboarding/external-officers': [],
    'GET /employees': { content: [{ id: 2, employeeCode: 'VO-1', fullName: 'Vigilance Officer' }] },
    'GET /onboarding/reporting-authorities': [],
    'POST /onboarding/external-officers': { employeeId: 10, employeeCode: 'EXT-0001', employeeName: 'External Officer' },
    'POST /onboarding/reporting-authorities': {},
  })
})

describe('External-officer onboarding', () => {
  it('creates an external CVO with verified official email and no recruitment or salary fields', async () => {
    const user = userEvent.setup()
    renderWithProviders(<ExternalOfficerOnboardingPanel />)
    await screen.findByRole('option', { name: 'CVO' })
    for (const [label, value] of [
      ['First name', 'External'], ['Last name', 'Officer'], ['Date of birth', '1970-01-01'], ['PAN', 'ABCDE1234F'],
      ['Contact number', '9999999999'], ['Parent organisation', 'Parent CPSE'], ['Substantive designation', 'Director'],
      ['Login email', 'director@parent.gov.in'], ['Charge appointment order reference', 'ORDER/1'],
      ['Appointment order date', '2026-12-17'],
      ['Charge commencement', '2026-12-18'], ['Reimbursement bank', 'Bank'], ['Branch', 'Kolkata'],
      ['Account number', '123456789'], ['IFSC', 'ABCD0000001'],
    ]) fireEvent.change(screen.getByLabelText(new RegExp(`^${label}`)), { target: { value } })
    for (const [label, value] of [['Gender', 'MALE'], ['Marital status', 'MARRIED'], ['JCI department', '1'], ['JCI designation', '1'], ['JCI office', '1'], ['Functional role', 'cvo-role'], ['Authorised TA/DA', 'E9']])
      await user.selectOptions(screen.getByLabelText(new RegExp(`^${label}`)), value)
    await user.click(screen.getByLabelText(/I have verified/))
    await user.click(screen.getByLabelText(/Bank details verified/))
    await user.click(screen.getByRole('button', { name: 'Charge appointment order *' }))
    await user.click(screen.getByRole('button', { name: 'Bank proof *' }))
    await user.click(screen.getByRole('button', { name: 'Create External Officer & Charge' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/onboarding/external-officers', expect.objectContaining({
      officialEmail: 'director@parent.gov.in', parentEmailVerified: true, functionalRoleId: 'cvo-role', postId: null,
      bankVerified: true, orderDocument: 'verified/proof.pdf', tadaScaleCode: 'E9',
    })))
    expect(await screen.findByText(/Created EXT-0001/)).toBeInTheDocument()
    expect(screen.queryByLabelText(/CPF|Basic pay|Recruitment year/)).not.toBeInTheDocument()
  })
  it('maps VO reporting to CVO separately from tour sanction', async () => {
    const user = userEvent.setup()
    renderWithProviders(<ExternalOfficerOnboardingPanel />)
    await user.click(screen.getByRole('button', { name: 'Reporting Authority' }))
    await user.selectOptions(await screen.findByLabelText('Officer who reports *'), '2')
    await user.selectOptions(screen.getByLabelText('Reporting functional role *'), 'cvo-role')
    fireEvent.change(screen.getByLabelText('Effective from *'), { target: { value: '2026-12-18' } })
    fireEvent.change(screen.getByLabelText('Order reference *'), { target: { value: 'VO/CVO/1' } })
    await user.click(screen.getByRole('button', { name: 'Save Reporting Authority' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/onboarding/reporting-authorities', expect.objectContaining({ employeeId: 2, purpose: 'REPORTING', roleId: 'cvo-role', postId: null })))
    expect(screen.getByRole('option', { name: 'External Officer Tour Sanction Authority' })).toBeInTheDocument()
  })
})
