param(
    [switch]$PostgresTest,
    [switch]$KafkaTest
)

$ErrorActionPreference = 'Stop'
$rootEnv = Join-Path (Split-Path -Parent $PSScriptRoot) '.env'
if (-not (Test-Path -LiteralPath $rootEnv)) {
    throw 'Copy the root .env.example to .env and set EXPENSE_DB_PASSWORD first.'
}

$password = $null
foreach ($line in Get-Content -LiteralPath $rootEnv) {
    if ($line.StartsWith('EXPENSE_DB_PASSWORD=')) {
        $password = $line.Substring('EXPENSE_DB_PASSWORD='.Length)
    }
}
if ([string]::IsNullOrWhiteSpace($password) -or $password -eq 'replace_with_local_password') {
    throw 'Set EXPENSE_DB_PASSWORD in the root .env file before starting.'
}

$values = @{}
$serviceEnv = Join-Path $PSScriptRoot '.env'
if (Test-Path -LiteralPath $serviceEnv) {
    foreach ($line in Get-Content -LiteralPath $serviceEnv) {
        if ([string]::IsNullOrWhiteSpace($line) -or $line.TrimStart().StartsWith('#')) {
            continue
        }
        $parts = $line.Split('=', 2)
        if ($parts.Count -ne 2 -or $parts[0] -notmatch '^[A-Z][A-Z0-9_]*$') {
            throw 'Invalid service .env entry. Use NAME=value.'
        }
        $values[$parts[0]] = $parts[1]
    }
}

# Compose and the application share the Expense database credentials.
$values['DB_PASSWORD'] = $password
$values['DB_USERNAME'] = 'expense_service_user'
$values['DB_URL'] = 'jdbc:postgresql://localhost:5433/expense_service'
if ($PostgresTest -or $KafkaTest) {
    $values['RUN_POSTGRES_TESTS'] = 'true'
    $values['DB_TEST_URL'] = 'jdbc:postgresql://localhost:5433/expense_service_test'
    $values['DB_TEST_USERNAME'] = 'expense_service_user'
    $values['DB_TEST_PASSWORD'] = $password
    if ($KafkaTest) { $values['RUN_KAFKA_TESTS'] = 'true' }
}

$previous = @{}
try {
    foreach ($key in $values.Keys) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key, 'Process')
        [Environment]::SetEnvironmentVariable($key, $values[$key], 'Process')
    }
    Push-Location $PSScriptRoot
    try {
        if ($PostgresTest -or $KafkaTest) {
            & .\mvnw.cmd test
        } else {
            & .\mvnw.cmd spring-boot:run
        }
        if ($LASTEXITCODE -ne 0) { throw "Maven exited with code $LASTEXITCODE." }
    } finally {
        Pop-Location
    }
} finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key], 'Process')
    }
}


