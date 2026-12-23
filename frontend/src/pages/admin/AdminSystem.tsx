import type { ReactNode } from 'react'
import { api } from '../../api'
import { useApi } from '../../useApi'
import type { JobState, SystemStatus } from '../../types'
import MinuteChart from '../../components/MinuteChart'
import { Empty, ErrorBox, Loading } from '../../components/States'
import PageTitle from '../../components/PageTitle'
import TableBox from '../../components/TableBox'

const COMPONENTS: [string, string][] = [['db', 'Database'], ['backgroundJobs', 'Background jobs'], ['diskSpace', 'Disk space']]
const JOBS: Record<string, string> = {
  'AppointmentExpiryJob.sweep': 'Release unpaid slots',
  'RefundService.processDue': 'Send refunds',
  'PaymentReconciler.checkDue': 'Re-check unconfirmed payments',
  'RetentionJob.apply': 'Delete old personal data',
  'NotificationDeliverer.deliverDue': 'Repeat undelivered in-app messages',
  'EmailSender.sendDue': 'Send emails and reminders',
  'RateLimiter.removeExpired': 'Clean up rate limits',
}
const JOB_STATES: Record<JobState, string> = { OK: 'Running', WAITING: 'Not run yet', FAILED: 'Last run failed', STUCK: 'Stuck' }
const ACTIVITY: [string, string][] = [
  ['USER_REGISTERED', 'Registrations'], ['APPOINTMENT_BOOKED', 'Slots booked'], ['APPOINTMENT_CONFIRMED', 'Confirmed'],
  ['APPOINTMENT_CANCELLED', 'Cancelled'], ['APPOINTMENT_EXPIRED', 'Expired unpaid'], ['PAYMENT_REFUNDED', 'Refunded'],
]
const COLORS = { succeeded: '#009080', client: '#C98500', server: '#D03B3B' } // checked for colour-blind readers and contrast

const sum = (counts: Record<string, number>, ...keys: string[]) => keys.reduce((n, k) => n + (counts[k] ?? 0), 0)
const ms = (v: number | null) => v === null ? '–' : `${v.toLocaleString('en-IN')} ms`
const mb = (bytes: number) => `${Math.round(bytes / 1048576)} MB`

function since(iso: string) {
  const minutes = Math.max(0, Math.floor((Date.now() - new Date(iso).getTime()) / 60000))
  if (minutes < 60) return `${minutes} min`
  if (minutes < 1440) return `${Math.floor(minutes / 60)} h ${minutes % 60} min`
  return `${Math.floor(minutes / 1440)} d ${Math.floor((minutes % 1440) / 60)} h`
}

/** Icon and words, so the state never depends on colour alone. */
function State({ ok, idle = false, children }: { ok: boolean; idle?: boolean; children: ReactNode }) {
  const [icon, style] = idle ? ['–', 'bg-zinc-100 text-zinc-600'] : ok ? ['✓', 'bg-primary-soft text-primary-dark'] : ['!', 'bg-red-100 text-red-700']
  return <span className={`inline-flex items-center gap-1.5 rounded-full px-2.5 py-0.5 text-xs font-medium whitespace-nowrap ${style}`}><span aria-hidden>{icon}</span>{children}</span>
}

function Tile({ label, value, hint, bad = false }: { label: string; value: string; hint?: string; bad?: boolean }) {
  return (
    <div className='card p-4 border-primary-border'>
      <p className={`text-2xl font-semibold ${bad ? 'text-red-700' : 'text-primary-dark'}`}>{value}</p>
      <p className='text-zinc-600 text-sm'>{label}</p>
      {hint && <p className='text-zinc-500 text-xs mt-1'>{hint}</p>}
    </div>
  )
}

function Section({ title, note, children }: { title: string; note?: string; children: ReactNode }) {
  return (
    <section className='mt-8'>
      <h2 className='font-medium text-zinc-800'>{title}</h2>
      {note && <p className='text-zinc-500 text-sm'>{note}</p>}
      <div className='mt-3'>{children}</div>
    </section>
  )
}

