import { describe, expect, it } from 'vitest'
import { cpfSalaryRecoveryFixtures } from '../../../test/cpfSalaryRecoveryFixtures'
import { diversionHeads, salaryPassbookRows } from './cpfPassbookRows'
import type { CpfTrustLedgerEntryResponse as Entry } from '../../../types/api'

const row = (changes: Partial<Entry>): Entry => ({ id: 1, employeeId: 114, salMonth: 11, salYear: 2026,
  valueDate: '2026-11-30', entryType: 'PAYROLL_MONTHLY', eeShareCredit: 5303, erShareCredit: 5303,
  eeShareDebit: 0, erShareDebit: 0, vpfDebit: 0, sancCpfLoan: 0, sancNrwEe: 0, sancNrwEr: 0,
  sancNrwVpf: 0, loanRepayPrincipal: 0, loanRepayInterest: 0, runningTotalBalance: 100000,
  runningLoanCpfBalance: 244800, payrollRunId: null, referenceDocNo: 'CPFSAL26-5770-C', ...changes } as Entry)

describe('CPF salary passbook', () => {
  it.each(cpfSalaryRecoveryFixtures)('combines migrated salary recovery for member %s, month %s', (employeeId, salMonth, reference, contribution, principal, interest) => {
    const result = salaryPassbookRows([
      row({ employeeId, salMonth, eeShareCredit: contribution, referenceDocNo: reference.replace(/[PI]$/, 'C') }),
      row({ id: 2, employeeId, salMonth, entryType: 'LOAN_REPAYMENT', referenceDocNo: reference,
        eeShareCredit: principal + interest, loanRepayPrincipal: principal, loanRepayInterest: interest }),
    ])
    expect(result).toHaveLength(1)
    expect(result[0]).toMatchObject({ eeShareCredit: contribution, loanRepayPrincipal: principal, loanRepayInterest: interest })
  })

  it('shows actual VPF debit once and maps generic legacy CPF to EMP', () => {
    expect(diversionHeads(row({ vpfDebit: 244800, sancCpfLoan: 244800 }))).toEqual([0, 0, 244800])
    expect(diversionHeads(row({ sancCpfLoan: 20000, sancNrwEe: 500, sancNrwEr: 100 }))).toEqual([20500, 100, 0])
  })
  it('keeps contributions distinct from salary EMI and uses the final receipt balance', () => {
    const salary = row({})
    const recovery = row({ id: 2, entryType: 'LOAN_REPAYMENT', referenceDocNo: 'CPFSAL26-5770-P',
      eeShareCredit: 5100, erShareCredit: 0, loanRepayPrincipal: 5100, runningTotalBalance: 105100,
      runningLoanCpfBalance: 239700 })
    const result = salaryPassbookRows([salary, recovery])
    expect(result).toHaveLength(1)
    expect(result[0]).toMatchObject({ eeShareCredit: 5303, loanRepayPrincipal: 5100,
      runningTotalBalance: 105100, runningLoanCpfBalance: 239700 })
    expect(salary.loanRepayPrincipal).toBe(0)
  })
  it('does not absorb cash payments or unrelated salary recoveries', () => {
    expect(salaryPassbookRows([row({}), row({ id: 2, entryType: 'LOAN_REPAYMENT',
      referenceDocNo: 'CASH-123', loanRepayPrincipal: 1000 })])).toHaveLength(2)
  })
})
