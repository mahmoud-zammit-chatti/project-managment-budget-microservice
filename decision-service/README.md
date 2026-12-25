### Local infrastructure

From the project root (`Budget_Service`), run `docker compose up -d` to start PostgreSQL and a single Kafka KRaft broker. Stop them with `docker compose down`; their named volumes preserve data. `docker compose down -v` deletes that data.

PostgreSQL is available on `localhost:5434` as database `decision_service_db`. Set `DECISION_DB_USERNAME` and `DECISION_DB_PASSWORD` in the root environment or `.env` file; PostgreSQL initializes these values only for an empty data volume. These credentials are for local development only.

Kafka clients on the host use `localhost:9094`; clients on the Compose network use `kafka:9092`. For access from another machine, set `KAFKA_BIND_ADDRESS` to an appropriate interface, `KAFKA_ADVERTISED_HOST` to a hostname reachable by clients, and optionally `KAFKA_HOST_PORT` to the desired host port. Kafka uses plaintext without authentication; expose it only on a trusted network.

This infrastructure does not configure or start the application.

### Database layer

From the `decision-service` directory, run `mvn test` with PostgreSQL running to apply Flyway migrations and run the database integration tests. The application uses `DB_URL`, `DECISION_DB_USERNAME`, and `DECISION_DB_PASSWORD` for connection settings. Hibernate validates the migrated schema rather than creating it.

Amounts use `numeric(19,4)`, with validation against the budget currency's fraction digits; amounts with more than four fractional digits are not supported. Database constraints protect individual records. `BudgetService` enforces project assignment and prevents a budget total from falling below its category limits under a budget row lock. `CategoryService` serializes limit changes through the parent budget row and prevents category limits from exceeding the project total or dropping below committed spending and active reservations.

### Budget service layer

`BudgetService` supports create, get-by-ID, get-by-project, list-for-assigned-projects, update, and delete. HTTP routes are `POST/GET /api/v1/budgets`, `GET/PUT/DELETE /api/v1/budgets/{budgetId}`, and `GET /api/v1/projects/{projectId}/budget`. Each project can have one budget. Project ID and currency are fixed after creation; an update changes only the positive total and cannot lower it below the sum of category limits. A budget can be hard-deleted only when it has no categories or review records. Reads and writes require a project-assigned project manager or administrator.

Interactive API documentation is available at `/swagger-ui.html`; the generated OpenAPI JSON is at `/v3/api-docs`.

For local exercises, requests supply identity in `X-Actor-Id`, `X-Actor-Role` (`PROJECT_MANAGER`, `ADMINISTRATOR`, or `EMPLOYEE`), and comma-separated `X-Assigned-Project-Ids` headers; `X-Correlation-Id` is optional. These caller-supplied headers are test scaffolding only, not production authentication or authorization.

Budget operations write versioned JSON audit events to the shared `outbox_events` table in the same PostgreSQL transaction as the operation. The outbox publisher sends them to Kafka topic `audit.events.v1`; budget entity events use the budget UUID as the Kafka key, and budget-list events use the actor UUID. Headers include `event-type` and `content-type`. Event types and actions include `audit.entity-action.v1`, `BUDGET_CREATED`, `BUDGET_READ`, `BUDGET_LISTED`, `BUDGET_UPDATED`, and `BUDGET_DELETED`. Delivery is at-least-once, so Audit Service should deduplicate by `eventId`; if Kafka is unavailable, outbox rows remain pending and are retried without blocking budget operations. Configure `KAFKA_BOOTSTRAP_SERVERS`, `AUDIT_KAFKA_TOPIC`, and the `AUDIT_KAFKA_*` publisher settings. The Audit Service is a separate application and consumes the topic independently.

Category operations also enqueue the same versioned audit format transactionally. Category entity events use the category UUID as the Kafka key; category-list events use the budget UUID. Actions include `CATEGORY_CREATED`, `CATEGORY_READ`, `CATEGORY_LISTED`, `CATEGORY_UPDATED`, `CATEGORY_ARCHIVED`, and `CATEGORY_REACTIVATED`.

### Category service layer

Routes are `POST/GET /api/v1/budgets/{budgetId}/categories`, `GET/PUT /api/v1/categories/{categoryId}`, and `POST /api/v1/categories/{categoryId}/archive` and `/reactivate`. All require an assigned project manager or administrator, using the same local-only identity headers as budget routes. Categories have unique names within a budget, including archived categories; deletion is intentionally unavailable so history and names remain reserved.

Creating or increasing a category limit consumes unassigned project budget. A category limit cannot be lowered below active allocation reservations plus finalized spending. Archiving is allowed only after category-linked reviews and allocations are resolved; it preserves finalized spending as the archived limit and returns the unused amount to the project's unassigned budget. Reactivation requires a positive `newAvailableAmount`; that amount is added to historical finalized spending to form the new category limit. Currency precision follows the budget currency.

Expense–Decision workflow events also use Kafka and are keyed by the original expense request ID; their consumers/producers, allocation transitions, and inbox processing are not part of this slice yet. Decision Service’s outbound AI boundary is gRPC, defined in `src/main/proto/ai_service.proto` and implemented by `AiCategoryClient` / `GrpcAiCategoryClient`. The request contains expense title/reason and permitted budget categories; the response carries a suggested category, confidence, model version, and explanation. Configure `AI_GRPC_HOST`, `AI_GRPC_PORT`, `AI_GRPC_PLAINTEXT`, and `AI_GRPC_TIMEOUT_MS`. The AI application and its LLM prompting are outside this Decision Service module, and the client is not yet invoked until the expense-event review workflow is implemented.