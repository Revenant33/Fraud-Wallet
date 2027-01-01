import { useCallback, useEffect, useState } from 'react'
import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Legend,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'

import { api } from '../services/api.js'
import { describeError } from '../services/messages.js'
import {
  formatDay,
  formatNumber,
  formatRatio,
  formatScore,
  shortId,
} from '../services/format.js'

// Chart colours follow the theme (styles/theme.css).
const COLORS = {
  rules: '#fbbf24',
  model: '#8b5cf6',
  open: '#fbbf24',
  dismissed: '#a78bfa',
  fraud: '#fb7185',
  grid: '#302b46',
  axis: '#9691aa',
  low: '#6d3edb',
}

const TOOLTIP_STYLE = {
  background: '#1b1a2b',
  border: '1px solid #302b46',
  borderRadius: 8,
  color: '#e5e1f5',
  fontSize: 13,
}

function Kpi({ label, value, note }) {
  return (
    <div className="kpi-card">
      <span className="kpi-label">{label}</span>
      <strong className="kpi-value">{value}</strong>
      <span className="kpi-note">{note}</span>
    </div>
  )
}

function ChartCard({ title, subtitle, children, wide }) {
  return (
    <section className={`chart-card ${wide ? 'wide' : ''}`}>
      <h3>{title}</h3>
      {subtitle && <p className="chart-sub">{subtitle}</p>}
      {children}
    </section>
  )
}

function Empty({ children }) {
  return <div className="chart-empty">{children}</div>
}

