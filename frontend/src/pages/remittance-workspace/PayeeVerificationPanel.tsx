import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { apiClient } from '../../api/client'
import { useAuth } from '../../auth/AuthContext'
import { Modal } from '../../components/common/Modal'
import { Card, ErrorState, LoadingState, PrimaryButton, SecondaryButton } from '../../components/common/ui'
import { useToast } from '../../components/common/ToastProvider'
import { describeApiError } from '../../lib/apiError'
import { formatInstantIST } from '../../lib/date'

const BASE = '/v1/remittance/payees'
const HR = 'REMITTANCE_PAYEE_ENTITLEMENT_VERIFY'
const field = 'w-full rounded border border-slate-300 px-2 py-1.5'
type Summary = { id: number; reference: string; sourceType: string; employee: string; employeeCode: string; recipient: string; amount: number; deceased: boolean; split: boolean; parentId: number | null; verified: boolean; entitlementVerified: boolean; locked?: boolean }
type Recipient = { type: string; nomineeId: number | null; name: string; relationship: string; share: number }
type Profile = Recipient & { accountHolder: string; accountNo: string | null; bankName: string; branch: string; ifsc: string; bankProofId: number | null; entitlementProofId: number | null; hrVerifiedBy: number | null }
type Proof = { id: number; category: string; filename: string; mime: string }
type Detail = { bill: Summary; profile: Profile | null; maskedAccount: string | null; bankName: string | null; branch: string | null; ifsc: string | null; documents: Proof[]; nominees: { id: number; name: string; relationship: string; nominationType: string; share: number }[]; recipients: Summary[]; history: { action_type: string; actor: string; remarks: string; acted_at: string }[]; reviewToken: string }
const money = (v: number) => `₹${v.toLocaleString('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`

export function PayeeVerificationPanel() {
  const [selected, setSelected] = useState<number | null>(null)
  const [pendingOnly, setPendingOnly] = useState(true)
  const query = useQuery({ queryKey: ['remittance-payees'], queryFn: async () => (await apiClient.get<Summary[]>(BASE)).data })
  const rows = (query.data ?? []).filter(b => !pendingOnly || !b.verified)
  return <Card>
    <h3 className="font-semibold">Awaiting payee verification</h3>
    <p className="mt-1 text-sm text-slate-600">Sanctioned claim payments appear here before Ready for Payment. For deceased employees, allocate nominees or legal heirs, record bank details and proofs, obtain HR entitlement confirmation, then verify each payee.</p>
    <label className="my-3 flex gap-2 text-sm"><input type="checkbox" checked={pendingOnly} onChange={e => setPendingOnly(e.target.checked)} />Show only payments awaiting verification</label>
    {query.isLoading && <LoadingState label="Loading sanctioned payments" />}
    {query.isError && <ErrorState message={describeApiError(query.error, 'Could not load payee verification queue')} retry={() => query.refetch()} />}
    {query.isSuccess && rows.length === 0 && <p>No payments awaiting payee verification in your permitted scope.</p>}
    <div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr><th>Bill / employee</th><th>Recipient</th><th>Amount</th><th>Checks</th><th /></tr></thead>
      <tbody>{rows.map(b => <tr className="border-t" key={b.id}><td className="p-2">{b.reference || b.sourceType}<div>{b.employee} ({b.employeeCode})</div></td><td>{b.split ? 'Separate recipient payments' : b.recipient}{b.deceased && <div className="text-xs text-amber-700">Deceased employee</div>}</td><td>{money(b.amount)}</td><td>{b.verified ? 'Payee verified' : b.parentId ? b.entitlementVerified ? 'Bank verification due' : 'HR entitlement confirmation due' : b.deceased ? 'Recipient allocation required' : 'Bank verification due'}</td><td><SecondaryButton onClick={() => setSelected(b.id)}>Review payee</SecondaryButton></td></tr>)}</tbody>
    </table></div>
    {selected !== null && <PayeeModal id={selected} select={setSelected} close={() => setSelected(null)} />}
  </Card>
}

