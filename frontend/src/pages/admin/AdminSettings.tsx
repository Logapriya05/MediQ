import { useEffect, useState, type FormEvent } from 'react'
import { toast } from 'react-toastify'
import { api } from '../../api'
import { toastError } from '../../notify'
import { useApi } from '../../useApi'
import type { BookingPolicy, Specialty } from '../../types'
import { ErrorBox, Loading } from '../../components/States'
import PageTitle from '../../components/PageTitle'

const RULES: { key: keyof BookingPolicy; label: string; hint: string; min: number; max: number }[] = [
  { key: 'paymentHoldMinutes', label: 'Minutes to pay', hint: 'An unpaid slot is released after this time.', min: 5, max: 120 },
  { key: 'cancellationCutoffHours', label: 'Notice for changes (hours)', hint: 'Patients can cancel or reschedule until this long before the start.', min: 0, max: 168 },
  { key: 'maxReschedules', label: 'Reschedules per appointment', hint: '0 switches rescheduling off.', min: 0, max: 10 },
]

export default function AdminSettings() {
  return (
    <div className='space-y-10'>
      <PageTitle title='Settings' className='text-xl font-medium' />
      <BookingRules />
      <Specialties />
    </div>
  )
}

function BookingRules() {
  const policy = useApi(() => api.get<BookingPolicy>('/api/v1/booking-policy'), [])
  const [form, setForm] = useState<Record<keyof BookingPolicy, string> | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (policy.data) {
      const { paymentHoldMinutes, cancellationCutoffHours, maxReschedules } = policy.data
      setForm({ paymentHoldMinutes: String(paymentHoldMinutes), cancellationCutoffHours: String(cancellationCutoffHours), maxReschedules: String(maxReschedules) })
    }
  }, [policy.data])

  const save = async (e: FormEvent) => {
    e.preventDefault()
    if (!form) return
    setBusy(true)
    try {
      policy.setData(await api.put<BookingPolicy>('/api/v1/admin/booking-policy', {
        paymentHoldMinutes: Number(form.paymentHoldMinutes), cancellationCutoffHours: Number(form.cancellationCutoffHours), maxReschedules: Number(form.maxReschedules),
      }))
      toast.success('Booking rules saved')
    } catch (err) { toastError(err) } finally { setBusy(false) }
  }

  return (
    <section>
      <h2 className='text-lg font-medium'>Booking rules</h2>
      <p className='text-sm text-zinc-500 mb-3'>Changes apply at once. Slots that are already on hold keep their payment deadline.</p>
      {policy.error && <ErrorBox message={policy.error} onRetry={policy.reload} />}
      {!form ? policy.loading && <Loading /> : (
        <form onSubmit={save} className='card p-5 text-sm'>
          <div className='grid md:grid-cols-3 gap-5'>
            {RULES.map(r => (
              <div key={r.key}>
                <label className='font-medium text-zinc-700'>{r.label}
                  <input className='input font-normal' type='number' required step={1} min={r.min} max={r.max} aria-describedby={`${r.key}-hint`}
                         value={form[r.key]} onChange={e => setForm({ ...form, [r.key]: e.target.value })} />
                </label>
                <p id={`${r.key}-hint`} className='text-xs text-zinc-500 mt-1'>{r.hint} {r.min} to {r.max}.</p>
              </div>
            ))}
          </div>
          <button className='btn-primary mt-5' disabled={busy}>{busy ? 'Saving…' : 'Save rules'}</button>
        </form>
      )}
    </section>
  )
}

function Specialties() {
  const list = useApi(() => api.get<Specialty[]>('/api/v1/specialties'), [])
  const [name, setName] = useState('')
  const [editing, setEditing] = useState<Specialty | null>(null)
  const [busy, setBusy] = useState(false)

  const run = async (work: () => Promise<unknown>, done: string) => {
    setBusy(true)
    try { await work(); toast.success(done); await list.reload(); return true }
    catch (e) { toastError(e); return false } finally { setBusy(false) }
  }
  const add = async (e: FormEvent) => {
    e.preventDefault()
    if (await run(() => api.post('/api/v1/admin/specialties', { name }), 'Speciality added')) setName('')
  }
  const rename = async (e: FormEvent) => {
    e.preventDefault()
    if (editing && await run(() => api.put(`/api/v1/admin/specialties/${editing.id}`, { name: editing.name }), 'Speciality renamed')) setEditing(null)
  }
  const remove = (s: Specialty) => {
    if (window.confirm(`Delete the speciality "${s.name}"?`)) run(() => api.del(`/api/v1/admin/specialties/${s.id}`), 'Speciality deleted')
  }

  return (
    <section>
      <h2 className='text-lg font-medium'>Specialities</h2>
      <p className='text-sm text-zinc-500 mb-3'>A new name shows on doctors' profiles at once. A speciality can only be deleted while no doctor uses it.</p>
      {list.loading && !list.data && <Loading />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data && (
        <ul className='card divide-y text-sm'>
          {list.data.map(s => (
            <li key={s.id} className='p-3'>
              {editing?.id === s.id ? (
                <form onSubmit={rename} className='flex flex-wrap items-center gap-3'>
                  <input autoFocus className='input !w-auto flex-1 min-w-40' aria-label={`New name for ${s.name}`} required maxLength={80} value={editing.name} onChange={e => setEditing({ ...editing, name: e.target.value })} />
                  <button className='text-primary underline' disabled={busy}>Save</button>
                  <button type='button' className='text-zinc-600 underline' onClick={() => setEditing(null)}>Cancel</button>
                </form>
              ) : (
                <div className='flex items-center gap-4'>
                  <span className='flex-1'>{s.name}</span>
                  <button className='text-primary underline' aria-label={`Rename ${s.name}`} onClick={() => setEditing(s)}>Rename</button>
                  <button className='text-red-700 underline' aria-label={`Delete ${s.name}`} disabled={busy} onClick={() => remove(s)}>Delete</button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      <form onSubmit={add} className='flex flex-wrap gap-3 mt-3 text-sm'>
        <input className='input !w-auto min-w-60' aria-label='New speciality' placeholder='New speciality, e.g. Cardiologist' required maxLength={80} value={name} onChange={e => setName(e.target.value)} />
        <button className='btn-outline' disabled={busy}>Add</button>
      </form>
    </section>
  )
}
