
import { useEffect, useState } from 'react'
import { api } from '../services/api'
import { describeError } from '../services/messages.js'

// What each button does depends on who raised the case (see docs/review-queue.md and docs/account-freeze.md).
const ACTIONS = {
  RULES: {
    approve: {
      label: 'Release transfer',
      confirm: 'Release this held transfer? The money will move to the recipient.',
    },
    reject: {
      label: 'Cancel transfer',
      confirm: 'Cancel this held transfer? It will fail and no money will move.',
    },
    hint: 'The rules held this transfer before any money moved. Release it to let it through, or cancel it.',
  },
  MODEL: {
    approve: {
      label: 'False alarm',
      confirm:
        'Mark this as a false alarm? The transfer already completed. If the sender\'s account was frozen because of it, the account will be unfrozen.',
    },
    reject: {
      label: 'Confirm fraud',
      confirm:
        'Confirm this as fraud? The sender\'s and the recipient\'s accounts will be frozen.',
    },
    hint: 'The model flagged this transfer after it completed. A false alarm lifts any freeze; confirming fraud freezes both accounts. The money is not returned automatically.',
  },
}

function actionsFor(source) {
  return ACTIONS[source] || ACTIONS.RULES
}

function FraudReview() {
  const [cases, setCases] = useState([])
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [actionError, setActionError] = useState('')
  const [processingId, setProcessingId] = useState(null)

  async function loadCases() {
    try {
      setLoading(true)
      setError('')

      const data = await api.get('/review/cases?status=OPEN&size=50')
      // The API answers a page ({ content, totalElements, ... }); an older plain list is still accepted.
      setCases(Array.isArray(data) ? data : data?.content ?? [])
    } catch (err) {
      console.error('Failed to load fraud cases:', err)
      setError(describeError(err, 'Unable to load fraud cases.'))
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadCases()
  }, [])

  async function handleDecision(fraudCase, decision) {
    const caseId = fraudCase.id
    const confirmed = window.confirm(actionsFor(fraudCase.source)[decision].confirm)

    if (!confirmed) return

    try {
      setProcessingId(caseId)
      setActionError('')

      await api.post(`/review/cases/${caseId}/${decision}`, {})

      setCases((previousCases) =>
        previousCases.filter((item) => item.id !== caseId),
      )
    } catch (err) {
      console.error(`Failed to ${decision} case:`, err)
      setActionError(describeError(err, `Unable to ${decision} this case.`))
      if (err.code === 'CASE_ALREADY_DECIDED') {
        // A colleague decided it first: it is no longer open.
        setCases((previousCases) => previousCases.filter((item) => item.id !== caseId))
      }
    } finally {
      setProcessingId(null)
    }
  }

  function formatDate(date) {
    if (!date) return 'Unknown date'

    const parsedDate = new Date(date)

    if (Number.isNaN(parsedDate.getTime())) return date

    return parsedDate.toLocaleString()
  }

  function formatScore(score) {
    if (score === null || score === undefined) return 'Not available'

    return `${(score * 100).toFixed(1)}%`
  }

  function getSourceLabel(source) {
    if (source === 'RULES') return 'Rules-based detection'
    if (source === 'MODEL') return 'AI model detection'

    return source || 'Unknown detection source'
  }

  function getRiskLabel(score) {
    if (score === null || score === undefined) {
      return 'No AI score'
    }

    if (score >= 0.95) return 'High risk'
    if (score >= 0.8) return 'Elevated risk'

    return 'Lower risk'
  }

  const scoredCases = cases.filter(
    (item) => typeof item.score === 'number',
  )

  const rulesCases = cases.filter(
    (item) => item.source === 'RULES',
  )

  const highRiskCases = scoredCases.filter(
    (item) => item.score >= 0.95,
  )

  const averageScore =
    scoredCases.length > 0
      ? scoredCases.reduce((total, item) => total + item.score, 0) /
        scoredCases.length
      : null

  return (
    <div className="page-container">
      <div className="page-header">
        <div>
          <h1>Fraud Review</h1>
          <p>Monitor suspicious transactions and review detection results.</p>
        </div>

        <button onClick={loadCases} disabled={loading}>
          {loading ? 'Loading...' : 'Refresh'}
        </button>
      </div>

      {actionError && (
        <div className="error-message">{actionError}</div>
      )}

      {error && (
        <div className="error-message">{error}</div>
      )}

      {!error && (
        <>
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))',
              gap: '18px',
              marginBottom: '28px',
            }}
          >
            <div className="card">
              <p className="muted">Open cases</p>
              <h2 style={{ fontSize: '30px', margin: '8px 0' }}>
                {cases.length}
              </h2>
              <p className="muted">Awaiting analyst decisions</p>
            </div>

            <div className="card">
              <p className="muted">Rules-based cases</p>
              <h2 style={{ fontSize: '30px', margin: '8px 0' }}>
                {rulesCases.length}
              </h2>
              <p className="muted">Flagged by predefined rules</p>
            </div>

            <div className="card">
              <p className="muted">AI-scored cases</p>
              <h2 style={{ fontSize: '30px', margin: '8px 0' }}>
                {scoredCases.length}
              </h2>
              <p className="muted">Cases with an available model score</p>
            </div>

            <div className="card">
              <p className="muted">Average AI risk score</p>
              <h2 style={{ fontSize: '30px', margin: '8px 0' }}>
                {averageScore === null
                  ? '—'
                  : formatScore(averageScore)}
              </h2>
              <p className="muted">
                {highRiskCases.length} high-risk scored cases
              </p>
            </div>
          </div>

          <div className="card" style={{ marginBottom: '24px' }}>
            <div
              style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: '16px',
                flexWrap: 'wrap',
              }}
            >
              <div>
                <h2>Pending Review</h2>
                <p>Transactions requiring an analyst decision.</p>
              </div>

              <span
                style={{
                  background: '#3b2861',
                  color: '#c4b5fd',
                  padding: '8px 14px',
                  borderRadius: '20px',
                  fontWeight: '600',
                }}
              >
                {cases.length} Pending
              </span>
            </div>
          </div>

          {loading ? (
            <p>Loading fraud cases...</p>
          ) : cases.length === 0 ? (
            <div className="card">
              <h2>No open cases</h2>
              <p>There are currently no transactions waiting for review.</p>
            </div>
          ) : (
            <div style={{ display: 'grid', gap: '18px' }}>
              {cases.map((fraudCase) => (
                <div
                  className="card"
                  key={fraudCase.id}
                  style={{ padding: '24px' }}
                >
                  <div
                    style={{
                      display: 'flex',
                      justifyContent: 'space-between',
                      alignItems: 'flex-start',
                      gap: '16px',
                      flexWrap: 'wrap',
                    }}
                  >
                    <div>
                      <h2 style={{ marginBottom: '8px' }}>
                        Suspicious Transaction
                      </h2>

                      <p className="muted">
                        Case ID: {fraudCase.id}
                      </p>

                      <p className="muted">
                        Transfer ID: {fraudCase.transferId}
                      </p>
                    </div>

                    <span
                      style={{
                        background: '#3b2861',
                        color: '#c4b5fd',
                        padding: '7px 12px',
                        borderRadius: '20px',
                        fontWeight: '600',
                      }}
                    >
                      {fraudCase.status}
                    </span>
                  </div>

                  <div
                    style={{
                      display: 'grid',
                      gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))',
                      gap: '16px',
                      margin: '22px 0',
                    }}
                  >
                    <div>
                      <p className="muted">Detection source</p>
                      <strong>{getSourceLabel(fraudCase.source)}</strong>
                    </div>

                    <div>
                      <p className="muted">AI risk score</p>
                      <strong>{formatScore(fraudCase.score)}</strong>
                    </div>

                    <div>
                      <p className="muted">Risk classification</p>
                      <strong>{getRiskLabel(fraudCase.score)}</strong>
                    </div>

                    <div>
                      <p className="muted">Detected at</p>
                      <strong>{formatDate(fraudCase.createdAt)}</strong>
                    </div>
                  </div>

                  <div
                    style={{
                      background: '#151422',
                      border: '1px solid #302b46',
                      borderRadius: '10px',
                      padding: '16px',
                      marginBottom: '20px',
                    }}
                  >
                    <p className="muted" style={{ marginBottom: '8px' }}>
                      Detection explanation
                    </p>

                    <p>{fraudCase.summary || 'No explanation provided.'}</p>
                    <p className="muted" style={{ marginTop: '10px', fontSize: '13px' }}>
                      {actionsFor(fraudCase.source).hint}
                    </p>
                  </div>

                  <div
                    style={{
                      display: 'flex',
                      justifyContent: 'flex-end',
                      gap: '12px',
                      flexWrap: 'wrap',
                    }}
                  >
                    <button
                      onClick={() =>
                        handleDecision(fraudCase, 'reject')
                      }
                      disabled={processingId !== null}
                      style={{
                        background: '#7f1d35',
                        color: '#fecdd3',
                      }}
                    >
                      {processingId === fraudCase.id
                        ? 'Processing...'
                        : actionsFor(fraudCase.source).reject.label}
                    </button>

                    <button
                      onClick={() =>
                        handleDecision(fraudCase, 'approve')
                      }
                      disabled={processingId !== null}
                    >
                      {processingId === fraudCase.id
                        ? 'Processing...'
                        : actionsFor(fraudCase.source).approve.label}
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </>
      )}
    </div>
  )
}

export default FraudReview
