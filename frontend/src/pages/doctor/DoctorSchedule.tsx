import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { toast } from 'react-toastify'
import { api } from '../../api'
import { toastError } from '../../notify'
import { useApi } from '../../useApi'
import type { ScheduleExceptionDto, ScheduleRule, WeeklySchedule } from '../../types'
import { WEEKDAYS, fmtDateTime, zonedTimeToIso } from '../../format'
import { ErrorBox, Loading } from '../../components/States'
import PageTitle from '../../components/PageTitle'

const stillBooked = (n: number) => `${n} appointment${n === 1 ? ' is' : 's are'} still booked`
const hhmm = (t: string) => t.slice(0, 5)

export default function DoctorSchedule() {
  const schedule = useApi(() => api.get<WeeklySchedule>('/api/v1/doctor/schedule'), [])
  const exceptions = useApi(() => api.get<ScheduleExceptionDto[]>('/api/v1/doctor/schedule-exceptions'), [])
  const [rules, setRules] = useState<ScheduleRule[]>([])
  const [saving, setSaving] = useState(false)
  const [exc, setExc] = useState({ start: '', end: '', type: 'LEAVE', reason: '' })

  useEffect(() => { if (schedule.data) setRules(schedule.data.rules.map(r => ({ ...r, startTime: hhmm(r.startTime), endTime: hhmm(r.endTime) }))) }, [schedule.data])

  if (schedule.loading && !schedule.data) return <Loading />
  if (schedule.error) return <ErrorBox message={schedule.error} onRetry={schedule.reload} />
  const tz = schedule.data!.timezone

  const update = (i: number, patch: Partial<ScheduleRule>) => setRules(rules.map((r, j) => j === i ? { ...r, ...patch } : r))
  const save = async () => {
    setSaving(true)
    try { 
      const saved = await api.put<WeeklySchedule>('/api/v1/doctor/schedule', { rules })
      schedule.setData(saved)
      toast.success('Weekly schedule saved')
    }
    catch (e) { toastError(e) } finally { setSaving(false) }
  }
  const addException = async () => {
    if (!exc.start || !exc.end) { toast.warn('Choose start and end'); return }
    try {
      // Read as the doctor's time zone, like the weekly hours, whatever zone this computer is set to.
      const added = await api.post<ScheduleExceptionDto>('/api/v1/doctor/schedule-exceptions', {
        startAt: zonedTimeToIso(exc.start, tz), endAt: zonedTimeToIso(exc.end, tz), type: exc.type, reason: exc.reason || undefined })
      toast.success('Time blocked')
      if (added.bookedAppointments > 0) toast.warn(`${stillBooked(added.bookedAppointments)} in this time. Cancel or keep them under My appointments.`)
      setExc({ start: '', end: '', type: 'LEAVE', reason: '' }); exceptions.reload()
    } catch (e) { toastError(e) }
  }
  const removeException = async (id: number) => {
    try { await api.del(`/api/v1/doctor/schedule-exceptions/${id}`); exceptions.reload() } catch (e) { toastError(e) }
  }

  return (
    <div className='space-y-10'>
      <PageTitle title='Schedule' />
      <section>
        <h2 className='text-lg font-medium'>Weekly working hours</h2>
        <p className='text-sm text-zinc-500 mb-3'>Times are in your time zone: {tz}. Appointments already booked stay booked.</p>
        {schedule.data!.appointmentsOutsideHours > 0 && (
          <p role='status' className='border border-amber-200 bg-amber-50 text-amber-800 rounded p-3 mb-3 text-sm'>
            {stillBooked(schedule.data!.appointmentsOutsideHours)} outside these hours. Cancel or keep them under <Link className='underline' to='/doctor/appointments'>My appointments</Link>.
          </p>
        )}
        <div className='card divide-y'>
          {rules.length === 0 && <p className='p-4 text-sm text-zinc-500'>No working hours yet. Add a block below.</p>}
          {rules.map((r, i) => (
            <div key={i} role='group' aria-label={`Block ${i + 1}, ${WEEKDAYS[r.weekday]}`} className='p-3 flex flex-wrap gap-3 items-end text-sm'>
              <label>Day<select className='input' value={r.weekday} onChange={e => update(i, { weekday: Number(e.target.value) })}>
                {WEEKDAYS.slice(1).map((d, k) => <option key={d} value={k + 1}>{d}</option>)}</select></label>
              <label>From<input className='input' type='time' value={r.startTime} onChange={e => update(i, { startTime: e.target.value })} /></label>
              <label>To<input className='input' type='time' value={r.endTime} onChange={e => update(i, { endTime: e.target.value })} /></label>
              <label>Slot (min)<input className='input w-24' type='number' min={5} max={240} value={r.slotDurationMinutes} onChange={e => update(i, { slotDurationMinutes: Number(e.target.value) })} /></label>
              <button className='text-red-700 underline pb-2' onClick={() => setRules(rules.filter((_, j) => j !== i))}>Remove</button>
            </div>
          ))}
        </div>
        <div className='flex gap-3 mt-3'>
          <button className='btn-outline' onClick={() => setRules([...rules, { weekday: 1, startTime: '10:00', endTime: '13:00', slotDurationMinutes: 30 }])}>Add block</button>
          <button className='btn-primary' disabled={saving} onClick={save}>{saving ? 'Saving…' : 'Save schedule'}</button>
        </div>
      </section>

      <section>
        <h2 className='text-lg font-medium'>Leave and blocked time</h2>
        <div className='flex flex-wrap gap-3 items-end text-sm mt-3'>
          <label>Start<input className='input' type='datetime-local' value={exc.start} onChange={e => setExc({ ...exc, start: e.target.value })} /></label>
          <label>End<input className='input' type='datetime-local' value={exc.end} onChange={e => setExc({ ...exc, end: e.target.value })} /></label>
          <label>Type<select className='input' value={exc.type} onChange={e => setExc({ ...exc, type: e.target.value })}>
            <option value='LEAVE'>Leave</option><option value='BLOCKED'>Blocked</option><option value='HOLIDAY'>Holiday</option></select></label>
          <label>Reason (optional)<input className='input' maxLength={200} value={exc.reason} onChange={e => setExc({ ...exc, reason: e.target.value })} /></label>
          <button className='btn-primary' onClick={addException}>Block time</button>
        </div>
        <ul className='mt-4 space-y-2 text-sm'>
          {exceptions.data?.length === 0 && <li className='text-zinc-500'>No upcoming leave or blocked time.</li>}
          {exceptions.data?.map(x => (
            <li key={x.id} className='card p-3 flex justify-between gap-4'>
              <span id={`leave-${x.id}`}><b>{x.type}</b> {fmtDateTime(x.startAt, tz)} to {fmtDateTime(x.endAt, tz)} {x.reason && `(${x.reason})`}
                {x.bookedAppointments > 0 && <span className='block text-amber-800'>{stillBooked(x.bookedAppointments)} in this time</span>}</span>
              <button aria-describedby={`leave-${x.id}`} className='text-red-700 underline' onClick={() => removeException(x.id)}>Remove</button>
            </li>
          ))}
        </ul>
      </section>
    </div>
  )
}
