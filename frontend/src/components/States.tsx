export function Loading({ label = 'Loading…' }: { label?: string }) {
  return (
    <div className='flex items-center gap-3 text-zinc-500 py-10 justify-center' role='status'>
      <span className='w-5 h-5 border-2 border-zinc-300 border-t-primary rounded-full animate-spin' />
      {label}
    </div>
  )
}

export function ErrorBox({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div className='border border-red-200 bg-red-50 text-red-700 rounded p-4 my-4 flex items-center justify-between gap-4' role='alert'>
      <span>{message}</span>
      {onRetry && <button className='underline text-sm' onClick={onRetry}>Try again</button>}
    </div>
  )
}

export function Empty({ children }: { children: React.ReactNode }) {
  return <div className='text-zinc-500 text-center py-10 border border-dashed rounded-lg'>{children}</div>
}
