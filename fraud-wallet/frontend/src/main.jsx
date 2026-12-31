
import React from 'react'
import ReactDOM from 'react-dom/client'
import App from './App.jsx'
import { initKeycloak } from './services/auth.js'
import './styles/index.css'

initKeycloak()
  .then((authenticated) => {
    ReactDOM.createRoot(document.getElementById('root')).render(
      <React.StrictMode>
        <App authenticated={authenticated} />
      </React.StrictMode>,
    )
  })
  .catch((error) => {
    console.error('Keycloak initialization failed:', error)
    document.getElementById('root').innerText =
      'Unable to connect to the authentication server.'
  })
