import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it } from 'vitest'
import { localDateKey, todayKey } from '../format'
import { appointment, fakeBackend, me, openApp, page, Problem } from '../test/helpers'

const TZ = 'America/New_York'
const doctor = {
  id: 3, name: 'Dr. Meera Nair', specialty: 'Dermatologist', specialtyId: 2, degree: 'MBBS', experienceYears: 8, about: 'About',
  consultationFee: 500, currency: 'INR', imageUrl: null, acceptingAppointments: true, addressLine1: null, addressLine2: null, timezone: TZ,
}
const policy = { paymentHoldMinutes: 15, cancellationCutoffHours: 2, maxReschedules: 2 }

/** 15:00 UTC tomorrow: 10 or 11 in the morning in New York, so on the same date in both. */
const slot = { startAt: `${todayKey(TZ, 1)}T15:00:00Z`, endAt: `${todayKey(TZ, 1)}T15:30:00Z` }

const doctorPage = {
  'GET /api/v1/doctors/3': doctor,
  'GET /api/v1/doctors': page(),
  'GET /api/v1/doctors/3/availability': { doctorId: 3, timezone: TZ, slots: [slot] },
}

async function chooseSlot() {
  const day = String(Number(localDateKey(slot.startAt, TZ).slice(8)))
  await userEvent.click(await screen.findByRole('button', { name: new RegExp(`^[A-Z]{3}\\s*${day}\\D`) }))
  await userEvent.click(await screen.findByRole('button', { name: /1[01]:00/ }))
}

describe('booking a slot', () => {
  it('asks for the doctor\'s local dates, books the chosen instant and shows the appointment', async () => {
    const backend = fakeBackend({
      ...doctorPage, 'GET /api/v1/me': me('PATIENT'), 'POST /api/v1/appointments': appointment(),
      'GET /api/v1/appointments': page(appointment()), 'GET /api/v1/booking-policy': policy,
    })
    openApp('/appointment/3', { signedIn: true })
    await chooseSlot()
    expect(backend.sent('GET', '/api/v1/doctors/3/availability')[0].path).toContain(`from=${todayKey(TZ)}&to=${todayKey(TZ, 6)}`)
    await userEvent.type(screen.getByLabelText(/Reason for visit/), 'Rash')
    await userEvent.click(screen.getByRole('button', { name: 'Book an appointment' }))
    expect(await screen.findByText('My appointments')).toBeInTheDocument()
    expect(backend.sent('POST', '/api/v1/appointments')[0].body).toEqual({ doctorId: 3, startAt: slot.startAt, reason: 'Rash' })
  })

  it('reloads the slots when somebody else was faster', async () => {
    const backend = fakeBackend({
      ...doctorPage, 'GET /api/v1/me': me('PATIENT'),
      'POST /api/v1/appointments': new Problem(409, 'SLOT_UNAVAILABLE', 'This slot is no longer available'),
    })
    openApp('/appointment/3', { signedIn: true })
    await chooseSlot()
    await userEvent.click(screen.getByRole('button', { name: 'Book an appointment' }))
    expect(await screen.findByText('This slot is no longer available')).toBeInTheDocument()
    await waitFor(() => expect(backend.sent('GET', '/api/v1/doctors/3/availability')).toHaveLength(2))
  })

  it('repeats a booking whose answer was lost with the same key', async () => {
    let lost = true
    const backend = fakeBackend({
      ...doctorPage, 'GET /api/v1/me': me('PATIENT'), 'GET /api/v1/appointments': page(appointment()), 'GET /api/v1/booking-policy': policy,
      'POST /api/v1/appointments': () => { if (lost) { lost = false; throw new TypeError('Failed to fetch') } return appointment() },
    })
    openApp('/appointment/3', { signedIn: true })
    await chooseSlot()
    await userEvent.click(screen.getByRole('button', { name: 'Book an appointment' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Book an appointment' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Book an appointment' }))
    expect(await screen.findByText('My appointments')).toBeInTheDocument()
    const keys = backend.sent('POST', '/api/v1/appointments').map(c => c.headers['Idempotency-Key'])
    expect(keys[0]).toMatch(/^[0-9a-f-]{36}$/)
    expect(keys).toEqual([keys[0], keys[0]])
  })

  it('sends a visitor to the login instead of booking', async () => {
    const backend = fakeBackend(doctorPage)
    openApp('/appointment/3')
    await chooseSlot()
    await userEvent.click(screen.getByRole('button', { name: 'Book an appointment' }))
    expect(await screen.findByText('Create Account')).toBeInTheDocument()
    expect(backend.sent('POST', '/api/v1/appointments')).toHaveLength(0)
  })
})

