import { toast } from 'react-toastify'
import { api, errorMessage } from '../../api'
import { useApi } from '../../useApi'
import type { Appointment, Page } from '../../types'
import { fmtDateTime, fmtMoney } from '../../format'
import StatusBadge from '../../components/StatusBadge'
import { Empty, ErrorBox, Loading } from '../../components/States'

export default function AdminAppointments() {
  const list = useApi(() => api.get<Page<Appointment>>('/api/v1/admin/appointments?size=100'), [])
  const cancel = async (a: Appointment) => {
    if (!window.confirm(`Cancel appointment #${a.id}?`)) return
    try { await api.post(`/api/v1/appointments/${a.id}/cancel`, { reason: 'Cancelled by admin' }); list.reload() }
    catch (e) { toast.error(errorMessage(e)) }
  }
  const retryRefund = async (a: Appointment) => {
    try { await api.post(`/api/v1/admin/appointments/${a.id}/retry-refund`); toast.success('Refund queued again'); list.reload() }
    catch (e) { toast.error(errorMessage(e)) }
  }
  return (
    <div>
      <h1 className='text-xl font-medium mb-4'>All appointments</h1>
      {list.loading && !list.data && <Loading />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data?.content.length === 0 && <Empty>No appointments yet.</Empty>}
      {list.data && list.data.content.length > 0 && (
        <div className='card overflow-x-auto text-sm'>
          <table className='w-full'>
            <thead className='bg-zinc-50 text-left text-zinc-600'>
              <tr><th className='p-3'>#</th><th className='p-3'>Patient</th><th className='p-3'>Doctor</th><th className='p-3'>Date & time</th><th className='p-3'>Fee</th><th className='p-3'>Status</th><th className='p-3'></th></tr>
            </thead>
            <tbody>
              {list.data.content.map(a => (
                <tr key={a.id} className='border-t'>
                  <td className='p-3'>{a.id}</td><td className='p-3'>{a.patientName}</td><td className='p-3'>{a.doctorName}</td>
                  <td className='p-3'>{fmtDateTime(a.startAt, a.doctorTimezone)}</td><td className='p-3'>{fmtMoney(a.fee, a.currency)}</td>
                  <td className='p-3 space-x-1'><StatusBadge status={a.status} />{a.paymentStatus && <StatusBadge status={a.paymentStatus} prefix='pay' />}</td>
                  <td className='p-3'>{(a.status === 'CONFIRMED' || a.status === 'PENDING_PAYMENT') && <button className='text-red-600 underline' onClick={() => cancel(a)}>Cancel</button>}
                    {a.paymentStatus === 'REFUND_FAILED' && <button className='text-primary underline' onClick={() => retryRefund(a)}>Retry refund</button>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
