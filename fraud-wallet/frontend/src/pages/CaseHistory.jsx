import { useCallback, useEffect, useState } from 'react'

import { api } from '../services/api.js'
import { describeError } from '../services/messages.js'
import {
  formatDateTime,
  formatScore,
  shortId,
  SOURCE_LABELS,
  STATUS_LABELS,
} from '../services/format.js'

const PAGE_SIZE = 20
const NO_FILTERS = { status: '', source: '', from: '', to: '' }

const STATUS_CLASS = {
  OPEN: 'tag-open',
  DISMISSED: 'tag-dismissed',
  CONFIRMED_FRAUD: 'tag-fraud',
}

function CaseHistory() {
  const [filters, setFilters] = useState(NO_FILTERS)
  const [page, setPage] = useState(0)
  const [result, setResult] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    setLoading(true)
    setError('')

    const query = new URLSearchParams({ page: String(page), size: String(PAGE_SIZE) })
    Object.entries(filters).forEach(([key, value]) => {
      if (value) query.set(key, value)
    })

    try {
      setResult(await api.get(`/review/cases?${query.toString()}`))
    } catch (err) {
      setResult(null)
      setError(describeError(err, 'Could not load the cases.'))
    } finally {
      setLoading(false)
    }
  }, [filters, page])

  useEffect(() => {
    load()
  }, [load])

  function changeFilter(key, value) {
    setFilters((previous) => ({ ...previous, [key]: value }))
    setPage(0) // a new filter starts again from the first page
  }

  const cases = result?.content ?? []
  const totalPages = result?.totalPages ?? 0
  const hasFilters = Object.values(filters).some(Boolean)

  return (
    <main className="accounts-page dashboard-page case-history">
      <div className="page-heading">
        <div>
          <p className="eyebrow">AUDIT TRAIL</p>
          <h2>Case history</h2>
          <p className="muted">
            Every case is kept after it is decided. Dismissed and confirmed fraud are analyst decisions,
            not verified ground truth.
          </p>
        </div>

        <button className="secondary-button" onClick={load} disabled={loading}>
          {loading ? 'Loading...' : '↻ Refresh'}
        </button>
      </div>

      <div className="filter-bar">
        <div className="filter-field">
          <label htmlFor="statusFilter">Status</label>
          <select
            id="statusFilter"
            value={filters.status}
            onChange={(event) => changeFilter('status', event.target.value)}
          >
            <option value="">All statuses</option>
            <option value="OPEN">Open</option>
            <option value="DISMISSED">Dismissed</option>
            <option value="CONFIRMED_FRAUD">Confirmed fraud</option>
          </select>
        </div>

        <div className="filter-field">
          <label htmlFor="sourceFilter">Detected by</label>
          <select
            id="sourceFilter"
            value={filters.source}
            onChange={(event) => changeFilter('source', event.target.value)}
          >
            <option value="">Rules and model</option>
            <option value="RULES">Rules</option>
            <option value="MODEL">AI model</option>
          </select>
        </div>

        <div className="filter-field">
          <label htmlFor="fromFilter">From</label>
          <input
            id="fromFilter"
            type="date"
            value={filters.from}
            max={filters.to || undefined}
            onChange={(event) => changeFilter('from', event.target.value)}
          />
        </div>

        <div className="filter-field">
          <label htmlFor="toFilter">To</label>
          <input
            id="toFilter"
            type="date"
            value={filters.to}
            min={filters.from || undefined}
            onChange={(event) => changeFilter('to', event.target.value)}
          />
        </div>

        {hasFilters && (
          <button
            className="secondary-button"
            onClick={() => {
              setFilters(NO_FILTERS)
              setPage(0)
            }}
          >
            Clear filters
          </button>
        )}
      </div>

      {error && <div className="alert error">{error}</div>}

      {!error && (
        <section className="chart-card">
          {loading && !result ? (
            <p className="muted">Loading cases...</p>
          ) : cases.length === 0 ? (
            <div className="chart-empty">No cases match these filters.</div>
          ) : (
            <div className="table-scroll">
              <table className="data-table history-table">
                <thead>
                  <tr>
                    <th>Detected</th>
                    <th>By</th>
                    <th>AI score</th>
                    <th>Status</th>
                    <th>Explanation</th>
                    <th>Decision</th>
                  </tr>
                </thead>
                <tbody>
                  {cases.map((item) => (
                    <tr key={item.id}>
                      <td>{formatDateTime(item.createdAt)}</td>
                      <td>
                        <span className={`tag ${item.source === 'RULES' ? 'tag-rules' : 'tag-model'}`}>
                          {SOURCE_LABELS[item.source] || item.source}
                        </span>
                      </td>
                      <td>{formatScore(item.score)}</td>
                      <td>
                        <span className={`tag ${STATUS_CLASS[item.status] || ''}`}>
                          {STATUS_LABELS[item.status] || item.status}
                        </span>
                      </td>
                      <td className="summary-cell">
                        <span title={item.summary}>{item.summary}</span>
                        <small>
                          Transfer {shortId(item.transferId)}
                          {item.modelVersion ? ` · ${item.modelVersion}` : ''}
                        </small>
                      </td>
                      <td>
                        {item.decidedAt ? (
                          <>
                            {formatDateTime(item.decidedAt)}
                            <small className="block" title={item.decidedBy}>
                              by {shortId(item.decidedBy)}
                            </small>
                          </>
                        ) : (
                          <span className="muted">Not decided</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {result && (
            <div className="pager">
              <span className="muted">
                {result.totalElements} {result.totalElements === 1 ? 'case' : 'cases'}
                {totalPages > 0 && ` · page ${result.page + 1} of ${totalPages}`}
              </span>
              <div>
                <button
                  className="secondary-button"
                  onClick={() => setPage((current) => Math.max(0, current - 1))}
                  disabled={loading || page === 0}
                >
                  ← Previous
                </button>
                <button
                  className="secondary-button"
                  onClick={() => setPage((current) => current + 1)}
                  disabled={loading || page + 1 >= totalPages}
                >
                  Next →
                </button>
              </div>
            </div>
          )}
        </section>
      )}
    </main>
  )
}

export default CaseHistory
