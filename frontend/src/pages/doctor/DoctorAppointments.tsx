import { toast } from 'react-toastify'
import { api, errorMessage } from '../../api'
import { useApi } from '../../useApi'
import type { Appointment, Page } from '../../types'
import { fmtDateTime, fmtMoney } from '../../format'
import StatusBadge from '../../components/StatusBadge'
import { Empty, ErrorBox, Loading } from '../../components/States'
import PendingApprovalNotice from './PendingApprovalNotice'

export default function DoctorAppointments() {
  const from = new Date(Date.now() - 7 * 86400000).toISOString()
  const list = useApi(() => api.get<Page<Appointment>>(`/api/v1/doctor/appointments?from=${from}&size=100`), [])

  const act = async (a: Appointment, action: 'complete' | 'no-show' | 'cancel') => {
    if (action === 'cancel' && !window.confirm('Cancel this appointment? The patient will be notified.')) return
    try {
      const path = action === 'cancel' ? `/api/v1/appointments/${a.id}/cancel` : `/api/v1/doctor/appointments/${a.id}/${action}`
      const updated = await api.post<Appointment>(path, action === 'cancel' ? { reason: 'Cancelled by doctor' } : {})
      list.setData(d => d && { ...d, content: d.content.map(x => x.id === a.id ? updated : x) })
    } catch (e) { toast.error(errorMessage(e)) }
  }

  return (
    <div className='w-full'>
      <PendingApprovalNotice />
      <p className='mb-3 text-lg font-medium'>Appointments (last 7 days onwards)</p>
      {list.loading && !list.data && <Loading />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data?.content.length === 0 && <Empty>No appointments yet.</Empty>}
      {list.data && list.data.content.length > 0 && (
        <div className='card text-sm overflow-x-auto'>
          <table className='w-full'>
            <thead className='bg-zinc-50 text-left text-zinc-600'>
              <tr><th className='p-3'>#</th><th className='p-3'>Patient</th><th className='p-3'>Reason</th><th className='p-3'>Date & time</th><th className='p-3'>Fee</th><th className='p-3'>Status</th><th className='p-3'>Actions</th></tr>
            </thead>
            <tbody>
              {list.data.content.map(a => {
                const started = new Date(a.startAt).getTime() <= Date.now()
                return (
                  <tr key={a.id} className='border-t hover:bg-zinc-50'>
                    <td className='p-3'>{a.id}</td>
                    <td className='p-3'>{a.patientName}</td>
                    <td className='p-3 text-zinc-500 max-w-48 truncate'>{a.reason ?? '—'}</td>
                    <td className='p-3'>{fmtDateTime(a.startAt, a.doctorTimezone)}</td>
                    <td className='p-3'>{fmtMoney(a.fee, a.currency)}</td>
                    <td className='p-3 space-x-1'><StatusBadge status={a.status} />{a.paymentStatus && <StatusBadge status={a.paymentStatus} prefix='pay' />}</td>
                    <td className='p-3 whitespace-nowrap space-x-2'>
                      {a.status === 'CONFIRMED' && started && <>
                        <button className='text-primary underline' onClick={() => act(a, 'complete')}>Completed</button>
                        <button className='text-zinc-600 underline' onClick={() => act(a, 'no-show')}>No-show</button>
                      </>}
                      {(a.status === 'CONFIRMED' || a.status === 'PENDING_PAYMENT') && !started &&
                        <button className='text-red-600 underline' onClick={() => act(a, 'cancel')}>Cancel</button>}
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
