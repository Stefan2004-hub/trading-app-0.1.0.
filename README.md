# Trading App

A full-stack trading operations platform for tracking transactions, defining buy/sell strategies, monitoring portfolio performance, and generating market/strategy alerts.

This repository contains:
- A Java/Spring Boot backend API with JWT and Google OAuth support
- A React + TypeScript frontend (Vite) for authenticated workflows
- PostgreSQL schema migrations managed with Flyway

## Key Capabilities
- Authentication: email/password login, JWT access/refresh flow, Google OAuth entry/callback
- Portfolio operations: buy/sell transaction tracking, open-position summaries, portfolio performance
- Strategy management: buy/sell strategy CRUD and strategy alert generation/acknowledgement
- Market intelligence: market alert scan/view/delete flows
- Reference data: assets and exchanges lookup management
- Historical and spot price support: historical refresh endpoints and live spot-price queries
- Operational tooling: SQL backup endpoint and maintenance ping toggles

## Tech Stack
- Backend: Java 17, Spring Boot 3.4, Spring Security, Spring Data JPA, Flyway
- Database: PostgreSQL
- Auth/Security: JWT (`jjwt`), OAuth2 client (Google)
- Frontend: React 18, TypeScript, Redux Toolkit, React Router, Vite
- Deployment artifacts: Dockerfile (backend), Render config (`render.yaml`), Vercel config (`frontend/vercel.json`)

## Architecture Overview
- Frontend (`frontend/`): SPA for authenticated user workflows
- Backend (`src/main/java`): REST API, domain services, persistence, security
- Database (`src/main/resources/db/migration`): versioned schema migrations
- External market data integrations:
  - CoinGecko (historical sync)
  - Coinbase and Gate.io (spot prices)

## Repository Structure
```text
.
├── src/
│   ├── main/java/com/trading        # API controllers, services, domain, security
│   └── main/resources/db/migration  # Flyway SQL migrations (V1...V18)
├── frontend/                        # React + TypeScript + Vite client app
├── Dockerfile                       # Backend container build
├── render.yaml                      # Render deployment configuration
├── .env.backend.example             # Backend environment template
└── pom.xml                          # Backend build and dependencies
```

## Prerequisites
- Java 17+
- Maven 3.9+
- Node.js 18+ and npm
- PostgreSQL 14+ (local or remote)

## Local Development
### 1) Create a PostgreSQL database
Create a database and user that match the values you will set for `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD`. The example configuration uses a database named `trading_app` and a user named `trading_user`. Flyway applies the schema migrations when the backend starts.

### 2) Backend configuration
Copy the provided template:

```bash
cp .env.backend.example .env.local
```

Edit the root `.env.local` with your database credentials. Replace the sample JWT secret before using the app beyond local development. The backend reads environment variables; copying the file alone does not load it. The root `.env.local` is ignored by Git.

### 3) Frontend configuration
```bash
cd frontend
cp .env.example .env.local
npm ci
```

Adjust `VITE_API_BASE_URL` if your backend is not running on `http://localhost:8080`.

### 4) Run backend
Open a new terminal at the repository root. Load the backend environment file into that shell, then start Spring Boot:

```bash
set -a
source .env.local
set +a
mvn -q -DskipTests spring-boot:run -Dspring-boot.run.profiles=local
```

Default API URL: `http://localhost:8080`

### 5) Run frontend
In another terminal, from `frontend/`:

```bash
npm run dev
```

Default frontend URL: `http://localhost:5173`

## Environment Variables
Use [`.env.backend.example`](./.env.backend.example) and [`frontend/.env.example`](./frontend/.env.example) as starting points. Backend defaults and optional settings are defined in [`application.yml`](./src/main/resources/application.yml).

