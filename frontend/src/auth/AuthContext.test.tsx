import { act, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'

vi.mock('../api/client', () => ({
  TOKEN_STORAGE_KEY: 'jci-hrms-token',
  apiClient: { get: vi.fn(), post: vi.fn() },
}))

import { AuthProvider, useAuth } from './AuthContext'
import { apiClient, TOKEN_STORAGE_KEY } from '../api/client'

const currentUser = {
  employeeId: 18,
  userId: 31,
  employeeCode: 'TEST-018',
  name: 'Test User',
  officialEmail: 'test.user@example.invalid',
  designation: 'Officer',
  photoUrl: null,
  roles: ['USER'],
  scopes: [],
  permissions: [],
}

function SessionProbe() {
  const auth = useAuth()
  return (
    <>
      <span>{auth.isAuthenticated ? 'authenticated' : 'anonymous'}</span>
      <span>{auth.authError ?? 'no-auth-error'}</span>
      <span>{auth.hasRole('HR_ADMIN') ? 'has-hr-admin' : 'no-hr-admin'}</span>
      <span>employee-{auth.employeeId ?? 'none'}</span>
      <button type="button" onClick={() => auth.setMe(currentUser)}>Complete password login</button>
    </>
  )
}

describe('AuthProvider password-login handoff', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.mocked(apiClient.get).mockResolvedValue({ data: currentUser } as never)
  })

  it('clears a historical developer Bearer token after a cookie-backed password login', async () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, 'stale-developer-token')
    render(<AuthProvider><SessionProbe /></AuthProvider>)

    await waitFor(() => expect(apiClient.get).toHaveBeenCalledWith('/auth/me'))
    await act(async () => screen.getByRole('button', { name: 'Complete password login' }).click())

    expect(localStorage.getItem(TOKEN_STORAGE_KEY)).toBeNull()
    expect(screen.getByText('authenticated')).toBeInTheDocument()
    expect(screen.getByText('employee-18')).toBeInTheDocument()
  })

  it('identifies a rejected pasted developer token without treating a normal missing session as an error', async () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, 'stale-developer-token')
    vi.mocked(apiClient.get).mockRejectedValue({ isAxiosError: true, response: { status: 401 } })

    render(<AuthProvider><SessionProbe /></AuthProvider>)

    await waitFor(() => expect(screen.getByText('invalid_token')).toBeInTheDocument())
  })

  it('uses the authoritative /auth/me role for protected-route checks', async () => {
    vi.mocked(apiClient.get).mockResolvedValue({
      data: { ...currentUser, roles: ['HR_ADMIN', 'HR_ADMIN_PERS'] },
    } as never)

    render(<AuthProvider><SessionProbe /></AuthProvider>)

    await waitFor(() => expect(screen.getByText('has-hr-admin')).toBeInTheDocument())
  })
})
