import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { fakeBackend, me, openApp, page, Problem } from '../test/helpers'
import type { UserAdminView } from '../types'

const user = (more: Partial<UserAdminView>): UserAdminView => ({
  id: 5, fullName: 'Vikram Iyer', email: 'vikram@test', role: 'PATIENT', status: 'ACTIVE', createdAt: '2026-12-01T00:00:00Z',
  disabledAt: null, erasedAt: null, upcomingAppointments: 2, ...more,
})

describe('admin: users', () => {
  it('warns about upcoming appointments, then disables and enables', async () => {
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true)
    fakeBackend({
      'GET /api/v1/me': me('ADMIN'), 'GET /api/v1/admin/users': page(user({})),
      'POST /api/v1/admin/users/5/disable': user({ status: 'DISABLED' }), 'POST /api/v1/admin/users/5/enable': user({}),
    })
    openApp('/admin/users', { signedIn: true })
    await userEvent.click(await screen.findByRole('button', { name: 'Disable' }))
    expect(confirm.mock.calls[0][0]).toContain('2 upcoming appointment(s) stay booked')
    await userEvent.click(await screen.findByRole('button', { name: 'Enable' }))
    expect(await screen.findByRole('button', { name: 'Disable' })).toBeInTheDocument()
  })

  it('has no buttons for admins and erased accounts', async () => {
    fakeBackend({
      'GET /api/v1/me': me('ADMIN'),
      'GET /api/v1/admin/users': page(user({ id: 1, role: 'ADMIN', fullName: 'Boss' }), user({ id: 6, status: 'DISABLED', erasedAt: '2026-12-01T00:00:00Z', fullName: 'Deleted patient' })),
    })
    openApp('/admin/users', { signedIn: true })
    expect(await screen.findByText('Deleted patient')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /able$/ })).not.toBeInTheDocument()
  })

  it('searches by text and role', async () => {
    const backend = fakeBackend({ 'GET /api/v1/me': me('ADMIN'), 'GET /api/v1/admin/users': page(user({})) })
    openApp('/admin/users', { signedIn: true })
    await userEvent.type(await screen.findByRole('searchbox'), 'vik')
    await userEvent.selectOptions(screen.getByRole('combobox', { name: 'Role' }), 'PATIENT')
    await waitFor(() => expect(backend.calls[backend.calls.length - 1].path).toMatch(/role=PATIENT&q=vik/))
  })
})

describe('admin: settings', () => {
  const policy = { paymentHoldMinutes: 15, cancellationCutoffHours: 2, maxReschedules: 2 }

  it('saves the booking rules as numbers', async () => {
    const backend = fakeBackend({
      'GET /api/v1/me': me('ADMIN'), 'GET /api/v1/booking-policy': policy, 'GET /api/v1/specialties': [],
      'PUT /api/v1/admin/booking-policy': (c: { body: unknown }) => c.body,
    })
    openApp('/admin/settings', { signedIn: true })
    const minutes = await screen.findByLabelText('Minutes to pay')
    await userEvent.clear(minutes)
    await userEvent.type(minutes, '30')
    await userEvent.click(screen.getByRole('button', { name: 'Save rules' }))
    expect(await screen.findByText('Booking rules saved')).toBeInTheDocument()
    expect(backend.sent('PUT', '/api/v1/admin/booking-policy')[0].body).toEqual({ ...policy, paymentHoldMinutes: 30 })
  })

  it('adds and renames specialities, and explains why one cannot be deleted', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true)
    const names = [{ id: 1, name: 'Dermatologist' }]
    fakeBackend({
      'GET /api/v1/me': me('ADMIN'), 'GET /api/v1/booking-policy': policy, 'GET /api/v1/specialties': () => names,
      'POST /api/v1/admin/specialties': (c: { body: unknown }) => { names.push({ id: 2, ...(c.body as { name: string }) }); return names[1] },
      'PUT /api/v1/admin/specialties/2': (c: { body: unknown }) => { names[1].name = (c.body as { name: string }).name; return names[1] },
      'DELETE /api/v1/admin/specialties/1': new Problem(409, 'SPECIALTY_IN_USE', 'Doctors are registered under this specialty'),
    })
    openApp('/admin/settings', { signedIn: true })
    await userEvent.type(await screen.findByLabelText('New speciality'), 'Cardiologist')
    await userEvent.click(screen.getByRole('button', { name: 'Add' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Rename Cardiologist' }))
    const field = screen.getByLabelText('New name for Cardiologist')
    await userEvent.clear(field)
    await userEvent.type(field, 'Heart doctor')
    await userEvent.click(within(field.closest('form')!).getByRole('button', { name: 'Save' }))
    expect(await screen.findByText('Heart doctor')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Delete Dermatologist' }))
    expect(await screen.findByText('Doctors are registered under this specialty')).toBeInTheDocument()
    expect(screen.getByText('Dermatologist')).toBeInTheDocument()
  })
})

describe('doctor: schedule', () => {
  it('tells the doctor which bookings new hours and leave leave behind', async () => {
    const leave = { id: 1, startAt: '2030-01-07T14:00:00Z', endAt: '2030-01-07T16:00:00Z', type: 'LEAVE', reason: null, bookedAppointments: 2 }
    fakeBackend({
      'GET /api/v1/me': me('DOCTOR'), 'GET /api/v1/doctor/schedule': { timezone: 'UTC', rules: [], appointmentsOutsideHours: 0 },
      'PUT /api/v1/doctor/schedule': { timezone: 'UTC', rules: [], appointmentsOutsideHours: 1 }, 'GET /api/v1/doctor/schedule-exceptions': [leave],
    })
    openApp('/doctor/schedule', { signedIn: true })
    expect(await screen.findByText(/2 appointments are still booked in this time/)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Save schedule' }))
    expect(await screen.findByText(/1 appointment is still booked outside these hours/)).toBeInTheDocument()
  })

  it('reads leave in the doctor\'s time zone, not the computer\'s', async () => {
    const backend = fakeBackend({
      'GET /api/v1/me': me('DOCTOR'), 'GET /api/v1/doctor/schedule': { timezone: 'America/New_York', rules: [] },
      'GET /api/v1/doctor/schedule-exceptions': [], 'POST /api/v1/doctor/schedule-exceptions': {},
    })
    openApp('/doctor/schedule', { signedIn: true })
    fireEvent.change(await screen.findByLabelText('Start'), { target: { value: '2027-01-04T09:00' } })
    fireEvent.change(screen.getByLabelText('End'), { target: { value: '2027-01-04T17:00' } })
    await userEvent.click(screen.getByRole('button', { name: 'Block time' }))
    await waitFor(() => expect(backend.sent('POST', '/api/v1/doctor/schedule-exceptions')[0].body)
      .toMatchObject({ startAt: '2027-01-04T14:00:00.000Z', endAt: '2027-01-04T22:00:00.000Z' }))
  })
})
