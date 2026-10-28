import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { SESSION_ACTIVITY_STORAGE_KEY, SESSION_EXPIRED_REASON_KEY } from '../../auth/useSessionTimeout'

vi.mock('../../api/client', () => ({ apiClient: { post: vi.fn() } }))
vi.mock('../../auth/AuthContext', () => ({
  useAuth: () => ({
    isAuthenticated: false,
    authError: null,
    setToken: vi.fn(),
    setMe: vi.fn(),
  }),
}))

import { LoginPage } from './LoginPage'

beforeEach(() => {
  localStorage.clear()
})

function renderLoginPage() {
  return render(
    <MemoryRouter initialEntries={['/login']}>
      <LoginPage />
    </MemoryRouter>,
  )
}

describe('LoginPage', () => {
  it('offers feedback and removes developer sign-in', () => {
    renderLoginPage()
    expect(screen.queryByText(/Developer sign-in/)).not.toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: /User feedback/ }))
    expect(screen.getByRole('dialog', { name: 'User feedback' })).toBeInTheDocument()
  })
  it('does not run inactivity/session-timeout tracking on the public login route', () => {
    renderLoginPage()

    fireEvent.mouseMove(window)
    fireEvent.keyDown(window, { key: 'a' })
    fireEvent.click(window)
    fireEvent.scroll(window)

    // useSessionTimeout is only mounted from AppShell (protected routes). The login page never
    // mounts it, so none of the above activity should ever write its shared storage key.
    expect(localStorage.getItem(SESSION_ACTIVITY_STORAGE_KEY)).toBeNull()
  })

  it('shows the inactivity-logout message once, set by a timed-out session, and clears it', () => {
    localStorage.setItem(SESSION_EXPIRED_REASON_KEY, 'inactivity')

    renderLoginPage()

    expect(screen.getByText('Your session expired due to inactivity. Please sign in again.')).toBeInTheDocument()
    expect(localStorage.getItem(SESSION_EXPIRED_REASON_KEY)).toBeNull()
  })

  it('shows no inactivity message on an ordinary visit to the login page', () => {
    renderLoginPage()

    expect(screen.queryByText('Your session expired due to inactivity. Please sign in again.')).toBeNull()
  })
})
