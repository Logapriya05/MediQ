import axe from 'axe-core'
import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { appointment, fakeBackend, me, openApp, page, Problem } from '../test/helpers'
import type { Me, Role } from '../types'

const doctor = {
  id: 3, name: 'Dr. Meera Nair', specialty: 'Dermatologist', specialtyId: 2, degree: 'MBBS', experienceYears: 8, about: 'About her',
  consultationFee: 500, currency: 'INR', imageUrl: null, acceptingAppointments: true, addressLine1: null, addressLine2: null, timezone: 'UTC',
}
const minute = { start: '2030-01-01T00:00:00Z', succeeded: 1, clientErrors: 0, serverErrors: 0, p95Ms: 5 }

function backend(user?: Me) {
  return fakeBackend({
    ...(user && { 'GET /api/v1/me': user }),
    'GET /api/v1/specialties': [{ id: 2, name: 'Dermatologist' }],
    'GET /api/v1/doctors': page(doctor), 'GET /api/v1/doctors/3': doctor,
    'GET /api/v1/doctors/3/availability': { doctorId: 3, timezone: 'UTC', slots: [] },
    'GET /api/v1/booking-policy': { paymentHoldMinutes: 15, cancellationCutoffHours: 2, maxReschedules: 2 },
    'GET /api/v1/appointments': page(appointment()), 'GET /api/v1/appointments/7': appointment(),
    'GET /api/v1/notifications': [{ id: 1, type: 'T', message: 'Appointment #7 is confirmed', read: false, createdAt: '2030-01-01T00:00:00Z' }],
    'POST /api/v1/notifications/1/read': undefined,
    'POST /api/v1/appointments/7/cancel': appointment({ status: 'CANCELLED' }),
    'GET /api/v1/doctor/profile': doctor, 'GET /api/v1/doctor/appointments': page(appointment()),
    'GET /api/v1/doctor/schedule': { timezone: 'UTC', appointmentsOutsideHours: 0, rules: [{ weekday: 1, startTime: '09:00', endTime: '12:00', slotDurationMinutes: 30 }] },
    'GET /api/v1/doctor/schedule-exceptions': [{ id: 1, startAt: '2030-01-07T14:00:00Z', endAt: '2030-01-07T16:00:00Z', type: 'LEAVE', reason: null, bookedAppointments: 0 }],
    'GET /api/v1/admin/dashboard': { patients: 1, approvedDoctors: 1, pendingDoctors: 0, confirmedAppointments: 0, pendingPaymentAppointments: 0, completedAppointments: 0 },
    'GET /api/v1/admin/doctors': page({ ...doctor, email: 'd@test', licenseReference: 'L', approvalStatus: 'PENDING' }),
    'GET /api/v1/admin/appointments': page(appointment()),
    'GET /api/v1/admin/users': page({ id: 5, fullName: 'Vikram Iyer', email: 'v@test', role: 'PATIENT', status: 'ACTIVE', createdAt: '2026-12-01T00:00:00Z', disabledAt: null, erasedAt: null, upcomingAppointments: 0 }),
    'GET /api/v1/admin/audit-events': page({ id: 1, actorId: 1, action: 'X', entityType: 'DOCTOR', entityId: 3, metadata: null, createdAt: '2030-01-01T00:00:00Z' }),
    'GET /api/v1/admin/system': {
      status: 'UP', components: { db: 'UP' }, startedAt: '2030-01-01T00:00:00Z', jobs: [{ name: 'X.y', state: 'OK', lastStartedAt: null, error: null }],
      requests: { succeeded: 1, clientErrors: 0, serverErrors: 0, p50Ms: 5, p95Ms: 5, minutes: [minute, { ...minute, start: '2030-01-01T00:01:00Z' }] },
      endpoints: [{ method: 'GET', route: '/x', count: 1, serverErrors: 0, averageMs: 1 }],
      resources: { heapUsedBytes: 1, heapMaxBytes: 2, dbConnectionsActive: 0, dbConnectionsMax: 5 },
      queues: { emailsDue: 0, emailsFailed: 0, messagesDue: 0, messagesFailed: 2, refundsPending: 0, refundsFailed: 0 }, last24h: {},
      business: { bookings: {}, bookingAverageMs: 0, payments: {}, webhooks: {} },
    },
  })
}

