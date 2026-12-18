import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { renderWithProviders } from '../../test/renderWithProviders'
import { SalarySlipsPage } from './SalarySlipsPage'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn() } }))

const slips = [
  { tranId: 101, month: 11, year: 2026, grossAmount: 100, totalDeductions: 10, netAmount: 90 },
  { tranId: 100, month: 10, year: 2026, grossAmount: 100, totalDeductions: 10, netAmount: 90 },
]
let downloadResponse: () => Promise<unknown>
beforeEach(() => {
  vi.stubGlobal('URL', class extends URL {
    static createObjectURL = vi.fn(() => 'blob:salary-pdf')
    static revokeObjectURL = vi.fn()
  })
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined)
  downloadResponse = async () => ({ data: new Blob(['%PDF-1.7'], { type: 'application/pdf' }) })
  vi.mocked(apiClient.get).mockImplementation((async (url: string) => {
    if (url.endsWith('/download')) return downloadResponse()
    if (url === '/v1/ess/salary-slips') return { data: slips }
    return { data: null }
  }) as never)
})
afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })

it('downloads both current and archived slips through the authenticated PDF endpoint', async () => {
  renderWithProviders(<SalarySlipsPage />)
  const user = userEvent.setup()
  await user.click(await screen.findByRole('button', { name: 'Download PDF' }))
  await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalledTimes(1))
  await user.click(screen.getByRole('button', { name: 'Download salary slip for October 2026' }))
  await waitFor(() => expect(URL.createObjectURL).toHaveBeenCalledTimes(2))
  expect(apiClient.get).toHaveBeenCalledWith('/v1/ess/salary-slips/100/download', expect.objectContaining({ responseType: 'blob', timeout: 90000 }))
})

it('shows failed downloads and restores the button for retry', async () => {
  downloadResponse = async () => { throw new Error('PDF generation unavailable') }
  renderWithProviders(<SalarySlipsPage />)
  await userEvent.click(await screen.findByRole('button', { name: 'Download PDF' }))
  expect(await screen.findByText('PDF generation unavailable')).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Download PDF' })).toBeEnabled()
  expect(URL.createObjectURL).not.toHaveBeenCalled()
})

it('marks only the clicked slip busy while the PDF request is pending', async () => {
  downloadResponse = () => new Promise(() => undefined)
  renderWithProviders(<SalarySlipsPage />)
  await userEvent.click(await screen.findByRole('button', { name: 'Download PDF' }))
  expect(screen.getByRole('button', { name: /Preparing PDF/ })).toBeDisabled()
  expect(screen.getByRole('button', { name: 'Download salary slip for October 2026' })).toBeEnabled()
})

it('does not save a non-PDF response as a salary slip', async () => {
  downloadResponse = async () => ({ data: new Blob(['<html>Login</html>'], { type: 'text/html' }) })
  renderWithProviders(<SalarySlipsPage />)
  await userEvent.click(await screen.findByRole('button', { name: 'Download PDF' }))
  expect(await screen.findByText('The server did not return a salary-slip PDF. Please retry.')).toBeInTheDocument()
  expect(URL.createObjectURL).not.toHaveBeenCalled()
})
