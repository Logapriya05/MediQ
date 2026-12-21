import { useNavigate } from 'react-router-dom'
import type { DoctorSummary } from '../types'

export default function DoctorCard({ doctor }: { doctor: DoctorSummary }) {
  const navigate = useNavigate()
  return (
    <div onClick={() => { navigate(`/appointment/${doctor.id}`); scrollTo(0, 0) }}
         className='border border-primary-border rounded-xl overflow-hidden cursor-pointer hover:translate-y-[-10px] transition-all duration-500'>
      <img className='bg-primary-light w-full' src={doctor.imageUrl ?? '/doctors/doc1.png'} alt={doctor.name} />
      <div className='p-4'>
        <div className={`flex items-center gap-2 text-sm ${doctor.acceptingAppointments ? 'text-primary' : 'text-gray-500'}`}>
          <span className={`w-2 h-2 rounded-full ${doctor.acceptingAppointments ? 'bg-primary' : 'bg-gray-500'}`} />
          <p>{doctor.acceptingAppointments ? 'Available' : 'Not available'}</p>
        </div>
        <p className='text-[#262626] text-lg font-medium'>{doctor.name}</p>
        <p className='text-[#5C5C5C] text-sm'>{doctor.specialty}</p>
      </div>
    </div>
  )
}
