export function isAccountId(value: string): boolean {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value.trim())
}

export function isMoney(value: string, minimum: number, maximum = 1_000_000): boolean {
  return /^\d+(\.\d{1,2})?$/.test(value) && Number.isFinite(Number(value)) &&
    Number(value) >= minimum && Number(value) <= maximum
}

export function statusTone(status: string): 'success' | 'danger' | 'pending' {
  if (['COMPLETED', 'ACTIVE'].includes(status)) return 'success'
  if (['FAILED', 'CLOSED', 'FRAUD_BLOCKED'].includes(status)) return 'danger'
  return 'pending'
}
