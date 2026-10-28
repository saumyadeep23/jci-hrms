import { describe, expect, it, vi, beforeEach } from 'vitest'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { apiClient } from '../../api/client'
import { mockApi } from '../../test/mockApi'
import { renderWithProviders } from '../../test/renderWithProviders'
import { MedicalEligibilityLookupPage } from './MedicalEligibilityLookupPage'
import type { MedicalRateLookupResponse } from '../../types/api'

vi.mock('../../api/client', () => ({ apiClient: { get: vi.fn(), post: vi.fn(), patch: vi.fn(), put: vi.fn() } }))

function lookupRow(over: Partial<MedicalRateLookupResponse> = {}): MedicalRateLookupResponse {
  return {
    category: 'CONSULTATION', itemCode: 'CONS-GEN', itemName: 'General Consultation', gradeScaleCode: 'ALL',
    unit: 'per visit', rateAmount: 500, recurrenceMonths: null, conditions: null, providerConditions: null,
    sourceDocument: 'HQ Circular 12/2026', sourcePage: '3', effectiveFrom: '2026-01-01',
    ...over,
  }
}

beforeEach(() => vi.clearAllMocks())

describe('MED-1: Employee eligibility lookup', () => {
  it('shows active, effective-dated rates with their source - never a hardcoded value', async () => {
    mockApi({ 'GET /lookup': [lookupRow()] })
    renderWithProviders(<MedicalEligibilityLookupPage />)

    expect(await screen.findByText(/General Consultation/)).toBeInTheDocument()
    expect(screen.getByText(/₹500\.00/)).toBeInTheDocument()
    expect(screen.getByText(/HQ Circular 12\/2026/)).toBeInTheDocument()
    expect(screen.getByText(/reference lookup only, not a claim sanction decision/)).toBeInTheDocument()
  })

  it('searches by category and term', async () => {
    mockApi({ 'GET /lookup': [] })
    const user = userEvent.setup()
    renderWithProviders(<MedicalEligibilityLookupPage />)

    await screen.findByText(/No active, effective-dated rate matches/)
    await user.selectOptions(screen.getByLabelText('Category'), 'INVESTIGATION')
    await user.type(screen.getByLabelText(/Search term/), 'MRI')
    await user.click(screen.getByRole('button', { name: 'Search' }))

    await waitFor(() => expect(apiClient.get).toHaveBeenCalledWith(
      '/v1/medical/rate-masters/lookup',
      { params: { category: 'INVESTIGATION', term: 'MRI' } },
    ))
  })

  it('shows an empty state instead of inventing a result when nothing matches', async () => {
    mockApi({ 'GET /lookup': [] })
    renderWithProviders(<MedicalEligibilityLookupPage />)
    expect(await screen.findByText(/No active, effective-dated rate matches your search/)).toBeInTheDocument()
  })
})


it('loads all category results without a term and restores them when search is cleared', async () => {
  mockApi({ 'GET /lookup': [lookupRow(), lookupRow({ itemCode: 'CONS-SPEC', itemName: 'Specialist Consultation' })] })
  const user = userEvent.setup()
  renderWithProviders(<MedicalEligibilityLookupPage />)
  expect(await screen.findByText(/Specialist Consultation/)).toBeInTheDocument()
  expect(apiClient.get).toHaveBeenCalledWith('/v1/medical/rate-masters/lookup', {
    params: { category: 'CONSULTATION', term: undefined },
  })
  await user.type(screen.getByLabelText(/Search term/), 'MRI')
  await user.click(screen.getByRole('button', { name: 'Search' }))
  await waitFor(() => expect(apiClient.get).toHaveBeenCalledWith('/v1/medical/rate-masters/lookup', {
    params: { category: 'CONSULTATION', term: 'MRI' },
  }))
  await user.clear(screen.getByLabelText(/Search term/))
  await user.click(screen.getByRole('button', { name: 'Search' }))
  expect(screen.getByText(/General Consultation/)).toBeInTheDocument()
  expect(screen.getByText(/Specialist Consultation/)).toBeInTheDocument()
})
