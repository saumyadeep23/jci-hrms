import { useEffect, useRef } from 'react'
import type { KeyboardEvent } from 'react'

function formatRemaining(ms: number): string {
  const totalSeconds = Math.max(0, Math.ceil(ms / 1000))
  const minutes = Math.floor(totalSeconds / 60)
  const seconds = totalSeconds % 60
  return `${minutes}:${String(seconds).padStart(2, '0')}`
}

/**
 * Persistent warning shown from 3 minutes of inactivity (2 minutes before the automatic
 * logout - see useSessionTimeout). `role="alertdialog"` + initial focus on the primary action
 * so assistive tech announces it immediately; the countdown text itself updates every second
 * visually, but the aria-live region only re-announces on a coarser cadence so it doesn't spam
 * a screen reader with a new announcement every second.
 */
export function SessionTimeoutWarningModal({
  remainingMs,
  onStaySignedIn,
}: {
  remainingMs: number
  onStaySignedIn: () => void
}) {
  const buttonRef = useRef<HTMLButtonElement>(null)
  const announcementRef = useRef<HTMLSpanElement>(null)
  const lastAnnouncedBucketRef = useRef<number | null>(null)

  useEffect(() => {
    buttonRef.current?.focus()
  }, [])

  const totalSeconds = Math.max(0, Math.ceil(remainingMs / 1000))
  const announceBucket = Math.ceil(totalSeconds / 15)

  useEffect(() => {
    if (lastAnnouncedBucketRef.current === announceBucket) return
    lastAnnouncedBucketRef.current = announceBucket
    if (announcementRef.current) {
      announcementRef.current.textContent = `Your session will expire in ${formatRemaining(remainingMs)} due to inactivity.`
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [announceBucket])

  function handleKeyDown(e: KeyboardEvent<HTMLDivElement>) {
    if (e.key === 'Escape') {
      e.preventDefault()
      onStaySignedIn()
    }
  }

  return (
    <div className="fixed inset-0 z-[200] flex items-center justify-center bg-black/50 p-4">
      <div
        role="alertdialog"
        aria-modal="true"
        aria-labelledby="session-timeout-title"
        aria-describedby="session-timeout-description"
        onKeyDown={handleKeyDown}
        className="w-full max-w-sm rounded-xl bg-white p-6 text-center shadow-2xl"
      >
        <h2 id="session-timeout-title" className="text-lg font-semibold text-slate-800">
          You&apos;ve been inactive
        </h2>
        <p id="session-timeout-description" className="mt-2 text-sm text-slate-600">
          For your security, you&apos;ll be signed out in{' '}
          <span className="font-mono font-semibold text-rose-600" data-testid="session-timeout-countdown">
            {formatRemaining(remainingMs)}
          </span>{' '}
          due to inactivity.
        </p>
        <span ref={announcementRef} aria-live="polite" className="sr-only" />
        <button
          ref={buttonRef}
          type="button"
          onClick={onStaySignedIn}
          className="mt-5 w-full rounded-md bg-brand-forest px-4 py-2.5 text-sm font-medium text-white hover:bg-brand-forest-dark"
        >
          Stay Signed In
        </button>
      </div>
    </div>
  )
}
