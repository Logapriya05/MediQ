import { useState } from 'react'
import { api } from '../../api'
import { toastError } from '../../notify'
import { useApi } from '../../useApi'
import type { Appointment, Page } from '../../types'
import { fmtDateTime, fmtMoney } from '../../format'
import CancelDialog from '../../components/CancelDialog'
import StatusBadge from '../../components/StatusBadge'
import { Empty, ErrorBox, Loading } from '../../components/States'
import PageTitle from '../../components/PageTitle'
import TableBox from '../../components/TableBox'

export default function DoctorAppointments() {
  const from = new Date(Date.now() - 7 * 86400000).toISOString()
  const list = useApi(() => api.get<Page<Appointment>>(`/api/v1/doctor/appointments?from=${from}&size=100`), [])

  const [cancelling, setCancelling] = useState<Appointment | null>(null)
  const replace = (a: Appointment) => list.setData(d => d && { ...d, content: d.content.map(x => x.id === a.id ? a : x) })

  const act = async (a: Appointment, action: 'complete' | 'no-show') => {
    try {
      replace(await api.post<Appointment>(`/api/v1/doctor/appointments/${a.id}/${action}`))
    } catch (e) { toastError(e) }
  }

  return (
    <div className='w-full'>
      <PageTitle title='My appointments' className='mb-3 text-lg font-medium'>Appointments (last 7 days onwards)</PageTitle>
      {list.loading && !list.data && <Loading />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data?.content.length === 0 && <Empty>No appointments yet.</Empty>}
      {list.data && list.data.content.length > 0 && (
        <TableBox label='Appointments'>
            <thead className='bg-zinc-50 text-left text-zinc-600'>
              <tr><th scope='col' className='p-3'>#</th><th scope='col' className='p-3'>Patient</th><th scope='col' className='p-3'>Reason</th><th scope='col' className='p-3'>Date & time</th><th scope='col' className='p-3'>Fee</th><th scope='col' className='p-3'>Status</th><th scope='col' className='p-3'>Actions</th></tr>
            </thead>
            <tbody>
              {list.data.content.map(a => {
                const started = new Date(a.startAt).getTime() <= Date.now()
                return (
                  <tr key={a.id} className='border-t hover:bg-zinc-50'>
                    <td className='p-3'>{a.id}</td>
                    <td className='p-3' id={`patient-${a.id}`}>{a.patientName}</td>
                    <td className='p-3 text-zinc-500 min-w-48 break-words'>{a.reason ?? '—'}</td>
                    <td className='p-3'>{fmtDateTime(a.startAt, a.doctorTimezone)}</td>
                    <td className='p-3'>{fmtMoney(a.fee, a.currency)}</td>
                    <td className='p-3 space-x-1'><StatusBadge status={a.status} />{a.paymentStatus && <StatusBadge status={a.paymentStatus} prefix='pay' />}</td>
                    <td className='p-3 whitespace-nowrap space-x-2'>
                      {a.status === 'CONFIRMED' && started && <>
                        <button aria-describedby={`patient-${a.id}`} className='text-primary underline' onClick={() => act(a, 'complete')}>Completed</button>
                        <button aria-describedby={`patient-${a.id}`} className='text-zinc-600 underline' onClick={() => act(a, 'no-show')}>No-show</button>
                      </>}
                      {(a.status === 'CONFIRMED' || a.status === 'PENDING_PAYMENT') && !started &&
                        <button aria-describedby={`patient-${a.id}`} className='text-red-700 underline' onClick={() => setCancelling(a)}>Cancel</button>}
                    </td>
                  </tr>
                )
              })}
            </tbody>
        </TableBox>
      )}
      {cancelling && <CancelDialog appt={cancelling} by='doctor' onDone={a => { if (a) replace(a); setCancelling(null) }} />}
    </div>
  )
}
