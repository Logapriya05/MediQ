import { useEffect, useRef, type ReactNode } from 'react'

export default function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const box = useRef<HTMLDivElement>(null)
  const close = useRef(onClose)
  close.current = onClose

  // Keyboard users start inside the dialog, stay in it, can leave with Escape, and return to where they were.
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
    return () => { document.removeEventListener('keydown', onKey); before?.focus() }
  }, [])

  return (
    <div className='fixed inset-0 bg-black/40 z-40 flex items-center justify-center p-4' onClick={onClose}>
      <div ref={box} tabIndex={-1} role='dialog' aria-modal='true' aria-label={title}
           className='bg-white rounded-xl p-6 w-full max-w-lg max-h-[90vh] overflow-y-auto shadow-xl outline-none' onClick={e => e.stopPropagation()}>
        <div className='flex items-center justify-between mb-4'>
          <h2 className='text-lg font-semibold text-zinc-800'>{title}</h2>
          <button onClick={onClose} aria-label='Close' className='text-zinc-500 text-xl leading-none'>×</button>
        </div>
        {children}
      </div>
    </div>
  )
}
