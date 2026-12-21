import { useSyncExternalStore } from 'react'
import { slowness } from '../api'

/** Explains the wait while a sleeping demo backend starts. */
export default function WakingBanner() {
  const slow = useSyncExternalStore(slowness.subscribe, slowness.isSlow)
  if (!slow) return null
  return (
    <p role='status' className='my-4 rounded border border-primary-border bg-primary-light px-4 py-3 text-sm text-zinc-700'>
      Waking up the demo server. It sleeps when nobody is using it, so the first load can take a few minutes.
    </p>
  )
}
