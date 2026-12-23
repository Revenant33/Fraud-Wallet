import { useEffect, useState } from 'react'
import { createRoot } from 'react-dom/client'
import { banking, counterparty, demoMode, identity } from './api'
import { BrandMark, Icon, type IconName } from './icons'
import type { Account, Transfer, TransferPage } from './types'
import { isAccountId, isMoney, statusTone } from './validation'
import './styles.css'

type View = 'overview' | 'accounts' | 'transfers' | 'activity'
type Dialog = 'transfer' | 'account' | null
const navigation: { id: View; label: string; icon: IconName }[] = [
  { id: 'overview', label: 'Overview', icon: 'grid' },
  { id: 'accounts', label: 'My accounts', icon: 'wallet' },
  { id: 'transfers', label: 'Transfers', icon: 'arrows' },
  { id: 'activity', label: 'Activity', icon: 'clock' },
]
const money = (value: number, currency = 'EUR') => new Intl.NumberFormat('en-IE', { style: 'currency', currency }).format(value)
const dateLabel = (value: string) => new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric' }).format(new Date(value))
const shortId = (id: string) => id.length > 16 ? `${id.slice(0, 8)}…${id.slice(-4)}` : id
const errorText = (error: unknown) => error instanceof Error ? error.message : 'Something went wrong. Please try again.'
const currentView = (): View => navigation.find(n => n.id === window.location.hash.slice(1))?.id || 'overview'

function Brand() {
  return <div className="brand"><BrandMark /><div><strong>Fraud Wallet</strong><span>Banking workspace</span></div></div>
}

function App() {
  const [auth, setAuth] = useState<'loading' | 'signed-in' | 'signed-out'>(demoMode ? 'signed-in' : 'loading')
  const [authError, setAuthError] = useState('')
  useEffect(() => {
    if (demoMode) return
    identity.init({ onLoad: 'check-sso', pkceMethod: 'S256', checkLoginIframe: false })
      .then(ok => setAuth(ok ? 'signed-in' : 'signed-out'))
      .catch(() => {
        setAuthError('Keycloak is unavailable. Start the backend stack and try signing in again.')
        setAuth('signed-out')
      })
  }, [])
  if (auth === 'loading') return <div className="auth-screen"><Brand /><p>Checking your session…</p></div>
  if (auth === 'signed-out') return <div className="auth-screen">
    <div className="auth-panel"><Brand /><div className="auth-icon"><Icon name="shield" size={32} /></div>
      <p className="eyebrow">SECURE BANKING</p><h1>Welcome to Fraud Wallet</h1>
      <p>Sign in to access your accounts, transfers and banking activity.</p>
      {authError && <div className="notice error" role="alert">{authError}</div>}
      <button className="button primary" onClick={() => identity.login().catch(() => setAuthError('Unable to reach Keycloak.'))}>Sign in securely <Icon name="up" size={17} /></button>
      <a className="text-link" href="?demo=1">Explore the local demo</a>
    </div>
  </div>
  return <Workspace />
}

