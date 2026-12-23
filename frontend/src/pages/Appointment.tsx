import { useRef, useState } from 'react'
import { useNavigate, useParams, useSearchParams } from 'react-router-dom'
import { toast } from 'react-toastify'
import { api, ApiError } from '../api'
import { toastError } from '../notify'
import { useAuth } from '../auth'
import { useApi } from '../useApi'
import type { Appointment as Appt, DoctorDetail, DoctorSummary, Page, Slot } from '../types'
import { assets } from '../assets'
import { fmtDateTime, fmtMoney } from '../format'
import SlotPicker from '../components/SlotPicker'
import DoctorCard from '../components/DoctorCard'
import { ErrorBox, Loading } from '../components/States'
import PageTitle from '../components/PageTitle'

export default function Appointment() {
  const { doctorId } = useParams()
  const startDate = useSearchParams()[0].get('date') ?? undefined
  const navigate = useNavigate()
  const { user } = useAuth()
  const doctor = useApi(() => api.get<DoctorDetail>(`/api/v1/doctors/${doctorId}`), [doctorId])
  const related = useApi(async () => doctor.data
    ? (await api.get<Page<DoctorSummary>>(`/api/v1/doctors?specialty=${doctor.data.specialtyId}&size=6`)).content.filter(d => d.id !== doctor.data!.id)
    : [], [doctor.data])
  const [slot, setSlot] = useState<Slot | null>(null)
  const [reason, setReason] = useState('')
  const [booking, setBooking] = useState(false)
  const [refreshKey, setRefreshKey] = useState(0)
  // One key per chosen slot: pressing Book again after a lost answer returns the same appointment instead of a conflict.
  const attempt = useRef({ slot: '', key: '' })

  if (doctor.loading) return <Loading />
  if (doctor.error || !doctor.data) return <ErrorBox message={doctor.error ?? 'Doctor not found'} />
  const d = doctor.data

  const book = async () => {
    if (!user) { toast.info('Please log in to book an appointment'); navigate('/login', { state: { from: `/appointment/${d.id}` } }); return }
    if (user.role !== 'PATIENT') { toast.warn('Only patient accounts can book appointments'); return }
    if (!slot) { toast.warn('Please choose a time slot'); return }
    if (attempt.current.slot !== slot.startAt) attempt.current = { slot: slot.startAt, key: crypto.randomUUID() }
    setBooking(true)
    try {
      const a = await api.post<Appt>('/api/v1/appointments', { doctorId: d.id, startAt: slot.startAt, reason: reason || undefined },
        { 'Idempotency-Key': attempt.current.key })
      toast.success(`Slot held for ${fmtDateTime(a.startAt, a.doctorTimezone)}. Complete payment to confirm.`)
      navigate('/my-appointments')
    } catch (e) {
      toastError(e)
      if (e instanceof ApiError && e.code === 'SLOT_UNAVAILABLE') { setSlot(null); setRefreshKey(k => k + 1) }
    } finally { setBooking(false) }
  }

  return (
    <div>
      <div className='flex flex-col sm:flex-row gap-4'>
        <div>
          <img className='bg-primary w-full sm:max-w-72 rounded-lg' src={d.imageUrl ?? '/doctors/doc1.png'} alt='' />
        </div>
        <div className='flex-1 border border-[#ADADAD] rounded-lg p-8 py-7 bg-white mx-2 sm:mx-0 mt-[-80px] sm:mt-0'>
          <PageTitle title={d.name} className='flex items-center gap-2 text-3xl font-medium text-gray-700'>
            {d.name} <img className='w-5' src={assets.verified_icon} alt='Approved' />
          </PageTitle>
          <div className='flex items-center gap-2 mt-1 text-gray-600'>
            <p>{d.degree} - {d.specialty}</p>
            <span className='py-0.5 px-2 border text-xs rounded-full'>{d.experienceYears} Years</span>
          </div>
          <div>
            <h2 className='flex items-center gap-1 text-sm font-medium text-[#262626] mt-3'>About <img className='w-3' src={assets.info_icon} alt='' /></h2>
            <p className='text-sm text-gray-600 max-w-[700px] mt-1'>{d.about}</p>
          </div>
          <p className='text-gray-600 font-medium mt-4'>Appointment fee: <span className='text-gray-800'>{fmtMoney(d.consultationFee, d.currency)}</span></p>
          {d.addressLine1 && <p className='text-sm text-gray-500 mt-1'>{d.addressLine1}{d.addressLine2 ? `, ${d.addressLine2}` : ''}</p>}
        </div>
      </div>

      <div className='sm:ml-72 sm:pl-4 mt-8 font-medium text-[#565656]'>
        <h2>Booking slots</h2>
        {d.acceptingAppointments
          ? <SlotPicker doctorId={d.id} timezone={d.timezone} selected={slot} onSelect={setSlot} refreshKey={refreshKey} startDate={startDate} />
          : <p className='text-sm text-zinc-500 mt-3'>This doctor is not accepting appointments right now.</p>}
        <label className='block mt-6 text-sm font-normal max-w-xl'>
          Reason for visit (optional, visible only to you and the doctor)
          <textarea className='input' rows={2} maxLength={500} value={reason} onChange={e => setReason(e.target.value)} />
        </label>
        <button onClick={book} disabled={booking || !d.acceptingAppointments} className='btn-primary text-sm font-light px-20 py-3 my-6'>
          {booking ? 'Booking…' : 'Book an appointment'}
        </button>
      </div>

      {related.data && related.data.length > 0 && (
        <div className='flex flex-col items-center gap-4 my-16 text-[#262626]'>
          <h2 className='text-3xl font-medium'>Related Doctors</h2>
          <div className='w-full grid grid-cols-auto gap-4 pt-5 gap-y-6 px-3 sm:px-0'>
            {related.data.map(r => <DoctorCard key={r.id} doctor={r} />)}
          </div>
        </div>
      )}
    </div>
  )
}
