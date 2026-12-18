import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../api/client'
import { useAuth } from './AuthContext'

export function useLeaveApplicationLogAccess() {
  const { me } = useAuth()
  const employeeId = me?.employeeId
  const query = useQuery({
    queryKey: ['leave-application-log', employeeId, 'access'],
    enabled: employeeId != null,
    queryFn: async () => (await apiClient.get<boolean>('/v1/leave/application-log/access')).data,
    retry: false,
    staleTime: 60_000,
  })
  return { ...query, employeeId }
}
