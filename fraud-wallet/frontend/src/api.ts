import Keycloak from 'keycloak-js'
import type { Account, Transfer, TransferPage } from './types'

export const demoMode = new URLSearchParams(window.location.search).get('demo') === '1'
export const identity = new Keycloak({
  url: import.meta.env.VITE_KEYCLOAK_URL || 'http://localhost:8180',
  realm: 'fraud-wallet',
  clientId: 'fraud-wallet-web',
})

async function request<T>(path: string, options: RequestInit = {}): Promise<T> {
  if (!identity.authenticated) throw new Error('Your session has expired. Please sign in again.')
  await identity.updateToken(30)
  const response = await fetch(path, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      Authorization: `Bearer ${identity.token}`,
      ...options.headers,
    },
  })
  if (!response.ok) {
    if (response.status === 401) throw new Error('Your session has expired. Please sign in again.')
    const problem = await response.json().catch(() => ({}))
    throw new Error(problem.detail || problem.title || `Request failed (${response.status}).`)
  }
  return response.json() as Promise<T>
}

const demoAccounts: Account[] = [
  { id: 'a1000000-0000-4000-8000-000000000001', ownerId: 'demo', accountNumber: 'FW482910375126', currency: 'EUR', balance: 12480.50, status: 'ACTIVE', createdAt: '2026-01-10T09:00:00Z' },
  { id: 'a1000000-0000-4000-8000-000000000002', ownerId: 'demo', accountNumber: 'FW739201648315', currency: 'EUR', balance: 4250.00, status: 'ACTIVE', createdAt: '2026-03-10T09:00:00Z' },
]
const names = ['Studio North', 'Olivia Bennett', 'Marcus Reed', 'Atlas Supplies', 'Sophie Martin']
const demoTransfers: Transfer[] = [245.80, 1250, 89.50, 420, 175].map((amount, i) => {
  const external = `b2000000-0000-4000-8000-00000000000${i + 1}`
  const incoming = i === 1 || i === 4
  const date = new Date(Date.now() - (i + 1) * 86400000).toISOString()
  return { id: `c3000000-0000-4000-8000-00000000000${i + 1}`,
    fromAccountId: incoming ? external : demoAccounts[0].id,
    toAccountId: incoming ? demoAccounts[0].id : external,
    amount, status: 'COMPLETED', failureCode: null, createdAt: date, updatedAt: date }
})
let localAccounts = structuredClone(demoAccounts)
let localTransfers = structuredClone(demoTransfers)
const replays = new Map<string, Transfer>()

export function counterparty(id: string): string {
  if (demoMode) {
    const index = Number(id.slice(-1)) - 1
    if (id.startsWith('b2000000') && names[index]) return names[index]
    const account = localAccounts.find(a => a.id === id)
    if (account) return account.accountNumber
  }
  return `Account ${id.slice(0, 8)}`
}

export const banking = {
  async accounts(): Promise<Account[]> {
    return demoMode ? structuredClone(localAccounts) : request('/api/accounts')
  },
  async openAccount(initialDeposit: number): Promise<Account> {
    if (!demoMode) return request('/api/accounts', { method: 'POST', body: JSON.stringify({ initialDeposit }) })
    const account: Account = { id: crypto.randomUUID(), ownerId: 'demo',
      accountNumber: `FW${String(Math.floor(Math.random() * 1e12)).padStart(12, '0')}`,
      currency: 'EUR', balance: initialDeposit, status: 'ACTIVE', createdAt: new Date().toISOString() }
    localAccounts = [...localAccounts, account]
    return account
  },
  async history(accountId: string, page = 0, size = 10): Promise<TransferPage> {
    if (!demoMode) return request(`/api/transfers?accountId=${encodeURIComponent(accountId)}&page=${page}&size=${size}`)
    const all = localTransfers.filter(t => t.fromAccountId === accountId || t.toAccountId === accountId)
    return { content: structuredClone(all.slice(page * size, (page + 1) * size)), page, size,
      totalElements: all.length, totalPages: Math.ceil(all.length / size) }
  },
  async transfer(fromAccountId: string, toAccountId: string, amount: number, key: string): Promise<Transfer> {
    if (!demoMode) return request('/api/transfers', { method: 'POST',
      headers: { 'Idempotency-Key': key }, body: JSON.stringify({ fromAccountId, toAccountId, amount }) })
    const prior = replays.get(key)
    if (prior) return prior
    const source = localAccounts.find(a => a.id === fromAccountId)
    const target = localAccounts.find(a => a.id === toAccountId)
    const failed = !source || source.balance < amount || !target || fromAccountId === toAccountId
    const now = new Date().toISOString()
    const transfer: Transfer = { id: crypto.randomUUID(), fromAccountId, toAccountId, amount,
      status: failed ? 'FAILED' : 'COMPLETED', failureCode: failed ? 'DEMO_TRANSFER_REJECTED' : null,
      createdAt: now, updatedAt: now }
    if (!failed && source && target) {
      source.balance = Math.round((source.balance - amount) * 100) / 100
      target.balance = Math.round((target.balance + amount) * 100) / 100
    }
    replays.set(key, transfer)
    localTransfers.unshift(transfer)
    return transfer
  },
}
