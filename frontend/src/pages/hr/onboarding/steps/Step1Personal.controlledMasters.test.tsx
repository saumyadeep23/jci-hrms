import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { renderWithProviders } from '../../../../test/renderWithProviders'
import { apiClient } from '../../../../api/client'
import { EMPTY_PERSONAL, EMPTY_SOCIAL_PROFILE } from '../onboardingTypes'
import { Step1Personal } from './Step1Personal'
import { OnboardingWizardPage } from '../OnboardingWizardPage'

vi.mock('../../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(apiClient.get).mockImplementation(async (url: string) => {
    if (url === '/v1/master/religions') return { data: [{ id: 11, label: 'Muslim' }] }
    if (url === '/v1/master/languages') return { data: [{ id: 22, label: 'Bengali' }] }
    if (url === '/v1/master/disability-types') return { data: [] }
    if (url === '/v1/employees/next-cpf-ac-no') return { data: { nextCpfAcNo: 'CPF00001' } }
    return { data: [] }
  })
})

describe('Onboarding controlled religion and mother-language fields', () => {
  it('loads controlled masters, records selected IDs, and exposes neither legacy mother tongue nor minority input', async () => {
    const user = userEvent.setup()
    const onChange = vi.fn()
    function Harness() {
      const [value, setValue] = useState(EMPTY_PERSONAL)
      return <Step1Personal value={value} onChange={(next) => { onChange(next); setValue(next) }} socialProfile={EMPTY_SOCIAL_PROFILE} onSocialProfileChange={vi.fn()} />
    }
    renderWithProviders(<Harness />)

    await screen.findByRole('option', { name: 'Muslim' })
    await user.selectOptions(screen.getByLabelText('Religion'), '11')
    await user.selectOptions(screen.getByLabelText('Mother Language'), '22')
    await user.type(screen.getByLabelText('Height feet'), '5')
    await user.type(screen.getByLabelText('Height inches'), '7')
    await user.type(screen.getByLabelText('Personal Mark of Identification'), 'Small scar on chin')

    expect(apiClient.get).toHaveBeenCalledWith('/v1/master/religions')
    expect(apiClient.get).toHaveBeenCalledWith('/v1/master/languages')
    expect(screen.getByRole('option', { name: 'Muslim' })).toBeInTheDocument()
    expect(screen.getByRole('option', { name: 'Bengali' })).toBeInTheDocument()
    expect(onChange).toHaveBeenNthCalledWith(1, expect.objectContaining({ religionId: 11, motherLanguageId: null }))
    expect(onChange).toHaveBeenNthCalledWith(2, expect.objectContaining({ religionId: 11, motherLanguageId: 22, motherTongue: null }))
    expect(onChange).toHaveBeenLastCalledWith(expect.objectContaining({ heightFeet: 5, heightInches: 7, personalMarkOfIdentification: 'Small scar on chin' }))
    expect(screen.queryByLabelText(/mother tongue/i)).not.toBeInTheDocument()
    // National Minority Classification is derived from Religion: shown read-only (an <output>), never as an editable control.
    expect(screen.queryByRole('textbox', { name: /national minority/i })).not.toBeInTheDocument()
    expect(screen.queryByRole('combobox', { name: /national minority/i })).not.toBeInTheDocument()
    expect(screen.getByLabelText('National Minority Classification').tagName).toBe('OUTPUT')
  })

  it('saves the actual onboarding draft payload with controlled IDs and no caller-controlled legacy or minority value', async () => {
    const user = userEvent.setup()
    vi.mocked(apiClient.post).mockResolvedValue({ data: { id: 1, draftCode: 'OB-1', completionPercentage: 10 } })
    renderWithProviders(<OnboardingWizardPage />)

    await screen.findByRole('option', { name: 'Muslim' })
    await user.selectOptions(screen.getByLabelText('Religion'), '11')
    await user.selectOptions(screen.getByLabelText('Mother Language'), '22')
    await user.type(screen.getByLabelText('Height feet'), '5')
    await user.type(screen.getByLabelText('Height inches'), '7')
    await user.type(screen.getByLabelText('Personal Mark of Identification'), 'Small scar on chin')
    await user.click(screen.getByRole('button', { name: /save as draft/i }))

    expect(apiClient.post).toHaveBeenCalledWith('/onboarding/drafts', expect.objectContaining({
      personal: expect.objectContaining({ religionId: 11, motherLanguageId: 22, heightFeet: 5, heightInches: 7, personalMarkOfIdentification: 'Small scar on chin', motherTongue: null }),
    }))
    const payload = vi.mocked(apiClient.post).mock.calls[0][1] as Record<string, unknown>
    expect(JSON.stringify(payload)).not.toContain('minority')
  })
})
