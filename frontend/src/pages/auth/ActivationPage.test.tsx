import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { ActivationPage } from './ActivationPage'
import { apiClient } from '../../api/client'
import { StrictMode } from 'react'

vi.mock('../../api/client', () => ({ apiClient: { post: vi.fn() } }))

describe('activation failures', () => {
  beforeEach(() => vi.resetAllMocks())

  it('sends only one activation request when effects are replayed', async () => {
    vi.mocked(apiClient.post).mockResolvedValue({ data: 'SUCCESS' })
    render(<StrictMode><MemoryRouter initialEntries={['/activate?token=test-token']}><ActivationPage /></MemoryRouter></StrictMode>)
    expect(await screen.findByText(/Account activated/)).toBeTruthy()
    expect(apiClient.post).toHaveBeenCalledTimes(1)
  })

  it('bounds the activation wait and gives recovery guidance for a timeout', async () => {
    vi.mocked(apiClient.post).mockRejectedValue(new Error('timeout'))
    render(<MemoryRouter initialEntries={['/activate?token=test-token']}><ActivationPage /></MemoryRouter>)
    expect(await screen.findByText(/HRMS could not confirm activation/)).toBeTruthy()
    expect(apiClient.post).toHaveBeenCalledWith('/public/activation', { token: 'test-token' }, { timeout: 60000 })
  })

  it('does not call a server outage an invalid invitation', async () => {
    vi.mocked(apiClient.post).mockRejectedValue({ isAxiosError: true, response: { status: 502 } })
    render(<MemoryRouter initialEntries={['/activate?token=test-token']}><ActivationPage /></MemoryRouter>)
    expect(await screen.findByText(/HRMS could not confirm activation/)).toBeTruthy()
    expect(screen.queryByText(/This activation link is invalid/)).toBeNull()
  })
})
