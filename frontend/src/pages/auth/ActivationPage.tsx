import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import axios from 'axios'
import { BrandMark } from '../../components/common/BrandMark'
import { apiClient } from '../../api/client'

type State = 'ACTIVATING' | 'SUCCESS' | 'EXPIRED' | 'INVALID'

/** Public token-authorized onboarding step; it deliberately never requires /auth/me or a login session. */
export function ActivationPage() {
  const [params] = useSearchParams()
  const token = params.get('token') ?? ''
  const [state, setState] = useState<State>(token ? 'ACTIVATING' : 'INVALID')
  useEffect(() => {
    if (!token) return
    let cancelled = false
    apiClient.post('/public/activation', { token }).then(() => { if (!cancelled) setState('SUCCESS') }).catch((error) => {
      if (!cancelled) setState(axios.isAxiosError(error) && error.response?.status === 410 ? 'EXPIRED' : 'INVALID')
    })
    return () => { cancelled = true }
  }, [token])
  const message = state === 'ACTIVATING' ? 'Activating your HRMS account…' : state === 'SUCCESS' ? 'Account activated. A separate email containing your secure password-creation link has been sent to your official JCI email address.' : state === 'EXPIRED' ? 'This activation link has expired. Please ask your administrator to resend the invitation.' : 'This activation link is invalid or has already been used.'
  return <div className="flex min-h-dvh items-center justify-center bg-gradient-to-b from-brand-forest to-brand-forest-dark p-4"><div className="w-full max-w-md rounded-2xl bg-white p-8 text-center shadow-2xl"><BrandMark size={72} showLegalName={false} /><h1 className="mt-5 text-lg font-semibold text-brand-forest">JCI HRMS Account Activation</h1><p className="mt-4 text-sm text-slate-600">{message}</p>{state !== 'ACTIVATING' && state !== 'SUCCESS' && <Link className="mt-5 inline-block text-sm font-medium text-brand-forest hover:underline" to="/login">Return to login</Link>}</div></div>
}
