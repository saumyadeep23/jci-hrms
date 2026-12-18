import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { LeaveApprovalDrawer } from './LeaveApprovalDrawer'
import { mockLeaveData } from './mockLeaveData'
import { LeaveApprovalDemoPage } from '../../../pages/LeaveApprovalDemoPage'
afterEach(() => { cleanup(); vi.restoreAllMocks() })
function setup(scenario: Parameters<typeof mockLeaveData>[0] = 'Standard request', role: 'Approving Authority' | 'Forwarding Authority' | 'Read-only' = 'Approving Authority') { return render(<LeaveApprovalDrawer initialApplication={mockLeaveData(scenario)} role={role} onClose={vi.fn()} onReset={vi.fn()} />) }
describe('Leave approval UI prototype', () => {
  it('validates remarks and preserves them after a simulated failure', async () => {
    const user = userEvent.setup(); setup()
    await user.click(screen.getByRole('button', { name: /^Reject$/ }))
    await user.click(screen.getByRole('button', { name: 'Review & reject' }))
    expect(screen.getByRole('alert')).toHaveTextContent('at least 10 characters')
    await user.type(screen.getByRole('textbox', { name: /Remarks/ }), 'Please review the policy requirement.')
    await user.click(screen.getByRole('checkbox', { name: /Simulate submission failure/ }))
    await user.click(screen.getByRole('button', { name: 'Review & reject' }))
    await user.click(screen.getByRole('button', { name: 'Simulate reject' }))
    expect(await screen.findByRole('alert', {}, { timeout: 2000 })).toHaveTextContent('remarks are preserved')
    expect(screen.getByRole('textbox')).toHaveValue('Please review the policy requirement.')
  })
  it('confirms approval and updates balances and audit history', async () => {
    const user = userEvent.setup(); setup()
    await user.click(screen.getByRole('button', { name: 'Review & approve' }))
    await user.click(screen.getByRole('button', { name: 'Simulate approve' }))
    await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Confirm demo decision' })).not.toBeInTheDocument(), { timeout: 2000 })
    expect(screen.getByText(/Approved successfully in this demo/)).toBeInTheDocument()
    const row = within(screen.getByRole('table')).getByRole('row', { name: /EL/ })
    expect(within(row).getAllByRole('cell').map(cell => cell.textContent)).toEqual(['21', '—', '21'])
    expect(screen.getByText(/Demo Approving Authority/)).toBeInTheDocument()
  })
  it('respects roles, predefined forwarding and insufficient balance', () => {
    const view = setup('Low balance')
    expect(screen.getByRole('button', { name: 'Review & approve' })).toBeDisabled()
    view.unmount(); setup('Standard request', 'Forwarding Authority')
    expect(screen.getByText('R. K. Sharma · Regional Director')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /^Approve$/ })).not.toBeInTheDocument()
  })
  it('closes only the topmost document dialog with Escape and restores focus', async () => {
    const user = userEvent.setup(); setup('Medical attachment')
    const opener = screen.getByRole('button', { name: /Sample medical certificate/ })
    await user.click(opener)
    expect(screen.getAllByRole('dialog', { hidden: true })).toHaveLength(2)
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(screen.queryByRole('dialog', { name: 'Document preview' })).not.toBeInTheDocument()
    expect(screen.getByRole('dialog', { name: 'Leave application review' })).toBeInTheDocument()
    expect(opener).toHaveFocus()
  })
  it('shows daily overlaps and unsupported document fallback', async () => {
    const user = userEvent.setup(); const view = setup('Team overlap')
    expect(screen.getByText(/Approved absences exceed/)).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: /10 Nov: 2 approved/ }))
    expect(screen.getByText('Approved: Rahul Bose, Meera Roy')).toBeInTheDocument()
    view.unmount(); setup('Medical attachment')
    await user.click(screen.getByRole('button', { name: /Supporting notes/ }))
    expect(screen.getByText('Preview is unavailable for this file format.')).toBeInTheDocument()
  })
  it('keeps completed and read-only views without decision inputs', () => {
    const view = setup('Standard request', 'Read-only')
    expect(screen.queryByRole('textbox')).not.toBeInTheDocument()
    view.unmount(); setup('Completed application')
    expect(screen.queryByRole('button', { name: 'Review & approve' })).not.toBeInTheDocument()
  })
  it('retries the simulated retrieval error from the launcher', async () => {
    const user = userEvent.setup(); render(<LeaveApprovalDemoPage />)
    await user.selectOptions(screen.getByRole('combobox', { name: 'Scenario' }), 'Retrieval error')
    await user.click(screen.getByRole('button', { name: 'Open review drawer' }))
    expect(screen.getByRole('alert')).toHaveTextContent('simulated retrieval error')
    await user.click(screen.getByRole('button', { name: 'Retry loading' }))
    expect(await screen.findByRole('textbox', { name: /Remarks/ }, { timeout: 2500 })).toBeInTheDocument()
  })
})


