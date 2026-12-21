import type { ReactNode } from 'react'

export default function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  return (
    <div className='fixed inset-0 bg-black/40 z-40 flex items-center justify-center p-4' onClick={onClose}>
      <div role='dialog' aria-modal='true' aria-label={title} className='bg-white rounded-xl p-6 w-full max-w-lg max-h-[90vh] overflow-y-auto shadow-xl' onClick={e => e.stopPropagation()}>
        <div className='flex items-center justify-between mb-4'>
          <h2 className='text-lg font-semibold text-zinc-800'>{title}</h2>
          <button onClick={onClose} aria-label='Close' className='text-zinc-500 text-xl leading-none'>×</button>
        </div>
        {children}
      </div>
    </div>
  )
}
