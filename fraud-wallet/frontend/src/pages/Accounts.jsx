
import { useCallback, useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../services/api.js'
import { describeError } from '../services/messages.js'

function Accounts() {
  const [accounts, setAccounts] = useState([])
  const [loading, setLoading] = useState(true)
  const [creating, setCreating] = useState(false)
  const [error, setError] = useState('')
  const [initialDeposit, setInitialDeposit] = useState('100.00')
  const [message, setMessage] = useState('')

  const loadAccounts = useCallback(async () => {
    try {
      setLoading(true)
      setError('')

      const data = await api.get('/accounts')
      setAccounts(Array.isArray(data) ? data : data?.content ?? [])
    } catch (err) {
      setError(describeError(err, 'Could not load accounts.'))
    } finally {
      setLoading(false)
    }
  }, [])

  useEffect(() => {
    loadAccounts()
  }, [loadAccounts])

  async function handleCreateAccount(event) {
    event.preventDefault()
    setError('')
    setMessage('')

    const deposit = Number(initialDeposit)

    if (!Number.isFinite(deposit) || deposit < 0) {
      setError('Enter a valid initial deposit.')
      return
    }

    if (Math.round(deposit * 100) !== deposit * 100) {
      setError('The deposit can have at most two decimal places.')
      return
    }

    try {
      setCreating(true)

      await api.post('/accounts', {
        initialDeposit: deposit.toFixed(2),
      })

      setMessage('Your account was created successfully.')
      await loadAccounts()
    } catch (err) {
      setError(describeError(err, 'Could not create account.'))
    } finally {
      setCreating(false)
    }
  }

  async function copyAccountId(id) {
    try {
      await navigator.clipboard.writeText(id)
      setMessage('Account ID copied.')
      setError('')
    } catch {
      setError('Could not copy the account ID.')
    }
  }

  const currencyTotals = accounts.reduce((totals, account) => {
    const currency = account.currency || 'Unknown'
    totals[currency] = (totals[currency] || 0) + Number(account.balance || 0)
    return totals
  }, {})

  function formatBalance(amount) {
    return Number(amount).toLocaleString(undefined, {
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    })
  }

  return (
    <main className="accounts-page dashboard-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">YOUR WALLET</p>
          <h2>Welcome back</h2>
          <p className="muted">
            Here's an overview of your wallet and accounts.
          </p>
        </div>

        <button
          className="secondary-button"
          onClick={loadAccounts}
          disabled={loading}
        >
          {loading ? 'Refreshing...' : '↻ Refresh'}
        </button>
      </div>

      {error && <div className="alert error">{error}</div>}
      {message && <div className="alert success">{message}</div>}

      <section className="dashboard-overview">
        <div className="overview-content">
          <p className="overview-label">TOTAL WALLET BALANCE</p>

          {loading ? (
            <h1>Loading...</h1>
          ) : accounts.length === 0 ? (
            <h1>0.00</h1>
          ) : (
            <div className="total-balances">
              {Object.entries(currencyTotals).map(([currency, amount]) => (
                <h1 key={currency}>
                  {formatBalance(amount)} <span>{currency}</span>
                </h1>
              ))}
            </div>
          )}

          <p className="overview-caption">
            Across {accounts.length} wallet {accounts.length === 1 ? 'account' : 'accounts'}
          </p>
        </div>

        <div className="overview-decoration">FW</div>
      </section>

      <section className="quick-actions">
        <Link to="/transfers" className="quick-action">
          <span className="quick-action-icon">↗</span>
          <span>
            <strong>Send money</strong>
            <small>Transfer to another account</small>
          </span>
          <span className="action-arrow">→</span>
        </Link>

        <Link to="/transactions" className="quick-action">
          <span className="quick-action-icon">↔</span>
          <span>
            <strong>Transactions</strong>
            <small>View your payment history</small>
          </span>
          <span className="action-arrow">→</span>
        </Link>
      </section>

      <section className="accounts-section">
        <div className="section-heading">
          <div>
            <h3>My accounts</h3>
            <p className="muted">Manage your available wallet accounts.</p>
          </div>
          <span className="account-count">
            {accounts.length} {accounts.length === 1 ? 'account' : 'accounts'}
          </span>
        </div>

        {loading ? (
          <p className="muted">Loading accounts...</p>
        ) : accounts.length === 0 ? (
          <p className="empty-state">
            You don't have any accounts yet. Create one below.
          </p>
        ) : (
          <div className="accounts-grid">
            {accounts.map((account) => (
              <article className="account-card" key={account.id}>
                <div className="account-card-top">
                  <span className="account-label">WALLET ACCOUNT</span>
                  <span className={`status status-${(account.status || '').toLowerCase()}`}>
                    {account.status}
                  </span>
                </div>

                {account.status === 'FROZEN' && (
                  <p className="frozen-note">
                    Frozen for security: this account cannot send money until it is reviewed.
                    It can still receive money.
                  </p>
                )}

                <p className="account-number">
                  {account.accountNumber || 'Account'}
                </p>

                <p className="balance-label">Available balance</p>
                <h3 className="balance">
                  {formatBalance(account.balance ?? 0)}{' '}
                  <span>{account.currency || ''}</span>
                </h3>

                <div className="account-id">
                  <span title={account.id}>ID: {account.id}</span>
                  <button
                    className="copy-button"
                    onClick={() => copyAccountId(account.id)}
                    title="Copy account ID"
                  >
                    Copy
                  </button>
                </div>
              </article>
            ))}
          </div>
        )}
      </section>

      <section className="create-section">
        <div>
          <p className="eyebrow">GET STARTED</p>
          <h3>Open a new account</h3>
          <p className="muted">
            Create another wallet account with an initial deposit.
          </p>
        </div>

        <form onSubmit={handleCreateAccount} className="create-form">
          <label htmlFor="initialDeposit">Initial deposit</label>

          <div className="form-row">
            <input
              id="initialDeposit"
              type="number"
              min="0"
              step="0.01"
              value={initialDeposit}
              onChange={(event) => setInitialDeposit(event.target.value)}
              required
            />

            <button type="submit" disabled={creating}>
              {creating ? 'Creating...' : '+ Create account'}
            </button>
          </div>
        </form>
      </section>
    </main>
  )
}

export default Accounts
