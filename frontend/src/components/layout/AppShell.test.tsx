import { fireEvent, render, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, expect, it, vi } from 'vitest'
import { AppShell } from './AppShell'
const logout = vi.hoisted(() => vi.fn())
vi.mock('../../auth/AuthContext', () => ({ useAuth: () => ({ roles: ['USER'], subject: null, logout, me: { name: 'Asha Kumar', photoUrl: '/profile.jpg', roles: ['USER'], permissions: [] } }) }))
vi.mock('../../auth/useMyEmploymentCategory', () => ({ useMyEmploymentCategory: () => null }))
vi.mock('../../auth/useLeaveApplicationLogAccess', () => ({ useLeaveApplicationLogAccess: () => ({ data: false }) }))
vi.mock('../../auth/useSessionTimeout', () => ({ useSessionTimeout: () => ({ showWarning: false, remainingMs: 0, staySignedIn: vi.fn() }) }))
describe('mobile account menu', () => {
  it('shows the profile picture and the same account actions in the mobile header', () => {
    const { container } = render(<MemoryRouter><AppShell><div>Page content</div></AppShell></MemoryRouter>)
    const mobileHeader = container.querySelector('header')!
    expect(mobileHeader.className).toContain('md:hidden')
    const mobile = within(mobileHeader)
    expect(mobileHeader.querySelector('img[src="/profile.jpg"]')).not.toBeNull()
    fireEvent.click(mobile.getByRole('button', { name: 'Open user menu' }))
    expect(mobile.getByRole('menuitem', { name: 'Profile' })).toHaveAttribute('href', '/profile')
    expect(mobile.getByRole('menuitem', { name: 'Biometric Registration' })).toHaveAttribute('href', '/profile/biometric-registration')
    expect(mobile.getByRole('menuitem', { name: 'My Devices' })).toHaveAttribute('href', '/profile/devices')
    fireEvent.click(mobile.getByRole('menuitem', { name: 'Sign Out' }))
    expect(logout).toHaveBeenCalledOnce()
    expect(mobile.queryByRole('menu')).not.toBeInTheDocument()
  })
})
