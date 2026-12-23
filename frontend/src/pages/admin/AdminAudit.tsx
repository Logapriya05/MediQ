import { api } from '../../api'
import { useApi } from '../../useApi'
import type { AuditEvent, Page } from '../../types'
import { ErrorBox, Loading } from '../../components/States'
import PageTitle from '../../components/PageTitle'
import TableBox from '../../components/TableBox'

export default function AdminAudit() {
  const { data, error, loading, reload } = useApi(() => api.get<Page<AuditEvent>>('/api/v1/admin/audit-events?size=100'), [])
  if (loading && !data) return <Loading />
  if (error) return <ErrorBox message={error} onRetry={reload} />
  return (
    <div>
      <div className='flex justify-between items-center mb-4'>
        <PageTitle title='Audit log' className='text-xl font-medium' />
        <button className='btn-outline' onClick={reload}>Refresh</button>
      </div>
      <TableBox label='Audit log'>
          <thead className='bg-zinc-50 text-left text-zinc-600'>
            <tr><th scope='col' className='p-3'>When</th><th scope='col' className='p-3'>Actor</th><th scope='col' className='p-3'>Action</th><th scope='col' className='p-3'>Entity</th><th scope='col' className='p-3'>Details</th></tr>
          </thead>
          <tbody>
            {data?.content.map(e => (
              <tr key={e.id} className='border-t'>
                <td className='p-3 whitespace-nowrap'>{new Date(e.createdAt).toLocaleString()}</td>
                <td className='p-3'>{e.actorId ?? 'system'}</td>
                <td className='p-3 font-mono text-xs'>{e.action}</td>
                <td className='p-3'>{e.entityType} {e.entityId}</td>
                <td className='p-3 text-zinc-500 font-mono text-xs'>{e.metadata}</td>
              </tr>
            ))}
          </tbody>
        </TableBox>
    </div>
  )
}
