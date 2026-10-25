import { act, fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const logoutMock = vi.fn()
vi.mock('./AuthContext', () => ({ useAuth: () => ({ logout: logoutMock }) }))

import {
  SESSION_ACTIVITY_STORAGE_KEY,
  SESSION_EXPIRED_REASON_KEY,
  SESSION_LOGOUT_STORAGE_KEY,
  useSessionTimeout,
} from './useSessionTimeout'

const THREE_MINUTES_MS = 3 * 60 * 1000
const FIVE_MINUTES_MS = 5 * 60 * 1000

function Harness() {
  const { showWarning, remainingMs, staySignedIn } = useSessionTimeout()
  return (
    <div>
      {showWarning && (
        <div data-testid="warning">
          <span data-testid="remaining">{remainingMs}</span>
          <button type="button" onClick={staySignedIn}>
            Stay Signed In
          </button>
        </div>
      )}
    </div>
  )
}

function renderHarness() {
  return render(
    <MemoryRouter initialEntries={['/']}>
      <Harness />
    </MemoryRouter>,
  )
}

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-01-01T09:00:00Z'))
  localStorage.clear()
  logoutMock.mockClear()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('useSessionTimeout', () => {
  it('shows no warning before 3 minutes of inactivity, then shows it at 3 minutes', () => {
    renderHarness()

    act(() => {
      vi.advanceTimersByTime(THREE_MINUTES_MS - 5000)
    })
    expect(screen.queryByTestId('warning')).toBeNull()

    act(() => {
      vi.advanceTimersByTime(6000)
    })
    expect(screen.getByTestId('warning')).toBeInTheDocument()
    expect(logoutMock).not.toHaveBeenCalled()
  })

  it('automatically logs out once the countdown reaches 5 minutes of inactivity', () => {
    renderHarness()

    act(() => {
      vi.advanceTimersByTime(THREE_MINUTES_MS + 1000)
    })
    expect(screen.getByTestId('warning')).toBeInTheDocument()

    act(() => {
      vi.advanceTimersByTime(FIVE_MINUTES_MS - (THREE_MINUTES_MS + 1000) + 1000)
    })

    expect(logoutMock).toHaveBeenCalledTimes(1)
    expect(localStorage.getItem(SESSION_EXPIRED_REASON_KEY)).toBe('inactivity')
    expect(localStorage.getItem(SESSION_LOGOUT_STORAGE_KEY)).not.toBeNull()
  })

  it('"Stay Signed In" resets the inactivity timer and hides the warning', () => {
    renderHarness()

    act(() => {
      vi.advanceTimersByTime(THREE_MINUTES_MS + 1000)
    })
    expect(screen.getByTestId('warning')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Stay Signed In' }))
    expect(screen.queryByTestId('warning')).toBeNull()

    // Comfortably inside the fresh 3-minute grace period since the reset - still no warning.
    act(() => {
      vi.advanceTimersByTime(THREE_MINUTES_MS - 10000)
    })
    expect(screen.queryByTestId('warning')).toBeNull()
    expect(logoutMock).not.toHaveBeenCalled()

    // Not yet a full 5 minutes since the reset - must not log out yet (the warning reappearing
    // on its own 3-minute mark from the reset point is expected and is covered separately).
    act(() => {
      vi.advanceTimersByTime(FIVE_MINUTES_MS - (THREE_MINUTES_MS - 10000) - 10000)
    })
    expect(logoutMock).not.toHaveBeenCalled()
  })

  it('syncs activity and logout across tabs via the shared localStorage channel', () => {
    renderHarness()

    act(() => {
      vi.advanceTimersByTime(THREE_MINUTES_MS + 1000)
    })
    expect(screen.getByTestId('warning')).toBeInTheDocument()

    // Another tab recorded fresh user activity - this tab's warning must close too.
    act(() => {
      window.dispatchEvent(
        new StorageEvent('storage', {
          key: SESSION_ACTIVITY_STORAGE_KEY,
          newValue: String(Date.now()),
        }),
      )
    })
    expect(screen.queryByTestId('warning')).toBeNull()
    expect(logoutMock).not.toHaveBeenCalled()

    // Another tab's own inactivity timer fired and broadcast a logout - this tab must log out too,
    // without re-broadcasting (only one localStorage write for the logout key, from the other tab).
    act(() => {
      window.dispatchEvent(
        new StorageEvent('storage', {
          key: SESSION_LOGOUT_STORAGE_KEY,
          newValue: String(Date.now()),
        }),
      )
    })
    expect(logoutMock).toHaveBeenCalledTimes(1)
  })

  it('cleans up its activity listeners and interval on unmount', () => {
    const addSpy = vi.spyOn(window, 'addEventListener')
    const removeSpy = vi.spyOn(window, 'removeEventListener')

    const { unmount } = renderHarness()
    const addedTypes = addSpy.mock.calls.map((call) => call[0])
    expect(addedTypes).toContain('mousemove')
    expect(addedTypes).toContain('storage')

    unmount()

    const removedTypes = removeSpy.mock.calls.map((call) => call[0])
    expect(removedTypes).toContain('mousemove')
    expect(removedTypes).toContain('storage')

    addSpy.mockRestore()
    removeSpy.mockRestore()
  })
})
