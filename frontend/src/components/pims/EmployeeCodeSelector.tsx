import { apiClient } from '../../api/client'
import { formatEmployee, formatPostShort } from '../../lib/postManagementLabels'
import type { EmployeeLookupPurpose, EmployeeLookupResult, Page } from '../../types/api'
import { SearchableCombobox } from '../common/SearchableCombobox'

const EMPTY_MESSAGE: Record<EmployeeLookupPurpose, (q: string) => string> = {
  MOVEMENT: (q) => `No employee found with code or name "${q}". Check the employee code and try again.`,
  HISTORY_POSTING: (q) => `No employee found with code or name "${q}". Check the employee code and try again.`,
  LIAISON_OFFICER: (q) => `No active Liaison Officer found with code or name "${q}". Only employees holding the LIAISON_OFFICER functional role can be selected.`,
}

/**
 * Searchable employee selector for Post Management: search by employee code or name, shown as
 * "EMPLOYEE_CODE — Employee Name". The workflow reads the internal id from the selected record ({@code value.id});
 * the user never sees or types it. Backed by the purpose-scoped, permission-checked
 * GET /v1/post-management/lookups/employees (code, name and designation only).
 */
export function EmployeeCodeSelector({
  value,
  onChange,
  purpose,
  label = 'Employee',
  required,
  disabled,
  debounceMs,
}: {
  value: EmployeeLookupResult | null
  onChange: (employee: EmployeeLookupResult | null) => void
  purpose: EmployeeLookupPurpose
  label?: string
  required?: boolean
  disabled?: boolean
  debounceMs?: number
}) {
  return (
    <SearchableCombobox<EmployeeLookupResult>
      label={label}
      required={required}
      disabled={disabled}
      value={value}
      onChange={onChange}
      queryKey={['pm-lookup-employees', purpose]}
      fetchPage={async (q) => {
        const { data } = await apiClient.get<Page<EmployeeLookupResult>>('/v1/post-management/lookups/employees', {
          params: { q, purpose, page: 0, size: 15 },
        })
        return { items: data.content, hasMore: !data.last }
      }}
      getKey={(e) => e.id}
      formatSelected={(e) => formatEmployee(e.employeeCode, e.fullName)}
      isExactMatch={(e, q) => e.employeeCode.toLowerCase() === q.toLowerCase()}
      emptyMessage={EMPTY_MESSAGE[purpose]}
      placeholder="Search by employee code or name"
      minChars={2}
      debounceMs={debounceMs}
      renderOption={(e) => (
        <>
          <div className="text-sm text-slate-800">
            <span className="font-mono font-medium">{e.employeeCode}</span> — {e.fullName}
          </div>
          {(e.designationTitle || e.currentPost) && (
            <div className="text-xs text-slate-500">
              {e.designationTitle}
              {e.currentPost && (
                <>
                  {e.designationTitle ? ' · ' : ''}Current post: {formatPostShort(e.currentPost)}
                </>
              )}
            </div>
          )}
        </>
      )}
    />
  )
}
