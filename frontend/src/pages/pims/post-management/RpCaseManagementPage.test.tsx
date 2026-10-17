import { render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { RpCaseManagementPage } from './RpCaseManagementPage'

const hasPermission = vi.fn()
vi.mock('../../../auth/AuthContext', () => ({ useAuth: () => ({ hasPermission }) }))
vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))

describe('RpCaseManagementPage', () => {
  it('renders the four governed workflow steps and the Release 13/post-mutation boundary', () => {
    hasPermission.mockReturnValue(true)
    render(<RpCaseManagementPage />)
    expect(screen.getByText(/1\. Case creation/i)).toBeInTheDocument()
    expect(screen.getByText(/2\. Frozen vacancy/i)).toBeInTheDocument()
    expect(screen.getByText(/3\. Score recording/i)).toBeInTheDocument()
    expect(screen.getByText(/4\. Panel review/i)).toBeInTheDocument()
    expect(screen.getByText(/Release 13 seniority authority/i)).toBeInTheDocument()
    expect(screen.getByText(/never change a post or incumbency/i)).toBeInTheDocument()
  })
  it('shows recorder and approver sections only for their DB-backed permissions', () => {
    hasPermission.mockImplementation((p: string) => p === 'POST_RP_CASE_RECORD')
    render(<RpCaseManagementPage />)
    expect(screen.getByText(/Recorder permission available/i)).toBeInTheDocument()
    expect(screen.queryByLabelText('Approver panel review')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Recorder score and moderation')).toBeInTheDocument()
  })
})
