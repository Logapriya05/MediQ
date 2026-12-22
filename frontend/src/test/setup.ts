import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach, beforeEach, vi } from 'vitest'

beforeEach(() => {
  localStorage.clear()
  vi.stubGlobal('scrollTo', vi.fn()) // jsdom has no layout, so it does not implement scrolling
})
afterEach(cleanup)
