import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { RecruitmentPage } from './RecruitmentPage'
const { get, post } = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
let permissions: string[] = []
vi.mock('../../../auth/AuthContext', () => ({ useAuth: () => ({ me: { permissions } }) }))
vi.mock('../../../api/client', () => ({ apiClient: { get, post } }))
vi.mock('../../../components/pims/PostManagementLayout', () => ({ PostManagementLayout: ({ children }: { children: unknown }) => <div>{children as any}</div> }))
describe('RecruitmentPage', () => {
 it('gates creation from authoritative permissions and shows no-access guidance', () => { permissions=[]; render(<RecruitmentPage />); expect(screen.queryByText('Create draft requisition')).not.toBeInTheDocument(); expect(screen.getByText(/read-only access/i)).toBeInTheDocument() })
 it('switches modes and renders an explicit preview rejection', async () => { permissions=['RECRUITMENT_REQUISITION_CREATE']; get.mockResolvedValue({data:{eligible:false,reasonCode:'NO_CAPACITY'}}); render(<RecruitmentPage />); fireEvent.click(screen.getByLabelText(/New seat within capacity/)); fireEvent.change(screen.getByLabelText('Sanctioned group ID'),{target:{value:'9'}}); fireEvent.click(screen.getByText('Preview eligibility')); await waitFor(()=>expect(screen.getByText(/NO_CAPACITY/)).toBeInTheDocument()); expect(get).toHaveBeenCalled() })
 it('creates an existing-seat draft only when permitted', async () => { permissions=['RECRUITMENT_REQUISITION_CREATE']; post.mockResolvedValue({data:{requisition_number:'REC-1'}}); render(<RecruitmentPage />); fireEvent.change(screen.getByRole('textbox'),{target:{value:'8'}}); fireEvent.click(screen.getByText('Create draft requisition')); await waitFor(()=>expect(screen.getByText(/Draft REC-1/)).toBeInTheDocument()) })
})
