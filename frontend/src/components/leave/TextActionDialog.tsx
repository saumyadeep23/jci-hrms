import { useRef, useState } from 'react'
import { describeApiError } from '../../lib/apiError'
import { LC_MIN_TEXT } from '../../lib/lateCondonation'
import { Modal } from '../common/Modal'
import { ErrorState, PrimaryButton, SecondaryButton } from '../common/ui'

/**
 * Confirmation dialog with an optional / mandatory reason. The confirm button is disabled while the request is pending and a ref guard swallows a second click
 * made before React re-renders, so a double click can never submit twice.
 */
export function TextActionDialog({ title, warning, label, confirmLabel, required, pending, error, onSubmit, onClose }: {
  title: string; warning?: string; label?: string; confirmLabel: string; required: boolean; pending: boolean; error: unknown; onSubmit: (text: string) => void; onClose: () => void
}) {
  const [text, setText] = useState('')
  const locked = useRef(false)
  const valid = !label || !required || text.trim().length >= LC_MIN_TEXT
  const submit = () => {
    if (!valid || pending || locked.current) return
    locked.current = true
    onSubmit(text.trim())
    setTimeout(() => { locked.current = false }, 800)
  }
  return (
    <Modal title={title} onClose={onClose}>
      <div className="space-y-3">
        {warning && <p className="rounded-md bg-amber-50 px-3 py-2 text-xs text-amber-800">{warning}</p>}
        {label && (
          <>
            <label htmlFor="lc-dialog-text" className="block text-xs font-medium text-slate-600">{label}{required && <span className="text-rose-600"> *</span>}</label>
            <textarea id="lc-dialog-text" value={text} onChange={(e) => setText(e.target.value)} rows={3} maxLength={500} className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm" />
            {required && text.length > 0 && !valid && <p className="text-xs text-rose-600">At least {LC_MIN_TEXT} characters are required.</p>}
          </>
        )}
        {error != null && <ErrorState message={describeApiError(error, 'The action could not be completed.')} />}
        <div className="flex justify-end gap-2">
          <SecondaryButton onClick={onClose} disabled={pending}>Cancel</SecondaryButton>
          <PrimaryButton onClick={submit} disabled={!valid || pending}>{pending ? 'Working...' : confirmLabel}</PrimaryButton>
        </div>
      </div>
    </Modal>
  )
}
