import { createContext, useContext } from 'react'
import type { PayrollBatchResponse } from '../../../types/api'

export interface PayrollWorkspaceSelection {
  cycleYear: number
  cycleMonth: number
  regionalOfficeId: number | null
  batchId: number | null
}

export interface PayrollWorkspaceContextValue {
  selection: PayrollWorkspaceSelection
  setSelection: (next: Partial<PayrollWorkspaceSelection>) => void
  batches: PayrollBatchResponse[]
  batchesLoading: boolean
  selectedBatch: PayrollBatchResponse | null
}

/**
 * Shared Financial Year / Month / Regional Office / Batch selection for every Payroll Workspace tab -
 * see PayrollWorkspacePage for the provider. New tabs read it with usePayrollWorkspace() instead of
 * keeping their own cycleYear/cycleMonth state, so the fixed context selector at the top of the
 * workspace actually drives every tab rather than just the ones that happen to read the URL.
 */
export const PayrollWorkspaceContext = createContext<PayrollWorkspaceContextValue | null>(null)

export function usePayrollWorkspace(): PayrollWorkspaceContextValue {
  const ctx = useContext(PayrollWorkspaceContext)
  if (!ctx) {
    throw new Error('usePayrollWorkspace() must be used within PayrollWorkspacePage')
  }
  return ctx
}
