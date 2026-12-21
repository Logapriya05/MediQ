import { useState } from 'react'
import { useSearchParams } from 'react-router-dom'
import { api } from '../api'
import { useApi } from '../useApi'
import type { DoctorSummary, Page, Specialty } from '../types'
import DoctorCard from '../components/DoctorCard'
import { Empty, ErrorBox, Loading } from '../components/States'

export default function Doctors() {
  const [params, setParams] = useSearchParams()
  const specialty = params.get('specialty')
  const [showFilter, setShowFilter] = useState(false)
  const specialties = useApi(() => api.get<Specialty[]>('/api/v1/specialties'), [])
  const doctors = useApi(() => api.get<Page<DoctorSummary>>(`/api/v1/doctors?size=50${specialty ? `&specialty=${specialty}` : ''}`), [specialty])

  const select = (id: number) => setParams(specialty === String(id) ? {} : { specialty: String(id) })

  return (
    <div>
      <p className='text-gray-600'>Browse through the doctors specialist.</p>
      <div className='flex flex-col sm:flex-row items-start gap-5 mt-5'>
        <button onClick={() => setShowFilter(!showFilter)} className={`py-1 px-3 border rounded text-sm transition-all sm:hidden ${showFilter ? 'bg-primary text-white' : ''}`}>Filters</button>
        <div className={`flex-col gap-4 text-sm text-gray-600 ${showFilter ? 'flex' : 'hidden sm:flex'}`}>
          {specialties.data?.map(s => (
            <p key={s.id} onClick={() => select(s.id)}
               className={`w-[94vw] sm:w-auto pl-3 py-1.5 pr-16 border border-gray-300 rounded transition-all cursor-pointer ${specialty === String(s.id) ? 'bg-primary-soft text-black' : ''}`}>
              {s.name}
            </p>
          ))}
        </div>
        <div className='w-full'>
          {doctors.loading && <Loading />}
          {doctors.error && <ErrorBox message={doctors.error} onRetry={doctors.reload} />}
          {doctors.data && doctors.data.content.length === 0 && <Empty>No doctors found for this speciality yet.</Empty>}
          <div className='grid grid-cols-auto gap-4 gap-y-6'>
            {doctors.data?.content.map(d => <DoctorCard key={d.id} doctor={d} />)}
          </div>
        </div>
      </div>
    </div>
  )
}
