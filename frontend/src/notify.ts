import { toast } from 'react-toastify'
import { errorMessage } from './api'

/** An error stays until it is closed, because some people need longer to read it. The id stops copies from piling up. */
export function toastError(error: unknown) {
  const text = typeof error === 'string' ? error : errorMessage(error)
  toast.error(text, { autoClose: false, toastId: text })
}
