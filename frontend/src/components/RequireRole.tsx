import { Navigate, useLocation } from 'react-router-dom'
import type { ReactNode } from 'react'
import { useAuth } from '../auth'
import type { Role } from '../types'
import PageTitle from './PageTitle'
import PendingApprovalNotice from './PendingApprovalNotice'
import { Loading } from './States'

/** UI guard only: the backend enforces the same rules independently. */
export default function RequireRole({ role, children }: { role: Role; children: ReactNode }) {
  const { user, loading } = useAuth()
  const location = useLocation()
  if (loading) return <Loading />
  if (!user) return <Navigate to='/login' state={{ from: location.pathname + location.search }} replace />
  if (user.role !== role) return <Navigate to='/' replace />
  return <>{children}</>
}

/** A doctor's working pages. Before an admin's approval the backend refuses them, so the page explains that instead. */
export function ApprovedDoctor({ title, children }: { title: string; children: ReactNode }) {
  const { user } = useAuth()
  return (
    <RequireRole role='DOCTOR'>
      {user?.doctorApprovalStatus === 'APPROVED' ? children
        : <><PageTitle title={title} className='mb-3 text-lg font-medium' /><PendingApprovalNotice /></>}
    </RequireRole>
  )
}
