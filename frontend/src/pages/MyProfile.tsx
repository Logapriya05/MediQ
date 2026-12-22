import { useEffect, useState } from 'react'
import { toast } from 'react-toastify'
import { api, errorMessage } from '../api'
import { useAuth } from '../auth'
import { assets } from '../assets'
import type { Me } from '../types'
import { Loading } from '../components/States'

export default function MyProfile() {
  const { user, refresh } = useAuth()
  const [edit, setEdit] = useState(false)
  const [form, setForm] = useState<Me | null>(user)
  useEffect(() => setForm(user), [user])
  if (!form || !user) return <Loading />

  const set = (k: keyof Me) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => setForm({ ...form, [k]: e.target.value || null })

  const save = async () => {
    try {
      await api.patch('/api/v1/me', {
        fullName: form.fullName, phone: form.phone || undefined, gender: form.gender || undefined,
        dateOfBirth: form.dateOfBirth || undefined, addressLine1: form.addressLine1 ?? '', addressLine2: form.addressLine2 ?? '',
      })
      await refresh()
      toast.success('Profile updated')
      setEdit(false)
    } catch (e) { toast.error(errorMessage(e)) }
  }

  return (
    <div className='max-w-lg flex flex-col gap-2 text-sm pt-5'>
      <img className='w-36 rounded' src={assets.profile_pic} alt='' />
      {edit
        ? <input className='bg-gray-50 text-3xl font-medium max-w-60' value={form.fullName} aria-label='Full name' onChange={set('fullName')} />
        : <p className='font-medium text-3xl text-[#262626] mt-4'>{user.fullName}</p>}
      <hr className='bg-[#ADADAD] h-[1px] border-none' />
      <p className='text-gray-600 underline mt-3'>CONTACT INFORMATION</p>
      <div className='grid grid-cols-[1fr_3fr] gap-y-2.5 mt-3 text-[#363636]'>
        <p className='font-medium'>Email id:</p><p className='text-primary'>{user.email}</p>
        <p className='font-medium'>Phone:</p>
        {edit ? <input className='bg-gray-50 max-w-52' value={form.phone ?? ''} aria-label='Phone' onChange={set('phone')} /> : <p className='text-primary'>{user.phone ?? '—'}</p>}
        <p className='font-medium'>Address:</p>
        {edit
          ? <div><input className='bg-gray-50 w-full' value={form.addressLine1 ?? ''} aria-label='Address line 1' onChange={set('addressLine1')} /><input className='bg-gray-50 w-full mt-1' value={form.addressLine2 ?? ''} aria-label='Address line 2' onChange={set('addressLine2')} /></div>
          : <p className='text-gray-500'>{user.addressLine1 ?? '—'}<br />{user.addressLine2}</p>}
      </div>
      <p className='text-[#797979] underline mt-3'>BASIC INFORMATION</p>
      <div className='grid grid-cols-[1fr_3fr] gap-y-2.5 mt-3 text-gray-600'>
        <p className='font-medium'>Gender:</p>
        {edit
          ? <select className='max-w-28 bg-gray-50' value={form.gender ?? 'Not Selected'} aria-label='Gender' onChange={set('gender')}>
              <option>Not Selected</option><option>Male</option><option>Female</option><option>Other</option>
            </select>
          : <p className='text-gray-500'>{user.gender ?? 'Not Selected'}</p>}
        <p className='font-medium'>Birthday:</p>
        {edit ? <input className='max-w-36 bg-gray-50' type='date' value={form.dateOfBirth ?? ''} aria-label='Birthday' onChange={set('dateOfBirth')} /> : <p className='text-gray-500'>{user.dateOfBirth ?? '—'}</p>}
      </div>
      <div className='mt-10'>
        {edit
          ? <button onClick={save} className='btn-outline px-8'>Save information</button>
          : <button onClick={() => setEdit(true)} className='btn-outline px-8'>Edit</button>}
      </div>
    </div>
  )
}
