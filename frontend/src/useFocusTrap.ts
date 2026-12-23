import { useEffect, useRef, type RefObject } from 'react'

/** For dialogs and the phone menu: keyboard focus starts inside, stays inside, Escape closes, and focus returns to where it was. */
export function useFocusTrap(box: RefObject<HTMLElement | null>, onClose: () => void) {
  const close = useRef(onClose)
  close.current = onClose

  useEffect(() => {
    const before = document.activeElement as HTMLElement | null
    box.current?.focus()
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') close.current()
      if (e.key !== 'Tab' || !box.current) return
      const items = [...box.current.querySelectorAll<HTMLElement>('a[href], button:not(:disabled), input, select, textarea')]
      const [first, last] = [items[0], items[items.length - 1]]
      if (e.shiftKey && (document.activeElement === first || document.activeElement === box.current)) { e.preventDefault(); last?.focus() }
      else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first?.focus() }
    }
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('keydown', onKey)
      // The button that opened a dialog can be gone afterwards, for example "Cancel appointment" once it is cancelled.
      const target = before?.isConnected && before !== document.body ? before : document.getElementById('main')
      target?.focus({ preventScroll: true })
    }
  }, [box])
}
