import { beforeEach, describe, expect, it, vi } from 'vitest'
import { screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { renderWithProviders } from '../../../../test/renderWithProviders'
import { apiClient } from '../../../../api/client'
import { EMPTY_PERSONAL, EMPTY_SOCIAL_PROFILE, type LocalSocialProfile } from '../onboardingTypes'
import { socialProfileFromResponse, socialProfileToRequest } from '../mappers'
import { Step1Personal } from './Step1Personal'

vi.mock('../../../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn() } }))

const DISABILITY_TYPES = [
  { id: 1, code: 'VH', label: 'Visually Handicapped (VH)' },
  { id: 2, code: 'HH', label: 'Hearing Handicapped (HH)' },
  { id: 3, code: 'OH', label: 'Orthopedically Handicapped (OH)' },
  { id: 4, code: 'MH', label: 'Multiple Handicapped (MH)' },
]

beforeEach(() => {
  vi.clearAllMocks()
  vi.mocked(apiClient.get).mockImplementation(async (url: string) => {
    if (url === '/v1/master/disability-types') return { data: DISABILITY_TYPES }
    if (url === '/v1/employees/next-cpf-ac-no') return { data: { nextCpfAcNo: 'CPF00001' } }
    return { data: [] }
  })
})

function Harness({ initialSocial = EMPTY_SOCIAL_PROFILE, onSocial }: { initialSocial?: LocalSocialProfile; onSocial?: (s: LocalSocialProfile) => void }) {
  const [personal, setPersonal] = useState(EMPTY_PERSONAL)
  const [social, setSocial] = useState(initialSocial)
  return (
    <Step1Personal
      value={personal}
      onChange={setPersonal}
      socialProfile={social}
      onSocialProfileChange={(next) => {
        onSocial?.(next)
        setSocial(next)
      }}
    />
  )
}

const optionNames = (select: HTMLElement) => within(select).getAllByRole('option').map((o) => o.textContent)

describe('Onboarding Step 1 - personal fields', () => {
  it('offers Transgender, Legally Separated and a blood-group placeholder instead of Unknown', async () => {
    renderWithProviders(<Harness />)

    expect(optionNames(screen.getByLabelText('Gender'))).toContain('Transgender')
    expect(optionNames(screen.getByLabelText('Marital Status'))).toContain('Legally Separated')
    const blood = optionNames(screen.getByLabelText('Blood Group'))
    expect(blood[0]).toBe('Select blood group')
    expect(blood).not.toContain('Unknown')
  })

  it('makes only the first name mandatory and shows field-level errors for invalid characters', async () => {
    const user = userEvent.setup()
    renderWithProviders(<Harness />)

    expect(screen.getByLabelText('First Name')).toBeRequired()
    expect(screen.getByLabelText(/Middle Name/)).not.toBeRequired()
    expect(screen.getByLabelText(/Last Name/)).not.toBeRequired()

    await user.type(screen.getByLabelText('First Name'), 'Anne-Marie')
    expect(await screen.findByText(/First name may contain letters and single spaces only/)).toBeInTheDocument()

    await user.type(screen.getByLabelText(/Last Name/), 'Rao2')
    expect(await screen.findByText(/Last name may contain letters and single spaces only/)).toBeInTheDocument()

    await user.clear(screen.getByLabelText('First Name'))
    await user.type(screen.getByLabelText('First Name'), 'Asha')
    expect(screen.queryByText(/First name may contain/)).not.toBeInTheDocument()
  })
})

describe('Onboarding Step 1 - disability', () => {
  it('shows type, percentage band and UDID only when a disability is declared', async () => {
    const user = userEvent.setup()
    renderWithProviders(<Harness />)

    expect(screen.queryByLabelText('Disability Type')).not.toBeInTheDocument()
    expect(screen.queryByLabelText(/UDID/)).not.toBeInTheDocument()

    await user.click(screen.getByLabelText(/Person with Benchmark Disability/))

    await screen.findByRole('option', { name: 'Hearing Handicapped (HH)' })
    expect(optionNames(screen.getByLabelText('Disability Type'))).toEqual([
      'Select...',
      'Visually Handicapped (VH)',
      'Hearing Handicapped (HH)',
      'Orthopedically Handicapped (OH)',
      'Multiple Handicapped (MH)',
    ])
    expect(optionNames(screen.getByLabelText('Disability Percentage'))).toEqual(['Select...', 'Below 40%', '40% and above'])
    expect(screen.getByLabelText(/UDID/)).toBeRequired()
    // the free-typed certified percentage is gone
    expect(screen.queryByLabelText(/Certified Disability Percentage/i)).not.toBeInTheDocument()
  })

  it('upper-cases the UDID as typed and flags a malformed one', async () => {
    const user = userEvent.setup()
    const onSocial = vi.fn()
    renderWithProviders(<Harness onSocial={onSocial} />)
    await user.click(screen.getByLabelText(/Person with Benchmark Disability/))

    await user.type(screen.getByLabelText(/UDID/), 'ab12')
    expect(screen.getByLabelText(/UDID/)).toHaveValue('AB12')
    expect(await screen.findByText(/2 letters followed by 16 digits/)).toBeInTheDocument()

    await user.type(screen.getByLabelText(/UDID/), '34567890123456')
    expect(screen.getByLabelText(/UDID/)).toHaveValue('AB1234567890123456')
    expect(screen.queryByText(/2 letters followed by 16 digits/)).not.toBeInTheDocument()
  })

  it('clears type, band and UDID when the disability is un-declared', async () => {
    const user = userEvent.setup()
    const onSocial = vi.fn()
    renderWithProviders(
      <Harness
        onSocial={onSocial}
        initialSocial={{ ...EMPTY_SOCIAL_PROFILE, isPwbd: true, disabilityTypeId: 2, disabilityBand: 'AT_LEAST_40', udid: 'AB1234567890123456' }}
      />,
    )
    await user.click(screen.getByLabelText(/Person with Benchmark Disability/))
    expect(onSocial).toHaveBeenLastCalledWith(expect.objectContaining({ isPwbd: false, disabilityTypeId: null, disabilityBand: null, udid: '' }))
  })
})

describe('Onboarding social-profile mapping', () => {
  it('sends band and normalised UDID, never the percentage, and only when declared', () => {
    const declared: LocalSocialProfile = { ...EMPTY_SOCIAL_PROFILE, isPwbd: true, disabilityTypeId: 4, disabilityBand: 'BELOW_40', udid: ' zz1234567890123456 ' }
    expect(socialProfileToRequest(declared)).toEqual(
      expect.objectContaining({ isPwbd: true, disabilityTypeId: 4, disabilityBand: 'BELOW_40', udid: 'ZZ1234567890123456', disabilityPercentage: null }),
    )
    expect(socialProfileToRequest({ ...declared, isPwbd: false })).toEqual(
      expect.objectContaining({ isPwbd: false, disabilityTypeId: null, disabilityBand: null, udid: null }),
    )
  })

  it('restores band and UDID from a saved draft', () => {
    const local = socialProfileFromResponse({
      socialCategory: 'GEN',
      isPwbd: true,
      disabilityTypeId: 1,
      disabilityBand: 'AT_LEAST_40',
      udid: 'AB1234567890123456',
      isExServiceman: false,
      isEws: false,
    })
    expect(local).toEqual(expect.objectContaining({ disabilityBand: 'AT_LEAST_40', udid: 'AB1234567890123456' }))
  })
})
