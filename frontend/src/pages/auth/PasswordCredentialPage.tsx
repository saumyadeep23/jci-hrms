import { useEffect, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router-dom'
import axios from 'axios'
import { CheckCircle2, Eye, EyeOff, Loader2, ShieldAlert, XCircle } from 'lucide-react'
import { BrandMark } from '../../components/common/BrandMark'
import { apiClient } from '../../api/client'

const MIN_LENGTH = 12
const MAX_LENGTH = 128

type TokenState = 'CHECKING' | 'VALID' | 'EXPIRED' | 'USED' | 'INVALID' | 'SUCCESS'

interface PasswordCredentialPageProps {
  mode: 'setup' | 'reset'
}

/**
 * Shared by /setup-password and /reset-password - both are "prove you received this token, then
 * choose a password" with identical mechanics (PublicPasswordController's /token-status and
 * /complete back both). The token is read from the URL on every render and kept only in this
 * component's state - never written to localStorage/sessionStorage.
 */
export function PasswordCredentialPage({ mode }: PasswordCredentialPageProps) {
  const [searchParams] = useSearchParams()
  const token = searchParams.get('token') ?? ''
  const navigate = useNavigate()

  const [state, setState] = useState<TokenState>(token ? 'CHECKING' : 'INVALID')
  const [password, setPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [submitting, setSubmitting] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)

  useEffect(() => {
    if (!token) {
      setState('INVALID')
      return
    }
    let cancelled = false
    apiClient
      .post<{ status: TokenState }>('/public/password/token-status', { token })
      .then((response) => {
        if (!cancelled) setState(response.data.status)
      })
      .catch(() => {
        if (!cancelled) setState('INVALID')
      })
    return () => {
      cancelled = true
    }
  }, [token])

  useEffect(() => {
    if (state === 'SUCCESS') {
      const timer = setTimeout(() => navigate('/login', { replace: true }), 2500)
      return () => clearTimeout(timer)
    }
  }, [state, navigate])

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setFormError(null)
    if (password.length < MIN_LENGTH) {
      setFormError(`Password must be at least ${MIN_LENGTH} characters.`)
      return
    }
    if (password.length > MAX_LENGTH) {
      setFormError(`Password must be at most ${MAX_LENGTH} characters.`)
      return
    }
    if (password !== confirmPassword) {
      setFormError('Passwords do not match.')
      return
    }
    setSubmitting(true)
    try {
      await apiClient.post('/public/password/complete', { token, password, confirmPassword })
      setState('SUCCESS')
    } catch (err) {
      if (axios.isAxiosError<{ message?: string }>(err) && err.response?.status === 410) {
        setState('EXPIRED')
      } else if (axios.isAxiosError<{ message?: string }>(err) && err.response?.data?.message) {
        setFormError(err.response.data.message)
      } else {
        setFormError('Something went wrong. Please try again.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  const title = mode === 'setup' ? 'Create Your HRMS Password' : 'Reset Your HRMS Password'

  return (
    <div className="flex min-h-dvh items-center justify-center bg-gradient-to-b from-brand-forest to-brand-forest-dark p-4">
      <div className="w-full max-w-md rounded-2xl bg-white p-8 shadow-2xl">
        <div className="mb-8 flex flex-col items-center gap-4 text-center">
          <BrandMark size={72} showLegalName={false} />
          <h1 className="text-lg font-semibold text-brand-forest">{title}</h1>
        </div>

        {state === 'CHECKING' && (
          <div className="flex flex-col items-center gap-3 py-6 text-slate-500">
            <Loader2 size={24} className="animate-spin" />
            <p className="text-sm">Checking your link&hellip;</p>
          </div>
        )}

        {state === 'EXPIRED' && (
          <StatusMessage
            icon={<ShieldAlert size={28} className="text-amber-500" />}
            title="This link has expired"
            description={
              mode === 'setup'
                ? 'Setup links are valid for 24 hours. Contact your JCI IT/HRMS administrator for a new one.'
                : 'Reset links are valid for 24 hours.'
            }
            action={mode === 'reset' ? <Link to="/forgot-password" className="text-sm font-medium text-brand-forest hover:underline">Request a new link</Link> : null}
          />
        )}

        {state === 'USED' && (
          <StatusMessage
            icon={<ShieldAlert size={28} className="text-amber-500" />}
            title="This link has already been used"
            description={mode === 'setup' ? 'Your password has already been created. Try signing in.' : 'This reset link was already used. Try signing in, or request a new one.'}
            action={<Link to="/login" className="text-sm font-medium text-brand-forest hover:underline">Go to sign in</Link>}
          />
        )}

        {state === 'INVALID' && (
          <StatusMessage
            icon={<XCircle size={28} className="text-red-500" />}
            title="This link is invalid"
            description="Check that you copied the full link from your email, or contact your JCI IT/HRMS administrator."
          />
        )}

        {state === 'SUCCESS' && (
          <StatusMessage
            icon={<CheckCircle2 size={28} className="text-emerald-600" />}
            title="Password set successfully"
            description="Redirecting you to sign in&hellip;"
            action={<Link to="/login" className="text-sm font-medium text-brand-forest hover:underline">Go to sign in now</Link>}
          />
        )}

        {state === 'VALID' && (
          <form onSubmit={handleSubmit} className="space-y-4">
            <div>
              <label className="mb-1 block text-sm font-medium text-slate-700">New Password</label>
              <div className="relative">
                <input
                  type={showPassword ? 'text' : 'password'}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 pr-10 text-sm focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest"
                  autoComplete="new-password"
                />
                <button
                  type="button"
                  onClick={() => setShowPassword((v) => !v)}
                  className="absolute right-2 top-1/2 -translate-y-1/2 text-slate-400 hover:text-slate-600"
                  aria-label={showPassword ? 'Hide password' : 'Show password'}
                >
                  {showPassword ? <EyeOff size={16} /> : <Eye size={16} />}
                </button>
              </div>
            </div>
            <div>
              <label className="mb-1 block text-sm font-medium text-slate-700">Confirm Password</label>
              <input
                type={showPassword ? 'text' : 'password'}
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest"
                autoComplete="new-password"
              />
            </div>

            <p className="text-xs text-slate-500">
              {MIN_LENGTH}–{MAX_LENGTH} characters. A long passphrase (e.g. four random words) is fine - no
              particular mix of symbols/numbers is required.
            </p>

            {formError && (
              <div className="flex items-start gap-2 rounded-md bg-amber-50 p-3 text-xs text-amber-800">
                <ShieldAlert size={16} className="mt-0.5 shrink-0" />
                <span>{formError}</span>
              </div>
            )}

            <button
              type="submit"
              disabled={submitting}
              className="flex w-full items-center justify-center gap-2 rounded-md bg-brand-forest px-4 py-2.5 text-sm font-medium text-white transition-colors hover:bg-brand-forest-dark disabled:opacity-60"
            >
              {submitting && <Loader2 size={16} className="animate-spin" />}
              {mode === 'setup' ? 'Create Password' : 'Reset Password'}
            </button>
          </form>
        )}
      </div>
    </div>
  )
}

function StatusMessage({ icon, title, description, action }: { icon: React.ReactNode; title: string; description: string; action?: React.ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-3 py-4 text-center">
      {icon}
      <p className="text-base font-semibold text-slate-700">{title}</p>
      <p className="text-sm text-slate-500">{description}</p>
      {action}
    </div>
  )
}
