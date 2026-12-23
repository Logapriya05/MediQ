import { useState } from 'react'
import { useAuth } from '../auth'

export default function PendingApprovalNotice() {
  const { user, refresh } = useAuth()
  const [busy, setBusy] = useState(false)
  if (!user || user.doctorApprovalStatus === 'APPROVED') return null
  const check = async () => { setBusy(true); await refresh(); setBusy(false) }
  return (
    <div className='border border-amber-200 bg-amber-50 text-amber-800 rounded p-3 mb-4 text-sm'>
      {user.doctorApprovalStatus === 'REJECTED'
        ? <p>An admin has <b>not approved</b> your profile. Patients cannot see or book you, and your schedule and appointments are closed.</p>
        : <>
            <p>Your profile is <b>waiting for approval</b> by an admin. After that you can edit it, set your working hours and receive bookings.</p>
            <button className='underline mt-2 min-h-6' disabled={busy} onClick={check}>{busy ? 'Checking…' : 'Check again'}</button>
          </>}
    </div>
  )
}
