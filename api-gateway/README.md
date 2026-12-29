# API Gateway

The gateway routes public Expense and Decision requests to their services. AI and Audit are internal and have no public gateway routes. Mock authentication is intended for local university testing and is unsuitable for public deployment.

## Start locally

Use Java 21 and Maven. From the repository root, run the following with the upstream services available.

```powershell
cd api-gateway
.\mvnw.cmd spring-boot:run
```

The gateway listens on port `8080`.

## Routes and upstreams

| Service | Paths | Default upstream | Override |
| --- | --- | --- | --- |
| Expense | `/api/expenses`, `/api/expenses/**` | `http://localhost:8081` | `EXPENSE_SERVICE_URL` |
| Decision | `/api/v1/budgets`, `/api/v1/budgets/**`, `/api/v1/projects/*/budget`, `/api/v1/categories/**`, `/api/v1/reviews`, `/api/v1/reviews/**` | `http://localhost:8082` | `DECISION_SERVICE_URL` |

Set environment variables before starting the gateway. Routes retain the original path, query, method and body.

```powershell
$env:EXPENSE_SERVICE_URL = "http://localhost:9081"
$env:DECISION_SERVICE_URL = "http://localhost:9082"
```

## Correlation IDs

Requests under `/api/` retain a supplied UUID in `X-Correlation-Id`. Missing or malformed values are replaced with a random UUID. The gateway sends the same ID upstream and returns it in the response header.

## Example requests

With the services running and your existing local request credentials available, set the token variables in your shell and run a request.

```powershell
$id = [guid]::NewGuid().ToString()
curl.exe -i "http://localhost:8080/api/expenses?page=0&size=10" `
  -H "Authorization: Bearer $env:EMPLOYEE_TOKEN" `
  -H "X-Correlation-Id: $id"
curl.exe -i "http://localhost:8080/api/v1/budgets" `
  -H "Authorization: Bearer $env:MANAGER_TOKEN"
```

The first response should include the supplied ID. The second should include a generated ID.

## Tests

From `api-gateway`, run `.\mvnw.cmd test` in PowerShell. Correlation filter tests run without the other services.

## Troubleshooting

`502` and `503` responses can indicate an unavailable upstream. Check that the corresponding service is running and its configured URL matches the listening port.
