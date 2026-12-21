import { useCallback, useEffect, useState } from 'react'
import { errorMessage } from './api'

/** Loads data with loading / error state; reload() refetches. */
export function useApi<T>(loader: () => Promise<T>, deps: unknown[]) {
  const [data, setData] = useState<T | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState(true)
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const load = useCallback(loader, deps)
  const reload = useCallback(async () => {
    setLoading(true)
    setError(null)
    try { setData(await load()) } catch (e) { setError(errorMessage(e)) } finally { setLoading(false) }
  }, [load])
  useEffect(() => { reload() }, [reload])
  return { data, error, loading, reload, setData }
}
