import { useEffect, useState } from 'react'
import { Link, Navigate } from 'react-router-dom'
import axios from 'axios'
import { KeyRound, Loader2, ShieldAlert } from 'lucide-react'
import { BrandMark } from '../../components/common/BrandMark'
import { useAuth } from '../../auth/AuthContext'
import { SESSION_EXPIRED_REASON_KEY } from '../../auth/useSessionTimeout'
import { apiClient } from '../../api/client'
import type { CurrentUser } from '../../types/auth'

/**
 * POST /api/auth/login sets an HttpOnly session cookie server-side (AuthController) - this page
 * never sees or stores the token itself, only the CurrentUser profile the login response returns.
 * "Developer sign-in (paste a JWT)" is the pre-login-endpoint dev workaround
 * (AuthController didn't exist yet when it was written) and must not appear in a production
 * build - import.meta.env.DEV is Vite's own "this is a local `vite dev` run, not a built bundle"
 * signal, which is the explicit local-dev mode this needs to stay gated behind.
 */
export function LoginPage() {
  const { isAuthenticated, authError, setToken, setMe } = useAuth()
  // Developer JWT access remains available for local development. It is
  // deliberately absent from production builds; apiClient never sends this
  // token to the password-login/setup endpoints.
  const developerJwtSignInEnabled = import.meta.env.DEV || import.meta.env.VITE_ENABLE_DEVELOPER_JWT_SIGN_IN === 'true'
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [showDevSignIn, setShowDevSignIn] = useState(false)
  const [pastedToken, setPastedToken] = useState('')
  const [sessionExpiredMessage, setSessionExpiredMessage] = useState<string | null>(null)

  // Set by useSessionTimeout right before an inactivity-triggered logout, in every tab that
  // gets logged out (the one that detected it, and any others synced via BroadcastChannel/
  // localStorage) - each tab's own LoginPage mount picks it up and clears it once shown.
  useEffect(() => {
    try {
      if (localStorage.getItem(SESSION_EXPIRED_REASON_KEY) === 'inactivity') {
        setSessionExpiredMessage('Your session expired due to inactivity. Please sign in again.')
        localStorage.removeItem(SESSION_EXPIRED_REASON_KEY)
      }
    } catch {
      // Storage denied (e.g. private-mode quota) - just skip the message.
    }
  }, [])

  if (isAuthenticated) {
    return <Navigate to="/" replace />
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSubmitting(true)
    setError(null)
    try {
      const location = await requestLocation()
      const response = await apiClient.post<CurrentUser>('/auth/login', { email, password, ...location })
      setMe(response.data)
    } catch (err) {
      if (axios.isAxiosError<{ message?: string }>(err) && err.response?.status === 401) {
        setError(err.response.data?.message ?? 'Invalid email or password.')
      } else if (axios.isAxiosError<{ message?: string }>(err) && err.response?.status === 409) {
        // Concurrent-session rejection (ConcurrentSessionException) - the backend's message is
        // already the exact, non-sensitive text to show ("You already have an active session...").
        setError(err.response.data?.message ?? 'You already have an active session on another device.')
      } else {
        setError('Sign-in failed. Please try again.')
      }
    } finally {
      setSubmitting(false)
    }
  }

  function requestLocation(): Promise<{ latitude?: number; longitude?: number; locationAccuracyMeters?: number }> {
    if (!navigator.geolocation) return Promise.resolve({})
    return new Promise((resolve) => navigator.geolocation.getCurrentPosition(
      (position) => resolve({ latitude: position.coords.latitude, longitude: position.coords.longitude, locationAccuracyMeters: position.coords.accuracy }),
      () => resolve({}),
      { enableHighAccuracy: false, timeout: 5000, maximumAge: 300000 },
    ))
  }

  function handleDevSignIn(e: React.FormEvent) {
    e.preventDefault()
    if (pastedToken.trim()) {
      setToken(pastedToken.trim())
    }
  }

  return (
    <div className="flex min-h-dvh items-center justify-center bg-gradient-to-b from-brand-forest to-brand-forest-dark p-4">
      <div className="w-full max-w-md rounded-2xl bg-white p-8 shadow-2xl">
        <div className="mb-8 flex flex-col items-center gap-4 text-center">
          <BrandMark size={72} showLegalName={false} />
          <div>
            <h1 className="text-lg font-semibold text-brand-forest">THE JUTE CORPORATION OF INDIA LIMITED</h1>
            <p className="text-xs text-slate-500">(A Govt. of India Enterprise)</p>
            <p className="mt-2 text-sm font-medium text-slate-600">HRMS Employee Portal</p>
          </div>
        </div>

        {sessionExpiredMessage && (
          <div role="status" className="mb-4 flex items-start gap-2 rounded-md bg-amber-50 p-3 text-xs text-amber-800">
            <ShieldAlert size={16} className="mt-0.5 shrink-0" />
            <span>{sessionExpiredMessage}</span>
          </div>
        )}

        <form onSubmit={handleSubmit} className="space-y-4">
          <div>
            <label className="mb-1 block text-sm font-medium text-slate-700">Official JCI Email</label>
            <input
              type="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest"
              placeholder="name@jcimail.in"
              autoComplete="username"
            />
          </div>
          <div>
            <label className="mb-1 block text-sm font-medium text-slate-700">Password</label>
            <input
              type="password"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest"
              placeholder="••••••••"
              autoComplete="current-password"
            />
          </div>

          {(error || authError === 'invalid_token') && (
            <div className="flex items-start gap-2 rounded-md bg-amber-50 p-3 text-xs text-amber-800">
              <ShieldAlert size={16} className="mt-0.5 shrink-0" />
              <span>{error ?? 'This developer JWT is expired, malformed, or was not signed by the current local backend.'}</span>
            </div>
          )}

          <button
            type="submit"
            disabled={submitting}
            className="flex w-full items-center justify-center gap-2 rounded-md bg-brand-forest px-4 py-2.5 text-sm font-medium text-white transition-colors hover:bg-brand-forest-dark disabled:opacity-60"
          >
            {submitting && <Loader2 size={16} className="animate-spin" />}
            Sign In
          </button>

          <div className="text-center">
            <Link to="/forgot-password" className="text-xs font-medium text-slate-500 hover:text-brand-forest">
              Forgot Password?
            </Link>
          </div>
        </form>

        {developerJwtSignInEnabled && (
          <>
            <button
              type="button"
              onClick={() => setShowDevSignIn((v) => !v)}
              className="mt-6 flex w-full items-center justify-center gap-1.5 text-xs font-medium text-slate-400 hover:text-slate-600"
            >
              <KeyRound size={13} />
              Developer sign-in (paste a JWT)
            </button>

            {showDevSignIn && (
              <form onSubmit={handleDevSignIn} className="mt-3 space-y-2">
                <textarea
                  value={pastedToken}
                  onChange={(e) => setPastedToken(e.target.value)}
                  rows={3}
                  className="w-full rounded-md border border-slate-300 px-3 py-2 font-mono text-xs focus:border-brand-forest focus:outline-none"
                  placeholder="eyJhbGciOi..."
                />
                <button
                  type="submit"
                  className="w-full rounded-md border border-slate-300 bg-slate-50 px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-100"
                >
                  Use this token
                </button>
              </form>
            )}
          </>
        )}
      </div>
    </div>
  )
}