describe('finding a doctor', () => {
  it('filters by speciality, date and name, and opens the calendar on that date', async () => {
    const date = todayKey('Asia/Kolkata', 20)
    const backend = fakeBackend({ ...doctorPage, 'GET /api/v1/specialties': [{ id: 2, name: 'Dermatologist' }], 'GET /api/v1/doctors': page(doctor) })
    openApp(`/doctors?date=${date}`)
    await userEvent.click(await screen.findByRole('button', { name: 'Dermatologist' }))
    await userEvent.type(screen.getByLabelText(/name/), 'meera')
    await waitFor(() => expect(backend.sent('GET', '/api/v1/doctors').at(-1)!.path).toContain('name=meera'))
    const query = new URLSearchParams(backend.sent('GET', '/api/v1/doctors').at(-1)!.path.split('?')[1])
    expect(Object.fromEntries(query)).toMatchObject({ specialty: '2', date, name: 'meera', sort: 'NAME', page: '0' })

    await userEvent.click(await screen.findByRole('link', { name: /Dr. Meera Nair/ }))
    await waitFor(() => expect(backend.sent('GET', '/api/v1/doctors/3/availability')[0].path).toContain(`from=${date}`))
  })

  it('says so when nobody is free that day', async () => {
    fakeBackend({ 'GET /api/v1/doctors': page(), 'GET /api/v1/specialties': [] })
    openApp('/doctors?date=2030-01-01')
    expect(await screen.findByText('No doctor has a free slot on this day.')).toBeInTheDocument()
  })
})

