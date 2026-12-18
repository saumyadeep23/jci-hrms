import './review-dialog.css'
import { useEffect, useId, useRef, type ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { X } from 'lucide-react'

const layers: symbol[] = []
const focusable = 'button:not(:disabled), [href], input:not(:disabled), select:not(:disabled), textarea:not(:disabled), summary, [tabindex="0"]'
export function ReviewDialog({ title, onClose, children, wide = false, locked = false }: { title: string; onClose: () => void; children: ReactNode; wide?: boolean; locked?: boolean }) {
  const panel = useRef<HTMLDivElement>(null)
  const close = useRef(onClose)
  const lock = useRef(locked)
  const id = useId()
  useEffect(() => { close.current = onClose; lock.current = locked }, [onClose, locked])
  useEffect(() => {
    const token = Symbol('dialog')
    const previous = document.activeElement as HTMLElement | null
    const overflow = document.body.style.overflow
    const siblings = Array.from(document.body.children).filter(node => node !== panel.current?.parentElement) as HTMLElement[]
    const inertStates = siblings.map(node => node.inert)
    siblings.forEach(node => { node.inert = true })
    layers.push(token)
    document.body.style.overflow = 'hidden'
    const targets = () => Array.from(panel.current?.querySelectorAll<HTMLElement>(focusable) ?? []).filter(el => el.getClientRects().length > 0 && !el.closest('[inert]'))
    ;(targets()[0] ?? panel.current)?.focus()
    function keyboard(event: KeyboardEvent) {
      if (layers.at(-1) !== token) return
      if (event.key === 'Escape') { event.preventDefault(); event.stopPropagation(); if (!lock.current) close.current() }
      if (event.key === 'Tab') {
        const items = targets()
        const first = items[0]; const last = items.at(-1)
        if (!first) { event.preventDefault(); panel.current?.focus(); return }
        if (event.shiftKey && (document.activeElement === first || !panel.current?.contains(document.activeElement))) { event.preventDefault(); last?.focus() }
        else if (!event.shiftKey && (document.activeElement === last || !panel.current?.contains(document.activeElement))) { event.preventDefault(); first.focus() }
      }
    }
    function contain(event: FocusEvent) { if (layers.at(-1) === token && !panel.current?.contains(event.target as Node)) (targets()[0] ?? panel.current)?.focus() }
    document.addEventListener('keydown', keyboard, true)
    document.addEventListener('focusin', contain)
    return () => {
      layers.splice(layers.indexOf(token), 1)
      siblings.forEach((node, i) => { node.inert = inertStates[i] })
      document.body.style.overflow = overflow
      document.removeEventListener('keydown', keyboard, true)
      document.removeEventListener('focusin', contain)
      if (previous?.isConnected) previous.focus()
    }
  }, [])
  return createPortal(<div className={`fixed inset-0 ${wide ? 'z-[80] justify-end' : 'z-[90] items-center justify-center p-3'} flex bg-slate-950/50 backdrop-blur-sm`} onClick={event => { if (event.target === event.currentTarget && !locked) onClose() }}>
    <div ref={panel} role="dialog" aria-modal="true" aria-labelledby={id} tabIndex={-1} className={`leave-review-panel flex flex-col bg-slate-50 shadow-2xl ${wide ? 'h-dvh w-full max-w-[1320px]' : 'max-h-[90dvh] w-full max-w-2xl rounded-2xl'}`}>
      <header className="flex shrink-0 items-start justify-between gap-4 border-b border-slate-200 bg-white p-5 sm:px-7"><div><p className="mb-1 text-xs font-semibold uppercase tracking-widest text-brand-forest">JCI · People operations</p><h2 id={id} className="text-xl font-semibold text-slate-900">{title}</h2></div><button type="button" className="leave-review-icon" aria-label={`Close ${title}`} onClick={onClose} disabled={locked}><X size={20} /></button></header>
      {children}
    </div>
  </div>, document.body)
}


