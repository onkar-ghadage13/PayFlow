 # PayFlow – Wallet & Transaction Management Platform

![Java](https://img.shields.io/badge/Java-17-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-Backend-brightgreen)
![React](https://img.shields.io/badge/React-Frontend-61DAFB)
![MySQL](https://img.shields.io/badge/MySQL-Database-4479A1)
![Apache Kafka](https://img.shields.io/badge/Apache%20Kafka-Event%20Streaming-231F20)
![Docker](https://img.shields.io/badge/Docker-Containerization-2496ED)

PayFlow is a **microservices-based demo wallet and transaction management platform** built to demonstrate reliable payment processing and distributed backend architecture.

The platform supports wallet management, peer-to-peer transfers, simulated top-ups and withdrawals, payment recovery, transaction tracking, notifications, and spending insights.

It focuses on important financial-system engineering concepts such as **idempotent payment processing, double-entry wallet journaling, AVAILABLE/HOLD balance management, asynchronous Kafka communication, transactional outbox, and payment reconciliation**.

> **Demo only:** PayFlow uses a mock payment gateway and simulated wallet funding. It does not connect to real banking infrastructure or transfer actual money. It is a portfolio and learning project, not a production financial system.

---

## 🚀 Key Features

- **Microservices Architecture:** Separates user management, wallet operations, payment processing, transaction history, notifications, and insights into independently responsible services.
- **JWT Authentication:** Provides user authentication, role-based access, and protected API operations.
- **Wallet Management:** Supports available balance, held funds, demo funding, top-ups, and withdrawals.
- **Double-Entry Wallet Ledger:** Maintains balanced journal entries for financial operations.
- **Idempotent Payments:** Uses idempotency keys to prevent duplicate execution of the same logical payment request.
- **HOLD-Based Payment Processing:** Reserves sender funds before completing a transfer.
- **Mock Payment Gateway:** Simulates successful, failed, delayed, and uncertain payment outcomes.
- **PayRescue Recovery:** Handles delayed and uncertain payment outcomes through retry and reconciliation workflows.
- **Kafka Event Streaming:** Publishes payment events asynchronously for downstream services.
- **Transactional Outbox:** Commits payment state and its corresponding outbox event in the same database transaction.
- **Transaction Journey:** Maintains a Kafka-fed transaction history and payment lifecycle timeline.
- **Event Deduplication:** Uses event IDs to prevent duplicate event processing.
- **Spending Insights:** Provides daily, monthly, and yearly spending analysis, limits, and optional Gemini-powered insights.
- **In-App Notifications:** Delivers notifications based on payment and transaction events.

---

## 🏗️ Microservices Architecture

PayFlow is designed around six core Spring Boot microservices and one compatibility API.

| Service | Port | Responsibility | Database |
|---|---:|---|---|
| User Service | 8083 | Authentication, JWT, profiles, roles, phone directory | `payflow_users` |
| Wallet Service | 8084 | Wallet balances, ledger, reserve, settle, release, demo funding | `payflow_wallets` |
| Payment/Transfer Service | 8086 | Idempotency, payment orchestration, mock gateway, PayRescue, outbox | `payflow_payments` |
| Transaction Service | 8085 | Transaction history and payment journey | `payflow_transactions` |
| Notification Service | 8081 | In-app notifications and event deduplication | `payflow_notifications` |
| Insights Service | 8082 | Spending read model, limits, and analytics | `payflow_insights` |
| Compatibility API | 8087 | Authentication, profile, and recipient REST facade | No payment or wallet database access |

 

<img width="1418" height="461" alt="image" src="https://github.com/user-attachments/assets/f70c6629-9e3e-456c-bae3-a0308c156db1" />


### Service Responsibilities

**1. User Service**

Handles user registration, authentication, JWT generation and validation, profile management, roles, and recipient directory information.

**2. Wallet Service**

Owns wallet balances and financial ledger operations. It manages AVAILABLE and HOLD balances and provides reserve, settle, release, and demo funding operations.

**3. Payment/Transfer Service**

Orchestrates payment requests, manages idempotency, communicates with the mock gateway, coordinates wallet operations, handles PayRescue recovery, and maintains the transactional outbox.

**4. Transaction Service**

Consumes payment events from Kafka and maintains transaction history and payment journey information.

**5. Notification Service**

Consumes relevant payment events and manages in-app notification records, including duplicate event protection.

**6. Insights Service**

Consumes financial events to maintain a separate analytical read model. It supports spending limits and daily, monthly, and yearly spending analysis, with optional Gemini integration.

**7. Compatibility API**

Provides a REST compatibility layer for authentication, profile, and recipient-related operations without directly accessing payment or wallet databases.

---

## Database Architecture

<img width="721" height="832" alt="image" src="https://github.com/user-attachments/assets/a9729edd-dccb-418b-b72d-b198f9f27fbb" />


## 🔄 How Microservices Communicate

PayFlow uses a combination of synchronous REST communication and asynchronous Kafka event-driven communication.

### Synchronous Communication

REST APIs are used when an operation requires an immediate response.

Examples:

- Frontend to User Service for authentication.
- Frontend to Payment Service for transfer commands.
- Payment Service to Wallet Service for wallet operations.
- Frontend to Transaction Service for transaction history and journey details.

### Asynchronous Communication – Apache Kafka

Kafka is used to distribute payment events to downstream services without requiring the payment request to wait for every consumer.

The Payment Service commits the payment state and an outbox record together. An outbox publisher then sends events to:

`payflow.payment.events`

Events are keyed by transaction ID.

Three independent consumer groups process the events:

- Transaction Service – updates transaction history and payment journey.
- Insights Service – updates spending and analytics data.
- Notification Service – generates in-app notifications.

Consumers deduplicate events using event IDs. Transaction and Insights consumers also ignore stale event sequences to protect their read models from outdated updates.

### Event Flow

```text
                 Frontend
                    |
                    v
             Payment Service
                    |
          +---------+---------+
          |                   |
          v                   v
     Wallet Service       Mock Gateway
          |                   |
          +---------+---------+
                    |
                    v
          Payment Database
                    |
                    v
             Outbox Record
                    |
                    v
              Kafka Topic
        payflow.payment.events
                    |
          +---------+---------+
          |         |         |
          v         v         v
      Transaction Insights Notification
        Service   Service    Service
          |         |         |
          v         v         v
      History    Analytics  Notifications
```

---

## 💳 Wallet & Payment Processing

PayFlow uses an AVAILABLE/HOLD wallet model to demonstrate safe fund reservation during payment processing.

### Wallet Balance Model

- **AVAILABLE:** Funds available for new transactions.
- **HOLD:** Funds reserved for an ongoing payment and not available for another transaction.

### Payment Lifecycle

1. The user initiates a transfer.
2. Payment Service validates the request and its idempotency key.
3. Wallet Service reserves the required amount by moving funds from AVAILABLE to HOLD.
4. Payment Service communicates with the mock gateway.
5. The payment outcome determines whether funds are settled, released, or kept on HOLD.
6. Payment events are published through the outbox and consumed by downstream services.

### Payment Outcomes

| Gateway Outcome | Payment Behaviour | Wallet Behaviour |
|---|---|---|
| SUCCESS | Payment completed | Settle reserved funds and credit receiver |
| FAILED | Payment failed | Release HOLD after explicit failure confirmation |
| PENDING | Payment remains pending | Keep funds in HOLD |
| UNKNOWN | Outcome uncertain | Keep funds in HOLD |
| MANUAL_REVIEW | Requires investigation | Continue holding reserved funds |

The system does not release reserved funds merely because a timeout or deadline has passed. An explicit confirmed FAILED outcome is required for release.

---

## 🛡️ PayRescue – Payment Recovery

PayRescue demonstrates how a payment system can handle uncertain gateway responses and recover the original payment safely.

### Supported Demo Scenarios

| Scenario | Behaviour |
|---|---|
| Immediate Success | Reserved amount is settled after gateway confirmation |
| Delayed Success | Payment remains pending until the gateway confirms success |
| Decline Once | Retries the same transaction ID |
| Immediate Failure | HOLD is released only after explicit FAILED confirmation |
| No Response | Funds remain in HOLD and payment moves to MANUAL_REVIEW after the configured deadline |
| Late Success | Funds remain held until the mock gateway confirms success |

**Important recovery rule:** An UNKNOWN gateway response is not treated as a confirmed failure. PayRescue does not automatically refund or release funds after the deadline.

---

## 🔐 Idempotency & Duplicate Payment Protection

PayFlow uses idempotency to protect payment operations from duplicate execution caused by repeated requests or network retries.

Key principles:

- Each logical payment has an idempotency key.
- Retrying the same logical request uses the same key.
- Reusing the same key with a different request payload must not execute a new payment.
- The original transaction ID is retained during recovery.
- Duplicate event processing is prevented using event IDs.
- Wallet operations use controlled reserve, settle, and release workflows.

This approach helps prevent duplicate payment execution and inconsistent wallet updates during retries and recovery.

---

## 📨 Transactional Outbox & Event Processing

The Transactional Outbox Pattern helps maintain consistency between payment database updates and event publication.

When the Payment Service updates a payment, it stores the corresponding outbox record within the same database transaction.

The publisher subsequently sends the event to Kafka.

This design helps avoid a situation where payment state is committed successfully but its corresponding event is lost because Kafka publishing temporarily fails.

Downstream consumers use event deduplication, and Transaction and Insights services validate event sequences to ignore stale updates.

---

## 📊 Spending Insights & Gemini Integration

Insights Service maintains a separate read model for financial analytics.

It supports:

- Daily spending analysis.
- Monthly spending analysis.
- Yearly spending analysis.
- Spending limits.
- Transaction categorization.
- Optional Gemini-powered spending insights.

AI-generated insights are intended for analysis and recommendations. They do not control payment execution or determine gateway payment outcomes.

---

## 🛠️ Technology Stack

| Component | Technology | Purpose |
|---|---|---|
| Backend | Java 17, Spring Boot | Microservices and REST APIs |
| Frontend | React, Vite | User interface |
| Security | Spring Security, JWT | Authentication and authorization |
| Database | MySQL | Service-owned data storage |
| ORM | Spring Data JPA, Hibernate | Database persistence |
| Database Migration | Flyway | Version-controlled schema migrations |
| Messaging | Apache Kafka | Asynchronous event communication |
| Event Reliability | Transactional Outbox | Reliable event publication |
| Containerization | Docker, Docker Compose | Local development environment |
| AI Integration | Google Gemini API | Optional spending insights |
| API Testing | Postman | API validation |
| Build Tool | Maven | Java dependency and build management |

---

## 📁 Project Structure

The repository is organized around independent service applications, a shared frontend, infrastructure configuration, and documentation.

```text
PlayFlow/
├── .env.example
├── .gitignore
├── API_DOCUMENTATION.md
├── ARCHITECTURE.md
├── PROJECT_AUDIT.md
├── README.md
├── docker-compose.yml
├── pom.xml
│
├── .idea/
│   ├── compiler.xml
│   ├── encodings.xml
│   ├── jarRepositories.xml
│   ├── misc.xml
│   ├── vcs.xml
│   ├── workspace.xml
│   └── runConfigurations/
│       ├── InsightsApplication.run.xml
│       ├── NotificationApplication.run.xml
│       ├── PayFlowApplication.run.xml
│       ├── PaymentServiceApplication.run.xml
│       ├── TransactionServiceApplication.run.xml
│       ├── UserServiceApplication.run.xml
│       └── WalletServiceApplication.run.xml
│
├── backend/                              # Compatibility API (Port 8087)
│   ├── .dockerignore
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/playflow/
│       │   │   ├── PayFlowApplication.java
│       │   │   ├── config/SecurityConfig.java
│       │   │   ├── controller/ApiController.java
│       │   │   ├── dto/ApiDtos.java
│       │   │   ├── exception/ApiExceptionHandler.java
│       │   │   └── security/
│       │   │       ├── AuthenticatedUser.java
│       │   │       ├── JwtFilter.java
│       │   │       └── JwtService.java
│       │   │   └── service/
│       │   │       ├── AuthService.java
│       │   │       ├── PaymentRecoveryPolicy.java
│       │   │       └── UserDirectoryClient.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/mysql/
│       │           ├── V1__initial_schema.sql
│       │           ├── V2__spending_limits.sql
│       │           ├── V3__user_phone_numbers.sql
│       │           ├── V4__demo_transfer_contacts.sql
│       │           ├── V5__meaningful_demo_contact_ids.sql
│       │           ├── V6__realistic_format_demo_contact_numbers.sql
│       │           ├── V7__payrescue_hold_ledger.sql
│       │           ├── V8__payment_event_outbox.sql
│       │           └── V9__decouple_user_identity.sql
│       └── test/java/com/playflow/service/
│           └── PaymentRecoveryPolicyTest.java
│
├── user-service/                         # Service 1: Auth, JWT & Users (Port 8083)
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/playflow/user/
│       │   │   ├── AdminBootstrap.java
│       │   │   ├── UserAccount.java
│       │   │   ├── UserController.java
│       │   │   ├── UserExceptionHandler.java
│       │   │   ├── UserJwtService.java
│       │   │   ├── UserRepository.java
│       │   │   ├── UserSecurityConfig.java
│       │   │   └── UserServiceApplication.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/mysql/
│       │           ├── V1__users.sql
│       │           └── V2__import_legacy_users.sql
│       └── test/java/com/playflow/user/
│           ├── UserJwtServiceTest.java
│           └── UserServiceIntegrationTest.java
│
├── wallet-service/                       # Service 2: Double-Entry Ledger & HOLD (Port 8084)
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/playflow/wallet/
│       │   │   ├── BalancedJournal.java
│       │   │   ├── WalletCommandService.java
│       │   │   ├── WalletExceptionHandler.java
│       │   │   ├── WalletInternalController.java
│       │   │   └── WalletServiceApplication.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/mysql/
│       │           ├── V1__wallet_double_entry_ledger.sql
│       │           ├── V2__import_legacy_wallets.sql
│       │           └── V3__record_reserved_transfer_recipient.sql
│       └── test/java/com/playflow/wallet/
│           ├── BalancedJournalTest.java
│           └── WalletCommandServiceTest.java
│
├── payment-service/                      # Service 3: Idempotency, PayRescue & Outbox (Port 8086)
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/playflow/payment/
│       │   │   ├── JwtIdentity.java
│       │   │   ├── MockPaymentGateway.java
│       │   │   ├── PayRescueSweeper.java
│       │   │   ├── PaymentController.java
│       │   │   ├── PaymentEvent.java
│       │   │   ├── PaymentExceptionHandler.java
│       │   │   ├── PaymentModels.java
│       │   │   ├── PaymentOutboxPublisher.java
│       │   │   ├── PaymentServiceApplication.java
│       │   │   ├── PaymentWorkflowService.java
│       │   │   └── ServiceClients.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/mysql/
│       │           └── V1__payment_saga_outbox.sql
│       └── test/java/com/playflow/payment/
│           └── PaymentWorkflowServiceTest.java
│
├── transaction-service/                  # Service 4: History & Timeline Read Model (Port 8085)
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/playflow/transaction/
│       │   │   ├── JwtIdentity.java
│       │   │   ├── KafkaConsumerConfiguration.java
│       │   │   ├── PaymentEvent.java
│       │   │   ├── TransactionController.java
│       │   │   ├── TransactionEventListener.java
│       │   │   ├── TransactionExceptionHandler.java
│       │   │   └── TransactionServiceApplication.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/mysql/
│       │           ├── V1__transaction_history.sql
│       │           ├── V2__backfill_legacy_transactions.sql
│       │           └── V3__sequence_lifecycle_events.sql
│       └── test/java/com/playflow/transaction/
│           ├── JwtIdentityTest.java
│           └── TransactionEventListenerTest.java
│
├── notification-service/                 # Service 5: Kafka Notification Consumer (Port 8081)
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/playflow/notification/
│       │   │   ├── JwtService.java
│       │   │   ├── KafkaConsumerConfiguration.java
│       │   │   ├── NotificationApplication.java
│       │   │   ├── NotificationController.java
│       │   │   ├── NotificationRecord.java
│       │   │   ├── NotificationRepository.java
│       │   │   ├── PaymentEvent.java
│       │   │   └── PaymentEventListener.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/mysql/
│       │           └── V1__notification_schema.sql
│       └── test/java/com/playflow/notification/
│           └── PaymentEventListenerTest.java
│
├── insights-service/                     # Service 6: Spending Insights & Gemini Fallback (Port 8082)
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/playflow/insights/
│       │   │   ├── GeminiInsightsService.java
│       │   │   ├── InsightsApplication.java
│       │   │   ├── InsightsController.java
│       │   │   ├── JwtService.java
│       │   │   ├── KafkaConsumerConfiguration.java
│       │   │   ├── PaymentEvent.java
│       │   │   ├── PaymentEventListener.java
│       │   │   ├── SpendingLimitsController.java
│       │   │   └── TransactionReadController.java
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/mysql/
│       │           ├── V1__transaction_insights_schema.sql
│       │           └── V2__sequence_payment_events.sql
│       └── test/java/com/playflow/insights/
│           ├── GeminiInsightsServiceTest.java
│           └── InsightsEventListenerTest.java
│
├── frontend/                             # React + Vite UI (Port 5173 / 3000)
│   ├── .dockerignore
│   ├── .env.example
│   ├── Dockerfile
│   ├── index.html
│   ├── nginx.conf
│   ├── package.json
│   ├── package-lock.json
│   ├── vite.config.js
│   └── src/
│       ├── App.jsx
│       ├── auth.css
│       ├── insights.css
│       ├── main.jsx
│       ├── style.css
│       ├── theme.css
│       ├── context/AuthContext.jsx
│       └── services/api.js
│
├── mysql/                                # DB Initialization & Isolation Scripts
│   ├── init/
│   │   ├── 00-create-isolated-service-users.sh
│   │   └── 01-create-service-databases.sql
│   └── migration/
│       ├── local-bootstrap.sql
│       └── provision-isolated-service-users.sql
│
├── scripts/                              # Local Windows Launchers
│   ├── start-local.ps1
│   └── start-payment-service.ps1
│
├── docs/                                 # Documentation & Workbench Queries
│   ├── api.md
│   ├── architecture.md
│   ├── data-model.md
│   ├── mysql-workbench.sql
│   ├── roadmap.md
│   └── service-contracts.md
│
└── data/                                 # Local Runtime Data & Logs (runtime artifacts)
    ├── kafka-install/                    # Local Apache Kafka & properties
    ├── kafka-payflow-local-v2/           # Local Kafka KRaft storage
    ├── mysql-local-v2/                   # Local MySQL 8.0 data dir (port 3307)
    └── logs/                             # Service, MySQL, Kafka & Vite logs
```

*The structure above is a high-level overview. Refer to the repository for the exact package and module layout.*

---

## ⚙️ Run the Project

### Requirements

- Java 17
- Maven 3.9+
- Node.js and npm
- Docker Desktop with Docker Compose
- MySQL and Kafka for local execution without Docker

### Option 1: Run with Docker Compose

1. Clone the repository.

```bash
git clone <YOUR_GITHUB_REPOSITORY_URL>
cd PlayFlow
```

2. Create your local environment file.

```powershell
Copy-Item .env.example .env
```

3. Configure the required local environment variables and secrets in `.env`.

4. Start the project:

```bash
docker compose up --build
```

5. Wait for the containers and health checks to become ready.

6. Open the application:

```text
http://localhost:3000
```

Register two demo users, add simulated wallet funds, and initiate a transfer.

### Option 2: Run Locally on Windows

From PowerShell at the project root:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
./scripts/start-local.ps1 -KeepRunning
```

The launcher:

- Uses an existing MySQL instance on port 3306 when available.
- Otherwise, creates an isolated local MySQL instance in `data/mysql-local-v2` on port 3307.
- Initializes PayFlow demo schemas and accounts.
- Initializes Kafka storage on first use.
- Builds and tests the Spring applications.
- Starts all seven APIs and the Vite frontend.

Open:

```text
http://localhost:5173
```

Keep the PowerShell window open while testing.

For additional options:

```powershell
# Provision database schemas and accounts
./scripts/start-local.ps1 -ProvisionDatabase

# Skip rebuilding after a successful package
./scripts/start-local.ps1 -SkipBuild
```

If a port conflict occurs, stop the specific old PayFlow application before restarting. The launcher does not terminate unrelated processes.

### MySQL Migration Note

On an existing MySQL volume, apply the isolated service-user migration before starting the services:

`mysql/migration/provision-isolated-service-users.sql`

User, Wallet, and Transaction Service migrations import relevant legacy data. Do not delete the existing MySQL volume during migration.

---

## 🧪 Verify Locally

Run backend tests from the repository root:

```powershell
mvn test
```

Build the frontend:

```powershell
cd frontend
npm run build
```

Docker-based MySQL and Kafka integration checks must be executed on a host with Docker available.

For implementation and verification details, see:

- `PROJECT_AUDIT.md`
- `docs/service-contracts.md`
- `docs/roadmap.md`

These documents describe service contracts, implementation status, and planned improvements.

---

## 🔒 Security & Configuration

PayFlow uses JWT-based authentication and internal service tokens for service communication.

Configure local secrets through `.env`, based on `.env.example`.

Important configuration requirements:

- Keep shared JWT and internal-service tokens consistent across services.
- Do not commit actual credentials or secrets to GitHub.
- Use separate service database credentials.
- Keep database access restricted to the owning service.
- Use local demo credentials only for development.
- Never expose backend secrets through frontend environment variables.

---

## 🧭 Future Enhancements

The following are potential improvements and should be treated as planned until implemented and verified:

- API Gateway and centralized routing.
- Circuit breakers and fault-tolerant service communication.
- Distributed tracing and centralized logging.
- Advanced webhook inbox and duplicate webhook protection.
- Improved recovery for stale payment-processing records.
- Automated Kafka retry and Dead Letter Queue workflows.
- Performance benchmarking using k6.
- Cloud deployment and CI/CD automation.
- More comprehensive concurrency and failure-injection testing.

 
 
