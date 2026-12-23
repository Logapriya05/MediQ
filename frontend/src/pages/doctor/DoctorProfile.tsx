import { useEffect, useState, type FormEvent } from 'react'
import { toast } from 'react-toastify'
import { api } from '../../api'
import { toastError } from '../../notify'
import { useApi } from '../../useApi'
import type { DoctorDetail } from '../../types'
import { fmtMoney } from '../../format'
import { ErrorBox, Loading } from '../../components/States'
import PendingApprovalNotice from '../../components/PendingApprovalNotice'
import { Field, FormError, useFormErrors } from '../../components/Form'
import PageTitle from '../../components/PageTitle'
import { useAuth } from '../../auth'

export default function DoctorProfile() {
  const profile = useApi(() => api.get<DoctorDetail>('/api/v1/doctor/profile'), [])
  const approved = useAuth().user?.doctorApprovalStatus === 'APPROVED'
  const [edit, setEdit] = useState(false)
  const errors = useFormErrors()
  const [form, setForm] = useState<DoctorDetail | null>(null)
  useEffect(() => setForm(profile.data), [profile.data])

  if (profile.loading && !profile.data) return <Loading />
  if (profile.error || !form) return <ErrorBox message={profile.error ?? 'Not found'} onRetry={profile.reload} />
  const p = profile.data!

  const patch = async (body: Partial<DoctorDetail>) => {
    profile.setData(await api.patch<DoctorDetail>('/api/v1/doctor/profile', body))
    toast.success('Profile updated')
  }
  const save = async (e: FormEvent) => {
    e.preventDefault()
    errors.clear()
    try {
      await patch({ about: form.about, consultationFee: Number(form.consultationFee), addressLine1: form.addressLine1 ?? '', addressLine2: form.addressLine2 ?? '' })
      setEdit(false)
    } catch (err) { errors.show(err) }
  }
  const accept = async (acceptingAppointments: boolean) => { try { await patch({ acceptingAppointments }) } catch (e) { toastError(e) } }

  return (
    <div className='flex flex-col sm:flex-row gap-4'>
      <img className='bg-primary/80 w-full sm:max-w-64 rounded-lg self-start' src={p.imageUrl ?? '/doctors/doc1.png'} alt='' />
      <div className='flex-1 border border-stone-100 rounded-lg p-8 bg-white text-sm text-zinc-600'>
        <PendingApprovalNotice />
        <PageTitle title='My profile' className='text-3xl font-medium text-gray-700'>{p.name}</PageTitle>
        <p className='mt-1'>{p.degree} - {p.specialty} <span className='py-0.5 px-2 border text-xs rounded-full'>{p.experienceYears} Years</span></p>
        {edit ? (
          <form ref={errors.form} onSubmit={save} className='mt-4 space-y-3'>
            <FormError message={errors.message} />
            <Field label='About' as='textarea' rows={5} required maxLength={2000} value={form.about} onChange={e => setForm({ ...form, about: e.target.value })} error={errors.fields.about} />
            <Field label={`Appointment fee (${p.currency})`} className='max-w-32 block' type='number' min={1} step='0.01' required value={form.consultationFee}
                   onChange={e => setForm({ ...form, consultationFee: Number(e.target.value) })} error={errors.fields.consultationFee} />
            <Field label='Address line 1' maxLength={200} value={form.addressLine1 ?? ''} onChange={e => setForm({ ...form, addressLine1: e.target.value })} error={errors.fields.addressLine1} />
            <Field label='Address line 2' maxLength={200} value={form.addressLine2 ?? ''} onChange={e => setForm({ ...form, addressLine2: e.target.value })} error={errors.fields.addressLine2} />
            <button className='btn-outline'>Save</button>
          </form>
        ) : <>
          <h2 className='font-medium text-neutral-800 mt-4'>About</h2>
          <p className='mt-1'>{p.about}</p>
          <p className='mt-4'>Appointment fee: <b>{fmtMoney(p.consultationFee, p.currency)}</b></p>
          <p className='mt-2'>Address:<br />{p.addressLine1}<br />{p.addressLine2}</p>
          {approved && <button onClick={() => setEdit(true)} className='btn-outline mt-5'>Edit</button>}
        </>}
        {approved && <label className='flex items-center gap-2 mt-5'>
          <input type='checkbox' checked={p.acceptingAppointments} onChange={e => accept(e.target.checked)} />
          Accepting new appointments
        </label>}
      </div>
    </div>
  )
}