| Purpose | Variables |
| --- | --- |
| Database and server | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `SERVER_PORT`, `FLYWAY_ENABLED` |
| Authentication | `JWT_SECRET`, `JWT_ACCESS_TOKEN_TTL_MINUTES`, `JWT_REFRESH_TOKEN_TTL_DAYS`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` |
| Browser origins and redirects | `CORS_ALLOWED_ORIGIN`, `APP_FRONTEND_BASE_URL` |
| Market data | `APP_COINGECKO_BASE_URL`, `APP_COINGECKO_API_KEY`, `APP_SPOT_PRICE_*` |
| Frontend | `VITE_API_BASE_URL`, optional `VITE_GOOGLE_AUTH_START_URL` |

Google sign-in requires valid Google OAuth credentials and a redirect URI registered for the backend's `/login/oauth2/code/google` callback. Email/password sign-in can be used without configuring Google sign-in.

## API Overview
Base URL (local): `http://localhost:8080`

- Health/Public
  - `GET /`
  - `GET /health`
  - `GET /api/public/ping`

- Authentication (`/api/auth`)
  - `POST /register`, `POST /login`, `POST /refresh`, `POST /logout`, `GET /me`
  - `GET /oauth2/google`, `GET /oauth2/callback`

- Transactions (`/api/transactions`)
  - `GET /`, `POST /buy`, `POST /sell`, `PUT /{transactionId}`, `PATCH /{transactionId}/net-amount`, `DELETE /{transactionId}`
  - `POST /clean-history` (Excel file response)

- Accumulation Trades (`/api/accumulation-trades`)
  - `GET /`, `GET /grouped-by-asset`, `POST /open`, `POST /close`

- Strategies (`/api/strategies`)
  - Sell: `GET /sell`, `POST /sell`, `DELETE /sell/{id}`
  - Buy: `GET /buy`, `POST /buy`, `DELETE /buy/{id}`
  - Alerts: `GET /alerts`, `POST /alerts/generate`, `POST /alerts/{id}/acknowledge`, `DELETE /alerts/{id}`

- Portfolio (`/api/portfolio`)
  - `GET /summary`, `GET /performance`, `GET /asset-summary`

- Market Alerts (`/api/market-alerts`)
  - `GET /`, `GET /summary`, `POST /scan`, `POST /{id}/view`, `DELETE /`

- Lookup / Reference Data (`/api`)
  - Assets: `GET/POST /assets`, `GET/PUT/DELETE /assets/{assetId}`
  - Exchanges: `GET/POST /exchanges`, `GET/PUT/DELETE /exchanges/{exchangeId}`

- Price Peaks (`/api/price-peaks`)
  - `GET /`, `PUT /{id}`, `DELETE /{id}`

- Spot Prices (`/api/prices`)
  - `GET /spot`

- Historical Data (`/api/historical-data`)
  - `GET /`, `GET /missing-today`, `POST /refresh`, `POST /clean-reset`

- User Preferences (`/api/user-preferences`)
  - `GET /`, `PUT /`

- System/Admin
  - `GET /api/system/sql-backup`
  - `GET /api/admin/ping-status`, `POST /api/admin/toggle-ping`

## Database and Migrations
- Flyway migrations are located in `src/main/resources/db/migration`.
- The app expects a PostgreSQL datasource (`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`).
- The default JDBC URL in `application.yml` points to `trading_app` with `sslmode=require`. For a local database, set `DB_URL` to a URL suitable for that server (the backend template provides one).

## Testing and Build Commands
Backend:
```bash
mvn test
```

Frontend:
```bash
cd frontend
npm run build
```

## Deployment Notes
- Backend Docker image is built via multi-stage `Dockerfile` (Maven build + JRE runtime).
- `render.yaml` defines a Render web service using the Dockerfile and `/health` check.
- Frontend contains `frontend/vercel.json` for Vercel hosting configuration.

## Security Notes
- Replace default/sample JWT and OAuth secrets before any shared/staging/production deployment.
- Restrict `CORS_ALLOWED_ORIGIN` to trusted frontend origins.
- Keep `.env` files out of version control.

## Contributing
Contributions are welcome through pull requests with clear descriptions and reproducible validation steps.

## License
TBD
