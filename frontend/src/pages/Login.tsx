import { useState, type FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { toast } from 'react-toastify'
import { useAuth } from '../auth'
import type { Me } from '../types'
import { Field, FormError, useFormErrors } from '../components/Form'
import PageTitle from '../components/PageTitle'

export function homeFor(user: Me) {
  return user.role === 'ADMIN' ? '/admin' : user.role === 'DOCTOR' ? '/doctor/appointments' : '/'
}

export default function Login() {
  const [mode, setMode] = useState<'Sign Up' | 'Login'>('Sign Up')
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const errors = useFormErrors()
  const { login, register } = useAuth()
  const navigate = useNavigate()
  const from = (useLocation().state as { from?: string } | null)?.from

  const switchTo = (next: typeof mode) => { errors.clear(); setMode(next) }

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    errors.clear()
    try {
      const user = mode === 'Sign Up' ? await register(name, email, password) : await login(email, password)
      toast.success(`Welcome, ${user.fullName}`)
      navigate(from && user.role === 'PATIENT' ? from : homeFor(user))
    } catch (err) {
      errors.show(err)
    } finally { setBusy(false) }
  }

  return (
    <form ref={errors.form} onSubmit={submit} className='min-h-[80vh] flex items-center'>
      <div className='flex flex-col gap-3 m-auto items-start p-8 w-full max-w-sm border rounded-xl text-[#5E5E5E] text-sm shadow-lg'>
        <PageTitle title={mode === 'Sign Up' ? 'Create Account' : 'Login'} className='text-2xl font-semibold' />
        <p>Please {mode === 'Sign Up' ? 'sign up' : 'log in'} to book an appointment</p>
        <FormError message={errors.message} />
        {mode === 'Sign Up' &&
          <Field label='Full Name' wrapper='w-full' value={name} onChange={e => setName(e.target.value)} required maxLength={120} autoComplete='name' error={errors.fields.fullName} />}
        <Field label='Email' wrapper='w-full' type='email' value={email} onChange={e => setEmail(e.target.value)} required autoComplete='email' error={errors.fields.email} />
        <Field label='Password' wrapper='w-full' type='password' value={password} onChange={e => setPassword(e.target.value)} required
               minLength={mode === 'Sign Up' ? 8 : 1} autoComplete={mode === 'Sign Up' ? 'new-password' : 'current-password'}
               hint={mode === 'Sign Up' ? 'At least 8 characters' : undefined} error={errors.fields.password} />
        <button disabled={busy} className='bg-primary text-white w-full py-2 my-2 rounded-md text-base hover:bg-primary-dark disabled:opacity-50'>
          {busy ? 'Please wait…' : mode === 'Sign Up' ? 'Create account' : 'Login'}
        </button>
        {mode === 'Sign Up'
          ? <p>Already have an account? <button type='button' onClick={() => switchTo('Login')} className='text-primary underline'>Login here</button></p>
          : <p>Create a new account? <button type='button' onClick={() => switchTo('Sign Up')} className='text-primary underline'>Click here</button></p>}
        <p>Are you a doctor? <Link to='/doctor/register' className='text-primary underline'>Register as a doctor</Link></p>
      </div>
    </form>
  )
}
