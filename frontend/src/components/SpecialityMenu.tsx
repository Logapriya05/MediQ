import { Link } from 'react-router-dom'
import { api } from '../api'
import { useApi } from '../useApi'
import type { Specialty } from '../types'
import { specialtyIcons } from '../assets'

export default function SpecialityMenu() {
  const { data } = useApi(() => api.get<Specialty[]>('/api/v1/specialties'), [])
  return (
    <div id='speciality' className='flex flex-col items-center gap-4 py-16 text-[#262626]'>
      <h2 className='text-3xl font-medium'>Find by Speciality</h2>
      <p className='sm:w-1/3 text-center text-sm'>Simply browse through our list of trusted doctors and schedule your appointment hassle-free.</p>
      <ul className='flex sm:justify-center gap-4 pt-5 pb-1 w-full overflow-x-auto'>
        {(data ?? []).map(s => (
          <li key={s.id} className='flex-shrink-0'><Link to={`/doctors?specialty=${s.id}`}
                className='flex flex-col items-center text-xs cursor-pointer hover:translate-y-[-10px] transition-all duration-500'>
            {specialtyIcons[s.name]
              ? <img className='w-16 sm:w-24 mb-2' src={specialtyIcons[s.name]} alt='' />
              // Specialties added by an admin have no drawing: show their first letter instead.
              : <span aria-hidden className='w-16 h-16 sm:w-24 sm:h-24 mb-2 rounded-full bg-primary-soft text-primary-dark text-3xl flex items-center justify-center'>{s.name[0].toUpperCase()}</span>}
            <span>{s.name}</span>
          </Link></li>
        ))}
      </ul>
    </div>
  )
}
