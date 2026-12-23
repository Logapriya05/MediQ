import { useEffect, useState } from 'react'
import { toast } from 'react-toastify'
import { api } from '../../api'
import { toastError } from '../../notify'
import { useApi } from '../../useApi'
import type { Page, Role, UserAdminView } from '../../types'
import StatusBadge from '../../components/StatusBadge'
import { Empty, ErrorBox, Loading } from '../../components/States'
import PageTitle from '../../components/PageTitle'
import TableBox from '../../components/TableBox'

export default function AdminUsers() {
  const [role, setRole] = useState<'' | Role>('')
  const [status, setStatus] = useState<'' | UserAdminView['status']>('')
  const [text, setText] = useState('')
  const [search, setSearch] = useState('')
  const [page, setPage] = useState(0)
  const [busyId, setBusyId] = useState<number | null>(null)

  // Search once typing pauses, not on every key.
  useEffect(() => {
    const t = setTimeout(() => { setSearch(text.trim()); setPage(0) }, 300)
    return () => clearTimeout(t)
  }, [text])

  const list = useApi(() => {
    const params = new URLSearchParams({ page: String(page), size: '50' })
    if (role) params.set('role', role)
    if (status) params.set('status', status)
    if (search) params.set('q', search)
    return api.get<Page<UserAdminView>>(`/api/v1/admin/users?${params}`)
  }, [role, status, search, page])

  const change = async (u: UserAdminView, action: 'disable' | 'enable') => {
    if (action === 'disable') {
      const booked = u.upcomingAppointments > 0
        ? `\n\n${u.upcomingAppointments} upcoming appointment(s) stay booked. Cancel them on the Appointments page if they should not take place.` : ''
      const effect = u.role === 'DOCTOR' ? 'They are signed out and patients no longer see them.'
        : 'They are signed out and cannot book. If the account stays disabled for 180 days, its personal data is erased.'
      if (!window.confirm(`Disable ${u.fullName}? ${effect}${booked}`)) return
    }
    setBusyId(u.id)
    try {
      const updated = await api.post<UserAdminView>(`/api/v1/admin/users/${u.id}/${action}`)
      list.setData(d => d && { ...d, content: d.content.map(x => x.id === u.id ? updated : x) })
      toast.success(`${u.fullName} ${action}d`)
    } catch (e) { toastError(e) } finally { setBusyId(null) }
  }

  return (
    <div>
      <div className='flex flex-wrap items-end justify-between gap-3 mb-4'>
        <PageTitle title='Users' className='text-xl font-medium' />
        <div className='flex flex-wrap gap-2 text-sm'>
          <input className='input !w-auto' type='search' aria-label='Search by name or email' placeholder='Name or email' value={text} onChange={e => setText(e.target.value)} />
          <select className='input !w-auto' aria-label='Role' value={role} onChange={e => { setRole(e.target.value as typeof role); setPage(0) }}>
            <option value=''>All roles</option><option value='PATIENT'>Patients</option><option value='DOCTOR'>Doctors</option><option value='ADMIN'>Admins</option>
          </select>
          <select className='input !w-auto' aria-label='Status' value={status} onChange={e => { setStatus(e.target.value as typeof status); setPage(0) }}>
            <option value=''>Active and disabled</option><option value='ACTIVE'>Active</option><option value='DISABLED'>Disabled</option>
          </select>
        </div>
      </div>
      {list.loading && !list.data && <Loading />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data?.content.length === 0 && <Empty>No users match.</Empty>}
      {list.data && list.data.content.length > 0 && (
        <TableBox label='Users'>
            <thead className='bg-zinc-50 text-left text-zinc-600'>
              <tr><th scope='col' className='p-3'>Name</th><th scope='col' className='p-3'>Email</th><th scope='col' className='p-3'>Role</th><th scope='col' className='p-3'>Joined</th><th scope='col' className='p-3 text-right'>Upcoming</th><th scope='col' className='p-3'>Status</th><th scope='col' className='p-3'><span className='sr-only'>Actions</span></th></tr>
            </thead>
            <tbody>
              {list.data.content.map(u => (
                <tr key={u.id} className='border-t'>
                  <td className='p-3' id={`user-${u.id}`}>{u.fullName}</td>
                  <td className='p-3 text-zinc-500'>{u.erasedAt ? '–' : u.email}</td>
                  <td className='p-3'>{u.role.toLowerCase()}</td>
                  <td className='p-3 whitespace-nowrap'>{new Date(u.createdAt).toLocaleDateString('en-IN')}</td>
                  <td className='p-3 text-right tabular-nums'>{u.upcomingAppointments}</td>
                  <td className='p-3'><StatusBadge status={u.erasedAt ? 'ERASED' : u.status} /></td>
                  <td className='p-3 text-right'>
                    {u.role !== 'ADMIN' && !u.erasedAt && (u.status === 'ACTIVE'
                      ? <button aria-describedby={`user-${u.id}`} disabled={busyId === u.id} className='text-red-700 underline' onClick={() => change(u, 'disable')}>Disable</button>
                      : <button aria-describedby={`user-${u.id}`} disabled={busyId === u.id} className='text-primary underline' onClick={() => change(u, 'enable')}>Enable</button>)}
                  </td>
                </tr>
              ))}
            </tbody>
        </TableBox>
      )}
      {list.data && list.data.totalPages > 1 && (
        <nav aria-label='Pages' className='flex items-center justify-center gap-4 mt-4 text-sm'>
          <button className='btn-outline' disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
          <span>Page {page + 1} of {list.data.totalPages}</span>
          <button className='btn-outline' disabled={page + 1 >= list.data.totalPages} onClick={() => setPage(page + 1)}>Next</button>
        </nav>
      )}
    </div>
  )
}