function ModelPanel({ model, error }) {
  if (error) {
    return (
      <section className="chart-card wide">
        <h3>Model evaluation</h3>
        <Empty>
          The model information is not available right now ({error}). Scoring is not affected.
        </Empty>
      </section>
    )
  }

  if (!model) return null

  const metrics = model.metrics || {}
  const thresholds = metrics.at_threshold || []

  return (
    <section className="chart-card wide">
      <h3>Model evaluation</h3>
      <p className="chart-sub">
        {model.type} · version <strong>{model.modelVersion}</strong>
      </p>

      <div className="banner-warning">
        <strong>Offline evaluation on synthetic data.</strong> These results come from a held-out part
        of simulated transfers. They are not live performance and do not prove real-world accuracy.
      </div>

      <div className="metric-row">
        <div className="metric">
          <span>ROC AUC</span>
          <strong>{metrics.roc_auc ?? '—'}</strong>
        </div>
        <div className="metric">
          <span>Average precision (PR AUC)</span>
          <strong>{metrics.average_precision ?? '—'}</strong>
        </div>
        <div className="metric">
          <span>Test set</span>
          <strong>{formatNumber(metrics.test_transfers)}</strong>
          <small>{formatNumber(metrics.test_fraud)} fraudulent</small>
        </div>
        <div className="metric">
          <span>Training set</span>
          <strong>{formatNumber(metrics.train_transfers)}</strong>
          <small>{formatNumber(metrics.train_fraud)} fraudulent</small>
        </div>
      </div>

      {thresholds.length > 0 && (
        <div className="table-scroll">
          <table className="data-table">
            <thead>
              <tr>
                <th>Threshold</th>
                <th>Flagged</th>
                <th>Caught fraud</th>
                <th>False alarms</th>
                <th>Missed fraud</th>
                <th>Precision</th>
                <th>Recall</th>
              </tr>
            </thead>
            <tbody>
              {thresholds.map((row) => (
                <tr key={row.threshold}>
                  <td>{row.threshold}</td>
                  <td>{formatNumber(row.flagged)}</td>
                  <td>{formatNumber(row.caught)}</td>
                  <td>{formatNumber(row.false_alarms)}</td>
                  <td>{formatNumber(row.missed)}</td>
                  <td>{formatRatio(row.precision)}</td>
                  <td>{formatRatio(row.recall)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <p className="chart-sub">
        Precision is the share of flagged transfers that were fraud; recall is the share of all fraud that
        was flagged. The case threshold in production is a model score of 0.80.
        {metrics.benchmark_gradient_boosting_roc_auc != null &&
          ` A gradient-boosting benchmark reached ROC AUC ${metrics.benchmark_gradient_boosting_roc_auc} (not deployed).`}
      </p>
    </section>
  )
}

function AnalystDashboard() {
  const [days, setDays] = useState(30)
  const [analytics, setAnalytics] = useState(null)
  const [model, setModel] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [modelError, setModelError] = useState('')

  const load = useCallback(async () => {
    setLoading(true)
    setError('')
    setModelError('')

    // The model panel must not break the rest of the dashboard, so the two calls are independent.
    const [analyticsResult, modelResult] = await Promise.allSettled([
      api.get(`/review/analytics?days=${days}`),
      api.get('/review/model'),
    ])

    if (analyticsResult.status === 'fulfilled') {
      setAnalytics(analyticsResult.value)
    } else {
      setAnalytics(null)
      setError(describeError(analyticsResult.reason, 'Could not load the analytics.'))
    }

    if (modelResult.status === 'fulfilled') {
      setModel(modelResult.value)
    } else {
      setModel(null)
      setModelError(describeError(modelResult.reason, 'unavailable'))
    }

    setLoading(false)
  }, [days])

  useEffect(() => {
    load()
  }, [load])

  const cases = analytics?.cases
  const decisions = analytics?.decisions
  const modelCases = analytics?.model
  const scoring = analytics?.scoring

  const daily = (analytics?.daily || []).map((day) => ({
    ...day,
    label: formatDay(day.date),
  }))

  const statusData = cases
    ? [
        { name: 'Open', value: cases.open, color: COLORS.open },
        { name: 'Dismissed', value: cases.dismissed, color: COLORS.dismissed },
        { name: 'Confirmed fraud', value: cases.confirmedFraud, color: COLORS.fraud },
      ].filter((slice) => slice.value > 0)
    : []

  const caseThreshold = Number(modelCases?.caseThreshold ?? 0.8)
  const histogram = (scoring?.histogram || []).map((bucket) => ({
    label: `${bucket.from.toFixed(1)}–${bucket.to.toFixed(1)}`,
    count: bucket.count,
    flagged: bucket.from >= caseThreshold - 1e-9,
  }))

  return (
    <main className="accounts-page dashboard-page analyst-dashboard">
      <div className="page-heading">
        <div>
          <p className="eyebrow">FRAUD ANALYTICS</p>
          <h2>Analyst dashboard</h2>
          <p className="muted">
            Figures are computed from stored cases and scores. Dismissed and confirmed are analyst
            decisions, not verified ground truth.
          </p>
        </div>

        <div className="dashboard-controls">
          <label htmlFor="days" className="sr-only">
            Period
          </label>
          <select id="days" value={days} onChange={(event) => setDays(Number(event.target.value))}>
            <option value={7}>Last 7 days</option>
            <option value={30}>Last 30 days</option>
            <option value={90}>Last 90 days</option>
          </select>
          <button className="secondary-button" onClick={load} disabled={loading}>
            {loading ? 'Loading...' : '↻ Refresh'}
          </button>
        </div>
      </div>

      {error && <div className="alert error">{error}</div>}

      {loading && !analytics && <p className="muted">Loading analytics...</p>}

      {analytics && (
        <>
          <div className="kpi-grid">
            <Kpi label="Total cases" value={formatNumber(cases.total)} note={`created in the last ${analytics.period.days} days`} />
            <Kpi label="Open" value={formatNumber(cases.open)} note="awaiting an analyst" />
            <Kpi label="Confirmed fraud" value={formatNumber(cases.confirmedFraud)} note="analyst decisions" />
            <Kpi label="Dismissed" value={formatNumber(cases.dismissed)} note="analyst decisions" />
            <Kpi label="Detected by rules" value={formatNumber(cases.rules)} note="held before the money moved" />
            <Kpi label="Detected by the model" value={formatNumber(cases.model)} note="flagged after completion" />
            <Kpi
              label="Average AI score"
              value={formatScore(modelCases.averageScore)}
              note={`${formatNumber(modelCases.scoredCases)} AI-scored cases`}
            />
            <Kpi
              label="High-risk cases"
              value={formatNumber(modelCases.highRiskCases)}
              note={`score ≥ ${formatScore(modelCases.highRiskThreshold)}`}
            />
          </div>

          <div className="chart-grid">
            <ChartCard title="New cases per day" subtitle="Split by who detected them" wide>
              {cases.total === 0 ? (
                <Empty>No cases in this period.</Empty>
              ) : (
                <ResponsiveContainer width="100%" height={260}>
                  <BarChart data={daily} margin={{ top: 8, right: 8, left: -16, bottom: 0 }}>
                    <CartesianGrid stroke={COLORS.grid} vertical={false} />
                    <XAxis dataKey="label" stroke={COLORS.axis} fontSize={12} minTickGap={18} />
                    <YAxis stroke={COLORS.axis} fontSize={12} allowDecimals={false} />
                    <Tooltip contentStyle={TOOLTIP_STYLE} cursor={{ fill: '#ffffff0d' }} />
                    <Legend />
                    <Bar dataKey="rules" name="Rules" stackId="cases" fill={COLORS.rules} />
                    <Bar dataKey="model" name="AI model" stackId="cases" fill={COLORS.model} />
                  </BarChart>
                </ResponsiveContainer>
              )}
            </ChartCard>

            <ChartCard title="Case status" subtitle="Where the cases stand now">
              {statusData.length === 0 ? (
                <Empty>No cases in this period.</Empty>
              ) : (
                <ResponsiveContainer width="100%" height={260}>
                  <PieChart>
                    <Pie
                      data={statusData}
                      dataKey="value"
                      nameKey="name"
                      innerRadius={55}
                      outerRadius={90}
                      paddingAngle={2}
                      stroke="none"
                    >
                      {statusData.map((slice) => (
                        <Cell key={slice.name} fill={slice.color} />
                      ))}
                    </Pie>
                    <Tooltip contentStyle={TOOLTIP_STYLE} />
                    <Legend />
                  </PieChart>
                </ResponsiveContainer>
              )}
            </ChartCard>

            <ChartCard
              title="Score distribution"
              subtitle={`All ${formatNumber(scoring.transfersScored)} transfers the model scored in this period; ${formatNumber(scoring.flaggedAtCaseThreshold)} at or above ${caseThreshold.toFixed(2)} (red).`}
            >
              {scoring.transfersScored === 0 ? (
                <Empty>No transfers scored in this period.</Empty>
              ) : (
                <ResponsiveContainer width="100%" height={260}>
                  <BarChart data={histogram} margin={{ top: 8, right: 8, left: -16, bottom: 0 }}>
                    <CartesianGrid stroke={COLORS.grid} vertical={false} />
                    <XAxis dataKey="label" stroke={COLORS.axis} fontSize={11} interval={0} angle={-30} textAnchor="end" height={50} />
                    <YAxis stroke={COLORS.axis} fontSize={12} allowDecimals={false} />
                    <Tooltip contentStyle={TOOLTIP_STYLE} cursor={{ fill: '#ffffff0d' }} />
                    <Bar dataKey="count" name="Transfers">
                      {histogram.map((bucket) => (
                        <Cell key={bucket.label} fill={bucket.flagged ? COLORS.fraud : COLORS.low} />
                      ))}
                    </Bar>
                  </BarChart>
                </ResponsiveContainer>
              )}
            </ChartCard>

            <ChartCard
              title="Analyst decisions"
              subtitle="What analysts did with the cases created in this period"
              wide
            >
              {decisions.decided === 0 ? (
                <Empty>No decisions yet in this period.</Empty>
              ) : (
                <>
                  <div className="metric-row">
                    <div className="metric">
                      <span>Decided</span>
                      <strong>{formatNumber(decisions.decided)}</strong>
                    </div>
                    <div className="metric">
                      <span>Confirmed as fraud</span>
                      <strong>{formatRatio(decisions.confirmedShare)}</strong>
                      <small>of the decided cases</small>
                    </div>
                    <div className="metric">
                      <span>Average time to decide</span>
                      <strong>
                        {decisions.averageMinutesToDecision == null
                          ? '—'
                          : `${decisions.averageMinutesToDecision.toFixed(1)} min`}
                      </strong>
                    </div>
                  </div>

                  <div className="table-scroll">
                    <table className="data-table">
                      <thead>
                        <tr>
                          <th>Analyst</th>
                          <th>Dismissed</th>
                          <th>Confirmed fraud</th>
                        </tr>
                      </thead>
                      <tbody>
                        {decisions.byAnalyst.map((row) => (
                          <tr key={row.analystId}>
                            <td title={row.analystId}>{shortId(row.analystId)}</td>
                            <td>{row.dismissed}</td>
                            <td>{row.confirmedFraud}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </>
              )}
            </ChartCard>

            <ModelPanel model={model} error={modelError} />
          </div>
        </>
      )}

    </main>
  )
}

export default AnalystDashboard
