import { beforeEach, expect, it, vi } from 'vitest'
import { fireEvent, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderWithProviders } from '../../../test/renderWithProviders'
import { apiClient } from '../../../api/client'
import { SanctionedGroupForm } from './SanctionedGroupForm'
vi.mock('../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))
beforeEach(() => { vi.clearAllMocks(); vi.mocked(apiClient.get).mockResolvedValue({ data: {
  departments: [{ id: 9, label: 'IT' }], designations: [{ id: 7, label: 'Manager', gradeScaleId: 1, departmentId: 9 }], regionalOffices: [], dpcs: [],
  gradeScales: [{ id: 1, label: 'E1', cadre: 'EXECUTIVE' }, { id: 2, label: 'E2', cadre: 'EXECUTIVE' }],
} }); vi.mocked(apiClient.post).mockResolvedValue({ data: {} }) })
it('submits clubbed capacity through maker-checker with real lookup IDs', async () => {
  const user = userEvent.setup(); const done = vi.fn()
  renderWithProviders(<SanctionedGroupForm onSubmitted={done} onCancel={vi.fn()} />)
  await screen.findByLabelText('Group code')
  await user.type(screen.getByLabelText('Group code'), 'IT-E1-E2')
  await user.type(screen.getByLabelText('Group title'), 'IT clubbed posts')
  await user.type(screen.getByLabelText('Sanctioned number of posts'), '2')
  await user.type(screen.getByLabelText('Effective from'), '2026-10-05')
  await user.type(screen.getByLabelText('Sanction order/reference'), 'ORDER-1')
  await user.selectOptions(screen.getByLabelText('Scope'), 'DEPARTMENT')
  await user.selectOptions(screen.getByLabelText('Scope location'), '9')
  await user.click(screen.getByLabelText('E1')); await user.click(screen.getByLabelText('E2'))
  await user.click(screen.getByRole('button', { name: /Add combination/ }))
  await user.selectOptions(screen.getByLabelText('Scale'), '1')
  await user.selectOptions(screen.getByLabelText('Designation'), '7')
  await user.click(screen.getByText('Submit for independent approval'))
  await waitFor(() => expect(done).toHaveBeenCalledOnce())
  expect(apiClient.post).toHaveBeenCalledWith('/v1/post-management/sanctioned-strength/requests', expect.objectContaining({
    requestType: 'CREATE_GROUP', proposedSanctionedNumber: 2, proposedGradeScaleIds: [1, 2], proposedDepartmentId: 9,
    proposedRoId: null, proposedDpcId: null, proposedCombinations: [{ designationId: 7, gradeScaleId: 1 }],
  }))
})
it('does not submit without permitted grade combinations', async () => {
  renderWithProviders(<SanctionedGroupForm onSubmitted={vi.fn()} onCancel={vi.fn()} />)
  await screen.findByLabelText('Group code')
  fireEvent.submit(screen.getByRole('form', { name: 'New sanctioned group' }))
  await screen.findByRole('alert')
  expect(apiClient.post).not.toHaveBeenCalled()
})
