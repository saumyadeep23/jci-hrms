import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Loader2, Search, X } from 'lucide-react'
import { useDebouncedValue } from '../../lib/useDebouncedValue'

export interface ComboboxPage<T> {
  items: T[]
  /** True when the server has more matches than this page - the panel then asks the user to narrow the search. */
  hasMore: boolean
}

export interface SearchableComboboxProps<T> {
  /** Visible label and accessible name (also names the clear button and the results list). */
  label: string
  required?: boolean
  disabled?: boolean
  value: T | null
  onChange: (value: T | null) => void
  /** Identifies the data source (e.g. its purpose) so cached results are never shared across different lookups. */
  queryKey: readonly unknown[]
  /** Server-side, paginated search - the component never loads a whole catalogue. */
  fetchPage: (query: string) => Promise<ComboboxPage<T>>
  getKey: (item: T) => string | number
  renderOption: (item: T) => ReactNode
  /** Plain-text form of a selected item (shown in the selected chip and announced to screen readers). */
  formatSelected: (item: T) => string
  /** True when `query` is exactly this item's business identifier (employee code, post code ...). */
  isExactMatch?: (item: T, query: string) => boolean
  emptyMessage: (query: string) => string
  placeholder?: string
  /** Characters required before a search is sent (0 = search as soon as the list is opened). */
  minChars?: number
  debounceMs?: number
  helpText?: string
}

/**
 * Accessible, debounced, server-backed typeahead (ARIA 1.2 combobox with a listbox popup).
 *
 * The typed text is only ever a search term: the value handed to {@code onChange} is always a whole record
 * chosen from the server's results (or null), so a raw typed number can never become a submitted id.
 */
