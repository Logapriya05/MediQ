import { ApiError } from './api'
import type { Me, Payment } from './types'

interface RazorpayInstance { open(): void }
type RazorpayConstructor = new (options: Record<string, unknown>) => RazorpayInstance
declare global { interface Window { Razorpay?: RazorpayConstructor } }

const SCRIPT = 'https://checkout.razorpay.com/v1/checkout.js'

function loadScript(): Promise<RazorpayConstructor> {
  if (window.Razorpay) return Promise.resolve(window.Razorpay)
  const failed = () => new ApiError(0, 'CHECKOUT_UNAVAILABLE', 'Could not load Razorpay checkout. Check your connection and try again.')
  return new Promise((resolve, reject) => {
    const s = document.createElement('script')
    s.src = SCRIPT
    s.onload = () => window.Razorpay ? resolve(window.Razorpay) : reject(failed())
    s.onerror = () => { s.remove(); reject(failed()) }
    document.head.appendChild(s)
  })
}

/**
 * Opens Razorpay's hosted checkout. Card and UPI details go straight to Razorpay, never to MediQ.
 * Resolves when checkout closes: true if the patient completed it, false if they closed it.
 * That is only a hint for the UI; the backend decides whether the payment counts.
 */
export async function openRazorpay(payment: Payment, info: { description: string; user: Me | null }): Promise<boolean> {
  const Razorpay = await loadScript()
  return new Promise<boolean>(resolve => {
    new Razorpay({
      key: payment.checkoutKey,
      order_id: payment.providerOrderId,
      amount: Math.round(payment.amount * 100),
      currency: payment.currency,
      name: 'MediQ',
      description: info.description,
      prefill: { name: info.user?.fullName, email: info.user?.email, contact: info.user?.phone ?? undefined },
      theme: { color: '#0B5E55' },
      handler: () => resolve(true),
      modal: { ondismiss: () => resolve(false) },
    }).open()
  })
}