describe('my appointments', () => {
  let current = appointment()
  const base = () => ({
    'GET /api/v1/me': me('PATIENT'), 'GET /api/v1/booking-policy': policy,
    'GET /api/v1/appointments': () => page(current), 'GET /api/v1/appointments/7': () => current,
    'POST /api/v1/appointments/7/payment-order': { id: 1, appointmentId: 7, provider: 'fake', providerOrderId: 'order_1', amount: 500, currency: 'INR', status: 'PENDING', checkoutKey: null, checkoutUrl: null },
  })
  beforeEach(() => { current = appointment() })

  it('shows an appointment as confirmed only once the backend says so', async () => {
    const backend = fakeBackend({
      ...base(),
      'POST /api/v1/dev/fake-payments/7/simulate': () => { current = appointment({ status: 'CONFIRMED', paymentStatus: 'CAPTURED' }); return {} },
    })
    openApp('/my-appointments', { signedIn: true })
    await userEvent.click(await screen.findByRole('button', { name: 'Pay online' }))
    const checkout = within(await screen.findByRole('dialog'))
    expect(screen.getByText('pending payment')).toBeInTheDocument()
    await userEvent.click(checkout.getByRole('button', { name: 'Pay (test success)' }))
    expect(await screen.findByText('confirmed')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Pay online' })).not.toBeInTheDocument()
    // The same key every time, so a double click cannot create two orders.
    expect(backend.sent('POST', '/api/v1/appointments/7/payment-order')[0].headers['Idempotency-Key']).toBe('appt-7')
  })

  it('asks the backend for the result when the patient returns from Stripe\'s page', async () => {
    const backend = fakeBackend({
      ...base(),
      'POST /api/v1/appointments/7/payment/sync': () => { current = appointment({ status: 'CONFIRMED', paymentStatus: 'CAPTURED' }); return {} },
    })
    openApp('/my-appointments?appointment=7&checkout=done', { signedIn: true })
    expect(await screen.findByText('confirmed')).toBeInTheDocument()
    expect(backend.sent('POST', '/api/v1/appointments/7/payment/sync')).toHaveLength(1)
  })

  it('keeps asking when the first check after paying fails', async () => {
    let tries = 0
    fakeBackend({
      ...base(),
      'POST /api/v1/appointments/7/payment/sync': () => {
        if (++tries === 1) return new Problem(502, 'PAYMENT_PROVIDER_UNAVAILABLE')
        current = appointment({ status: 'CONFIRMED', paymentStatus: 'CAPTURED' }); return {}
      },
    })
    openApp('/my-appointments?appointment=7&checkout=done', { signedIn: true })
    expect(await screen.findByText('confirmed', {}, { timeout: 4000 })).toBeInTheDocument()
    expect(tries).toBe(2)
  })

  it('says at once that a payment for a released slot is refunded', async () => {
    const backend = fakeBackend({
      ...base(),
      'POST /api/v1/appointments/7/payment/sync': () => { current = appointment({ status: 'EXPIRED', paymentStatus: 'REFUND_PENDING' }); return {} },
    })
    openApp('/my-appointments?appointment=7&checkout=done', { signedIn: true })
    expect(await screen.findByText(/arrived after the slot was released/)).toBeInTheDocument()
    expect(backend.sent('POST', '/api/v1/appointments/7/payment/sync')).toHaveLength(1)
  })

  it('still checks the payment when the patient has to log in again on return', async () => {
    const backend = fakeBackend({
      ...base(), 'POST /api/v1/auth/login': { accessToken: 'new-token', user: me('PATIENT') },
      'POST /api/v1/appointments/7/payment/sync': () => { current = appointment({ status: 'CONFIRMED', paymentStatus: 'CAPTURED' }); return {} },
    })
    openApp('/my-appointments?appointment=7&checkout=done')
    await userEvent.click(await screen.findByRole('button', { name: 'Login here' }))
    await userEvent.type(screen.getByLabelText('Email'), 'asha@test')
    await userEvent.type(screen.getByLabelText('Password'), 'Password1!')
    await userEvent.click(screen.getByRole('button', { name: 'Login' }))
    expect(await screen.findByText('confirmed')).toBeInTheDocument()
    expect(backend.sent('POST', '/api/v1/appointments/7/payment/sync')).toHaveLength(1)
  })

  it('explains the refund and cancels only after the patient confirms', async () => {
    current = appointment({ status: 'CONFIRMED', paymentStatus: 'CAPTURED' })
    const backend = fakeBackend({ ...base(), 'POST /api/v1/appointments/7/cancel': () => appointment({ status: 'CANCELLED' }) })
    openApp('/my-appointments', { signedIn: true })
    const cancel = await screen.findByRole('button', { name: 'Cancel appointment' })
    await userEvent.click(cancel)
    expect(screen.getByRole('dialog')).toHaveTextContent('The full fee is refunded')
    expect(screen.getByRole('dialog')).toHaveTextContent('until 2 hours before the start')
    await userEvent.keyboard('{Escape}')
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
    expect(backend.sent('POST', '/api/v1/appointments/7/cancel')).toHaveLength(0)

    await userEvent.click(cancel)
    await userEvent.type(screen.getByLabelText(/Reason/), 'Feeling better')
    await userEvent.click(screen.getByRole('button', { name: 'Yes, cancel it' }))
    expect(await screen.findByText('cancelled')).toBeInTheDocument()
    expect(backend.sent('POST', '/api/v1/appointments/7/cancel')[0].body).toEqual({ reason: 'Feeling better' })
  })

  it('loads the free times again when the new time was just taken', async () => {
    current = appointment({ status: 'CONFIRMED', paymentStatus: 'CAPTURED', doctorTimezone: TZ })
    const backend = fakeBackend({
      ...base(), 'GET /api/v1/doctors/3/availability': doctorPage['GET /api/v1/doctors/3/availability'],
      'POST /api/v1/appointments/7/reschedule': new Problem(409, 'SLOT_UNAVAILABLE', 'This slot is no longer available'),
    })
    openApp('/my-appointments', { signedIn: true })
    await userEvent.click(await screen.findByRole('button', { name: 'Reschedule' }))
    await chooseSlot()
    await userEvent.click(screen.getByRole('button', { name: 'Confirm new time' }))
    expect(await screen.findByText('This slot is no longer available')).toBeInTheDocument()
    await waitFor(() => expect(backend.sent('GET', '/api/v1/doctors/3/availability')).toHaveLength(2))
    expect(screen.getByRole('button', { name: 'Confirm new time' })).toBeDisabled()
  })

  it('shows one appointment in full, also before any payment was started', async () => {
    fakeBackend({
      'GET /api/v1/me': me('PATIENT'), 'GET /api/v1/appointments/7': appointment({ reason: 'Rash', status: 'CANCELLED', cancelledAt: '2030-01-06T05:00:00Z', cancellationReason: 'Travelling' }),
      'GET /api/v1/appointments/7/payment': new Problem(404, 'NOT_FOUND'),
    })
    openApp('/my-appointments/7', { signedIn: true })
    expect(await screen.findByText('Rash')).toBeInTheDocument()
    expect(screen.getByText(/Travelling/)).toBeInTheDocument()
    expect(await screen.findByText('Not started')).toBeInTheDocument()
  })

  it('offers rescheduling only within the admin\'s limit', async () => {
    current = appointment({ rescheduleCount: 1 })
    fakeBackend({ ...base(), 'GET /api/v1/booking-policy': { ...policy, maxReschedules: 1, cancellationCutoffHours: 5 } })
    openApp('/my-appointments', { signedIn: true })
    expect(await screen.findByText(/until\s+5 hours before the start/)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reschedule' })).not.toBeInTheDocument()
  })

  it('offers a retry when the list cannot be loaded', async () => {
    let broken = true
    fakeBackend({ ...base(), 'GET /api/v1/appointments': () => broken ? new Problem(500, 'INTERNAL_ERROR', 'Unexpected server error') : page(current) })
    openApp('/my-appointments', { signedIn: true })
    expect(await screen.findByRole('alert')).toHaveTextContent('Unexpected server error')
    broken = false
    await userEvent.click(screen.getByRole('button', { name: 'Try again' }))
    expect(await screen.findByText('Dr. Meera Nair')).toBeInTheDocument()
  })
})
