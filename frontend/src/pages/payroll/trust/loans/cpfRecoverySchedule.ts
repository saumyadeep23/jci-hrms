import type { CpfLoanApplicationResponse, CpfLoanProjectedScheduleResponse } from '../../../../types/api'

type DatedSchedule = Omit<CpfLoanProjectedScheduleResponse, 'installments'> & {
  installments: (CpfLoanProjectedScheduleResponse['installments'][number] & {
    recoveryMonth: number
    recoveryYear: number
  })[]
}

/** Same principal-then-interest projection as the server, from the desk's loaded loan.
 * Work in paise to avoid floating point residuals creating extra instalments. */
export function projectCpfRecoverySchedule(loan: CpfLoanApplicationResponse, today = new Date()): DatedSchedule {
  const unavailable = (reason: string): DatedSchedule => ({
    available: false, unavailableReason: reason, assumptionNote: null, installments: [],
  })
  if (loan.status !== 'DISBURSED') return unavailable(`This loan is ${loan.status} - a recovery schedule only exists once a loan is DISBURSED`)
  const result: DatedSchedule = { available: true, unavailableReason: null,
    assumptionNote: 'Projected from the outstanding balances loaded in this desk. Principal is recovered first, followed by interest. Months assume one standard instalment per payroll cycle. Pending past recoveries are projected from the current month, with no missed deduction, cash settlement or policy change.', installments: [] }
  if (loan.isPreclosed || loan.recoveryPhase === 'CLOSED') return result
  const currentPeriod = today.getFullYear() * 12 + today.getMonth()
  const start = loan.recoveryCommencementPeriod?.match(/^(\d{4})-(0[1-9]|1[0-2])$/)
  const disbursed = loan.disbursedAt ? new Date(loan.disbursedAt) : null
  const commencement = start ? Number(start[1]) * 12 + Number(start[2]) - 1
    : disbursed && !Number.isNaN(disbursed.getTime())
      ? disbursed.getFullYear() * 12 + disbursed.getMonth() + 1 : currentPeriod
  let period = Math.max(currentPeriod, commencement + loan.recoveredInstallments + loan.recoveredInterestInstallments)
  for (const phase of ['PRINCIPAL', 'INTEREST'] as const) {
    if (phase === 'PRINCIPAL' && loan.recoveryPhase !== 'PRINCIPAL') continue
    const principal = phase === 'PRINCIPAL'
    const balance = principal ? loan.outstandingBalance : loan.outstandingInterest
    const standard = principal ? loan.monthlyRecoveryPrincipal : loan.monthlyRecoveryInterest
    if (!Number.isFinite(balance) || balance < 0) return unavailable(`Invalid ${phase.toLowerCase()} balance; reconcile the loan record.`)
    let remaining = Math.round(balance * 100)
    const step = Math.round(standard * 100)
    if (remaining === 0) continue
    if (!Number.isFinite(step) || step <= 0 || Math.ceil(remaining / step) > 1200) {
      return unavailable(`No valid standard ${phase.toLowerCase()} instalment is recorded for this loan.`)
    }
    let installmentNo = principal ? loan.recoveredInstallments : loan.recoveredInterestInstallments
    while (remaining > 0) {
      const amount = Math.min(step, remaining)
      remaining -= amount
      result.installments.push({ installmentNo: ++installmentNo, phase, amount: amount / 100, balanceAfter: remaining / 100,
        recoveryMonth: period % 12 + 1, recoveryYear: Math.floor(period / 12) })
      period++
    }
  }
  return result
}