/** The automatic part of docs/accessibility.md. jsdom has no layout, so contrast and phone width are not covered here. */
describe('accessibility', () => {
  const pages: [string, Role | null, string][] = [
    ['/', null, 'Book trusted doctors'], ['/doctors', null, 'Find a doctor'], ['/appointment/3', null, 'Dr. Meera Nair'],
    ['/login', null, 'Create Account'], ['/doctor/register', null, 'Join MediQ as a doctor'], ['/about', null, 'About us'],
    ['/contact', null, 'Contact us'], ['/nowhere', null, 'Page not found'],
    ['/my-appointments', 'PATIENT', 'My appointments'], ['/my-appointments/7', 'PATIENT', 'Appointment #7'],
    ['/my-profile', 'PATIENT', 'My profile'], ['/notifications', 'PATIENT', 'Notifications'],
    ['/doctor/appointments', 'DOCTOR', 'My appointments'], ['/doctor/schedule', 'DOCTOR', 'Schedule'], ['/doctor/profile', 'DOCTOR', 'My profile'],
    ['/admin', 'ADMIN', 'Dashboard'], ['/admin/doctors', 'ADMIN', 'Doctors'], ['/admin/appointments', 'ADMIN', 'All appointments'],
    ['/admin/users', 'ADMIN', 'Users'], ['/admin/settings', 'ADMIN', 'Settings'], ['/admin/audit', 'ADMIN', 'Audit log'], ['/admin/system', 'ADMIN', 'System'],
  ]
  it.each(pages)('%s has a title, one main heading and no detectable problem', async (path, role, title) => {
    backend(role ? me(role) : undefined)
    openApp(path, { signedIn: role !== null })
    await waitFor(() => expect(document.title).toBe(`${title} | MediQ`))
    await waitFor(() => expect(screen.queryByText(/^Loading/)).not.toBeInTheDocument())
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1)
    const { violations } = await axe.run(document.body, { rules: { 'color-contrast': { enabled: false } } })
    expect(violations.map(v => `${v.id}: ${v.nodes.map(n => n.html).join(' ')}`)).toEqual([])
  })

  it('opens and closes the account menu by keyboard, and moves focus to the new page', async () => {
    backend(me('PATIENT'))
    openApp('/about', { signedIn: true })
    const menu = await screen.findByRole('button', { name: /account menu/ })
    menu.focus()
    await userEvent.keyboard('{Enter}')
    expect(menu).toHaveAttribute('aria-expanded', 'true')
    await userEvent.keyboard('{Escape}')
    expect(menu).toHaveAttribute('aria-expanded', 'false')
    expect(menu).toHaveFocus()
    await userEvent.keyboard('{Enter}')
    await userEvent.click(screen.getByRole('link', { name: 'My Appointments' }))
    await waitFor(() => expect(screen.getByRole('heading', { level: 1, name: 'My appointments' })).toHaveFocus())
  })

  it('keeps focus on the page when the button that was pressed disappears', async () => {
    backend(me('PATIENT'))
    openApp('/my-appointments', { signedIn: true })
    await userEvent.click(await screen.findByRole('button', { name: 'Cancel appointment' }))
    await userEvent.click(screen.getByRole('button', { name: 'Yes, cancel it' }))
    await waitFor(() => expect(screen.getByRole('main')).toHaveFocus())
  })

  it('ties the server\'s error to its field and moves there', async () => {
    fakeBackend({ 'POST /api/v1/auth/register': new Problem(400, 'VALIDATION_FAILED', 'Invalid', { errors: { password: 'must be 8-72 characters' } }) })
    openApp('/login')
    await userEvent.type(screen.getByLabelText('Full Name'), 'Asha')
    await userEvent.type(screen.getByLabelText('Email'), 'asha@test.com')
    await userEvent.type(screen.getByLabelText('Password'), 'x'.repeat(80))
    await userEvent.click(screen.getByRole('button', { name: 'Create account' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Please correct the marked fields.')
    const password = screen.getByLabelText('Password')
    expect(password).toBeInvalid()
    expect(password).toHaveAccessibleDescription(/Must be 8-72 characters/)
    expect(password).toHaveFocus()
  })
})

describe('a doctor awaiting approval', () => {
  const pending = me('DOCTOR', { doctorApprovalStatus: 'PENDING' })

  it('sees why the schedule is closed, and gets in once approved', async () => {
    let user = pending
    const calls = fakeBackend({
      'GET /api/v1/me': () => user, 'GET /api/v1/doctor/schedule-exceptions': [],
      'GET /api/v1/doctor/schedule': { timezone: 'UTC', rules: [], appointmentsOutsideHours: 0 },
    })
    openApp('/doctor/schedule', { signedIn: true })
    expect(await screen.findByText('waiting for approval')).toBeInTheDocument()
    expect(calls.sent('GET', '/api/v1/doctor/schedule')).toHaveLength(0)
    user = me('DOCTOR')
    await userEvent.click(screen.getByRole('button', { name: 'Check again' }))
    expect(await screen.findByRole('button', { name: 'Save schedule' })).toBeInTheDocument()
  })

  it('can read the profile but not change it', async () => {
    backend(pending)
    openApp('/doctor/profile', { signedIn: true })
    expect(await screen.findByText('About her')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Edit' })).not.toBeInTheDocument()
    expect(screen.queryByRole('checkbox')).not.toBeInTheDocument()
  })
})
