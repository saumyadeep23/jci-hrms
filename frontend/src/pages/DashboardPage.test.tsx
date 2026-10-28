import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { describe, it, expect, vi } from 'vitest'
import { DashboardPage } from './DashboardPage'
vi.mock('../auth/AuthContext', () => ({ useAuth: () => ({ roles: ['USER'], subject: null, me: { name: 'KALYAN KUMAR MAZUMDAR', roles: ['USER'], permissions: [] }, hasRole: () => false }) }))
vi.mock('../auth/useMyEmploymentCategory', () => ({ useMyEmploymentCategory: () => null }))
vi.mock('../components/dashboard/HolidayCalendarCard', () => ({ HolidayCalendarCard: () => <div>Holiday calendar</div> }))
vi.mock('../components/dashboard/BirthdayWallCard', () => ({ BirthdayWallCard: () => <div>Birthday Wall</div> }))
describe('dashboard greeting', () => {
  it('greets the first name from the signed-in profile and includes the birthday card', () => {
    render(<MemoryRouter><DashboardPage /></MemoryRouter>)
    expect(screen.getByRole('heading', { name: 'Welcome, Kalyan' })).toBeInTheDocument()
    expect(screen.queryByText('Welcome, colleague')).not.toBeInTheDocument()
    expect(screen.getByText('Have you punched in today?')).toBeInTheDocument()
    expect(screen.getByText('Birthday Wall')).toBeInTheDocument()
  })
})
