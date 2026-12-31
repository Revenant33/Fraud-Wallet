
import {
  BrowserRouter,
  Navigate,
  NavLink,
  Route,
  Routes,
} from 'react-router-dom'

import { login, logout } from './services/auth.js'
import keycloak from './services/auth.js'

import Accounts from './pages/Accounts.jsx'
import Transfers from './pages/Transfers.jsx'
import Transactions from './pages/Transactions.jsx'
import FraudReview from './pages/FraudReview'

function Sidebar({ isAnalyst }) {
  const username = keycloak.tokenParsed?.preferred_username || 'User'

  const customerItems = [
    { path: '/accounts', icon: '▦', label: 'Dashboard' },
    { path: '/transfers', icon: '⇄', label: 'Transfers' },
    { path: '/transactions', icon: '↗', label: 'Transactions' },
  ]

  const analystItems = [
    { path: '/review', icon: '⌕', label: 'Fraud Review' },
  ]

  const navItems = isAnalyst ? analystItems : customerItems

  return (
    <aside className="sidebar">
      <div className="sidebar-brand">
        <div className="brand-icon">FW</div>
        <div>
          <h2>Fraud Wallet</h2>
          <span>Digital Banking</span>
        </div>
      </div>

      <div className="sidebar-section-label">MENU</div>

      <nav className="sidebar-nav">
        {navItems.map((item) => (
          <NavLink
            key={item.path}
            to={item.path}
            className={({ isActive }) =>
              `sidebar-link ${isActive ? 'active' : ''}`
            }
          >
            <span className="sidebar-icon">{item.icon}</span>
            <span>{item.label}</span>
          </NavLink>
        ))}
      </nav>

      <div className="sidebar-footer">
        <div className="sidebar-user">
          <div className="user-avatar">
            {username.charAt(0).toUpperCase()}
          </div>
          <div className="user-info">
            <strong>{username}</strong>
            <span>{isAnalyst ? 'Fraud Analyst' : 'Wallet Customer'}</span>
          </div>
        </div>

        <button className="logout-button" onClick={logout}>
          <span>↪</span> Logout
        </button>
      </div>
    </aside>
  )
}

function App({ authenticated }) {
  if (!authenticated) {
    return (
      <main className="login-page">
        <div className="login-card">
          <p className="eyebrow">DIGITAL BANKING</p>
          <h1>Fraud Wallet</h1>
          <p className="muted">
            A smarter way to manage your money.
          </p>
          <button onClick={login}>Login with Keycloak</button>
        </div>
      </main>
    )
  }

  const roles = keycloak.tokenParsed?.realm_access?.roles || []
  const isAnalyst = roles.includes('analyst')

  return (
    <BrowserRouter>
      <div className="app-shell">
        <Sidebar isAnalyst={isAnalyst} />

        <div className="main-content">
          {isAnalyst ? (
            <Routes>
              <Route path="/review" element={<FraudReview />} />
              <Route path="*" element={<Navigate to="/review" replace />} />
            </Routes>
          ) : (
            <Routes>
              <Route path="/" element={<Navigate to="/accounts" replace />} />
              <Route path="/accounts" element={<Accounts />} />
              <Route path="/transfers" element={<Transfers />} />
              <Route path="/transactions" element={<Transactions />} />
              <Route path="*" element={<Navigate to="/accounts" replace />} />
            </Routes>
          )}
        </div>
      </div>
    </BrowserRouter>
  )
}

export default App
