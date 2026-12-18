import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { mockApi } from '../../../test/mockApi'
import { renderWithProviders } from '../../../test/renderWithProviders'
import type { FunctionalRoleAssignmentResponse, FunctionalRoleMasterResponse } from '../../../types/api'
import { FunctionalRolesMasterPage } from './FunctionalRolesMasterPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../../../components/common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

const role = (code: string, postAuthority = false, active = true): FunctionalRoleMasterResponse => ({
  id: code, roleCode: code, roleName: code, roleCategory: 'FUNCTIONAL', hasFinancialDelegation: false,
  hasAdministrativeDelegation: true, active, createdAt: '2026-12-18T00:00:00Z', managedThroughPostAuthority: postAuthority,
})
const roles = [
  ...['MANAGING_DIRECTOR', 'DIRECTOR', 'DIRECTOR_FINANCE', 'HOD', 'REGIONAL_MANAGER', 'DPC_MANAGER'].map(code => role(code, true)),
  ...['CHIEF_VIGILANCE_OFFICER', 'CISO', 'CPIO', 'FAA', 'VIGILANCE_OFFICER', 'ZONAL_MGR'].map(code => role(code)),
  role('INACTIVE_ROLE', false, false),
]
const assignment = (code: string, postAuthority: boolean, active = true): FunctionalRoleAssignmentResponse => ({
  id: `${code}-${active}`, roleId: code, roleCode: code, roleName: code, roleCategory: 'FUNCTIONAL',
  employeeId: 42, employeeCode: 'EXT-0001', employeeName: `${code} officer`, designationTitle: 'Officer',
  departmentId: null, departmentName: null, officeId: null, officeName: null, zoneCode: null,
  officeOrderRef: 'ORDER/1', orderDate: '2026-12-18', validFrom: '2026-12-18', validTo: active ? null : '2026-12-18',
  isPrimaryRole: false, active, createdAt: '2026-12-18T00:00:00Z', managedThroughPostAuthority: postAuthority,
})

beforeEach(() => {
  vi.clearAllMocks()
  mockApi({
    'GET /v1/master/functional-roles/assignments': (config?: { params?: Record<string, unknown> }) => {
      const rows = [assignment('HOD', true), assignment('DIRECTOR', true, false), assignment('CISO', false)]
      return config?.params?.activeOnly ? rows.filter(row => row.active) : rows
    },
    'GET /v1/master/functional-roles': roles,
    'GET /employees': { content: [] },
    'GET /v1/offices': { content: [] },
  })
})

describe('Functional role and post authority separation', () => {
  it('offers only active concurrent roles for new assignments', async () => {
    const user = userEvent.setup()
    renderWithProviders(<FunctionalRolesMasterPage />)
    await user.click(screen.getByRole('button', { name: 'Assign Concurrent Role' }))
    const select = await screen.findByLabelText('Functional Role')
    await screen.findByRole('option', { name: 'CISO (CISO)' })
    const values = within(select).getAllByRole('option').map(option => (option as HTMLOptionElement).value)
    expect(values).toEqual(['', 'CHIEF_VIGILANCE_OFFICER', 'CISO', 'CPIO', 'FAA', 'VIGILANCE_OFFICER', 'ZONAL_MGR'])
    expect(screen.queryByText('Concerned Department *')).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Post Authority Management' })).toHaveAttribute('href', '/pims/post-management/authority')
  })

  it('keeps legacy post assignments out of active concurrent incumbents and summary', async () => {
    renderWithProviders(<FunctionalRolesMasterPage />)
    expect(await screen.findByText(/CISO officer/)).toBeInTheDocument()
    expect(screen.queryByText(/HOD officer/)).not.toBeInTheDocument()
    expect(screen.queryByText('HOD')).not.toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Relieve / End Tenure' })).toHaveLength(1)
  })

  it('preserves active and relieved post assignment records in read-only history', async () => {
    const user = userEvent.setup()
    renderWithProviders(<FunctionalRolesMasterPage />)
    await user.click(screen.getByRole('button', { name: 'Post Authority History' }))
    expect(await screen.findByText(/HOD officer/)).toBeInTheDocument()
    expect(await screen.findByText(/DIRECTOR officer/)).toBeInTheDocument()
    expect(screen.queryByText(/CISO officer/)).not.toBeInTheDocument()
    expect(screen.getByText('Legacy entry (active)')).toBeInTheDocument()
    expect(screen.getByText('Legacy entry (relieved)')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Relieve / End Tenure' })).not.toBeInTheDocument()
    expect(apiClient.get).toHaveBeenCalledWith('/v1/master/functional-roles/assignments', { params: { activeOnly: false } })
    expect(apiClient.patch).not.toHaveBeenCalled()
    expect(apiClient.post).not.toHaveBeenCalled()
  })

  it('identifies post authority definitions without removing the catalogue', async () => {
    const user = userEvent.setup()
    renderWithProviders(<FunctionalRolesMasterPage />)
    await user.click(screen.getByRole('button', { name: 'Role Definitions' }))
    const row = (await screen.findAllByText('HOD'))[0].closest('tr')!
    expect(within(row).getByRole('link', { name: 'Post Authority Management' })).toHaveAttribute('href', '/pims/post-management/authority')
    expect(screen.getAllByText('Functional & Statutory Roles').length).toBeGreaterThan(1)
  })
})
