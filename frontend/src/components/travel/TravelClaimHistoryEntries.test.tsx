import { render, screen } from '@testing-library/react'
import { describe, it, expect } from 'vitest'
import { TravelClaimHistoryEntries } from './TravelClaimHistoryEntries'
import type { TravelClaimActionHistoryEntry } from '../../types/api'

describe('Travel claim submitted history', () => {
  it('omits creation and draft edits, showing names, designations and IST timestamps from submission', () => {
    const entries = [
      { id: 1, actionType: 'CREATE', actedAt: '2026-11-30T04:00:00Z' },
      { id: 2, actionType: 'JOURNEY_LEG_ADD', actedAt: '2026-11-30T05:00:00Z' },
      { id: 3, actionType: 'SUBMIT', actedAt: '2026-12-02T04:00:00Z', actorFullName: 'Saumyadeep Ghosh', actorDesignation: 'Manager (IT)' },
      { id: 4, actionType: 'HR_APPROVE', actedAt: '2026-12-02T06:00:00Z', actorFullName: 'Bitan Biswas', actorDesignation: 'Manager (HR)' },
    ] as TravelClaimActionHistoryEntry[]
    render(<TravelClaimHistoryEntries entries={entries.reverse()} />)
    expect(screen.queryByText('CREATE')).toBeNull()
    expect(screen.queryByText('JOURNEY LEG ADD')).toBeNull()
    expect(screen.getByText('Submission')).toBeInTheDocument()
    expect(screen.getByText('Saumyadeep Ghosh')).toBeInTheDocument()
    expect(screen.getByText('Manager (HR)')).toBeInTheDocument()
    expect(screen.getByText(/09:30.*IST/)).toBeInTheDocument()
    expect(screen.getByText(/11:30.*IST/)).toBeInTheDocument()
  })
  it('does not present draft actions as a submitted history', () => {
    render(<TravelClaimHistoryEntries entries={[]} />)
    expect(screen.getByText(/History starts when the bill is submitted/)).toBeInTheDocument()
  })
})
