import { vi } from 'vitest'
import { apiClient } from '../api/client'

type Handler = unknown | ((config?: { params?: Record<string, unknown> }, body?: unknown) => unknown)
export type Routes = Record<string, Handler>

/** Routes keyed "METHOD /path/regex-free-substring" -> response body (or function(config/body) -> body). An unmatched call rejects, so a test notices any unexpected API use. */
export function mockApi(routes: Routes) {
  const respond = (method: 'GET' | 'DELETE' | 'POST' | 'PATCH' | 'PUT') => async (url: string, a?: unknown, b?: unknown) => {
    const key = Object.keys(routes).find((k) => k.startsWith(method + ' ') && url.includes(k.slice(method.length + 1)))
    if (!key) throw Object.assign(new Error(`unmocked ${method} ${url}`), { response: { status: 404, data: { message: 'unmocked' } } })
    const h = routes[key]
    const noBody = method === 'GET' || method === 'DELETE'
    const body = noBody ? undefined : a
    const config = noBody ? (a as { params?: Record<string, unknown> } | undefined) : (b as { params?: Record<string, unknown> } | undefined)
    const data = typeof h === 'function' ? await (h as (c?: unknown, bd?: unknown) => unknown)(config, body) : h
    if (data instanceof Error) throw data
    return { data }
  }
  vi.mocked(apiClient.get).mockImplementation(respond('GET') as never)
  vi.mocked(apiClient.post).mockImplementation(respond('POST') as never)
  vi.mocked(apiClient.patch).mockImplementation(respond('PATCH') as never)
  vi.mocked(apiClient.put).mockImplementation(respond('PUT') as never)
  // Not every test's vi.mock('../../api/client') factory stubs `delete` - only wire it up when present,
  // so this stays additive instead of breaking every existing mockApi() caller that omits it.
  if (apiClient.delete) {
    vi.mocked(apiClient.delete).mockImplementation(respond('DELETE') as never)
  }
}

export const apiError = (status: number, message: string) => Object.assign(new Error(message), { isAxiosError: true, response: { status, data: { message, status } } })
