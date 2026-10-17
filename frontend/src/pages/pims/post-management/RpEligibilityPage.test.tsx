import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../../api/client'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { RpEligibilityPage } from './RpEligibilityPage'

vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn() } }))

describe('RpEligibilityPage', () => {
  beforeEach(() => vi.mocked(apiClient.get).mockReset())

  it('shows the read-only boundary and sends vacancy filters', async () => {
    vi.mocked(apiClient.get).mockResolvedValue({ data: {
      groupId: 12, groupCode: 'EXEC-E1', groupTitle: 'Executive E1', cadre: 'EXECUTIVE',
      asOf: '2026-06-01', sanctionedCount: 2, activePostCount: 1, occupiedCount: 1,
      vacantCount: 1, byScale: [],
    } })
    const user = userEvent.setup()
    renderWithProviders(<RpEligibilityPage />)

    expect(screen.getByText(/Read-only diagnostic/)).toBeTruthy()
    await user.type(screen.getByPlaceholderText('e.g. 12'), '12')
    await user.click(screen.getByText('Check Vacancy'))

    await waitFor(() => expect(vi.mocked(apiClient.get)).toHaveBeenCalledWith(
      expect.stringContaining('rp-eligibility/vacancy?groupId=12'),
    ))
    expect(screen.getByRole('heading', { name: /EXEC-E1.*Executive E1/ })).toBeTruthy()
  })
})
