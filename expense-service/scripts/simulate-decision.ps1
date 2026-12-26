param(
    [Parameter(Mandatory)] [ValidateSet("Approve", "Reject", "Allocate", "Expire", "Release")] [string]$Action,
    [Parameter(Mandatory)] [guid]$RequestId,
    [Parameter(Mandatory)] [guid]$ProjectId,
    [guid]$AllocationId = [guid]::Empty,
    [decimal]$Amount = 0,
    [string]$Currency = "TND",
    [string]$Deadline,
    [guid]$EventId = [guid]::NewGuid()
)

$ErrorActionPreference = "Stop"
if ($Action -in @("Allocate", "Expire", "Release") -and $AllocationId -eq [guid]::Empty) {
    throw "Provide -AllocationId for allocation events."
}
if ($Action -eq "Allocate" -and ($Amount -le 0 -or [string]::IsNullOrWhiteSpace($Deadline))) {
    throw "Provide a positive -Amount and an ISO 8601 -Deadline for Allocate."
}
if ($Action -eq "Release" -and $Amount -lt 0) {
    throw "The released amount must be nonnegative."
}

$topics = @{
    Approve = @("expense.request.approved.v1", "EXPENSE_APPROVED")
    Reject = @("expense.request.rejected.v1", "EXPENSE_REJECTED")
    Allocate = @("allocation.created.v1", "ALLOCATION_CREATED")
    Expire = @("allocation.expired.v1", "ALLOCATION_EXPIRED")
    Release = @("allocation.unused-released.v1", "UNUSED_AMOUNT_RELEASED")
}
$event = [ordered]@{
    eventId = $EventId.ToString()
    requestId = $RequestId.ToString()
    projectId = $ProjectId.ToString()
    eventType = $topics[$Action][1]
    allocationId = if ($AllocationId -ne [guid]::Empty) { $AllocationId.ToString() } else { $null }
    amount = if ($Action -in @("Allocate", "Release")) { $Amount } else { $null }
    currency = if ($Action -in @("Allocate", "Release")) { $Currency } else { $null }
    deadline = if ($Action -eq "Allocate") { [DateTimeOffset]::Parse($Deadline).ToUniversalTime().ToString("o") } else { $null }
    timestamp = [DateTimeOffset]::UtcNow.ToString("o")
    actorId = "decision-service-demo"
}
$json = $event | ConvertTo-Json -Compress
$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$compose = Join-Path $root "compose.yaml"
$line = "$RequestId|$json"
$arguments = @("compose", "-f", $compose, "exec", "-T", "kafka",
    "/opt/kafka/bin/kafka-console-producer.sh", "--bootstrap-server", "kafka:19092",
    "--topic", $topics[$Action][0], "--property", "parse.key=true", "--property", "key.separator=|")
$line | & docker @arguments
if ($LASTEXITCODE -ne 0) { throw "Kafka producer failed." }
Write-Output "Topic: $($topics[$Action][0])"
Write-Output $json
