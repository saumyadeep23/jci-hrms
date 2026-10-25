import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { DocumentStagingPanel } from './DocumentStagingPanel'
import type { StagedCeaDocument } from './ceaApi'

describe('DocumentStagingPanel', () => {
  it('stages a valid PDF file without uploading it to the server', async () => {
    const user = userEvent.setup()
    const onChange = vi.fn()
    render(<DocumentStagingPanel documents={[]} onChange={onChange} />)

    const file = new File(['dummy'], 'certificate.pdf', { type: 'application/pdf' })
    const input = document.querySelector('input[type="file"]') as HTMLInputElement
    await user.upload(input, file)

    expect(onChange).toHaveBeenCalledWith([
      expect.objectContaining({ file, documentType: 'SCHOOL_CERTIFICATE' }),
    ])
  })

  it('rejects a disallowed file type with an inline error, without calling onChange for it', async () => {
    // fireEvent (not userEvent.upload) deliberately bypasses the input's own accept="" filtering -
    // a real browser lets a user pick "All files" too, so the component's own MIME check is the
    // actual guard being tested here, not the accept attribute.
    const onChange = vi.fn()
    render(<DocumentStagingPanel documents={[]} onChange={onChange} />)

    const file = new File(['dummy'], 'notes.txt', { type: 'text/plain' })
    const input = document.querySelector('input[type="file"]') as HTMLInputElement
    fireEvent.change(input, { target: { files: [file] } })

    expect(await screen.findByText(/only PDF, JPG, or PNG files are accepted/i)).toBeInTheDocument()
    expect(onChange).toHaveBeenCalledWith([])
  })

  it('removes a staged document when its remove button is clicked', async () => {
    const user = userEvent.setup()
    const onChange = vi.fn()
    const file = new File(['dummy'], 'receipt.pdf', { type: 'application/pdf' })
    const staged: StagedCeaDocument[] = [{ key: 'receipt.pdf-1-0', file, documentType: 'FEE_RECEIPT' }]
    render(<DocumentStagingPanel documents={staged} onChange={onChange} />)

    expect(screen.getByText('receipt.pdf')).toBeInTheDocument()
    await user.click(screen.getByTitle('Remove'))

    expect(onChange).toHaveBeenCalledWith([])
  })
})
