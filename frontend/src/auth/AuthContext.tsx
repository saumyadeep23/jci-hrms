import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react'
import { decodeJwt, extractRoles, isExpired } from '../lib/jwt'
import axios from 'axios'
import { apiClient, TOKEN_STORAGE_KEY } from '../api/client'
import type { AuthState, CurrentUser, Role } from '../types/auth'

interface AuthContextValue extends AuthState {
  isAuthenticated: boolean
  /** DB-backed identity/authorization (GET /api/auth/me) - the source of truth for the permission-based routes/UI added alongside the legacy roles/hasRole mechanism above. null while authLoading, or when there is no session. */
  me: CurrentUser | null
  authLoading: boolean
  /** A failed identity probe that was not a 401.  It must never be treated as a signed-out user. */
  authError: 'invalid_token' | 'forbidden' | 'network' | 'server' | 'unexpected' | null
  /** Legacy: still driven by a pasted dev JWT's own claims (see LoginPage's "Developer sign-in") - unrelated to `me`. */
  setToken: (token: string) => void
  /** LoginPage calls this with POST /api/auth/login's response body directly, to avoid an extra GET /api/auth/me round trip. */
  setMe: (me: CurrentUser) => void
  logout: () => void
  hasRole: (...roles: Role[]) => boolean
  /** DB-backed - checks `me.permissions`, not any client-decoded claim. */
  hasPermission: (...permissions: string[]) => boolean
}

const AuthContext = createContext<AuthContextValue | null>(null)

function readInitialToken(): string | null {
  const token = localStorage.getItem(TOKEN_STORAGE_KEY)
  if (!token) return null
  const decoded = decodeJwt(token)
  if (isExpired(decoded)) {
    localStorage.removeItem(TOKEN_STORAGE_KEY)
    return null
  }
  return token
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [token, setTokenState] = useState<string | null>(() => readInitialToken())
  const [me, setMe] = useState<CurrentUser | null>(null)
  const [authLoading, setAuthLoading] = useState(true)
  const [authError, setAuthError] = useState<AuthContextValue['authError']>(null)

  const refreshMe = useCallback(async () => {
    try {
      const response = await apiClient.get<CurrentUser>('/auth/me')
      setMe(response.data)
      setAuthError(null)
    } catch (error) {
      const status = axios.isAxiosError(error) ? error.response?.status : undefined
      if (status === 401) {
        // A normal visitor has no cookie yet; a pasted developer token that is rejected needs
        // an explicit diagnostic instead of silently looking like an ordinary logged-out state.
        setMe(null)
        setAuthError(token ? 'invalid_token' : null)
      } else if (!status) {
        setAuthError('network')
      } else if (status === 403) {
        setAuthError('forbidden')
      } else if (status >= 500) {
        setAuthError('server')
      } else {
        setAuthError('unexpected')
      }
    } finally {
      setAuthLoading(false)
    }
  }, [token])

  // Runs once on mount (picks up an existing HttpOnly login cookie) and again whenever a dev
  // token is pasted/cleared (picks up/drops the Authorization-header identity instead).
  useEffect(() => {
    setAuthLoading(true)
    setAuthError(null)
    refreshMe()
  }, [token, refreshMe])

  const setToken = useCallback((next: string) => {
    localStorage.setItem(TOKEN_STORAGE_KEY, next)
    setTokenState(next)
  }, [])

  const logout = useCallback(() => {
    localStorage.removeItem(TOKEN_STORAGE_KEY)
    setTokenState(null)
    apiClient.post('/auth/logout').catch(() => {
      // Best-effort cookie clear - the frontend still treats the session as ended either way.
    })
    setMe(null)
  }, [])

  useEffect(() => {
    if (!me) return
    const heartbeat = () => { apiClient.post('/auth/session/heartbeat').catch(() => {}) }
    const closeSession = (event: PageTransitionEvent) => {
      if (event.persisted) return
      if (navigator.sendBeacon) navigator.sendBeacon('/api/auth/logout', new Blob([], { type: 'text/plain' }))
      else fetch('/api/auth/logout', { method: 'POST', credentials: 'include', keepalive: true }).catch(() => {})
    }
    const interval = window.setInterval(heartbeat, 30000)
    window.addEventListener('pagehide', closeSession)
    return () => { window.clearInterval(interval); window.removeEventListener('pagehide', closeSession) }
  }, [me])

  const value = useMemo<AuthContextValue>(() => {
    const decoded = token ? decodeJwt(token) : null
    const roles = extractRoles(decoded)
    // `/auth/me` is authoritative for roles assigned in HRMS.  A developer token can be
    // deliberately minimal (or omit role claims altogether), so route protection must use
    // the same effective roles as the navigation rather than client-decoded claims alone.
    const effectiveRoles = new Set<string>([...roles, ...(me?.roles ?? [])])
    const employeeIdRaw = decoded?.employee_id
    const tokenEmployeeId =
      employeeIdRaw !== undefined && employeeIdRaw !== null && !Number.isNaN(Number(employeeIdRaw))
        ? Number(employeeIdRaw)
        : null
    // Password login is cookie-backed and deliberately clears any developer JWT.  In that flow,
    // the authoritative /auth/me response is the only client-side identity source, so retain its
    // employee linkage for self-service pages such as CPF Passbook and Attendance.
    const employeeId = tokenEmployeeId ?? me?.employeeId ?? null

    return {
      token,
      roles,
      employeeId,
      subject: decoded?.sub ?? null,
      me,
      authLoading,
      authError,
      isAuthenticated: me !== null,
      setToken,
      setMe: (next) => {
        // Password login is cookie-backed. Clear any historical developer-token header so it
        // cannot compete with the newly issued HttpOnly session on a later request.
        localStorage.removeItem(TOKEN_STORAGE_KEY)
        setTokenState(null)
        setMe(next)
        setAuthError(null)
        setAuthLoading(false)
      },
      logout,
      hasRole: (...allowed) => allowed.some((role) => effectiveRoles.has(role)),
      hasPermission: (...allowed) => allowed.some((permission) => me?.permissions.includes(permission) ?? false),
    }
  }, [token, me, authLoading, authError, setToken, logout])

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error('useAuth must be used within AuthProvider')
  return ctx
}
