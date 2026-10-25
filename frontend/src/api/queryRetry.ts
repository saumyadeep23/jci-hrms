import { isAxiosError } from 'axios'

/** Authorization failures cannot be repaired by repeating the same request. */
export function shouldRetryQuery(failureCount: number, error: unknown): boolean {
  if (isAxiosError(error) && [401, 403].includes(error.response?.status ?? 0)) return false
  return failureCount < 1
}
