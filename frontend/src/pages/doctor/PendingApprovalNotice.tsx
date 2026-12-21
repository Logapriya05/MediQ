import { useAuth } from '../../auth'

export default function PendingApprovalNotice() {
  const { user } = useAuth()
  if (!user || user.doctorApprovalStatus === 'APPROVED') return null
  return (
    <div className='border border-amber-200 bg-amber-50 text-amber-800 rounded p-3 mb-4 text-sm'>
      Your profile is <b>{user.doctorApprovalStatus?.toLowerCase()}</b>. Patients can see and book you only after an admin approves it.
      You can already set up your weekly schedule.
    </div>
  )
}
