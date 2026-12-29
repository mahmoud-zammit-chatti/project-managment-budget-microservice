# Budget Services

## Architecture

See the [API Gateway guide](api-gateway/README.md) for gateway routes and local startup.

Employees use Expense Service for requests and spending submissions; managers use Decision Service directly for budgets and reviews. Each service owns its database. Kafka carries versioned business events between the services and audit events to Audit Service. Decision Service requests advisory classification from the separately hosted AI service over gRPC. See [ARCHITECTURE.md](ARCHITECTURE.md) and [Expense Kafka contracts](expense-service/docs/kafka-events.md).

## Local infrastructure

Docker Compose starts infrastructure only: separate PostgreSQL databases for Expense, Decision and Audit and one Kafka broker. It does not start the application services.

1. Copy `.env.example` to `.env` and set distinct local values for `EXPENSE_DB_PASSWORD` and `DECISION_DB_PASSWORD`.
2. Start and check the infrastructure:

```bash
docker compose up -d
docker compose ps
```

| Resource | Host address | Database / client address |
|---|---|---|
| Expense PostgreSQL | `localhost:5433` | `expense_service` / `expense_service_user` |
| Decision PostgreSQL | `localhost:5434` | `decision_service_db` / `DECISION_DB_USERNAME` |
| Audit PostgreSQL | `localhost:5435` | `audit_service_db` / `AUDIT_DB_USERNAME` |
| Kafka | `localhost:9092` | Compose clients use `kafka:19092` |

Kafka is a local plaintext broker; do not expose it to untrusted networks. PostgreSQL initialization credentials apply only when the corresponding volume is empty. Changing `.env` does not change credentials already stored in an existing database volume.

The root `.env` is used by Compose. Decision and AI Service import it when their working directories are `decision-service` and `ai-service` respectively. Shell environment variables take precedence. `expense-service/run-local.ps1` reads the root Expense password and optional `expense-service/.env` overrides. The Decision Service example is `decision-service/.env.example`.

AI Service is a Java 21 Spring Boot application. Run `AiServiceApplication` with `ai-service` as the working directory, or run `./mvnw spring-boot:run` from that directory. See [ai-service/README.md](ai-service/README.md) for the gRPC contract and manual test API.

Audit Service consumes business audit events from Kafka and stores them in its own PostgreSQL database on port 5435. Configure `AUDIT_DB_USERNAME` and `AUDIT_DB_PASSWORD` in the root `.env`. See [audit-service/README.md](audit-service/README.md) for startup and query examples.

To inspect Compose without starting containers, run `docker compose --env-file .env.example config`.

## Running and testing services

Run the services independently from their module directories with Maven (and the appropriate service environment variables configured):

```bash
cd expense-service
mvn test
mvn spring-boot:run
```

Expense listens on port `8081` by default. Decision listens on `8082` by default:

```bash
cd decision-service
mvn test
mvn spring-boot:run
```

Decision Service tests use its PostgreSQL database for Flyway-backed integration coverage. Expense's default suite uses an isolated H2 database; its optional PostgreSQL and Kafka integration tests require those resources. The end-to-end path is employee submission → Decision classification/review → allocation outcome → Expense spending and manager-reviewed final submission. The AI provider is external; disable AI dispatch for local work without it, or classification remains pending and recoverable.

Stop infrastructure with `docker compose down`; named volumes retain data. Avoid `docker compose down -v` unless you intend to delete the local databases and Kafka data.
