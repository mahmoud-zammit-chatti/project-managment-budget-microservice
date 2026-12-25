package mahmoudrihembaha.budget.expenseservice.grpc;

import com.google.protobuf.Timestamp;
import mahmoudrihembaha.budget.audit.v1.AuditServiceGrpc;
import mahmoudrihembaha.budget.audit.v1.RecordEventRequest;
import mahmoudrihembaha.budget.audit.v1.RecordStatus;
import mahmoudrihembaha.budget.expenseservice.outbox.ExpenseEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

@Component
public class AuditGrpcClient {

    private final AuditServiceGrpc.AuditServiceFutureStub stub;
    private final long deadlineMs;
    private final AuditResilience resilience;

    public AuditGrpcClient(AuditServiceGrpc.AuditServiceFutureStub stub,
                           @Value("${audit.grpc.deadline-ms:3000}") long deadlineMs, AuditResilience resilience) {
        if (deadlineMs < 1) {
            throw new IllegalArgumentException("Audit deadline must be positive");
        }
        this.stub = stub;
        this.deadlineMs = deadlineMs;
        this.resilience = resilience;
    }

    public void record(ExpenseEvent event) {
        var request = RecordEventRequest.newBuilder()
            .setEventId(event.eventId().toString())
            .setRequestId(event.requestId().toString())
            .setEventType(event.eventType().name())
            .setCurrency(event.currency())
            .setTimestamp(Timestamp.newBuilder()
                .setSeconds(event.timestamp().getEpochSecond())
                .setNanos(event.timestamp().getNano()).build())
            .setActorId(event.actorId())
            .setSchemaVersion(event.schemaVersion() > 0 ? event.schemaVersion() : 1);
        if (event.projectId() != null) {
            request.setProjectId(event.projectId().toString());
        }
        if (event.allocationId() != null) {
            request.setAllocationId(event.allocationId().toString());
        }
        if (event.amount() != null) {
            request.setAmount(event.amount().toPlainString());
        }

        var message = request.build();
        var response = resilience.execute(() -> stub.withDeadlineAfter(deadlineMs, TimeUnit.MILLISECONDS).recordEvent(message));
        if (!event.eventId().toString().equals(response.getEventId())
            || (response.getStatus() != RecordStatus.RECORDED && response.getStatus() != RecordStatus.ALREADY_RECORDED)) {
            throw new IllegalStateException("Audit Service did not acknowledge the event");
        }
    }
}


