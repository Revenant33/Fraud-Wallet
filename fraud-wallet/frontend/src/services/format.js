// Small formatting helpers shared by the analyst pages.

export function formatDateTime(value) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString()
}

/** '2026-12-31' -> 'Dec 31' (the date is read as a plain calendar day, no time zone shift). */
export function formatDay(isoDay) {
  if (!isoDay) return ''
  const [year, month, day] = String(isoDay).split('-').map(Number)
  if (!year || !month || !day) return String(isoDay)
  return new Date(Date.UTC(year, month - 1, day)).toLocaleDateString(undefined, {
    month: 'short',
    day: 'numeric',
    timeZone: 'UTC',
  })
}

export function shortId(id) {
  if (!id) return '—'
  const text = String(id)
  return text.length > 12 ? `${text.slice(0, 8)}…${text.slice(-4)}` : text
}

/** A score between 0 and 1 as a percentage. Rule cases have no score: show a dash, never a number. */
export function formatScore(score) {
  if (score === null || score === undefined) return '—'
  return `${(Number(score) * 100).toFixed(1)}%`
}

/** A ratio between 0 and 1 as a percentage (metrics). */
export function formatRatio(value, digits = 1) {
  if (value === null || value === undefined || Number.isNaN(Number(value))) return '—'
  return `${(Number(value) * 100).toFixed(digits)}%`
}

export function formatNumber(value) {
  if (value === null || value === undefined) return '—'
  return Number(value).toLocaleString()
}

export const STATUS_LABELS = {
  OPEN: 'Open',
  DISMISSED: 'Dismissed',
  CONFIRMED_FRAUD: 'Confirmed fraud',
}

export const SOURCE_LABELS = {
  RULES: 'Rules',
  MODEL: 'AI model',
}
