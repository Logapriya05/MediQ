import { useEffect, useState } from 'react'
import { toast } from 'react-toastify'
import { api, errorMessage } from '../../api'
import { useApi } from '../../useApi'
import type { DoctorDetail } from '../../types'
import { fmtMoney } from '../../format'
import { ErrorBox, Loading } from '../../components/States'
import PendingApprovalNotice from './PendingApprovalNotice'

export default function DoctorProfile() {
  const profile = useApi(() => api.get<DoctorDetail>('/api/v1/doctor/profile'), [])
  const [edit, setEdit] = useState(false)
  const [form, setForm] = useState<DoctorDetail | null>(null)
  useEffect(() => setForm(profile.data), [profile.data])

  if (profile.loading && !profile.data) return <Loading />
  if (profile.error || !form) return <ErrorBox message={profile.error ?? 'Not found'} onRetry={profile.reload} />
  const p = profile.data!

  const save = async (patch?: Partial<DoctorDetail>) => {
    try {
      const body = patch ?? { about: form.about, consultationFee: Number(form.consultationFee), addressLine1: form.addressLine1 ?? '', addressLine2: form.addressLine2 ?? '' }
      profile.setData(await api.patch<DoctorDetail>('/api/v1/doctor/profile', body))
      setEdit(false); toast.success('Profile updated')
    } catch (e) { toast.error(errorMessage(e)) }
  }

  return (
    <div className='flex flex-col sm:flex-row gap-4'>
      <img className='bg-primary/80 w-full sm:max-w-64 rounded-lg self-start' src={p.imageUrl ?? '/doctors/doc1.png'} alt='' />
      <div className='flex-1 border border-stone-100 rounded-lg p-8 bg-white text-sm text-zinc-600'>
        <PendingApprovalNotice />
        <p className='text-3xl font-medium text-gray-700'>{p.name}</p>
        <p className='mt-1'>{p.degree} - {p.specialty} <span className='py-0.5 px-2 border text-xs rounded-full'>{p.experienceYears} Years</span></p>
        <p className='font-medium text-neutral-800 mt-4'>About</p>
        {edit ? <textarea className='input' rows={5} value={form.about} onChange={e => setForm({ ...form, about: e.target.value })} /> : <p className='mt-1'>{p.about}</p>}
        <p className='mt-4'>Appointment fee: {edit
          ? <input className='input w-32 inline' type='number' min={1} step='0.01' value={form.consultationFee} onChange={e => setForm({ ...form, consultationFee: Number(e.target.value) })} />
          : <b>{fmtMoney(p.consultationFee, p.currency)}</b>}</p>
        <p className='mt-2'>Address:</p>
        {edit
          ? <><input className='input' value={form.addressLine1 ?? ''} onChange={e => setForm({ ...form, addressLine1: e.target.value })} /><input className='input' value={form.addressLine2 ?? ''} onChange={e => setForm({ ...form, addressLine2: e.target.value })} /></>
          : <p>{p.addressLine1}<br />{p.addressLine2}</p>}
        <label className='flex items-center gap-2 mt-4'>
          <input type='checkbox' checked={p.acceptingAppointments} onChange={e => save({ acceptingAppointments: e.target.checked })} />
          Accepting new appointments
        </label>
        {edit
          ? <button onClick={() => save()} className='btn-outline mt-5'>Save</button>
          : <button onClick={() => setEdit(true)} className='btn-outline mt-5'>Edit</button>}
      </div>
    </div>
  )
}
