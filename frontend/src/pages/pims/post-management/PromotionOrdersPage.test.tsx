import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { PromotionOrdersPage } from './PromotionOrdersPage'
const hasPermission = vi.fn()
vi.mock('../../../auth/AuthContext', () => ({ useAuth: () => ({ hasPermission }) }))
const { get, post } = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('../../../api/client', () => ({ apiClient: { get, post } }))
describe('PromotionOrdersPage', () => {
  beforeEach(() => { vi.clearAllMocks() })
  it('shows governed queues only when authoritative permissions permit them', () => {
    hasPermission.mockImplementation((p: string) => p === 'POST_RP_ORDER_VIEW' || p === 'POST_RP_ORDER_EXECUTE')
    render(<PromotionOrdersPage />)
    expect(screen.getByLabelText('Promotion order review')).toBeInTheDocument()
    expect(screen.getByLabelText('Promotion order execution')).toBeInTheDocument()
    expect(screen.queryByLabelText('Promotion order maker')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Promotion order checker')).not.toBeInTheDocument()
  })
  it('denies the reserve command until required evidence is supplied', () => {
    hasPermission.mockImplementation((p: string) => p === 'POST_RP_ORDER_EXECUTE')
    render(<PromotionOrdersPage />)
    fireEvent.click(screen.getByRole('button', { name: 'Create reserve draw' }))
    expect(screen.getByRole('alert')).toHaveTextContent('competent-authority evidence')
    expect(post).not.toHaveBeenCalled()
  })
  it('renders the immutable timeline returned by the read-only endpoint', async () => {
    hasPermission.mockImplementation((p: string) => p === 'POST_RP_ORDER_VIEW')
    get.mockResolvedValueOnce({ data: [{ actionCode: 'CREATED', actor: 'maker', createdAt: '2026-10-03T00:00:01Z' }, { actionCode: 'APPROVED', actor: 'checker', createdAt: '2026-10-03T00:01:01Z' }] })
    render(<PromotionOrdersPage />)
    fireEvent.change(screen.getByLabelText('Promotion order ID'), { target: { value: 'order-1' } })
    fireEvent.click(screen.getByRole('button', { name: 'View immutable timeline' }))
    await waitFor(() => expect(screen.getByLabelText('Immutable audit timeline')).toHaveTextContent('CREATED'))
    expect(screen.getByLabelText('Immutable audit timeline')).toHaveTextContent('APPROVED')
  })
  it('does not expose governed controls with no database-backed permission', () => {
    hasPermission.mockReturnValue(false)
    render(<PromotionOrdersPage />)
    expect(screen.queryByLabelText('Promotion order review')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Reserve draw')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Promotion order execution')).not.toBeInTheDocument()
  })
})
