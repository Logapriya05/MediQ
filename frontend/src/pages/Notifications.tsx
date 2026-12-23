import { api } from '../api'
import { useApi } from '../useApi'
import type { NotificationDto } from '../types'
import { Empty, ErrorBox, Loading } from '../components/States'
import PageTitle from '../components/PageTitle'
import { toastError } from '../notify'

export default function Notifications() {
  const { data, error, loading, reload } = useApi(() => api.get<NotificationDto[]>('/api/v1/notifications'), [])
  const markRead = async (id: number) => {
    try {
      await api.post(`/api/v1/notifications/${id}/read`)
      document.getElementById(`message-${id}`)?.focus() // the pressed button disappears
      reload()
    } catch (e) { toastError(e) }
  }
  if (loading && !data) return <Loading />
  if (error) return <ErrorBox message={error} onRetry={reload} />
  return (
    <div className='max-w-2xl'>
      <PageTitle title='Notifications' className='text-xl font-medium mb-4' />
      {data?.length === 0 && <Empty>No notifications yet.</Empty>}
      <ul className='space-y-2'>
        {data?.map(n => (
          <li key={n.id} id={`message-${n.id}`} tabIndex={-1} className={`card p-3 flex justify-between gap-4 text-sm ${n.read ? 'text-zinc-500' : 'border-primary-border bg-primary-light'}`}>
            <span>{!n.read && <span className='sr-only'>Unread: </span>}<span id={`text-${n.id}`}>{n.message}</span><br /><span className='text-xs text-zinc-600'>{new Date(n.createdAt).toLocaleString()}</span></span>
            {!n.read && <button aria-describedby={`text-${n.id}`} className='text-primary text-xs underline min-h-6' onClick={() => markRead(n.id)}>Mark read</button>}
          </li>
        ))}
      </ul>
    </div>
  )
}
