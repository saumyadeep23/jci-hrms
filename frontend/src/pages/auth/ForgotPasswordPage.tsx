import { useState } from 'react'
import { Link } from 'react-router-dom'
import { CheckCircle2, Loader2 } from 'lucide-react'
import { BrandMark } from '../../components/common/BrandMark'
import { apiClient } from '../../api/client'

/** POST /api/public/password/forgot always returns the same 202 whether or not the email matches an account - this page must show the identical message either way (PasswordResetRequestService javadoc). */
export function ForgotPasswordPage() {
  const [email, setEmail] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [submitted, setSubmitted] = useState(false)
  const [sendFailed, setSendFailed] = useState(false)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setSendFailed(false)
    try {
      await apiClient.post('/public/password/forgot', { email })
      setSubmitted(true)
    } catch {
      setSendFailed(true)
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <div className="flex min-h-dvh items-center justify-center bg-gradient-to-b from-brand-forest to-brand-forest-dark p-4">
      <div className="w-full max-w-md rounded-2xl bg-white p-8 shadow-2xl">
        <div className="mb-8 flex flex-col items-center gap-4 text-center">
          <BrandMark size={72} showLegalName={false} />
          <h1 className="text-lg font-semibold text-brand-forest">Forgot Password</h1>
        </div>

        {submitted ? (
          <div className="flex flex-col items-center gap-3 py-4 text-center">
            <CheckCircle2 size={28} className="text-emerald-600" />
            <p className="text-sm text-slate-600">
              If <span className="font-medium">{email}</span> matches an HRMS account, a password reset link has been
              sent to it. The link is valid for 24 hours and can be used once.
            </p>
            <Link to="/login" className="text-sm font-medium text-brand-forest hover:underline">
              Back to sign in
            </Link>
          </div>
        ) : (
          <form onSubmit={handleSubmit} className="space-y-4">
            <div>
              <label className="mb-1 block text-sm font-medium text-slate-700">Official JCI Email</label>
              <input
                type="email"
                required
                value={email}
                onChange={(e) => setEmail(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest"
                placeholder="name@jcimail.in"
                autoComplete="username"
              />
            </div>
            <button
              type="submit"
              disabled={submitting}
              className="flex w-full items-center justify-center gap-2 rounded-md bg-brand-forest px-4 py-2.5 text-sm font-medium text-white transition-colors hover:bg-brand-forest-dark disabled:opacity-60"
            >
              {submitting && <Loader2 size={16} className="animate-spin" />}
              Send Reset Link
            </button>
            {sendFailed && <p className="text-center text-xs text-red-700">The reset request could not be sent. Please try again shortly or contact HR/IT.</p>}
            <div className="text-center">
              <Link to="/login" className="text-xs font-medium text-slate-500 hover:text-brand-forest">
                Back to sign in
              </Link>
            </div>
          </form>
        )}
      </div>
    </div>
  )
}
