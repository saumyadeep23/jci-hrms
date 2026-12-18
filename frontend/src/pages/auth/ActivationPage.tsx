import { useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import axios from 'axios'
import { BrandMark } from '../../components/common/BrandMark'
import { apiClient } from '../../api/client'

type State = 'ACTIVATING' | 'SUCCESS' | 'EXPIRED' | 'INVALID' | 'ERROR'

/** Public token-authorized onboarding step; it deliberately never requires /auth/me or a login session. */
export function ActivationPage() {
  const [params] = useSearchParams()
  const token = params.get('token') ?? ''
  const [state, setState] = useState<State>(token ? 'ACTIVATING' : 'INVALID')
  const activationRequest = useRef<{ token: string; promise: Promise<unknown> } | null>(null)
  useEffect(() => {
    if (!token) return
    let cancelled = false
    // Reuse the in-flight request when React replays effects in development.
    if (activationRequest.current?.token !== token) {
      activationRequest.current = { token, promise: apiClient.post('/public/activation', { token }, { timeout: 60000 }) }
    }
    activationRequest.current.promise.then(() => { if (!cancelled) setState('SUCCESS') }).catch((error) => {
      if (!cancelled) {
        const status = axios.isAxiosError(error) ? error.response?.status : undefined
        setState(status === 410 ? 'EXPIRED' : status === 400 ? 'INVALID' : 'ERROR')
      }
    })
    return () => { cancelled = true }
  }, [token])
  const message = state === 'ACTIVATING' ? 'Activating your HRMS account…' : state === 'SUCCESS' ? 'Account activated. Please check your account email for your password-creation link. If it does not arrive, contact your HRMS administrator.' : state === 'EXPIRED' ? 'This activation link has expired. Please ask your administrator to resend the invitation.' : state === 'ERROR' ? 'HRMS could not confirm activation. Please check your email for a password-creation link before trying again. If no email arrives, ask your HRMS administrator to check your account status.' : 'This activation link is invalid or has already been used.'
  return <div className="flex min-h-dvh items-center justify-center bg-gradient-to-b from-brand-forest to-brand-forest-dark p-4"><div className="w-full max-w-md rounded-2xl bg-white p-8 text-center shadow-2xl"><BrandMark size={72} showLegalName={false} /><h1 className="mt-5 text-lg font-semibold text-brand-forest">JCI HRMS Account Activation</h1><p className="mt-4 text-sm text-slate-600">{message}</p>{state !== 'ACTIVATING' && state !== 'SUCCESS' && <Link className="mt-5 inline-block text-sm font-medium text-brand-forest hover:underline" to="/login">Return to login</Link>}</div></div>
}
