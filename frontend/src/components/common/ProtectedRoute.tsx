import { Navigate } from 'react-router-dom'
import type { ReactNode } from 'react'
import { useAuth } from '../../auth/AuthContext'
import type { Role } from '../../types/auth'
import { LoadingState } from './ui'

interface ProtectedRouteProps {
  children: ReactNode
  roles?: Role[]
  /** DB-backed (GET /api/auth/me), any-of match - see AuthContext.hasPermission. Prefer this over `roles` for new routes; `roles` stays for existing pages built against the legacy JWT-claim role model. */
  permissions?: string[]
  /** When true, roles and permissions are alternatives (either grants access) instead of both being required - for pages whose backend accepts a role OR an RBAC permission. */
  anyOf?: boolean
}

export function ProtectedRoute({ children, roles, permissions, anyOf }: ProtectedRouteProps) {
  const { isAuthenticated, authLoading, authError, hasRole, hasPermission } = useAuth()

  if (authLoading) {
    return <div className="flex h-full items-center justify-center p-8"><LoadingState label="Checking your session..." /></div>
  }
  if (authError) {
    return (
      <div className="flex h-full flex-col items-center justify-center gap-2 p-8 text-center">
        <p className="text-lg font-semibold text-slate-700">Unable to verify your session</p>
        <p className="text-sm text-slate-500">Please check the HRMS connection and refresh the page.</p>
      </div>
    )
  }
  if (!isAuthenticated) {
    return <Navigate to="/login" replace />
  }
  const roleDenied = Boolean(roles && roles.length > 0 && !hasRole(...roles))
  const permissionDenied = Boolean(permissions && permissions.length > 0 && !hasPermission(...permissions))
  const denied = anyOf && roles?.length && permissions?.length ? roleDenied && permissionDenied : roleDenied || permissionDenied
  if (denied) {
    return (
      <div className="flex h-full flex-col items-center justify-center gap-2 p-8 text-center">
        <p className="text-lg font-semibold text-slate-700">Access restricted</p>
        <p className="text-sm text-slate-500">Your role does not have permission to view this page.</p>
      </div>
    )
  }
  return <>{children}</>
}
