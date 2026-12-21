import { api } from '../api'
import { useApi } from '../useApi'
import type { NotificationDto } from '../types'
import { Empty, ErrorBox, Loading } from '../components/States'

export default function Notifications() {
  const { data, error, loading, reload } = useApi(() => api.get<NotificationDto[]>('/api/v1/notifications'), [])
  const markRead = async (id: number) => { await api.post(`/api/v1/notifications/${id}/read`); reload() }
  if (loading && !data) return <Loading />
  if (error) return <ErrorBox message={error} onRetry={reload} />
  return (
    <div className='max-w-2xl'>
      <h1 className='text-xl font-medium mb-4'>Notifications</h1>
      {data?.length === 0 && <Empty>No notifications yet.</Empty>}
      <ul className='space-y-2'>
        {data?.map(n => (
          <li key={n.id} className={`card p-3 flex justify-between gap-4 text-sm ${n.read ? 'text-zinc-500' : 'border-primary-border bg-primary-light'}`}>
            <span>{n.message}<br /><span className='text-xs text-zinc-400'>{new Date(n.createdAt).toLocaleString()}</span></span>
            {!n.read && <button className='text-primary text-xs underline' onClick={() => markRead(n.id)}>Mark read</button>}
          </li>
        ))}
      </ul>
    </div>
  )
}