function Workspace() {
  const [view, setView] = useState<View>(currentView)
  const [accounts, setAccounts] = useState<Account[]>([])
  const [selected, setSelected] = useState('')
  const [history, setHistory] = useState<TransferPage | null>(null)
  const [page, setPage] = useState(0)
  const [loading, setLoading] = useState(true)
  const [historyLoading, setHistoryLoading] = useState(false)
  const [error, setError] = useState('')
  const [historyError, setHistoryError] = useState('')
  const [dialog, setDialog] = useState<Dialog>(null)
  const [refresh, setRefresh] = useState(0)
  const [toast, setToast] = useState('')
  const [profileOpen, setProfileOpen] = useState(false)
  const username = demoMode ? 'Alex Morgan' : String(identity.tokenParsed?.name || identity.tokenParsed?.preferred_username || 'Customer')
  const initials = username.split(/\s+/).slice(0, 2).map(s => s[0]?.toUpperCase()).join('')

  useEffect(() => {
    const change = () => { setView(currentView()); setPage(0); setProfileOpen(false) }
    window.addEventListener('hashchange', change)
    return () => window.removeEventListener('hashchange', change)
  }, [])
  useEffect(() => {
    let active = true
    setLoading(true); setError('')
    banking.accounts().then(data => {
      if (!active) return
      setAccounts(data)
      setSelected(old => data.some(a => a.id === old) ? old : data[0]?.id || '')
    }).catch(e => { if (active) setError(errorText(e)) }).finally(() => { if (active) setLoading(false) })
    return () => { active = false }
  }, [refresh])
  useEffect(() => {
    if (!selected) { setHistory(null); return }
    let active = true
    setHistoryLoading(true); setHistoryError(''); setHistory(null)
    banking.history(selected, page, 10).then(data => { if (active) setHistory(data) })
      .catch(e => { if (active) setHistoryError(errorText(e)) })
      .finally(() => { if (active) setHistoryLoading(false) })
    return () => { active = false }
  }, [selected, page, refresh])
  useEffect(() => {
    if (!toast) return
    const timer = window.setTimeout(() => setToast(''), 4500)
    return () => window.clearTimeout(timer)
  }, [toast])
  const selectAccount = (id: string) => { setSelected(id); setPage(0) }
  const onDone = (message: string) => { setDialog(null); setToast(message); setRefresh(n => n + 1); setPage(0) }
  const total = accounts.reduce((sum, a) => sum + a.balance, 0)
  const activeLabel = navigation.find(n => n.id === view)?.label
  const navigate = (next: View) => { window.location.hash = next; setView(next); setPage(0) }
  const signOut = () => {
    if (demoMode) { window.location.href = window.location.pathname; return }
    void identity.logout({ redirectUri: window.location.origin })
  }
  const accountPicker = <select aria-label="Select account for activity" className="account-select" value={selected}
    onChange={e => selectAccount(e.target.value)} disabled={!accounts.length}>
    {!accounts.length && <option value="">No accounts</option>}
    {accounts.map(a => <option key={a.id} value={a.id}>{a.accountNumber}</option>)}
  </select>

  return <div className="app-shell">
    <aside className="sidebar">
      <Brand />
      <div className="nav-label">WORKSPACE</div>
      <nav aria-label="Main navigation">{navigation.map(item => <button key={item.id}
        className={view === item.id ? 'nav-item active' : 'nav-item'} aria-current={view === item.id ? 'page' : undefined} onClick={() => navigate(item.id)}>
        <Icon name={item.icon} size={21} /><span>{item.label}</span>
      </button>)}</nav>
      <div className="sidebar-bottom">
        <div className="security-card"><div className="security-icon"><Icon name="shield" size={20} /></div>
          <div><strong>Secure workspace</strong><span>{demoMode ? 'Local demo session' : 'Authenticated session'}</span></div>
        </div>
      </div>
    </aside>
    <div className="main-area">
      <header className="topbar">
        <div className="breadcrumbs"><span>Workspace</span><Icon name="chevron" size={14} /><strong>{activeLabel}</strong></div>
        <div className="top-actions">
          {demoMode && <span className="demo-badge"><span /> Demo mode</span>}
          <div className="profile-wrap">
            <button className="profile-button" aria-expanded={profileOpen} onClick={() => setProfileOpen(!profileOpen)}>
              <span className="avatar">{initials}</span><span className="profile-name">{username}<small>Customer</small></span><Icon name="downChevron" size={16} />
            </button>
            {profileOpen && <div className="profile-menu"><button onClick={signOut}><Icon name="logout" size={17} /> {demoMode ? 'Exit demo' : 'Sign out'}</button></div>}
          </div>
        </div>
      </header>
      <main className="content">
        <div className="page-heading"><div>
          <p className="eyebrow">{view === 'overview' ? 'PERSONAL BANKING' : 'BANKING WORKSPACE'}</p>
          <h1>{view === 'overview' ? 'Banking overview' : view === 'accounts' ? 'My accounts' : view === 'transfers' ? 'Transfers' : 'Account activity'}</h1>
          <p className="subtitle">{view === 'overview' ? 'Your accounts and money movement, all in one place.' :
            view === 'accounts' ? 'Manage your accounts and view their current balances.' :
            view === 'transfers' ? 'Send money between accounts and track its progress.' : 'Review the transfer history for your accounts.'}</p>
        </div>{view !== 'overview' && <button className="button primary" onClick={() => setDialog(view === 'accounts' ? 'account' : 'transfer')}>
          <Icon name="plus" size={18} /> {view === 'accounts' ? 'Open account' : 'New transfer'}</button>}</div>
        {error && <div className="notice error" role="alert">{error} <button onClick={() => setRefresh(n => n + 1)}>Retry</button></div>}
        {view === 'overview' && <>
          <section className="balance-hero" aria-label="Total balance">
            <div className="hero-lines" aria-hidden="true" />
            <div className="hero-copy"><div className="hero-label"><Icon name="wallet" size={17} /> Total balance</div>
              <div className="balance">{loading ? '—' : money(total, accounts[0]?.currency || 'EUR')}</div>
              <p>Across {accounts.length} {accounts.length === 1 ? 'account' : 'accounts'}</p>
              <div className="hero-actions">
                <button className="button light" onClick={() => setDialog('transfer')} disabled={!accounts.length}><Icon name="send" size={17} /> Send money</button>
                <button className="button glass" onClick={() => setDialog('account')}><Icon name="plus" size={18} /> Open account</button>
              </div>
            </div>
            <div className="hero-art" aria-hidden="true"><div className="art-card">
              <div className="art-card-top"><BrandMark /><span className="contactless">)))</span></div>
              <div className="art-card-number">•••• &nbsp; •••• &nbsp; •••• &nbsp; {accounts[0]?.accountNumber.slice(-4) || '0000'}</div>
              <div className="art-card-bottom"><span>FRAUD WALLET</span><Icon name="shield" size={20} /></div>
            </div></div>
          </section>
          <div className="summary-grid">
            <button className="summary-card" onClick={() => navigate('accounts')}><span className="summary-icon violet"><Icon name="wallet" size={22} /></span>
              <span><small>Bank accounts</small><strong>{loading ? '—' : accounts.length}</strong></span><Icon name="chevron" size={17} /></button>
            <button className="summary-card" onClick={() => navigate('activity')}><span className="summary-icon blue"><Icon name="arrows" size={22} /></span>
              <span><small>Account transfers</small><strong>{history ? history.totalElements : '—'}</strong></span><Icon name="chevron" size={17} /></button>
            <div className="summary-card"><span className="summary-icon green"><Icon name="shield" size={22} /></span>
              <span><small>Session security</small><strong className="secure-text">{demoMode ? 'Demo' : 'Verified'}</strong></span></div>
          </div>
        </>}
        {view === 'accounts' && <section className="account-grid">
          {accounts.map(a => <article className="account-card" key={a.id}>
            <div className="account-card-head"><span className="summary-icon violet"><Icon name="card" size={22} /></span><Status status={a.status} /></div>
            <p className="eyebrow">BANK ACCOUNT</p><h2>{money(a.balance, a.currency)}</h2><p className="account-number">{a.accountNumber}</p>
            <button className="text-link" onClick={() => { selectAccount(a.id); navigate('activity') }}>View activity <Icon name="chevron" size={15} /></button>
          </article>)}
          {!loading && !accounts.length && !error && <div className="empty-state">No accounts yet. Open an account to get started.</div>}
        </section>}
        {(view === 'overview' || view === 'activity' || view === 'transfers') && <section className="activity-panel">
          <div className="panel-heading"><div><p className="eyebrow">{view === 'overview' ? 'TRANSACTIONS' : 'TRANSFER HISTORY'}</p>
            <h2>{view === 'overview' ? 'Recent activity' : 'Transfer history'}</h2></div>
            <div className="panel-controls">{accountPicker}
              {view === 'overview' && <button className="text-link" onClick={() => navigate('activity')}>View all <Icon name="chevron" size={15} /></button>}
              {view !== 'overview' && <button className="text-link" onClick={() => setRefresh(n => n + 1)}>Refresh</button>}
            </div>
          </div>
          {historyError ? <div className="notice error" role="alert">{historyError} <button onClick={() => setRefresh(n => n + 1)}>Retry</button></div> :
            historyLoading || loading ? <div className="empty-state">Loading activity…</div> :
            !history?.content.length ? <div className="empty-state">No transfers found for this account.</div> :
            <TransferTable transfers={view === 'overview' ? history.content.slice(0, 5) : history.content} accountId={selected} />}
          {view !== 'overview' && history && history.totalPages > 1 && <div className="pagination">
            <button disabled={page === 0} onClick={() => setPage(p => p - 1)}>Previous</button>
            <span>Page {page + 1} of {history.totalPages}</span>
            <button disabled={page + 1 >= history.totalPages} onClick={() => setPage(p => p + 1)}>Next</button>
          </div>}
        </section>}
        <footer className="content-footer"><span>Fraud Wallet</span><span>Banking workspace</span></footer>
      </main>
    </div>
    {dialog && <ActionDialog kind={dialog} accounts={accounts} selected={selected} onClose={() => setDialog(null)} onDone={onDone} />}
    {toast && <div className="toast" role="status"><Icon name="check" size={18} /> {toast}</div>}
  </div>
}

