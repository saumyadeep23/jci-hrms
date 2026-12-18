import { ErrorState, LoadingState } from '../../../../components/common/ui'
import type { CpfApplicationEligibilityResponse, CpfRepaymentPreview } from '../../../../types/api'
import { repaymentPhases } from './cpfEligibilityUi'

export interface CpfSanctionPreview {
  serverDate: string
  sanctionDate: string
  backlogDateEnabled: boolean
  balanceAsOf: string | null
  headBalances: { headCode: string; headName: string; availableBalance: number; proposedDebit: number; balanceAfterDebit: number; debitAllowed: boolean }[]
  eligibility: CpfApplicationEligibilityResponse
  repaymentPreview: CpfRepaymentPreview | null
  previousWithdrawals: { ledgerId: number; date: string; reference: string | null; description: string | null; totalDebit: number }[]
  canSanction: boolean
  validationMessage: string | null
  recoveryCommencementPeriod: string | null
}
const money = (value: number) => `₹${Number(value).toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
export const formatCpfDate = (value: string) => { const iso = value.slice(0, 10).split('-'); return `${iso[2]}-${iso[1]}-${iso[0]}` }
export const formatCpfPeriod = (value: string) => new Date(`${value}-01T00:00:00`).toLocaleDateString('en-IN', { month: 'long', year: 'numeric' })
export const offsetCpfPeriod = (value: string, months: number) => {
  const [year, month] = value.split('-').map(Number)
  const period = new Date(year, month - 1 + months, 1)
  return `${period.getFullYear()}-${String(period.getMonth() + 1).padStart(2, '0')}`
}

export function CpfSanctionPreviewPanel({ data, loading, error, headDebits, onHeadDebitChange, onResetDebits }: {
  data?: CpfSanctionPreview; loading: boolean; error?: string; headDebits?: Record<string, string> | null
  onHeadDebitChange?: (code: string, value: string) => void; onResetDebits?: () => void
}) {
  if (error) return <ErrorState message={error} />
  if (!data) return <LoadingState label="Loading fund balances and sanction preview..." />
  const repayment = data.repaymentPreview
  return <div className="space-y-4" aria-live="polite">
    {loading && <p className="text-xs text-slate-500">Updating preview...</p>}
    <section className="rounded-lg border border-slate-200 p-3">
      <h3 className="font-medium text-slate-800">Head-wise fund balance</h3>
      <p className="mb-2 text-xs text-slate-500">Current ledger balances{data.balanceAsOf ? ` · latest entry ${formatCpfDate(data.balanceAsOf)}` : ' · no ledger entries'}. Figures are revalidated at sanction and disbursement.</p>
      <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr className="border-b text-xs text-slate-500"><th className="p-2">Fund head</th><th className="p-2 text-right">Available</th><th className="p-2 text-right">Proposed debit</th><th className="p-2 text-right">After debit</th></tr></thead>
        <tbody>{data.headBalances.map(head => <tr key={head.headCode} className="border-b"><td className="p-2">{head.headName}{!head.debitAllowed && <p className="text-xs text-slate-500">Not eligible for this purpose</p>}</td><td className="p-2 text-right">{money(head.availableBalance)}</td><td className="p-2 text-right">{onHeadDebitChange && head.debitAllowed ? <input aria-label={`Proposed debit - ${head.headName}`} type="number" min="0" max={head.availableBalance} step="0.01" className="w-36 rounded border border-slate-300 p-2 text-right" value={headDebits?.[head.headCode] ?? String(head.proposedDebit)} onChange={event => onHeadDebitChange(head.headCode, event.target.value)} /> : money(head.proposedDebit)}</td><td className="p-2 text-right">{money(head.balanceAfterDebit)}</td></tr>)}</tbody></table></div>
      <div className="mt-2 flex flex-wrap items-center justify-between gap-2 text-sm"><span>Debit total: <strong>{money(data.headBalances.reduce((sum, head) => sum + Number(headDebits?.[head.headCode] ?? head.proposedDebit), 0))}</strong></span>{headDebits && onResetDebits && <button type="button" className="text-brand-forest underline" onClick={onResetDebits}>Restore automatic allocation</button>}</div>
      <p className="mt-1 text-xs text-slate-500">Change the split across eligible heads as required. The debit total must equal the sanctioned amount. Your approved split is retained at disbursement.</p>
      <p className="mt-2 text-sm">Maximum eligible amount: <strong>{money(data.eligibility.eligibleAmount)}</strong></p>
    </section>
    <section className="rounded-lg border border-slate-200 p-3">
      <h3 className="mb-2 font-medium text-slate-800">Previous withdrawals / advances</h3>
      {data.previousWithdrawals.length === 0 ? <p className="text-sm text-slate-500">No previous withdrawals recorded in the CPF ledger.</p> : <div className="max-h-56 overflow-auto"><table className="w-full text-left text-sm"><thead><tr className="border-b text-xs text-slate-500"><th className="p-2">Date</th><th className="p-2">Reference / Details</th><th className="p-2 text-right">Amount</th></tr></thead><tbody>{data.previousWithdrawals.map(row => <tr key={row.ledgerId} className="border-b"><td className="p-2 whitespace-nowrap">{formatCpfDate(row.date)}</td><td className="p-2">{row.reference || 'Ledger withdrawal'}<p className="text-xs text-slate-500">{row.description}</p></td><td className="p-2 text-right">{money(row.totalDebit)}</td></tr>)}</tbody></table></div>}
    </section>
    {repayment && <section className="rounded-lg border border-slate-200 bg-slate-50 p-3">
      <h3 className="mb-2 font-medium text-slate-800">Recovery schedule (temporary loan)</h3>
      {data.recoveryCommencementPeriod && <p className="mb-2 text-sm"><strong>{data.sanctionDate < data.serverDate ? 'Recovery commencement' : 'Expected recovery commencement'}: {formatCpfPeriod(data.recoveryCommencementPeriod)}</strong><span className="block text-xs text-slate-500">{data.sanctionDate < data.serverDate ? `Backlog entry: recovery starts in the month after sanction dated ${formatCpfDate(data.sanctionDate)}. This commencement is saved in the CPF application and linked loan record.` : `If disbursed in ${formatCpfPeriod(data.serverDate.slice(0, 7))}. For current sanctions, recovery starts after actual disbursement.`}</span></p>}
      <div className="mb-3 flex flex-wrap gap-4 text-sm"><span>Principal: {money(repayment.principalAmount)}</span><span>Total interest: {money(repayment.totalInterest)}</span><span>Total recovery: <strong>{money(repayment.totalRecovery)}</strong></span></div>
      <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr className="border-b text-xs text-slate-500"><th className="p-2">Phase</th><th className="p-2">Installments</th><th className="p-2">Recovery period</th><th className="p-2 text-right">Per installment</th><th className="p-2 text-right">Phase total</th></tr></thead><tbody>{repaymentPhases(repayment).map(phase => <tr key={phase.label} className="border-b"><td className="p-2">{phase.label}</td><td className="p-2">{phase.startInstallment}-{phase.endInstallment} ({phase.installmentCount})</td><td className="p-2">{data.recoveryCommencementPeriod ? `${formatCpfPeriod(offsetCpfPeriod(data.recoveryCommencementPeriod, phase.startInstallment - 1))} – ${formatCpfPeriod(offsetCpfPeriod(data.recoveryCommencementPeriod, phase.endInstallment - 1))}` : 'Pending commencement'}</td><td className="p-2 text-right">{money(phase.perInstallmentAmount)}</td><td className="p-2 text-right">{money(phase.phaseTotal)}</td></tr>)}</tbody></table></div>
      <p className="mt-2 text-xs text-slate-500">Interest recovery starts after principal is fully recovered. Final installments adjust for rounding. Scheduled periods do not mark installments as paid; actual recoveries remain recorded separately.</p>
    </section>}
    {!data.canSanction && data.validationMessage && <ErrorState message={data.validationMessage} />}
  </div>
}
