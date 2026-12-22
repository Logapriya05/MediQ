import { afterEach, describe, expect, it, vi } from 'vitest'
import { fmtDateTime, fmtMoney, localDateKey, todayKey, zonedTimeToIso } from './format'

describe('times are shown in the doctor\'s zone', () => {
  it('formats the same instant differently per zone', () => {
    expect(fmtDateTime('2027-01-04T04:30:00Z', 'Asia/Kolkata')).toMatch(/Mon.*4.*Jan.*10:00\sam/i)
    expect(fmtDateTime('2027-01-04T04:30:00Z', 'America/New_York')).toMatch(/Sun.*3.*Jan.*11:30\spm/i)
  })
  it('groups a slot under the local day', () => {
    expect(localDateKey('2027-01-04T21:00:00Z', 'Pacific/Auckland')).toBe('2027-01-05')
    expect(localDateKey('2027-01-04T03:00:00Z', 'America/New_York')).toBe('2027-01-03')
  })
  it('formats rupees', () => expect(fmtMoney(1500, 'INR')).toMatch(/₹\s?1,500/))
})

describe('todayKey', () => {
  afterEach(() => { vi.useRealTimers() })
  const week = (now: string, tz: string) => {
    vi.useFakeTimers({ now: new Date(now) })
    return Array.from({ length: 3 }, (_, i) => todayKey(tz, i))
  }
  it('lists each day once when a day has 25 hours', () => {
    // 00:30 in New York on the day clocks go back: 24 hours later it is still the same date.
    expect(week('2027-11-07T04:30:00Z', 'America/New_York')).toEqual(['2027-11-07', '2027-11-08', '2027-11-09'])
  })
  it('skips no day when a day has 23 hours', () => {
    // 23:30 the evening before clocks go forward: 24 hours later it is already two dates on.
    expect(week('2027-03-14T04:30:00Z', 'America/New_York')).toEqual(['2027-03-13', '2027-03-14', '2027-03-15'])
  })
  it('crosses a year', () => expect(week('2026-12-31T06:00:00Z', 'Asia/Kolkata')).toEqual(['2026-12-31', '2027-01-01', '2027-01-02']))
})

describe('zonedTimeToIso', () => {
  it.each([
    ['2027-01-04T10:00', 'Asia/Kolkata', '2027-01-04T04:30:00.000Z'],
    ['2027-01-04T09:00', 'America/New_York', '2027-01-04T14:00:00.000Z'],
    ['2027-07-05T09:00', 'America/New_York', '2027-07-05T13:00:00.000Z'],
    ['2027-03-14T00:00', 'America/New_York', '2027-03-14T05:00:00.000Z'], // hours before the clock change
    ['2027-03-15T00:00', 'America/New_York', '2027-03-15T04:00:00.000Z'],
    ['2027-01-05T00:00', 'Pacific/Auckland', '2027-01-04T11:00:00.000Z'],
  ])('%s in %s', (local, tz, iso) => expect(zonedTimeToIso(local, tz)).toBe(iso))
})