function Status({ status }: { status: string }) {
  const tone = statusTone(status)
  const label = status.toLowerCase().replaceAll('_', ' ')
  return <span className={`status ${tone}`}><i />{label}</span>
}

function TransferTable({ transfers, accountId }: { transfers: Transfer[]; accountId: string }) {
  const [detail, setDetail] = useState<Transfer | null>(null)
  return <>
    <div className="table-scroll"><table>
      <thead><tr><th>Transaction</th><th>Date</th><th>Status</th><th className="amount-col">Amount</th><th aria-label="Details" /></tr></thead>
      <tbody>{transfers.map(t => {
        const incoming = t.toAccountId === accountId
        return <tr key={t.id}>
          <td><div className="transaction-cell"><span className={`transaction-icon ${incoming ? 'incoming' : 'outgoing'}`}>
            <Icon name={incoming ? 'down' : 'up'} size={20} /></span>
            <span><strong>{counterparty(incoming ? t.fromAccountId : t.toAccountId)}</strong>
              <small>{incoming ? 'Incoming transfer' : 'Outgoing transfer'}</small></span></div></td>
          <td className="date-cell">{dateLabel(t.createdAt)}</td>
          <td><Status status={t.status} /></td>
          <td className={`amount-col amount ${incoming && t.status === 'COMPLETED' ? 'positive' : ''}`}>
            {t.status === 'COMPLETED' ? incoming ? '+' : '−' : ''}{money(t.amount)}</td>
          <td><button className="icon-button" aria-label={`View transfer ${shortId(t.id)}`} onClick={() => setDetail(t)}><Icon name="chevron" size={17} /></button></td>
        </tr>
      })}</tbody>
    </table></div>
    {detail && <Modal title="Transfer details" onClose={() => setDetail(null)}>
      <div className="detail-amount">{money(detail.amount)}</div><Status status={detail.status} />
      <dl className="detail-list">
        <div><dt>Transfer ID</dt><dd>{detail.id}</dd></div>
        <div><dt>From account</dt><dd>{detail.fromAccountId}</dd></div>
        <div><dt>To account</dt><dd>{detail.toAccountId}</dd></div>
        <div><dt>Created</dt><dd>{dateLabel(detail.createdAt)}</dd></div>
        {detail.failureCode && <div><dt>Reason</dt><dd>{detail.failureCode}</dd></div>}
      </dl>
    </Modal>}
  </>
}

