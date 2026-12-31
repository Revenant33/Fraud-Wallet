import keycloak from './auth.js'

const API_BASE_URL = '/api'

/** An error from the backend. `status` is the HTTP status, `code` the machine-readable business code. */
export class ApiError extends Error {
  constructor(message, { status, code } = {}) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

async function request(endpoint, options = {}) {
  try {
    // Refresh the token if it expires within the next 30 seconds.
    // If that fails the session is over: send the user back to the login page.
    if (keycloak.authenticated) {
      try {
        await keycloak.updateToken(30)
      } catch {
        keycloak.login()
        throw new ApiError('Your session expired. Redirecting to login...', {
          status: 401,
        })
      }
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
      if (response.status === 401) {
        keycloak.login()
      }
      // The backend sends problem details: "detail" is the sentence, "code" the business code.
      throw new ApiError(
        data?.detail || data?.title || data?.message || `Request failed: ${response.status}`,
        { status: response.status, code: data?.code },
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
