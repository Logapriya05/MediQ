import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { toast } from 'react-toastify'
import { api, errorMessage } from '../api'
import { useAuth } from '../auth'
import { useApi } from '../useApi'
import type { Specialty, TokenResponse } from '../types'

export default function RegisterDoctor() {
  const specialties = useApi(() => api.get<Specialty[]>('/api/v1/specialties'), [])
  const { acceptToken } = useAuth()
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)
  const [f, setF] = useState({
    fullName: '', email: '', password: '', specialtyId: '', degree: '', experienceYears: '0',
    about: '', consultationFee: '500', licenseReference: '', addressLine1: '', addressLine2: '',
  })
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => setF({ ...f, [k]: e.target.value })

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    try {
      const t = await api.post<TokenResponse>('/api/v1/auth/register-doctor', {
        ...f, specialtyId: Number(f.specialtyId), experienceYears: Number(f.experienceYears),
        consultationFee: Number(f.consultationFee), timezone: Intl.DateTimeFormat().resolvedOptions().timeZone,
      })
      acceptToken(t)
      toast.success('Registered. An admin will review your profile before patients can see it.')
      navigate('/doctor/schedule')
    } catch (err) { toast.error(errorMessage(err)) } finally { setBusy(false) }
  }

  return (
    <form onSubmit={submit} className='max-w-2xl mx-auto border rounded-xl p-8 shadow text-sm text-zinc-600'>
      <h1 className='text-2xl font-semibold text-zinc-800'>Join MediQ as a doctor</h1>
      <p className='mb-4'>Your profile stays hidden from patients until an admin approves it.</p>
      <div className='grid sm:grid-cols-2 gap-4'>
        <label>Full name<input className='input' required value={f.fullName} onChange={set('fullName')} /></label>
        <label>Email<input className='input' type='email' required value={f.email} onChange={set('email')} /></label>
        <label>Password<input className='input' type='password' minLength={8} required value={f.password} onChange={set('password')} /></label>
        <label>Speciality
          <select className='input' required value={f.specialtyId} onChange={set('specialtyId')}>
            <option value=''>Select…</option>
            {specialties.data?.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
          </select>
        </label>
        <label>Degree<input className='input' required value={f.degree} onChange={set('degree')} placeholder='MBBS, MD' /></label>
        <label>Experience (years)<input className='input' type='number' min={0} max={70} required value={f.experienceYears} onChange={set('experienceYears')} /></label>
        <label>Consultation fee (INR)<input className='input' type='number' min={1} step='0.01' required value={f.consultationFee} onChange={set('consultationFee')} /></label>
        <label>Medical licence reference<input className='input' required value={f.licenseReference} onChange={set('licenseReference')} /></label>
        <label>Address line 1<input className='input' value={f.addressLine1} onChange={set('addressLine1')} /></label>
        <label>Address line 2<input className='input' value={f.addressLine2} onChange={set('addressLine2')} /></label>
      </div>
      <label className='block mt-4'>About<textarea className='input' rows={4} required value={f.about} onChange={set('about')} /></label>
      <button disabled={busy} className='btn-primary mt-6'>{busy ? 'Submitting…' : 'Register'}</button>
    </form>
  )
}