function Modal({ title, onClose, children, busy = false }: {
  title: string; onClose: () => void; children: React.ReactNode; busy?: boolean
}) {
  useEffect(() => {
    const handler = (e: KeyboardEvent) => { if (e.key === 'Escape' && !busy) onClose() }
    window.addEventListener('keydown', handler)
    return () => window.removeEventListener('keydown', handler)
  }, [busy, onClose])
  return <div className="modal-backdrop" onMouseDown={e => { if (e.target === e.currentTarget && !busy) onClose() }}>
    <section className="modal" role="dialog" aria-modal="true" aria-label={title}>
      <div className="modal-heading"><h2>{title}</h2><button className="icon-button" aria-label="Close dialog" disabled={busy} onClick={onClose}><Icon name="close" /></button></div>
      {children}
    </section>
  </div>
}

function ActionDialog({ kind, accounts, selected, onClose, onDone }: {
  kind: Exclude<Dialog, null>; accounts: Account[]; selected: string; onClose: () => void; onDone: (message: string) => void
}) {
  const [source, setSource] = useState(selected || accounts[0]?.id || '')
  const [destination, setDestination] = useState('')
  const [amount, setAmount] = useState('')
  const [deposit, setDeposit] = useState('0')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setError('')
    if (kind === 'transfer') {
      if (!source || !isAccountId(destination)) {
        setError('Select a source account and enter a valid destination account ID.'); return
      }
      if (source === destination.trim()) { setError('Choose a different destination account.'); return }
      if (!isMoney(amount, 0.01)) {
        setError('Enter an amount from 0.01 to 1,000,000 with at most two decimals.'); return
      }
    } else if (!isMoney(deposit, 0)) {
      setError('Enter a starting balance from 0 to 1,000,000 with at most two decimals.'); return
    }
    setBusy(true)
    try {
      if (kind === 'account') {
        await banking.openAccount(Number(deposit))
        onDone('Account opened.')
      } else {
        const fingerprint = JSON.stringify([source, destination.trim(), Number(amount)])
        const storageKey = 'fraud-wallet-pending:' + fingerprint
        let key = sessionStorage.getItem(storageKey)
        if (!key) { key = crypto.randomUUID(); sessionStorage.setItem(storageKey, key) }
        const result = await banking.transfer(source, destination.trim(), Number(amount), key)
        sessionStorage.removeItem(storageKey)
        onDone(`Transfer recorded: ${result.status.toLowerCase().replaceAll('_', ' ')}.`)
      }
    } catch (err) {
      setError(errorText(err) + (kind === 'transfer' ? ' If the request timed out, retry with the same details to reuse its transfer key.' : ''))
    } finally { setBusy(false) }
  }
  return <Modal title={kind === 'transfer' ? 'Send money' : 'Open an account'} onClose={onClose} busy={busy}>
    <p className="modal-intro">{kind === 'transfer' ? 'Choose an account and enter the recipient account ID.' : 'Create a new EUR account in your wallet.'}</p>
    <form onSubmit={submit}>
      {kind === 'transfer' ? <>
        <label>From account<select value={source} onChange={e => setSource(e.target.value)} required>
          {!accounts.length && <option value="">No accounts available</option>}
          {accounts.map(a => <option key={a.id} value={a.id}>{a.accountNumber} · {money(a.balance, a.currency)}</option>)}
        </select></label>
        <label>Destination account ID<input value={destination} onChange={e => setDestination(e.target.value)} placeholder="Account UUID" required /></label>
        {demoMode && accounts.length > 1 && <button type="button" className="text-link" onClick={() => setDestination(accounts.find(a => a.id !== source)?.id || '')}>Use another demo account</button>}
        <label>Amount (EUR)<input value={amount} onChange={e => setAmount(e.target.value)} inputMode="decimal" placeholder="0.00" required /></label>
      </> : <label>Starting balance (EUR)<input value={deposit} onChange={e => setDeposit(e.target.value)} inputMode="decimal" required />
        <small>Demo funding is provided by the backend for this school project.</small></label>}
      {error && <div className="notice error" role="alert">{error}</div>}
      <div className="modal-actions"><button type="button" className="button secondary" disabled={busy} onClick={onClose}>Cancel</button>
        <button className="button primary" disabled={busy || (kind === 'transfer' && !accounts.length)}>
          {busy ? 'Working…' : kind === 'transfer' ? 'Submit transfer' : 'Open account'}</button></div>
    </form>
  </Modal>
}

createRoot(document.getElementById('root')!).render(<App />)
