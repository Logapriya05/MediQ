import { useEffect, useRef, type ReactNode } from 'react'
import { useLocation, useNavigationType } from 'react-router-dom'

/** The page's only h1, and the browser tab's title. Pass children when the heading reads differently from the tab. */
export default function PageTitle({ title, className = 'text-xl font-medium', children }: { title: string; className?: string; children?: ReactNode }) {
  const heading = useRef<HTMLHeadingElement>(null)
  useEffect(() => { document.title = `${title} | MediQ` }, [title])
  useEffect(() => { // the page loaded its data first, and RouteFocus is still waiting on <main>
    if (document.activeElement?.id === 'main') heading.current?.focus({ preventScroll: true })
  }, [])
  return <h1 ref={heading} tabIndex={-1} className={className}>{children ?? title}</h1>
}

/**
 * A link inside the app loads no new document, so nothing would tell a screen reader that the page changed, and keyboard
 * focus would stay on a link that is gone. This moves focus to the new page's heading.
 */
export function RouteFocus() {
  const { pathname } = useLocation()
  const back = useNavigationType() === 'POP'
  const shown = useRef(pathname)
  useEffect(() => {
    if (shown.current === pathname) return // the first page: the browser announces it
    shown.current = pathname
    if (!back) scrollTo(0, 0)
    const main = document.getElementById('main')
    ;(main?.querySelector('h1') ?? main)?.focus({ preventScroll: true })
  }, [pathname, back])
  return null
}
