import { useCallback, useEffect, useRef, useState } from 'react'
import { useLocation } from 'react-router-dom'
import { useAuth } from './AuthContext'

/** Full inactivity budget before an automatic logout. */
export const INACTIVITY_LIMIT_MS = 5 * 60 * 1000
/** The warning banner is shown for this long before the automatic logout. */
export const WARNING_LEAD_MS = 2 * 60 * 1000
/** Elapsed-inactivity threshold at which the warning first appears (5min - 2min = 3min). */
export const WARNING_AT_MS = INACTIVITY_LIMIT_MS - WARNING_LEAD_MS

/**
 * Shared localStorage keys used to sync activity/logout across same-origin tabs. A 'storage'
 * event never fires in the tab that wrote the key (browser spec) - only in OTHER open tabs -
 * which is exactly the propagation this needs. BroadcastChannel (see below) mirrors the same
 * two signals for lower latency where it's available; localStorage remains the reliable
 * fallback (and the only mechanism in environments without BroadcastChannel, e.g. jsdom).
 */
export const SESSION_ACTIVITY_STORAGE_KEY = 'jci-hrms-session-last-activity'
export const SESSION_LOGOUT_STORAGE_KEY = 'jci-hrms-session-logout-at'
/** Read by LoginPage on mount to show the inactivity-logout message; cleared once shown. */
export const SESSION_EXPIRED_REASON_KEY = 'jci-hrms-session-expired-reason'

const BROADCAST_CHANNEL_NAME = 'jci-hrms-session'
const ACTIVITY_EVENTS = ['mousemove', 'keydown', 'click', 'scroll', 'touchstart'] as const
/** Throttles how often a flood of activity (e.g. mousemove) updates state / writes storage. */
const ACTIVITY_THROTTLE_MS = 1000
const TICK_INTERVAL_MS = 1000

type SessionSyncMessage = { type: 'activity' | 'logout'; at: number }

export interface UseSessionTimeoutResult {
  showWarning: boolean
  remainingMs: number
  staySignedIn: () => void
}

/**
 * Drives the 5-minute inactivity logout. Intended to be mounted exactly once, from AppShell -
 * which only renders for authenticated/protected routes (see App.tsx's `Protected` wrapper) -
 * so public pages (login, forgot-password, setup/reset-password, activate) never run this.
 */
export function useSessionTimeout(): UseSessionTimeoutResult {
  const { logout } = useAuth()
  const location = useLocation()

  const [lastActivity, setLastActivity] = useState<number>(() => Date.now())
  const [now, setNow] = useState<number>(() => Date.now())
  const lastLocalUpdateRef = useRef(0)
  const channelRef = useRef<BroadcastChannel | null>(null)
  const loggedOutRef = useRef(false)

  const recordActivity = useCallback((broadcast: boolean, atOverride?: number, force = false) => {
    const at = atOverride ?? Date.now()
    if (atOverride === undefined) {
      if (!force && at - lastLocalUpdateRef.current < ACTIVITY_THROTTLE_MS) return
      lastLocalUpdateRef.current = at
    }
    setLastActivity(at)
    if (broadcast) {
      try {
        localStorage.setItem(SESSION_ACTIVITY_STORAGE_KEY, String(at))
      } catch {
        // Storage denied (e.g. private-mode quota) - cross-tab sync degrades gracefully to this tab only.
      }
      channelRef.current?.postMessage({ type: 'activity', at } satisfies SessionSyncMessage)
    }
  }, [])

  /** `broadcast` is true only when THIS tab is the one that detected the inactivity - a tab
   * reacting to another tab's broadcast must never re-broadcast, or every tab would echo the
   * logout back and forth forever. */
  const triggerExpiry = useCallback(
    (broadcast: boolean) => {
      if (loggedOutRef.current) return
      loggedOutRef.current = true
      if (broadcast) {
        try {
          localStorage.setItem(SESSION_EXPIRED_REASON_KEY, 'inactivity')
          localStorage.setItem(SESSION_LOGOUT_STORAGE_KEY, String(Date.now()))
        } catch {
          // Best-effort - the originating tab still logs itself out either way.
        }
        channelRef.current?.postMessage({ type: 'logout', at: Date.now() } satisfies SessionSyncMessage)
      }
      logout()
    },
    [logout],
  )

  // Activity listeners - mouse movement, keyboard input, clicks, scrolling, touch.
  useEffect(() => {
    function handleActivity() {
      recordActivity(true)
    }
    ACTIVITY_EVENTS.forEach((evt) => window.addEventListener(evt, handleActivity, { passive: true, capture: true }))
    return () => {
      ACTIVITY_EVENTS.forEach((evt) => window.removeEventListener(evt, handleActivity, { capture: true }))
    }
  }, [recordActivity])

  // Route navigation also counts as activity.
  useEffect(() => {
    recordActivity(true)
  }, [location.pathname, location.search, recordActivity])

  // Cross-tab sync: BroadcastChannel where available, localStorage 'storage' events always.
  useEffect(() => {
    let channel: BroadcastChannel | null = null
    if (typeof BroadcastChannel !== 'undefined') {
      try {
        channel = new BroadcastChannel(BROADCAST_CHANNEL_NAME)
        channelRef.current = channel
        channel.onmessage = (event: MessageEvent<SessionSyncMessage>) => {
          const data = event.data
          if (!data) return
          if (data.type === 'activity') recordActivity(false, data.at)
          else if (data.type === 'logout') triggerExpiry(false)
        }
      } catch {
        channel = null
      }
    }

    function handleStorage(event: StorageEvent) {
      if (event.key === SESSION_ACTIVITY_STORAGE_KEY && event.newValue) {
        recordActivity(false, Number(event.newValue))
      } else if (event.key === SESSION_LOGOUT_STORAGE_KEY && event.newValue) {
        triggerExpiry(false)
      }
    }
    window.addEventListener('storage', handleStorage)

    return () => {
      window.removeEventListener('storage', handleStorage)
      channel?.close()
      channelRef.current = null
    }
  }, [recordActivity, triggerExpiry])

  // Ticking clock driving the warning countdown and the expiry check.
  useEffect(() => {
    const id = window.setInterval(() => setNow(Date.now()), TICK_INTERVAL_MS)
    return () => window.clearInterval(id)
  }, [])

  useEffect(() => {
    if (now - lastActivity >= INACTIVITY_LIMIT_MS) {
      triggerExpiry(true)
    }
  }, [now, lastActivity, triggerExpiry])

  const elapsed = now - lastActivity
  const showWarning = elapsed >= WARNING_AT_MS && elapsed < INACTIVITY_LIMIT_MS
  const remainingMs = Math.max(0, INACTIVITY_LIMIT_MS - elapsed)

  const staySignedIn = useCallback(() => {
    recordActivity(true, undefined, true)
  }, [recordActivity])

  return { showWarning, remainingMs, staySignedIn }
}
