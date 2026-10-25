import { describe, expect, it } from 'vitest'
import { buildStatement } from './statementModel'
import type { TdsMonthlyRow, TdsYtdResponse } from './types'

const row = (month: number, amount: number, status = 'DISBURSED'): TdsMonthlyRow => ({ payrollMonth: month, payrollYear: 2026, batchExists: true, batchStatus: status, postedTdsAmount: amount, hasOverride: false, overrideCalculatedAmount: null, overrideOverriddenAmount: null, overrideReason: null })
const statement = (months: TdsMonthlyRow[]): TdsYtdResponse => ({ employeeId: 1, employeeCode: 'EMP-1', employeeName: 'Employee', financialYear: '2026-2027', ytdTotal: 999999, months })
const today = new Date('2026-09-30T12:00:00Z')

describe('personal TDS statement model', () => {
  it('uses an April to March sequence with the correct year', () => {
    const model = buildStatement(statement([]), [], today)
    expect(model.rows).toHaveLength(12)
    expect(model.rows[0]).toMatchObject({ month: 4, year: 2026 })
    expect(model.rows[11]).toMatchObject({ month: 3, year: 2027 })
  })
  it('excludes calculated and approved but unpaid payroll from deducted totals', () => {
    const model = buildStatement(statement([row(4, 11000), row(5, 22000, 'CALCULATED'), row(6, 33000, 'HR_FINALIZED')]), [], today)
    expect(model.ytd).toBe(11000)
    expect(model.actualCount).toBe(1)
    expect(model.rows[1]).toMatchObject({ status: 'Pending', actual: null, posted: 22000 })
  })
  it('projects future months using average actual deductions without filling past gaps', () => {
    const model = buildStatement(statement([row(4, 10000), row(5, 12000)]), [], today)
    expect(model.rows[2]).toMatchObject({ status: 'Pending', projected: null })
    expect(model.rows[6]).toMatchObject({ status: 'Projected', projected: 11000 })
    expect(model.projectedTotal).toBe(88000)
  })
  it('does not invent projections or gross salary for empty records', () => {
    const model = buildStatement(statement([]), [], today)
    expect(model.hasAmounts).toBe(false)
    expect(model.rows.every(r => r.gross === null && r.projected === null)).toBe(true)
  })
  it('counts zero TDS as a recorded deduction month', () => {
    const model = buildStatement(statement([row(4, 0)]), [], today)
    expect(model.actualCount).toBe(1)
    expect(model.rows[6].projected).toBe(0)
  })
  it('matches payslips by both month and year', () => {
    const slip = { tranId: 1, month: 4, year: 2025, batchNo: 'old', grossAmount: 100000, totalDeductions: 1000, netAmount: 99000, salaryHeld: false }
    expect(buildStatement(statement([]), [slip], today).rows[0].slip).toBeUndefined()
  })
  it('does not call a held salary an actual deduction', () => {
    const slip = { tranId: 1, month: 4, year: 2026, batchNo: 'held', grossAmount: 100000, totalDeductions: 1000, netAmount: 99000, salaryHeld: true }
    const model = buildStatement(statement([row(4, 1000)]), [slip], today)
    expect(model.ytd).toBe(0)
    expect(model.rows[0].status).toBe('Pending')
  })
  it('uses India time at the month boundary', () => {
    const model = buildStatement(statement([row(4, 1000)]), [], new Date('2026-09-30T19:00:00Z'))
    expect(model.rows[6].status).toBe('Pending')
    expect(model.rows[7].status).toBe('Projected')
  })
})
