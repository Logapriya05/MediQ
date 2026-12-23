import { useState } from 'react'
import { toast } from 'react-toastify'
import { api } from '../../api'
import { toastError } from '../../notify'
import { useApi } from '../../useApi'
import type { DoctorAdminView, Page } from '../../types'
import { fmtMoney } from '../../format'
import StatusBadge from '../../components/StatusBadge'
import { Empty, ErrorBox, Loading } from '../../components/States'
import PageTitle from '../../components/PageTitle'

export default function AdminDoctors() {
  const [filter, setFilter] = useState<'' | 'PENDING' | 'APPROVED' | 'REJECTED'>('')
  const list = useApi(() => api.get<Page<DoctorAdminView>>(`/api/v1/admin/doctors?size=100${filter ? `&status=${filter}` : ''}`), [filter])

  const decide = async (d: DoctorAdminView, action: 'approve' | 'reject') => {
    if (action === 'reject' && d.approvalStatus === 'APPROVED'
      && !window.confirm(`Reject ${d.name}? They lose access to their schedule and appointments at once. Booked appointments stay booked: cancel them on the Appointments page if they should not take place.`)) return
    try { await api.post(`/api/v1/admin/doctors/${d.id}/${action}`); toast.success(`${d.name} ${action}d`); list.reload() }
    catch (e) { toastError(e) }
  }

  return (
    <div>
      <div className='flex items-center justify-between mb-4'>
        <PageTitle title='Doctors' className='text-xl font-medium' />
        <select aria-label='Approval status' className='input !w-auto text-sm' value={filter} onChange={e => setFilter(e.target.value as typeof filter)}>
          <option value=''>All</option><option value='PENDING'>Pending approval</option><option value='APPROVED'>Approved</option><option value='REJECTED'>Rejected</option>
        </select>
      </div>
      {list.loading && !list.data && <Loading />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data?.content.length === 0 && <Empty>No doctors in this list.</Empty>}
      <div className='grid grid-cols-auto gap-4'>
        {list.data?.content.map(d => (
          <div key={d.id} className='border border-primary-border rounded-xl overflow-hidden'>
            <img className='bg-primary-light w-full' src={d.imageUrl ?? '/doctors/doc1.png'} alt='' />
            <div className='p-4 text-sm space-y-1'>
              <h2 id={`doctor-${d.id}`} className='text-lg font-medium text-zinc-800'>{d.name}</h2>
              <p className='text-zinc-500'>{d.specialty} · {d.degree} · {d.experienceYears} yrs</p>
              <p className='text-zinc-500'>Licence: {d.licenseReference}</p>
              <p className='text-zinc-500'>{fmtMoney(d.consultationFee, 'INR')}</p>
              <StatusBadge status={d.approvalStatus} />
              <div className='flex gap-3 pt-2'>
                {d.approvalStatus !== 'APPROVED' && <button aria-describedby={`doctor-${d.id}`} className='text-primary underline' onClick={() => decide(d, 'approve')}>Approve</button>}
                {d.approvalStatus !== 'REJECTED' && <button aria-describedby={`doctor-${d.id}`} className='text-red-700 underline' onClick={() => decide(d, 'reject')}>Reject</button>}
              </div>
            </div>
          </div>
        ))}
      </div>
    </div>
  )
}
