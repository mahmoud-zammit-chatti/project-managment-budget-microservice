### Local infrastructure

From the project root (`Budget_Service`), run `docker compose up -d` to start PostgreSQL and a single Kafka KRaft broker. Stop them with `docker compose down`; their named volumes preserve data. `docker compose down -v` deletes that data.

PostgreSQL is available on `localhost:5434`, with database, user, and password all defaulting to `decision_service`. Set `POSTGRES_DB`, `POSTGRES_USER`, and `POSTGRES_PASSWORD` in the environment or a local `.env` file to override the defaults before first startup. PostgreSQL initializes these values only for an empty data volume. These credentials are for local development only.

Kafka clients on the host use `localhost:9094`; clients on the Compose network use `kafka:9092`. For access from another machine, set `KAFKA_BIND_ADDRESS` to an appropriate interface, `KAFKA_ADVERTISED_HOST` to a hostname reachable by clients, and optionally `KAFKA_HOST_PORT` to the desired host port. Kafka uses plaintext without authentication; expose it only on a trusted network.

This infrastructure does not configure or start the application.

### Database layer

From the `decision-service` directory, run `mvn test` with PostgreSQL running to apply Flyway migrations and run the database integration tests. The application uses `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` for connection overrides; these must match any PostgreSQL overrides above. Hibernate validates the migrated schema rather than creating it.

Amounts use `numeric(19,4)`, with validation against the budget currency's fraction digits; amounts with more than four fractional digits are not supported. Database constraints protect individual records. `BudgetService` enforces project assignment and prevents a budget total from falling below its category limits under a budget row lock; category allocation capacity, allocation transitions, and atomic Kafka inbox/outbox processing remain for later slices.

### Budget service layer

`BudgetService` supports create, get-by-ID, get-by-project, list-for-assigned-projects, update, and delete. HTTP routes are `POST/GET /api/v1/budgets`, `GET/PUT/DELETE /api/v1/budgets/{budgetId}`, and `GET /api/v1/projects/{projectId}/budget`. Each project can have one budget. Project ID and currency are fixed after creation; an update changes only the positive total and cannot lower it below the sum of category limits. A budget can be hard-deleted only when it has no categories or review records. Reads and writes require a project-assigned project manager or administrator.

Interactive API documentation is available at `/swagger-ui.html`; the generated OpenAPI JSON is at `/v3/api-docs`.

For local exercises, requests supply identity in `X-Actor-Id`, `X-Actor-Role` (`PROJECT_MANAGER`, `ADMINISTRATOR`, or `EMPLOYEE`), and comma-separated `X-Assigned-Project-Ids` headers; `X-Correlation-Id` is optional. These caller-supplied headers are test scaffolding only, not production authentication or authorization.

Every successful budget operation is sent to the separate Audit Service using the generic gRPC contract in `src/main/proto/audit_service.proto` (`budget.audit.v1.AuditService/RecordEvent`). Event actions include `BUDGET_CREATED`, `BUDGET_READ`, `BUDGET_LISTED`, `BUDGET_UPDATED`, and `BUDGET_DELETED`; details carry exact decimal strings and list results as applicable. Mutation events are sent after commit; reads are sent after the read transaction. Calls are asynchronous, use a one-second deadline by default, and never roll back or delay the budget operation. Delivery is best-effort: failed attempts are logged and not retried. Configure `AUDIT_GRPC_HOST`, `AUDIT_GRPC_PORT`, `AUDIT_GRPC_PLAINTEXT`, and `AUDIT_GRPC_TIMEOUT_MS`; plaintext is enabled by default for local development and should be disabled when using a TLS endpoint. Circuit breaker and bulkhead behavior remain future resilience work.

Budget CRUD does not publish Kafka events. The separate expense/allocation workflow uses versioned JSON events keyed by the original expense request ID; its Kafka consumers/producers are not part of this budget slice.