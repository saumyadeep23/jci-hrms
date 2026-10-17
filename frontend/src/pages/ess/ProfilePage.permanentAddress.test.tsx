import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderWithProviders } from '../../test/renderWithProviders'
import { apiClient } from '../../api/client'
import { ProfilePage } from './ProfilePage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), put: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ employeeId: 1, me: { employeeId: 1, roles: [], permissions: [] } }) }))

const address = (addressType: string) => ({ id: addressType === 'PRESENT' ? 1 : 2, employeeId: 1, addressType, addressLine1: `${addressType} Road`, addressLine2: null, postOffice: null, policeStation: null, city: 'Delhi', district: 'Delhi', state: 'Delhi', pinCode: '110001' })
beforeEach(() => {
 vi.clearAllMocks()
 vi.mocked(apiClient.get).mockImplementation(async (url: string) => {
   if (String(url).includes('permanent-address-change-requests')) return { data: [{ id: 5, requestNumber: 'PACR-5', status: 'PENDING' }] }
   if (String(url).includes('/addresses')) return { data: [address('PRESENT'), address('PERMANENT'), address('COMMUNICATION')] }
   if (String(url).includes('bank-accounts') || String(url).includes('functional-roles')) return { data: [] }
   return { data: { id: 1, firstName: 'Test', lastName: 'Employee', fullName: 'Test Employee', employeeCode: 'T-1', status: 'ACTIVE', personalEmail: 'test@example.com', phone: '9876543210', dateOfJoining: '2020-01-01', dateOfBirth: '1990-01-01', gender: 'FEMALE', maritalStatus: 'SINGLE', nationality: 'Indian', panNumber: 'ABCDE1234F', departmentName: 'HR', designationTitle: 'Officer', geofenceExempted: false } }
 })
})
describe('Permanent-address governed request interaction', () => {
 it('shows the authoritative address and opens a separate governed request, not a direct address write', async () => {
   const user=userEvent.setup(); renderWithProviders(<ProfilePage />)
   expect(await screen.findByText(/PERMANENT Road/)).toBeInTheDocument()
   await user.click(screen.getByRole('button',{name:/request permanent change/i}))
   expect(screen.getByText(/remains unchanged until Personnel approves/i)).toBeInTheDocument()
   expect(screen.getByText('PACR-5: PENDING')).toBeInTheDocument()
   expect(apiClient.put).not.toHaveBeenCalled()
 })
})
