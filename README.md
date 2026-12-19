# PayFlow

PayFlow is a demo wallet and transaction platform built to demonstrate idempotent payment processing, double-entry wallet journals, asynchronous Kafka events, transaction recovery, and spending insights. The gateway, transfers, top-ups, and withdrawals are simulated; the application does not move real bank or UPI funds.

## Services

| Service | Port | Owns |
|---|---:|---|
| User Service | 8083 | Authentication, JWT, profiles, roles, phone directory; `payflow_users` |
| Wallet Service | 8084 | AVAILABLE/HOLD wallets, balanced ledger, reserve/settle/release, demo funding; `payflow_wallets` |
| Payment/Transfer Service | 8086 | Idempotency, saga, mock gateway, PayRescue, outbox; `payflow_payments` |
| Transaction Service | 8085 | Kafka-fed history and payment journey; `payflow_transactions` |
| Notification Service | 8081 | In-app notifications and event deduplication; `payflow_notifications` |
| Insights Service | 8082 | Spending read model, limits, daily/monthly/yearly analysis, optional Gemini; `payflow_insights` |
| Compatibility API | 8087 | Auth/profile/recipient REST facade; no payment or wallet database access |

Payment Service commits payment state and an outbox record together. Its publisher sends each event to `payflow.payment.events`, keyed by transaction ID. Transaction, Insights, and Notification use separate consumer groups. Consumer writes deduplicate by event ID; Transaction and Insights ignore stale event sequences. The frontend sends commands to Payment Service and reads history/journeys from Transaction Service.

## Run the project

Use Java 17, Maven 3.9+, Node.js, and Docker Compose.

1. Open the root folder or `pom.xml` in IntelliJ IDEA and select JDK 17.
2. Copy `.env.example` to `.env` and set local secrets. Keep the shared JWT and internal-service tokens identical across services.
3. From the project root, run `docker compose up --build` and wait for the health checks.
4. Open `http://localhost:3000`; register two demo users, add simulated wallet funds, and send a transfer.

For local processes, run the six service applications on the ports above, plus the compatibility API on 8087. Run MySQL and Kafka first and set the environment values from `.env.example`. Vite proxies `/payment-api` to 8086 and `/transaction-api` to 8085.

### Windows local run (without Docker)

1. In PowerShell at the project root, run `Set-ExecutionPolicy -Scope Process Bypass` if Windows blocks local scripts, then `./scripts/start-local.ps1 -KeepRunning`.
2. The launcher uses a running MySQL on port 3306. If none is available, it creates a separate, loopback-only MySQL data directory in `data/mysql-local-v2` on port 3307; this does not touch the installed MySQL data. It creates PayFlow's demo schemas/accounts, formats Kafka storage only on first use, builds/tests the Spring applications, and launches all seven APIs plus Vite. Open `http://localhost:5173`.
3. Keep the PowerShell window open with `-KeepRunning` while testing. For a freshly initialized local database, MySQL Workbench connects to `127.0.0.1:3307` as `root` with a blank password; this instance is bound to localhost for demo use only. Logs are in `data/logs`.

To have the launcher provision schemas/accounts, use `./scripts/start-local.ps1 -ProvisionDatabase`; it prompts for the MySQL root password. To avoid rebuilding after a successful package, use `./scripts/start-local.ps1 -SkipBuild`. If a port-conflict message appears, stop that specific old app in IntelliJ before rerunning; the launcher never kills unrelated processes. This project requires JDK 17; the launcher selects an installed JDK 17 automatically.

On an existing MySQL volume, apply [provision-isolated-service-users.sql](/D:/project/PlayFlow/mysql/migration/provision-isolated-service-users.sql) as MySQL root before starting the services. User and Wallet migrations import legacy data, and Transaction Service imports legacy transactions and journey history. Do not delete the MySQL volume during migration.

## PayRescue demo scenarios

Choose a scenario on the Send money screen:

- Immediate success settles the reserved amount.
- Delayed success remains pending until the mock gateway confirms it.
- Decline once retries the same transaction ID.
- Immediate failure releases HOLD only after explicit FAILED confirmation.
- No response remains held and moves to MANUAL_REVIEW after the configured deadline.
- Late success remains held until the mock gateway confirms success.

If the gateway result is UNKNOWN, the system never releases funds just because the deadline passed. Review [PROJECT_AUDIT.md](/D:/project/PlayFlow/PROJECT_AUDIT.md), [docs/service-contracts.md](/D:/project/PlayFlow/docs/service-contracts.md), and [docs/roadmap.md](/D:/project/PlayFlow/docs/roadmap.md) for service details and verification status.

## Verify locally

```powershell
mvn test
cd frontend
npm run build
```

Docker-based MySQL/Kafka integration checks must be run on a host with Docker. The project is a local portfolio demo, not a production money-transfer system.
