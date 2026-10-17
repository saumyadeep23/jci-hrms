import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { renderWithProviders } from '../../test/renderWithProviders'
import { apiClient } from '../../api/client'
import { EmployeeQualificationsPanel } from './EmployeeQualificationsPanel'
import { EmployeePastServicePanel } from './EmployeePastServicePanel'
import { Step4Qualifications } from '../../pages/hr/onboarding/steps/Step4Qualifications'
import { Step5PastService } from '../../pages/hr/onboarding/steps/Step5PastService'
import { emptyPastService, emptyQualification } from '../../pages/hr/onboarding/onboardingTypes'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), delete: vi.fn() } }))

/** These repeater forms use unassociated <label>s (existing markup), so find the select next to its label text. */
const selectFor = (label: string) => screen.getAllByText(label)[0].parentElement!.querySelector('select') as HTMLElement
const optionNames = (select: HTMLElement) => within(select).getAllByRole('option').map((o) => o.textContent)

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(apiClient.get).mockResolvedValue({ data: [] } as never)
})

describe('qualification options (Edit Employee panel and Onboarding step share one list)', () => {
  function assertQualificationOptions() {
    expect(optionNames(selectFor('Qualification Level'))).toContain('CA/CMA/CS')
    expect(optionNames(selectFor('Course Type'))).toContain('Private')
    const division = optionNames(selectFor('Division / Class'))
    expect(division.join(' ')).not.toMatch(/FCD/i)
    expect(division[0]).toBe('Not applicable')
  }

  it('Edit Employee panel', async () => {
    const user = userEvent.setup()
    renderWithProviders(<EmployeeQualificationsPanel employeeId={7} />)
    await user.click(await screen.findByRole('button', { name: /add qualification/i }))
    assertQualificationOptions()
  })

  it('Onboarding step', () => {
    renderWithProviders(<Step4Qualifications value={[emptyQualification()]} onChange={vi.fn()} />)
    assertQualificationOptions()
  })
})

describe('past-service organisation types (Edit Employee panel and Onboarding step)', () => {
  it('Edit Employee panel offers PSBs and PSIs', async () => {
    const user = userEvent.setup()
    renderWithProviders(<EmployeePastServicePanel employeeId={7} />)
    await user.click(await screen.findByRole('button', { name: /add past service/i }))
    expect(optionNames(selectFor('Organization Type'))).toEqual(expect.arrayContaining(['PSBs', 'PSIs']))
  })

  it('Onboarding step offers PSBs and PSIs', () => {
    renderWithProviders(<Step5PastService value={[emptyPastService()]} onChange={vi.fn()} />)
    expect(optionNames(selectFor('Organization Type'))).toEqual(expect.arrayContaining(['PSBs', 'PSIs']))
  })
})
