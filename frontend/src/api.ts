// Thin fetch wrapper. Errors from the backend are RFC 7807 Problem Details with a "code".
const BASE = import.meta.env.VITE_API_BASE_URL ?? ''
const TOKEN_KEY = 'mediq.token'

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string, public fieldErrors?: Record<string, string>) {
    super(message)
  }
}

export const tokenStore = {
  get: () => localStorage.getItem(TOKEN_KEY),
  set: (t: string) => localStorage.setItem(TOKEN_KEY, t),
  clear: () => localStorage.removeItem(TOKEN_KEY),
}

let onUnauthorized: () => void = () => {}
export function setUnauthorizedHandler(fn: () => void) { onUnauthorized = fn }

// Free hosting puts an idle backend to sleep, and waking it takes a minute or more. Screens subscribe to
// "slow" to explain the wait, and reads are retried until the backend answers.
const SLOW_AFTER_MS = 4_000
const RETRY_EVERY_MS = 4_000
const GIVE_UP_AFTER_MS = 240_000
const slowRequests = new Set<symbol>()
const slowListeners = new Set<() => void>()

export const slowness = {
  isSlow: () => slowRequests.size > 0,
  subscribe: (fn: () => void) => { slowListeners.add(fn); return () => { slowListeners.delete(fn) } },
}

async function trackSlow<T>(work: () => Promise<T>): Promise<T> {
  const id = Symbol()
  const notify = () => slowListeners.forEach(fn => fn())
  const timer = setTimeout(() => { slowRequests.add(id); notify() }, SLOW_AFTER_MS)
  try { return await work() } finally {
    clearTimeout(timer)
    if (slowRequests.delete(id)) notify()
  }
}

/** Only GET is repeated: repeating a POST could book or pay twice. */
async function fetchWhenAwake(url: string, init: RequestInit): Promise<Response> {
  const canRetry = import.meta.env.PROD && init.method === 'GET'
  const deadline = Date.now() + GIVE_UP_AFTER_MS
  for (;;) {
    const res = await fetch(url, init).catch((e: unknown) => {
      if (!canRetry || Date.now() > deadline) throw e
      return null
    })
    if (res && !(canRetry && [502, 503, 504].includes(res.status) && Date.now() < deadline)) return res
    await new Promise(r => setTimeout(r, RETRY_EVERY_MS))
  }
}

async function request<T>(method: string, path: string, body?: unknown, headers: Record<string, string> = {}): Promise<T> {
  const token = tokenStore.get()
  const res = await trackSlow(() => fetchWhenAwake(BASE + path, {
    method,
    headers: {
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
      ...headers,
    },
    body: body !== undefined ? JSON.stringify(body) : undefined,
  }))
  if (res.status === 204) return undefined as T
  const text = await res.text()
  const data = text ? JSON.parse(text) : undefined
  if (!res.ok) {
    if (res.status === 401 && token) onUnauthorized()
    // The request id is in the backend's logs, so a reported error can be looked up.
    const reference = res.status >= 500 && data?.requestId ? ` (reference ${data.requestId})` : ''
    throw new ApiError(res.status, data?.code ?? 'ERROR', (data?.detail ?? `Request failed (${res.status})`) + reference, data?.errors)
  }
  return data as T
}

export const api = {
  get: <T>(path: string) => request<T>('GET', path),
  post: <T>(path: string, body?: unknown, headers?: Record<string, string>) => request<T>('POST', path, body ?? {}, headers),
  put: <T>(path: string, body: unknown) => request<T>('PUT', path, body),
  patch: <T>(path: string, body: unknown) => request<T>('PATCH', path, body),
  del: <T>(path: string) => request<T>('DELETE', path),
}

export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) {
    if (e.fieldErrors) {
      return Object.entries(e.fieldErrors).map(([f, m]) => `${f}: ${m}`).join(', ')
    }
    return e.message
  }
  return 'Something went wrong. Please try again.'
}
