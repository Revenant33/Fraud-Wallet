
import { useCallback, useEffect, useMemo, useState } from 'react'
import { api } from '../services/api.js'
import { describeError, describeFailure } from '../services/messages.js'

function formatDate(value) {
  if (!value) return 'Date unavailable'

  const date = new Date(value)

  if (Number.isNaN(date.getTime())) return value

  return date.toLocaleString()
}

function shortId(id) {
  if (!id) return 'Unknown'
  return `${id.slice(0, 8)}...${id.slice(-4)}`
}

function formatAmount(amount) {
  return Number(amount || 0).toLocaleString(undefined, {
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  })
}

function getStatusClass(status) {
  switch (status) {
    case 'COMPLETED':
      return 'transaction-status-completed'
    case 'FAILED':
    case 'FRAUD_BLOCKED':
    case 'REJECTED_BY_ANALYST':
      return 'transaction-status-failed'
    case 'UNDER_REVIEW':
    case 'PENDING':
    case 'DEBITED':
    case 'REFUNDING':
      return 'transaction-status-pending'
    default:
      return 'transaction-status-default'
  }
}

function Transactions() {
  const [accounts, setAccounts] = useState([])
  const [selectedAccount, setSelectedAccount] = useState('')
  const [transactions, setTransactions] = useState([])

  const [loadingAccounts, setLoadingAccounts] = useState(true)
  const [loadingTransactions, setLoadingTransactions] = useState(false)

  const [error, setError] = useState('')
  const [selectedTransaction, setSelectedTransaction] = useState(null)
  const [loadingDetails, setLoadingDetails] = useState(false)
  const [directionFilter, setDirectionFilter] = useState('ALL')

  useEffect(() => {
    async function loadAccounts() {
      try {
        const data = await api.get('/accounts')
        const userAccounts = Array.isArray(data)
          ? data
          : data?.content ?? []

        setAccounts(userAccounts)

        if (userAccounts.length > 0) {
          setSelectedAccount(userAccounts[0].id)
        }
      } catch (err) {
        setError(err.message || 'Could not load accounts.')
      } finally {
        setLoadingAccounts(false)
      }
    }

    loadAccounts()
  }, [])

  const loadTransactions = useCallback(async () => {
    if (!selectedAccount) {
      setTransactions([])
      return
    }

    try {
      setLoadingTransactions(true)
      setError('')
      setSelectedTransaction(null)

      const data = await api.get(
        `/transfers?accountId=${encodeURIComponent(selectedAccount)}&page=0&size=20`,
      )

      setTransactions(
        Array.isArray(data) ? data : data?.content ?? [],
      )
    } catch (err) {
      setError(describeError(err, 'Could not load transactions.'))
      setTransactions([])
    } finally {
      setLoadingTransactions(false)
    }
  }, [selectedAccount])

  useEffect(() => {
    loadTransactions()
  }, [loadTransactions])

  async function viewDetails(transactionId) {
    try {
      setLoadingDetails(true)
      setError('')

      const data = await api.get(`/transfers/${transactionId}`)
      setSelectedTransaction(data)
    } catch (err) {
      setError(describeError(err, 'Could not load transaction details.'))
    } finally {
      setLoadingDetails(false)
    }
  }

  function getDirection(transaction) {
    if (transaction.fromAccountId === selectedAccount) {
      return 'Outgoing'
    }

    if (transaction.toAccountId === selectedAccount) {
      return 'Incoming'
    }

    return 'Unknown'
  }

  const filteredTransactions = useMemo(() => {
    if (directionFilter === 'ALL') return transactions

    return transactions.filter(
      (transaction) =>
        getDirection(transaction).toUpperCase() === directionFilter,
    )
  }, [transactions, directionFilter, selectedAccount])

  const completedCount = transactions.filter(
    (transaction) => transaction.status === 'COMPLETED',
  ).length

  const pendingCount = transactions.filter(
    (transaction) =>
      ['PENDING', 'DEBITED', 'UNDER_REVIEW', 'REFUNDING'].includes(
        transaction.status,
      ),
  ).length

  const selectedAccountInfo = accounts.find(
    (account) => account.id === selectedAccount,
  )

  const detailsDirection = selectedTransaction
    ? getDirection(selectedTransaction)
    : 'Unknown'

  const detailsIncoming = detailsDirection === 'Incoming'

  const otherPartyId = selectedTransaction
    ? detailsIncoming
      ? selectedTransaction.fromAccountId
      : selectedTransaction.toAccountId
    : null

  return (
    <main className="accounts-page transactions-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">YOUR ACTIVITY</p>
          <h2>Transaction History</h2>
          <p className="muted">
            Track your incoming and outgoing wallet transfers.
          </p>
        </div>

        <button
          className="secondary-button"
          onClick={loadTransactions}
          disabled={!selectedAccount || loadingTransactions}
        >
          {loadingTransactions ? 'Refreshing...' : '↻ Refresh'}
        </button>
      </div>

      {error && <div className="alert error">{error}</div>}

      {loadingAccounts ? (
        <p className="muted">Loading accounts...</p>
      ) : accounts.length === 0 ? (
        <p className="empty-state">
          You don't have any wallet accounts yet.
        </p>
      ) : (
        <>
          <section className="transaction-account-selector">
            <div>
              <label htmlFor="transactionAccount">
                Selected wallet account
              </label>

              <select
                id="transactionAccount"
                value={selectedAccount}
                onChange={(event) =>
                  setSelectedAccount(event.target.value)
                }
              >
                {accounts.map((account) => (
                  <option key={account.id} value={account.id}>
                    {account.accountNumber} — {account.balance}{' '}
                    {account.currency}
                  </option>
                ))}
              </select>
            </div>

            {selectedAccountInfo && (
              <div className="transaction-account-balance">
                <span>Current balance</span>
                <strong>
                  {formatAmount(selectedAccountInfo.balance)}{' '}
                  {selectedAccountInfo.currency}
                </strong>
              </div>
            )}
          </section>

          <section className="transaction-stats">
            <article className="transaction-stat">
              <span className="stat-icon">↔</span>
              <div>
                <p>Total transfers</p>
                <h3>{transactions.length}</h3>
              </div>
            </article>

            <article className="transaction-stat">
              <span className="stat-icon completed-icon">✓</span>
              <div>
                <p>Completed</p>
                <h3>{completedCount}</h3>
              </div>
            </article>

            <article className="transaction-stat">
              <span className="stat-icon pending-icon">◷</span>
              <div>
                <p>Pending / Review</p>
                <h3>{pendingCount}</h3>
              </div>
            </article>
          </section>

          <section className="transactions-section">
            <div className="transactions-heading">
              <div>
                <h3>Recent transfers</h3>
                <p className="muted">
                  Your latest wallet activity.
                </p>
              </div>

              <div className="transaction-filters">
                {['ALL', 'INCOMING', 'OUTGOING'].map((filter) => (
                  <button
                    key={filter}
                    type="button"
                    className={
                      directionFilter === filter
                        ? 'transaction-filter active'
                        : 'transaction-filter'
                    }
                    onClick={() => setDirectionFilter(filter)}
                  >
                    {filter === 'ALL'
                      ? 'All'
                      : filter === 'INCOMING'
                        ? 'Incoming'
                        : 'Outgoing'}
                  </button>
                ))}
              </div>
            </div>

            {loadingTransactions ? (
              <p className="muted transaction-empty">
                Loading transactions...
              </p>
            ) : filteredTransactions.length === 0 ? (
              <div className="transaction-empty">
                <span>↔</span>
                <h3>No transactions found</h3>
                <p className="muted">
                  {transactions.length === 0
                    ? 'Transfers made with this account will appear here.'
                    : 'There are no transfers matching this filter.'}
                </p>
              </div>
            ) : (
              <div className="transactions-table">
                {filteredTransactions.map((transaction) => {
                  const direction = getDirection(transaction)
                  const incoming = direction === 'Incoming'

                  return (
                    <article
                      className="transaction-row"
                      key={transaction.id}
                    >
                      <div
                        className={
                          incoming
                            ? 'transaction-direction-icon incoming'
                            : 'transaction-direction-icon outgoing'
                        }
                      >
                        {incoming ? '↓' : '↑'}
                      </div>

                      <div className="transaction-main">
                        <strong>
                          {incoming ? 'Money received' : 'Money sent'}
                        </strong>

                        <span>
                          {incoming ? 'From: ' : 'To: '}
                          {shortId(
                            incoming
                              ? transaction.fromAccountId
                              : transaction.toAccountId,
                          )}
                        </span>

                        <small>
                          {formatDate(transaction.createdAt)}
                        </small>
                      </div>

                      <div className="transaction-amount">
                        <strong
                          className={incoming ? 'amount-incoming' : ''}
                        >
                          {incoming ? '+' : '-'}
                          {formatAmount(transaction.amount)}
                        </strong>

                        <span
                          className={`transaction-status ${getStatusClass(transaction.status)}`}
                        >
                          {transaction.status || 'UNKNOWN'}
                        </span>
                      </div>

                      <button
                        className="transaction-details-button"
                        onClick={() => viewDetails(transaction.id)}
                        disabled={loadingDetails}
                      >
                        {loadingDetails ? 'Loading...' : 'Details'}
                      </button>
                    </article>
                  )
                })}
              </div>
            )}
          </section>
        </>
      )}

      {/* Transaction receipt modal */}
      {selectedTransaction && (
        <div
          className="receipt-overlay"
          onClick={() => setSelectedTransaction(null)}
        >
          <section
            className="transaction-details-panel"
            role="dialog"
            aria-modal="true"
            aria-labelledby="receipt-title"
            onClick={(event) => event.stopPropagation()}
          >
            <div className="receipt-heading">
              <div>
                <p className="eyebrow">TRANSACTION RECEIPT</p>
                <h3 id="receipt-title">Transfer details</h3>
              </div>

              <button
                className="secondary-button"
                onClick={() => setSelectedTransaction(null)}
              >
                Close
              </button>
            </div>

            <div className="receipt-summary">
              <div
                className={
                  detailsIncoming
                    ? 'receipt-direction-icon incoming'
                    : 'receipt-direction-icon outgoing'
                }
              >
                {detailsIncoming ? '↓' : '↑'}
              </div>

              <p>
                {detailsIncoming ? 'Money received' : 'Money sent'}
              </p>

              <h2
                className={
                  detailsIncoming
                    ? 'receipt-amount incoming'
                    : 'receipt-amount'
                }
              >
                {detailsIncoming ? '+' : '-'}
                {formatAmount(selectedTransaction.amount)}{' '}
                {selectedAccountInfo?.currency || ''}
              </h2>

              <span
                className={`transaction-status ${getStatusClass(selectedTransaction.status)}`}
              >
                {selectedTransaction.status || 'UNKNOWN'}
              </span>
            </div>

            <div className="receipt-section">
              <h4>Transfer information</h4>

              <div className="receipt-details-grid">
                <div className="receipt-detail">
                  <span>Direction</span>
                  <strong>{detailsDirection}</strong>
                </div>

                <div className="receipt-detail">
                  <span>Date and time</span>
                  <strong>
                    {formatDate(selectedTransaction.createdAt)}
                  </strong>
                </div>

                <div className="receipt-detail">
                  <span>Last updated</span>
                  <strong>
                    {formatDate(selectedTransaction.updatedAt)}
                  </strong>
                </div>

                <div className="receipt-detail">
                  <span>Wallet account</span>
                  <strong>
                    {selectedAccountInfo?.accountNumber || 'Unavailable'}
                  </strong>
                </div>

                <div className="receipt-detail receipt-other-party">
                  <span>
                    {detailsIncoming ? 'Received from' : 'Sent to'}
                  </span>

                  <strong>{shortId(otherPartyId)}</strong>

                  <small>Other party's wallet account ID</small>
                </div>
              </div>
            </div>

            {selectedTransaction.failureCode && (
              <div className="receipt-failure">
                <strong>Transaction failure information</strong>
                <p>{describeFailure(selectedTransaction.failureCode)}</p>
                <small>Code: {selectedTransaction.failureCode}</small>
              </div>
            )}

            <div className="receipt-reference">
              <span>Transaction reference</span>
              <strong>{selectedTransaction.id}</strong>
            </div>

            <p className="receipt-footer">
              Keep this reference for any questions regarding this transfer.
            </p>
          </section>
        </div>
      )}
    </main>
  )
}

export default Transactions
