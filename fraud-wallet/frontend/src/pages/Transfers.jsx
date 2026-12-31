
import { useEffect, useRef, useState } from 'react'
import { api } from '../services/api.js'
import { describeError, describeFailure } from '../services/messages.js'

function Transfers() {
  const [accounts, setAccounts] = useState([])
  const [loadingAccounts, setLoadingAccounts] = useState(true)
  const [sending, setSending] = useState(false)

  const [fromAccountId, setFromAccountId] = useState('')
  const [toAccountId, setToAccountId] = useState('')
  const [amount, setAmount] = useState('')

  const [error, setError] = useState('')
  const [transfer, setTransfer] = useState(null)

  // One idempotency key per intended transfer. If a request fails without an answer (timeout, network),
  // clicking again re-sends the SAME key, so the backend never moves the money twice.
  // The key is renewed after an answer, or when the transfer details change.
  const idempotency = useRef({ signature: '', key: '' })

  function keyFor(signature) {
    if (idempotency.current.signature !== signature) {
      idempotency.current = { signature, key: crypto.randomUUID() }
    }
    return idempotency.current.key
  }

  useEffect(() => {
    async function loadAccounts() {
      try {
        const data = await api.get('/accounts')
        const userAccounts = Array.isArray(data)
          ? data
          : data?.content ?? []

        setAccounts(userAccounts)

        if (userAccounts.length > 0) {
          const firstActive =
            userAccounts.find((account) => account.status === 'ACTIVE') || userAccounts[0]
          setFromAccountId(firstActive.id)
        }
      } catch (err) {
        setError(describeError(err, 'Could not load accounts.'))
      } finally {
        setLoadingAccounts(false)
      }
    }

    loadAccounts()
  }, [])

  async function handleTransfer(event) {
    event.preventDefault()
    setError('')
    setTransfer(null)

    const numericAmount = Number(amount)

    if (!fromAccountId) {
      setError('Select a source account.')
      return
    }

    if (!toAccountId.trim()) {
      setError('Enter the destination account ID.')
      return
    }

    if (toAccountId.trim() === fromAccountId) {
      setError('Source and destination accounts must be different.')
      return
    }

    if (!Number.isFinite(numericAmount) || numericAmount <= 0) {
      setError('Enter a valid transfer amount.')
      return
    }

    if (Math.round(numericAmount * 100) !== numericAmount * 100) {
      setError('The amount can have at most two decimal places.')
      return
    }

    const body = {
      fromAccountId,
      toAccountId: toAccountId.trim(),
      amount: numericAmount.toFixed(2),
    }

    try {
      setSending(true)

      const result = await api.post('/transfers', body, {
        'Idempotency-Key': keyFor(JSON.stringify(body)),
      })

      idempotency.current = { signature: '', key: '' } // answered: the next transfer is a new one
      setTransfer(result)
      if (result?.status !== 'FAILED') {
        setAmount('')
      }
    } catch (err) {
      setError(describeError(err, 'Transfer failed.'))
    } finally {
      setSending(false)
    }
  }

  const selectedAccount = accounts.find(
    (account) => account.id === fromAccountId,
  )

  const sourceIsBlocked = selectedAccount && selectedAccount.status !== 'ACTIVE'

  // What the person should understand from the answer.
  function outcomeOf(result) {
    switch (result?.status) {
      case 'COMPLETED':
        return { kind: 'success', icon: '✓', title: 'Transfer completed',
          text: 'The money has been sent.' }
      case 'UNDER_REVIEW':
        return { kind: 'review', icon: '⏳', title: 'Held for fraud review',
          text: 'No money has moved yet. A fraud analyst will approve or reject this transfer. Check your transaction history for the result.' }
      case 'FAILED':
        return { kind: 'failed', icon: '✕', title: 'Transfer failed',
          text: `${describeFailure(result.failureCode) || 'The transfer could not be completed.'} No money was lost.` }
      default:
        return { kind: 'review', icon: '…', title: 'Transfer in progress',
          text: 'The transfer is being processed and will finish automatically. Check your transaction history for its final status.' }
    }
  }

  function formatBalance(balance) {
    return Number(balance || 0).toLocaleString(undefined, {
      minimumFractionDigits: 2,
      maximumFractionDigits: 2,
    })
  }

  return (
    <main className="accounts-page transfers-page">
      <div className="page-heading">
        <div>
          <p className="eyebrow">MOVE YOUR MONEY</p>
          <h2>Send a transfer</h2>
          <p className="muted">
            Send money securely to another wallet account.
          </p>
        </div>
      </div>

      {error && <div className="alert error">{error}</div>}

      <div className="transfer-layout">
        <section className="transfer-panel">
          <div className="transfer-panel-heading">
            <div className="transfer-heading-icon">↗</div>
            <div>
              <h3>New transfer</h3>
              <p className="muted">Enter the recipient and transfer amount.</p>
            </div>
          </div>

          {loadingAccounts ? (
            <p className="muted">Loading your accounts...</p>
          ) : accounts.length === 0 ? (
            <p className="empty-state">
              You need a wallet account before making a transfer.
            </p>
          ) : (
            <form onSubmit={handleTransfer} className="transfer-form">
              <div className="transfer-field">
                <label htmlFor="fromAccount">From account</label>

                <select
                  id="fromAccount"
                  value={fromAccountId}
                  onChange={(event) => setFromAccountId(event.target.value)}
                  required
                >
                  {accounts.map((account) => (
                    <option key={account.id} value={account.id}>
                      {account.accountNumber} — {formatBalance(account.balance)} {account.currency}
                      {account.status !== 'ACTIVE' ? ` (${account.status.toLowerCase()})` : ''}
                    </option>
                  ))}
                </select>

                {sourceIsBlocked && (
                  <div className="alert error" style={{ marginTop: '12px' }}>
                    This account is {selectedAccount.status.toLowerCase()}: it cannot send money.
                    Choose another account.
                  </div>
                )}

                {selectedAccount && (
                  <div className="selected-account-info">
                    <span>Available balance</span>
                    <strong>
                      {formatBalance(selectedAccount.balance)}{' '}
                      {selectedAccount.currency}
                    </strong>
                  </div>
                )}
              </div>

              <div className="transfer-direction">
                <span>↓</span>
              </div>

              <div className="transfer-field">
                <label htmlFor="toAccount">Recipient's wallet account ID</label>

                <input
                  id="toAccount"
                  type="text"
                  placeholder="Paste the recipient's account ID"
                  value={toAccountId}
                  onChange={(event) => setToAccountId(event.target.value)}
                  required
                />

                <p className="field-hint">
                  Ask the recipient to copy their wallet account ID from their
                  Accounts page. It is not their account number or user ID.
                </p>
              </div>

              <div className="transfer-field">
                <label htmlFor="amount">Transfer amount</label>

                <div className="amount-input-wrapper">
                  <input
                    id="amount"
                    type="number"
                    min="0.01"
                    step="0.01"
                    placeholder="0.00"
                    value={amount}
                    onChange={(event) => setAmount(event.target.value)}
                    required
                  />
                  <span>{selectedAccount?.currency || ''}</span>
                </div>
              </div>

              <button
                type="submit"
                className="transfer-submit"
                disabled={sending || sourceIsBlocked}
              >
                {sending ? 'Processing transfer...' : '↗ Send transfer'}
              </button>
            </form>
          )}
        </section>

        <aside className="transfer-side-panel">
          <div className="side-panel-icon">◇</div>
          <h3>Before you send</h3>

          <div className="transfer-tip">
            <span>01</span>
            <p>Make sure the recipient's wallet account ID is correct.</p>
          </div>

          <div className="transfer-tip">
            <span>02</span>
            <p>Check the source account and amount before submitting.</p>
          </div>

          <div className="transfer-tip">
            <span>03</span>
            <p>Some transfers may be held for fraud review before completion.</p>
          </div>

          <div className="security-note">
            <span>♢</span>
            Transfers are protected by authentication and fraud checks.
          </div>
        </aside>
      </div>

      {transfer && (() => {
        const outcome = outcomeOf(transfer)
        return (
          <section className={`transfer-result transfer-result-${outcome.kind}`}>
            <div className="result-icon">{outcome.icon}</div>
            <div className="result-content">
              <p className="eyebrow">TRANSFER RESPONSE</p>
              <h3>{outcome.title}</h3>

              <div className="result-details">
                <div>
                  <span>Status</span>
                  <strong>{transfer.status || 'Submitted'}</strong>
                </div>

                {transfer.id && (
                  <div>
                    <span>Transfer ID</span>
                    <strong className="result-id">{transfer.id}</strong>
                  </div>
                )}
              </div>

              <p className="muted">{outcome.text}</p>
            </div>
          </section>
        )
      })()}
    </main>
  )
}

export default Transfers
