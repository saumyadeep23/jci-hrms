import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { RegisteredDevicesCard } from './RegisteredDevicesCard'
import type { RegisteredDeviceResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))
vi.mock('../common/ToastProvider', () => ({ useToast: () => ({ show: vi.fn() }) }))

const device = (over: Partial<RegisteredDeviceResponse> = {}): RegisteredDeviceResponse => ({
  id: 1, employeeId: 5, employeeCode: 'EMP-5', employeeName: 'Asha Rao', officeName: 'Head Office', deviceName: 'Phone',
  deviceType: 'ANDROID_MOBILE', deviceIdentifier: 'dev-aaaaaaaa-1111', platform: 'Android', status: 'APPROVED', isMobile: true,
  replacesDeviceId: null, rejectedReason: null, suspendedReason: null, reviewedByName: null, reviewedAt: null, approvedByName: 'Admin',
  approvedAt: '2026-01-01T00:00:00Z', credentialIssued: false, attestationProvider: null, lastAttestationResult: null,
  createdAt: '2026-01-01T00:00:00Z', ...over,
})

beforeEach(() => {
  vi.clearAllMocks()
  localStorage.clear()
})

describe('RegisteredDevicesCard', () => {
  it('shows a replace-device selector and disables registration until one is chosen, once at the 2-device cap', async () => {
    mockApi({
      'GET /v1/attendance/devices/mine': [
        device({ id: 1, deviceIdentifier: 'dev-mobile-aaaa', isMobile: true, deviceName: 'My Phone' }),
        device({ id: 2, deviceIdentifier: 'dev-desktop-bbbb', deviceType: 'LAPTOP_DESKTOP_WEB', isMobile: false, deviceName: 'My Laptop' }),
      ],
    })

    renderWithProviders(<RegisteredDevicesCard />)

    expect(await screen.findByText('My Phone')).toBeInTheDocument()
    expect(screen.getByText(/already have 2 active devices/)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Select a Device to Replace' })).toBeDisabled()

    const user = userEvent.setup()
    await user.selectOptions(screen.getByRole('combobox'), '1')

    expect(screen.getByRole('button', { name: 'Register Current Device' })).not.toBeDisabled()
  })

  it('warns when no approved device is mobile, even though the employee has active devices', async () => {
    mockApi({
      'GET /v1/attendance/devices/mine': [device({ id: 1, deviceType: 'LAPTOP_DESKTOP_WEB', isMobile: false, deviceName: 'My Laptop' })],
    })

    renderWithProviders(<RegisteredDevicesCard />)

    expect(await screen.findByText(/at least one of your approved devices must be a mobile device/i)).toBeInTheDocument()
  })

  it('does not warn when an approved mobile device exists', async () => {
    mockApi({
      'GET /v1/attendance/devices/mine': [device({ id: 1, isMobile: true, deviceName: 'My Phone' })],
    })

    renderWithProviders(<RegisteredDevicesCard />)

    expect(await screen.findByText('My Phone')).toBeInTheDocument()
    expect(screen.queryByText(/at least one of your approved devices must be a mobile device/i)).toBeNull()
  })

  it('sends replacesDeviceId when registering at the cap', async () => {
    mockApi({
      'GET /v1/attendance/devices/mine': [
        device({ id: 1, deviceIdentifier: 'dev-mobile-aaaa', isMobile: true, deviceName: 'My Phone' }),
        device({ id: 2, deviceIdentifier: 'dev-desktop-bbbb', deviceType: 'LAPTOP_DESKTOP_WEB', isMobile: false, deviceName: 'My Laptop' }),
      ],
      'POST /v1/attendance/devices/register': {},
    })

    renderWithProviders(<RegisteredDevicesCard />)
    const user = userEvent.setup()

    await screen.findByText('My Phone')
    await user.selectOptions(screen.getByRole('combobox'), '2')
    await user.click(screen.getByRole('button', { name: 'Register Current Device' }))

    await waitFor(() =>
      expect(apiClient.post).toHaveBeenCalledWith(
        '/v1/attendance/devices/register',
        expect.objectContaining({ replacesDeviceId: 2 }),
      ),
    )
  })
})
