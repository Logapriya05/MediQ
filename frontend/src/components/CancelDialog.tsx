import { useState } from 'react'
import { toast } from 'react-toastify'
import { api } from '../api'
import { toastError } from '../notify'
import type { Appointment, BookingPolicy } from '../types'
import { fmtDateTime } from '../format'
import Modal from './Modal'

/** Explains what cancelling means before it happens. The backend decides whether it is allowed. */
export default function CancelDialog({ appt, policy, by, onDone }: {
  appt: Appointment; policy?: BookingPolicy | null; by: 'patient' | 'doctor'; onDone: (a?: Appointment) => void
}) {
  const [reason, setReason] = useState('')
  const [busy, setBusy] = useState(false)
  const paid = appt.paymentStatus === 'CAPTURED'

  const submit = async () => {
    setBusy(true)
    try {
      const a = await api.post<Appointment>(`/api/v1/appointments/${appt.id}/cancel`, { reason: reason.trim() || `Cancelled by ${by}` })
      toast.success(paid ? `Appointment cancelled. ${by === 'patient' ? 'Your' : 'The patient\'s'} refund is on its way.` : 'Appointment cancelled')
      onDone(a)
    } catch (e) { toastError(e); setBusy(false) }
  }

  return (
    <Modal title='Cancel this appointment?' onClose={() => onDone()}>
      <div className='text-sm text-zinc-600 space-y-2'>
        <p>{by === 'patient' ? appt.doctorName : appt.patientName}, {fmtDateTime(appt.startAt, appt.doctorTimezone)}</p>
        <ul className='list-disc pl-5 space-y-1'>
          <li>The time becomes free for other patients. This cannot be undone.</li>
          <li>{paid ? 'The full fee is refunded to the card or account it was paid from.' : 'Nothing has been paid, so there is nothing to refund.'}</li>
          {by === 'patient' && policy && appt.status === 'CONFIRMED' && policy.cancellationCutoffHours > 0 &&
            <li>Cancelling is possible until {policy.cancellationCutoffHours} hours before the start.</li>}
          {by === 'doctor' && <li>The patient is told about it.</li>}
        </ul>
        <label className='block pt-2'>Reason (optional, both of you can read it)
          <textarea className='input' rows={2} maxLength={300} value={reason} onChange={e => setReason(e.target.value)} />
        </label>
      </div>
      <div className='flex flex-wrap gap-3 mt-5'>
        <button className='btn-danger' disabled={busy} onClick={submit}>{busy ? 'Cancelling…' : 'Yes, cancel it'}</button>
        <button className='btn-outline' disabled={busy} onClick={() => onDone()}>Keep appointment</button>
      </div>
    </Modal>
  )
}
