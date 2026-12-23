const styles: Record<string, string> = {
  PENDING_PAYMENT: 'bg-amber-50 text-amber-700 border-amber-200',
  CONFIRMED: 'bg-primary-light text-primary-dark border-primary-border',
  COMPLETED: 'bg-zinc-100 text-zinc-700 border-zinc-200',
  CANCELLED: 'bg-red-50 text-red-700 border-red-200',
  EXPIRED: 'bg-zinc-100 text-zinc-600 border-zinc-200',
  NO_SHOW: 'bg-zinc-100 text-zinc-600 border-zinc-200',
  CAPTURED: 'bg-primary-light text-primary-dark border-primary-border',
  PENDING: 'bg-amber-50 text-amber-700 border-amber-200',
  CREATED: 'bg-amber-50 text-amber-700 border-amber-200',
  FAILED: 'bg-red-50 text-red-700 border-red-200',
  REFUND_PENDING: 'bg-sky-50 text-sky-700 border-sky-200',
  REFUND_FAILED: 'bg-red-50 text-red-700 border-red-200',
  REFUNDED: 'bg-zinc-100 text-zinc-600 border-zinc-200',
  ACTIVE: 'bg-primary-light text-primary-dark border-primary-border',
  DISABLED: 'bg-red-50 text-red-700 border-red-200',
  ERASED: 'bg-zinc-100 text-zinc-600 border-zinc-200',
  APPROVED: 'bg-primary-light text-primary-dark border-primary-border',
  REJECTED: 'bg-red-50 text-red-700 border-red-200',
}

export default function StatusBadge({ status, prefix }: { status: string; prefix?: string }) {
  return (
    <span className={`inline-block text-xs border rounded-full px-2.5 py-0.5 ${styles[status] ?? 'bg-zinc-100 text-zinc-600'}`}>
      {prefix ? `${prefix}: ` : ''}{status.replace(/_/g, ' ').toLowerCase()}
    </span>
  )
}
