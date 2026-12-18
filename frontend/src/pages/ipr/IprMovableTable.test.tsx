import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { MovableCategoryTable } from './IprDetails'
import { emptyMovable, type IprForm, type IprProfile } from './ipr'
const profile = { name: 'Sample', dependents: [] } as unknown as IprProfile
const form: IprForm = { nilReturn: true, properties: [], declaration: true, nilMovables: true, movableAssets: [], nilLiabilities: true, liabilities: [] }
describe('Fixed Form II template', () => {
  it('retains nine category rows and all five original owner columns for a nil return', () => {
    render(<MovableCategoryTable profile={profile} form={form} />)
    const table = screen.getByRole('table')
    expect(within(table).getAllByRole('row')).toHaveLength(10)
    expect(within(table).getAllByText('NIL')).toHaveLength(45)
    expect(within(table).getByText('Dependent 3')).toBeTruthy()
    expect(within(table).getByText('(ix)')).toBeTruthy()
  })
  it('fills the relevant category while leaving undeclared categories NIL', () => {
    render(<MovableCategoryTable profile={profile} form={{ ...form, nilMovables: false, movableAssets: [{ ...emptyMovable(), category: 'BANK_DEPOSIT', amount: 100000 }] }} />)
    expect(screen.getAllByText('NIL')).toHaveLength(44)
    expect(screen.getByText('₹1,00,000.00')).toBeTruthy()
  })
})
