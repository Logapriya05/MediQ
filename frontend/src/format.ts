// All times come from the API as UTC instants and are shown in the doctor's time zone.
export function fmtDate(iso: string, tz: string) {
  return new Intl.DateTimeFormat('en-IN', { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric', timeZone: tz }).format(new Date(iso))
}
export function fmtTime(iso: string, tz: string) {
  return new Intl.DateTimeFormat('en-IN', { hour: 'numeric', minute: '2-digit', timeZone: tz }).format(new Date(iso))
}
export function fmtDateTime(iso: string, tz: string) {
  return `${fmtDate(iso, tz)}, ${fmtTime(iso, tz)}`
}
export function fmtMoney(amount: number, currency: string) {
  return new Intl.NumberFormat('en-IN', { style: 'currency', currency, maximumFractionDigits: 2 }).format(amount)
}
/** yyyy-mm-dd of an instant as seen in a zone */
export function localDateKey(iso: string, tz: string) {
  return new Intl.DateTimeFormat('en-CA', { timeZone: tz }).format(new Date(iso))
}
/** Counts calendar days, not 24-hour steps: a day with a clock change has 23 or 25 hours. */
export function todayKey(tz: string, plusDays = 0) {
  const [y, m, d] = localDateKey(new Date().toISOString(), tz).split('-').map(Number)
  return new Date(Date.UTC(y, m - 1, d + plusDays)).toISOString().slice(0, 10)
}
/** The instant at which clocks in the zone show the given time ("2027-03-14T09:30", from a datetime-local input). */
/** Calendar arithmetic on a YYYY-MM-DD date, independent of any time zone. */
export function plusDays(date: string, days: number) {
  const d = new Date(date + 'T12:00:00Z')
  d.setUTCDate(d.getUTCDate() + days)
  return d.toISOString().slice(0, 10)
}

export function zonedTimeToIso(local: string, tz: string) {
  const wanted = Date.parse(`${local}Z`)
  const clock = new Intl.DateTimeFormat('en-US', {
    timeZone: tz, hourCycle: 'h23', year: 'numeric', month: 'numeric', day: 'numeric', hour: 'numeric', minute: 'numeric',
  })
  const offsetAt = (t: number) => {
    const p = Object.fromEntries(clock.formatToParts(t).map(x => [x.type, Number(x.value)]))
    return Date.UTC(p.year, p.month - 1, p.day, p.hour, p.minute) - t
  }
  const guess = wanted - offsetAt(wanted)
  return new Date(wanted - offsetAt(guess)).toISOString() // second step: the offset may differ near a clock change
}
export const WEEKDAYS = ['', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun']
