import { describe, expect, it } from 'vitest'
import type { CpfLoanApplicationResponse as Loan } from '../../../../types/api'
import { cpfRunningLoanFixtures } from '../../../../test/cpfRunningLoanFixtures'
import { projectCpfRecoverySchedule } from './cpfRecoverySchedule'

describe('CPF running loan schedules', () => {
  it('continues across December and the principal-to-interest transition', () => {
    const result = projectCpfRecoverySchedule({ status: 'DISBURSED', recoveryPhase: 'PRINCIPAL',
      recoveryCommencementPeriod: '2026-11', recoveredInstallments: 1, recoveredInterestInstallments: 0,
      outstandingBalance: 5100, outstandingInterest: 100, monthlyRecoveryPrincipal: 5100,
      monthlyRecoveryInterest: 100 } as Loan, new Date(2026, 11, 17))
    expect(result.installments.map(r => [r.phase, r.recoveryMonth, r.recoveryYear])).toEqual([
      ['PRINCIPAL', 12, 2026], ['INTEREST', 1, 2027],
    ])
  })
  it('respects a future commencement and projects arrears from the current month', () => {
    const loan = { status: 'DISBURSED', recoveryPhase: 'PRINCIPAL', recoveryCommencementPeriod: '2027-02',
      recoveredInstallments: 0, recoveredInterestInstallments: 0, outstandingBalance: 100,
      outstandingInterest: 0, monthlyRecoveryPrincipal: 100 } as Loan
    expect(projectCpfRecoverySchedule(loan, new Date(2026, 11, 17)).installments[0]).toMatchObject({ recoveryMonth: 2, recoveryYear: 2027 })
    expect(projectCpfRecoverySchedule({ ...loan, recoveryCommencementPeriod: '2026-01' }, new Date(2026, 11, 17)).installments[0])
      .toMatchObject({ recoveryMonth: 12, recoveryYear: 2026 })
  })
  it.each(cpfRunningLoanFixtures)('projects every remaining rupee for %s', (_reference, principal, interest, principalEmi, interestEmi, paidPrincipal, paidInterest) => {
    const result = projectCpfRecoverySchedule({ status: 'DISBURSED', recoveryPhase: 'PRINCIPAL',
      outstandingBalance: Number(principal), outstandingInterest: Number(interest), monthlyRecoveryPrincipal: Number(principalEmi),
      monthlyRecoveryInterest: Number(interestEmi), recoveredInstallments: paidPrincipal,
      recoveredInterestInstallments: paidInterest } as Loan)
    expect(result.available).toBe(true)
    for (const [phase, expected] of [['PRINCIPAL', principal], ['INTEREST', interest]] as const) {
      const rows = result.installments.filter(r => r.phase === phase)
      expect(rows.reduce((sum, r) => sum + Math.round(r.amount * 100), 0)).toBe(Math.round(Number(expected) * 100))
      expect(rows.at(-1)?.balanceAfter).toBe(0)
    }
    expect(result.installments.length).toBeLessThan(60)
  })
  it('stops invalid EMI data instead of looping', () => {
    expect(projectCpfRecoverySchedule({ status: 'DISBURSED', recoveryPhase: 'PRINCIPAL',
      outstandingBalance: 1000, monthlyRecoveryPrincipal: 0 } as Loan).available).toBe(false)
  })
})
