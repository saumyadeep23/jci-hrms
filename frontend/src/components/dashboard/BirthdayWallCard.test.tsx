import { render, screen } from '@testing-library/react'
import { describe, it, expect, vi } from 'vitest'
import { BirthdayWallCard } from './BirthdayWallCard'
const query = vi.hoisted(() => ({ value: {} as Record<string, unknown> }))
vi.mock('@tanstack/react-query', () => ({ useQuery: () => query.value }))
describe('Birthday Wall', () => {
  it('shows today and upcoming birthdays with name, designation and posting', () => {
    query.value = { data: { windowStart: '2026-10-25', windowEnd: '2026-10-31', today: [{ fullName: 'Asha Kumar', designation: 'Officer', placeOfPosting: 'Head Office Kolkata', birthday: '2026-10-25' }], upcoming: [{ fullName: 'Bina Das', designation: 'Manager', placeOfPosting: 'Regional Office', birthday: '2026-10-29' }] } }
    render(<BirthdayWallCard />)
    expect(screen.getByText("Today's Birthdays")).toBeInTheDocument()
    expect(screen.getByText('Upcoming this Week')).toBeInTheDocument()
    expect(screen.getByText('Asha Kumar').parentElement).toHaveTextContent('Asha Kumar, Officer, Head Office Kolkata')
    expect(screen.getByText('Bina Das').parentElement).toHaveTextContent('Bina Das, Manager, Regional Office')
  })
  it('shows clear empty states', () => {
    query.value = { data: { windowStart: '2026-10-25', windowEnd: '2026-10-31', today: [], upcoming: [] } }
    render(<BirthdayWallCard />)
    expect(screen.getByText('No birthdays today.')).toBeInTheDocument()
    expect(screen.getByText('No birthdays in the next six days.')).toBeInTheDocument()
  })
  it('distinguishes a failed request from no birthdays', () => {
    query.value = { isError: true, refetch: vi.fn() }
    render(<BirthdayWallCard />)
    expect(screen.getByText('Birthdays could not be loaded.')).toBeInTheDocument()
    expect(screen.queryByText('No birthdays today.')).not.toBeInTheDocument()
  })
})
