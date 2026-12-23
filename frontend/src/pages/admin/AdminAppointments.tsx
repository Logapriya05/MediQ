import { toast } from 'react-toastify'
import { api } from '../../api'
import { toastError } from '../../notify'
import { useApi } from '../../useApi'
import type { Appointment, Page } from '../../types'
import { fmtDateTime, fmtMoney } from '../../format'
import StatusBadge from '../../components/StatusBadge'
import { Empty, ErrorBox, Loading } from '../../components/States'
import PageTitle from '../../components/PageTitle'
import TableBox from '../../components/TableBox'

export default function AdminAppointments() {
  const list = useApi(() => api.get<Page<Appointment>>('/api/v1/admin/appointments?size=100'), [])
  const cancel = async (a: Appointment) => {
    if (!window.confirm(`Cancel appointment #${a.id}?`)) return
    try { await api.post(`/api/v1/appointments/${a.id}/cancel`, { reason: 'Cancelled by admin' }); list.reload() }
    catch (e) { toastError(e) }
  }
  const retryRefund = async (a: Appointment) => {
    try { await api.post(`/api/v1/admin/appointments/${a.id}/retry-refund`); toast.success('Refund queued again'); list.reload() }
    catch (e) { toastError(e) }
  }
  return (
    <div>
      <PageTitle title='All appointments' className='text-xl font-medium mb-4' />
      {list.loading && !list.data && <Loading />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data?.content.length === 0 && <Empty>No appointments yet.</Empty>}
      {list.data && list.data.content.length > 0 && (
        <TableBox label='All appointments'>
            <thead className='bg-zinc-50 text-left text-zinc-600'>
              <tr><th scope='col' className='p-3'>#</th><th scope='col' className='p-3'>Patient</th><th scope='col' className='p-3'>Doctor</th><th scope='col' className='p-3'>Date & time</th><th scope='col' className='p-3'>Fee</th><th scope='col' className='p-3'>Status</th><th scope='col' className='p-3'><span className='sr-only'>Actions</span></th></tr>
            </thead>
            <tbody>
              {list.data.content.map(a => (
                <tr key={a.id} className='border-t'>
                  <td className='p-3' id={`appt-${a.id}`}>{a.id}</td><td className='p-3'>{a.patientName}</td><td className='p-3'>{a.doctorName}</td>
                  <td className='p-3'>{fmtDateTime(a.startAt, a.doctorTimezone)}</td><td className='p-3'>{fmtMoney(a.fee, a.currency)}</td>
                  <td className='p-3 space-x-1'><StatusBadge status={a.status} />{a.paymentStatus && <StatusBadge status={a.paymentStatus} prefix='pay' />}</td>
                  <td className='p-3'>{(a.status === 'CONFIRMED' || a.status === 'PENDING_PAYMENT') && <button aria-describedby={`appt-${a.id}`} className='text-red-700 underline' onClick={() => cancel(a)}>Cancel</button>}
                    {a.paymentStatus === 'REFUND_FAILED' && <button aria-describedby={`appt-${a.id}`} className='text-primary underline' onClick={() => retryRefund(a)}>Retry refund</button>}</td>
                </tr>
              ))}
            </tbody>
          </TableBox>
      )}
    </div>
  )
}
