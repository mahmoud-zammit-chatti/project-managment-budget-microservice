# Audit Service

Spring Boot 4 / Java 21 service for business action history. Expense and Decision publish JSON envelopes to `audit.events.v1`. This service consumes them and stores them in its own PostgreSQL database. There is no reply to the producers.

## Local startup

From the Budget root, ensure `.env` contains `AUDIT_DB_USERNAME`, `AUDIT_DB_PASSWORD` and optionally `AUDIT_DB_HOST_PORT` (default 5435). The local environment file is ignored by Git. Use `.env.example` as a template.

```powershell
docker compose up -d audit-service-db kafka
docker compose ps
cd audit-service
.\mvnw.cmd spring-boot:run
```

Use Java 21. In IntelliJ, open `audit-service/pom.xml` as a Maven project, set the project SDK to Java 21 and the run configuration working directory to `Budget/audit-service`. Run `AuditServiceApplication`. Spring imports the root `.env` from that working directory.

PostgreSQL connects at `localhost:5435`, database `audit_service_db`, with the credentials from the root `.env`. Flyway creates the schema on startup. Changing a password in `.env` does not update an already initialized PostgreSQL volume.

## Read history

The API listens on port 8085 by default.

- `GET http://localhost:8085/api/audit-events?limit=20&offset=0`
- `GET http://localhost:8085/api/audit-events?projectId=<UUID>`
- `GET http://localhost:8085/api/audit-events?correlationId=<UUID>`
- `GET http://localhost:8085/api/audit-events?entityType=EXPENSE_REQUEST&entityId=<ID>`
- `GET http://localhost:8085/api/audit-events/<eventId>`

Filters can be combined. Limit is 1 to 100. A missing event returns 404. Responses contain the event and its reception time. The local read API has no authentication and should be deployed behind an appropriate access control layer before exposing it.

## Kafka delivery

The contract is `../integration-contracts/v1/audit-event-v1.json`. The consumer accepts the shared `audit.entity-action.v1` envelope with version 1. A transaction inserts the event, using the event ID as the primary key. Repeated delivery of the same ID is ignored. The consumer acknowledges the Kafka record after the transaction returns successfully.

The default consumer group is `audit-service`. On failure, the handler retries twice with a one second delay, then publishes the original record to `audit.events.v1.dlq`. A failed dead letter publication is retried by the consumer. Inspect the cause and replay corrected messages using the original event ID. Monitor the dead letter topic and consumer lag. Database outages may also send records to the dead letter topic after retries.

Optional environment settings include `KAFKA_BOOTSTRAP_SERVERS`, `AUDIT_KAFKA_TOPIC`, `AUDIT_KAFKA_DLT_TOPIC`, `AUDIT_KAFKA_CONSUMER_GROUP`, `AUDIT_KAFKA_RETRIES`, `AUDIT_KAFKA_RETRY_DELAY_MS`, `AUDIT_DB_URL` and `SERVER_PORT`.
