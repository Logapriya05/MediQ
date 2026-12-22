import { render } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { vi } from 'vitest'
import App from '../App'
import { tokenStore } from '../api'
import { AuthProvider } from '../auth'
import type { Appointment, Me, Role } from '../types'

export interface Call { method: string; path: string; body: unknown; headers: Record<string, string> }
type Answer = unknown | ((call: Call) => unknown)

/** An error answer in the backend's Problem Details format. */
export class Problem {
  constructor(public status: number, public code: string, public detail = code, public extra: Record<string, unknown> = {}) {}
}

/**
 * Replaces the network, so the real pages, API client and router run against a scripted backend.
 * Keys are "METHOD /path" without the query. A request that is not listed fails the test's expectations with a 404.
 */
export function fakeBackend(answers: Record<string, Answer>) {
  const calls: Call[] = []
  vi.stubGlobal('fetch', vi.fn(async (url: string, init: RequestInit) => {
    const call: Call = {
      method: init.method ?? 'GET', path: url, headers: init.headers as Record<string, string>,
      body: init.body ? JSON.parse(init.body as string) : undefined,
    }
    calls.push(call)
    const key = `${call.method} ${url.split('?')[0]}`
    let answer = key in answers ? answers[key] : new Problem(404, 'NOT_FOUND', `No fake answer for ${key}`)
    if (typeof answer === 'function') answer = answer(call)
    if (answer instanceof Problem) {
      return new Response(JSON.stringify({ code: answer.code, detail: answer.detail, ...answer.extra }), { status: answer.status })
    }
    return answer === undefined ? new Response(null, { status: 204 }) : new Response(JSON.stringify(answer), { status: 200 })
  }))
  return { calls, sent: (method: string, path: string) => calls.filter(c => c.method === method && c.path.split('?')[0] === path) }
}

export function me(role: Role, more: Partial<Me> = {}): Me {
  return {
    id: 1, email: 'asha@test', fullName: 'Asha Raman', role, phone: null, gender: null, dateOfBirth: null,
    addressLine1: null, addressLine2: null, doctorApprovalStatus: role === 'DOCTOR' ? 'APPROVED' : null, ...more,
  }
}

export function page<T>(...content: T[]) {
  return { content, page: 0, size: 50, totalElements: content.length, totalPages: 1 }
}

export function appointment(more: Partial<Appointment> = {}): Appointment {
  return {
    id: 7, doctorId: 3, doctorName: 'Dr. Meera Nair', doctorSpecialty: 'Dermatologist', doctorImageUrl: null,
    doctorTimezone: 'Asia/Kolkata', patientId: 1, patientName: 'Asha Raman', startAt: '2030-01-07T04:30:00Z', endAt: '2030-01-07T05:00:00Z',
    status: 'PENDING_PAYMENT', reason: null, fee: 500, currency: 'INR', expiresAt: '2030-01-06T04:30:00Z', paymentStatus: null,
    rescheduleCount: 0, cancelledAt: null, cancellationReason: null, createdAt: '2030-01-06T04:15:00Z', ...more,
  }
}

export function openApp(path: string, { signedIn = false } = {}) {
  if (signedIn) tokenStore.set('test-token')
  return render(
    <MemoryRouter initialEntries={[path]} future={{ v7_startTransition: true, v7_relativeSplatPath: true }}>
      <AuthProvider><App /></AuthProvider>
    </MemoryRouter>)
}
