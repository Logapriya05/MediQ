import { Link } from 'react-router-dom'
import { api } from '../api'
import { useApi } from '../useApi'
import type { Specialty } from '../types'
import { specialtyIcons } from '../assets'

export default function SpecialityMenu() {
  const { data } = useApi(() => api.get<Specialty[]>('/api/v1/specialties'), [])
  return (
    <div id='speciality' className='flex flex-col items-center gap-4 py-16 text-[#262626]'>
      <h1 className='text-3xl font-medium'>Find by Speciality</h1>
      <p className='sm:w-1/3 text-center text-sm'>Simply browse through our list of trusted doctors and schedule your appointment hassle-free.</p>
      <div className='flex sm:justify-center gap-4 pt-5 w-full overflow-scroll'>
        {(data ?? []).map(s => (
          <Link to={`/doctors?specialty=${s.id}`} onClick={() => scrollTo(0, 0)} key={s.id}
                className='flex flex-col items-center text-xs cursor-pointer flex-shrink-0 hover:translate-y-[-10px] transition-all duration-500'>
            {specialtyIcons[s.name] && <img className='w-16 sm:w-24 mb-2' src={specialtyIcons[s.name]} alt='' />}
            <p>{s.name}</p>
          </Link>
        ))}
      </div>
    </div>
  )
}
