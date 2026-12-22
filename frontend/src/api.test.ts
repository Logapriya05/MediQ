import { afterEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError, errorMessage, setUnauthorizedHandler, tokenStore } from './api'
import { fakeBackend, Problem } from './test/helpers'

afterEach(() => { vi.unstubAllEnvs(); vi.useRealTimers(); setUnauthorizedHandler(() => {}) })

describe('api', () => {
  it('sends the token and the body, and returns the JSON', async () => {
    tokenStore.set('abc')
    const backend = fakeBackend({ 'POST /x': { id: 1 } })
    expect(await api.post('/x', { a: 1 }, { 'Idempotency-Key': 'k' })).toEqual({ id: 1 })
    expect(backend.calls[0]).toMatchObject({ body: { a: 1 }, headers: { Authorization: 'Bearer abc', 'Idempotency-Key': 'k' } })
  })

  it('accepts an empty 204 answer', async () => {
    fakeBackend({ 'DELETE /x': undefined })
    expect(await api.del('/x')).toBeUndefined()
  })

  it('turns Problem Details into an ApiError', async () => {
    fakeBackend({ 'GET /x': new Problem(409, 'SLOT_UNAVAILABLE', 'This slot is no longer available') })
    const error = await api.get('/x').catch(e => e)
    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 409, code: 'SLOT_UNAVAILABLE' })
    expect(errorMessage(error)).toBe('This slot is no longer available')
  })

  it('names the fields of a validation error and the reference of a server error', async () => {
    fakeBackend({
      'GET /v': new Problem(400, 'VALIDATION_FAILED', 'x', { errors: { email: 'must be valid' } }),
      'GET /s': new Problem(500, 'INTERNAL_ERROR', 'Unexpected server error', { requestId: 'r-1' }),
    })
    expect(errorMessage(await api.get('/v').catch(e => e))).toBe('email: must be valid')
    expect(errorMessage(await api.get('/s').catch(e => e))).toContain('reference r-1')
  })

  it('signs out on 401 only if there was a token: a wrong password is not an expired session', async () => {
    const onUnauthorized = vi.fn()
    setUnauthorizedHandler(onUnauthorized)
    fakeBackend({ 'POST /login': new Problem(401, 'INVALID_CREDENTIALS'), 'GET /me': new Problem(401, 'UNAUTHORIZED') })
    await api.post('/login').catch(() => {})
    expect(onUnauthorized).not.toHaveBeenCalled()
    tokenStore.set('old')
    await api.get('/me').catch(() => {})
    expect(onUnauthorized).toHaveBeenCalledOnce()
  })

  it('while the demo server wakes up, repeats reads but never writes', async () => {
    vi.stubEnv('PROD', true)
    vi.useFakeTimers()
    let attempts = 0
    const backend = fakeBackend({
      'GET /x': () => ++attempts < 3 ? new Problem(503, 'ASLEEP') : { ok: true },
      'POST /pay': new Problem(503, 'ASLEEP'),
    })
    const read = api.get('/x')
    await vi.advanceTimersByTimeAsync(10_000)
    expect(await read).toEqual({ ok: true })
    await expect(api.post('/pay')).rejects.toMatchObject({ status: 503 })
    expect(backend.sent('POST', '/pay')).toHaveLength(1)
  })
})
