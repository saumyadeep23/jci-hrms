import { useEffect, type ReactNode } from 'react'
import { X } from 'lucide-react'

/**
 * A right-side slide-in panel - distinct from Modal (a centered dialog) for workspaces that need a
 * persistent "detail view alongside the list" feel (e.g. the CPF Loan & Recovery Desk). Closes on
 * Escape, a backdrop click, or the close button, and traps nothing else - focus management beyond that
 * is left to the caller's own content.
 */
export function Drawer({
  title,
  subtitle,
  onClose,
  children,
  widthClassName = 'max-w-xl',
}: {
  title: string
  subtitle?: ReactNode
  onClose: () => void
  children: ReactNode
  widthClassName?: string
}) {
  useEffect(() => {
    function onKeyDown(e: KeyboardEvent) {
      if (e.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', onKeyDown)
    return () => window.removeEventListener('keydown', onKeyDown)
  }, [onClose])

  return (
    <div className="fixed inset-0 z-50 flex justify-end bg-black/40" onClick={onClose}>
      <div
        role="dialog"
        aria-modal="true"
        aria-label={title}
        onClick={(e) => e.stopPropagation()}
        className={`flex h-full w-full ${widthClassName} flex-col bg-white shadow-xl`}
      >
        <div className="flex items-start justify-between gap-3 border-b border-slate-100 p-4 sm:p-6">
          <div className="min-w-0">
            <h2 className="truncate text-lg font-semibold text-slate-800 sm:text-xl">{title}</h2>
            {subtitle && <div className="mt-1 text-sm text-slate-500">{subtitle}</div>}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close"
            className="shrink-0 rounded-md p-1.5 text-slate-400 hover:bg-slate-100 hover:text-slate-600"
          >
            <X size={20} />
          </button>
        </div>
        <div className="flex-1 overflow-y-auto p-4 sm:p-6">{children}</div>
      </div>
    </div>
  )
}
