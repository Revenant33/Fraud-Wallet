# Fraud Wallet frontend

React and TypeScript customer workspace for the Fraud Wallet API.

## Local preview

Use Node.js 24 or newer and npm.

~~~sh
cd frontend
npm ci
npm run dev
~~~

Open [the local demo](http://localhost:5173/?demo=1) for sample data without a backend.
Demo changes last until the page is reloaded. No demo data is sent to the API.

## Connect to the backend

Start the repository's Docker Compose stack using the root README instructions.
Then open [the customer workspace](http://localhost:5173/) and sign in through
Keycloak. The Keycloak client is `fraud-wallet-web` in the `fraud-wallet` realm.
The Vite development server proxies `/api` to `http://localhost:8080`.
Keycloak defaults to `http://localhost:8180`. Set `VITE_KEYCLOAK_URL` in a local
`.env.local` if its address differs. Keep secrets out of frontend environment files.

The UI uses the access token for API requests. Account ownership is enforced by
the backend. A transfer requires a destination account UUID. A retry with identical
details reuses the saved idempotency key after an uncertain network failure.
The account opening balance is a school-demo funding shortcut provided by the API.

## Checks

~~~sh
npm test
npm run build
~~~

The current interface covers customer accounts, transfers and history. Fraud
decisions, alerts and analyst review require the planned fraud-service API and
are not connected yet. The local demo is a preview of the customer screens.
