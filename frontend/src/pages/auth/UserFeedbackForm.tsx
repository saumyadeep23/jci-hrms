import { useState } from 'react'
import axios from 'axios'
import { apiClient } from '../../api/client'

const MAX_BYTES = 2 * 1024 * 1024
const ALLOWED_TYPES = ['image/jpeg', 'image/png', 'image/gif', 'image/webp', 'video/mp4', 'video/webm', 'video/quicktime']

export function UserFeedbackForm({ onClose }: { onClose: () => void }) {
  const [pending, setPending] = useState(false)
  const [sent, setSent] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [fileError, setFileError] = useState<string | null>(null)
  const inputClass = 'mt-1 w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest'

  async function submit(event: React.FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (pending || fileError) return
    const data = new FormData(event.currentTarget)
    const file = data.get('attachment')
    if (file instanceof File && file.size > 0 && (file.size > MAX_BYTES || !ALLOWED_TYPES.includes(file.type))) {
      setFileError('Choose a supported image or video no larger than 2 MB.')
      return
    }
    if (file instanceof File && file.size === 0) data.delete('attachment')
    setPending(true)
    setError(null)
    try {
      await apiClient.post('/public/feedback', data)
      setSent(true)
    } catch (err) {
      setError(axios.isAxiosError(err) && err.response?.status === 429
        ? 'Too many submissions. Please try again in an hour.'
        : 'Feedback could not be delivered to both recipients. Please try again later.')
    } finally { setPending(false) }
  }

  return <div className="fixed inset-0 z-50 flex items-center justify-center bg-slate-900/50 p-4" role="presentation">
    <section role="dialog" aria-modal="true" aria-labelledby="feedback-title" className="max-h-[90dvh] w-full max-w-xl overflow-y-auto rounded-xl bg-white p-6 shadow-xl">
      <div className="flex items-center justify-between gap-4"><h2 id="feedback-title" className="text-lg font-semibold text-brand-forest">User feedback</h2><button type="button" disabled={pending} onClick={onClose} aria-label="Close feedback" className="rounded border px-3 py-1 text-sm">Close</button></div>
      {sent ? <div className="mt-5"><p role="status" className="rounded bg-emerald-50 p-4 text-sm text-emerald-800">Your feedback has been emailed to you and saumyadeep@jcimail.in.</p><button type="button" onClick={onClose} className="mt-4 rounded bg-brand-forest px-4 py-2 text-sm text-white">Done</button></div> : <>
        <p className="mt-2 text-sm text-slate-600">Report an HRMS issue. A copy will be emailed to you.</p>
        <form onSubmit={submit} className="mt-5 space-y-4">
          <fieldset disabled={pending} className="space-y-4">
            <label className="block text-sm font-medium text-slate-700">Name<input autoFocus name="name" required maxLength={120} autoComplete="name" className={inputClass} /></label>
            <div className="grid gap-4 sm:grid-cols-2">
              <label className="block text-sm font-medium text-slate-700">Email address<input name="email" type="email" required maxLength={254} autoComplete="email" className={inputClass} /></label>
              <label className="block text-sm font-medium text-slate-700">Mobile number<input name="mobile" type="tel" required maxLength={20} pattern="\+?[0-9 \(\)\-]{7,20}" autoComplete="tel" className={inputClass} /></label>
            </div>
            <div className="grid gap-4 sm:grid-cols-2">
              <label className="block text-sm font-medium text-slate-700">Module<input name="module" required maxLength={100} placeholder="e.g. Leave, Payroll" className={inputClass} /></label>
              <label className="block text-sm font-medium text-slate-700">Function<input name="function" required maxLength={150} placeholder="e.g. Apply for leave" className={inputClass} /></label>
            </div>
            <label className="block text-sm font-medium text-slate-700">Brief description of the issue<textarea name="description" required maxLength={2000} rows={4} className={inputClass} /></label>
            <label className="block text-sm font-medium text-slate-700">Evidence (optional)<input name="attachment" type="file" accept={ALLOWED_TYPES.join(',')} aria-describedby="feedback-evidence-help" className={inputClass} onChange={(event) => {
              const file = event.target.files?.[0]
              setFileError(file && (file.size > MAX_BYTES || !ALLOWED_TYPES.includes(file.type)) ? 'Choose a supported image or video no larger than 2 MB.' : null)
            }} /></label>
            <p id="feedback-evidence-help" className="text-xs text-slate-500">One JPG, PNG, GIF, WebP, MP4, WebM or MOV file, maximum 2 MB.</p>
          </fieldset>
          {(fileError || error) && <p role="alert" className="text-sm text-red-700">{fileError || error}</p>}
          <button type="submit" disabled={pending || Boolean(fileError)} className="w-full rounded bg-brand-forest px-4 py-2.5 text-sm font-medium text-white disabled:opacity-50">{pending ? 'Sending feedback…' : 'Send feedback'}</button>
        </form>
      </>}
    </section>
  </div>
}
