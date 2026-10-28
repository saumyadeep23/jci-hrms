import { beforeEach, expect, it, vi } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderWithProviders } from '../../test/renderWithProviders'
import { apiClient } from '../../api/client'
import { BankAccountChangeModal } from './BankAccountChangeModal'
vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
beforeEach(() => { vi.clearAllMocks() })
it('fills bank details from the API, requires matching accounts, and clears verification when IFSC changes', async () => {
  vi.mocked(apiClient.get).mockResolvedValue({ data: { ifsc: 'SBIN0001234', found: true, bankName: 'State Bank of India', branch: 'Test Branch' } })
  vi.mocked(apiClient.post).mockResolvedValue({ data: {} })
  const user = userEvent.setup()
  renderWithProviders(<BankAccountChangeModal onClose={vi.fn()} onSuccess={vi.fn()} />)
  const submit = screen.getByRole('button', { name: 'Submit request' })
  expect(submit).toBeDisabled()
  await user.type(screen.getByLabelText('IFSC code'), 'sbin0001234')
  expect(await screen.findByText('IFSC verified.')).toBeInTheDocument()
  expect(screen.getByLabelText('Bank name')).toHaveValue('State Bank of India')
  await user.type(screen.getByLabelText('Bank account number'), '00123456789')
  await user.type(screen.getByLabelText('Reenter bank account number'), '0012345678')
  await user.type(screen.getByLabelText('Reason'), 'New account')
  expect(submit).toBeDisabled()
  await user.type(screen.getByLabelText('Reenter bank account number'), '9')
  await user.click(submit)
  await waitFor(() => expect(apiClient.post).toHaveBeenCalledWith('/v1/ess/bank-account/change-requests', expect.objectContaining({ bankAccountNumber: '00123456789', bankIfsc: 'SBIN0001234', bankName: 'State Bank of India' })))
  await user.clear(screen.getByLabelText('IFSC code'))
  expect(screen.getByLabelText('Bank name')).toHaveValue('')
  expect(submit).toBeDisabled()
})
it('blocks submission when the lookup does not verify the IFSC', async () => {
  vi.mocked(apiClient.get).mockResolvedValue({ data: { ifsc: 'SBIN0001234', found: false } })
  const user = userEvent.setup()
  renderWithProviders(<BankAccountChangeModal onClose={vi.fn()} onSuccess={vi.fn()} />)
  await user.type(screen.getByLabelText('IFSC code'), 'SBIN0001234')
  expect(await screen.findByText(/IFSC could not be verified/)).toBeInTheDocument()
  expect(screen.getByRole('button', { name: 'Submit request' })).toBeDisabled()
  expect(apiClient.post).not.toHaveBeenCalled()
})
