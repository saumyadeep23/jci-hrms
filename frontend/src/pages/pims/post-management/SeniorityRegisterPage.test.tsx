import { render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { SeniorityRegisterPage } from './SeniorityRegisterPage'

const me = { permissions: [] as string[] }
vi.mock('../../../auth/AuthContext', () => ({ useAuth: () => ({ me }) }))
vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
vi.mock('../../../components/pims/PostManagementLayout', () => ({
  PostManagementLayout: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
}))
vi.mock('../../../components/common/ui', () => ({
  Card: ({ children }: { children: React.ReactNode }) => <div>{children}</div>,
  PageHeader: ({ title, description }: { title: string; description: string }) => (
    <div><h1>{title}</h1><p>{description}</p></div>
  ),
  SecondaryButton: ({ children, onClick }: { children: React.ReactNode; onClick?: () => void }) => (
    <button onClick={onClick}>{children}</button>
  ),
}))

describe('SeniorityRegisterPage', () => {
  it('renders the page title and immutability notice', () => {
    me.permissions = ['SENIORITY_VIEW']
    render(<SeniorityRegisterPage />)
    expect(screen.getByRole('heading', { name: /Seniority Register/i })).toBeInTheDocument()
    expect(screen.getByText(/Seniority registers are governance records only/i)).toBeInTheDocument()
    expect(screen.getByText(/final published version is authoritative input/i)).toBeInTheDocument()
  })

  it('shows no-access message when user has no seniority permissions', () => {
    me.permissions = []
    render(<SeniorityRegisterPage />)
    expect(screen.getByText(/No access/i)).toBeInTheDocument()
    expect(screen.queryByText(/Create seniority register/i)).not.toBeInTheDocument()
  })

  it('shows create register section for SENIORITY_PREPARE', () => {
    me.permissions = ['SENIORITY_PREPARE']
    render(<SeniorityRegisterPage />)
    expect(screen.getByText(/1\. Create seniority register/i)).toBeInTheDocument()
    expect(screen.getByText(/2\. Add draft entry/i)).toBeInTheDocument()
    expect(screen.getByText(/Create register/i)).toBeInTheDocument()
  })

  it('shows lifecycle management section for SENIORITY_VIEW', () => {
    me.permissions = ['SENIORITY_VIEW']
    render(<SeniorityRegisterPage />)
    expect(screen.getByText(/3\. Manage register lifecycle/i)).toBeInTheDocument()
    expect(screen.getByText(/Load register/i)).toBeInTheDocument()
  })

  it('shows representation submission section for any authenticated user', () => {
    me.permissions = ['SENIORITY_VIEW']
    render(<SeniorityRegisterPage />)
    expect(screen.getByText(/4\. Submit representation/i)).toBeInTheDocument()
    expect(screen.getByText(/Any employee may submit a representation/i)).toBeInTheDocument()
  })

  it('shows extend deadline section for SENIORITY_EXTEND', () => {
    me.permissions = ['SENIORITY_EXTEND', 'SENIORITY_VIEW']
    render(<SeniorityRegisterPage />)
    expect(screen.getByText(/5\. Extend representation deadline/i)).toBeInTheDocument()
    expect(screen.getByText(/Only the configured extension authority role/i)).toBeInTheDocument()
  })

  it('hides extend section when user lacks SENIORITY_EXTEND', () => {
    me.permissions = ['SENIORITY_VIEW', 'SENIORITY_PREPARE']
    render(<SeniorityRegisterPage />)
    expect(screen.queryByText(/5\. Extend representation deadline/i)).not.toBeInTheDocument()
  })

  it('renders all lifecycle sections when user has full permissions', () => {
    me.permissions = ['SENIORITY_VIEW', 'SENIORITY_PREPARE', 'SENIORITY_PUBLISH_PROVISIONAL',
      'SENIORITY_DECIDE_REPRESENTATION', 'SENIORITY_FINAL_APPROVE', 'SENIORITY_EXTEND']
    render(<SeniorityRegisterPage />)
    expect(screen.getByText(/1\. Create seniority register/i)).toBeInTheDocument()
    expect(screen.getByText(/2\. Add draft entry/i)).toBeInTheDocument()
    expect(screen.getByText(/3\. Manage register lifecycle/i)).toBeInTheDocument()
    expect(screen.getByText(/4\. Submit representation/i)).toBeInTheDocument()
    expect(screen.getByText(/5\. Extend representation deadline/i)).toBeInTheDocument()
  })

  it('renders the no-promotion and no-tie-break boundary notice', () => {
    me.permissions = ['SENIORITY_VIEW']
    render(<SeniorityRegisterPage />)
    expect(screen.getByText(/do not allocate posts, trigger promotions/i)).toBeInTheDocument()
    expect(screen.getByText(/No tie-break rules/i)).toBeInTheDocument()
  })
})
