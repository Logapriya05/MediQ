import { useEffect, useState, type FormEvent } from 'react'
import { toast } from 'react-toastify'
import { api } from '../api'
import { useAuth } from '../auth'
import { assets } from '../assets'
import type { Me } from '../types'
import { Loading } from '../components/States'
import { Field, FormError, useFormErrors } from '../components/Form'
import PageTitle from '../components/PageTitle'

export default function MyProfile() {
  const { user, refresh } = useAuth()
  const [edit, setEdit] = useState(false)
  const [form, setForm] = useState<Me | null>(user)
  const errors = useFormErrors()
  useEffect(() => setForm(user), [user])
  if (!form || !user) return <Loading />

  const set = (k: keyof Me) => (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement>) => setForm({ ...form, [k]: e.target.value || null })

  const save = async (e: FormEvent) => {
    e.preventDefault()
    errors.clear()
    try {
      await api.patch('/api/v1/me', {
        fullName: form.fullName, phone: form.phone || undefined, gender: form.gender || undefined,
        dateOfBirth: form.dateOfBirth || undefined, addressLine1: form.addressLine1 ?? '', addressLine2: form.addressLine2 ?? '',
      })
      await refresh()
      toast.success('Profile updated')
      setEdit(false)
    } catch (err) { errors.show(err) }
  }

  const heading = 'text-gray-600 underline mt-3'

  if (edit) return (
    <form ref={errors.form} onSubmit={save} className='max-w-lg flex flex-col gap-3 text-sm pt-5 text-[#363636]'>
      <PageTitle title='Edit my profile' className='font-medium text-3xl text-[#262626]' />
      <FormError message={errors.message} />
      <Field label='Full name' required maxLength={120} autoComplete='name' value={form.fullName ?? ''} onChange={set('fullName')} error={errors.fields.fullName} />
      <h2 className={heading}>CONTACT INFORMATION</h2>
      <Field label='Phone' type='tel' autoComplete='tel' value={form.phone ?? ''} onChange={set('phone')} error={errors.fields.phone} />
      <Field label='Address line 1' maxLength={200} autoComplete='address-line1' value={form.addressLine1 ?? ''} onChange={set('addressLine1')} error={errors.fields.addressLine1} />
      <Field label='Address line 2' maxLength={200} autoComplete='address-line2' value={form.addressLine2 ?? ''} onChange={set('addressLine2')} error={errors.fields.addressLine2} />
      <h2 className={heading}>BASIC INFORMATION</h2>
      <Field label='Gender' as='select' value={form.gender ?? 'Not Selected'} onChange={set('gender')} error={errors.fields.gender}>
        <option>Not Selected</option><option>Male</option><option>Female</option><option>Other</option>
      </Field>
      <Field label='Birthday' type='date' autoComplete='bday' value={form.dateOfBirth ?? ''} onChange={set('dateOfBirth')} error={errors.fields.dateOfBirth} />
      <div className='mt-6'><button className='btn-outline px-8'>Save information</button></div>
    </form>
  )

  const facts = 'grid grid-cols-[1fr_3fr] gap-y-2.5 mt-3 text-gray-600'
  return (
    <div className='max-w-lg flex flex-col gap-2 text-sm pt-5'>
      <img className='w-36 rounded' src={assets.profile_pic} alt='' />
      <PageTitle title='My profile' className='font-medium text-3xl text-[#262626] mt-4'>{user.fullName}</PageTitle>
      <hr className='bg-[#ADADAD] h-[1px] border-none' />
      <h2 className={heading}>CONTACT INFORMATION</h2>
      <dl className={facts}>
        <dt className='font-medium'>Email id:</dt><dd className='text-primary break-all'>{user.email}</dd>
        <dt className='font-medium'>Phone:</dt><dd className='text-primary'>{user.phone ?? '—'}</dd>
        <dt className='font-medium'>Address:</dt><dd>{user.addressLine1 ?? '—'}<br />{user.addressLine2}</dd>
      </dl>
      <h2 className={heading}>BASIC INFORMATION</h2>
      <dl className={facts}>
        <dt className='font-medium'>Gender:</dt><dd>{user.gender ?? 'Not Selected'}</dd>
        <dt className='font-medium'>Birthday:</dt><dd>{user.dateOfBirth ?? '—'}</dd>
      </dl>
      <div className='mt-10'><button onClick={() => { errors.clear(); setEdit(true) }} className='btn-outline px-8'>Edit</button></div>
    </div>
  )
}
