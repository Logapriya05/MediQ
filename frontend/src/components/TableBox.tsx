import type { ReactNode } from 'react'

/** A table that scrolls sideways on narrow screens. Focusable, so the arrow keys can scroll it. */
export default function TableBox({ label, className = '', children }: { label: string; className?: string; children: ReactNode }) {
  return (
    <div role='region' aria-label={label} tabIndex={0} className={`relative card overflow-x-auto text-sm ${className}`}>
      <table className='w-full'>{children}</table>
    </div>
  )
}
