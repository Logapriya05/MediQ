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
export function todayKey(tz: string, plusDays = 0) {
  return localDateKey(new Date(Date.now() + plusDays * 86400000).toISOString(), tz)
}
export const WEEKDAYS = ['', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun']
