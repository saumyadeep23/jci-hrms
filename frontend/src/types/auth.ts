export type Role =
  | 'USER'
  | 'EMPLOYEE'
  | 'HR_ADMIN'
  | 'FINANCE_ADMIN'
  | 'CPF_ADMIN'
  | 'COOP_ADMIN'
  | 'SUPER_ADMIN'
  | 'SYSTEM_ADMIN'
  | 'HR_ADMIN_PERS'
  | 'HR_MAKER_PERS'
  | 'HR_ADMIN_BILL'
  | 'HR_MAKER_BILL'
  | 'HR_ADMIN_EST'
  | 'HR_MAKER_EST'
  /** JCI Payroll Engine master screens (PayrollMasterController) - see its own @PreAuthorize. */
  | 'BILL_SUPERVISOR'
  | 'FIN_ADMIN_CPF'
  | 'FIN_ADMIN'
  | 'FIN_MAKER_CPF'
  | 'FIN_ADMIN_DISB'
  | 'FIN_MAKER_DISB'
  | 'JCIECCS_ADMIN'
  | 'JCIECCS_MAKER'

export interface DecodedToken {
  sub?: string
  employee_id?: string | number
  /** Flat root-level roles claim - the shape a hand-minted dev JWT (or plenty of real IdPs) uses instead of Keycloak's nested realm_access/resource_access. */
  roles?: string[]
  realm_access?: { roles?: string[] }
  resource_access?: Record<string, { roles?: string[] }>
  exp?: number
  [key: string]: unknown
}

export interface AuthState {
  token: string | null
  roles: Role[]
  employeeId: number | null
  subject: string | null
}

/** GET /api/auth/me - DB-backed, not derived from decoding a token client-side. See AuthContext's `me`/`hasPermission`. */
export interface CurrentUser {
  employeeId: number
  /** Stable ApplicationUser identity for administration self-protection. */
  userId: number
  employeeCode: string
  name: string
  officialEmail: string
  designation: string | null
  photoUrl: string | null
  roles: string[]
  scopes: { roleCode: string; scopeType: string; scopeValue: number | null }[]
  permissions: string[]
}
