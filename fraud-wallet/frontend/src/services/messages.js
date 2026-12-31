// Plain-language text for the codes the backend sends back.
// The backend answers errors as RFC 9457 problem details: { title, detail, code }.

const FAILURES = {
  INSUFFICIENT_FUNDS: 'The sending account does not have enough money.',
  ACCOUNT_NOT_ACTIVE:
    'An account in this transfer is frozen or closed, so the money cannot move.',
  ACCOUNT_NOT_FOUND: 'One of the accounts does not exist.',
  FRAUD_BLOCKED: 'The transfer was blocked by the fraud rules.',
  REJECTED_BY_ANALYST: 'A fraud analyst reviewed this transfer and rejected it.',
}

const ERRORS = {
  ...FAILURES,
  CASE_ALREADY_DECIDED: 'This case was already decided.',
  TRANSFER_NOT_HELD: 'This transfer is no longer waiting for review.',
}

/** Explains a transfer's failureCode. Unknown codes are shown as they are. */
export function describeFailure(code) {
  if (!code) return ''
  return FAILURES[code] || code
}

/** Message for an error thrown by the api client. */
export function describeError(error, fallback = 'Something went wrong.') {
  if (!error) return fallback
  if (error.code && ERRORS[error.code]) return ERRORS[error.code]
  if (error.status === 429) return 'Too many requests. Please wait a moment and try again.'
  if (error.status === 403) return 'You are not allowed to do this.'
  return error.message || fallback
}
