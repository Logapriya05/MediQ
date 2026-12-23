import { useMemo, useState } from 'react'
import { api } from '../api'
import { useApi } from '../useApi'
import type { Availability, Slot } from '../types'
import { fmtTime, localDateKey, plusDays, todayKey } from '../format'
import { ErrorBox, Loading } from './States'

/**
 * Shows 7 days of free slots, computed by the backend, from today or from the date the patient searched for.
 * The backend re-checks the chosen slot at booking time, so this list is only a hint.
 */
export default function SlotPicker({ doctorId, timezone, selected, onSelect, refreshKey = 0, startDate }: {
  doctorId: number; timezone: string; selected: Slot | null; onSelect: (s: Slot) => void; refreshKey?: number; startDate?: string
}) {
  const today = todayKey(timezone)
  const from = startDate && /^\d{4}-\d\d-\d\d$/.test(startDate) && startDate > today ? startDate : today
  const keys = useMemo(() => Array.from({ length: 7 }, (_, i) => plusDays(from, i)), [from])
  const to = keys[6]
  const { data, error, loading, reload } = useApi(
    () => api.get<Availability>(`/api/v1/doctors/${doctorId}/availability?from=${from}&to=${to}`),
    [doctorId, from, to, refreshKey])

  const days = useMemo(() =>
    keys.map(k => ({ key: k, slots: (data?.slots ?? []).filter(s => localDateKey(s.startAt, timezone) === k) })),
  [data, timezone, keys])
  const [dayIndex, setDayIndex] = useState(0)

  if (loading && !data) return <Loading label='Loading available slots…' />
  if (error) return <ErrorBox message={error} onRetry={reload} />

  const day = days[dayIndex]
  return (
    <div>
      <div role='group' aria-label='Day' className='relative flex gap-3 items-center w-full overflow-x-auto mt-4 p-1'>
        {days.map((d, i) => {
          const date = new Date(d.key + 'T12:00:00Z')
          return (
            <button key={d.key} aria-pressed={dayIndex === i} onClick={() => setDayIndex(i)}
                    className={`text-center py-6 min-w-16 rounded-full ${dayIndex === i ? 'bg-primary text-white' : d.slots.length === 0 ? 'border border-dashed border-zinc-300 text-zinc-500' : 'border border-[#85858F]'}`}>
              <p>{date.toLocaleDateString('en-IN', { weekday: 'short', timeZone: 'UTC' }).toUpperCase()}</p>
              <p>{date.getUTCDate()}<span className='sr-only'> {date.toLocaleDateString('en-IN', { month: 'long', timeZone: 'UTC' })}, {d.slots.length === 0 ? 'no free times' : `${d.slots.length} free`}</span></p>
            </button>
          )
        })}
      </div>
      <div role='group' aria-label='Time' className='flex items-center gap-3 w-full mt-4 p-1 flex-wrap'>
        {day.slots.length === 0 && <p role='status' className='text-zinc-500 text-sm'>No free slots on this day.</p>}
        {day.slots.map(s => (
          <button key={s.startAt} aria-pressed={selected?.startAt === s.startAt} onClick={() => onSelect(s)}
                  className={`text-sm font-light flex-shrink-0 px-5 py-2 rounded-full ${selected?.startAt === s.startAt ? 'bg-primary text-white' : 'text-zinc-600 border border-[#85858F]'}`}>
            {fmtTime(s.startAt, timezone).toLowerCase()}
          </button>
        ))}
      </div>
      <p className='text-xs text-zinc-500 mt-2'>Times shown in the doctor's time zone ({timezone}).</p>
    </div>
  )
}
