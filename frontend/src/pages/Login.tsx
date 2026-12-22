import { useState, type FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { toast } from 'react-toastify'
import { errorMessage } from '../api'
import { useAuth } from '../auth'
import type { Me } from '../types'

export function homeFor(user: Me) {
  return user.role === 'ADMIN' ? '/admin' : user.role === 'DOCTOR' ? '/doctor/appointments' : '/'
}

export default function Login() {
  const [mode, setMode] = useState<'Sign Up' | 'Login'>('Sign Up')
  const [name, setName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const { login, register } = useAuth()
  const navigate = useNavigate()
  const from = (useLocation().state as { from?: string } | null)?.from

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    try {
      const user = mode === 'Sign Up' ? await register(name, email, password) : await login(email, password)
      toast.success(`Welcome, ${user.fullName}`)
      navigate(from && user.role === 'PATIENT' ? from : homeFor(user))
    } catch (err) {
      toast.error(errorMessage(err))
    } finally { setBusy(false) }
  }

  return (
    <form onSubmit={submit} className='min-h-[80vh] flex items-center'>
      <div className='flex flex-col gap-3 m-auto items-start p-8 min-w-[340px] sm:min-w-96 border rounded-xl text-[#5E5E5E] text-sm shadow-lg'>
        <p className='text-2xl font-semibold'>{mode === 'Sign Up' ? 'Create Account' : 'Login'}</p>
        <p>Please {mode === 'Sign Up' ? 'sign up' : 'log in'} to book an appointment</p>
        {mode === 'Sign Up' && (
          <label className='w-full'>Full Name
            <input className='input' value={name} onChange={e => setName(e.target.value)} required maxLength={120} />
          </label>
        )}
        <label className='w-full'>Email
          <input className='input' type='email' value={email} onChange={e => setEmail(e.target.value)} required autoComplete='email' />
        </label>
        <label className='w-full'>Password
          <input className='input' type='password' value={password} onChange={e => setPassword(e.target.value)} required
                 minLength={mode === 'Sign Up' ? 8 : 1} autoComplete={mode === 'Sign Up' ? 'new-password' : 'current-password'} />
        </label>
        <button disabled={busy} className='bg-primary text-white w-full py-2 my-2 rounded-md text-base hover:bg-primary-dark disabled:opacity-50'>
          {busy ? 'Please wait…' : mode === 'Sign Up' ? 'Create account' : 'Login'}
        </button>
        {mode === 'Sign Up'
          ? <p>Already have an account? <button type='button' onClick={() => setMode('Login')} className='text-primary underline'>Login here</button></p>
          : <p>Create a new account? <button type='button' onClick={() => setMode('Sign Up')} className='text-primary underline'>Click here</button></p>}
        <p>Are you a doctor? <Link to='/doctor/register' className='text-primary underline'>Register as a doctor</Link></p>
      </div>
    </form>
  )
}