function PayeeModal({ id, select, close }: { id: number; select: (id: number) => void; close: () => void }) {
  const query = useQuery({ queryKey: ['remittance-payee', id], queryFn: async () => (await apiClient.get<Detail>(`${BASE}/${id}`)).data })
  return <Modal title="Payment recipient and bank verification" onClose={close} maxWidthClassName="max-w-6xl">
    {query.isLoading && <LoadingState label="Loading recipient records" />}
    {query.isError && <ErrorState message={describeApiError(query.error, 'Could not load recipient')} />}
    {query.data && <PayeeForm key={`${id}-${query.data.reviewToken}`} data={query.data} select={select} />}
  </Modal>
}

function PayeeForm({ data, select }: { data: Detail; select: (id: number) => void }) {
  const { hasPermission } = useAuth()
  const canPrepare = hasPermission('REMITTANCE_PREPARE') && !data.bill.locked, canHr = hasPermission(HR) && !data.bill.locked
  const { show } = useToast(), cache = useQueryClient()
  const p = data.profile, b = data.bill
  const [recipients, setRecipients] = useState<Recipient[]>([{ type: 'NOMINEE', nomineeId: null, name: '', relationship: '', share: 100 }])
  const [bank, setBank] = useState({ accountHolder: p?.accountHolder ?? '', accountNo: '', ifsc: p?.ifsc ?? '', bankName: p?.bankName ?? '', branch: p?.branch ?? '' })
  const [confirmed, setConfirmed] = useState(false), [hrConfirmed, setHrConfirmed] = useState(false), [remarks, setRemarks] = useState('')
  const [preview, setPreview] = useState<Proof | null>(null)
  const bankDirty = Boolean(p && (bank.accountNo.trim() || bank.accountHolder !== (p.accountHolder ?? '') || bank.ifsc !== (p.ifsc ?? '') || bank.bankName !== (p.bankName ?? '') || bank.branch !== (p.branch ?? '')))
  const mutation = useMutation({
    mutationFn: async ({ action, body }: { action: string; body: unknown }) => apiClient.post(`${BASE}/${b.id}/${action}`, body),
    onSuccess: () => { cache.invalidateQueries({ queryKey: ['remittance-payees'] }); cache.invalidateQueries({ queryKey: ['remittance-payee'] }); cache.invalidateQueries({ queryKey: ['remittance-ready-for-payment'] }); cache.invalidateQueries({ queryKey: ['travel-claim-finance-detail'] }); show({ tone: 'success', message: 'Payment recipient record saved.' }) },
    onError: error => show({ tone: 'error', message: describeApiError(error, 'Could not save recipient verification') }),
  })
  const run = (action: string, body: Record<string, unknown>) => mutation.mutate({ action, body: { ...body, reviewToken: data.reviewToken } })
  const upload = (category: string, file: File | undefined) => { if (!file) return; const body = new FormData(); body.append('category', category); body.append('file', file); body.append('reviewToken', data.reviewToken); mutation.mutate({ action: 'documents', body }) }
  const updateRecipient = (i: number, change: Partial<Recipient>) => setRecipients(rows => rows.map((r, j) => i === j ? { ...r, ...change } : r))
  return <div className="space-y-4 text-sm">
    <p className="font-semibold">{b.reference} · {b.employee} ({b.employeeCode}) · {money(b.amount)}</p>
    {b.locked && <p className="text-amber-800">This payment is allocated or processed. Recipient and bank instructions are read-only.</p>}
    {b.parentId && <p>Recipient: {b.recipient} · {p?.relationship} · Share {p?.share}%</p>}
    {b.split && <section><h4 className="font-semibold">Allocated recipient payments</h4><p>The original bill cannot also be paid.</p>{canPrepare && <div className="my-2 flex gap-2"><input aria-label="Reason for correcting recipient allocation" className={field} maxLength={500} placeholder="Reason for correcting recipient allocation" value={remarks} onChange={e => setRemarks(e.target.value)} /><SecondaryButton disabled={mutation.isPending || !remarks.trim()} onClick={() => run('reset-recipients', { remarks })}>Reset unallocated recipients</SecondaryButton></div>}{data.recipients.map(r => <div className="my-2 flex gap-4" key={r.id}><span>{r.recipient} · {money(r.amount)}</span><SecondaryButton onClick={() => select(r.id)}>Review recipient</SecondaryButton></div>)}</section>}
    {b.deceased && !b.parentId && !b.split && <section className="space-y-3">
      <p>Confirm entitlement separately for this payment head. Nomination for one benefit does not automatically establish entitlement to this bill.</p>
      {canPrepare && <>{recipients.map((r, i) => <div key={i} className="grid grid-cols-2 gap-2 rounded border p-3">
        <label>Recipient type<select aria-label={`Recipient type ${i + 1}`} className={field} value={r.type} onChange={e => updateRecipient(i, { type: e.target.value, nomineeId: null })}><option value="NOMINEE">Recorded nominee</option><option value="LEGAL_HEIR">Legal heir / entitled recipient</option></select></label>
        {r.type === 'NOMINEE' ? <label>Nominee<select aria-label={`Nominee ${i + 1}`} className={field} value={r.nomineeId ?? ''} onChange={e => updateRecipient(i, { nomineeId: Number(e.target.value) })}><option value="">Select recorded nominee</option>{data.nominees.map(n => <option key={n.id} value={n.id}>{n.name} · {n.relationship} · {n.nominationType}</option>)}</select></label> : <><label>Name<input aria-label={`Recipient name ${i + 1}`} className={field} maxLength={150} value={r.name} onChange={e => updateRecipient(i, { name: e.target.value })} /></label><label>Relationship<input className={field} maxLength={50} value={r.relationship} onChange={e => updateRecipient(i, { relationship: e.target.value })} /></label></>}
        <label>Approved share (%)<input aria-label={`Share ${i + 1}`} type="number" min="0.01" max="100" step="0.01" className={field} value={r.share} onChange={e => updateRecipient(i, { share: Number(e.target.value) })} /></label>
        {recipients.length > 1 && <SecondaryButton onClick={() => setRecipients(rows => rows.filter((_, j) => i !== j))}>Remove recipient</SecondaryButton>}
      </div>)}<div className="flex gap-3"><SecondaryButton disabled={recipients.length >= 20} onClick={() => setRecipients(rows => [...rows, { type: 'NOMINEE', nomineeId: null, name: '', relationship: '', share: 0 }])}>Add recipient</SecondaryButton><PrimaryButton disabled={mutation.isPending || Math.abs(recipients.reduce((n, r) => n + r.share, 0) - 100) > .0001 || recipients.some(r => r.share <= 0 || (r.type === 'NOMINEE' ? !r.nomineeId : !r.name.trim() || !r.relationship.trim()))} onClick={() => run('recipients', { recipients })}>Allocate recipient payments</PrimaryButton></div></>}
    </section>}
    {p && <section className="space-y-3">
      <h4 className="font-semibold">Recipient bank details</h4><p>Saved account: {data.maskedAccount ?? 'Not entered'}. Changes require fresh supporting proofs and verification.</p>
      <div className="grid grid-cols-2 gap-3">{(['accountHolder', 'accountNo', 'ifsc', 'bankName', 'branch'] as const).map(key => <label key={key}>{{ accountHolder: 'Account holder', accountNo: 'Account number (leave blank to retain saved account)', ifsc: 'IFSC', bankName: 'Bank name', branch: 'Branch' }[key]}<input aria-label={key} autoComplete="off" disabled={!canPrepare || mutation.isPending} className={field} value={bank[key]} onChange={e => { setBank(current => ({ ...current, [key]: e.target.value })); setConfirmed(false) }} /></label>)}</div>
      {canPrepare && <PrimaryButton disabled={mutation.isPending || !bankDirty} onClick={() => run('bank', bank)}>Save bank details</PrimaryButton>}
      {bankDirty && <p className="text-amber-800">Save the changed bank details before uploading proofs or confirming verification.</p>}
      <p>Upload bank proof (cancelled cheque, passbook or statement) and entitlement proof. PDF, PNG or JPEG; maximum 8 MB each.</p>
      {canPrepare && <div className="grid grid-cols-2 gap-3">{['BANK_PROOF', 'ENTITLEMENT'].map(category => <label key={category}>{category === 'BANK_PROOF' ? 'Bank proof' : 'Entitlement proof'}<input aria-label={category} type="file" accept="application/pdf,image/png,image/jpeg" disabled={mutation.isPending || bankDirty || !data.maskedAccount} onChange={e => upload(category, e.target.files?.[0])} /></label>)}</div>}
      <div>{data.documents.map(d => <div key={d.id}><SecondaryButton onClick={() => setPreview(d)}>{d.category}: {d.filename} ({d.id === p.bankProofId || d.id === p.entitlementProofId ? 'current proof' : 'earlier version'})</SecondaryButton></div>)}</div>
      {preview && <ProofPreview billId={b.id} document={preview} />}
      <p>HR entitlement confirmation: {p.hrVerifiedBy ? 'Complete' : 'Pending'}</p>
      {canHr && !p.hrVerifiedBy && <><label>HR entitlement remarks<textarea aria-label="HR entitlement remarks" maxLength={2000} className={field} value={remarks} onChange={e => { setRemarks(e.target.value); setHrConfirmed(false) }} /></label><label className="flex gap-2"><input type="checkbox" checked={hrConfirmed} onChange={e => setHrConfirmed(e.target.checked)} />I have checked the recipient's entitlement and share for this payment against the supporting records.</label><PrimaryButton disabled={mutation.isPending || !hrConfirmed || !remarks.trim() || !p.bankProofId || !p.entitlementProofId} onClick={() => run('entitlement', { checked: hrConfirmed, remarks })}>Confirm HR entitlement</PrimaryButton></>}
    </section>}
    {!b.deceased && !p && <section><h4 className="font-semibold">Employee bank details from PIMS</h4><p>{data.bankName ?? 'Bank missing'} · {data.branch} · Account {data.maskedAccount ?? 'Missing'} · IFSC {data.ifsc ?? 'Missing'}</p></section>}
    {!b.split && (!b.deceased || b.parentId) && canPrepare && <section className="space-y-2">
      <label className="flex gap-2"><input aria-label="Confirm payee and bank verification" type="checkbox" checked={confirmed} onChange={e => setConfirmed(e.target.checked)} />I have checked the recipient and bank details against the supporting records.</label>
      <PrimaryButton disabled={mutation.isPending || bankDirty || !confirmed || (p ? !p.hrVerifiedBy : !data.maskedAccount || !data.ifsc)} onClick={() => run('verify', { checked: confirmed })}>Verify payee for remittance</PrimaryButton>
    </section>}
    {b.verified && <p className="font-medium text-green-800">Payee verified. This payment is available under Ready for Payment until allocated to a batch.</p>}
    <details><summary>Verification history</summary>{data.history.map((h, i) => <p key={i}>{formatInstantIST(h.acted_at)} IST · {h.actor} · {h.action_type.replaceAll('_', ' ')} · {h.remarks}</p>)}</details>
  </div>
}

function ProofPreview({ billId, document }: { billId: number; document: Proof }) {
  const [url, setUrl] = useState<string | null>(null), [error, setError] = useState('')
  useEffect(() => {
    let disposed = false, objectUrl: string | null = null
    setUrl(null); setError('')
    apiClient.get<Blob>(`${BASE}/${billId}/documents/${document.id}`, { responseType: 'blob' }).then(r => {
      if (disposed) return
      objectUrl = URL.createObjectURL(new Blob([r.data], { type: document.mime })); setUrl(objectUrl)
    }).catch(e => { if (!disposed) setError(describeApiError(e, 'Could not preview proof')) })
    return () => { disposed = true; if (objectUrl) URL.revokeObjectURL(objectUrl) }
  }, [billId, document.id, document.mime])
  return <div>{error && <ErrorState message={error} />}{url && (document.mime === 'application/pdf' ? <iframe title="Payee supporting proof" src={url} className="h-[50vh] w-full border" /> : <img alt="Payee supporting proof" src={url} className="max-h-[50vh]" />)}</div>
}
