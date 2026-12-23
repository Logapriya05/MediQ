import { useRef, type ReactNode } from 'react'
import { useFocusTrap } from '../useFocusTrap'

export default function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const box = useRef<HTMLDivElement>(null)
  useFocusTrap(box, onClose)

  return (
    <div className='fixed inset-0 bg-black/40 z-40 flex items-center justify-center p-4' onClick={onClose}>
      <div ref={box} tabIndex={-1} role='dialog' aria-modal='true' aria-label={title}
           className='bg-white rounded-xl p-6 w-full max-w-lg max-h-[90vh] overflow-y-auto shadow-xl' onClick={e => e.stopPropagation()}>
        <div className='flex items-center justify-between mb-4'>
          <h2 className='text-lg font-semibold text-zinc-800'>{title}</h2>
          <button onClick={onClose} aria-label='Close' className='text-zinc-600 text-xl leading-none w-8 h-8 -m-1'>×</button>
        </div>
        {children}
      </div>
    </div>
  )
}
