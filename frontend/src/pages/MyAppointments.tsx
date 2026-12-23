import { useEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { toast } from 'react-toastify'
import { api, ApiError } from '../api'
import { toastError } from '../notify'
import { useApi } from '../useApi'
import { useAuth } from '../auth'
import { openRazorpay } from '../razorpay'
import type { Appointment, BookingPolicy, Page, Payment, Slot } from '../types'
import { fmtDateTime, fmtMoney, fmtTime } from '../format'
import StatusBadge from '../components/StatusBadge'
import Modal from '../components/Modal'
import CancelDialog from '../components/CancelDialog'
import SlotPicker from '../components/SlotPicker'
import { Empty, ErrorBox, Loading } from '../components/States'
import PageTitle from '../components/PageTitle'

const sleep = (ms: number) => new Promise(r => setTimeout(r, ms))

export default function MyAppointments() {
  const { user } = useAuth()
  const list = useApi(() => api.get<Page<Appointment>>('/api/v1/appointments?size=50'), [])
  const policy = useApi(() => api.get<BookingPolicy>('/api/v1/booking-policy'), []).data
  const [paying, setPaying] = useState<{ appt: Appointment; payment: Payment } | null>(null)
  const [rescheduling, setRescheduling] = useState<Appointment | null>(null)
  const [cancelling, setCancelling] = useState<Appointment | null>(null)
  const [busyId, setBusyId] = useState<number | null>(null)

  // A refund is executed in the background shortly after a cancellation, so refresh until it settles.
  const refunding = list.data?.content.some(a => a.paymentStatus === 'REFUND_PENDING') ?? false
  const { reload } = list
  useEffect(() => {
    if (!refunding) return
    const t = setInterval(reload, 10_000)
    return () => clearInterval(t)
  }, [refunding, reload])

  const replace = (a: Appointment) => list.setData(d => d && { ...d, content: d.content.map(x => x.id === a.id ? a : x) })

  const startPayment = async (a: Appointment) => {
    setBusyId(a.id)
    try {
      // Same key for retries of the same appointment => the server returns the same order.
      const payment = await api.post<Payment>(`/api/v1/appointments/${a.id}/payment-order`, {}, { 'Idempotency-Key': `appt-${a.id}` })
      if (payment.provider === 'razorpay') await payWithRazorpay(a, payment)
      else if (payment.checkoutUrl) window.location.assign(payment.checkoutUrl) // comes back with ?checkout=
      else if (payment.provider === 'stripe') await checkPayment(a.id, true) // already paid, or the page has expired
      else setPaying({ appt: a, payment })
    } catch (e) { toastError(e); list.reload() } finally { setBusyId(null) }
  }

  const payWithRazorpay = async (a: Appointment, payment: Payment) => {
    const submitted = await openRazorpay(payment, { description: `${a.doctorName}, ${fmtDateTime(a.startAt, a.doctorTimezone)}`, user })
    await checkPayment(a.id, submitted)
  }

  /** Whatever checkout told the browser is not trusted: the backend asks the payment provider itself. */
  const checkPayment = async (id: number, submitted: boolean) => {
    for (let i = 0; i < (submitted ? 10 : 1); i++) {
      if (i > 0) await sleep(1500)
      let latest: Appointment
      try {
        await api.post(`/api/v1/appointments/${id}/payment/sync`)
        latest = await api.get<Appointment>(`/api/v1/appointments/${id}`)
      } catch (e) {
        // Money may have moved, so a short outage must not end the check. A refusal (4xx) will not change by asking again.
        if (!submitted || (e instanceof ApiError && e.status > 0 && e.status < 500)) throw e
        continue
      }
      replace(latest)
      if (latest.status === 'CONFIRMED') { toast.success('Payment verified. Appointment confirmed!'); return }
      if (latest.status !== 'PENDING_PAYMENT') {
        toast.warn(latest.paymentStatus?.startsWith('REFUND')
          ? 'Your payment arrived after the slot was released. It is refunded in full.'
          : 'This slot is no longer held for you. Please book a new one.')
        return
      }
    }
    toast.info(submitted ? 'This payment is not confirmed yet. Do not pay again: we keep checking, and a payment we cannot use is refunded.' : 'Payment not completed. You can try again while your slot is held.')
  }

  // Back from the provider's own payment page.
  const [params, setParams] = useSearchParams()
  const returnHandled = useRef(false)
  useEffect(() => {
    const id = Number(params.get('appointment'))
    const checkout = params.get('checkout')
    if (!id || !checkout || !list.data || returnHandled.current) return
    returnHandled.current = true
    setParams({}, { replace: true })
    setBusyId(id)
    checkPayment(id, checkout === 'done').catch(e => toastError(e)).finally(() => setBusyId(null))
  })

  if (list.loading && !list.data) return <Loading />
  if (list.error) return <ErrorBox message={list.error} onRetry={list.reload} />

  return (
    <div>
      <PageTitle title='My appointments' className='pb-3 mt-12 font-medium text-zinc-700 border-b' />
      {policy && list.data && list.data.content.length > 0 && (
        <p className='text-xs text-zinc-500 mt-2'>
          Pay within {policy.paymentHoldMinutes} minutes of booking to keep the slot. You can cancel{policy.maxReschedules > 0 && ' or reschedule'} until{' '}
          {policy.cancellationCutoffHours === 0 ? 'the start' : `${policy.cancellationCutoffHours} hours before the start`}.
        </p>
      )}
      {list.data?.content.length === 0 && <div className='mt-6'><Empty>No appointments yet. Find a doctor and book a slot.</Empty></div>}
      <ul>{list.data?.content.map(a => {
        const active = a.status === 'PENDING_PAYMENT' || a.status === 'CONFIRMED'
        return (
          <li key={a.id} className='grid grid-cols-[1fr_2fr] gap-4 sm:flex sm:gap-6 py-2 border-b'>
            <img className='w-32 bg-primary-light rounded' src={a.doctorImageUrl ?? '/doctors/doc1.png'} alt='' />
            <div className='flex-1 text-sm text-[#5E5E5E]'>
              <h2 id={`appt-${a.id}`} className='text-[#262626] text-base font-semibold'>{a.doctorName}<span className='sr-only'>, {fmtDateTime(a.startAt, a.doctorTimezone)}</span></h2>
              <p>{a.doctorSpecialty}</p>
              <p className='mt-1'><span className='text-sm text-[#3C3C3C] font-medium'>Date & Time:</span> {fmtDateTime(a.startAt, a.doctorTimezone)}</p>
              <p><span className='text-[#3C3C3C] font-medium'>Fee:</span> {fmtMoney(a.fee, a.currency)}</p>
              <div className='flex gap-2 mt-2 flex-wrap'>
                <StatusBadge status={a.status} />
                {a.paymentStatus && <StatusBadge status={a.paymentStatus} prefix='payment' />}
              </div>
              {a.status === 'PENDING_PAYMENT' && a.expiresAt &&
                <p className='text-xs text-amber-700 mt-1'>Slot held until {fmtTime(a.expiresAt, a.doctorTimezone)}. Pay before then to confirm.</p>}
              {a.paymentStatus === 'REFUND_PENDING' && <p className='text-xs text-sky-700 mt-1'>Your refund is being processed.</p>}
              {a.paymentStatus === 'REFUND_FAILED' && <p className='text-xs text-red-700 mt-1'>Your refund is delayed. Our team has been asked to look at it.</p>}
              {a.paymentStatus === 'REFUNDED' && <p className='text-xs text-zinc-500 mt-1'>Refunded in full. Banks can take a few working days to show it.</p>}
            </div>
            <div className='col-span-2 flex flex-col gap-2 justify-end text-sm text-center'>
              {a.status === 'PENDING_PAYMENT' &&
                <button aria-describedby={`appt-${a.id}`} disabled={busyId === a.id} onClick={() => startPayment(a)} className='btn-primary sm:min-w-48'>Pay online</button>}
              {active && (!policy || a.rescheduleCount < policy.maxReschedules) &&
                <button aria-describedby={`appt-${a.id}`} disabled={busyId === a.id} onClick={() => setRescheduling(a)} className='btn-outline sm:min-w-48'>Reschedule</button>}
              <Link to={`/my-appointments/${a.id}`} aria-label={`Details of appointment ${a.id}`} className='text-primary underline sm:min-w-48'>Details</Link>
              {active && <button aria-describedby={`appt-${a.id}`} disabled={busyId === a.id} onClick={() => setCancelling(a)} className='btn-danger sm:min-w-48'>Cancel appointment</button>}
            </div>
          </li>
        )
      })}</ul>

      {paying && <FakeCheckout appt={paying.appt} payment={paying.payment}
                               onDone={a => { if (a) replace(a); setPaying(null) }} />}
      {cancelling && <CancelDialog appt={cancelling} policy={policy} by='patient' onDone={a => { if (a) replace(a); setCancelling(null) }} />}
      {rescheduling && <RescheduleDialog appt={rescheduling} policy={policy} onDone={a => { if (a) replace(a); setRescheduling(null) }} />}
    </div>
  )
}

/**
 * Stand-in for the provider's hosted checkout (local development and the live demo).
 * The buttons ask the backend's dev simulator to send a SIGNED webhook; the UI then polls the
 * appointment. The browser itself never marks anything as paid.
 */
function FakeCheckout({ appt, payment, onDone }: { appt: Appointment; payment: Payment; onDone: (a?: Appointment) => void }) {
  const [state, setState] = useState<'idle' | 'waiting'>('idle')

  const simulate = async (success: boolean) => {
    setState('waiting')
    try {
      await api.post(`/api/v1/dev/fake-payments/${appt.id}/simulate`, { success })
      for (let i = 0; i < 10; i++) {
        const a = await api.get<Appointment>(`/api/v1/appointments/${appt.id}`)
        if (a.status === 'CONFIRMED') { toast.success('Payment verified. Appointment confirmed!'); onDone(a); return }
        if (a.paymentStatus === 'FAILED') { toastError('Payment failed. You can try again.'); onDone(a); return }
        await sleep(1000)
      }
      toast.info('Still waiting for the payment provider. Refresh in a moment.')
      onDone()
    } catch (e) { toastError(e); onDone() }
  }

  return (
    <Modal title='Test checkout (fake provider)' onClose={() => onDone()}>
      <div className='text-sm text-zinc-600 space-y-2'>
        <p>Order <span className='font-mono text-xs'>{payment.providerOrderId}</span></p>
        <p className='text-2xl font-semibold text-zinc-800'>{fmtMoney(payment.amount, payment.currency)}</p>
        <p>{appt.doctorName}, {fmtDateTime(appt.startAt, appt.doctorTimezone)}</p>
        <p className='text-xs bg-primary-light border border-primary-border rounded p-2'>
          Demo mode: no real money moves. Your appointment is confirmed only when the backend receives a
          signature-verified webhook from the provider.
        </p>
      </div>
      {state === 'waiting'
        ? <p role='status' className='mt-6 text-sm text-zinc-600'>Waiting for payment confirmation from the provider…</p>
        : <div className='flex gap-3 mt-6'>
            <button className='btn-primary' onClick={() => simulate(true)}>Pay (test success)</button>
            <button className='btn-outline' onClick={() => simulate(false)}>Simulate failure</button>
          </div>}
    </Modal>
  )
}

function RescheduleDialog({ appt, policy, onDone }: { appt: Appointment; policy: BookingPolicy | null; onDone: (a?: Appointment) => void }) {
  const [slot, setSlot] = useState<Slot | null>(null)
  const [busy, setBusy] = useState(false)
  const [refreshKey, setRefreshKey] = useState(0)
  const movesLeft = policy && policy.maxReschedules - appt.rescheduleCount
  const save = async () => {
    if (!slot) return
    setBusy(true)
    try {
      const a = await api.post<Appointment>(`/api/v1/appointments/${appt.id}/reschedule`, { newStartAt: slot.startAt })
      toast.success('Appointment rescheduled')
      onDone(a)
    } catch (e) {
      toastError(e)
      setBusy(false)
      if (e instanceof ApiError && e.code === 'SLOT_UNAVAILABLE') { setSlot(null); setRefreshKey(k => k + 1) }
    }
  }
  return (
    <Modal title={`Reschedule with ${appt.doctorName}`} onClose={() => onDone()}>
      <p className='text-sm text-zinc-600'>Current: {fmtDateTime(appt.startAt, appt.doctorTimezone)}</p>
      {policy && <p className='text-xs text-zinc-500 mt-1'>
        You can still move this appointment {movesLeft === 1 ? 'once' : `${movesLeft} times`}{policy.cancellationCutoffHours > 0 && `, until ${policy.cancellationCutoffHours} hours before the start`}. The fee stays the same.
      </p>}
      <SlotPicker doctorId={appt.doctorId} timezone={appt.doctorTimezone} selected={slot} onSelect={setSlot} refreshKey={refreshKey} />
      <button disabled={!slot || busy} onClick={save} className='btn-primary mt-4'>{busy ? 'Saving…' : 'Confirm new time'}</button>
    </Modal>
  )
}
