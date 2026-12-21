import { api } from '../../api'
import { useApi } from '../../useApi'
import type { Dashboard } from '../../types'
import { ErrorBox, Loading } from '../../components/States'

export default function AdminDashboard() {
  const { data, error, loading, reload } = useApi(() => api.get<Dashboard>('/api/v1/admin/dashboard'), [])
  if (loading && !data) return <Loading />
  if (error || !data) return <ErrorBox message={error ?? ''} onRetry={reload} />
  const tiles: [string, number][] = [
    ['Patients', data.patients], ['Approved doctors', data.approvedDoctors], ['Doctors awaiting approval', data.pendingDoctors],
    ['Confirmed appointments', data.confirmedAppointments], ['Awaiting payment', data.pendingPaymentAppointments], ['Completed', data.completedAppointments],
  ]
  return (
    <div>
      <h1 className='text-xl font-medium mb-4'>Dashboard</h1>
      <div className='grid grid-cols-2 md:grid-cols-3 gap-4'>
        {tiles.map(([label, value]) => (
          <div key={label} className='card p-5 border-primary-border'>
            <p className='text-3xl font-semibold text-primary-dark'>{value}</p>
            <p className='text-zinc-500 text-sm'>{label}</p>
          </div>
        ))}
      </div>
    </div>
  )
}
