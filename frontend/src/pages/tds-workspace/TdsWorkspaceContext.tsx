import { createContext, useContext } from 'react'

export interface TdsWorkspaceSelection {
  /** "YYYY-YYYY" financial year, shared by Salary TDS Review and Employee Declarations. */
  financialYear: string
  /** The payroll batch currently in focus for Salary TDS Review - set from the ?batchId= deep link
   * coming from the Payroll Workspace's status card, or picked manually inside the tab. */
  batchId: number | null
}

export interface TdsWorkspaceContextValue {
  selection: TdsWorkspaceSelection
  setSelection: (next: Partial<TdsWorkspaceSelection>) => void
}

export const TdsWorkspaceContext = createContext<TdsWorkspaceContextValue | null>(null)

export function useTdsWorkspace(): TdsWorkspaceContextValue {
  const ctx = useContext(TdsWorkspaceContext)
  if (!ctx) {
    throw new Error('useTdsWorkspace() must be used within TdsWorkspacePage')
  }
  return ctx
}

/** April-March FY label ("2026-2027") from today's date - same rule used server-side (never carried across sessions). */
export function currentFinancialYear(): string {
  const today = new Date()
  const startYear = today.getMonth() + 1 >= 4 ? today.getFullYear() : today.getFullYear() - 1
  return `${startYear}-${startYear + 1}`
}
