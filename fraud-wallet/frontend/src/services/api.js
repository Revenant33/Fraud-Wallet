
import keycloak from './auth.js'

const API_BASE_URL = '/api'

async function request(endpoint, options = {}) {
  try {
    // Refresh token if it expires within the next 30 seconds.
    if (keycloak.authenticated) {
      await keycloak.updateToken(30)
    }

    const response = await fetch(`${API_BASE_URL}${endpoint}`, {
      ...options,
      headers: {
        'Content-Type': 'application/json',
        ...options.headers,
        ...(keycloak.token && {
          Authorization: `Bearer ${keycloak.token}`,
        }),
      },
    })

    const data = await response.json().catch(() => null)

    if (!response.ok) {
      throw new Error(
        data?.message || `Request failed: ${response.status}`,
      )
    }

    return data
  } catch (error) {
    console.error('API request failed:', error)
    throw error
  }
}

export const api = {
  get: (endpoint) => request(endpoint),

  post: (endpoint, body, headers = {}) =>
    request(endpoint, {
      method: 'POST',
      body: JSON.stringify(body),
      headers,
    }),
}