export default function AdminSystem() {
  // No automatic refresh: an open tab would keep the free demo's server and database awake and use up their monthly hours.
  const { data, error, loading, reload } = useApi(() => api.get<SystemStatus>('/api/v1/admin/system'), [])
  if (loading && !data) return <Loading />
  if (!data) return <ErrorBox message={error ?? ''} onRetry={reload} />

  const { requests, resources, queues, last24h } = data
  const { bookings, payments, webhooks, bookingAverageMs } = data.business
  const refusedWebhooks = sum(webhooks, 'rejected', 'invalid_signature', 'malformed_event', 'error')
  const total = requests.succeeded + requests.clientErrors + requests.serverErrors
  const times = requests.minutes.map(m => m.start)
  const up = data.status === 'UP'

  return (
    <div aria-busy={loading}>
      <div className='flex flex-wrap justify-between items-center gap-3 mb-4'>
        <div>
          <PageTitle title='System' className='text-xl font-medium' />
          <p className='text-zinc-500 text-sm'>Running for {since(data.startedAt)}</p>
        </div>
        <button className='btn-outline' onClick={reload} disabled={loading}>Refresh</button>
      </div>
      {error && <ErrorBox message={error} onRetry={reload} />}

      <div className={`card p-4 flex flex-wrap items-center gap-x-6 gap-y-2 text-sm ${up ? 'border-primary-border bg-primary-light' : 'border-red-200 bg-red-50'}`}>
        <strong className={up ? 'text-primary-dark' : 'text-red-700'}>{up ? 'All systems working' : 'Something needs attention'}</strong>
        {COMPONENTS.map(([key, label]) => (
          <span key={key} className='flex items-center gap-2 text-zinc-700'>{label}
            <State ok={data.components[key] === 'UP'}>{data.components[key] === 'UP' ? 'Up' : 'Down'}</State>
          </span>
        ))}
      </div>

      <Section title='Requests in the last hour' note='Counted in memory, so a restart clears it. Health checks are left out.'>
        <div className='grid grid-cols-2 md:grid-cols-4 gap-4'>
          <Tile label='Requests' value={total.toLocaleString('en-IN')} />
          <Tile label='Server errors' value={requests.serverErrors.toLocaleString('en-IN')} bad={requests.serverErrors > 0}
            hint={total > 0 ? `${((requests.serverErrors / total) * 100).toFixed(1)}% of requests` : undefined} />
          <Tile label='Typical response' value={ms(requests.p50Ms)} hint='Half are faster (p50, estimated)' />
          <Tile label='Slow response' value={ms(requests.p95Ms)} hint='95% are faster (p95, estimated)' />
        </div>
        <div className='grid grid-cols-1 lg:grid-cols-2 gap-4 mt-4'>
          <MinuteChart title='Requests per minute' times={times} series={[
            { name: 'Succeeded', color: COLORS.succeeded, values: requests.minutes.map(m => m.succeeded) },
            { name: 'Refused (4xx)', color: COLORS.client, values: requests.minutes.map(m => m.clientErrors) },
            { name: 'Server errors (5xx)', color: COLORS.server, values: requests.minutes.map(m => m.serverErrors) },
          ]} />
          <MinuteChart title='Slow response (p95) per minute' unit=' ms' times={times} series={[
            { name: 'p95', color: COLORS.succeeded, values: requests.minutes.map(m => m.p95Ms ?? 0) },
          ]} />
        </div>
        <details className='mt-3 text-sm'>
          <summary className='cursor-pointer text-primary'>Show the charts as a table</summary>
          <TableBox label='Requests per minute as a table' className='mt-2'>
              <thead className='bg-zinc-50 text-left text-zinc-600'>
                <tr><th scope='col' className='p-2'>Minute</th><th scope='col' className='p-2'>Succeeded</th><th scope='col' className='p-2'>Refused (4xx)</th><th scope='col' className='p-2'>Server errors (5xx)</th><th scope='col' className='p-2'>p95</th></tr>
              </thead>
              <tbody>
                {requests.minutes.filter(m => m.p95Ms !== null).reverse().map(m => (
                  <tr key={m.start} className='border-t tabular-nums'>
                    <td className='p-2'>{new Date(m.start).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' })}</td>
                    <td className='p-2'>{m.succeeded}</td><td className='p-2'>{m.clientErrors}</td><td className='p-2'>{m.serverErrors}</td><td className='p-2'>{ms(m.p95Ms)}</td>
                  </tr>
                ))}
              </tbody>
            </TableBox>
        </details>
      </Section>

      <Section title='Last 24 hours'>
        {last24h ? (
          <div className='grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4'>
            {ACTIVITY.map(([action, label]) => <Tile key={action} label={label} value={String(last24h[action] ?? 0)} />)}
          </div>
        ) : <Empty>Not available while the database is down.</Empty>}
      </Section>

      <Section title='Bookings and payments' note='Since the last restart.'>
        <div className='grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-6 gap-4'>
          <Tile label='Booking conflicts' value={String(sum(bookings, 'conflict'))} hint={`${sum(bookings, 'booked', 'moved')} succeeded, ${sum(bookings, 'replayed')} repeated`} />
          <Tile label='Average booking time' value={ms(Object.keys(bookings).length ? bookingAverageMs : null)} />
          <Tile label='Payments captured' value={String(sum(payments, 'captured', 'captured_late'))} hint={`${sum(payments, 'captured_late')} too late, refunded`} />
          <Tile label='Payments failed' value={String(sum(payments, 'failed'))} />
          <Tile label='Webhooks received' value={String(sum(webhooks, ...Object.keys(webhooks)))} hint={`${sum(webhooks, 'duplicate')} duplicates`} />
          <Tile label='Webhooks refused' value={String(refusedWebhooks)} bad={refusedWebhooks > 0} hint={`${sum(webhooks, 'invalid_signature')} bad signatures`} />
        </div>
      </Section>

      <div className='grid grid-cols-1 lg:grid-cols-2 gap-x-6'>
        <Section title='Background jobs'>
          <TableBox label='Background jobs'>
              <thead className='sr-only'><tr><th scope='col'>Job</th><th scope='col'>Last started</th><th scope='col'>State</th></tr></thead>
              <tbody>
                {data.jobs.map((j, i) => (
                  <tr key={j.name} className={i ? 'border-t' : ''}>
                    <td className='p-3'>{JOBS[j.name] ?? j.name}{j.error && <span className='block text-xs text-red-700 font-mono'>{j.error}</span>}</td>
                    <td className='p-3 text-zinc-500 whitespace-nowrap'>{j.lastStartedAt ? new Date(j.lastStartedAt).toLocaleTimeString('en-IN') : ''}</td>
                    <td className='p-3 text-right'><State ok={j.state === 'OK'} idle={j.state === 'WAITING'}>{JOB_STATES[j.state]}</State></td>
                  </tr>
                ))}
              </tbody>
            </TableBox>
        </Section>
        <Section title='Queues and resources'>
          <div className='grid grid-cols-2 gap-4'>
            <Tile label='Emails waiting to be sent' value={queues ? String(queues.emailsDue) : '–'} hint={queues ? `${queues.emailsFailed} gave up` : undefined} />
            <Tile label='In-app messages waiting' value={queues ? String(queues.messagesDue) : '–'} hint={queues ? `${queues.messagesFailed} gave up` : undefined} />
            <Tile label='Refunds in progress' value={queues ? String(queues.refundsPending) : '–'} hint={queues ? `${queues.refundsFailed} failed` : undefined} />
            <Tile label='Java heap in use' value={mb(resources.heapUsedBytes)} hint={`of ${mb(resources.heapMaxBytes)}`} />
            <Tile label='Database connections busy' value={String(resources.dbConnectionsActive)} hint={`of ${resources.dbConnectionsMax}`} />
          </div>
        </Section>
      </div>

      <Section title='Busiest endpoints' note='Since the last restart.'>
        {data.endpoints.length === 0 ? <Empty>No requests yet.</Empty> : (
          <TableBox label='Busiest endpoints'>
              <thead className='bg-zinc-50 text-left text-zinc-600'>
                <tr><th scope='col' className='p-3'>Endpoint</th><th scope='col' className='p-3 text-right'>Requests</th><th scope='col' className='p-3 text-right'>Average</th><th scope='col' className='p-3 text-right'>Server errors</th></tr>
              </thead>
              <tbody>
                {data.endpoints.map(e => (
                  <tr key={e.method + e.route} className='border-t tabular-nums'>
                    <td className='p-3 font-mono text-xs'>{e.method} {e.route}</td>
                    <td className='p-3 text-right'>{e.count.toLocaleString('en-IN')}</td>
                    <td className='p-3 text-right'>{ms(e.averageMs)}</td>
                    <td className={`p-3 text-right ${e.serverErrors ? 'text-red-700 font-medium' : ''}`}>{e.serverErrors}</td>
                  </tr>
                ))}
              </tbody>
            </TableBox>
        )}
      </Section>
    </div>
  )
}
