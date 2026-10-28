import { createContext, useContext } from 'react'

export interface RemittanceWorkspaceSelection {
  /** The draft/working batch currently in focus across Preparation/Authorization/Bank Submission tabs. */
  batchId: number | null
  /** Office filter applied to Ready for Payment / Register - null means "my scope, no further filter". */
  officeId: number | null
}

export interface RemittanceWorkspaceContextValue {
  selection: RemittanceWorkspaceSelection
  setSelection: (next: Partial<RemittanceWorkspaceSelection>) => void
}

export const RemittanceWorkspaceContext = createContext<RemittanceWorkspaceContextValue | null>(null)

export function useRemittanceWorkspace(): RemittanceWorkspaceContextValue {
  const ctx = useContext(RemittanceWorkspaceContext)
  if (!ctx) {
    throw new Error('useRemittanceWorkspace() must be used within RemittanceWorkspacePage')
  }
  return ctx
}
