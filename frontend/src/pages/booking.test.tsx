import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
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
  await userEvent.click(await screen.findByRole('button', { name: new RegExp(`^[A-Z]{3}\\s*${day}$`) }))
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

  it('sends a visitor to the login instead of booking', async () => {
    const backend = fakeBackend(doctorPage)
    openApp('/appointment/3')
    await chooseSlot()
    await userEvent.click(screen.getByRole('button', { name: 'Book an appointment' }))
    expect(await screen.findByText('Create Account')).toBeInTheDocument()
    expect(backend.sent('POST', '/api/v1/appointments')).toHaveLength(0)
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

  it('cancels only after the patient confirms', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValueOnce(false).mockReturnValue(true)
    const backend = fakeBackend({ ...base(), 'POST /api/v1/appointments/7/cancel': () => appointment({ status: 'CANCELLED' }) })
    openApp('/my-appointments', { signedIn: true })
    const cancel = await screen.findByRole('button', { name: 'Cancel appointment' })
    await userEvent.click(cancel)
    expect(backend.sent('POST', '/api/v1/appointments/7/cancel')).toHaveLength(0)
    await userEvent.click(cancel)
    expect(await screen.findByText('cancelled')).toBeInTheDocument()
    expect(confirm).toHaveBeenCalledTimes(2)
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
