import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { apiClient } from '../../api/client'
import { UserFeedbackForm } from './UserFeedbackForm'
vi.mock('../../api/client', () => ({ apiClient: { post: vi.fn() } }))
beforeEach(() => vi.clearAllMocks())
function fill() {
  for (const [label, value] of [['Name', 'Asha'], ['Email address', 'asha@example.com'], ['Mobile number', '9876543210'], ['Module', 'Leave'], ['Function', 'Apply'], ['Brief description of the issue', 'Cannot submit']]) {
    fireEvent.change(screen.getByLabelText(label), { target: { value } })
  }
}
describe('UserFeedbackForm', () => {
  it('sends all required fields and confirms delivery only after success', async () => {
    vi.mocked(apiClient.post).mockResolvedValue({ status: 204 })
    render(<UserFeedbackForm onClose={vi.fn()} />)
    fill()
    fireEvent.click(screen.getByRole('button', { name: 'Send feedback' }))
    await waitFor(() => expect(apiClient.post).toHaveBeenCalledOnce())
    const [url, data] = vi.mocked(apiClient.post).mock.calls[0]
    expect(url).toBe('/public/feedback')
    expect(data).toBeInstanceOf(FormData)
    expect((data as FormData).get('email')).toBe('asha@example.com')
    expect((data as FormData).get('function')).toBe('Apply')
    expect(await screen.findByRole('status')).toHaveTextContent('emailed to you and saumyadeep@jcimail.in')
  })
  it('blocks oversized evidence before submitting', () => {
    render(<UserFeedbackForm onClose={vi.fn()} />)
    fireEvent.change(screen.getByLabelText('Evidence (optional)'), { target: { files: [new File([new Uint8Array(2 * 1024 * 1024 + 1)], 'e.png', { type: 'image/png' })] } })
    expect(screen.getByRole('alert')).toHaveTextContent('2 MB')
    expect(screen.getByRole('button', { name: 'Send feedback' })).toBeDisabled()
    expect(apiClient.post).not.toHaveBeenCalled()
  })
  it('blocks non-image/video evidence', () => {
    render(<UserFeedbackForm onClose={vi.fn()} />)
    fireEvent.change(screen.getByLabelText('Evidence (optional)'), { target: { files: [new File(['text'], 'e.pdf', { type: 'application/pdf' })] } })
    expect(screen.getByRole('alert')).toBeInTheDocument()
    expect(apiClient.post).not.toHaveBeenCalled()
  })
  it('keeps the form and shows an error when mail fails', async () => {
    vi.mocked(apiClient.post).mockRejectedValue(new Error('unavailable'))
    render(<UserFeedbackForm onClose={vi.fn()} />)
    fill()
    fireEvent.click(screen.getByRole('button', { name: 'Send feedback' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('could not be delivered')
    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Name')).toHaveValue('Asha')
  })
})
