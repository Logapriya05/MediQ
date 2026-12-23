import { useEffect, useId, useRef, useState, type InputHTMLAttributes, type ReactNode, type SelectHTMLAttributes, type TextareaHTMLAttributes } from 'react'
import { ApiError, errorMessage } from '../api'

type Control = { as?: 'input' } & InputHTMLAttributes<HTMLInputElement>
  | { as: 'select' } & SelectHTMLAttributes<HTMLSelectElement>
  | { as: 'textarea' } & TextareaHTMLAttributes<HTMLTextAreaElement>

/** A labelled field. The hint and the server's error are tied to it, so a screen reader reads them with the field. */
export function Field({ label, hint, error, wrapper, as: Tag = 'input', className = '', ...control }:
    { label: ReactNode; hint?: string; error?: string; wrapper?: string } & Control) {
  const id = useId()
  const described = [hint && `${id}-hint`, error && `${id}-error`].filter(Boolean).join(' ') || undefined
  const Element = Tag as 'input'
  return (
    <div className={wrapper}>
      <label htmlFor={id}>{label}</label>
      <Element id={id} className={`input ${error ? 'border-red-700' : ''} ${className}`} aria-invalid={error ? true : undefined}
               aria-describedby={described} {...control as InputHTMLAttributes<HTMLInputElement>} />
      {hint && <p id={`${id}-hint`} className='text-xs text-zinc-600 mt-1'>{hint}</p>}
      {error && <p id={`${id}-error`} className='text-xs text-red-700 mt-1'>{error}</p>}
    </div>
  )
}

/** Errors of one form, shown in the form instead of a message that disappears. Focus moves to the first wrong field. */
export function useFormErrors() {
  const form = useRef<HTMLFormElement>(null)
  const [fields, setFields] = useState<Record<string, string>>({})
  const [message, setMessage] = useState<string | null>(null)
  useEffect(() => { form.current?.querySelector<HTMLElement>('[aria-invalid=true]')?.focus() }, [fields])
  return {
    form, fields, message,
    clear: () => { setFields({}); setMessage(null) },
    show: (e: unknown) => {
      const wrong = e instanceof ApiError ? e.fieldErrors : undefined
      setFields(Object.fromEntries(Object.entries(wrong ?? {}).map(([field, text]) => [field, text.charAt(0).toUpperCase() + text.slice(1)])))
      setMessage(wrong ? 'Please correct the marked fields.' : errorMessage(e))
    },
  }
}

export function FormError({ message }: { message: string | null }) {
  return message ? <p role='alert' className='w-full border border-red-200 bg-red-50 text-red-700 rounded p-3 my-2'>{message}</p> : null
}