export function SearchableCombobox<T>({
  label,
  required,
  disabled,
  value,
  onChange,
  queryKey,
  fetchPage,
  getKey,
  renderOption,
  formatSelected,
  isExactMatch,
  emptyMessage,
  placeholder,
  minChars = 2,
  debounceMs = 300,
  helpText,
}: SearchableComboboxProps<T>) {
  const baseId = useId()
  const inputId = `${baseId}-input`
  const labelId = `${baseId}-label`
  const listboxId = `${baseId}-listbox`
  const containerRef = useRef<HTMLDivElement>(null)
  const inputRef = useRef<HTMLInputElement>(null)
  const refocusAfterClear = useRef(false)

  const [text, setText] = useState('')
  const [open, setOpen] = useState(false)
  const [activeIndex, setActiveIndex] = useState(0)

  const trimmed = text.trim()
  const term = useDebouncedValue(trimmed, debounceMs)
  const settled = trimmed === term
  const longEnough = term.length >= minChars

  const search = useQuery({
    queryKey: [...queryKey, term],
    queryFn: () => fetchPage(term),
    enabled: open && !value && longEnough,
    staleTime: 15_000,
  })

  const items = longEnough ? (search.data?.items ?? []) : []
  const active = items.length === 0 ? -1 : Math.min(activeIndex, items.length - 1)
  const exactItem = isExactMatch && term ? items.find((item) => isExactMatch(item, term)) : undefined

  useEffect(() => {
    if (!value && refocusAfterClear.current) {
      refocusAfterClear.current = false
      inputRef.current?.focus()
    }
  }, [value])

  function choose(item: T) {
    onChange(item)
    setText('')
    setOpen(false)
    setActiveIndex(0)
  }

  function onKeyDown(e: KeyboardEvent<HTMLInputElement>) {
    if (e.key === 'ArrowDown') {
      e.preventDefault()
      if (!open) setOpen(true)
      else if (items.length > 0) setActiveIndex(Math.min(active + 1, items.length - 1))
    } else if (e.key === 'ArrowUp') {
      e.preventDefault()
      if (items.length > 0) setActiveIndex(Math.max(active - 1, 0))
    } else if (e.key === 'Enter') {
      if (open) {
        // Never let Enter submit the surrounding form with a half-finished selection.
        e.preventDefault()
        const pick = exactItem ?? (active >= 0 ? items[active] : undefined)
        if (pick !== undefined && settled) choose(pick)
      }
    } else if (e.key === 'Escape') {
      if (open) {
        e.preventDefault()
        setOpen(false)
      } else if (text) {
        setText('')
      }
    }
  }

  const labelNode = (
    <label id={labelId} htmlFor={inputId} className="mb-1 block text-xs font-medium text-slate-600">
      {label}
      {required && <span aria-hidden="true"> *</span>}
    </label>
  )

  if (value) {
    return (
      <div>
        {labelNode}
        <div
          id={inputId}
          role="group"
          aria-labelledby={labelId}
          className="flex items-center justify-between gap-2 rounded-md border border-slate-300 bg-slate-50 px-3 py-2 text-sm"
        >
          <span className="min-w-0 break-words text-slate-800">{formatSelected(value)}</span>
          {!disabled && (
            <button
              type="button"
              aria-label={`Clear selected ${label}`}
              onClick={() => {
                refocusAfterClear.current = true
                onChange(null)
              }}
              className="shrink-0 text-slate-400 hover:text-slate-600"
            >
              <X size={15} aria-hidden="true" />
            </button>
          )}
        </div>
      </div>
    )
  }

  const searching = open && longEnough && (!settled || search.isFetching)
  const showPanel = open && !disabled

  return (
    <div
      ref={containerRef}
      className="relative"
      onBlur={(e) => {
        if (!containerRef.current?.contains(e.relatedTarget as Node | null)) setOpen(false)
      }}
    >
      {labelNode}
      <div className="relative">
        <Search size={15} aria-hidden="true" className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-slate-400" />
        <input
          ref={inputRef}
          id={inputId}
          type="text"
          role="combobox"
          aria-expanded={showPanel}
          aria-controls={listboxId}
          aria-autocomplete="list"
          aria-required={required || undefined}
          aria-activedescendant={showPanel && active >= 0 ? `${listboxId}-opt-${active}` : undefined}
          autoComplete="off"
          disabled={disabled}
          value={text}
          placeholder={placeholder}
          onChange={(e) => {
            setText(e.target.value)
            setActiveIndex(0)
            setOpen(true)
          }}
          onFocus={() => setOpen(true)}
          onKeyDown={onKeyDown}
          className="w-full rounded-md border border-slate-300 py-2 pl-9 pr-3 text-sm disabled:bg-slate-50"
        />
      </div>
      {helpText && <p className="mt-0.5 text-xs text-slate-400">{helpText}</p>}

      {exactItem !== undefined && settled && (
        <p role="status" className="mt-1 text-xs text-emerald-700">
          Resolved: <span className="font-medium">{formatSelected(exactItem)}</span> — press Enter to select.
        </p>
      )}

      {showPanel && (
        <div className="absolute z-20 mt-1 max-h-72 w-full overflow-y-auto rounded-md border border-slate-200 bg-white shadow-lg">
          {!longEnough && (
            <p role="status" className="px-3 py-2 text-xs text-slate-400">
              Type at least {minChars} characters to search.
            </p>
          )}
          {searching && (
            <p role="status" className="flex items-center gap-2 px-3 py-2 text-xs text-slate-400">
              <Loader2 size={12} className="animate-spin" aria-hidden="true" /> Searching…
            </p>
          )}
          {longEnough && settled && search.isError && (
            <div role="alert" className="px-3 py-2 text-xs text-red-600">
              Could not search {label.toLowerCase()}.{' '}
              <button type="button" onClick={() => void search.refetch()} className="font-medium underline">
                Retry
              </button>
            </div>
          )}
          {longEnough && settled && search.isSuccess && !search.isFetching && items.length === 0 && (
            <p role="status" className="px-3 py-2 text-xs text-slate-500">{emptyMessage(term)}</p>
          )}
          <ul id={listboxId} role="listbox" aria-label={`${label} results`} className={items.length ? '' : 'hidden'}>
            {items.map((item, index) => (
              <li
                key={getKey(item)}
                id={`${listboxId}-opt-${index}`}
                role="option"
                aria-selected={index === active}
                onMouseDown={(e) => e.preventDefault()}
                onMouseEnter={() => setActiveIndex(index)}
                onClick={() => choose(item)}
                className={`cursor-pointer px-3 py-2 ${index === active ? 'bg-slate-100' : 'hover:bg-slate-50'}`}
              >
                {renderOption(item)}
              </li>
            ))}
          </ul>
          {items.length > 0 && search.data?.hasMore && (
            <p role="status" className="border-t border-slate-100 px-3 py-1.5 text-xs text-slate-400">
              More matches exist — keep typing to narrow the list.
            </p>
          )}
        </div>
      )}
    </div>
  )
}
