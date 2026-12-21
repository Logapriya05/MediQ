import { useMemo, useState } from 'react'
import { api } from '../api'
import { useApi } from '../useApi'
import type { Availability, Slot } from '../types'
import { fmtTime, localDateKey, todayKey } from '../format'
import { ErrorBox, Loading } from './States'

/**
 * Shows the next 7 days of free slots, computed by the backend.
 * The backend re-checks the chosen slot at booking time, so this list is only a hint.
 */
export default function SlotPicker({ doctorId, timezone, selected, onSelect, refreshKey = 0 }: {
  doctorId: number; timezone: string; selected: Slot | null; onSelect: (s: Slot) => void; refreshKey?: number
}) {
  const from = todayKey(timezone)
  const to = todayKey(timezone, 6)
  const { data, error, loading, reload } = useApi(
    () => api.get<Availability>(`/api/v1/doctors/${doctorId}/availability?from=${from}&to=${to}`),
    [doctorId, from, to, refreshKey])

  const days = useMemo(() => {
    const keys = Array.from({ length: 7 }, (_, i) => todayKey(timezone, i))
    return keys.map(k => ({ key: k, slots: (data?.slots ?? []).filter(s => localDateKey(s.startAt, timezone) === k) }))
  }, [data, timezone])
  const [dayIndex, setDayIndex] = useState(0)

  if (loading && !data) return <Loading label='Loading available slots…' />
  if (error) return <ErrorBox message={error} onRetry={reload} />

  const day = days[dayIndex]
  return (
    <div>
      <div className='flex gap-3 items-center w-full overflow-x-auto mt-4'>
        {days.map((d, i) => {
          const date = new Date(d.key + 'T12:00:00Z')
          return (
            <button key={d.key} onClick={() => setDayIndex(i)}
                    className={`text-center py-6 min-w-16 rounded-full ${dayIndex === i ? 'bg-primary text-white' : 'border border-[#DDDDDD]'} ${d.slots.length === 0 ? 'opacity-50' : ''}`}>
              <p>{date.toLocaleDateString('en-IN', { weekday: 'short', timeZone: 'UTC' }).toUpperCase()}</p>
              <p>{date.getUTCDate()}</p>
            </button>
          )
        })}
      </div>
      <div className='flex items-center gap-3 w-full overflow-x-auto mt-4 pb-2 flex-wrap'>
        {day.slots.length === 0 && <p className='text-zinc-500 text-sm'>No free slots on this day.</p>}
        {day.slots.map(s => (
          <button key={s.startAt} onClick={() => onSelect(s)}
                  className={`text-sm font-light flex-shrink-0 px-5 py-2 rounded-full ${selected?.startAt === s.startAt ? 'bg-primary text-white' : 'text-[#949494] border border-[#B4B4B4]'}`}>
            {fmtTime(s.startAt, timezone).toLowerCase()}
          </button>
        ))}
      </div>
      <p className='text-xs text-zinc-500 mt-2'>Times shown in the doctor's time zone ({timezone}).</p>
    </div>
  )
}
