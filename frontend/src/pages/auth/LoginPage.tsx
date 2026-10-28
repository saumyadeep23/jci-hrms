import { useEffect, useState } from 'react'
import { Link, Navigate } from 'react-router-dom'
import axios from 'axios'
import { Loader2, ShieldAlert } from 'lucide-react'
import { BrandMark } from '../../components/common/BrandMark'
import { useAuth } from '../../auth/AuthContext'
import { SESSION_EXPIRED_REASON_KEY } from '../../auth/useSessionTimeout'
import { apiClient } from '../../api/client'
import { UserFeedbackForm } from './UserFeedbackForm'
import type { CurrentUser } from '../../types/auth'

/**
 * POST /api/auth/login sets an HttpOnly session cookie server-side (AuthController) - this page
 * never sees or stores the token itself, only the CurrentUser profile the login response returns.
 */
export function LoginPage() {
  const { isAuthenticated, authError, setMe } = useAuth()
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [submitting, setSubmitting] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [showFeedback, setShowFeedback] = useState(false)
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
            <label className="mb-1 block text-sm font-medium text-slate-700">Email address</label>
            <input
              type="email"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm focus:border-brand-forest focus:outline-none focus:ring-1 focus:ring-brand-forest"
              placeholder="Your registered email address"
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
              <span>{error ?? 'Your session is no longer valid. Please sign in again.'}</span>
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

        <button type="button" onClick={() => setShowFeedback(true)} className="mt-6 w-full text-center text-sm font-medium text-brand-forest hover:underline">User feedback / Report an issue</button>
        {showFeedback && <UserFeedbackForm onClose={() => setShowFeedback(false)} />}
      </div>
    </div>
  )
}
