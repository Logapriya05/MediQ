import { Navigate, useLocation } from 'react-router-dom'
import type { ReactNode } from 'react'
import { useAuth } from '../auth'
import type { Role } from '../types'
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
