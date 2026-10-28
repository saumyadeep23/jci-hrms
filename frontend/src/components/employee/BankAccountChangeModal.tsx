import { useState } from 'react'
import { useMutation, useQuery } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { SecondaryButton } from '../common/ui'
import type { IfscLookupResponse } from '../../types/api'

export function BankAccountChangeModal({ onClose, onSuccess }: { onClose: () => void; onSuccess: () => void }) {
  const [ifsc, setIfsc] = useState('')
  const [account, setAccount] = useState('')
  const [confirmation, setConfirmation] = useState('')
  const [reason, setReason] = useState('')
  const validFormat = /^[A-Z]{4}0[A-Z0-9]{6}$/.test(ifsc)
  const lookup = useQuery({
    queryKey: ['ess-bank-ifsc', ifsc],
    queryFn: async () => (await apiClient.get<IfscLookupResponse>(`/v1/finance/ifsc/${ifsc}`)).data,
    enabled: validFormat,
    retry: false,
  })
  const verified = validFormat && !lookup.isFetching && !lookup.isError && lookup.data?.found === true
    && lookup.data.ifsc === ifsc && !!lookup.data.bankName && !!lookup.data.branch
  const canSubmit = verified && /^\d{1,35}$/.test(account) && account === confirmation && !!reason.trim()
  const submit = useMutation({
    mutationFn: async () => {
      if (!canSubmit) throw new Error('Validate the IFSC and confirm the account number first.')
      return apiClient.post('/v1/ess/bank-account/change-requests', {
        bankIfsc: ifsc, bankName: lookup.data!.bankName, bankBranch: lookup.data!.branch,
        bankAccountNumber: account, reenterBankAccountNumber: confirmation, reason: reason.trim(),
      })
    },
    onSuccess,
  })
  const inputClass = 'mt-1 w-full rounded border p-2'
  return <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
    <form role="dialog" aria-modal="true" aria-labelledby="bank-change-title" className="max-h-[90vh] w-full max-w-lg space-y-3 overflow-y-auto rounded-lg bg-white p-5" onSubmit={e => { e.preventDefault(); if (canSubmit && !submit.isPending) submit.mutate() }}>
      <h2 id="bank-change-title" className="text-lg font-semibold">Request Bank Account Change</h2>
      <p className="text-sm text-slate-600">Submitting this request does not change your salary-disbursement account until Personnel approves it.</p>
      <label className="block text-sm">IFSC code<input required maxLength={11} value={ifsc} onChange={e => setIfsc(e.target.value.trim().toUpperCase())} className={inputClass} aria-describedby="ifsc-status" /></label>
      <div id="ifsc-status" aria-live="polite" className="text-sm">
        {ifsc && !validFormat && <p className="text-red-700">Enter a valid 11-character IFSC (e.g. SBIN0001234).</p>}
        {validFormat && lookup.isFetching && <p>Validating IFSC…</p>}
        {validFormat && !lookup.isFetching && !verified && <p className="text-red-700">{lookup.isError ? 'IFSC validation is unavailable.' : 'IFSC could not be verified.'} Check the code and try again. <button type="button" className="underline" onClick={() => lookup.refetch()}>Retry validation</button></p>}
        {verified && <p className="text-green-700">IFSC verified.</p>}
      </div>
      <label className="block text-sm">Bank name<input readOnly required value={verified ? lookup.data!.bankName! : ''} className={`${inputClass} bg-slate-50`} /></label>
      <label className="block text-sm">Bank branch<input readOnly required value={verified ? lookup.data!.branch! : ''} className={`${inputClass} bg-slate-50`} /></label>
      <label className="block text-sm">Bank account number<input required inputMode="numeric" pattern="[0-9]{1,35}" maxLength={35} value={account} onChange={e => setAccount(e.target.value)} className={inputClass} /></label>
      <label className="block text-sm">Reenter bank account number<input required inputMode="numeric" maxLength={35} value={confirmation} onChange={e => setConfirmation(e.target.value)} className={inputClass} /></label>
      {confirmation && confirmation !== account && <p className="text-sm text-red-700">Account numbers must match.</p>}
      <label className="block text-sm">Reason<textarea required value={reason} onChange={e => setReason(e.target.value)} className={inputClass} /></label>
      {submit.isError && <p role="alert" className="text-sm text-red-700">The request could not be submitted. Check IFSC validation and whether you already have a pending request, then try again.</p>}
      <div className="flex gap-2"><SecondaryButton type="submit" disabled={!canSubmit || submit.isPending}>{submit.isPending ? 'Submitting…' : 'Submit request'}</SecondaryButton><SecondaryButton type="button" disabled={submit.isPending} onClick={onClose}>Cancel</SecondaryButton></div>
    </form>
  </div>
}
