import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { tokenStore } from '../api'
import { fakeBackend, me, openApp, page, Problem } from '../test/helpers'

const dashboard = { patients: 42, approvedDoctors: 1, pendingDoctors: 0, confirmedAppointments: 0, pendingPaymentAppointments: 0, completedAppointments: 0 }

describe('sign-in and page access', () => {
  it('sends a visitor from a private page to the login, and back to it afterwards', async () => {
    fakeBackend({
      'POST /api/v1/auth/login': { accessToken: 'new-token', user: me('PATIENT') },
      'GET /api/v1/appointments': page(),
    })
    openApp('/my-appointments')
    await userEvent.click(await screen.findByText('Login here'))
    await userEvent.type(screen.getByLabelText('Email'), 'asha@test.com')
    await userEvent.type(screen.getByLabelText('Password'), 'Password1!')
    await userEvent.click(screen.getByRole('button', { name: 'Login' }))
    expect(await screen.findByText(/No appointments yet/)).toBeInTheDocument()
    expect(tokenStore.get()).toBe('new-token')
  })

  it('shows why a login was refused', async () => {
    fakeBackend({ 'POST /api/v1/auth/login': new Problem(403, 'ACCOUNT_DISABLED', 'This account is disabled') })
    openApp('/login')
    await userEvent.click(screen.getByText('Login here'))
    await userEvent.type(screen.getByLabelText('Email'), 'asha@test.com')
    await userEvent.type(screen.getByLabelText('Password'), 'Password1!')
    await userEvent.click(screen.getByRole('button', { name: 'Login' }))
    expect(await screen.findByText('This account is disabled')).toBeInTheDocument()
    expect(tokenStore.get()).toBeNull()
  })

  it('keeps patients out of the admin area', async () => {
    const backend = fakeBackend({ 'GET /api/v1/me': me('PATIENT'), 'GET /api/v1/specialties': [], 'GET /api/v1/doctors': page() })
    openApp('/admin', { signedIn: true })
    expect(await screen.findByText('Find by Speciality')).toBeInTheDocument()
    expect(backend.sent('GET', '/api/v1/admin/dashboard')).toHaveLength(0)
  })

  it('opens the admin area for an admin', async () => {
    fakeBackend({ 'GET /api/v1/me': me('ADMIN'), 'GET /api/v1/admin/dashboard': dashboard })
    openApp('/admin', { signedIn: true })
    expect(await screen.findByText('42')).toBeInTheDocument()
  })

  it('forgets a token the server no longer accepts', async () => {
    fakeBackend({ 'GET /api/v1/me': new Problem(401, 'UNAUTHORIZED') })
    openApp('/my-appointments', { signedIn: true })
    expect(await screen.findByText('Create Account')).toBeInTheDocument()
    await waitFor(() => expect(tokenStore.get()).toBeNull())
  })
})
