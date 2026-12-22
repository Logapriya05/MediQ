import { useState } from 'react'

export interface Series { name: string; color: string; values: number[] }

const HEIGHT = 140
const time = new Intl.DateTimeFormat('en-IN', { hour: 'numeric', minute: '2-digit' })

/** A round number at or above the largest value, so the axis label is easy to read. */
function niceMax(value: number) {
  const step = 10 ** Math.floor(Math.log10(Math.max(value, 1)))
  return [1, 2, 2.5, 4, 5, 10].map(m => m * step).find(m => m >= value) ?? value
}

/** One stacked column per minute. Hover, tap or use the arrow keys to read a minute. */
export default function MinuteChart({ title, unit = '', times, series }: {
  title: string; unit?: string; times: string[]; series: Series[]
}) {
  const [active, setActive] = useState<number | null>(null)
  const totals = times.map((_, i) => series.reduce((sum, s) => sum + s.values[i], 0))
  const max = niceMax(Math.max(...totals))
  const last = times.length - 1
  const move = (by: number) => setActive(i => Math.min(last, Math.max(0, (i ?? last + (by < 0 ? 1 : 0)) + by)))

  return (
    <figure className='card p-5'>
      <figcaption className='flex flex-wrap items-center justify-between gap-x-4 gap-y-1 mb-3'>
        <span className='font-medium text-zinc-800'>{title}</span>
        {series.length > 1 && (
          <span className='flex flex-wrap gap-3 text-xs text-zinc-600'>
            {series.map(s => (
              <span key={s.name} className='flex items-center gap-1.5'>
                <span className='w-2.5 h-2.5 rounded-sm' style={{ background: s.color }} />{s.name}
              </span>
            ))}
          </span>
        )}
      </figcaption>
      <div className='flex gap-2'>
        <div className='flex flex-col justify-between items-end text-xs text-zinc-500 tabular-nums' style={{ height: HEIGHT }}>
          <span className='-mt-2'>{max.toLocaleString('en-IN')}{unit}</span><span className='-mb-2'>0</span>
        </div>
        <div className='relative flex-1 min-w-0'>
          <div className='flex items-stretch border-t border-b border-t-zinc-100 border-b-zinc-300 focus:outline-none focus-visible:ring-2 focus-visible:ring-primary'
            style={{ height: HEIGHT }} tabIndex={0} role='group' aria-label={`${title}. Use the left and right arrow keys to read each minute.`}
            onPointerLeave={() => setActive(null)} onBlur={() => setActive(null)}
            onKeyDown={e => {
              if (e.key === 'ArrowLeft') { e.preventDefault(); move(-1) }
              if (e.key === 'ArrowRight') { e.preventDefault(); move(1) }
            }}>
            {times.map((t, i) => (
              <div key={t} className={`flex-1 min-w-0 flex flex-col-reverse gap-px px-px ${active === i ? 'bg-zinc-100' : ''}`}
                onPointerEnter={() => setActive(i)} onPointerDown={() => setActive(i)}>
                {series.map(s => s.values[i] > 0 && (
                  <div key={s.name} className='last:rounded-t-sm shrink-0' style={{ background: s.color, height: `max(2px, ${(s.values[i] / max) * 100}%)` }} />
                ))}
              </div>
            ))}
          </div>
          {active !== null && (
            <div role='status' className='absolute top-1 z-10 pointer-events-none bg-white border border-zinc-200 rounded shadow px-3 py-2 text-xs whitespace-nowrap'
              style={active < times.length / 2 ? { left: `${((active + 1) / times.length) * 100}%` } : { right: `${(1 - active / times.length) * 100}%` }}>
              <p className='text-zinc-500 mb-1'>{time.format(new Date(times[active]))}</p>
              {series.map(s => (
                <p key={s.name} className='flex items-center gap-1.5'>
                  <span className='w-3 h-0.5' style={{ background: s.color }} />
                  <strong className='text-zinc-800'>{s.values[active].toLocaleString('en-IN')}{unit}</strong>
                  <span className='text-zinc-500'>{s.name}</span>
                </p>
              ))}
            </div>
          )}
          <div className='flex justify-between text-xs text-zinc-500 mt-1'>
            {[0, Math.floor(last / 2), last].map(i => <span key={i}>{time.format(new Date(times[i]))}</span>)}
          </div>
        </div>
      </div>
    </figure>
  )
}
