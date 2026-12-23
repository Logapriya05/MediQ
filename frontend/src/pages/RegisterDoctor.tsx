import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import { toast } from 'react-toastify'
import { api } from '../api'
import { useAuth } from '../auth'
import { useApi } from '../useApi'
import type { Specialty, TokenResponse } from '../types'
import { Field, FormError, useFormErrors } from '../components/Form'
import PageTitle from '../components/PageTitle'

export default function RegisterDoctor() {
  const specialties = useApi(() => api.get<Specialty[]>('/api/v1/specialties'), [])
  const { acceptToken } = useAuth()
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)
  const errors = useFormErrors()
  const [f, setF] = useState({
    fullName: '', email: '', password: '', specialtyId: '', degree: '', experienceYears: '0',
    about: '', consultationFee: '500', licenseReference: '', addressLine1: '', addressLine2: '',
  })
  const set = (k: keyof typeof f) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => setF({ ...f, [k]: e.target.value })

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setBusy(true)
    errors.clear()
    try {
      const t = await api.post<TokenResponse>('/api/v1/auth/register-doctor', {
        ...f, specialtyId: Number(f.specialtyId), experienceYears: Number(f.experienceYears),
        consultationFee: Number(f.consultationFee), timezone: Intl.DateTimeFormat().resolvedOptions().timeZone,
      })
      acceptToken(t)
      toast.success('Registered. An admin will review your profile before patients can see it.')
      navigate('/doctor/profile')
    } catch (err) { errors.show(err) } finally { setBusy(false) }
  }

  return (
    <form ref={errors.form} onSubmit={submit} className='max-w-2xl mx-auto border rounded-xl p-8 shadow text-sm text-zinc-600'>
      <PageTitle title='Join MediQ as a doctor' className='text-2xl font-semibold text-zinc-800' />
      <p className='mb-4'>An admin checks your profile first. After the approval you set your working hours, and patients can find and book you.</p>
      <FormError message={errors.message} />
      <div className='grid sm:grid-cols-2 gap-4'>
        <Field label='Full name' required maxLength={120} autoComplete='name' value={f.fullName} onChange={set('fullName')} error={errors.fields.fullName} />
        <Field label='Email' type='email' required autoComplete='email' value={f.email} onChange={set('email')} error={errors.fields.email} />
        <Field label='Password' type='password' minLength={8} required autoComplete='new-password' hint='At least 8 characters' value={f.password} onChange={set('password')} error={errors.fields.password} />
        <Field label='Speciality' as='select' required value={f.specialtyId} onChange={set('specialtyId')} error={errors.fields.specialtyId}>
          <option value=''>Select…</option>
          {specialties.data?.map(s => <option key={s.id} value={s.id}>{s.name}</option>)}
        </Field>
        <Field label='Degree' required maxLength={80} hint='For example MBBS, MD' value={f.degree} onChange={set('degree')} error={errors.fields.degree} />
        <Field label='Experience (years)' type='number' min={0} max={70} required value={f.experienceYears} onChange={set('experienceYears')} error={errors.fields.experienceYears} />
        <Field label='Consultation fee (INR)' type='number' min={1} step='0.01' required value={f.consultationFee} onChange={set('consultationFee')} error={errors.fields.consultationFee} />
        <Field label='Medical licence reference' required maxLength={60} value={f.licenseReference} onChange={set('licenseReference')} error={errors.fields.licenseReference} />
        <Field label='Address line 1 (optional)' maxLength={200} autoComplete='address-line1' value={f.addressLine1} onChange={set('addressLine1')} error={errors.fields.addressLine1} />
        <Field label='Address line 2 (optional)' maxLength={200} autoComplete='address-line2' value={f.addressLine2} onChange={set('addressLine2')} error={errors.fields.addressLine2} />
      </div>
      <Field label='About' as='textarea' wrapper='mt-4' rows={4} maxLength={2000} required value={f.about} onChange={set('about')} error={errors.fields.about} />
      <button disabled={busy} className='btn-primary mt-6'>{busy ? 'Submitting…' : 'Register'}</button>
    </form>
  )
}
