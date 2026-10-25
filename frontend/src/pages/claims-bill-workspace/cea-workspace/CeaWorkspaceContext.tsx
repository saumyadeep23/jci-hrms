import { createContext, useContext } from 'react'

export interface CeaWorkspaceContextValue {
  academicYear: string
  setAcademicYear: (value: string) => void
}

/** Shared "Academic Year" filter for the Dashboard/Eligibility/Register tabs - set once at the top of the workspace, read by any tab via useCeaWorkspace(). */
export const CeaWorkspaceContext = createContext<CeaWorkspaceContextValue | null>(null)

export function useCeaWorkspace(): CeaWorkspaceContextValue {
  const ctx = useContext(CeaWorkspaceContext)
  if (!ctx) {
    throw new Error('useCeaWorkspace() must be used within CeaWorkspacePage')
  }
  return ctx
}
