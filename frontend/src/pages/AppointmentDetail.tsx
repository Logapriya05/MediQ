import type { ReactNode } from 'react'
import { Link, useParams } from 'react-router-dom'
import { api, ApiError } from '../api'
import { useApi } from '../useApi'
import type { Appointment, Payment } from '../types'
import { fmtDateTime, fmtMoney, fmtTime } from '../format'
import StatusBadge from '../components/StatusBadge'
import { ErrorBox, Loading } from '../components/States'
import PageTitle from '../components/PageTitle'

function Row({ label, children }: { label: string; children: ReactNode }) {
  return <div className='sm:flex gap-4 py-2.5 border-b last:border-0'><dt className='w-44 text-zinc-500'>{label}</dt><dd className='text-zinc-800'>{children}</dd></div>
}

/** One appointment with everything the patient may know about it. Actions stay on the list. */
export default function AppointmentDetail() {
  const { id } = useParams()
  const appt = useApi(() => api.get<Appointment>(`/api/v1/appointments/${id}`), [id])
  const payment = useApi(() => api.get<Payment>(`/api/v1/appointments/${id}/payment`)
    .catch((e: unknown) => { if (e instanceof ApiError && e.status === 404) return null; throw e }), [id]) // 404: no payment started yet

  if (appt.loading && !appt.data) return <Loading />
  if (!appt.data) return <ErrorBox message={appt.error ?? 'Appointment not found'} onRetry={appt.reload} />
  const a = appt.data
  const tz = a.doctorTimezone
  const p = payment.data

  return (
    <div className='max-w-2xl mt-8 text-sm'>
      <Link to='/my-appointments' className='text-primary underline'>← My appointments</Link>
      <PageTitle title={`Appointment #${a.id}`} className='text-xl font-medium text-zinc-800 mt-4' />
      <div className='mt-2'><StatusBadge status={a.status} /></div>

      <dl className='card px-4 mt-5'>
        <Row label='Doctor'><Link className='text-primary underline' to={`/appointment/${a.doctorId}`}>{a.doctorName}</Link>, {a.doctorSpecialty}</Row>
        <Row label='Date and time'>{fmtDateTime(a.startAt, tz)} to {fmtTime(a.endAt, tz)} <span className='text-zinc-500'>({tz})</span></Row>
        <Row label='Reason for visit'>{a.reason ?? 'Not given'}</Row>
        <Row label='Booked on'>{fmtDateTime(a.createdAt, tz)}</Row>
        {a.rescheduleCount > 0 && <Row label='Rescheduled'>{a.rescheduleCount} {a.rescheduleCount === 1 ? 'time' : 'times'}</Row>}
        {a.status === 'PENDING_PAYMENT' && a.expiresAt && <Row label='Slot held until'>{fmtDateTime(a.expiresAt, tz)}</Row>}
        {a.cancelledAt && <Row label='Cancelled'>{fmtDateTime(a.cancelledAt, tz)}{a.cancellationReason && `: ${a.cancellationReason}`}</Row>}
      </dl>

      <h2 className='font-medium text-zinc-800 mt-8'>Payment</h2>
      {payment.error && <ErrorBox message={payment.error} onRetry={payment.reload} />}
      <dl className='card px-4 mt-3'>
        <Row label='Fee'>{fmtMoney(a.fee, a.currency)}</Row>
        {p ? <>
          <Row label='Status'><StatusBadge status={p.status} /></Row>
          {p.refundedAt && <Row label='Refunded on'>{fmtDateTime(p.refundedAt, tz)}</Row>}
          {p.providerOrderId && <Row label='Order reference'><span className='font-mono text-xs break-all'>{p.providerOrderId}</span></Row>}
        </> : !payment.loading && !payment.error && <Row label='Status'>Not started</Row>}
      </dl>
    </div>
  )
}
