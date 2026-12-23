import { useEffect, useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { api } from '../api'
import { useApi } from '../useApi'
import type { DoctorSummary, Page, Specialty } from '../types'
import { todayKey } from '../format'
import DoctorCard from '../components/DoctorCard'
import { Empty, ErrorBox, Loading } from '../components/States'
import PageTitle from '../components/PageTitle'

const PAGE_SIZE = 20

/** The filters live in the address, so a search can be bookmarked and the back button works. */
export default function Doctors() {
  const [params, setParams] = useSearchParams()
  const specialty = params.get('specialty')
  const date = params.get('date') ?? ''
  const name = params.get('name') ?? ''
  const sort = params.get('sort') ?? 'NAME'
  const page = Number(params.get('page') ?? 0)
  const [showFilter, setShowFilter] = useState(false)
  const [typed, setTyped] = useState(name)
  const specialties = useApi(() => api.get<Specialty[]>('/api/v1/specialties'), [])
  const doctors = useApi(() => {
    const query = new URLSearchParams({ size: String(PAGE_SIZE), page: String(page), sort })
    if (specialty) query.set('specialty', specialty)
    if (date) query.set('date', date)
    if (name) query.set('name', name)
    return api.get<Page<DoctorSummary>>(`/api/v1/doctors?${query}`)
  }, [specialty, date, name, sort, page])

  const set = (key: string, value: string, replace = false) => setParams(old => {
    const next = new URLSearchParams(old)
    if (value) next.set(key, value); else next.delete(key)
    if (key !== 'page') next.delete('page')
    return next
  }, { replace })

  // Wait for a pause in typing, so each letter does not become a request.
  useEffect(() => {
    if (typed.trim() === name) return
    const t = setTimeout(() => set('name', typed.trim(), true), 400)
    return () => clearTimeout(t)
  })

  const filtered = Boolean(specialty || date || name)
  const clear = () => { setTyped(''); setParams({}) }

  return (
    <div>
      <PageTitle title='Find a doctor' className='text-gray-600'>Browse our doctors by speciality, name or free date.</PageTitle>
      <div className='flex flex-wrap items-end gap-4 mt-4 text-sm text-gray-600'>
        <label>Doctor's name
          <input className='input' type='search' value={typed} maxLength={120} onChange={e => setTyped(e.target.value)} />
        </label>
        <label>Free on
          <input className='input' type='date' min={todayKey('Asia/Kolkata')} value={date} onChange={e => set('date', e.target.value)} />
        </label>
        <label>Sort by
          <select className='input' value={sort} onChange={e => set('sort', e.target.value)}>
            <option value='NAME'>Name</option><option value='FEE'>Lowest fee</option><option value='EXPERIENCE'>Most experience</option>
          </select>
        </label>
        {filtered && <button className='text-primary underline pb-2' onClick={clear}>Clear filters</button>}
      </div>
      <div className='flex flex-col sm:flex-row items-start gap-5 mt-5'>
        <button aria-expanded={showFilter} onClick={() => setShowFilter(!showFilter)} className={`py-1 px-3 border rounded text-sm transition-all sm:hidden ${showFilter ? 'bg-primary text-white' : ''}`}>Specialities</button>
        <div role='group' aria-label='Speciality' className={`flex-col gap-4 text-sm text-gray-600 w-full sm:w-auto ${showFilter ? 'flex' : 'hidden sm:flex'}`}>
          {specialties.data?.map(s => {
            const on = specialty === String(s.id)
            return (
              <button key={s.id} aria-pressed={on} onClick={() => set('specialty', on ? '' : String(s.id))}
                      className={`w-full sm:w-auto text-left pl-3 py-1.5 pr-16 border border-gray-300 rounded transition-all ${on ? 'bg-primary-soft text-black' : ''}`}>
                {s.name}
              </button>
            )
          })}
        </div>
        <div className='w-full'>
          {doctors.loading && <Loading />}
          {doctors.error && <ErrorBox message={doctors.error} onRetry={doctors.reload} />}
          {doctors.data && doctors.data.content.length === 0 && <Empty>{date ? 'No doctor has a free slot on this day.' : 'No doctors found.'}</Empty>}
          <p role='status' className='sr-only'>{!doctors.loading && doctors.data && `${doctors.data.totalElements} ${doctors.data.totalElements === 1 ? 'doctor' : 'doctors'} found`}</p>
          <div className='grid grid-cols-auto gap-4 gap-y-6'>
            {doctors.data?.content.map(d => <DoctorCard key={d.id} doctor={d} date={date} />)}
          </div>
          {doctors.data && doctors.data.totalPages > 1 && (
            <nav aria-label='Pages' className='flex items-center justify-center gap-4 mt-8 text-sm text-zinc-600'>
              <button className='btn-outline' disabled={page === 0} onClick={() => set('page', page > 1 ? String(page - 1) : '')}>Previous</button>
              <span>Page {page + 1} of {doctors.data.totalPages}</span>
              <button className='btn-outline' disabled={page + 1 >= doctors.data.totalPages} onClick={() => set('page', String(page + 1))}>Next</button>
            </nav>
          )}
        </div>
      </div>
    </div>
  )
}
