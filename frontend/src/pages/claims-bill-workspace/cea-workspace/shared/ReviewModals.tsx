import { useState } from 'react'
import { DatePicker } from '../../../../components/common/DatePicker'
import { Modal } from '../../../../components/common/Modal'
import { PrimaryButton, SecondaryButton } from '../../../../components/common/ui'
import type { CeaClaimBillPassRequest, CeaClaimResponse } from '../../../../types/api'
import { formatInr } from './ceaShared'

export function VerifyModal({
  claim,
  onClose,
  onConfirm,
  isPending,
}: {
  claim: CeaClaimResponse
  onClose: () => void
  onConfirm: (amount: string, remarks: string) => void
  isPending: boolean
}) {
  const [amount, setAmount] = useState(String(claim.admissibleAmount))
  const [remarks, setRemarks] = useState('')
  return (
    <Modal title={`Verify Claim ${claim.claimNo}`} onClose={onClose} maxWidthClassName="max-w-md">
      <p className="mb-3 text-xs text-slate-500">
        {claim.employeeCode} · {claim.fullName} · Dependent: {claim.dependentName}
      </p>
      <label className="mb-1 block text-xs font-medium text-slate-600">Verified admissible amount (&#8377;) *</label>
      <input
        type="number"
        min={0}
        step={0.01}
        value={amount}
        onChange={(e) => setAmount(e.target.value)}
        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
      />
      <p className="mt-1 text-xs text-slate-400">Claimed: {formatInr(claim.claimedAmount)}. Pre-filled with the system-computed amount - adjust with a remark if needed.</p>
      <label className="mb-1 mt-3 block text-xs font-medium text-slate-600">Officer remarks</label>
      <textarea
        value={remarks}
        onChange={(e) => setRemarks(e.target.value)}
        rows={2}
        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
      />
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton type="button" onClick={onClose}>
          Cancel
        </SecondaryButton>
        <PrimaryButton type="button" disabled={amount.trim() === '' || Number(amount) < 0 || isPending} onClick={() => onConfirm(amount, remarks)}>
          Confirm HR Verification
        </PrimaryButton>
      </div>
    </Modal>
  )
}

export function PassBillModal({
  claim,
  onClose,
  onConfirm,
  isPending,
}: {
  claim: CeaClaimResponse
  onClose: () => void
  onConfirm: (data: CeaClaimBillPassRequest) => void
  isPending: boolean
}) {
  const today = new Date().toISOString().slice(0, 10)
  const [passedAmount, setPassedAmount] = useState(String(claim.admissibleAmount))
  const [billNo, setBillNo] = useState('')
  const [billDate, setBillDate] = useState(today)
  const [sanctionOrderNo, setSanctionOrderNo] = useState('')
  const [sanctionDate, setSanctionDate] = useState(today)
  const [remarks, setRemarks] = useState('')

  const valid =
    passedAmount.trim() !== '' && Number(passedAmount) > 0 && billNo.trim() !== '' && billDate !== '' && sanctionOrderNo.trim() !== '' && sanctionDate !== ''

  return (
    <Modal title={`Sanction & Bill Details — Claim ${claim.claimNo}`} onClose={onClose} maxWidthClassName="max-w-lg">
      <p className="mb-3 text-xs text-slate-500">
        {claim.employeeCode} · {claim.fullName} · Dependent: {claim.dependentName} · HR-verified admissible: {formatInr(claim.admissibleAmount)}
      </p>
      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Sanctioned amount (&#8377;) *</label>
          <input
            type="number"
            min={0.01}
            step={0.01}
            value={passedAmount}
            onChange={(e) => setPassedAmount(e.target.value)}
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Sanction order number *</label>
          <input
            value={sanctionOrderNo}
            onChange={(e) => setSanctionOrderNo(e.target.value)}
            placeholder="e.g. FIN/CEA/030"
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Sanction date *</label>
          <DatePicker value={sanctionDate} onChange={setSanctionDate} />
        </div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Bill number *</label>
          <input
            value={billNo}
            onChange={(e) => setBillNo(e.target.value)}
            placeholder="e.g. CEA/B/038"
            className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
          />
        </div>
        <div>
          <label className="mb-1 block text-xs font-medium text-slate-600">Bill date *</label>
          <DatePicker value={billDate} onChange={setBillDate} />
        </div>
      </div>
      <label className="mb-1 mt-3 block text-xs font-medium text-slate-600">Officer remarks</label>
      <textarea
        value={remarks}
        onChange={(e) => setRemarks(e.target.value)}
        rows={2}
        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
      />
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton type="button" onClick={onClose}>
          Cancel
        </SecondaryButton>
        <PrimaryButton
          type="button"
          disabled={!valid || isPending}
          onClick={() => onConfirm({ passedAmount: Number(passedAmount), billNo, billDate, sanctionOrderNo, sanctionDate, remarks })}
        >
          Confirm Finance Sanction
        </PrimaryButton>
      </div>
    </Modal>
  )
}

export function RejectModal({
  claim,
  onClose,
  onConfirm,
  isPending,
}: {
  claim: CeaClaimResponse
  onClose: () => void
  onConfirm: (reason: string) => void
  isPending: boolean
}) {
  const [reason, setReason] = useState('')
  return (
    <Modal title={`Reject Claim ${claim.claimNo}`} onClose={onClose} maxWidthClassName="max-w-md">
      <label className="mb-1 block text-xs font-medium text-slate-600">Reason for rejection *</label>
      <textarea
        required
        autoFocus
        value={reason}
        onChange={(e) => setReason(e.target.value)}
        rows={3}
        className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
        placeholder="Reason for rejecting this claim..."
      />
      <div className="mt-4 flex justify-end gap-2">
        <SecondaryButton type="button" onClick={onClose}>
          Cancel
        </SecondaryButton>
        <PrimaryButton type="button" disabled={reason.trim() === '' || isPending} onClick={() => onConfirm(reason.trim())}>
          Confirm Rejection
        </PrimaryButton>
      </div>
    </Modal>
  )
}
