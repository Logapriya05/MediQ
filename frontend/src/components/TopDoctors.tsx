import { useNavigate } from 'react-router-dom'
import { api } from '../api'
import { useApi } from '../useApi'
import type { DoctorSummary, Page } from '../types'
import DoctorCard from './DoctorCard'
import { ErrorBox, Loading } from './States'

export default function TopDoctors() {
  const navigate = useNavigate()
  const { data, error, loading, reload } = useApi(() => api.get<Page<DoctorSummary>>('/api/v1/doctors?size=10'), [])
  return (
    <div className='flex flex-col items-center gap-4 my-16 text-[#262626] md:mx-10'>
      <h1 className='text-3xl font-medium'>Top Doctors to Book</h1>
      <p className='sm:w-1/3 text-center text-sm'>Simply browse through our list of trusted doctors.</p>
      {loading && <Loading />}
      {error && <ErrorBox message={error} onRetry={reload} />}
      <div className='w-full grid grid-cols-auto gap-4 pt-5 gap-y-6 px-3 sm:px-0'>
        {data?.content.map(d => <DoctorCard key={d.id} doctor={d} />)}
      </div>
      <button onClick={() => { navigate('/doctors'); scrollTo(0, 0) }} className='bg-primary-light text-gray-600 px-12 py-3 rounded-full mt-10'>more</button>
    </div>
  )
}
