import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { ProfileBiometricRegistrationPage } from './ProfileBiometricRegistrationPage'
import type { FaceStatusResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

beforeEach(() => vi.clearAllMocks())

const status = (over: Partial<FaceStatusResponse> = {}): FaceStatusResponse => ({
  enrolled: true, templateVersion: 1, reviewStatus: 'APPROVED', enrollmentMode: 'STANDARD', rejectedReason: null, suspendedReason: null, ...over,
})

describe('ProfileBiometricRegistrationPage', () => {
  it('shows Not Registered and mobile-app guidance when nothing is enrolled', async () => {
    mockApi({ 'GET /attendance/identity/face/status': status({ enrolled: false, templateVersion: null, reviewStatus: null, enrollmentMode: null }) })
    renderWithProviders(<ProfileBiometricRegistrationPage />)

    expect(await screen.findByText('Not Registered')).toBeInTheDocument()
    expect(screen.getByText(/mobile app/i)).toBeInTheDocument()
    expect(screen.queryByRole('button')).toBeNull()
  })

  it('shows the rejection reason and resubmit guidance when rejected', async () => {
    mockApi({ 'GET /attendance/identity/face/status': status({ reviewStatus: 'REJECTED', rejectedReason: 'Blurry capture' }) })
    renderWithProviders(<ProfileBiometricRegistrationPage />)

    expect(await screen.findByText('Rejected')).toBeInTheDocument()
    expect(screen.getByText('Blurry capture')).toBeInTheDocument()
    expect(screen.getByText(/re-submit/i)).toBeInTheDocument()
  })

  it('shows Approved with no reason banner when approved', async () => {
    mockApi({ 'GET /attendance/identity/face/status': status() })
    renderWithProviders(<ProfileBiometricRegistrationPage />)

    expect(await screen.findByText('Approved')).toBeInTheDocument()
    expect(screen.queryByText(/Reason:/)).toBeNull()
  })

  it('never renders any camera/upload control', async () => {
    mockApi({ 'GET /attendance/identity/face/status': status({ reviewStatus: 'RE_REGISTRATION_REQUIRED' }) })
    renderWithProviders(<ProfileBiometricRegistrationPage />)

    await screen.findByText('Re-registration Required')
    expect(document.querySelector('input[type="file"]')).toBeNull()
    expect(document.querySelector('video')).toBeNull()
  })
})
